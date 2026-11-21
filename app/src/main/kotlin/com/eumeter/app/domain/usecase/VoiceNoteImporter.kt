package com.eumeter.app.domain.usecase

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import androidx.documentfile.provider.DocumentFile
import com.eumeter.app.data.audio.AudioFiles
import com.eumeter.app.data.local.SettingsDataStore
import com.eumeter.app.data.local.dao.AudioDao
import com.eumeter.app.data.local.entity.AudioEntity
import com.eumeter.app.domain.currentTzId
import com.eumeter.app.domain.currentTzOffsetMin
import com.eumeter.app.domain.sync.VoiceNoteTimes
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.TimeZone
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Voice notes recorded somewhere else, brought into the record one by
 * one: each picked file is COPIED into the record's audio folder — the
 * place a fresh recording lands, under the name a fresh recording would
 * have had at that moment — and registered as an ordinary audio row at
 * the time the person confirmed. The originals are never moved, renamed
 * or deleted.
 *
 * [inspect] only reads; nothing is written until [start], which is handed
 * the rows exactly as the person left them in the confirm step.
 *
 * Runs in its own scope so leaving the screen never abandons an import
 * half-way; the screen watches [progress].
 */
@Singleton
class VoiceNoteImporter @Inject constructor(
    @ApplicationContext private val context: Context,
    private val audioDao: AudioDao,
    private val settings: SettingsDataStore,
    private val quickPush: QuickPushUseCase,
) {
    /** Where a file's proposed time came from — shown, so the person knows what to check. */
    enum class TimeSource { RECORDING, FILE_NAME, FILE_NAME_DATE, FILE_DATE, NONE }

    /** A picked file as found: its length and the best guess at when it was recorded. */
    data class Picked(
        val uri: Uri,
        val name: String,
        val durationMs: Long,
        val timestamp: Long,
        val source: TimeSource,
    )

    /** A file as confirmed: the time, note and tags the person settled on. */
    data class Item(
        val uri: Uri,
        val name: String,
        val durationMs: Long,
        val timestamp: Long,
        val text: String?,
        val tags: String?,
    )

    data class Progress(
        val done: Int,
        val total: Int,
        val imported: Int = 0,
        val alreadyHere: Int = 0,
        /** Names of the files that could not be copied; the rest went in. */
        val notCopied: List<String> = emptyList(),
        val finished: Boolean = false,
        val error: String? = null,
    )

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _progress = MutableStateFlow<Progress?>(null)
    val progress: StateFlow<Progress?> = _progress.asStateFlow()

    fun clear() { if (_progress.value?.finished != false) _progress.value = null }

    /** Read each file's name, length and date. Writes nothing. */
    suspend fun inspect(uris: List<Uri>): List<Picked> = withContext(Dispatchers.IO) {
        val zone = TimeZone.getDefault()
        uris.distinct().map { uri ->
            val name = displayName(uri)
            var durationMs = 0L
            var tagged: Long? = null
            val mmr = MediaMetadataRetriever()
            runCatching {
                mmr.setDataSource(context, uri)
                durationMs = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
                tagged = VoiceNoteTimes.fromContainerDate(mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DATE))
            }
            runCatching { mmr.release() }
            // The recording's own date first; a copy keeps it where the
            // file's modified time does not. Then the name, then the
            // modified time — the weakest, reset by every copy and sync.
            val named = VoiceNoteTimes.fromFileName(name, zone)
            val modified = runCatching { DocumentFile.fromSingleUri(context, uri)?.lastModified() }.getOrNull()
                ?.takeIf { it > 0 }
            val (ts, source) = when {
                tagged != null -> tagged!! to TimeSource.RECORDING
                named != null -> named.timestamp to
                    (if (named.hasTime) TimeSource.FILE_NAME else TimeSource.FILE_NAME_DATE)
                modified != null -> modified to TimeSource.FILE_DATE
                else -> System.currentTimeMillis() to TimeSource.NONE
            }
            Picked(uri, name, durationMs, ts, source)
        }
    }

    fun start(items: List<Item>) {
        if (_progress.value?.finished == false) return
        _progress.value = Progress(0, items.size)
        scope.launch {
            runCatching { run(items) }
                .onFailure { e ->
                    _progress.value = (_progress.value ?: Progress(0, items.size))
                        .copy(finished = true, error = com.eumeter.app.domain.plainError(e))
                }
        }
    }

    private suspend fun run(items: List<Item>) {
        var p = Progress(0, items.size)
        _progress.value = p
        val storageFolderUri = settings.storageFolderUri.first()
        val taken = AudioFiles.takenNames(context, storageFolderUri).toMutableSet()
        // "Already imported" is the same moment and the same length. Live
        // rows only: picking a file again after deleting its recording is
        // asking for it back.
        val here = audioDao.observeAll().first().mapTo(HashSet()) { it.timestamp to it.durationMs }

        for (item in items) {
            if ((item.timestamp to item.durationMs) in here) {
                p = p.copy(done = p.done + 1, alreadyHere = p.alreadyHere + 1); _progress.value = p
                continue
            }
            // The recorder's own pattern, from the CONFIRMED time, so the
            // folder reads as one run of recordings whatever they were
            // called where they came from.
            val ext = extensionOf(item)
            val base = AudioFiles.baseName(item.timestamp)
            var fileName = "$base.$ext"
            var n = 2
            while (fileName.lowercase() in taken) fileName = "$base-${n++}.$ext"

            val path = copyIn(item.uri, storageFolderUri, fileName, ext)
            if (path == null) {
                p = p.copy(done = p.done + 1, notCopied = p.notCopied + item.name); _progress.value = p
                continue
            }
            taken += fileName.lowercase()
            audioDao.insert(
                AudioEntity(
                    filePath = path,
                    durationMs = item.durationMs,
                    timestamp = item.timestamp,
                    tags = item.tags?.trim()?.ifBlank { null },
                    text = item.text?.trim()?.ifBlank { null },
                    // The offset the zone had at the recorded moment, not now's.
                    tzOffsetMin = currentTzOffsetMin(item.timestamp),
                    tzId = currentTzId(),
                ),
            )
            here += item.timestamp to item.durationMs
            p = p.copy(done = p.done + 1, imported = p.imported + 1); _progress.value = p
        }

        if (p.imported > 0) runCatching { quickPush.request("voice-import") }
        _progress.value = p.copy(finished = true)
    }

    /** The stored path of the copy, or null — with nothing left behind — when it could not be made. */
    private fun copyIn(source: Uri, storageFolderUri: String?, fileName: String, ext: String): String? {
        // The type the provider itself derives from the extension: given
        // any other, it renames the file to match ("x.ogg.m4a").
        val mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: "application/octet-stream"
        val created = runCatching { AudioFiles.create(context, storageFolderUri, fileName, mime) }.getOrNull()
            ?: return null
        val copied = runCatching {
            context.contentResolver.openInputStream(source)?.use { input ->
                val out = if (created.uri != null) context.contentResolver.openOutputStream(created.uri, "w")
                else File(created.path).outputStream()
                out?.use { input.copyTo(it) }
            }
        }.getOrNull()
        if (copied == null || copied <= 0L) {
            AudioFiles.delete(context, created.path)
            return null
        }
        return created.path
    }

    private fun displayName(uri: Uri): String =
        runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        }.getOrNull()?.takeIf { it.isNotBlank() } ?: uri.lastPathSegment?.substringAfterLast('/') ?: "recording"

    /** The original's extension; failing that, the one its type implies. */
    private fun extensionOf(item: Item): String {
        val fromName = item.name.substringAfterLast('.', "").lowercase()
        if (fromName.isNotEmpty() && fromName.length <= 5 && fromName.all { it.isLetterOrDigit() }) return fromName
        val type = runCatching { context.contentResolver.getType(item.uri) }.getOrNull()
        return type?.let { MimeTypeMap.getSingleton().getExtensionFromMimeType(it) } ?: "m4a"
    }
}
