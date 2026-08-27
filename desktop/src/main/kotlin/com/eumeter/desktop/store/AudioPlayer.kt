package com.eumeter.desktop.store

import java.io.File
import java.io.RandomAccessFile
import javax.sound.sampled.AudioFormat
import javax.sound.sampled.AudioSystem
import javax.sound.sampled.SourceDataLine
import kotlin.concurrent.thread
import net.sourceforge.jaad.aac.Decoder
import net.sourceforge.jaad.aac.SampleBuffer
import net.sourceforge.jaad.mp4.MP4Container
import net.sourceforge.jaad.mp4.api.AudioTrack

/**
 * Playback of recordings from ANY device.
 *
 * Cross-device is the whole point here and it is not free: the phone records
 * AAC in an .m4a, and javax.sound.sampled reads only WAVE, AU and AIFF. So
 * without a decoder the desktop can play back exactly what it recorded
 * itself and nothing that arrived over sync — which is the opposite of a
 * shared record.
 *
 * Two paths, chosen by what the file actually is:
 *  - WAV/AU/AIFF (the desktop's own takes) go straight through the JDK.
 *  - M4A/AAC (the phone's takes) are decoded frame by frame with jaad.
 *
 * The MP4 path deliberately uses RandomAccessFile rather than a stream. The
 * phone writes its `moov` box at the END of the file, so a sequential reader
 * hits "movie box at end of file, need random access" and fails — which is
 * precisely how every phone recording failed before this.
 */
class AudioPlayer {

    @Volatile
    private var line: SourceDataLine? = null

    @Volatile
    private var worker: Thread? = null

    @Volatile
    var isPlaying: Boolean = false
        private set

    /** Total length of the take being played, 0 when unknown. */
    @Volatile
    var durationMs: Long = 0L
        private set

    /**
     * How far in we are.
     *
     * Read from the line's own frame position rather than a wall clock, so
     * it reflects what has actually been HEARD — a clock keeps running while
     * the buffer drains or the device stalls, and a progress bar that
     * outruns the sound is worse than none.
     */
    fun positionMs(): Long {
        val l = line ?: return 0L
        val f = l.format
        if (f.frameRate <= 0f) return 0L
        return (l.longFramePosition * 1000L / f.frameRate.toLong())
            .coerceAtMost(if (durationMs > 0) durationMs else Long.MAX_VALUE)
    }

    /** 0..1 through the take, for a progress bar. */
    fun progress(): Float {
        val total = durationMs
        if (total <= 0L) return 0f
        return (positionMs().toFloat() / total).coerceIn(0f, 1f)
    }

    /** Whether this file can be played at all, without starting playback. */
    fun canPlay(file: File): Boolean = when {
        !file.isFile -> false
        file.isAacContainer() -> runCatching { file.aacTrack() != null }.getOrDefault(false)
        else -> runCatching { AudioSystem.getAudioInputStream(file).close(); true }
            .getOrDefault(false)
    }

    /**
     * Play [file], calling [onFinished] when it ends or fails.
     *
     * Returns false when the file cannot be opened at all, so the caller can
     * say so rather than showing a progress bar that never moves.
     */
    fun play(file: File, onFinished: () -> Unit = {}): Boolean {
        stop()
        if (!file.isFile) return false
        return runCatching {
            if (file.isAacContainer()) playAac(file, onFinished) else playPcm(file, onFinished)
        }.getOrElse { false }
    }

    fun stop() {
        isPlaying = false
        durationMs = 0L
        runCatching { line?.stop() }
        runCatching { line?.flush() }
        runCatching { line?.close() }
        line = null
        worker?.join(1_000)
        worker = null
    }

    // ── PCM containers the JDK understands ──────────────────────────────

