package com.eumeter.eureferences.shared

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable

/** A phone shows no bar at a list's edge (the computer's half: eureferences-desktop/…/shared/SideBar.kt). */
@Suppress("UnusedReceiverParameter", "UNUSED_PARAMETER") @Composable internal fun BoxScope.SideBar(s: ScrollState) = Unit
@Suppress("UnusedReceiverParameter", "UNUSED_PARAMETER") @Composable internal fun BoxScope.SideBar(s: LazyListState) = Unit
@Suppress("UnusedReceiverParameter", "UNUSED_PARAMETER") @Composable internal fun BoxScope.AcrossBar(s: ScrollState) = Unit
@Suppress("UnusedReceiverParameter", "UNUSED_PARAMETER") @Composable internal fun BoxScope.SideBarIn(s: LazyListState) = Unit
