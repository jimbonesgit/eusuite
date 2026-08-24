package com.eumeter.app.data.audio

import android.content.Context
import android.media.MediaRecorder
import android.net.Uri
import android.os.Build
import android.os.ParcelFileDescriptor
import androidx.documentfile.provider.DocumentFile
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Process-owned audio recording session. Recording MUST NOT live inside a
 * composable: when the screen locks, the activity stops and Android cuts
 * microphone access for backgrounded apps — the old sheet-owned recorder kept
 * "recording" a dead stream and silently lost everything captured after the
 * screen went dark. This controller (a) holds the MediaRecorder in a
 * singleton that survives sheet dismissal and navigation, (b) runs a
 * microphone-type foreground service for the whole session so the OS keeps
 * the mic alive with the screen off, and (c) listens for recorder errors and
 * finalizes the file instead of pretending nothing happened — captured audio
 * is salvaged and the UI says so.
 */
@Singleton
class AudioRecorderController @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    enum class Phase { IDLE, RECORDING, PAUSED }

    data class State(
        val phase          : Phase  = Phase.IDLE,
        val path           : String = "",
        /** Wall-clock start of the current running segment (RECORDING only). */
        val segmentStartMs : Long   = 0L,
        /** Completed (paused-out) recording time in this session. */
        val accumulatedMs  : Long   = 0L,
        /** The recorder died mid-session (error/interruption). The file was
         *  finalized and kept — accumulatedMs of audio is safe — but resume
         *  will start a fresh file. */
        val interrupted    : Boolean = false,
    )

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    private var recorder: MediaRecorder? = null
    private var pfd: ParcelFileDescriptor? = null

    /** Total captured so far in this session, including the running segment. */
    fun currentTotalMs(): Long = _state.value.let { s ->
        s.accumulatedMs +
            if (s.phase == Phase.RECORDING) System.currentTimeMillis() - s.segmentStartMs else 0L
    }

    /** Begins a NEW session (no-op returning false if one is already live). */
    @Synchronized
    fun start(storageFolderUri: String?): Boolean {
        if (recorder != null) return false
        val ts = System.currentTimeMillis()
        // Readable, name-sortable filename from birth — dates in NAMES are
        // trustworthy where file mtimes (updates/copies/dedups) are not.
        val baseName = java.text.SimpleDateFormat("yyyy-MM-dd_HHmmss", java.util.Locale.ROOT)
            .format(java.util.Date(ts))
        val mr = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) MediaRecorder(context)
        else @Suppress("DEPRECATION") MediaRecorder()
        mr.setAudioSource(MediaRecorder.AudioSource.MIC)
        mr.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
        mr.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)

        val folderUri = storageFolderUri?.let { runCatching { Uri.parse(it) }.getOrNull() }
        var newPath: String
        var newPfd: ParcelFileDescriptor? = null
        if (folderUri != null) {
            val root     = DocumentFile.fromTreeUri(context, folderUri)
            val audioDir = root?.findFile("audio") ?: root?.createDirectory("audio")
            val docUri   = audioDir?.createFile("audio/mp4", "$baseName.m4a")?.uri
            newPfd = docUri?.let {
                runCatching { context.contentResolver.openFileDescriptor(it, "w") }.getOrNull()
            }
            if (newPfd == null || docUri == null) {
                mr.release()
                return false
            }
            newPath = docUri.toString()
            mr.setOutputFile(newPfd.fileDescriptor)
        } else {
            val file = File(context.getExternalFilesDir(null), "$baseName.m4a")
            newPath = file.absolutePath
            mr.setOutputFile(file.absolutePath)
        }
        // A dying recorder (codec error, resource loss) must surface, not
        // silently continue as a dead stream.
        mr.setOnErrorListener { _, _, _ -> onRecorderDied() }

        return try {
            mr.prepare()
            mr.start()
            recorder = mr
            pfd      = newPfd
            _state.value = State(Phase.RECORDING, newPath, System.currentTimeMillis(), 0L)
            RecordingService.start(context)
            true
        } catch (_: Exception) {
            newPfd?.close()
            mr.release()
            false
        }
    }

    @Synchronized
    fun pause() {
        val s = _state.value
        if (s.phase != Phase.RECORDING) return
        runCatching { recorder?.pause() }
        _state.value = s.copy(
            phase         = Phase.PAUSED,
            accumulatedMs = s.accumulatedMs + (System.currentTimeMillis() - s.segmentStartMs),
        )
    }

    /** Resumes a live paused session. False when there is no live recorder
     *  (idle, or the session was interrupted) — callers start fresh instead. */
    @Synchronized
    fun resume(): Boolean {
        val r = recorder ?: return false
        val s = _state.value
        if (s.phase != Phase.PAUSED) return false
        runCatching { r.resume() }.onFailure { return false }
        _state.value = s.copy(phase = Phase.RECORDING, segmentStartMs = System.currentTimeMillis())
        return true
    }

    /** Finalizes and releases. Returns (path, capturedMs) of the session, or
     *  null if nothing was ever recorded. The file is KEPT. */
    @Synchronized
    fun stopAndRelease(): Pair<String, Long>? {
        val s = _state.value
        if (s.phase == Phase.IDLE) return null
        val total = currentTotalMs()
        releaseRecorder()
        _state.value = State()
        RecordingService.stop(context)
        return if (s.path.isEmpty()) null else s.path to total
    }

    /** Stops, releases and DELETES the session's file. */
    @Synchronized
    fun discardAndDelete() {
        val path = _state.value.path
        releaseRecorder()
        _state.value = State()
        RecordingService.stop(context)
        if (path.isNotEmpty()) deleteAudioFile(path)
    }

    private fun releaseRecorder() {
        recorder?.let {
            try { it.stop() } catch (_: Exception) {}
            it.release()
        }
        pfd?.let { runCatching { it.close() } }
        recorder = null
        pfd      = null
    }

    @Synchronized
    private fun onRecorderDied() {
        val s = _state.value
        if (s.phase == Phase.IDLE) return
        val total = currentTotalMs()
        releaseRecorder()   // try{stop} finalizes whatever the codec flushed
        RecordingService.stop(context)
        _state.value = State(
            phase         = Phase.PAUSED,
            path          = s.path,
            accumulatedMs = total,
            interrupted   = true,
        )
    }

    /** SAF documents need DocumentsContract; plain File paths delete directly. */
    fun deleteAudioFile(path: String) {
        if (path.startsWith("content://")) {
            runCatching {
                android.provider.DocumentsContract.deleteDocument(
                    context.contentResolver, Uri.parse(path),
                )
            }
        } else {
            File(path).takeIf { it.exists() }?.delete()
        }
    }
}
