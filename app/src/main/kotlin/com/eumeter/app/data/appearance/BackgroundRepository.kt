package com.eumeter.app.data.appearance

import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import com.eumeter.app.data.local.SettingsDataStore
import com.eumeter.app.data.local.dao.RoomDao
import com.eumeter.app.domain.sync.BackgroundFormat
import com.eumeter.app.domain.usecase.RoomSyncSupport
import com.eumeter.app.domain.usecase.SharedRoomSyncUseCase
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/**
 * THE BACKGROUND PICTURE OF A PLACE, on the phone (BackgroundFormat).
 *
 * A place is the main record (`roomId == null`) or a room; a cabinet shows
 * the picture of the place it is housed in, so nothing here knows about
 * cabinets. The ruling file lives in the place's folder and syncs like the
 * rest of the record; this class finds it, keeps a readable copy of it in
 * the app's own files (SAF documents are not paths, and `HomeBackdrop`
 * decodes a path), and writes a new stamped file when a picture is chosen
 * or removed.
 *
 * WITHOUT A STORAGE FOLDER the main picture stays what it was: a copy in
 * the app's files under the device-local preference — local-only use is
 * first-class, and a picture is no reason to ask for a folder. With a
 * folder, that device-local picture is carried INTO the record once, so
 * the picture a person already chose is the one that starts syncing.
 */
