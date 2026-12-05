package com.eumeter.look

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/**
 * THE FAMILY'S TAB STRIP: the tabs a person opens, closes and moves, each a
 * place of its own (docs/FAMILY_UI.md §16). ONE LOOK FOR EVERY APP
 * (2026-11-27): eumeter's, eufiles' and euview's strips are [FamilyTabs];
 * euoffice's HTML strip is dressed to these same numbers
 * (euoffice/branding/branding.css, "THE FAMILY'S TABS"). The rules:
 *
 *  - a BAND in `surface`; the chosen tab is the page's own colour
 *    (`background`) continuing up into it: the top two corners round
 *    ([EuTabs.CORNER]) and at its foot a curve outward on each side
 *    ([EuTabs.FOOT]) into the page (euoffice's, the one people liked);
 *  - ONE WIDTH FOR EVERY TAB ([EuTabs.WIDTH], [EuTabs.HEIGHT] tall, no
 *    gaps): a tab sized to its label makes the strip shuffle under the
 *    pointer. A short line parts two tabs, gone beside the chosen one and
 *    the one under the pointer (`surfaceContainerHigh`);
 *  - `labelMedium`, one line, ellipsis;
 *  - a ✕ on each tab while there are two or more (round ground under the
 *    pointer); a middle click on a tab closes it too; a round + after the
 *    last tab opens a new one;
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
    /** 120, not 160: at 160 three tabs filled a phone-width window (Jim: "too wide to start"). */
    val WIDTH = 120.dp
    /** No gap: a line parts them ([FamilyTabs]). */
    val GAP = 0.dp
    /** With [TOP], 36: the height of euoffice's strip (its Qt shell's kShellHeight), so the two match without touching Qt. */
    val HEIGHT = 32.dp
    /** The band above the tabs. */
    val TOP = 4.dp
    val CORNER = 8.dp
    /** How far the chosen tab's foot curves out into each neighbour. */
    val FOOT = 8.dp
    /** The round +. */
    val NEW = 26.dp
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
