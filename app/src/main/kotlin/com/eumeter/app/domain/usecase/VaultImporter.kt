package com.eumeter.app.domain.usecase

import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import com.eumeter.app.data.local.SettingsDataStore
import com.eumeter.app.data.local.dao.DrawerDao
import com.eumeter.app.data.local.dao.RoomDao
import com.eumeter.app.data.local.entity.DrawerEntity
import com.eumeter.app.data.local.entity.RoomEntity
import com.eumeter.app.domain.model.Filing
import com.eumeter.app.domain.model.Metric
import com.eumeter.app.domain.model.MetricEntry
import com.eumeter.app.domain.model.Panel
import com.eumeter.app.domain.repository.MetricRepository
import com.eumeter.app.domain.repository.PanelRepository
import com.eumeter.app.domain.sync.SyncStamp
import com.eumeter.app.domain.sync.VaultNotes
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import org.json.JSONObject
import javax.inject.Inject
import javax.inject.Singleton

/**
 * THE ONE-TIME SWITCH (FILING_CABINET_SPEC.md §5): a folder of markdown —
 * an Obsidian vault — copied INTO the record. Every `.md` becomes a standing
 * note filed in the drawer that mirrors its folder; every other file is
 * copied beside it in the record folder; dot-folders are skipped. The
 * source is never modified. Re-running is safe: a note whose name and
 * drawer already exist is skipped, a file already present is not copied.
 *
 * Runs in its own scope so leaving the screen never abandons an import
 * half-way; the screen watches [progress].
 */
