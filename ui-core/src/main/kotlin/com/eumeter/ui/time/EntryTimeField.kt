package com.eumeter.ui.time

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.focus.focusRequester
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import java.util.Calendar
import java.util.SimpleTimeZone
import java.util.TimeZone
import com.eumeter.look.EuShapes

/**
 * THE RECORDED-TIME EDITOR, shared by both platforms.
 *
 * A PLAIN datetime selector, deliberately (Jim, after three rounds of
 * gear bugs: "it's just a normal datetime selector"). Six columns — day,
 * month, year, hour, minute, second — and ONE rule: scrolling a column
 * SETS that field to whatever the centre row shows when it comes to rest.
 * Absolute, WYSIWYG, no relative-turn arithmetic anywhere.
 *
 * The time columns and the month WRAP, like every standard picker: past
 * :59 comes :00, past 23 comes 00, endlessly in both directions. Wrapping
 * is purely visual — selecting :00 by rolling past :59 sets the minute
 * and touches nothing else (iOS and Android behave identically). Moving
 * to the previous DAY means turning the day column; the readout under the
 * wheels always states the full resulting moment and its distance from
 * the original, so nothing ever changes silently.
 *
 * Values show and edit at the entry's RECORDED offset (editing corrects
 * the moment, never the place); every settled scroll fires [onApply]
 * immediately.
 */
@Composable
fun EntryTimeField(
    timestamp  : Long,
    tzOffsetMin: Int?,
    onApply    : (newTimestamp: Long) -> Unit,
    /** The entry's stored time, for the drift readout under the wheels —
     *  the line that stands between a stray scroll and a silently
     *  re-dated entry. */
    original   : Long? = null,
    /**
     * IDENTITY of the entry being edited (its id). The internal state below
     * must live exactly as long as one entry's editing session. Unkeyed, a
     * reused composition slot (collapse one log row's editor, expand
     * another's) kept the PREVIOUS entry's `current` — the drift readout
     * then compared across two different entries, and the first settle
     * wrote the stale time into the newly opened entry's row. Callers
     * editing different entries through one slot MUST pass the entry id.
     */
    resetKey   : Any? = null,
) {
    // THE ZONE IS A LENS, nothing more. The wheels can speak the entry's
    // RECORDED offset (default — editing corrects the moment, never the
    // place), this device's zone, or UTC. Switching lenses re-labels the
    // faces around the SAME instant; it never moves the instant, never
    // rewrites the entry's stored offset, and never touches the drift
    // readout (raw milliseconds, zone-free by construction). A power-user
    // affordance, kept quiet — one small label most people never notice.
    var zoneMode by remember(resetKey) { mutableIntStateOf(0) } // 0 recorded · 1 device · 2 UTC
    val zone = remember(tzOffsetMin, zoneMode) {
        when (zoneMode) {
            1 -> TimeZone.getDefault()
            2 -> TimeZone.getTimeZone("UTC")
            else -> tzOffsetMin?.let { SimpleTimeZone(it * 60_000, "REC") } ?: TimeZone.getDefault()
        }
    }

    // Internal truth for the wheels; re-seeded only if the parent hands us a
    // timestamp we didn't emit (a different entry), so our own onApply echo
    // never fights an in-progress scroll. Keyed per entry — see [resetKey].
    var current     by remember(resetKey) { mutableLongStateOf(timestamp) }
    var lastEmitted by remember(resetKey) { mutableLongStateOf(timestamp) }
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
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Text(
                text  = "Recorded",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.weight(1f))
            val offMin = zone.getOffset(current) / 60_000
            val offTxt = "%s%02d:%02d".format(
                if (offMin < 0) "-" else "+",
                kotlin.math.abs(offMin) / 60, kotlin.math.abs(offMin) % 60,
            )
            Text(
                text = when (zoneMode) {
                    1 -> "$offTxt here"
                    2 -> "UTC"
                    else -> "$offTxt rec"
                },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f),
                modifier = Modifier
                    .clickable { zoneMode = (zoneMode + 1) % 3 }
                    .padding(horizontal = 4.dp, vertical = 2.dp),
            )
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 2.dp)
                .clip(EuShapes.Small)
                .background(MaterialTheme.colorScheme.surfaceContainerHigh),
        ) {
            Wheel(
                items    = (1..maxDay).map { "%d".format(it) },
                selected = cal.get(Calendar.DAY_OF_MONTH) - 1,
                width    = 34.dp,
                onSelect = { commit { set(Calendar.DAY_OF_MONTH, it + 1) } },
            )
            Wheel(
                items    = months,
                selected = cal.get(Calendar.MONTH),
                width    = 46.dp,
                wrap     = true,
                onSelect = { commit { set(Calendar.MONTH, it) } },
            )
            Wheel(
                items    = years.map { it.toString() },
                selected = (year - years.first()).coerceIn(0, years.lastIndex),
                width    = 52.dp,
                onSelect = { commit { set(Calendar.YEAR, years[it]) } },
            )
            Spacer(Modifier.weight(1f))
            Wheel(
                items    = (0..23).map { "%02d".format(it) },
                selected = cal.get(Calendar.HOUR_OF_DAY),
                width    = 34.dp,
                wrap     = true,
                onSelect = { commit { set(Calendar.HOUR_OF_DAY, it) } },
            )
            WheelColon()
            Wheel(
                items    = (0..59).map { "%02d".format(it) },
                selected = cal.get(Calendar.MINUTE),
                width    = 34.dp,
                wrap     = true,
                onSelect = { commit { set(Calendar.MINUTE, it) } },
            )
            WheelColon()
            Wheel(
                items    = (0..59).map { "%02d".format(it) },
                selected = cal.get(Calendar.SECOND),
                width    = 34.dp,
                wrap     = true,
                onSelect = { commit { set(Calendar.SECOND, it) } },
            )
        }
        // THE RESULT, in words — always. The wheels say "09", but only this
        // line says "yesterday, 09:00". It is what stands between a stray
        // scroll and an entry quietly filed days from where it was meant.
        val fmt = remember(zone) {
            java.text.SimpleDateFormat(com.eumeter.common.EuDate.withTime("HH:mm:ss", com.eumeter.common.EuDate.WITH_DAY)).apply { timeZone = zone }
        }
        val drift = original?.let { current - it }
        Text(
            text = "→ " + fmt.format(java.util.Date(current)) + when {
                drift == null || drift == 0L -> ""
                else -> "   (" + driftLabel(drift) + ")"
            },
            style = MaterialTheme.typography.labelSmall,
            color = if (drift != null && drift != 0L) MaterialTheme.colorScheme.primary
            else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 4.dp),
        )
    }
}

