package com.eumeter.look

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex

/**
 * A LIST THAT IS REORDERED BY DRAGGING — the family's one way (the model is
 * eumeter's reminder manager, ui-core/…/reminder/ReminderManager.kt, Jim
 * 2026-09-24; shared from here since 2026-11-18). Each row carries a grip
 * ([EuDragRow.Handle]); a finger on the grip lifts the row, which then
 * follows the finger while the rows it passes slide aside by its height,
 * and the move lands ONCE, on release ([onMove] from → to). Rows are not
 * keyed, so the lifted row never changes slot mid-gesture.
 *
 * Not lazy: for the short lists people arrange by hand (places, reminders),
 * inside a page that scrolls as a whole. [movable] says which rows may be
 * lifted; a lifted row never passes one that may not be (so a row pinned
 * at the top, eumeter's "Here" in euweather, stays there).
 */
@Composable
fun <T> EuDragColumn(
    items: List<T>,
    onMove: (from: Int, to: Int) -> Unit,
    modifier: Modifier = Modifier,
    movable: (Int) -> Boolean = { true },
    row: @Composable EuDragRow.(item: T) -> Unit,
) {
    val heights = remember { mutableStateMapOf<Int, Int>() }
    var from by remember { mutableStateOf<Int?>(null) }
    var dy by remember { mutableStateOf(0f) }
    val move by rememberUpdatedState(onMove)
    val canMove by rememberUpdatedState(movable)
    val count = items.size
    // The list changed under a lifted row (a sync, a removal): the lift is dropped, nothing moves.
    if (from != null && from!! !in items.indices) { from = null; dy = 0f }
    fun target(): Int = from?.let { euDragTarget(it, dy, count, { i -> heights[i] ?: 0 }, canMove) } ?: -1

    Column(modifier.fillMaxWidth()) {
        items.forEachIndexed { index, item ->
            val lifted = from
            val shift = if (lifted == null) 0f else euDragShift(index, lifted, target(), dy, heights[lifted] ?: 0)
            val dragging = index == lifted
            val shape = RoundedCornerShape(12.dp)
            val grip = Modifier.pointerInput(index, count) {
                detectDragGestures(
                    onDragStart = { if (canMove(index)) { from = index; dy = 0f } },
                    onDrag = { change, amount -> if (from == index) { change.consume(); dy += amount.y } },
                    onDragEnd = {
                        val f = from
                        val t = target()
                        from = null; dy = 0f
                        if (f != null && t >= 0 && t != f) move(f, t)
                    },
                    onDragCancel = { from = null; dy = 0f },
                )
            }
            Box(
                Modifier
                    .fillMaxWidth()
                    .onGloballyPositioned { heights[index] = it.size.height }
                    .zIndex(if (dragging) 1f else 0f)
                    .graphicsLayer { translationY = shift }
                    .then(
                        if (dragging) Modifier.shadow(4.dp, shape).clip(shape).background(MaterialTheme.colorScheme.surfaceContainerHigh)
                        else Modifier,
                    ),
            ) {
                EuDragRow(index, dragging, if (movable(index) && count > 1) grip else null).row(item)
            }
        }
    }
}

/** What a row of [EuDragColumn] knows of itself: where it is, whether it is lifted, and its grip. */
class EuDragRow internal constructor(
    val index: Int,
    val dragging: Boolean,
    private val grip: Modifier?,
) {
    /** Can this row be lifted at all (there is more than one row, and it is [EuDragColumn]'s movable)? */
    val canDrag: Boolean get() = grip != null

    /**
     * THE GRIP: Material's drag handle, quiet like the rest of the row, in a
     * 40 dp touch area. A row that cannot be lifted keeps the space empty, so
     * the rows' text stays in one column.
     */
    @Composable
    fun Handle(contentDescription: String = "Drag to reorder", modifier: Modifier = Modifier) {
        Box(modifier.size(40.dp).then(grip ?: Modifier), contentAlignment = Alignment.Center) {
            if (grip != null) Icon(
                EuIcons.Drag, contentDescription, Modifier.size(24.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = if (dragging) 1f else 0.6f),
            )
        }
    }
}

/**
 * Where a row lifted from [from] and dragged [dy] pixels would land among
 * [count] rows of [height]s: it passes a neighbour once it is more than half
 * way over it, and never passes a row that is not [movable].
 */
fun euDragTarget(from: Int, dy: Float, count: Int, height: (Int) -> Int, movable: (Int) -> Boolean = { true }): Int {
    if (from !in 0 until count) return -1
    var t = from
    var acc = 0f
    if (dy > 0) {
        while (t + 1 < count && movable(t + 1)) {
            val h = height(t + 1).toFloat()
            if (dy > acc + h / 2f) { acc += h; t++ } else break
        }
    } else {
        while (t - 1 >= 0 && movable(t - 1)) {
            val h = height(t - 1).toFloat()
            if (-dy > acc + h / 2f) { acc += h; t-- } else break
        }
    }
    return t
}

/**
 * How far row [index] is drawn from its own place while the row from [from]
 * is lifted towards [target]: the lifted one follows the finger ([dy]); the
 * rows between slide aside by the lifted row's [liftedHeight].
 */
fun euDragShift(index: Int, from: Int, target: Int, dy: Float, liftedHeight: Int): Float = when {
    index == from -> dy
    from < target && index in (from + 1)..target -> -liftedHeight.toFloat()
    target in 0 until from && index in target until from -> liftedHeight.toFloat()
    else -> 0f
}
