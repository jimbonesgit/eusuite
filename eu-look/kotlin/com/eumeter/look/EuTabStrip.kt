package com.eumeter.look

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/**
 * THE FAMILY'S TAB STRIP: the tabs a person opens, closes and moves, each a
 * place of its own (docs/FAMILY_UI.md §16). eumeter desktop's strip is the
 * model (desktop/…/ui/App.kt), and these are its numbers and rules:
 *
 *  - a BAND in `surface`; the chosen tab is the page's own colour
 *    (`background`) continuing up into it, the others have no fill;
 *  - ONE WIDTH FOR EVERY TAB ([EuTabs.WIDTH], [EuTabs.GAP] apart): a tab
 *    sized to its label makes the strip shuffle under the pointer;
 *  - the top two corners round ([EuTabs.CORNER]); `labelMedium`, one line,
 *    ellipsis;
 *  - a small ✕ on each tab while there are two or more; a middle click on
 *    a tab closes it too; + after the last tab opens a new one;
 *  - more tabs than fit: the strip scrolls sideways, the WHEEL moves it
 *    (most mice have no sideways wheel), and the chosen tab is brought into
 *    view;
 *  - DRAG TO REORDER where the host can move a tab ([onMove]): the dragged
 *    tab follows the pointer and swaps with a neighbour as it crosses the
 *    neighbour's middle.
 *
 * Not this: a page's fixed sections (Material `TabRow`), a bottom
 * `NavigationBar`, a segmented choice. Those are not tabs a person opens.
 */
object EuTabs {
    val WIDTH = 120.dp
    val GAP = 6.dp
    val CORNER = 8.dp
}

/** [FamilyTabs] for a host that has only titles; a host whose tabs have ids of their own uses that one. */
@Composable
fun EuTabStrip(
    titles: List<String>,
    selected: Int,
    onSelect: (Int) -> Unit,
    onClose: ((Int) -> Unit)?,
    onNew: (() -> Unit)?,
    modifier: Modifier = Modifier,
    /** Moves the tab at [from] to [to] (a neighbour); null = the tabs keep their order. */
    onMove: ((from: Int, to: Int) -> Unit)? = null,
    /** More for the tab at an index (eufiles: somewhere to drop files); nothing by default. */
    tabModifier: @Composable (Int) -> Modifier = { Modifier },
) = FamilyTabs(
    titles.mapIndexed { i, t -> TabItem("tab$i", t) }, selected, onSelect, onClose, onNew, modifier,
    onMove = onMove, tabModifier = tabModifier,
)
