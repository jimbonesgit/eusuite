package com.eumeter.look

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect

/**
 * WHAT A WINDOW ADDS TO ITS STRIP ([FamilyTabs]) beside the app's own tabs:
 * other family apps' tabs (docs/SHARED_TABS.md), and, where the strip is the
 * window's title bar too, its buttons. The window provides one
 * ([LocalStripExtras]); without it the strip is what it was. Plain Compose:
 * what is only a desktop's lives in eu-look/desktop.
 */
class StripExtras {
    /** One guest: another app's tab shown here. */
    data class Guest(val id: String, val title: String, val asleep: Boolean = false)

    var guests by mutableStateOf<List<Guest>>(emptyList())
    /** The guest in view, or null: one of the app's own tabs. */
    var shown by mutableStateOf<String?>(null)
    var onPick: (String) -> Unit = {}
    var onClose: (String) -> Unit = {}

    /** The right-click menu of a guest, and of the app's own tab at an index. Empty: none. */
    var guestMenu: (String) -> List<Pair<String, () -> Unit>> = { emptyList() }
    var ownMenu: (Int) -> List<Pair<String, () -> Unit>> = { emptyList() }
    /** A menu is open: a guest's page, which is a window of its own, stands aside for it. */
    var menuOpen by mutableStateOf(false)

    /** A tab is being dragged out: a guest's page stands aside for that too (the drag would end at that window). */
    var dragging by mutableStateOf(false)

    /** Dragging out of the strip (a desktop's drag and drop); counts up as one ends, so the strip lets go of the tab. */
    var guestDrag: @Composable (String) -> Modifier by mutableStateOf({ Modifier })
    var ownDrag: @Composable (Int) -> Modifier by mutableStateOf({ Modifier })
    var dragsEnded by mutableIntStateOf(0)

    /** The strip's empty place (the window is moved by it) and what stands at its end (the window's buttons). */
    var bar: Modifier by mutableStateOf(Modifier)
    var end: (@Composable () -> Unit)? by mutableStateOf(null)

    /** The app's own strips on screen. None (a phone-narrow window with one tab): the window shows one that stands in for it ([FamilyTabs] `standIn`). */
    var strips by mutableIntStateOf(0)

    /** Where the strip is in the window, in pixels; null while none is on screen. A guest's page is what is under it. */
    var strip by mutableStateOf<Rect?>(null)
}

val LocalStripExtras = staticCompositionLocalOf<StripExtras?> { null }
