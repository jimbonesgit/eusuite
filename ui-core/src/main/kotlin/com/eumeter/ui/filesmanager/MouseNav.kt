package com.eumeter.ui.filesmanager

/**
 * WHICH WAY A MOUSE PRESS ASKS TO GO: -1 back, +1 forward, 0 neither.
 *
 * ONE PUSH IS ONE THING (Jim, 2026-12-17: "mouse clicks or taps being taken as more than one thing"). What Compose
 * calls the back and forward buttons are AWT's buttons 4 and 5. On Linux those are NOT the mouse's side buttons: X11
 * keeps 4 to 7 for the wheel, AWT leaves out the two that scroll up and down, and so its 4 and 5 are the steps of a
 * SIDEWAYS scroll (a touchpad's two fingers pushed left or right send a burst of them) and the side buttons are its 6
 * and 7. Read Compose's way, one sideways push in a folder went back as many folders as it had steps, and the mouse's
 * own back button did nothing. A computer therefore answers by the button's own number ([awt]); a phone, where a
 * mouse's buttons come named, by the names ([named]).
 */
object MouseNav {
    /** AWT's number for X11's button 8, the mouse's back (eu-look's MOUSE_BACK), and for 9, its forward. */
    const val AWT_BACK = 6
    const val AWT_FORWARD = 7

    fun named(back: Boolean, forward: Boolean): Int = when { back -> -1; forward -> 1; else -> 0 }

    /** [button]: the pressed button as AWT numbers it; null when the press came from nowhere AWT knows. */
    fun awt(button: Int?): Int = when (button) { AWT_BACK -> -1; AWT_FORWARD -> 1; else -> 0 }
}
