package com.eumeter.ui.time

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import java.text.DateFormatSymbols
import java.util.Calendar
import java.util.Locale

/**
 * THE CALENDAR BEHIND THE GREETING. A tap on "Good evening · Wednesday 30
 * September" did nothing (Jim, 2026-09-30: "might as well bring up a cute
 * elegant calendar in trademark style"). This is that: one month, today
 * lit the way the app lights things — a warm disc with a soft glow — and
 * nothing else. No buttons to press, nothing to confirm: a glance, put
 * away by tapping anywhere else.
 *
 * Quiet ways to move: the chevrons, a sideways drag, and the month's own
 * name to come back to today. Shared by both platforms; the host only
 * says where the week starts (the record's own setting).
 */
@Composable
fun CalendarGlance(
    /** java.util.Calendar day constant the week starts on. */
    weekStartsOn: Int = Calendar.MONDAY,
    nowMs: Long = System.currentTimeMillis(),
    modifier: Modifier = Modifier,
) {
    val today = remember(nowMs) { Calendar.getInstance().apply { timeInMillis = nowMs } }
    val thisYear = today.get(Calendar.YEAR)
    val thisMonth = today.get(Calendar.MONTH)
    val thisDay = today.get(Calendar.DAY_OF_MONTH)
    // Months since year 0 — one number to step.
    var shown by remember { mutableIntStateOf(thisYear * 12 + thisMonth) }
    val year = shown / 12
    val month = shown % 12
    val weeks = remember(shown, weekStartsOn) { monthGrid(year, month, weekStartsOn) }
    val symbols = remember { DateFormatSymbols(Locale.getDefault()) }
    val away = shown != thisYear * 12 + thisMonth

    Column(modifier.width(CELL * 7).padding(bottom = 2.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            // The month's name is the way home: tapped, it returns to today.
            Row(
                verticalAlignment = Alignment.Bottom,
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(enabled = away) { shown = thisYear * 12 + thisMonth }
                    .padding(horizontal = 8.dp, vertical = 4.dp),
            ) {
                Text(
                    symbols.months[month],
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    year.toString(),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 2.dp),
                )
            }
            Chevron(Icons.AutoMirrored.Outlined.KeyboardArrowLeft, "Previous month") { shown-- }
            Chevron(Icons.AutoMirrored.Outlined.KeyboardArrowRight, "Next month") { shown++ }
        }
        Spacer(Modifier.height(6.dp))
        Row(Modifier.fillMaxWidth()) {
            for (i in 0 until 7) {
                val day = (weekStartsOn - 1 + i) % 7 + 1
                Text(
                    symbols.shortWeekdays[day].take(1).uppercase(),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                    textAlign = TextAlign.Center,
                    modifier = Modifier.width(CELL),
                )
            }
        }
        Spacer(Modifier.height(2.dp))
        var drag by remember { mutableStateOf(0f) }
        Column(
            Modifier.pointerInput(Unit) {
                detectHorizontalDragGestures(
                    onDragStart = { drag = 0f },
                    onDragEnd = {
                        if (drag > DRAG_TO_TURN.toPx()) shown-- else if (drag < -DRAG_TO_TURN.toPx()) shown++
                        drag = 0f
                    },
                    onDragCancel = { drag = 0f },
                ) { change, amount -> change.consume(); drag += amount }
            },
        ) {
            // Always six rows: the card keeps its height from month to month.
            for (w in 0 until 6) {
                Row {
                    for (d in 0 until 7) {
                        val n = weeks.getOrNull(w)?.getOrNull(d)
                        DayCell(n, lit = n != null && !away && n == thisDay)
                    }
                }
            }
        }
    }
}

private val CELL = 38.dp
private val DRAG_TO_TURN = 36.dp

@Composable
private fun Chevron(icon: androidx.compose.ui.graphics.vector.ImageVector, what: String, onClick: () -> Unit) {
    Box(
        Modifier.size(30.dp).clip(CircleShape).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            icon, contentDescription = what, modifier = Modifier.size(20.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** One day. Today is a warm disc with a glow reaching past it — the same
 *  light a satisfied panel gives off — in the theme's own accent. */
@Composable
private fun DayCell(n: Int?, lit: Boolean) {
    Box(Modifier.size(CELL), contentAlignment = Alignment.Center) {
        if (n == null) return@Box
        if (lit) {
            val glow = MaterialTheme.colorScheme.primary
            Canvas(Modifier.size(CELL)) {
                val c = Offset(size.width / 2f, size.height / 2f)
                drawCircle(
                    Brush.radialGradient(
                        0f to glow.copy(alpha = 0.55f), 0.55f to glow.copy(alpha = 0.28f), 1f to Color.Transparent,
                        center = c, radius = size.minDimension * 0.62f,
                    ),
                    radius = size.minDimension * 0.62f, center = c,
                )
                drawCircle(glow, radius = size.minDimension * 0.36f, center = c)
            }
        }
        Text(
            n.toString(),
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = if (lit) FontWeight.SemiBold else FontWeight.Normal,
            color = if (lit) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
        )
    }
}

/**
 * The days of [month] (0-based, java.util.Calendar) of [year], laid into
 * weeks starting on [weekStartsOn]: each week is seven slots, null where
 * the day belongs to a neighbouring month.
 */
fun monthGrid(year: Int, month: Int, weekStartsOn: Int): List<List<Int?>> {
    val cal = Calendar.getInstance().apply { clear(); set(year, month, 1) }
    val days = cal.getActualMaximum(Calendar.DAY_OF_MONTH)
    val lead = (cal.get(Calendar.DAY_OF_WEEK) - weekStartsOn + 7) % 7
    val cells = List<Int?>(lead) { null } + (1..days).toList()
    return cells.chunked(7).map { it + List<Int?>(7 - it.size) { null } }
}

/**
 * [CalendarGlance] as the small card a tap on the greeting opens, hung
 * below it and put away by a tap anywhere else (or Back / Escape). Call
 * it from inside the greeting's own box: it anchors to that box's top
 * start, [below] its height.
 */
@Composable
fun CalendarGlancePopup(
    onDismiss: () -> Unit,
    weekStartsOn: Int = Calendar.MONDAY,
    below: androidx.compose.ui.unit.Dp = 52.dp,
) {
    val density = androidx.compose.ui.platform.LocalDensity.current
    Popup(
        alignment = Alignment.TopStart,
        offset = with(density) { IntOffset(0, below.roundToPx()) },
        onDismissRequest = onDismiss,
        properties = PopupProperties(focusable = true),
    ) {
        // It arrives from the greeting it belongs to: a short grow from
        // its top-left corner, no bounce.
        val shownness = remember { Animatable(0f) }
        LaunchedEffect(Unit) { shownness.animateTo(1f, tween(140)) }
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.surfaceVariant,
            shadowElevation = 8.dp,
            modifier = Modifier
                .padding(8.dp)
                .graphicsLayer {
                    alpha = shownness.value
                    val s = 0.94f + 0.06f * shownness.value
                    scaleX = s; scaleY = s
                    transformOrigin = TransformOrigin(0f, 0f)
                }
                // A tap on the card itself is not a tap "anywhere else".
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                ) {},
        ) {
            CalendarGlance(weekStartsOn = weekStartsOn, modifier = Modifier.padding(14.dp))
        }
    }
}