@Singleton
class BackgroundRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val settings: SettingsDataStore,
    private val roomDao: RoomDao,
    private val sharedRoomSync: SharedRoomSyncUseCase,
) {
    private val _tick = MutableStateFlow(0L)

    /** Bumped after every write here; the home screen re-resolves on it. */
    val tick: StateFlow<Long> = _tick

    fun bump() { _tick.value++ }

    private val cacheDir: File get() = File(context.filesDir, "appearance").apply { mkdirs() }

    /** A readable file path for the place's picture, or null for none. */
    suspend fun resolve(roomId: Long?): String? {
        if (roomId == null) {
            val root = mainRoot() ?: return settings.homeBackgroundPath.first()
            migrateDeviceLocalInto(root)
            return pick("main", root)
        }
        val uid = roomDao.getAllRoomsForBackup().firstOrNull { it.id == roomId }?.uid ?: return null
        val dir = roomDir(uid, create = false) ?: return null
        return pick("room-$uid", dir)
    }

    /**
     * Choose ([uri]) or remove (null) the place's picture. The picked image
     * is COPIED: a picker's content URI is a loan the provider can revoke,
     * and the grid must never find its picture gone.
     */
    suspend fun set(roomId: Long?, uri: Uri?) {
        val root = mainRoot()
        if (roomId == null && root == null) {
            setDeviceLocal(uri)
            bump()
            return
        }
        val dir = if (roomId == null) root!! else {
            val uid = roomDao.getAllRoomsForBackup().firstOrNull { it.id == roomId }?.uid ?: return
            roomDir(uid, create = true) ?: return
        }
        val writer = settings.getOrCreateInstallId()
        val ext = uri?.let { BackgroundFormat.extForMime(context.contentResolver.getType(it)) } ?: BackgroundFormat.NONE_EXT
        val name = BackgroundFormat.fileName(System.currentTimeMillis(), writer, ext)
        val doc = dir.createFile(BackgroundFormat.mimeForExt(ext), name) ?: return
        // A provider that renamed the file would hand the engine a name
        // nothing reads: take it back rather than leave a stray.
        if (doc.name != name) { runCatching { doc.delete() }; return }
        val ok = runCatching {
            context.contentResolver.openOutputStream(doc.uri)?.use { out ->
                if (uri != null) context.contentResolver.openInputStream(uri)?.use { it.copyTo(out) } ?: error("no input")
            } ?: error("no output")
        }.isSuccess
        if (!ok) { runCatching { doc.delete() }; return }
        // Our own older pictures of this place go; other writers' stay
        // (theirs to remove) and lose by stamp anyway.
        val mine = BackgroundFormat.safeWriter(writer)
        dir.listFiles().forEach { f ->
            val n = f.name ?: return@forEach
            if (n != name && !f.isDirectory && BackgroundFormat.parse(n)?.writerId == mine) runCatching { f.delete() }
        }
        // The record's file now rules the main picture: the device-local
        // one would only shadow it.
        if (roomId == null) clearDeviceLocal()
        bump()
    }

    // ── reading ──────────────────────────────────────────────────────────

    /** The ruling picture of [dir] as a cached path under [key]; null for none. */
    private fun pick(key: String, dir: DocumentFile): String? {
        val files = runCatching { dir.listFiles() }.getOrDefault(emptyArray()).filter { !it.isDirectory }
        val names = files.mapNotNull { it.name }
        val ruling = BackgroundFormat.newest(names)
        if (ruling == null || BackgroundFormat.parse(ruling)?.isNone == true) {
            sweepCache(key, keep = null)
            return null
        }
        val src = files.first { it.name == ruling }
        val dest = File(cacheDir, "$key--$ruling")
        if (!dest.exists() || dest.length() == 0L) {
            val tmp = File(cacheDir, "$key--$ruling.part")
            val ok = runCatching {
                context.contentResolver.openInputStream(src.uri)?.use { input ->
                    tmp.outputStream().use { input.copyTo(it) }
                } ?: error("unreadable")
            }.isSuccess
            if (!ok || !tmp.renameTo(dest)) { tmp.delete(); return null }
        }
        sweepCache(key, keep = dest.name)
        return dest.absolutePath
    }

    /** One cached picture per place: names are unique, so an old one is simply gone. */
    private fun sweepCache(key: String, keep: String?) {
        cacheDir.listFiles()?.forEach { f ->
            if (f.name.startsWith("$key--") && f.name != keep) runCatching { f.delete() }
        }
    }

    // ── folders ──────────────────────────────────────────────────────────

    private suspend fun mainRoot(): DocumentFile? {
        val folder = settings.storageFolderUri.first() ?: return null
        return runCatching { DocumentFile.fromTreeUri(context, Uri.parse(folder)) }.getOrNull()
            ?.takeIf { it.isDirectory }
    }

    /**
     * The room's folder: a joined room's own tree first, else
     * `rooms/<a>/rooms/<b>` under the record, by the names the backup uses
     * (RoomSyncSupport.roomDirPath) — created on the way only when [create],
     * so a picture chosen before the first backup still has a home.
     */
    private suspend fun roomDir(roomUid: String, create: Boolean): DocumentFile? {
        sharedRoomSync.links().firstOrNull { it.roomUid == roomUid }?.let { link ->
            runCatching { DocumentFile.fromTreeUri(context, Uri.parse(link.uri)) }.getOrNull()
                ?.takeIf { it.isDirectory }?.let { return it }
        }
        val root = mainRoot() ?: return null
        val liveRooms = roomDao.getAllRoomsForBackup().filter { it.deletedAt == null }
        val room = liveRooms.firstOrNull { it.uid == roomUid } ?: return null
        val segments = RoomSyncSupport.roomDirPath(room.id, liveRooms)
        if (segments.isEmpty()) return null
        fun DocumentFile.sub(name: String): DocumentFile? =
            runCatching { listFiles() }.getOrDefault(emptyArray())
                .firstOrNull { it.isDirectory && it.name == name }
                ?: if (create) createDirectory(name) else null
        var dir: DocumentFile = root.sub("rooms") ?: return null
        segments.forEachIndexed { i, seg ->
            dir = dir.sub(seg) ?: return null
            if (i < segments.lastIndex) dir = dir.sub("rooms") ?: return null
        }
        return dir
    }

    // ── the device-local picture (no folder) ─────────────────────────────

    private suspend fun setDeviceLocal(uri: Uri?) {
        val old = settings.homeBackgroundPath.first()
        val path = uri?.let { u ->
            runCatching {
                val out = File(cacheDir, "home-background-${System.currentTimeMillis()}.img")
                context.contentResolver.openInputStream(u)?.use { input ->
                    out.outputStream().use { input.copyTo(it) }
                } ?: return@runCatching null
                out.absolutePath
            }.getOrNull()
        }
        settings.setHomeBackgroundPath(path)
        old?.let { runCatching { File(it).delete() } }
    }

    private suspend fun clearDeviceLocal() {
        val old = settings.homeBackgroundPath.first() ?: return
        settings.setHomeBackgroundPath(null)
        runCatching { File(old).delete() }
    }

    /** Once: the picture chosen before pictures synced becomes the record's. */
    private suspend fun migrateDeviceLocalInto(root: DocumentFile) {
        val old = settings.homeBackgroundPath.first() ?: return
        val names = runCatching { root.listFiles() }.getOrDefault(emptyArray()).mapNotNull { it.name }
        if (names.any { BackgroundFormat.isBackgroundName(it) }) { clearDeviceLocal(); return }
        val src = File(old)
        if (!src.isFile) { settings.setHomeBackgroundPath(null); return }
        val writer = settings.getOrCreateInstallId()
        val name = BackgroundFormat.fileName(System.currentTimeMillis(), writer, "img")
        val doc = root.createFile(BackgroundFormat.mimeForExt("img"), name) ?: return
        if (doc.name != name) { runCatching { doc.delete() }; return }
        val ok = runCatching {
            context.contentResolver.openOutputStream(doc.uri)?.use { out -> src.inputStream().use { it.copyTo(out) } }
                ?: error("no output")
        }.isSuccess
        if (!ok) { runCatching { doc.delete() }; return }
        clearDeviceLocal()
    }
}
