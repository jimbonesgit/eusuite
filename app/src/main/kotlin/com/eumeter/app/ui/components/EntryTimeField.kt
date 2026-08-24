package com.eumeter.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import java.util.Calendar
import java.util.SimpleTimeZone
import java.util.TimeZone

/**
 * The recorded-time editor: a regular datetime wheel row — day, month, year,
 * hour, minute, second — each column independently scrollable with snap, like
 * every normal datetime input. No dialogs, no typing, no stepping. Values
 * show and edit at the entry's RECORDED offset (editing corrects the moment,
 * never the place); every settled scroll fires [onApply] immediately.
 */
@Composable
fun EntryTimeField(
    timestamp  : Long,
    tzOffsetMin: Int?,
    onApply    : (newTimestamp: Long) -> Unit,
) {
    val zone = remember(tzOffsetMin) {
        tzOffsetMin?.let { SimpleTimeZone(it * 60_000, "REC") } ?: TimeZone.getDefault()
    }

    // Internal truth for the wheels; re-seeded only if the parent hands us a
    // timestamp we didn't emit (a different entry), so our own onApply echo
    // never fights an in-progress scroll.
    var current     by remember { mutableLongStateOf(timestamp) }
    var lastEmitted by remember { mutableLongStateOf(timestamp) }
    LaunchedEffect(timestamp) {
        if (timestamp != lastEmitted && timestamp != current) {
            current = timestamp
            lastEmitted = timestamp
        }
    }
    val cal = remember(current, zone) {
        Calendar.getInstance(zone).apply { timeInMillis = current }
    }

    fun commit(mutate: Calendar.() -> Unit) {
        val next = Calendar.getInstance(zone).apply { timeInMillis = current; mutate() }
        // Changing month/year can shrink the month — clamp the day, never roll.
        val maxDay = next.getActualMaximum(Calendar.DAY_OF_MONTH)
        if (next.get(Calendar.DAY_OF_MONTH) > maxDay) next.set(Calendar.DAY_OF_MONTH, maxDay)
        current = next.timeInMillis
        lastEmitted = current
        onApply(current)
    }

    val year      = cal.get(Calendar.YEAR)
    val thisYear  = remember { Calendar.getInstance().get(Calendar.YEAR) }
    val years     = remember(thisYear) { (thisYear - 30..thisYear + 1).toList() }
    val months    = remember { listOf("Jan","Feb","Mar","Apr","May","Jun","Jul","Aug","Sep","Oct","Nov","Dec") }
    val maxDay    = cal.getActualMaximum(Calendar.DAY_OF_MONTH)

    Column(Modifier.fillMaxWidth().padding(top = 6.dp)) {
        Text(
            text  = "Recorded",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 2.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerHigh),
        ) {
            Wheel(
                items    = (1..maxDay).map { "%d".format(it) },
                selected = cal.get(Calendar.DAY_OF_MONTH) - 1,
                width    = 34.dp,
                onSettle = { commit { set(Calendar.DAY_OF_MONTH, it + 1) } },
            )
            Wheel(
                items    = months,
                selected = cal.get(Calendar.MONTH),
                width    = 46.dp,
                onSettle = { commit { set(Calendar.MONTH, it) } },
            )
            Wheel(
                items    = years.map { it.toString() },
                selected = (year - years.first()).coerceIn(0, years.lastIndex),
                width    = 52.dp,
                onSettle = { commit { set(Calendar.YEAR, years[it]) } },
            )
            Spacer(Modifier.weight(1f))
            Wheel(
                items    = (0..23).map { "%02d".format(it) },
                selected = cal.get(Calendar.HOUR_OF_DAY),
                width    = 34.dp,
                onSettle = { commit { set(Calendar.HOUR_OF_DAY, it) } },
            )
            WheelColon()
            Wheel(
                items    = (0..59).map { "%02d".format(it) },
                selected = cal.get(Calendar.MINUTE),
                width    = 34.dp,
                onSettle = { commit { set(Calendar.MINUTE, it) } },
            )
            WheelColon()
            Wheel(
                items    = (0..59).map { "%02d".format(it) },
                selected = cal.get(Calendar.SECOND),
                width    = 34.dp,
                onSettle = { commit { set(Calendar.SECOND, it) } },
            )
        }
    }
}

private val WHEEL_ITEM: Dp = 30.dp

@Composable
private fun WheelColon() {
    Text(
        text  = ":",
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

/**
 * One snapping wheel column: three rows visible, the centre row is the value.
 * Fires [onSettle] when a scroll comes to rest on a new index; follows
 * external [selected] changes (e.g. day-clamp after a month change) without
 * fighting an active scroll.
 */
@Composable
private fun Wheel(
    items   : List<String>,
    selected: Int,
    width   : Dp,
    onSettle: (Int) -> Unit,
) {
    val state = rememberLazyListState(initialFirstVisibleItemIndex = selected.coerceIn(0, items.lastIndex))
    val fling = rememberSnapFlingBehavior(lazyListState = state)

    // Settle detection: when scrolling stops, the top-most fully visible item
    // IS the centre row (content padding of one row above and below).
    LaunchedEffect(state, items.size) {
        snapshotFlow { state.isScrollInProgress }.collect { moving ->
            if (!moving) {
                val idx = state.firstVisibleItemIndex.coerceIn(0, items.lastIndex)
                if (idx != selected) onSettle(idx)
            }
        }
    }
    // External sync (initial position is set via the constructor; this covers
    // later programmatic changes like day-clamping).
    LaunchedEffect(selected, items.size) {
        if (!state.isScrollInProgress && state.firstVisibleItemIndex != selected) {
            state.scrollToItem(selected.coerceIn(0, items.lastIndex))
        }
    }

    Box(Modifier.width(width).height(WHEEL_ITEM * 3), contentAlignment = Alignment.Center) {
        // Centre-row guide lines
        Column(Modifier.fillMaxWidth().height(WHEEL_ITEM)) {
            Box(Modifier.fillMaxWidth().height(1.dp).background(MaterialTheme.colorScheme.outlineVariant))
            Spacer(Modifier.weight(1f))
            Box(Modifier.fillMaxWidth().height(1.dp).background(MaterialTheme.colorScheme.outlineVariant))
        }
        LazyColumn(
            state          = state,
            flingBehavior  = fling,
            contentPadding = androidx.compose.foundation.layout.PaddingValues(vertical = WHEEL_ITEM),
            modifier       = Modifier.fillMaxWidth().height(WHEEL_ITEM * 3),
        ) {
            items(items.size) { i ->
                val isCentre = i == state.firstVisibleItemIndex && !state.isScrollInProgress
                Box(Modifier.fillMaxWidth().height(WHEEL_ITEM), contentAlignment = Alignment.Center) {
                    Text(
                        text      = items[i],
                        style     = MaterialTheme.typography.bodyMedium,
                        textAlign = TextAlign.Center,
                        color     = if (isCentre) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f),
                    )
                }
            }
        }
    }
}
