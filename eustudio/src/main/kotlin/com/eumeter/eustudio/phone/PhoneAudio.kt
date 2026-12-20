package com.eumeter.eustudio.phone

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.media.midi.MidiDevice
import android.media.midi.MidiDeviceInfo
import android.media.midi.MidiManager
import android.media.midi.MidiOutputPort
import android.media.midi.MidiReceiver
import android.os.Handler
import android.os.Looper
import com.eumeter.eustudio.Engine
import com.eumeter.eustudio.studio.MicIn
import com.eumeter.eustudio.studio.MidiDoor
import com.eumeter.eustudio.studio.SoundOut

/**
 * THE WAY OUT TO THE PHONE'S SPEAKER OR HEADPHONES: one thread that asks the
 * engine for the next few hundredths of a second and writes them to an
 * AudioTrack, for as long as a project is open and the app is in front. The
 * engine never waits; this thread waits on the track (a blocking write).
 */
class PhoneOut(context: Context, private val engine: Engine) : SoundOut {
    @Volatile private var thread: Thread? = null
    @Volatile override var trouble: String? = null
        private set

    private val audio = context.applicationContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager

    override val hushed: String? get() =
        if (runCatching { audio.getStreamVolume(AudioManager.STREAM_MUSIC) }.getOrDefault(1) == 0) "The phone's media volume is at zero: turn it up with the volume keys to hear it" else null

    private var focus: AudioFocusRequest? = null

    /** Other players stop while something sounds here, and this stops when another app or a call takes the sound. No permission is needed for either. */
    override fun claim(onTaken: () -> Unit) {
        if (focus != null) return
        val r = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
            .setOnAudioFocusChangeListener({ change -> if (change == AudioManager.AUDIOFOCUS_LOSS || change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) onTaken() }, Handler(Looper.getMainLooper()))
            .build()
        // refused (a call is going on): it is played all the same, as before; the phone decides what is heard
        if (runCatching { audio.requestAudioFocus(r) }.getOrDefault(AudioManager.AUDIOFOCUS_REQUEST_FAILED) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED) focus = r
    }

    override fun release() { focus?.let { runCatching { audio.abandonAudioFocusRequest(it) } }; focus = null }

    @Synchronized override fun start() {
        if (thread != null) return
        trouble = null
        val t = Thread({
            var track: AudioTrack? = null
            try {
                val rate = engine.sampleRate
                val least = AudioTrack.getMinBufferSize(rate, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_16BIT)
                if (least <= 0) throw IllegalStateException("this phone gives no sound line at $rate Hz")
                track = AudioTrack.Builder()
                    .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
                    .setAudioFormat(AudioFormat.Builder().setSampleRate(rate).setEncoding(AudioFormat.ENCODING_PCM_16BIT).setChannelMask(AudioFormat.CHANNEL_OUT_STEREO).build())
                    // as little held ahead as the phone allows, so a key answers at once
                    .setBufferSizeInBytes(maxOf(least, FRAMES * 4 * 2))
                    .setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY)
                    .setTransferMode(AudioTrack.MODE_STREAM)
                    .build()
                if (track.state != AudioTrack.STATE_INITIALIZED) throw IllegalStateException("the sound line could not be opened")
                track.play()
                trouble = null
                val floats = FloatArray(FRAMES * 2)
                val shorts = ShortArray(FRAMES * 2)
                while (thread === Thread.currentThread()) {
                    engine.render(floats, FRAMES)
                    for (i in 0 until FRAMES * 2) shorts[i] = (floats[i] * 32767f).toInt().coerceIn(-32768, 32767).toShort()
                    if (track.write(shorts, 0, shorts.size) < 0) throw IllegalStateException("the sound line closed")
                }
            } catch (e: Exception) {
                trouble = "No sound: " + (e.message ?: e.javaClass.simpleName)
            } finally {
                runCatching { track?.pause(); track?.flush(); track?.release() }
                if (thread === Thread.currentThread()) thread = null
            }
        }, "eustudio-audio")
        t.isDaemon = true
        t.priority = Thread.MAX_PRIORITY
        thread = t
        t.start()
    }

    override fun stop() { thread = null; release() }

    private companion object { const val FRAMES = 256 }
}

/**
 * THE MICROPHONE: one take at a time, mono, at the engine's rate, kept in
 * memory until the studio makes something of it. [start] is only called once
 * the person has allowed the microphone (MainActivity asks at that moment).
 */
class PhoneMic(private val sampleRate: Int) : MicIn {
    @Volatile private var thread: Thread? = null
    private var take = FloatArray(sampleRate * 10)
    @Volatile private var frames = 0
    @Volatile override var level = 0f
        private set
    @Volatile override var trouble: String? = null
        private set
    override val recording: Boolean get() = thread != null
    override val seconds: Double get() = frames.toDouble() / sampleRate

