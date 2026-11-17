package com.eumeter.ui.util

import androidx.compose.ui.text.style.TextOverflow
import com.eumeter.ui.files.EuLabel
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

/**
 * THE STRONG CONFIRM (Jim, 2026-11-17): throwing a whole sitting away must
 * be "extra super sure". A tap can never do it — not a first tap, not a
 * second tap landing where the first one did. The destructive act is a
 * HOLD: the button fills while the finger stays down and only a full fill
 * discards; letting go early empties it again. The safe button is the
 * dialog's default and the only one a plain tap can work.
 *
 * The rules live in the pure functions below so they can be tested without
 * a screen; the composable only draws them.
 */
object HoldToDiscard {
    /** How long the finger must stay down. Long enough that it cannot be a
     *  slip or a tap that lingered, short enough not to be a chore. */
    const val HOLD_MS = 1_600L

    /** 0..1 fill for a press that has lasted [heldMs]. */
    fun progress(heldMs: Long, holdMs: Long = HOLD_MS): Float =
        if (holdMs <= 0L) 1f else (heldMs.toFloat() / holdMs).coerceIn(0f, 1f)

    /** Only a press held the WHOLE time confirms; anything shorter is a no. */
    fun confirms(heldMs: Long, holdMs: Long = HOLD_MS): Boolean = heldMs >= holdMs

    /** "1:05", "1:02:03" — the length that is about to be lost. */
    fun length(ms: Long): String {
        val s = (ms.coerceAtLeast(0L)) / 1000
        val h = s / 3600
        val m = (s / 60) % 60
        val sec = s % 60
        return if (h > 0) "%d:%02d:%02d".format(h, m, sec) else "%d:%02d".format(m, sec)
    }
}

/**
 * The dialog. [lost] says plainly what goes (with the length recorded).
 * Dismissing it any way but the completed hold keeps everything.
 */
@Composable
fun HoldToDiscardDialog(
    title: String,
    lost: String,
    keepLabel: String,
    holdLabel: String = "Hold to discard",
    onKeep: () -> Unit,
    onDiscard: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onKeep,
        title = { Text(title) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(lost, style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.height(16.dp))
                HoldButton(label = holdLabel, onHeld = onDiscard)
            }
        },
        // The safe act is the dialog's one ordinary button.
        confirmButton = { FilledTonalButton(onClick = onKeep) { EuLabel(keepLabel) } },
    )
}

@Composable
private fun HoldButton(label: String, onHeld: () -> Unit) {
    val onHeldNow by rememberUpdatedState(onHeld)
    var pressedAtNanos by remember { mutableStateOf<Long?>(null) }
    var pressing by remember { mutableStateOf(false) }
    var fill by remember { mutableFloatStateOf(0f) }
    var tappedOnly by remember { mutableStateOf(false) }
    var done by remember { mutableStateOf(false) }

    LaunchedEffect(pressing) {
        if (!pressing) { fill = 0f; pressedAtNanos = null; return@LaunchedEffect }
        while (pressing && !done) {
            val now = withFrameNanos { it }
            val start = pressedAtNanos ?: now.also { pressedAtNanos = it }
            val heldMs = (now - start) / 1_000_000L
            fill = HoldToDiscard.progress(heldMs)
            if (HoldToDiscard.confirms(heldMs)) {
                done = true
                onHeldNow()
            }
        }
    }

    val danger = MaterialTheme.colorScheme.error
    val shape = RoundedCornerShape(24.dp)
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(48.dp)
            .clip(shape)
            .border(1.dp, danger.copy(alpha = 0.6f), shape)
            .semantics { contentDescription = label }
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false).consume()
                    tappedOnly = false
                    pressing = true
                    // Up, cancel, or the finger sliding off: all let go.
                    waitForUpOrCancellation()?.consume()
                    if (!done) tappedOnly = true
                    pressing = false
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .align(Alignment.CenterStart)
                .fillMaxHeight()
                .fillMaxWidth(fill)
                .background(danger.copy(alpha = 0.35f)),
        )
        Text(
            text = if (tappedOnly && !pressing) "Keep holding to discard" else label,
            color = danger,
            style = MaterialTheme.typography.labelLarge,
            maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis,
        )
    }
}
