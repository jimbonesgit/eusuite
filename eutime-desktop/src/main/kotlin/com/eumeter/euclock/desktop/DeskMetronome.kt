package com.eumeter.euclock.desktop

import com.eumeter.euclock.Metronome
import com.eumeter.euclock.core.Beat
import com.eumeter.euclock.core.MetronomeState
import com.eumeter.euclock.core.TickStream
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import javax.sound.sampled.AudioFormat
import javax.sound.sampled.AudioSystem

/**
 * THE METRONOME ON THE DESKTOP (the phone's page, shared/MetronomeTab.kt):
 * the same ticks (core [TickStream]) written into this computer's sound
 * output, where the system mixes them over whatever else is playing. The
 * ticks are placed by their frame in one continuous stream, so the beat is
 * the sound card's and cannot drift. It runs while eutime is open. The
 * interval and volume last used are kept in eutime's settings here; nothing
 * else is kept.
 */
class DeskMetronome(private val prefs: DeskPrefs) : Metronome {
    private val _state = MutableStateFlow(MetronomeState(micros = prefs.metronomeMicros, volume = prefs.metronomeVolume, sound = com.eumeter.euclock.core.TickSound.of(prefs.metronomeSound)))
    override val state: StateFlow<MetronomeState> = _state
    @Volatile private var stream: TickStream? = null
    @Volatile private var thread: Thread? = null

    @Synchronized override fun start() {
        if (thread != null) return
        val s = _state.value
        val stream = TickStream(Beat.RATE, s.micros, s.volume, s.sound).also { this.stream = it }
        _state.value = s.copy(running = true, problem = null)
        thread = Thread({ play(stream) }, "eutime-metronome").apply { isDaemon = true; priority = Thread.MAX_PRIORITY; start() }
    }

    @Synchronized override fun stop() {
        thread = null; stream = null
        _state.value = _state.value.copy(running = false)
    }

    override fun setInterval(micros: Long) {
        if (!Beat.inRange(micros)) return
        _state.value = _state.value.copy(micros = micros); prefs.metronomeMicros = micros
        stream?.setInterval(micros)
    }

    override fun setSound(sound: com.eumeter.euclock.core.TickSound) {
        _state.value = _state.value.copy(sound = sound); prefs.metronomeSound = sound.key
        stream?.setSound(sound)
    }

    override fun setVolume(volume: Float) {
        val v = volume.coerceIn(0f, 1f)
        _state.value = _state.value.copy(volume = v); prefs.metronomeVolume = v
        stream?.setVolume(v)
    }

    private fun play(stream: TickStream) {
        val me = Thread.currentThread()
        try {
            // 16-bit, one channel, little-endian
            val format = AudioFormat(Beat.RATE.toFloat(), 16, 1, true, false)
            AudioSystem.getSourceDataLine(format).use { line ->
                line.open(format, Beat.RATE / 10 * 2)       // about a tenth of a second: a change is heard at once
                line.start()
                val samples = ShortArray(Beat.RATE / 50)
                val bytes = ByteArray(samples.size * 2)
                while (thread === me) {
                    stream.fill(samples)
                    for (i in samples.indices) { val v = samples[i].toInt(); bytes[2 * i] = v.toByte(); bytes[2 * i + 1] = (v shr 8).toByte() }
                    line.write(bytes, 0, bytes.size)
                }
                line.flush()
            }
        } catch (e: Exception) {
            synchronized(this) {
                if (thread === me) { thread = null; this.stream = null; _state.value = _state.value.copy(running = false, problem = "No sound output could be opened on this computer.") }
            }
        }
    }
}
