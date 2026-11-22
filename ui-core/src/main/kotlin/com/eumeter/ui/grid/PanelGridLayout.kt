package com.eumeter.ui.grid

import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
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
 *
 * [contentRows] is for A PAGE OF CONTENT AS TILES (docs/GRID_PRINCIPLE.md;
 * euweather's place page): off — the default, and every grid of tiles there
 * is — nothing below is any different. On, a tile keeps its columns but is
 * AS TALL AS WHAT IT SAYS, and a row begins where the tallest tile ending
 * above it ends ([contentRowsLayout]); [cellHeight] is not used and there is
 * no lazy mode (every tile's height must be known). Each item must be one
 * layout node.
 */
@Composable
fun PanelGridLayout(
    items: List<PanelGridItem>,
    modifier: Modifier = Modifier,
    columnGap: Dp = 8.dp,
    rowGap: Dp    = 8.dp,
    cellHeight: Dp = 36.dp,
    rowWindow: IntRange? = null,
    contentRows: Boolean = false,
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
        if (contentRows) return@Layout contentRowsLayout(shown.map { it.panel }, measurables, constraints.maxWidth, columnGap.roundToPx(), rowGap.roundToPx())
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

/**
 * The grid with rows as tall as their content (see [PanelGridLayout]'s
 * `contentRows`). Columns are exact shares of the width (the pixels left
 * over by the division are spread, so a tile of all eight columns is the
 * full width); a tile is measured that wide and as tall as it wants; grid
 * row r begins at the lowest bottom of the tiles ending at or above it, so
 * tiles that do not share a cell never share a pixel.
 */
private fun MeasureScope.contentRowsLayout(panels: List<PanelBox>, measurables: List<Measurable>, width: Int, colGapPx: Int, rowGapPx: Int): MeasureResult {
    fun x(col: Int) = (width + colGapPx) * col / GRID_COLUMNS
    val placeables = measurables.mapIndexed { i, m ->
        val w = (x(panels[i].gridCol + panels[i].gridColSpan) - x(panels[i].gridCol) - colGapPx).coerceAtLeast(0)
        m.measure(Constraints(minWidth = w, maxWidth = w))
    }
    val rows = panels.maxOfOrNull { it.gridRow + it.gridRowSpan } ?: 0
    val top = IntArray(rows + 1)
    for (r in 0..rows) {
        if (r > 0) top[r] = max(top[r], top[r - 1])
        for (i in placeables.indices) if (panels[i].gridRow == r) {
            val end = r + panels[i].gridRowSpan
            top[end] = max(top[end], top[r] + placeables[i].height + rowGapPx)
        }
    }
    return layout(width, (top[rows] - rowGapPx).coerceAtLeast(0)) {
        placeables.forEachIndexed { i, p -> p.placeRelative(x(panels[i].gridCol), top[panels[i].gridRow]) }
    }
}
