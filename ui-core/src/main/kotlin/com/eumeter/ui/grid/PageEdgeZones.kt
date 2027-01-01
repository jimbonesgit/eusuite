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

/** What happens past this edge: let go for a page that exists; a new page is only made by holding still there. */
fun edgeWords(direction: Int, exists: Boolean): String =
    if (!exists) "Hold still for a new page" else if (direction < 0) "To the page before" else "To the next page"
