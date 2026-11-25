package com.eumeter.ui.grid

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.unit.IntOffset
import kotlin.math.roundToInt

/**
 * THE BUMP PREVIEW — a drag shows what letting go will do.
 *
 * While a held panel hovers where a drop would bump a neighbour aside, that
 * neighbour slides to the cell it will land in, and slides back when the
 * pointer moves on (Jim, 2026-09-30: "live movement options before
 * dropping to show where things go like android home screen").
 *
 * DRAWING ONLY. The stored position is not touched until the release, and
 * the cell shown is [GridEdit.displacementFor]'s answer — the call the
 * release itself makes, over the same panels — so the preview cannot
 * promise a landing the drop does not give.
 *
 * One implementation for the phone's edit grid and the desktop's, so the
 * two cannot move differently.
 */

/** The panel a drop would bump aside, and the cell it would land in. */
data class GridBump(val id: Long, val col: Int, val row: Int)

/** The slide out to the previewed cell, and back. */
const val BUMP_SLIDE_MS = 160

/**
 * How long a bumped tile is HELD at its previewed cell after the drop.
 * The write lands a few frames after the finger lifts (a database round
 * trip on the phone, a store revision on the desktop); without the hold the
 * tile started back to its old cell and then jumped to the new one.
 */
const val BUMP_SETTLE_MS = 1_000L

/**
 * The offset to ADD to a tile's stored position: zero for every tile but
 * the one [bump] names. Read it inside `Modifier.offset { }` — the value
 * changes per frame while sliding, and only placement should follow it.
 *
 * [col]/[row] are the tile's STORED cell. Once they equal the bump's cell
 * the drop has been written: the tile is drawn where it is stored and the
 * slide is dropped at once, never animated — it is already there.
 */
@Composable
fun rememberBumpSlide(
    panelId: Long,
    bump: GridBump?,
    col: Int, row: Int,
    colStride: Float, rowStride: Float,
    /** Where a row begins when rows are not even (a page of content, [GridRows]); null = row × [rowStride]. */
    rowTop: ((Int) -> Float)? = null,
): () -> IntOffset {
    val mine = bump?.takeIf { it.id == panelId }
    // The difference of the two cells' OWN rounded positions, so the slid
    // tile rests on exactly the pixels the stored one will.
    val target = if (mine == null) IntOffset.Zero else IntOffset(
        (mine.col * colStride).roundToInt() - (col * colStride).roundToInt(),
        if (rowTop != null) rowTop(mine.row).roundToInt() - rowTop(row).roundToInt()
        else (mine.row * rowStride).roundToInt() - (row * rowStride).roundToInt(),
    )
    val landed = mine != null && target == IntOffset.Zero
    val slide = remember(panelId) { Animatable(IntOffset.Zero, IntOffset.VectorConverter) }
    LaunchedEffect(panelId, target, landed) {
        if (landed) slide.snapTo(IntOffset.Zero)
        // A tile at rest stays at rest: no animation is started (and no
        // frames asked for) by the tiles nothing is happening to.
        else if (slide.value != target) slide.animateTo(target, tween(BUMP_SLIDE_MS))
    }
    return { if (landed) IntOffset.Zero else slide.value }
}
