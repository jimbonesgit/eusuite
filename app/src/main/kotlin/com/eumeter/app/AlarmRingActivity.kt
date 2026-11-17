package com.eumeter.app

import androidx.compose.ui.text.style.TextOverflow
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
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
 * its message, one big Off (the response — its latency is the data), the
 * snooze choices, and a quiet "no response" that writes the ring off as
 * missed. It closes itself the moment nothing is ringing — answered here,
 * from the notification, or from the panel.
 */
@AndroidEntryPoint
class AlarmRingActivity : ComponentActivity() {

    @Inject lateinit var alarmEngine: AlarmEngine
    @Inject lateinit var metricRepository: MetricRepository
    @Inject lateinit var settings: SettingsDataStore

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

                Box(
                    Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).safeDrawingPadding(),
                ) {
                    if (fire != null) Column(
                        modifier = Modifier.fillMaxSize().padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier.padding(top = 48.dp),
                        ) {
                            Icon(
                                Icons.Outlined.Alarm, contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(48.dp),
                            )
                            Spacer(Modifier.height(16.dp))
                            Text(
                                java.text.SimpleDateFormat("HH:mm", java.util.Locale.getDefault())
                                    .format(java.util.Date(now)),
                                fontSize = 72.sp, fontWeight = FontWeight.Light,
                                color = MaterialTheme.colorScheme.onBackground,
                            )
                            Text(
                                name,
                                style = MaterialTheme.typography.headlineSmall,
                                textAlign = TextAlign.Center,
                                color = MaterialTheme.colorScheme.onBackground,
                            )
                            message?.takeIf { it.isNotBlank() }?.let {
                                Spacer(Modifier.height(12.dp))
                                Text(
                                    it,
                                    style = MaterialTheme.typography.bodyLarge,
                                    textAlign = TextAlign.Center,
                                    color = MaterialTheme.colorScheme.onBackground,
                                )
                            }
                            Spacer(Modifier.height(8.dp))
                            Text(
                                if (snoozedTill != null) "snoozed until " +
                                    java.text.SimpleDateFormat("HH:mm", java.util.Locale.getDefault())
                                        .format(java.util.Date(snoozedTill))
                                else if (fire.timer) "${fire.timeLabel} timer finished" + (fire.soundTitle?.let { " · $it" } ?: "")
                                else "rang ${fire.timeLabel}" + (fire.soundTitle?.let { " · $it" } ?: ""),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            if (snoozes.isNotEmpty() && snoozedTill == null) {
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    // Equal shares, one line each: three
                                    // "Snooze 10m" side by side wrapped to two
                                    // lines on a narrow phone.
                                    snoozes.take(3).forEach { mins ->
                                        OutlinedButton(
                                            onClick = {
                                                lifecycleScope.launch(Dispatchers.IO) { alarmEngine.snooze(fire.metricId, mins) }
                                                finish()
                                            },
                                            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                                            modifier = Modifier.weight(1f, fill = false),
                                        ) { Text("Snooze ${mins}m", maxLines = 1, softWrap = false) }
                                    }
                                }
                                Spacer(Modifier.height(16.dp))
                            }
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
                            // ends by OFF or a snooze, nothing else; writing
                            // a ring off is offered only once it is snoozed
                            // and silent.
                            if (!fire.timer && snoozedTill != null) TextButton(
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
