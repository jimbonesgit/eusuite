package com.eumeter.ui.time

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
import androidx.compose.runtime.mutableIntStateOf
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
import com.eumeter.ui.model.WheelGear
import java.util.Calendar
import java.util.SimpleTimeZone
import java.util.TimeZone

/**
 * THE RECORDED-TIME EDITOR, shared by both platforms.
 *
 * Lives in :ui-core because the desktop needs the identical wheel: a time
 * edited on one device and the same time edited on the other must move the
 * same way, and a second implementation is a second set of carry bugs.
 *
 * The original: a regular datetime wheel row — day, month, year,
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
            // TIME COLUMNS ARE GEARS (Jim). Each is an endless strip whose
            // centre row IS its value — position mod 60 (or 24) — and a
            // settled scroll reports only how far the gear physically
            // turned. Rotate past :59 and the next tooth is :00 with the
            // hour up one; there is no home position, no snap-back, and no
            // logic anywhere that guesses what the hour "should" be.
            //
            // add() rather than set(): Calendar already knows that a minute
            // past 59 is the next hour, past 23:59 the next day, and so on
            // up through months, years and DST. The gear turns, Calendar
            // adds, done.
            Wheel(
                items    = (0..23).map { "%02d".format(it) },
                selected = cal.get(Calendar.HOUR_OF_DAY),
                width    = 34.dp,
                endless  = true,
                onTurn   = { steps -> commit { add(Calendar.HOUR_OF_DAY, steps) } },
            )
            WheelColon()
            Wheel(
                items    = (0..59).map { "%02d".format(it) },
                selected = cal.get(Calendar.MINUTE),
                width    = 34.dp,
                endless  = true,
                onTurn   = { steps -> commit { add(Calendar.MINUTE, steps) } },
            )
            WheelColon()
            Wheel(
                items    = (0..59).map { "%02d".format(it) },
                selected = cal.get(Calendar.SECOND),
                width    = 34.dp,
                endless  = true,
                onTurn   = { steps -> commit { add(Calendar.SECOND, steps) } },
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
 *
 * Two kinds, one composable:
 *
 *  - FINITE (day, month, year): a plain list with hard ends. These columns
 *    deliberately do NOT roll — a day wheel that slid into the next month
 *    while the month wheel sat beside it showing the old month would be a
 *    picker arguing with itself. A settled scroll fires [onSettle] with the
 *    landing index.
 *
 *  - ENDLESS (hour, minute, second): a gear. Many laps are rendered, the
 *    centre row shows position-mod-size, and a settled scroll fires [onTurn]
 *    with the SIGNED NUMBER OF TEETH the gear turned since it last rested.
 *    The gear rests wherever the finger left it — nothing ever scrolls it
 *    back to a "home" lap, which is what used to cause the visible snap.
 *
 * Both kinds measure motion against the wheel's own last resting position
 * (snapshot state, always current) — never against a remembered "previous
 * value", which is what used to go stale and turn a one-tooth nudge into a
 * random jump.
 */
@Composable
private fun Wheel(
    items   : List<String>,
    selected: Int,
    width   : Dp,
    onSettle: (Int) -> Unit = {},
    endless : Boolean = false,
    onTurn  : (steps: Int) -> Unit = {},
) {
    val n = items.size
    val count = WheelGear.itemCount(n, endless)

    val initial = remember { WheelGear.startIndex(selected, n, endless) }
    val state = rememberLazyListState(initialFirstVisibleItemIndex = initial)
    val fling = rememberSnapFlingBehavior(lazyListState = state)

    // Where the gear last came to rest. THE reference for everything: turns
    // are measured from it, and external changes rotate it forward. Snapshot
    // state, so no effect ever closes over a stale copy.
    var restIndex by remember { mutableIntStateOf(initial) }

    // Settle detection: when scrolling stops, the top-most fully visible item
    // IS the centre row (content padding of one row above and below).
    // Keyed on count as well as state: the DAY column's size moves with the
    // month (28..31), and a collector still holding February's bound would
    // clamp a landing on the 31st.
    LaunchedEffect(state, count) {
        snapshotFlow { state.isScrollInProgress }.collect { moving ->
            if (moving) return@collect
            val raw = state.firstVisibleItemIndex.coerceIn(0, count - 1)
            if (raw == restIndex) return@collect
            val turned = raw - restIndex
            // Rest is recorded BEFORE the callback: whatever recomposition
            // the commit causes, this turn can never be applied twice.
            restIndex = raw
            if (endless) onTurn(turned)
            else onSettle(WheelGear.valueAt(raw, n, endless))
        }
    }

    // External sync — ANOTHER wheel changed this one's value (seconds
    // carrying into minutes, a month change clamping the day). The gear
    // turns the few teeth that actually changed, by the shortest way round,
    // and rests there. It never jumps to a different lap: there is no other
    // lap to be on.
    LaunchedEffect(selected) {
        if (state.isScrollInProgress) return@LaunchedEffect
        if (WheelGear.valueAt(restIndex, n, endless) == selected.coerceIn(0, n - 1)) {
            return@LaunchedEffect
        }
        val target =
            if (endless) WheelGear.align(restIndex, n, selected)
            else selected.coerceIn(0, n - 1)
        restIndex = target
        state.animateScrollToItem(target)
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
            items(count) { i ->
                val isCentre = i == state.firstVisibleItemIndex && !state.isScrollInProgress
                Box(Modifier.fillMaxWidth().height(WHEEL_ITEM), contentAlignment = Alignment.Center) {
                    Text(
                        text      = items[WheelGear.valueAt(i, n, endless)],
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