@Singleton
class VaultImporter @Inject constructor(
    @ApplicationContext private val context: Context,
    private val metricRepository: MetricRepository,
    private val panelRepository: PanelRepository,
    private val drawerDao: DrawerDao,
    private val roomDao: RoomDao,
    private val repairCabinets: RepairCabinetsUseCase,
    private val quickPush: QuickPushUseCase,
    private val settings: SettingsDataStore,
) {
    sealed class Destination {
        /** A new cabinet in the record you are on (home, or the open room). */
        data class NewCabinet(val name: String, val roomId: Long?) : Destination()
        /** A new room whose first cabinet the vault becomes. */
        data class NewRoom(val name: String, val parentRoomUid: String?) : Destination()
        /** Straight into the drawer you are standing in. */
        data class IntoDrawer(val drawerUid: String) : Destination()
    }

    data class Plan(val notes: Int, val drawers: Int, val files: Int, val bytes: Long, val folderName: String)

    data class Progress(
        val phase: String,
        val done: Int,
        val total: Int,
        val notes: Int = 0,
        val drawers: Int = 0,
        val files: Int = 0,
        val skippedNotes: Int = 0,
        val filesNotCopied: Int = 0,
        val finished: Boolean = false,
        val error: String? = null,
    )

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _progress = MutableStateFlow<Progress?>(null)
    val progress: StateFlow<Progress?> = _progress.asStateFlow()

    fun clear() { if (_progress.value?.finished != false) _progress.value = null }

    /** Count what an import would do — the confirm step's numbers. */
    fun plan(treeUri: Uri): Plan? {
        val root = DocumentFile.fromTreeUri(context, treeUri) ?: return null
        var notes = 0; var drawers = 0; var files = 0; var bytes = 0L
        fun walk(dir: DocumentFile, depth: Int) {
            if (depth > 24) return
            dir.listFiles().forEach { f ->
                val name = f.name ?: return@forEach
                if (VaultNotes.isHidden(name)) return@forEach
                when {
                    f.isDirectory -> { drawers++; walk(f, depth + 1) }
                    name.endsWith(".md", ignoreCase = true) -> { notes++; bytes += f.length() }
                    else -> { files++; bytes += f.length() }
                }
            }
        }
        walk(root, 0)
        return Plan(notes, drawers, files, bytes, root.name ?: "Vault")
    }

    fun start(treeUri: Uri, destination: Destination) {
        if (_progress.value?.finished == false) return
        _progress.value = Progress("preparing", 0, 0)
        scope.launch {
            runCatching { run(treeUri, destination) }
                .onFailure { e ->
                    _progress.value = (_progress.value ?: Progress("failed", 0, 0))
                        .copy(finished = true, error = com.eumeter.app.domain.plainError(e))
                }
        }
    }

    private suspend fun run(treeUri: Uri, destination: Destination) {
        val root = DocumentFile.fromTreeUri(context, treeUri) ?: error("Folder not readable")
        val plan = plan(treeUri) ?: error("Folder not readable")
        val total = plan.notes + plan.drawers + plan.files
        var p = Progress("importing", 0, total)
        _progress.value = p
        val newDrawerIds = mutableListOf<Long>()

        // Where it all goes: the root drawer and the record it belongs to.
        val (rootDrawer, roomUid) = when (destination) {
            is Destination.IntoDrawer -> {
                val d = drawerDao.getByUid(destination.drawerUid) ?: error("Drawer not found")
                val cab = RoomSyncSupport.cabinetOf(d.uid, drawerDao.getLive())
                d to cab?.roomUid
            }
            is Destination.NewCabinet -> {
                val ru = destination.roomId?.let { roomDao.getRoomById(it)?.uid }
                val id = drawerDao.insert(
                    DrawerEntity(name = uniqueSibling(destination.name, null, ru), parentUid = null, roomUid = ru, createdAt = System.currentTimeMillis()),
                )
                newDrawerIds += id
                drawerDao.getById(id)!! to ru
            }
            is Destination.NewRoom -> {
                val roomId = roomDao.insertRoom(
                    RoomEntity(
                        // Sessions OFF, explicitly: absent means on (legacy).
                        name = com.eumeter.common.RoomNames.free(destination.name, null, destination.parentRoomUid, RoomSyncSupport.named(roomDao.getAllRoomsForBackup())), config = "{\"requireSession\":false}", createdAt = System.currentTimeMillis(),
                        parentRoomUid = destination.parentRoomUid,
                    ),
                )
                val room = roomDao.getRoomById(roomId)!!
                // The room's door on the surface the import was asked from — home.
                val placement = SurfacePlacement(panelRepository.observePanelsWithMetrics().first().map { pwm ->
                    com.eumeter.app.data.local.entity.PanelEntity(
                        id = pwm.panel.id, gridCol = pwm.panel.gridCol, gridRow = pwm.panel.gridRow,
                        gridColSpan = pwm.panel.gridColSpan, gridRowSpan = pwm.panel.gridRowSpan,
                        gridPage = pwm.panel.gridPage, parentPanelId = pwm.panel.parentPanelId,
                        roomId = pwm.panel.roomId, drawerUid = pwm.panel.drawerUid,
                    )
                })
                val (col, row) = placement.claim2x2(Surface.HOME)
                panelRepository.insertPanel(
                    Panel(
                        gridCol = col, gridRow = row, gridColSpan = 2, gridRowSpan = 2,
                        displayConfig = JSONObject().put("roomDoorFor", roomId).put("panelName", room.name).toString(),
                    ),
                    emptyList(),
                )
                // The vault becomes ONE cabinet in the room, named after
                // the vault (§16: no forced default cabinet; the room's
                // home is the top of its tree).
                val cabId = drawerDao.insert(
                    DrawerEntity(
                        name = destination.name, parentUid = null, roomUid = room.uid,
                        createdAt = System.currentTimeMillis(),
                    ),
                )
                newDrawerIds += cabId
                drawerDao.getById(cabId)!! to room.uid
            }
        }

        val takenNames = metricRepository.observeAll().first().map { it.name.lowercase() }.toMutableSet()
        val storageRoot = settings.storageFolderUri.first()
            ?.let { runCatching { DocumentFile.fromTreeUri(context, Uri.parse(it)) }.getOrNull() }
        var filesNotCopied = 0

        suspend fun importDir(src: DocumentFile, drawer: DrawerEntity, depth: Int) {
            if (depth > 24) return
            val live = drawerDao.getLive()
            val existingNotes = metricRepository.observeAll().first()
                .filter { Filing.drawerUidOf(it.config) == drawer.uid && !it.isArchived }
                .map { it.name.lowercase() }.toSet()
            // The on-disk folder for this drawer, created lazily for attachments.
            var destDir: DocumentFile? = null
            fun dest(): DocumentFile? {
                destDir?.let { return it }
                val base = storageRoot ?: return null
                val segs = CabinetFolders.segments(drawer.uid, live) ?: return null
                var cur = base
                for (seg in segs) {
                    cur = cur.findFile(seg)?.takeIf { it.isDirectory } ?: cur.createDirectory(seg) ?: return null
                }
                destDir = cur
                return cur
            }
            for (child in src.listFiles()) {
                val name = child.name ?: continue
                if (VaultNotes.isHidden(name)) continue
                when {
                    child.isDirectory -> {
                        val sub = live.firstOrNull { it.parentUid == drawer.uid && it.name.equals(name, ignoreCase = true) }
                            ?: run {
                                val id = drawerDao.insert(
                                    DrawerEntity(name = name, parentUid = drawer.uid, roomUid = null, createdAt = System.currentTimeMillis()),
                                )
                                newDrawerIds += id
                                p = p.copy(drawers = p.drawers + 1)
                                drawerDao.getById(id)!!
                            }
                        p = p.copy(done = p.done + 1); _progress.value = p
                        importDir(child, sub, depth + 1)
                    }
                    name.endsWith(".md", ignoreCase = true) -> {
                        val noteName = VaultNotes.noteName(name)
                        if (noteName.lowercase() in existingNotes) {
                            p = p.copy(done = p.done + 1, skippedNotes = p.skippedNotes + 1); _progress.value = p
                            continue
                        }
                        val text = runCatching {
                            context.contentResolver.openInputStream(child.uri)?.use { it.readBytes().toString(Charsets.UTF_8) }
                        }.getOrNull() ?: ""
                        var finalName = noteName.ifBlank { "note" }
                        var n = 2
                        while (finalName.lowercase() in takenNames) finalName = "$noteName ·${n++}"
                        takenNames += finalName.lowercase()
                        val type = if (VaultNotes.isTodo(text)) Metric.InputType.TODO else Metric.InputType.NOTE
                        val metricId = metricRepository.insertMetric(
                            Metric(
                                name = finalName, inputType = type,
                                // The text we read, recorded so an untouched
                                // note is recognised later and its ORIGINAL
                                // file left exactly as it is — no
                                // re-rendering, no frontmatter, no traffic
                                // (VaultNotes.isPristine).
                                config = org.json.JSONObject(Filing.file("{}", drawer.uid))
                                    .put(VaultNotes.IMPORTED_SIG_KEY, VaultNotes.importSignature(text))
                                    .toString(),
                                tags = VaultNotes.tagsCsv(text),
                                editLockMode = Metric.EditLockMode.ALWAYS_EDITABLE,
                                createdAt = System.currentTimeMillis(),
                            ),
                        )
                        metricRepository.insertEntry(
                            MetricEntry(
                                metricId = metricId,
                                timestamp = child.lastModified().takeIf { it > 0 } ?: System.currentTimeMillis(),
                                valueText = text,
                                uid = SyncStamp.newUid(),
                            ),
                        )
                        p = p.copy(done = p.done + 1, notes = p.notes + 1); _progress.value = p
                    }
                    else -> {
                        val d = dest()
                        if (d == null) { filesNotCopied++ }
                        else if (d.findFile(name) == null) {
                            val mime = mimeFor(name)
                            val out = d.createFile(mime, name)
                            if (out == null) filesNotCopied++ else runCatching {
                                context.contentResolver.openInputStream(child.uri)?.use { input ->
                                    context.contentResolver.openOutputStream(out.uri)?.use { input.copyTo(it) }
                                }
                            }.onFailure { filesNotCopied++ }
                        }
                        p = p.copy(done = p.done + 1, files = p.files + 1, filesNotCopied = filesNotCopied); _progress.value = p
                    }
                }
            }
        }
        importDir(root, rootDrawer, 0)

        _progress.value = p.copy(phase = "placing")
        runCatching { repairCabinets(newDrawerIds = newDrawerIds) }
        runCatching { quickPush.request("vault-import") }
        _progress.value = p.copy(phase = "done", finished = true)
        @Suppress("UNUSED_VARIABLE") val unused = roomUid
    }

    private suspend fun uniqueSibling(name: String, parentUid: String?, roomUid: String?): String {
        val siblings = drawerDao.getLive().filter { it.parentUid == parentUid && (parentUid != null || it.roomUid == roomUid) }
        var finalName = name.trim().ifBlank { "Vault" }
        var n = 2
        while (siblings.any { it.name.equals(finalName, ignoreCase = true) }) finalName = "${name.trim()} ·${n++}"
        return finalName
    }

    companion object {
        fun mimeFor(name: String): String = when (name.substringAfterLast('.', "").lowercase()) {
            "md" -> "text/markdown"; "txt" -> "text/plain"; "json" -> "application/json"
            "csv" -> "text/csv"; "pdf" -> "application/pdf"
            "png" -> "image/png"; "jpg", "jpeg" -> "image/jpeg"; "gif" -> "image/gif"; "webp" -> "image/webp"
            "svg" -> "image/svg+xml"
            "m4a" -> "audio/mp4"; "mp3" -> "audio/mpeg"; "ogg" -> "audio/ogg"; "wav" -> "audio/x-wav"
            "mp4" -> "video/mp4"
            else -> "application/octet-stream"
        }
    }
}