    private fun playPcm(file: File, onFinished: () -> Unit): Boolean {
        val stream = AudioSystem.getAudioInputStream(file)
        // Decode to plain signed PCM when the container holds something
        // else (e.g. µ-law), so one output path serves every input.
        val source = stream.format
        val target = AudioFormat(
            AudioFormat.Encoding.PCM_SIGNED,
            source.sampleRate, 16, source.channels,
            source.channels * 2, source.sampleRate, false,
        )
        val pcm = if (AudioSystem.isConversionSupported(target, source)) {
            AudioSystem.getAudioInputStream(target, stream)
        } else stream

        val out = AudioSystem.getSourceDataLine(pcm.format).apply { open(pcm.format); start() }
        line = out
        durationMs = if (pcm.frameLength > 0 && pcm.format.frameRate > 0f) {
            (pcm.frameLength * 1000L / pcm.format.frameRate.toLong())
        } else 0L
        isPlaying = true
        worker = thread(name = "eumeter-playback", isDaemon = true) {
            runCatching {
                val buf = ByteArray(8 * 1024)
                while (isPlaying) {
                    val n = pcm.read(buf)
                    if (n < 0) break
                    out.write(buf, 0, n)
                }
                if (isPlaying) out.drain()
            }
            runCatching { pcm.close() }
            finish(onFinished)
        }
        return true
    }

    // ── AAC in MP4, as the phone writes it ──────────────────────────────

    private fun playAac(file: File, onFinished: () -> Unit): Boolean {
        if (!file.hasMp4Signature()) return false
        val raf = RandomAccessFile(file, "r")
        val movie = MP4Container(raf).movie ?: run { raf.close(); return false }
        val track = movie.tracks?.filterIsInstance<AudioTrack>()?.firstOrNull()
            ?: run { raf.close(); return false }

        val decoder = Decoder(track.decoderSpecificInfo)
        val buffer = SampleBuffer()
        // Decode the first frame to learn the real output format — the
        // container's declared rate can differ from what the decoder emits.
        if (!track.hasMoreFrames()) { raf.close(); return false }
        decoder.decodeFrame(track.readNextFrame().data, buffer)

        val format = AudioFormat(
            buffer.sampleRate.toFloat(), buffer.bitsPerSample, buffer.channels,
            true, buffer.isBigEndian,
        )
        val out = AudioSystem.getSourceDataLine(format).apply { open(format); start() }
        line = out
        // The movie header carries the length; the track does not.
        durationMs = runCatching { (movie.duration * 1000.0).toLong() }.getOrDefault(0L)
        isPlaying = true
        worker = thread(name = "eumeter-playback", isDaemon = true) {
            runCatching {
                out.write(buffer.data, 0, buffer.data.size)
                while (isPlaying && track.hasMoreFrames()) {
                    decoder.decodeFrame(track.readNextFrame().data, buffer)
                    out.write(buffer.data, 0, buffer.data.size)
                }
                if (isPlaying) out.drain()
            }
            runCatching { raf.close() }
            finish(onFinished)
        }
        return true
    }

    private fun finish(onFinished: () -> Unit) {
        isPlaying = false
        runCatching { line?.close() }
        line = null
        onFinished()
    }
}

/** MP4-family containers hold the phone's AAC; extension is enough here
 *  because these files are ours, written by our own recorders. */
internal fun File.isAacContainer(): Boolean =
    extension.lowercase() in setOf("m4a", "mp4", "aac", "3gp")

/**
 * Does this file actually begin with an MP4 `ftyp` box?
 *
 * Checked BEFORE handing anything to the MP4 parser, which walks
 * box-by-box using each box's declared size: on a file that is not really
 * MP4 those sizes are garbage, and the walk can crawl through the whole
 * file instead of failing. A truncated or mislabelled recording would then
 * hang playback rather than report itself unplayable. Four bytes of size
 * plus the literal "ftyp" is the whole check.
 */
private fun File.hasMp4Signature(): Boolean = runCatching {
    RandomAccessFile(this, "r").use { raf ->
        if (raf.length() < 12) return@use false
        val header = ByteArray(8)
        raf.readFully(header)
        header[4] == 'f'.code.toByte() && header[5] == 't'.code.toByte() &&
            header[6] == 'y'.code.toByte() && header[7] == 'p'.code.toByte()
    }
}.getOrDefault(false)

/** The audio track of an MP4, or null when the file holds none. Opens and
 *  closes its own handle, so callers can ask without owning a stream. */
internal fun File.aacTrack(): AudioTrack? = runCatching {
    if (!hasMp4Signature()) return null
    RandomAccessFile(this, "r").use { raf ->
        MP4Container(raf).movie?.tracks?.filterIsInstance<AudioTrack>()?.firstOrNull()
    }
}.getOrNull()