    @SuppressLint("MissingPermission")      // asked by the activity before this is reached; refused, AudioRecord fails and it is said
    override fun start() {
        if (thread != null) return
        frames = 0; trouble = null; level = 0f
        val t = Thread({
            var rec: AudioRecord? = null
            try {
                val least = AudioRecord.getMinBufferSize(sampleRate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
                if (least <= 0) throw IllegalStateException("this phone's microphone does not record at $sampleRate Hz")
                rec = AudioRecord(MediaRecorder.AudioSource.MIC, sampleRate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(least, 4096))
                if (rec.state != AudioRecord.STATE_INITIALIZED) throw IllegalStateException("the microphone could not be opened (is it allowed for eustudio?)")
                rec.startRecording()
                val buf = ShortArray(1024)
                while (thread === Thread.currentThread()) {
                    val n = rec.read(buf, 0, buf.size)
                    if (n < 0) throw IllegalStateException("the microphone stopped")
                    var top = 0f
                    synchronized(this) {
                        if (frames + n > take.size) {
                            // ten minutes is the most one take holds
                            if (take.size >= sampleRate * MOST_SECONDS) { thread = null; return@synchronized }
                            take = take.copyOf(minOf(take.size * 2, sampleRate * MOST_SECONDS))
                        }
                        val room = minOf(n, take.size - frames)
                        for (i in 0 until room) { val v = buf[i] / 32768f; take[frames + i] = v; top = maxOf(top, Math.abs(v)) }
                        frames += room
                    }
                    level = top
                }
            } catch (e: Exception) {
                trouble = "No microphone: " + (e.message ?: e.javaClass.simpleName)
            } finally {
                runCatching { rec?.stop() }; runCatching { rec?.release() }
                if (thread === Thread.currentThread()) thread = null
                level = 0f
            }
        }, "eustudio-mic")
        t.isDaemon = true
        thread = t
        t.start()
    }

    override fun stop(): FloatArray {
        val t = thread
        thread = null
        runCatching { t?.join(500) }
        return synchronized(this) { take.copyOf(frames) }
    }

    private companion object { const val MOST_SECONDS = 600 }
}

/**
 * A MIDI KEYBOARD ON THE USB SOCKET, through Android's own MIDI (no
 * permission: Android asks the person itself when a device is plugged in
 * that needs it). Bluetooth MIDI is left out: it would need the Bluetooth
 * permissions. Notes only, as on the computer.
 */
class PhoneMidi(context: Context, private val onNote: (pitch: Int, velocity: Float, down: Boolean) -> Unit) : MidiDoor {
    private val app = context.applicationContext
    private val open = ArrayList<MidiDevice>()
    private val ports = ArrayList<MidiOutputPort>()
    private val names = ArrayList<String>()

    private val receiver = object : MidiReceiver() {
        override fun onSend(msg: ByteArray, offset: Int, count: Int, timestamp: Long) {
            var i = offset
            val end = offset + count
            while (i < end) {
                val status = msg[i].toInt() and 0xFF
                val kind = status and 0xF0
                if ((kind == 0x90 || kind == 0x80) && i + 2 < end) {
                    val pitch = msg[i + 1].toInt() and 0x7F
                    val vel = msg[i + 2].toInt() and 0x7F
                    if (kind == 0x90 && vel > 0) onNote(pitch, vel / 127f, true) else onNote(pitch, 0f, false)
                    i += 3
                } else if (kind == 0xC0 || kind == 0xD0) i += 2
                else if (status >= 0xF8) i += 1
                else if (status >= 0x80) i += 3
                else i += 1
            }
        }
    }

    @Synchronized override fun look(): List<String> {
        val manager = app.getSystemService(Context.MIDI_SERVICE) as? MidiManager ?: return emptyList()
        if (open.isNotEmpty() || ports.isNotEmpty()) return names.toList()
        @Suppress("DEPRECATION")
        val infos = runCatching { manager.devices }.getOrNull().orEmpty()
        for (info in infos) {
            if (info.type != MidiDeviceInfo.TYPE_USB || info.outputPortCount < 1) continue
            runCatching {
                manager.openDevice(info, { device ->
                    if (device == null) return@openDevice
                    synchronized(this) {
                        open += device
                        device.openOutputPort(0)?.let { port -> port.connect(receiver); ports += port }
                        names += (info.properties.getString(MidiDeviceInfo.PROPERTY_NAME) ?: "MIDI keyboard")
                    }
                }, Handler(Looper.getMainLooper()))
            }
        }
        return names.toList()
    }

    @Synchronized override fun close() {
        ports.forEach { runCatching { it.close() } }; ports.clear()
        open.forEach { runCatching { it.close() } }; open.clear()
        names.clear()
    }
}
