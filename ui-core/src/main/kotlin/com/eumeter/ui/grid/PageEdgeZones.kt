package com.eumeter.ui.grid

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.eumeter.look.EuShapes

/**
 * WHERE A CARRIED TILE WOULD GO, said while it is carried (Jim, 2027-01-01: "no visual feedback if it would go to
 * next page or drop on edge of that one at all"). AN EDGE LIGHTS ONLY WHEN LETTING GO MOVES THE TILE to the page there
 * ("dont light up edges to indicate staying on same page"): nothing is lit while a tile is merely carried, nor where
 * there is no page yet; there the words alone say how one is made. [direction] null: nothing is carried.
 */
@Composable
fun BoxScope.PageEdgeZones(direction: Int?, hasPrevious: Boolean, hasNext: Boolean, width: Dp = 20.dp) {
    if (direction == null || direction == 0) return
    val exists = if (direction < 0) hasPrevious else hasNext
    if (exists) Box(
        Modifier.align(if (direction < 0) Alignment.CenterStart else Alignment.CenterEnd).zIndex(14f)
            .fillMaxHeight().width(width)
            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.30f)),
    )
    Text(
        edgeWords(direction, exists),
        Modifier.align(Alignment.Center).zIndex(60f)
            .background(MaterialTheme.colorScheme.surfaceVariant, EuShapes.Pill)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurface,
    )
}

/**
 * The side edge a carried tile is being pushed over: -1, +1, or 0 for none. ONE RULE for the phone's two drags and the
 * computer's. The finger is at the edge ([zone]) AND the tile hangs a quarter of itself off the page, or the finger has
 * carried it right to the edge; so a small tile set down in the last column lies there and lights nothing ("snap
 * jumping to next page over triggers far too easily", Jim, 2026-10-29), and what lights up is what happens on letting
 * go (Jim, 2027-01-01: let go at the lit edge, the tile only ever landed on the page it was on).
 * All in px; [startX] is where the finger took the tile, [dp] one dp.
 */
fun edgePushed(fingerX: Float, startX: Float, tileLeft: Float, tileWidth: Float, pageWidth: Float, zone: Float, dp: Float): Int {
    fun pushed(toEdge: Float, hangs: Float, carried: Float) =
        toEdge < zone && (hangs >= tileWidth / 4f || (toEdge < 6 * dp && carried > 12 * dp))
    return when {
        pushed(fingerX, -tileLeft, startX - fingerX) -> -1
        pushed(pageWidth - fingerX, tileLeft + tileWidth - pageWidth, fingerX - startX) -> +1
        else -> 0
    }
}

/** What happens past this edge: let go for a page that exists; a new page is only made by holding still there. */
fun edgeWords(direction: Int, exists: Boolean): String =
    if (!exists) "Hold still for a new page" else if (direction < 0) "To the page before" else "To the next page"
