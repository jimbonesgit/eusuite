package com.eumeter.desk

import java.awt.AWTEvent
import java.awt.Component
import java.awt.EventQueue
import java.awt.Toolkit
import java.awt.event.InputEvent
import java.awt.event.MouseEvent
import java.awt.event.MouseWheelEvent

/**
 * A SIDEWAYS PUSH SCROLLS SIDEWAYS, IN EVERY APP (Jim, 2027-01-01: "sidescroll on eufiles and likely other desktop
 * doesnt register").
 *
 * Under X11 (and XWayland) two fingers pushed sideways, or a wheel tilted, arrive as presses of the mouse's buttons 6
 * and 7. AWT renumbers them 4 and 5 and hands them on as BUTTON PRESSES, never as scrolling, so nothing in a Compose
 * window that scrolls sideways ever heard of them; eumeter's home pages and tab strip each had a mend of their own and
 * every other place had none. Here, before any window sees it, each such press becomes one step of the wheel with Shift
 * held, which Compose and Swing both take as sideways; its release and click are dropped (one step, not three).
 * One step is as far as one step of the same touchpad up or down.
 *
 * The step says what it was ([Step]): eumeter's home turns ONE page for a whole push and counts the presses
 * (PageSwipe.kt PressVote). The mouse's back and forward are 6 and 7 here and are left alone.
 *
 * Put in once per program, by [WindowMemory] when it takes a window on; a window without it calls [install].
 */
object SidewaysPush {
    const val LEFT = 4
    const val RIGHT = 5

    /** A sideways push's one step. [left]: which way. */
    class Step(source: Component, e: MouseEvent, val left: Boolean) : MouseWheelEvent(
        source, MOUSE_WHEEL, e.`when`, (e.modifiersEx and KEYS) or InputEvent.SHIFT_DOWN_MASK,
        e.x, e.y, e.xOnScreen, e.yOnScreen, 0, false, WHEEL_UNIT_SCROLL, 3, if (left) -1 else 1, if (left) -1.0 else 1.0,
    )

    private const val KEYS = InputEvent.CTRL_DOWN_MASK or InputEvent.ALT_DOWN_MASK or InputEvent.META_DOWN_MASK

    /** What is handed on in place of [e]: itself, a [Step], or nothing (the push's release and click). */
    internal fun instead(e: AWTEvent): AWTEvent? {
        if (e !is MouseEvent || e is MouseWheelEvent || (e.button != LEFT && e.button != RIGHT)) return e
        return if (e.id == MouseEvent.MOUSE_PRESSED) Step(e.component, e, left = e.button == LEFT) else null
    }

    private class Queue : EventQueue() {
        override fun dispatchEvent(event: AWTEvent) { instead(event)?.let { super.dispatchEvent(it) } }
    }

    private var on = false

    /** Once per program; only where the buttons mean this (X11). */
    @Synchronized fun install() {
        if (on) return
        on = true
        runCatching {
            val t = Toolkit.getDefaultToolkit()
            if (t.javaClass.simpleName == "XToolkit") t.systemEventQueue.push(Queue())
        }
    }
}
