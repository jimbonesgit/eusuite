package com.eumeter.euclock

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.KeyEvent
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.eumeter.look.EuFamily
import com.eumeter.ui.phone.RingFace
import com.eumeter.ui.phone.RingScreen
import com.eumeter.ui.phone.ringClock
import com.eumeter.ui.time.RingChoice
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/**
 * THE RING SCREEN of euclock's own engine (only where euclock rings alone):
 * over the lock screen, the screen turned on and kept on. Since 2026-11-21
 * the face is THE FAMILY'S ONE RING SCREEN (ui-core/src/phone RingScreen,
 * the very one eumeter shows): the clock, what is ringing, and the bell
 * dragged onto Off or a snooze — nothing ends a sounding ring by a tap, and
 * Back and the volume keys only bring the hint. Before, euclock alone had
 * buttons (Off, Snooze n min, and a "Log as no response" right under them
 * while it sounded — the stray tap eumeter's screen was rebuilt against on
 * 2026-11-17), so someone who installed eumeter later met a different ring.
 *
 * ONLY THE FACE CHANGED: what a choice does is as it was (the sound stopped
 * at once by RingService.stop, then the engine's off / snooze off the main
 * thread). Shown, it checks the ring is actually sounding and starts it
 * again if not (OwnEngine.guard). It closes when nothing is left ringing.
 */
class RingActivity : ComponentActivity() {
    /** A ring is sounding on this screen right now (set as it is drawn). */
    private var soundingNow = false
    /** Going up shows the hint: Back or a volume key pressed while it sounds. */
    private val hintNudge = mutableIntStateOf(0)

    /** A hardware key must not hush a ring by accident (eumeter's rule): the volume keys are taken while it sounds, and only bring the hint. */
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (soundingNow) when (event.keyCode) {
            KeyEvent.KEYCODE_VOLUME_DOWN, KeyEvent.KEYCODE_VOLUME_UP, KeyEvent.KEYCODE_VOLUME_MUTE -> {
                if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) hintNudge.intValue++
                return true
            }
        }
        return super.dispatchKeyEvent(event)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setShowWhenLocked(true)
        setTurnScreenOn(true)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val engine = OwnEngine.get(this)
        setContent {
            EuFamily(dark = true) {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    val book by engine.book.collectAsState()
                    val ringing = book.rings.filter { it.snoozedUntil == null }
                    LaunchedEffect(ringing.isEmpty()) { if (ringing.isEmpty()) finish() }
                    LaunchedEffect(ringing.map { it.id }) { withContext(Dispatchers.IO) { ringing.forEach { engine.guard(it.id) } } }
                    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
                    LaunchedEffect(Unit) { while (true) { now = System.currentTimeMillis(); delay(1_000L) } }
                    val r = ringing.firstOrNull()
                    val sounding = r != null
                    SideEffect { soundingNow = sounding }
                    BackHandler(enabled = sounding) { hintNudge.intValue++ }
                    if (r == null) return@Surface
                    val alarm = book.alarm(r.id)
                    val title = if (r.timer) book.timer(r.id)?.name?.ifBlank { null } ?: "Timer"
                        else alarm?.name?.ifBlank { null } ?: ("Alarm " + (alarm?.times?.firstOrNull()?.hhmm ?: ""))
                    val face = RingFace(
                        id = r.id, round = r.snoozes.size, name = title.trim(),
                        message = if (r.timer) null else alarm?.message,
                        status = if (r.timer) "Time is up" else "rang " + ringClock(r.firedAt),
                        snoozes = if (r.timer) emptyList() else alarm?.snooze.orEmpty(),
                        sounding = true, timer = r.timer,
                    )
                    val off = { RingService.stop(this@RingActivity); Thread { engine.off(r.id) }.start() }
                    RingScreen(
                        face = face, now = now, nudge = hintNudge.intValue,
                        onChoice = { choice ->
                            RingService.stop(this@RingActivity)
                            if (choice == RingChoice.OFF) Thread { engine.off(r.id) }.start()
                            else Thread { engine.snooze(r.id, choice) }.start()
                        },
                        onOff = { off() },
                        // Never shown: this screen holds only sounding rings
                        // (a snoozed one waits in its notification).
                        onNoResponse = null,
                    )
                }
            }
        }
    }

    companion object {
        fun show(ctx: Context) {
            runCatching { ctx.startActivity(Intent(ctx, RingActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)) }
        }
    }
}
