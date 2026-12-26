package com.eumeter.eusync.desktop

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update

/**
 * EVERY WAY EUSYNC'S WINDOW COMES FORWARD, by name, and no other (docs/EUSYNC_SPEC.md "Nobody should notice it").
 *
 * Jim, 2026-12-26: "eusync also seems to bringing itself up to front on every unlock recently, please fix, eusync is
 * meant to be nicest oepration when you dont even need to notice it it just works". It was the tray's going at the
 * screen lock ([DeskTray]). So nothing in this program raises the window by itself: it asks here and says why, the
 * reason is written to eusync.log, and ForwardTest fails on a way that is not in this list. A change is told by the
 * tray and, once, by a quiet notice; never by a window. (The tray menu's own "Show / hide window" is the person's
 * press and needs no asking.)
 */
internal enum class Forward(val why: String) {
    /** A press: eusync's launcher, or eumeter's "Open eusync" (a second start knocks on the first). */
    STARTED_AGAIN("started again"),
    /** A press in another family app: its tile, its link, "Open". */
    FAMILY_ASKED("a family app was asked for it"),
    /** A press: eumeter's "Share with eusync". */
    SHARE("a room to share"),
    /** A press: its tab was sent home from another window. */
    TAB_HOME("its tab came home"),
    /** Not a press, and the one question that needs an answer now: the six digits of a first link, asked for on the phone. Once ([com.eumeter.common.LinkHome.codeRaised]). */
    PAIRING("a pairing code to compare"),
    /** Not a press: no icon of eusync's can show anywhere, with the screen unlocked, so without the window it would run unseen (docs/FAMILY_UI.md §22). */
    NO_ICON("no tray icon can show"),
}

internal object Front {
    private val n = MutableStateFlow(0L)
    /** Goes up by one each time the window is to come forward. */
    val asked: StateFlow<Long> = n

    fun come(way: Forward) {
        Forensics.note("window | comes forward: ${way.why}")
        n.update { it + 1 }
    }
}
