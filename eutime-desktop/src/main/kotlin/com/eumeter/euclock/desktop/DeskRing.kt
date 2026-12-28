package com.eumeter.euclock.desktop

import com.eumeter.euclock.core.Beat
import com.eumeter.euclock.core.OwnRing
import com.eumeter.euclock.core.TickSound
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import javax.sound.sampled.AudioFormat
import javax.sound.sampled.AudioSystem

/**
 * THE RING ON THE COMPUTER (Jim, 2026-12-28: alarms must ring). An alarm or
 * timer of eutime's own that comes due SOUNDS: four beeps and a rest, round
 * and round through this computer's sound output, until **Off** in eutime's
 * window, or for the phone's hour ([OwnRing.MAX_RING_MS]). The beeps are the
 * metronome's own ([Beat.tick]); no sound file. It rings while eutime runs:
 * a closed eutime is not running and rings nothing, and the editor says so.
 *
 * [play] writes one round to the sound output and is asked again while it
 * rings (a test hands in its own).
 */
class DeskRing(private val play: ((ShortArray, () -> Boolean) -> Unit)? = null) {
    /** What is ringing, in words; null while nothing rings. */
    private val _ringing = MutableStateFlow<String?>(null)
    val ringing: StateFlow<String?> = _ringing
    /** Said under the ring when this computer gave no sound output. */
    private val _problem = MutableStateFlow<String?>(null)
    val problem: StateFlow<String?> = _problem
    @Volatile private var thread: Thread? = null

    @Synchronized fun ring(what: String) {
        _ringing.value = what
        if (thread != null) return
        _problem.value = null
        val until = System.currentTimeMillis() + OwnRing.MAX_RING_MS
        lateinit var me: Thread
        me = Thread({
            val going = { thread === me && System.currentTimeMillis() < until }
            try { if (play != null) play.invoke(ROUND, going) else speaker(ROUND, going) } catch (e: Exception) { _problem.value = "No sound output could be opened on this computer." }
            // rang its hour out unanswered: silent, and no longer said to be ringing
            synchronized(this) { if (thread === me) { thread = null; if (_problem.value == null) _ringing.value = null } }
        }, "eutime-ring").apply { isDaemon = true }
        thread = me
        me.start()
    }

    @Synchronized fun off() { thread = null; _ringing.value = null; _problem.value = null }

    companion object {
        /** One round: four beeps 140 ms apart, then a rest; 1.2 s in all (the phone's timer beeps have this shape). */
        val ROUND: ShortArray by lazy {
            val beep = Beat.tick(TickSound.BEEP)
            ShortArray(Beat.RATE * 12 / 10).also { out ->
                for (k in 0 until 4) for (i in beep.indices) out[k * Beat.RATE * 14 / 100 + i] = (beep[i] * Short.MAX_VALUE).toInt().toShort()
            }
        }

        /** [round] again and again into this computer's sound output while [going] (16-bit, one channel, as the metronome's). */
        private fun speaker(round: ShortArray, going: () -> Boolean) {
            val format = AudioFormat(Beat.RATE.toFloat(), 16, 1, true, false)
            val bytes = ByteArray(round.size * 2)
            for (i in round.indices) { val v = round[i].toInt(); bytes[2 * i] = v.toByte(); bytes[2 * i + 1] = (v shr 8).toByte() }
            AudioSystem.getSourceDataLine(format).use { line ->
                line.open(format, Beat.RATE / 10 * 2)
                line.start()
                val step = Beat.RATE / 10 * 2          // a tenth of a second at a time: Off is heard at once
                while (going()) { var at = 0; while (at < bytes.size && going()) { at += line.write(bytes, at, minOf(step, bytes.size - at)) } }
                line.flush()
            }
        }
    }
}
