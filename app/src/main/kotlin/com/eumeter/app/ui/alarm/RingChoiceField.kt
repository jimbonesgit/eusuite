package com.eumeter.app.ui.alarm

import android.os.Build
import android.view.HapticFeedbackConstants
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Alarm
import androidx.compose.material.icons.outlined.AlarmOff
import androidx.compose.material.icons.outlined.Snooze
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * THE BALL AND ITS HOLES (rules and geometry: [RingChoice]). The bell, in a
 * filled disc, rests in a drawn seat; Off is a hole in the error colour,
 * each snooze an outlined one, every one named in words and by its icon.
 * The only thing here that calls [onChoice] is letting the bell go inside a
 * hole — or, for someone who cannot drag (TalkBack, switch access), the
 * bell's accessibility actions, which no plain tap can reach.
 *
 * [onHint] says when the hint is showing, so the screen can put its line of
 * words where it has room; the travelling ghost and the arrows are drawn
 * here. [nudge] going up (Back, a volume key) shows the hint.
 */
@Composable
fun RingChoiceField(
    snoozes: List<Int>,
    nudge: Int,
    onHint: (Boolean) -> Unit,
    onChoice: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    BoxWithConstraints(modifier) {
        val density = LocalDensity.current
        val d = density.density
        // The words follow the phone's font size up to half as large again;
        // past that they would no longer fit beside each other.
        val textScale = density.fontScale.coerceIn(1f, 1.5f)
        val layout = remember(maxWidth, maxHeight, snoozes, textScale) {
            RingChoice.layout(maxWidth.value, maxHeight.value, snoozes, textScale)
        }
        val view = LocalView.current
        val scope = rememberCoroutineScope()
        val choose by rememberUpdatedState(onChoice)
        val seat = Offset(layout.seatX * d, layout.seatY * d)

        val pos = remember { Animatable(seat, Offset.VectorConverter) }
        var dragging by remember { mutableStateOf(false) }
        var over by remember { mutableStateOf<Int?>(null) }
        var chosen by remember { mutableStateOf<Int?>(null) }
        var hint by remember { mutableStateOf(false) }
        var tries by remember { mutableIntStateOf(0) }

        // A turned phone lays the field out again: the bell goes to its new seat.
        LaunchedEffect(layout) { if (chosen == null) { dragging = false; over = null; pos.snapTo(seat) } }
        LaunchedEffect(hint) { onHint(hint) }
        LaunchedEffect(nudge) { if (nudge > 0 && chosen == null) hint = true }
        // Nothing done right for a while: say how. Counted afresh after every try.
        LaunchedEffect(tries, layout) {
            val began = System.currentTimeMillis()
            while (chosen == null && !hint) {
                delay(500L)
                if (RingChoice.idleHint(System.currentTimeMillis() - began, dragging)) hint = true
            }
        }

        val amber = MaterialTheme.colorScheme.primary
        val onAmber = MaterialTheme.colorScheme.onPrimary
        val quiet = MaterialTheme.colorScheme.onSurfaceVariant
        val stop = MaterialTheme.colorScheme.error
        val words = MaterialTheme.colorScheme.onBackground

        // The ghost: a faint copy of the bell going from the seat to each hole in turn.
        val ghost = remember { Animatable(0f) }
        var ghostTo by remember { mutableIntStateOf(0) }
        LaunchedEffect(hint, layout) {
            ghost.snapTo(0f)
            if (!hint) return@LaunchedEffect
            var i = 0
            while (true) {
                ghostTo = i % layout.targets.size
                ghost.snapTo(0f)
                ghost.animateTo(1f, tween(1_300))
                delay(450L)
                i++
            }
        }

        Box(
            Modifier
                .matchParentSize()
                .drawBehind {
                    val r = layout.holeRadius * d
                    // The seat: where the bell rests and comes back to.
                    drawCircle(
                        quiet.copy(alpha = 0.55f), r, seat,
                        style = Stroke(2.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 6.dp.toPx()))),
                    )
                    layout.targets.forEach { t ->
                        val c = Offset(t.x * d, t.y * d)
                        val lit = over == t.choice || chosen == t.choice
                        if (t.choice == RingChoice.OFF) {
                            drawCircle(stop.copy(alpha = if (lit) 0.55f else 0.16f), r, c)
                            drawCircle(stop, r, c, style = Stroke((if (lit) 5.dp else 3.dp).toPx()))
                        } else {
                            if (lit) drawCircle(amber.copy(alpha = 0.30f), r, c)
                            drawCircle(if (lit) amber else quiet, r, c, style = Stroke((if (lit) 5.dp else 2.5.dp).toPx()))
                        }
                        if (hint && chosen == null) arrow(seat, c, r, quiet.copy(alpha = 0.8f))
                    }
                    if (hint && chosen == null && ghost.value > 0f) {
                        val t = layout.targets[ghostTo.coerceIn(0, layout.targets.lastIndex)]
                        val f = ghost.value
                        val at = Offset(seat.x + (t.x * d - seat.x) * f, seat.y + (t.y * d - seat.y) * f)
                        // In from nothing, out to nothing: it is a suggestion, not a second bell.
                        val a = 0.38f * min(1f, min(f, 1f - f) * 6f)
                        drawCircle(amber.copy(alpha = a), layout.pieceRadius * d, at)
                    }
                }
                .pointerInput(layout) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        if (chosen != null) return@awaitEachGesture
                        val start = down.position
                        val held = RingChoice.onPiece(layout, start.x / d, start.y / d)
                        var dragged = false
                        // Lifted, as against taken away (the field laid out
                        // again mid-drag): only a lift can be a choice.
                        var released = false
                        var last = seat
                        try {
                            while (true) {
                                val ev = awaitPointerEvent()
                                val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                                if (!ch.pressed) { released = true; break }
                                val delta = ch.position - start
                                if (!dragged && delta.getDistance() > viewConfiguration.touchSlop) {
                                    dragged = true
                                    // A real drag of the bell: the hint has done its work.
                                    if (held) { dragging = true; hint = false }
                                }
                                if (held && dragged) {
                                    val pr = layout.pieceRadius * d
                                    last = Offset(
                                        (seat.x + delta.x).coerceIn(pr, size.width - pr),
                                        (seat.y + delta.y).coerceIn(pr, size.height - pr),
                                    )
                                    scope.launch { pos.snapTo(last) }
                                    val now = RingChoice.targetAt(layout, last.x / d, last.y / d)?.choice
                                    if (now != over) {
                                        if (now != null) view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                                        over = now
                                    }
                                }
                                ch.consume()
                            }
                        } finally {
                            val outcome = if (released) RingChoice.settle(
                                layout, RingChoice.Gesture(held, dragged, last.x / d, last.y / d),
                            ) else RingChoice.Outcome(null, hint = false)
                            dragging = false
                            over = null
                            tries++
                            val choice = outcome.choice
                            if (choice != null) {
                                chosen = choice
                                hint = false
                                view.performHapticFeedback(
                                    if (Build.VERSION.SDK_INT >= 30) HapticFeedbackConstants.CONFIRM
                                    else HapticFeedbackConstants.LONG_PRESS,
                                )
                                val hole = layout.targets.first { it.choice == choice }
                                scope.launch { pos.animateTo(Offset(hole.x * d, hole.y * d), spring(stiffness = Spring.StiffnessMedium)) }
                                choose(choice)
                            } else {
                                if (outcome.hint) hint = true
                                // Back to the seat; the alarm rings on.
                                scope.launch { pos.animateTo(seat, spring(dampingRatio = 0.7f, stiffness = Spring.StiffnessMediumLow)) }
                            }
                        }
                    }
                },
        )

        // What each hole is: its icon inside, its words outside.
        layout.targets.forEach { t ->
            val off = t.choice == RingChoice.OFF
            val lit = over == t.choice || chosen == t.choice
            Box(
                Modifier
                    .offset((t.x - layout.holeRadius).dp, (t.y - layout.holeRadius).dp)
                    .size((layout.holeRadius * 2).dp)
                    .semantics { contentDescription = RingChoice.words(t.choice) + ": drag the bell here" },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    if (off) Icons.Outlined.AlarmOff else Icons.Outlined.Snooze,
                    contentDescription = null,
                    tint = if (off) stop else if (lit) amber else quiet,
                    modifier = Modifier.size(32.dp),
                )
            }
            // One snooze alone above the seat has the whole width for its words in one line.
            val alone = !off && layout.targets.size == 2 && layout.shape == RingChoice.Shape.UP_AND_DOWN
            val lines = if (off || alone) listOf(RingChoice.words(t.choice)) else RingChoice.wordLines(t.choice)
            val base = if (off) 24f else if (lines.size == 1) 18f else 15f
            val beside = t.words == RingChoice.Words.BESIDE
            val room = when {
                beside -> layout.width - (t.x + layout.holeRadius + 12f) - 4f
                alone -> layout.width - 8f
                else -> layout.wordsWidth
            }
            // Never wider than its room: the longest line at about 0.56 em a letter.
            val longest = lines.maxOf { it.length }.coerceAtLeast(3)
            val sizeDp = min(base * textScale, room / (longest * 0.56f))
            Box(
                modifier = if (beside) Modifier
                    .offset((t.x + layout.holeRadius + 12f).dp, (t.y - layout.holeRadius).dp)
                    .size(room.dp, (layout.holeRadius * 2).dp)
                else Modifier
                    .offset((t.x - room / 2f).coerceIn(4f, (layout.width - room - 4f).coerceAtLeast(4f)).dp, (t.y - layout.holeRadius - layout.wordsBand).dp)
                    .size(room.dp, (layout.wordsBand - 4f).dp),
                contentAlignment = if (beside) Alignment.CenterStart else Alignment.BottomCenter,
            ) {
                Column(
                    horizontalAlignment = if (beside) Alignment.Start else Alignment.CenterHorizontally,
                    modifier = Modifier.clearAndSetSemantics { },
                ) {
                    lines.forEach { line ->
                        Text(
                            line,
                            color = if (off) stop else words,
                            fontSize = (sizeDp / density.fontScale).sp,
                            lineHeight = (sizeDp * 1.2f / density.fontScale).sp,
                            fontWeight = if (off) FontWeight.SemiBold else FontWeight.Medium,
                            textAlign = TextAlign.Center,
                            maxLines = 1, softWrap = false,
                        )
                    }
                }
            }
        }

        // The bell. No click, no tap: only the drag above moves it. Someone
        // who cannot drag answers through its accessibility actions.
        val pr = layout.pieceRadius
        Box(
            Modifier
                .offset { IntOffset((pos.value.x - pr * d).roundToInt(), (pos.value.y - pr * d).roundToInt()) }
                .size((pr * 2).dp)
                .background(amber, CircleShape)
                .semantics {
                    contentDescription = "Alarm bell. " + RingChoice.hintLine(layout.targets.size - 1) +
                        ". With a screen reader or a switch, choose one of its actions."
                    customActions = layout.targets.map { t ->
                        CustomAccessibilityAction(RingChoice.words(t.choice)) {
                            if (chosen == null) { chosen = t.choice; choose(t.choice) }
                            true
                        }
                    }
                },
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Outlined.Alarm, contentDescription = null, tint = onAmber, modifier = Modifier.size((pr * 1.1f).dp))
        }
    }
}

/** A dashed line with a head, from the seat's rim to a hole's rim. */
private fun DrawScope.arrow(from: Offset, to: Offset, rim: Float, color: Color) {
    val len = hypot(to.x - from.x, to.y - from.y)
    val gap = rim + 8.dp.toPx()
    if (len <= 2 * gap + 12.dp.toPx()) return
    val ux = (to.x - from.x) / len
    val uy = (to.y - from.y) / len
    val a = Offset(from.x + ux * gap, from.y + uy * gap)
    val b = Offset(to.x - ux * gap, to.y - uy * gap)
    val w = 2.5.dp.toPx()
    drawLine(color, a, b, w, StrokeCap.Round, PathEffect.dashPathEffect(floatArrayOf(7.dp.toPx(), 7.dp.toPx())))
    val ang = atan2(uy, ux)
    val head = 10.dp.toPx()
    for (s in listOf(-1, 1)) {
        val t = ang + Math.PI.toFloat() + s * 0.5f
        drawLine(color, b, Offset(b.x + cos(t) * head, b.y + sin(t) * head), w, StrokeCap.Round)
    }
}
