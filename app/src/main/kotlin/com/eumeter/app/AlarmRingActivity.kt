package com.eumeter.app

import androidx.compose.ui.text.style.TextOverflow
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalDensity
import com.eumeter.app.ui.alarm.RingChoice
import com.eumeter.app.ui.alarm.RingChoiceField
import kotlinx.coroutines.withContext
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Alarm
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.lifecycleScope
import com.eumeter.app.data.local.SettingsDataStore
import com.eumeter.app.data.time.AlarmEngine
import com.eumeter.app.domain.repository.MetricRepository
import com.eumeter.app.ui.theme.EumeterTheme
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * THE RINGING ALARM, as an alarm clock shows it (Jim, 2026-09-24:
 * "alarms are alarms — pop up past the lock screen, above whatever you are
 * doing … act like a real normal alarm app"). The notification's full-screen
 * intent opens this over the lock screen and wakes the display; with the
 * phone in use Android shows the notification as a heads-up instead, and a
 * tap on it lands here. It used to open the main app on the home grid, where
 * the ring was one small panel to hunt for.
 *
 * One screen for whatever is ringing right now: the name, the time it rang,
 * its message, and the bell to drag onto Off (the response — its latency is
 * the data) or onto a snooze. WHILE IT SOUNDS NOTHING IS A TAP (Jim,
 * 2026-11-17: a stray half-asleep tap ended his alarm): the choice is the
 * bell let go inside a hole (ui/alarm/RingChoice), Back and the volume keys
 * do nothing, and the screen stays until the choice is made — it closes
 * itself the moment nothing is ringing. Snoozed and silent, it keeps plain
 * buttons: Off, and a quiet "no response" that writes the ring off.
 */
@AndroidEntryPoint
class AlarmRingActivity : ComponentActivity() {

    @Inject lateinit var alarmEngine: AlarmEngine
    @Inject lateinit var metricRepository: MetricRepository
    @Inject lateinit var settings: SettingsDataStore

    /** A ring is sounding on this screen right now (set as it is drawn). */
    private var soundingNow = false
    /** Going up shows the hint: Back or a volume key pressed while it sounds. */
    private val hintNudge = mutableIntStateOf(0)

    /**
     * A HARDWARE KEY MUST NOT END OR HUSH A RING BY ACCIDENT. Nothing in
     * eumeter maps a key (or a flip, or a shake) to Off or Snooze. The one
     * thing keys could do while this screen is up is turn the alarm volume
     * down under a hand that is only holding the phone — so while a ring
     * sounds the volume keys are taken here and do nothing but show the
     * hint. Power only turns the screen off; the ring goes on (the service
     * owns it) and this screen is what comes back.
     */
    override fun dispatchKeyEvent(event: android.view.KeyEvent): Boolean {
        if (soundingNow) when (event.keyCode) {
            android.view.KeyEvent.KEYCODE_VOLUME_DOWN,
            android.view.KeyEvent.KEYCODE_VOLUME_UP,
            android.view.KeyEvent.KEYCODE_VOLUME_MUTE -> {
                if (event.action == android.view.KeyEvent.ACTION_DOWN && event.repeatCount == 0) hintNudge.intValue++
                return true
            }
        }
        return super.dispatchKeyEvent(event)
    }

    override fun onResume() {
        super.onResume()
        inFront = true
        // Back on screen: the "come back" notice has done its work.
        com.eumeter.app.data.time.cancelRingReturnNotification(this)
    }

    override fun onPause() {
        // Nothing here silences a ring or closes the screen: leaving with
        // Home, or the screen going off, leaves the alarm ringing.
        inFront = false
        super.onPause()
    }

    companion object {
        /** The ring screen is the thing on screen, in this process. */
        @Volatile var inFront = false
            private set

        /** Bring the ring screen to the front. Works wherever Android lets
         *  eumeter start an activity (it is in front, or was a moment ago). */
        fun show(context: android.content.Context) {
            runCatching {
                context.startActivity(
                    android.content.Intent(context, AlarmRingActivity::class.java)
                        .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK),
                )
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setShowWhenLocked(true)
        setTurnScreenOn(true)
        window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContent {
            val isDark by settings.isDarkTheme.collectAsState(initial = true)
            val accentHex by settings.themeColorHex.collectAsState(initial = null)
            EumeterTheme(darkTheme = isDark, accentHex = accentHex) {
                val fires by alarmEngine.pendingFires.collectAsState()
                var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
                LaunchedEffect(Unit) { while (true) { now = System.currentTimeMillis(); delay(1_000L) } }
                // The newest ring is the one on screen; several at once
                // are answered one after another. A snoozed one waits
                // behind anything ringing: what is sounding is what Off
                // has to reach.
                val fire = fires.values.filter { (it.snoozedUntil ?: 0L) <= now }.maxByOrNull { it.firedAt }
                    ?: fires.values.maxByOrNull { it.firedAt }
                // Opened from the snoozed notification, this is not a ring:
                // it says when the ring comes back and keeps the ways to
                // end it. The snooze choices belong to a ring.
                val snoozedTill = fire?.snoozedUntil?.takeIf { it > now }
                var seen by remember { mutableStateOf(false) }
                LaunchedEffect(fire == null) {
                    if (fire != null) seen = true
                    // Nothing ringing (answered elsewhere, or opened late):
                    // give a restore of pending rings a moment, then go.
                    else { delay(if (seen) 0L else 4_000L); if (alarmEngine.pendingFires.value.isEmpty()) finish() }
                }
                // THE SCREEN IS UP, SO THE APP IS IN FRONT: if the ring it
                // shows is not sounding — the service refused from the
                // background, killed, never started — start it from here,
                // where Android lets it (Jim, 2026-10-27: the screen with
                // no sound). Once per shown ring; the engine declines when
                // something is already playing or the ring has timed out.
                LaunchedEffect(fire?.metricId, snoozedTill == null) {
                    val id = fire?.metricId ?: return@LaunchedEffect
                    if (snoozedTill != null) return@LaunchedEffect
                    delay(1_500L)
                    kotlinx.coroutines.withContext(Dispatchers.IO) { alarmEngine.ringIfSilent(id) }
                }
                var name by remember(fire?.metricId) { mutableStateOf("Alarm") }
                var message by remember(fire?.metricId) { mutableStateOf<String?>(null) }
                var snoozes by remember(fire?.metricId) { mutableStateOf<List<Int>>(emptyList()) }
                LaunchedEffect(fire?.metricId) {
                    val id = fire?.metricId ?: return@LaunchedEffect
                    metricRepository.getMetricById(id)?.let { m ->
                        name = m.name.ifBlank { if (fire.timer) "Timer" else "Alarm" }
                        // A timer's ring has no message or snooze of its own.
                        message = if (fire.timer) null else com.eumeter.ui.time.alarmMessage(m.config)
                        snoozes = if (fire.timer) emptyList() else com.eumeter.ui.time.alarmSnoozeMinutes(m.config)
                    }
                }

                // SOUNDING = a ring that is neither answered nor snoozed. While
                // it sounds the screen stays and nothing ends it but the bell
                // let go in a hole (RingChoiceField): Back and the volume keys
                // do nothing and bring the hint.
                val sounding = fire != null && snoozedTill == null
                SideEffect { soundingNow = sounding }
                BackHandler(enabled = sounding) { hintNudge.intValue++ }
                // The choice just made here, until the screen closes or the
                // next ring takes it: the field stays as it is, inert, so the
                // snoozed state's tap controls never flash up under a finger
                // that has only just let go.
                var choiceMade by remember(fire?.metricId, fire?.snoozeTimes?.size) { mutableStateOf<Int?>(null) }
                var hintShown by remember(fire?.metricId) { mutableStateOf(false) }
                val choose: (Int) -> Unit = { choice ->
                    val id = fire?.metricId
                    if (id != null && choiceMade == null) {
                        choiceMade = choice
                        lifecycleScope.launch {
                            withContext(Dispatchers.IO) {
                                if (choice == RingChoice.OFF) alarmEngine.respond(id) else alarmEngine.snooze(id, choice)
                            }
                            // Off closes the screen when nothing is left (above).
                            // A snooze closes it too — unless another alarm is
                            // sounding, which then takes the screen.
                            delay(250L)
                            val t = System.currentTimeMillis()
                            if (alarmEngine.pendingFires.value.values.none { (it.snoozedUntil ?: 0L) <= t }) finish()
                        }
                    }
                }

                BoxWithConstraints(
                    Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).safeDrawingPadding(),
                ) {
                    val fontScale = LocalDensity.current.fontScale
                    val wide = maxWidth > maxHeight && maxWidth >= 560.dp
                    val ringing = sounding || choiceMade != null
                    // What rang: the time now, the name, its message, when it rang.
                    val head: @Composable (roomy: Boolean, modifier: Modifier) -> Unit = { roomy, modifier ->
                        if (fire != null) Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center,
                            modifier = modifier.verticalScroll(rememberScrollState()),
                        ) {
                            if (roomy) {
                                Icon(
                                    Icons.Outlined.Alarm, contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(48.dp),
                                )
                                Spacer(Modifier.height(16.dp))
                            }
                            Text(
                                java.text.SimpleDateFormat("HH:mm", java.util.Locale.getDefault())
                                    .format(java.util.Date(now)),
                                fontSize = if (roomy) 72.sp else 56.sp, fontWeight = FontWeight.Light,
                                color = MaterialTheme.colorScheme.onBackground,
                                maxLines = 1, softWrap = false,
                            )
                            Text(
                                name,
                                style = if (roomy) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.titleLarge,
                                textAlign = TextAlign.Center,
                                color = MaterialTheme.colorScheme.onBackground,
                            )
                            message?.takeIf { it.isNotBlank() }?.let {
                                Spacer(Modifier.height(if (roomy) 12.dp else 4.dp))
                                Text(
                                    it,
                                    style = MaterialTheme.typography.bodyLarge,
                                    textAlign = TextAlign.Center,
                                    color = MaterialTheme.colorScheme.onBackground,
                                )
                            }
                            Spacer(Modifier.height(if (roomy) 8.dp else 4.dp))
                            Text(
                                if (snoozedTill != null) "snoozed until " +
                                    java.text.SimpleDateFormat("HH:mm", java.util.Locale.getDefault())
                                        .format(java.util.Date(snoozedTill))
                                else if (fire.timer) "${fire.timeLabel} timer finished" + (fire.soundTitle?.let { " · $it" } ?: "")
                                else "rang ${fire.timeLabel}" + (fire.soundTitle?.let { " · $it" } ?: ""),
                                style = MaterialTheme.typography.labelMedium,
                                textAlign = TextAlign.Center,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    // The hint's words: quiet until needed, their room always
                    // kept so nothing jumps when they come.
                    val hintLine: @Composable (Modifier) -> Unit = { modifier ->
                        val a by animateFloatAsState(if (hintShown && choiceMade == null) 1f else 0f, label = "hint")
                        Text(
                            RingChoice.hintLine(snoozes.take(3).size),
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = FontWeight.Medium,
                            textAlign = TextAlign.Center,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = modifier.alpha(a),
                        )
                    }
                    val field: @Composable (Modifier) -> Unit = { modifier ->
                        if (fire != null) key(fire.metricId, fire.snoozeTimes.size) {
                            RingChoiceField(
                                snoozes = snoozes,
                                nudge = hintNudge.intValue,
                                onHint = { hintShown = it },
                                onChoice = choose,
                                modifier = modifier,
                            )
                        }
                    }
                    if (fire != null && ringing && wide) Row(
                        Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 8.dp),
                    ) {
                        // On its side: what rang on the left, the bell and
                        // its holes on the right.
                        Column(
                            Modifier.weight(1f).fillMaxHeight().padding(end = 16.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            head(false, Modifier.weight(1f).fillMaxWidth())
                            hintLine(Modifier.fillMaxWidth().padding(top = 4.dp))
                        }
                        field(Modifier.width((this@BoxWithConstraints.maxWidth * 0.58f).coerceIn(420.dp, 560.dp)).fillMaxHeight())
                    } else if (fire != null && ringing) Column(
                        modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        // The field takes what it needs to keep every hole a
                        // real drag away; what rang has the rest, and scrolls
                        // if a long message does not fit.
                        val scale = fontScale.coerceIn(1f, 1.5f)
                        val n = snoozes.take(3).size
                        val least = (if (n > 0) 380f else 220f) + 44f * (scale - 1f)
                        val best = if (n > 0) 470f else 330f
                        val all = this@BoxWithConstraints.maxHeight.value - 16f
                        val hintRoom = 30f * fontScale
                        val fieldH = (all - hintRoom - 230f * fontScale).coerceIn(least, best)
                            .coerceAtMost((all - hintRoom - 72f).coerceAtLeast(160f))
                        head(all - hintRoom - fieldH >= 270f * fontScale, Modifier.weight(1f).fillMaxWidth())
                        hintLine(Modifier.fillMaxWidth().padding(vertical = 2.dp))
                        field(Modifier.fillMaxWidth().height(fieldH.dp))
                    } else if (fire != null) Column(
                        modifier = Modifier.fillMaxSize().padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.SpaceBetween,
                    ) {
                        // SNOOZED AND SILENT (opened from the snoozed
                        // notification): nothing is sounding, so these stay
                        // plain buttons, as they were.
                        head(true, Modifier.weight(1f).fillMaxWidth().padding(top = 24.dp))
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Button(
                                onClick = {
                                    lifecycleScope.launch(Dispatchers.IO) { alarmEngine.respond(fire.metricId) }
                                },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = MaterialTheme.colorScheme.error,
                                    contentColor = MaterialTheme.colorScheme.onError,
                                ),
                                shape = MaterialTheme.shapes.large,
                                modifier = Modifier.fillMaxWidth().heightIn(min = 72.dp),
                            ) { Text("OFF", style = MaterialTheme.typography.headlineSmall, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis) }
                            Spacer(Modifier.height(8.dp))
                            // A timer has no "no response" to log: Off ends it.
                            // NEVER WHILE IT SOUNDS (2026-11-17): this small
                            // button sat right under OFF, and one stray
                            // half-asleep tap 4 s into a snooze's ring ended
                            // the alarm for good ("written off by hand" in
                            // the alarm log) — Jim woke an hour late sure
                            // the snooze had never rung. A sounding alarm
                            // ends by the bell dragged onto Off or a snooze,
                            // nothing else; writing a ring off is offered
                            // only once it is snoozed and silent.
                            if (!fire.timer) TextButton(
                                onClick = {
                                    lifecycleScope.launch(Dispatchers.IO) { alarmEngine.dismissAsMissed(fire.metricId) }
                                },
                            ) {
                                Text(
                                    "Log as no response",
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
