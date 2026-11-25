package com.eumeter.desktop.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalWindowInfo
import com.eumeter.desktop.store.DesktopStore
import com.eumeter.desktop.store.DesktopTracked
import com.eumeter.ui.tracked.TrackedPage

/**
 * Asked from outside Settings (home search, the family link
 * eu://eumeter/page/tracked): Settings opens at "What is recorded".
 */
object DesktopTrackedOpen {
    var open by mutableStateOf(false)
}

/** Settings › What is recorded (docs/TRACKED.md), in place of the settings page until [onClose]. */
@Composable
fun TrackedPane(store: DesktopStore, onClose: () -> Unit, onOpenSettings: () -> Unit) {
    val rows = remember(store) { DesktopTracked(store, onOpenSettings) }
    // read again whenever the window comes back to the front: a switch may have been turned in another program
    val focused = LocalWindowInfo.current.isWindowFocused
    var refresh by remember { mutableIntStateOf(0) }
    LaunchedEffect(focused) { if (focused) refresh++ }
    TrackedPage(load = rows::load, onPhone = false, onBack = onClose, refresh = refresh)
}
