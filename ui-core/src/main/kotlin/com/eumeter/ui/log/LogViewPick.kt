package com.eumeter.ui.log

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.eumeter.look.EuIcons
import com.eumeter.look.EuTooltip
import com.eumeter.look.EuViewOption
import com.eumeter.look.EuViewPick

/**
 * THE LOG'S VIEWS as glyphs, phone and desktop alike (Jim, 2026-11-20:
 * "design icons", "same icons everywhere"): Browse · Timeline · Grid in the
 * family's one view control ([EuViewPick]), never word chips. The words are
 * each glyph's tooltip and content description.
 */
val logViewOptions: List<EuViewOption<LogViewMode>> = listOf(
    EuViewOption(LogViewMode.BROWSE, EuIcons.Browse, "Browse"),
    EuViewOption(LogViewMode.TIMELINE, EuIcons.Timeline, "Timeline"),
    EuViewOption(LogViewMode.GRID, EuIcons.GridView, "Grid"),
)

@Composable
fun LogViewPick(
    mode: LogViewMode,
    onSelect: (LogViewMode) -> Unit,
    modifier: Modifier = Modifier,
    tooltip: EuTooltip? = null,
) {
    EuViewPick(logViewOptions, mode, onSelect, modifier, tooltip)
}
