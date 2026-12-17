package com.eumeter.ui.grid

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos

/**
 * A HOME ARRIVES WITH WHAT IS ON THE SCREEN (Jim, 2026-12-17: "going between tabs or back home can be weirdly jumpy
 * and slow"). A page of tiles was built whole before its first picture, the tiles far below the window's edge too, and
 * every return home paid for all of them. Now the rows in view come first and the rest follow, a little at each frame,
 * from [restAfterMs] on (so a screen's own entrance is not disturbed), or at once where the person scrolls to them.
 * Nothing moves when they come: the grid has its full height from the first frame. Once here, a row stays.
 *
 * [inView] is asked, not followed: the rows meeting the window now, generously.
 */
@Composable
fun rememberArrivingRows(rowCount: Int, restAfterMs: Long = 120, inView: () -> IntRange): IntRange {
    val view by rememberUpdatedState(inView)
    var here by remember { mutableStateOf(inView()) }
    LaunchedEffect(rowCount) {
        val began = withFrameNanos { it }
        while (here.first > 0 || here.last < rowCount - 1) {
            val now = withFrameNanos { it }
            val rest = now - began >= restAfterMs * 1_000_000
            here = grown(here, view(), if (rest) ROWS_A_FRAME else 0)
        }
    }
    return here
}

/** The rows here, with those in view now and [more] on either side. Never fewer than before. */
internal fun grown(here: IntRange, inView: IntRange, more: Int): IntRange =
    (minOf(here.first, inView.first) - more).coerceAtLeast(0)..maxOf(here.last, inView.last) + more

private const val ROWS_A_FRAME = 2
