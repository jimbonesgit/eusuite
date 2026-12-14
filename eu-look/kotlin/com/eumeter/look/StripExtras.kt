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
    companion object { val NONE: () -> List<Pair<String, () -> Unit>> = { emptyList() } }

    /** One guest: another app's tab shown here. [owner]: whose (its icon shows, as a site's in a browser tab); [badge]: it has something new (the family's orb). */
    data class Guest(val id: String, val title: String, val asleep: Boolean = false, val owner: String = "", val badge: Boolean = false,
                     /** One of the owner's own tabs that never closes: no ✕ (while others are there). */
                     val fixed: Boolean = false,
                     /** Another program's window held here (docs/SHARED_TABS.md §21): its program's icon, a file ([windowIcon] draws it). */
                     val iconFile: String? = null)

    /** The icon of a family app, by name, for its guest tabs (a desktop's: eu-look/desktop HostTabs); null: none. */
    var guestIcon: @Composable (String) -> androidx.compose.ui.graphics.painter.Painter? by mutableStateOf({ _ -> null })

    var guests by mutableStateOf<List<Guest>>(emptyList())

    /** A program's icon from its file, for a tab holding its window (a desktop's: eu-look/desktop HostTabs); null: none. */
    var windowIcon: @Composable (String) -> androidx.compose.ui.graphics.painter.Painter? by mutableStateOf({ _ -> null })

    /**
     * A WINDOW DRAGGED OVER THE STRIP (docs/SHARED_TABS.md §22): where the pointer is, in the window's pixels from its left
     * (null: none is). The strip shows where it would go and says it in [incomingAt] (the place among the guests).
     */
    var incoming by mutableStateOf<Float?>(null)
    var incomingAt = 0

    /** More for the strip's +, under a right click and the tabs' "Bring in a window…" (the open windows to bring in). */
    var plusMenu: () -> List<Pair<String, () -> Unit>> = NONE
    var plusMenuOpen by mutableStateOf(false)
    /** The guest in view, or null: one of the app's own tabs. */
    var shown by mutableStateOf<String?>(null)
    var onPick: (String) -> Unit = {}
    var onClose: (String) -> Unit = {}

    /** The right-click menu of a guest, and of the app's own tab at an index. Empty: none. */
    var guestMenu: (String) -> List<Pair<String, () -> Unit>> = { emptyList() }
    var ownMenu: (Int) -> List<Pair<String, () -> Unit>> = { emptyList() }
    /** The app's own tab at an index as a family link (what opens it again elsewhere), and its title; null: it can't be handed over. Set by the screen that owns the tabs. */
    var ownLink: (Int) -> Pair<String, String>? = { null }
    /** Closes the app's own tab at an index (it has gone to another app). */
    var ownClose: (Int) -> Unit = {}

    /** THE TABS CLOSED IN THIS WINDOW, newest last ([ClosedTabs]): the app's own, and the guests'. */
    val closed = ClosedTabs()
    /** Puts one of the app's own closed tabs back at its place, as it was, and turns to it; false: it cannot come back
     *  (what it held is gone). Set by the screen that owns the tabs, which also pushes them as they close. */
    var ownReopen: (ClosedTabs.Own) -> Boolean = { false }
    /** Brings back a closed guest, or says that a closed window cannot come back (a desktop's: eu-look/desktop HostTabs). */
    var guestReopen: (ClosedTabs.Entry) -> Unit = {}

    /**
     * CTRL+SHIFT+T, and a tab's "Reopen closed tab": the tab closed last comes back where it was. One of the app's own
     * that cannot come back is passed over for the one closed before it: never a wrong thing in its place. False: nothing to bring back.
     */
    fun reopenClosed(): Boolean {
        while (true) {
            val e = closed.pop() ?: return false
            if (e is ClosedTabs.Own) { if (ownReopen(e)) { shown = null; return true } else continue }
            guestReopen(e)
            return true
        }
    }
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
