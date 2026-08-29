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
import com.eumeter.ui.model.WheelCarry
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
            // TIME COLUMNS CARRY. Scrolling past 8:59 goes to 9:00, the way
            // every real clock — and Google Maps' picker — behaves. Hard
            // stops at :00 and :59 make the common edit (nudge a few minutes
            // across the hour) impossible without going back to fix the hour
            // by hand, which is exactly the moment the wheel should be doing
            // the arithmetic for you.
            //
            // add() rather than set(): Calendar already knows that a minute
            // past 59 is the next hour, past 23:59 the next day, and so on
            // up through months and years. Reimplementing that is how you
            // get a wheel that is wrong twice a year.
            Wheel(
                items    = (0..23).map { "%02d".format(it) },
                selected = cal.get(Calendar.HOUR_OF_DAY),
                width    = 34.dp,
                carry    = true,
                onSettle = { commit { set(Calendar.HOUR_OF_DAY, it) } },
                onCarry  = { steps -> commit { add(Calendar.HOUR_OF_DAY, steps) } },
            )
            WheelColon()
            Wheel(
                items    = (0..59).map { "%02d".format(it) },
                selected = cal.get(Calendar.MINUTE),
                width    = 34.dp,
                carry    = true,
                onSettle = { commit { set(Calendar.MINUTE, it) } },
                onCarry  = { steps -> commit { add(Calendar.MINUTE, steps) } },
            )
            WheelColon()
            Wheel(
                items    = (0..59).map { "%02d".format(it) },
                selected = cal.get(Calendar.SECOND),
                width    = 34.dp,
                carry    = true,
                onSettle = { commit { set(Calendar.SECOND, it) } },
                onCarry  = { steps -> commit { add(Calendar.SECOND, steps) } },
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
    /**
     * This column WRAPS into its neighbour. The list is padded with one lap
     * of the values above and below the real range, so scrolling past the
     * last item keeps moving instead of hitting a wall — and landing in that
     * padding is reported through [onCarry] as "so many steps beyond", which
     * the caller turns into Calendar.add().
     *
     * Date columns deliberately do NOT carry: a day wheel that rolls into
     * the next month while the month wheel sits beside it showing the old
     * month is a picker arguing with itself.
     */
    carry   : Boolean = false,
    onCarry : (steps: Int) -> Unit = {},
) {
    val n = items.size
    // Three laps when carrying — one below, the real range, one above — so
    // scrolling off either end is physically possible and there is still a
    // home position to return to.
    val rendered = remember(items, carry) {
        if (!carry) items else items + items + items
    }

    val state = rememberLazyListState(
        initialFirstVisibleItemIndex =
            WheelCarry.indexOf(selected.coerceIn(0, n - 1), n, carry),
    )
    val fling = rememberSnapFlingBehavior(lazyListState = state)

    // Settle detection: when scrolling stops, the top-most fully visible item
    // IS the centre row (content padding of one row above and below).
    LaunchedEffect(state, rendered.size) {
        snapshotFlow { state.isScrollInProgress }.collect { moving ->
            if (!moving) {
                val raw = state.firstVisibleItemIndex.coerceIn(0, rendered.lastIndex)
                // The arithmetic lives in :ui-core, under test — an
                // off-by-one here silently records the wrong time.
                when (val r = WheelCarry.settle(raw, n, selected, carry)) {
                    is WheelCarry.Result.Value -> onSettle(r.index)
                    is WheelCarry.Result.Carry -> onCarry(r.steps)
                    WheelCarry.Result.None -> Unit
                }
            }
        }
    }
    // External sync — after a carry the caller hands back a new value, and
    // the wheel must return to the middle lap rather than sitting out in the
    // padding where another carry would compound.
    LaunchedEffect(selected, rendered.size) {
        val target =
            WheelCarry.indexOf(selected.coerceIn(0, n - 1), n, carry)
        if (!state.isScrollInProgress && state.firstVisibleItemIndex != target) {
            state.scrollToItem(target)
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
            items(rendered.size) { i ->
                val isCentre = i == state.firstVisibleItemIndex && !state.isScrollInProgress
                Box(Modifier.fillMaxWidth().height(WHEEL_ITEM), contentAlignment = Alignment.Center) {
                    Text(
                        text      = rendered[i],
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
