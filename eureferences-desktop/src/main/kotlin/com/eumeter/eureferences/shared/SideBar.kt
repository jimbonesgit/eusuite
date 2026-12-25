package com.eumeter.eureferences.shared

import androidx.compose.foundation.ScrollState
import com.eumeter.look.desk.EuScrollbar
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.ui.platform.testTag
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.rememberScrollbarAdapter
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier

/** The bar at a list's edge, for a mouse, in the family's style (eu-look EuScrollbar); the phone's half draws none: eureferences/…/shared/SideBar.kt. */
@Composable internal fun BoxScope.SideBar(s: ScrollState) = EuScrollbar(rememberScrollbarAdapter(s), Modifier.align(Alignment.CenterEnd).fillMaxHeight())
@Composable internal fun BoxScope.SideBar(s: LazyListState) = EuScrollbar(rememberScrollbarAdapter(s), Modifier.align(Alignment.CenterEnd).fillMaxHeight())
/** The bar under what is wider than its room (a page of the reader made larger). */
@Composable internal fun BoxScope.AcrossBar(s: ScrollState) = androidx.compose.foundation.HorizontalScrollbar(rememberScrollbarAdapter(s), Modifier.align(Alignment.BottomCenter).fillMaxWidth().testTag("across"), style = com.eumeter.look.desk.euScrollbarStyle())
/** The bar of a list that is only as tall as what is in it (a chooser's): as tall as the list, at its edge. */
@Composable internal fun BoxScope.SideBarIn(s: LazyListState) = EuScrollbar(rememberScrollbarAdapter(s), Modifier.matchParentSize().wrapContentWidth(Alignment.End))