/** "3 h 20 min earlier" / "2 d 4 h later" — the drift, human-sized. */
internal fun driftLabel(deltaMs: Long): String {
    val abs = kotlin.math.abs(deltaMs)
    val d = abs / 86_400_000L
    val h = abs % 86_400_000L / 3_600_000L
    val m = abs % 3_600_000L / 60_000L
    val sec = abs % 60_000L / 1_000L
    val parts = buildList {
        if (d > 0) add("$d d")
        if (h > 0) add("$h h")
        if (m > 0) add("$m min")
        if (isEmpty() && sec > 0) add("$sec s")
    }.take(2)
    return parts.joinToString(" ") + if (deltaMs < 0) " earlier" else " later"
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
 * One snapping column. Three rows visible; the centre row is the value.
 *
 * ABSOLUTE AND WYSIWYG: when the strip comes to rest, whatever the centre
 * row shows is committed via [onSelect] — no turn counting, no memory of
 * where anything "was". The one piece of state, [lastAgreed], answers the
 * only ambiguous question — at rest with face ≠ value, WHO moved? If the
 * face moved since face and value last agreed, it was the user: commit
 * the face. Otherwise the value changed under us (another column clamped
 * the day, an external re-seed): scroll the face to it.
 *
 * [wrap] makes the strip CIRCULAR — many rendered laps, the centre row is
 * position mod [items].size — so :59 rolls to :00 endlessly, exactly like
 * the standard system pickers. Wrapping changes only what the strip looks
 * like; the committed value is still simply what the face shows.
 *
 * [lastAgreed] is keyed on the item count and starts UNKNOWN (-1): when
 * the day column's length changes with the month, the first settled look
 * aligns the face to the value and commits nothing — a layout change is
 * never a user act.
 */
@Composable
private fun Wheel(
    items   : List<String>,
    selected: Int,
    width   : Dp,
    onSelect: (Int) -> Unit,
    wrap    : Boolean = false,
) {
    val n = items.size
    val count = if (wrap) n * 1001 else n
    val sel = selected.coerceIn(0, n - 1)
    val initial = if (wrap) n * 500 + sel else sel
    val state = rememberLazyListState(initialFirstVisibleItemIndex = initial)
    val scope = rememberCoroutineScope()

    // NO MOMENTUM — EVER. The strip moves exactly as far as it is dragged
    // and lands on the nearest row; it never runs on after release. Flings
    // were how an edit travelled further than the finger (the vanished-
    // entry bug this editor's history is made of).
    val fling = remember(state) {
        object : androidx.compose.foundation.gestures.FlingBehavior {
            override suspend fun androidx.compose.foundation.gestures.ScrollScope.performFling(
                initialVelocity: Float,
            ): Float {
                val size = state.layoutInfo.visibleItemsInfo.firstOrNull()?.size ?: return 0f
                val off = state.firstVisibleItemScrollOffset
                if (off != 0) {
                    scrollBy(if (off > size / 2) (size - off).toFloat() else -off.toFloat())
                }
                return 0f
            }
        }
    }

    var lastAgreed by remember(n) { mutableIntStateOf(-1) }
    val selNow by rememberUpdatedState(sel)
    // TYPE IT INSTEAD. The wheel scrolls well, but a value three screens
    // away should not have to be scrolled to: a click on the centre row
    // opens a small field over it; type the value, Enter commits, Escape
    // or leaving cancels (Jim, 2026-09-23). A click on a neighbouring
    // row simply selects that row. Months match by their first letters.
    var typing by remember(n) { mutableStateOf(false) }
    var typed by remember(n) { mutableStateOf("") }
    val typeFocus = remember { androidx.compose.ui.focus.FocusRequester() }
    fun indexTyped(text: String): Int? {
        val t = text.trim()
        if (t.isEmpty()) return null
        val asNumber = t.toIntOrNull()
        if (asNumber != null) {
            items.indexOfFirst { it.trimStart('0').ifEmpty { "0" } == asNumber.toString() }
                .takeIf { it >= 0 }?.let { return it }
        }
        return items.indexOfFirst { it.equals(t, ignoreCase = true) }.takeIf { it >= 0 }
            ?: items.indexOfFirst { it.startsWith(t, ignoreCase = true) }.takeIf { it >= 0 }
    }
    // ALWAYS THE CURRENT CALLBACK — the collector below is keyed on the
    // list state, not on the caller's lambdas, so capturing [onSelect]
    // directly would freeze the first composition's commit closure (which
    // holds the first ENTRY's time state — the stale-slot bug, same class
    // as panelGestures' handler fix).
    val select by rememberUpdatedState(onSelect)

    LaunchedEffect(state, n) {
        snapshotFlow {
            Triple(
                state.isScrollInProgress,
                state.firstVisibleItemIndex,
                state.firstVisibleItemScrollOffset,
            ) to selNow
        }.collect { (pos, wanted) ->
            val (moving, idx, off) = pos
            if (moving) return@collect
            // Never rest between rows (an interrupted scroll can leave the
            // strip there): land on the nearest one; the clean settle that
            // follows is the one that counts.
            if (off != 0) {
                val sizePx = state.layoutInfo.visibleItemsInfo.firstOrNull()?.size ?: 0
                val target = idx + if (sizePx > 0 && off > sizePx / 2) 1 else 0
                state.animateScrollToItem(target.coerceIn(0, count - 1))
                return@collect
            }
            val face = idx.coerceIn(0, count - 1)
            val value = face % n
            when {
                value == wanted -> lastAgreed = face
                lastAgreed != -1 && face != lastAgreed -> {
                    // The user moved the strip: the face is the choice.
                    lastAgreed = face
                    select(value)
                }
                else -> {
                    // Align the shortest way round on a circular strip.
                    val target = if (wrap) {
                        var d = (wanted - value).mod(n)
                        if (d > n / 2) d -= n
                        (face + d).coerceIn(0, count - 1)
                    } else wanted
                    state.animateScrollToItem(target)
                }
            }
        }
    }

    Box(
        Modifier
            .width(width)
            .height(WHEEL_ITEM * 3)
            // A MOUSE HOLDS THE STRIP AND DRAGS IT (Jim, 2027-01-01), as a
            // finger does on the phone: a list answers only touch, so on the
            // computer a far value had to be wheeled to row by row. It goes
            // exactly as far as it is dragged and lands on the nearest row;
            // the settle path above commits it, as ever. Taken after the rows
            // have seen the press, so a click that does not move is still a
            // click (choose a row, type a value).
            .pointerInput(n, typing) {
                if (typing) return@pointerInput
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    if (down.type != androidx.compose.ui.input.pointer.PointerType.Mouse) return@awaitEachGesture
                    var from = down.position.y
                    var held: kotlinx.coroutines.channels.Channel<Float>? = null
                    try {
                        while (true) {
                            val c = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                            if (!c.pressed) { if (held != null) c.consume(); break }
                            val y = c.position.y
                            if (held == null) {
                                if (kotlin.math.abs(y - from) < 4.dp.toPx()) continue
                                val moves = kotlinx.coroutines.channels.Channel<Float>(kotlinx.coroutines.channels.Channel.UNLIMITED)
                                held = moves
                                // one scroll for the whole hold: nothing settles, and no time is set, before it is let go
                                scope.launch {
                                    state.scroll(androidx.compose.foundation.MutatePriority.UserInput) {
                                        for (d in moves) scrollBy(d)
                                        val size = state.layoutInfo.visibleItemsInfo.firstOrNull()?.size ?: 0
                                        val off = state.firstVisibleItemScrollOffset
                                        if (size > 0 && off != 0) scrollBy((if (off > size / 2) size - off else -off).toFloat())
                                    }
                                }
                            }
                            held?.trySend(from - y)
                            from = y
                            c.consume()
                        }
                    } finally { held?.close() }
                }
            }
            // MOUSE WHEEL / trackpad: one notch = one row. Claimed on the
            // INITIAL pass, before the strip's own scrollable can also act
            // on the same event — stepping AND free-scrolling fought each
            // other and netted out to nothing. The move still goes through
            // the strip, so the settle path above stays the only place a
            // value is ever committed.
            .pointerInput(n) {
                var acc = 0f
                var goal = -1
                awaitPointerEventScope {
                    while (true) {
                        val e = awaitPointerEvent(
                            androidx.compose.ui.input.pointer.PointerEventPass.Initial,
                        )
                        if (e.type != PointerEventType.Scroll) continue
                        val dy = e.changes.firstOrNull()?.scrollDelta?.y ?: 0f
                        if (dy == 0f) continue
                        e.changes.forEach { it.consume() }
                        acc += dy
                        val step = acc.toInt().coerceIn(-3, 3)
                        if (step == 0) continue
                        // Excess beyond the cap is DISCARDED, not banked —
                        // a wild inertial burst must not keep paying out.
                        acc = (acc - step).coerceIn(-0.99f, 0.99f)
                        // Rapid notches accumulate against the last GOAL,
                        // not the mid-animation face, or every notch after
                        // the first would be lost to the animation still in
                        // flight.
                        if (!state.isScrollInProgress) goal = -1
                        val base = if (goal >= 0) goal else state.firstVisibleItemIndex
                        val target = (base + step).coerceIn(0, count - 1)
                        if (target != base) {
                            goal = target
                            scope.launch { state.animateScrollToItem(target) }
                        }
                    }
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        // Centre-row guide lines
        Column(Modifier.fillMaxWidth().height(WHEEL_ITEM)) {
            Box(Modifier.fillMaxWidth().height(1.dp).background(MaterialTheme.colorScheme.outlineVariant))
            Spacer(Modifier.weight(1f))
            Box(Modifier.fillMaxWidth().height(1.dp).background(MaterialTheme.colorScheme.outlineVariant))
        }
        LazyColumn(
            state          = state,
            flingBehavior  = fling,
            contentPadding = PaddingValues(vertical = WHEEL_ITEM),
            modifier       = Modifier.fillMaxWidth().height(WHEEL_ITEM * 3),
        ) {
            items(count) { i ->
                val isCentre = i == state.firstVisibleItemIndex && !state.isScrollInProgress
                fun commitTyped() {
                    val idx = indexTyped(typed)
                    typing = false
                    if (idx != null && idx != sel) { lastAgreed = -1; select(idx) }
                }
                Box(
                    Modifier.fillMaxWidth().height(WHEEL_ITEM)
                        .clickable(
                            interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                            indication = null,
                        ) {
                            if (isCentre) { typed = ""; typing = true }
                            else scope.launch { state.animateScrollToItem(i.coerceIn(0, count - 1)) }
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    if (isCentre && typing) {
                        var had by remember { mutableStateOf(false) }
                        androidx.compose.foundation.text.BasicTextField(
                            value = typed,
                            onValueChange = { typed = it.take(12) },
                            singleLine = true,
                            textStyle = MaterialTheme.typography.bodyMedium.copy(
                                color = MaterialTheme.colorScheme.primary, textAlign = TextAlign.Center,
                            ),
                            cursorBrush = androidx.compose.ui.graphics.SolidColor(MaterialTheme.colorScheme.primary),
                            keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                                imeAction = androidx.compose.ui.text.input.ImeAction.Done,
                            ),
                            keyboardActions = androidx.compose.foundation.text.KeyboardActions(onDone = { commitTyped() }),
                            modifier = Modifier.fillMaxWidth()
                                .focusRequester(typeFocus)
                                // (only a field that HAD the keyboard can lose it: a new one is told "not focused" before it
                                // is given it, and taking that for a leaving shut it the moment it opened; 2027-01-01)
                                .onFocusChanged { if (it.isFocused) had = true else if (had) typing = false }
                                .onPreviewKeyEvent { ev ->
                                    if (ev.type != androidx.compose.ui.input.key.KeyEventType.KeyDown) false
                                    else when (ev.key) {
                                        androidx.compose.ui.input.key.Key.Enter,
                                        androidx.compose.ui.input.key.Key.NumPadEnter -> { commitTyped(); true }
                                        androidx.compose.ui.input.key.Key.Escape -> { typing = false; true }
                                        else -> false
                                    }
                                },
                        )
                        LaunchedEffect(Unit) { runCatching { typeFocus.requestFocus() } }
                    } else {
                        Text(
                            text      = items[i % n],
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
}
