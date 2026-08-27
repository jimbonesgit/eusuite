package com.eumeter.desktop.store

import java.io.File
import javax.sound.sampled.AudioFileFormat
import javax.sound.sampled.AudioFormat
import javax.sound.sampled.AudioSystem
import javax.sound.sampled.TargetDataLine
import kotlin.concurrent.thread

/**
 * Voice capture on the desktop.
 *
 * Laptops and desktops have microphones, so audio is a first-class capture
 * here rather than a phone-only one. The Android side records through
 * MediaRecorder; this uses javax.sound.sampled, which is in the JDK and
 * needs no extra dependency.
 *
 * WAV, not the phone's compressed format: the JDK writes WAV natively and
 * transcoding would mean pulling in a codec library for no benefit the user
 * can hear. The recording is a file in the folder's `audio/` directory
 * either way, and BACKUP_SPEC's `audioFile` reference does not care about
 * container.
 *
 * Recording runs on its own thread and writes straight to disk, so a long
 * take cannot exhaust memory and an abrupt exit leaves a playable file
 * rather than nothing.
 */
class AudioRecorder {

    /** 44.1kHz mono 16-bit — voice-note quality, universally supported. */
    private val format = AudioFormat(44_100f, 16, 1, true, false)

    private var line: TargetDataLine? = null
    private var worker: Thread? = null

    @Volatile
    private var startedAtMs: Long = 0L

    @Volatile
    var isRecording: Boolean = false
        private set

    /** True when this machine has an input device that can record [format]. */
    fun isSupported(): Boolean =
        runCatching { AudioSystem.isLineSupported(javax.sound.sampled.DataLine.Info(TargetDataLine::class.java, format)) }
            .getOrDefault(false)

    /** Milliseconds captured so far, 0 when idle. */
    fun elapsedMs(): Long =
        if (isRecording) System.currentTimeMillis() - startedAtMs else 0L

    /**
     * Begin recording into [target], creating parent directories.
     *
     * Returns false when no microphone is available or the line is refused —
     * the caller should say so rather than presenting a dead recording UI.
     */
    fun start(target: File): Boolean {
        if (isRecording) return false
        return runCatching {
            target.parentFile?.mkdirs()
            val info = javax.sound.sampled.DataLine.Info(TargetDataLine::class.java, format)
            val opened = (AudioSystem.getLine(info) as TargetDataLine).apply {
                open(format)
                start()
            }
            line = opened
            startedAtMs = System.currentTimeMillis()
            isRecording = true
            worker = thread(name = "eumeter-audio", isDaemon = true) {
                runCatching {
                    AudioSystem.write(
                        javax.sound.sampled.AudioInputStream(opened),
                        AudioFileFormat.Type.WAVE,
                        target,
                    )
                }
            }
            true
        }.getOrElse {
            cleanup()
            false
        }
    }

    /**
     * Stop and finalise the file. Returns how long was captured, or null if
     * nothing was recording.
     */
    fun stop(): Long? {
        if (!isRecording) return null
        val durationMs = elapsedMs()
        // Closing the line ends the AudioSystem.write stream, which flushes
        // and closes the WAV — join so the caller sees a complete file.
        cleanup()
        worker?.join(2_000)
        worker = null
        return durationMs
    }

    private fun cleanup() {
        isRecording = false
        runCatching { line?.stop() }
        runCatching { line?.close() }
        line = null
    }
}
