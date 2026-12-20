package com.eumeter.eustudio.desktop

import com.eumeter.eustudio.Engine
import javax.sound.midi.MidiDevice
import javax.sound.midi.MidiMessage
import javax.sound.midi.MidiSystem
import javax.sound.midi.Receiver
import javax.sound.midi.Sequencer
import javax.sound.midi.ShortMessage
import javax.sound.midi.Synthesizer
import javax.sound.sampled.AudioFormat
import javax.sound.sampled.AudioSystem
import javax.sound.sampled.SourceDataLine
import javax.sound.sampled.TargetDataLine

/**
 * THE WAY OUT TO THE SPEAKERS: one thread that asks the engine for the next
 * few hundredths of a second and hands them to the system's output line,
 * for as long as a project is open. The engine never waits; this thread
 * waits on the line.
 */
class AudioOut(private val engine: Engine) : com.eumeter.eustudio.studio.SoundOut {
    @Volatile private var thread: Thread? = null
    /** Why there is no sound, when there is none (no output device, or it is taken). */
    @Volatile override var trouble: String? = null
        private set

    @Synchronized override fun start() {
        if (thread != null) return
        trouble = null
        val t = Thread({
            var line: SourceDataLine? = null
            try {
                val format = AudioFormat(engine.sampleRate.toFloat(), 16, 2, true, false)
                line = AudioSystem.getSourceDataLine(format)
                // about a twentieth of a second held ahead: little enough that a key answers at once, enough not to stutter
                line.open(format, FRAMES * 4 * 8)
                line.start()
                trouble = null
                val floats = FloatArray(FRAMES * 2)
                val bytes = ByteArray(FRAMES * 4)
                while (thread === Thread.currentThread()) {
                    engine.render(floats, FRAMES)
                    var b = 0
                    for (i in 0 until FRAMES * 2) {
                        val v = (floats[i] * 32767f).toInt().coerceIn(-32768, 32767)
                        bytes[b++] = v.toByte(); bytes[b++] = (v shr 8).toByte()
                    }
                    line.write(bytes, 0, bytes.size)
                }
            } catch (e: Exception) {
                trouble = "No sound: " + (e.message ?: e.javaClass.simpleName)
            } catch (e: LinkageError) {
                trouble = "No sound: " + (e.message ?: e.javaClass.simpleName)
            } finally {
                runCatching { line?.stop(); line?.close() }
                // so that the next Play tries again (until 2026-12-20 a line that failed once left the window silent until it was closed)
                if (thread === Thread.currentThread()) thread = null
            }
        }, "eustudio-audio")
        t.isDaemon = true
        t.priority = Thread.MAX_PRIORITY
        thread = t
        t.start()
    }

    override fun stop() { thread = null }

    private companion object { const val FRAMES = 256 }
}

/** The microphone: records one take at a time into memory, and says how loud it is hearing. */
class Mic(private val sampleRate: Int = 44100) : com.eumeter.eustudio.studio.MicIn {
    @Volatile private var thread: Thread? = null
    private var take = FloatArray(sampleRate * 10)
    @Volatile var frames = 0
        private set
    /** The loudest sample of the last moment, 0..1: the meter. */
    @Volatile override var level = 0f
        private set
    @Volatile override var trouble: String? = null
        private set

    override val recording: Boolean get() = thread != null
    override val seconds: Double get() = frames.toDouble() / sampleRate

    override fun start() {
        if (thread != null) return
        frames = 0; trouble = null; level = 0f
        val t = Thread({
            var line: TargetDataLine? = null
            try {
                val format = AudioFormat(sampleRate.toFloat(), 16, 1, true, false)
                line = AudioSystem.getTargetDataLine(format)
                line.open(format, 4096)
                line.start()
                val bytes = ByteArray(1024)
                while (thread === Thread.currentThread() && frames < sampleRate * MOST_SECONDS) {
                    val n = line.read(bytes, 0, bytes.size)
                    if (n <= 0) continue
                    var top = 0f
                    synchronized(this) {
                        if (frames + n / 2 > take.size) take = take.copyOf(take.size * 2)
                        var i = 0
                        while (i + 1 < n) {
                            val v = ((bytes[i].toInt() and 0xFF) or (bytes[i + 1].toInt() shl 8)) / 32768f
                            take[frames++] = v
                            if (v > top) top = v else if (-v > top) top = -v
                            i += 2
                        }
                    }
                    level = top
                }
            } catch (e: Exception) {
                trouble = "No microphone: " + (e.message ?: e.javaClass.simpleName)
            } catch (e: LinkageError) {
                trouble = "No microphone: " + (e.message ?: e.javaClass.simpleName)
            } finally {
                runCatching { line?.stop(); line?.close() }
                level = 0f
                if (thread === Thread.currentThread()) thread = null
            }
        }, "eustudio-mic")
        t.isDaemon = true
        thread = t
        t.start()
    }

    /** Stops and gives what was recorded. */
    override fun stop(): FloatArray {
        val t = thread
        thread = null
        runCatching { t?.join(500) }
        return synchronized(this) { take.copyOf(frames) }
    }

    private companion object { const val MOST_SECONDS = 600 }
}

/**
 * MIDI IN: every device the system offers that sends notes (a keyboard, a
 * pad) is listened to; a key going down or up is passed on. Nothing is sent
 * out, and no software synthesiser of the system's is used.
 */
class MidiIn(private val onNote: (pitch: Int, velocity: Float, down: Boolean) -> Unit) : com.eumeter.eustudio.studio.MidiDoor {
    private val open = ArrayList<MidiDevice>()

    /** Opens what is there now (closing what was open) and gives the devices' names. Slow on some systems: not for the window's thread. */
    @Synchronized
    override fun look(): List<String> {
        close()
        val names = ArrayList<String>()
        for (info in runCatching { MidiSystem.getMidiDeviceInfo() }.getOrDefault(emptyArray())) {
            try {
                val d = MidiSystem.getMidiDevice(info)
                if (d is Sequencer || d is Synthesizer || d.maxTransmitters == 0) continue
                d.open()
                d.transmitter.receiver = object : Receiver {
                    override fun send(m: MidiMessage, timeStamp: Long) {
                        if (m !is ShortMessage) return
                        when (m.command) {
                            // a note-on with no force is how many keyboards say note-off
                            ShortMessage.NOTE_ON -> onNote(m.data1, m.data2 / 127f, m.data2 > 0)
                            ShortMessage.NOTE_OFF -> onNote(m.data1, 0f, false)
                        }
                    }
                    override fun close() {}
                }
                open += d
                names += info.name
            } catch (_: Exception) { /* taken by another program, or gone: the next one */ }
        }
        return names
    }

    @Synchronized
    override fun close() {
        for (d in open) runCatching { d.close() }
        open.clear()
    }
}
