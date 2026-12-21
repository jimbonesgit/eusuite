package com.eumeter.ui.time

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.text.selection.SelectionContainer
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
import androidx.compose.runtime.produceState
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import java.text.DateFormatSymbols
import java.util.Calendar
import java.util.Locale
import com.eumeter.look.EuShapes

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
 *
 * WITH A CALENDAR APP BESIDE IT ([events], Jim 2026-12-08: eucalendar
 * "linking to dropdown calendar in eumeter when you tap top bar"): days
 * with events wear a small dot, a tapped day names its events under the
 * month, and one row opens that app at the day. [events] null (the app is
 * not installed) is the glance exactly as it was: no dot, no row, no day
 * to tap.
 */
@Composable
fun CalendarGlance(
    /** java.util.Calendar day constant the week starts on. */
    weekStartsOn: Int = Calendar.MONDAY,
    nowMs: Long = System.currentTimeMillis(),
    modifier: Modifier = Modifier,
    /** A calendar app's days, lent for as long as the glance is open; null = none. */
    events: GlanceEvents? = null,
    /** After the calendar app was opened from here (the card puts itself away). */
    onOpened: () -> Unit = {},
) {
    // today is the person's day (the record's day change, as everywhere in eumeter: dayLabelOf), so at 01:00 the
    // lit day is still yesterday's date, and it agrees with the days eucalendar lends (which end at the same time)
    val today = remember(nowMs, DayStart.minuteOfDay) { dayLabelOf(Calendar.getInstance().apply { timeInMillis = nowMs }, DayStart.minuteOfDay) }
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
    // the lent days of the month on show: asked each time, kept nowhere; null while asking or when nothing answers
    val lent by produceState<Map<Int, GlanceDay>?>(null, shown, events) {
        value = null
        value = events?.let { e -> runCatching { e.month(year, month) }.getOrNull() }
    }
    // the day whose events are named under the month: today to begin with, then the day tapped (0 = none)
    var picked by remember(shown) { mutableIntStateOf(if (away) 0 else thisDay) }

    Column(modifier.width(CELL * 7).padding(bottom = 2.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            // The month's name is the way home: tapped, it returns to today.
            Row(
                verticalAlignment = Alignment.Bottom,
                modifier = Modifier
                    .weight(1f)
                    .clip(EuShapes.Small)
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
                        DayCell(
                            n, lit = n != null && !away && n == thisDay,
                            dot = n != null && lent?.get(n) != null, picked = events != null && n != null && n == picked,
                            onClick = if (events != null && n != null) ({ picked = n }) else null,
                        )
                    }
                }
            }
        }
        if (events != null) {
            val day = lent?.get(picked)
            if (day != null) SelectionContainer {
                Column(Modifier.fillMaxWidth().padding(start = 8.dp, end = 8.dp, top = 6.dp)) {
                    for (l in day.lines) Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().clip(EuShapes.Small)
                        // an appointment opens itself in the calendar app; one that cannot be named, its day
                        .clickable(onClickLabel = "Open in ${events.app}") { if (l.link.isBlank()) events.open(year, month, picked) else events.openLine(l); onOpened() }
                        .padding(vertical = 5.dp)) {
                        Box(Modifier.size(6.dp).clip(CircleShape).background(l.rgb?.let { Color(0xFF000000 or (it.toLong() and 0xFFFFFF)) } ?: MaterialTheme.colorScheme.primary))
                        Spacer(Modifier.width(6.dp))
                        // a time of day follows eumeter's own "hide the clock"
                        val time = ClockHide.time(l.time)
                        Text(
                            if (time.isBlank()) l.title else "$time  ${l.title}",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (day.more > 0) Text(
                        "and ${day.more} more", style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.clip(EuShapes.Small).clickable { events.open(year, month, picked); onOpened() }.padding(start = 12.dp, end = 12.dp, top = 5.dp, bottom = 5.dp),
                    )
                }
            }
            Spacer(Modifier.height(4.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth().clip(EuShapes.Small)
                    .clickable { events.open(year, month, if (picked > 0) picked else 1); onOpened() }
                    .padding(horizontal = 8.dp, vertical = 8.dp),
            ) {
                Text("Open ${events.app}", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary, modifier = Modifier.weight(1f))
                Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, contentDescription = null, modifier = Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
            }
        }
    }
}

/** One event of a lent day: its time as the device's clock reads it ("" for all day), its title, its calendar's dot (0xRRGGBB), and the link that opens it ("" = only its day can be opened). */
class GlanceLine(val time: String, val title: String, val rgb: Int? = null, val link: String = "")

/** One lent day: the first few events, and how many more there are. */
class GlanceDay(val lines: List<GlanceLine>, val more: Int = 0)

/**
 * A CALENDAR APP'S DAYS, LENT TO THE GLANCE (eucalendar, through the family
 * seam on the phone and its family socket on a computer; the host makes
 * this). The glance asks for the month it shows and keeps nothing.
 */
class GlanceEvents(
    /** The app's name as the row says it: "eucalendar". */
    val app: String,
    /** The days of [month] (0-based, java.util.Calendar) of [year] that have events, by day of the month; null when the app does not answer. */
    val month: suspend (year: Int, month: Int) -> Map<Int, GlanceDay>?,
    /** Opens the app at that day. */
    val open: (year: Int, month: Int, day: Int) -> Unit,
    /** Opens one event of a day in that app. */
    val openLine: (GlanceLine) -> Unit = {},
)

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
private fun DayCell(n: Int?, lit: Boolean, dot: Boolean = false, picked: Boolean = false, onClick: (() -> Unit)? = null) {
    Box(
        Modifier.size(CELL).then(if (onClick != null && n != null) Modifier.clip(CircleShape).clickable(onClick = onClick) else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        if (n == null) return@Box
        // the day whose events are named below: a quiet ring (today keeps its disc)
        if (picked && !lit) Box(Modifier.size(CELL * 0.74f).border(1.dp, MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f), CircleShape))
        // a day with events: one small dot under the number
        if (dot) Box(
            Modifier.align(Alignment.BottomCenter).padding(bottom = 3.dp).size(4.dp).clip(CircleShape)
                .background(if (lit) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.primary),
        )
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
    /** A calendar app's days ([CalendarGlance]); null = the glance alone, as it always was. */
    events: GlanceEvents? = null,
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
            shape = EuShapes.Sheet,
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
            CalendarGlance(weekStartsOn = weekStartsOn, modifier = Modifier.padding(14.dp), events = events, onOpened = onDismiss)
        }
    }
}
