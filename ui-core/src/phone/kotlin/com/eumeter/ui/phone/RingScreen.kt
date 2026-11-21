package com.eumeter.ui.phone

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Alarm
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.eumeter.ui.time.RingChoice

/**
 * What the ring screen shows of the ring on it. [id] and [round] say which
 * ring and which of its rounds (a snooze's return is a new round): a new
 * pair is a fresh field, so a choice made for one round never carries over.
 */
data class RingFace(
    val id: Any,
    val round: Int,
    /** "Wake up", "Timer". */
    val name: String,
    /** The alarm's own message, if it has one. */
    val message: String?,
    /** The quiet line under it: "rang 07:00 · Birdsong", "5 min timer finished", "snoozed until 07:10". */
    val status: String,
    /** The snooze lengths offered (minutes; only the first three are drawn). Empty for a timer. */
    val snoozes: List<Int>,
    /** It is sounding now (false: snoozed and silent, opened from its notification). */
    val sounding: Boolean,
    /** A countdown's ring (no "no response" to write off). */
    val timer: Boolean,
)

/** "07:10": the ring screen's clock and times. */
fun ringClock(at: Long): String = java.text.SimpleDateFormat("HH:mm", java.util.Locale.getDefault()).format(java.util.Date(at))

/**
 * THE FAMILY'S RING SCREEN (moved here from eumeter's AlarmRingActivity,
 * 2026-11-21, so euclock ringing alone shows the very same one: someone who
 * installs eumeter later meets no different ring). ONLY THE FACE: whoever
 * shows it keeps the sounding — the service, the engine, the guard that
 * starts a silent ring again, Back and the volume keys — and is told the
 * choice through [onChoice].
 *
 * One screen for the ring on it: the time now, the name, its message, the
 * status line, and the bell to drag onto Off (the response — its latency is
 * the data) or onto a snooze. WHILE IT SOUNDS NOTHING IS A TAP (Jim,
 * 2026-11-17: a stray half-asleep tap ended his alarm): the choice is the
 * bell let go inside a hole ([RingChoiceField]); [onChoice] is called once
 * per ring round, with [RingChoice.OFF] or the snooze's minutes. Snoozed and
 * silent, it keeps plain buttons: Off ([onOff]), and a quiet "no response"
 * that writes the ring off ([onNoResponse]; never for a timer, never while
 * it sounds).
 *
 * [nudge] going up (Back, a volume key, pressed while it sounds) shows the hint.
 */
@Composable
fun RingScreen(
    face: RingFace?,
    now: Long,
    nudge: Int,
    onChoice: (Int) -> Unit,
    onOff: () -> Unit,
    onNoResponse: (() -> Unit)?,
) {
    // The choice just made here, until the screen closes or the next ring
    // takes it: the field stays as it is, inert, so the snoozed state's tap
    // controls never flash up under a finger that has only just let go.
    var choiceMade by remember(face?.id, face?.round) { mutableStateOf<Int?>(null) }
    var hintShown by remember(face?.id) { mutableStateOf(false) }
    val choose: (Int) -> Unit = { choice ->
        if (face != null && choiceMade == null) {
            choiceMade = choice
            onChoice(choice)
        }
    }
    val sounding = face != null && face.sounding
    val snoozes = face?.snoozes.orEmpty()

    BoxWithConstraints(
        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).safeDrawingPadding(),
    ) {
        val fontScale = LocalDensity.current.fontScale
        val wide = maxWidth > maxHeight && maxWidth >= 560.dp
        val ringing = sounding || choiceMade != null
        // What rang: the time now, the name, its message, when it rang.
        val head: @Composable (roomy: Boolean, modifier: Modifier) -> Unit = { roomy, modifier ->
            if (face != null) Column(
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
                    ringClock(now),
                    fontSize = if (roomy) 72.sp else 56.sp, fontWeight = FontWeight.Light,
                    color = MaterialTheme.colorScheme.onBackground,
                    maxLines = 1, softWrap = false,
                )
                Text(
                    face.name,
                    style = if (roomy) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.titleLarge,
                    textAlign = TextAlign.Center,
                    color = MaterialTheme.colorScheme.onBackground,
                )
                face.message?.takeIf { it.isNotBlank() }?.let {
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
                    face.status,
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
            if (face != null) key(face.id, face.round) {
                RingChoiceField(
                    snoozes = snoozes,
                    nudge = nudge,
                    onHint = { hintShown = it },
                    onChoice = choose,
                    modifier = modifier,
                )
            }
        }
        if (face != null && ringing && wide) Row(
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
        } else if (face != null && ringing) Column(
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
        } else if (face != null) Column(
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
                    onClick = onOff,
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
                if (!face.timer && onNoResponse != null) TextButton(onClick = onNoResponse) {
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
