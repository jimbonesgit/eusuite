package com.eumeter.ui.filesmanager

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/**
 * THE BAR AT A LIST'S EDGE (Jim, 2026-12-26: a scrollbar missing in eufiles on the computer). eufiles' screens are
 * drawn by the phone and the computer alike, and none of them had a bar: a folder of thousands gave a mouse nothing
 * to take hold of and no sign of where in it one stood. Every surface of eufiles that scrolls up and down now has
 * the family's bar at its right edge where a mouse is used (eu-look `EuScrollbar`, given through [LocalEdgeBars] by
 * eufiles on the computer), and nothing on a phone, where a finger scrolls.
 *
 * THE RULE, held by scripts/check-family-look.py (kind `scroll`): in eufiles nothing calls `LazyColumn(` or
 * `.verticalScroll(` but through this file. A list is a [BarLazyColumn], a scrolling column a [BarColumn], and a
 * surface that scrolls some other way (the tile grid, home) puts an [EdgeBar] over itself in a Box.
 */
class EdgeBars(
    val list: @Composable (LazyListState, Modifier) -> Unit,
    val column: @Composable (ScrollState, Modifier) -> Unit,
)

/** How wide the bar is (eu-look's style): the strip of a list where a press is the bar's and not a row's. */
internal val EdgeBarWidth = 8.dp

/** Who draws the bars: eufiles on the computer says; null (a phone) draws none. */
val LocalEdgeBars = staticCompositionLocalOf<EdgeBars?> { null }

// (as tall as the box it lies over and at its right edge, without making the box any larger than what scrolls in it)
private val BoxScope.atEdge: Modifier get() = Modifier.matchParentSize().wrapContentWidth(Alignment.End)

/** The bar of [state] over the right edge of this box. */
@Composable internal fun BoxScope.EdgeBar(state: LazyListState) { LocalEdgeBars.current?.list?.invoke(state, atEdge) }
@Composable internal fun BoxScope.EdgeBar(state: ScrollState) { LocalEdgeBars.current?.column?.invoke(state, atEdge) }

/** A list with its bar. [modifier] is the list's place and size, as it was `LazyColumn`'s. */
@Composable
internal fun BarLazyColumn(modifier: Modifier = Modifier, state: LazyListState = rememberLazyListState(), content: LazyListScope.() -> Unit) {
    // (what scrolls is at least as large as the place it was given, as when it stood there alone)
    Box(modifier, propagateMinConstraints = true) {
        LazyColumn(Modifier.fillMaxWidth(), state = state, content = content)
        EdgeBar(state)
    }
}

/** A column that scrolls, with its bar (a dialog's long body). [modifier] is its place and size, before the scroll. */
@Composable
internal fun BarColumn(
    modifier: Modifier = Modifier, scroll: ScrollState = rememberScrollState(),
    verticalArrangement: Arrangement.Vertical = Arrangement.Top, content: @Composable ColumnScope.() -> Unit,
) {
    // (what scrolls is at least as large as the place it was given, as when it stood there alone)
    Box(modifier, propagateMinConstraints = true) {
        Column(Modifier.fillMaxWidth().verticalScroll(scroll), verticalArrangement = verticalArrangement, content = content)
        EdgeBar(scroll)
    }
}
