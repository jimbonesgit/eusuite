package com.eumeter.ui.grid

import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.eumeter.ui.model.PanelBox
import kotlin.math.ceil
import kotlin.math.max

const val GRID_COLUMNS = 8

data class PanelGridItem(
    val panel: PanelBox,
    val content: @Composable () -> Unit,
)

/**
 * Custom 8-column panel grid layout.
 *
 * Panels are placed by their (gridCol, gridRow) coordinates with colSpan/rowSpan support.
 * Items are rendered in sortOrder order; each occupies its declared grid cells.
 * The layout height is determined by the tallest occupied row.
 *
 * This is a vertically scrollable grid — wrap in a LazyColumn or ScrollableColumn at the
 * call site for scrolling behaviour.
 *
 * [rowWindow], when given, is the grid's LAZY MODE (a folder of thousands of
 * files, eufiles): only the tiles meeting those rows are composed, each under
 * its own key, while the layout still takes the height of every tile — so a
 * scroll around it measures the whole grid and the grid draws only what is
 * near the screen. Null (eumeter's home) composes every tile, as always.
 */
@Composable
fun PanelGridLayout(
    items: List<PanelGridItem>,
    modifier: Modifier = Modifier,
    columnGap: Dp = 8.dp,
    rowGap: Dp    = 8.dp,
    cellHeight: Dp = 36.dp,
    rowWindow: IntRange? = null,
) {
    val shown = if (rowWindow == null) items
        else items.filter { it.panel.gridRow <= rowWindow.last && it.panel.gridRow + it.panel.gridRowSpan - 1 >= rowWindow.first }
    Layout(
        content = {
            if (rowWindow == null) items.forEach { item -> item.content() }
            else shown.forEach { item -> key(item.panel.id) { item.content() } }
        },
        modifier = modifier,
    ) { measurables, constraints ->
        val totalGapWidth = columnGap.roundToPx() * (GRID_COLUMNS - 1)
        val cellWidth = (constraints.maxWidth - totalGapWidth) / GRID_COLUMNS
        val cellHeightPx = cellHeight.roundToPx()
        val colGapPx = columnGap.roundToPx()
        val rowGapPx = rowGap.roundToPx()

        val placeables = measurables.mapIndexed { index, measurable ->
            val panel = shown[index].panel
            val itemWidth  = cellWidth * panel.gridColSpan + colGapPx * (panel.gridColSpan - 1)
            val itemHeight = cellHeightPx * panel.gridRowSpan + rowGapPx * (panel.gridRowSpan - 1)
            measurable.measure(
                Constraints.fixed(itemWidth, itemHeight)
            )
        }

        // Compute total height needed
        val maxRow = items.maxOfOrNull { it.panel.gridRow + it.panel.gridRowSpan - 1 } ?: 0
        val totalHeight = (maxRow + 1) * cellHeightPx + maxRow * rowGapPx

        layout(
            width  = constraints.maxWidth,
            height = totalHeight.coerceAtLeast(0),
        ) {
            placeables.forEachIndexed { index, placeable ->
                val panel = shown[index].panel
                val x = panel.gridCol * (cellWidth + colGapPx)
                val y = panel.gridRow * (cellHeightPx + rowGapPx)
                placeable.placeRelative(x, y)
            }
        }
    }
}
