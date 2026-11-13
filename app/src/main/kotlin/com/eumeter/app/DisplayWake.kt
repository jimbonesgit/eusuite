package com.eumeter.app

import android.app.Activity
import android.os.Build
import android.view.Display
import android.view.ViewTreeObserver
import kotlin.math.abs

/**
 * THE FROZEN RETURN HOME (Jim, 2026-11-09, freeze log + logcat of 10:00):
 * the launcher came back to the front alive — every tap reached it — yet
 * drew nothing for 17 seconds. Its window still believed the screen was
 * OFF: this phone (Android 15) stopped delivering display events to the
 * app while it sat in the background, so the state its window cached at
 * 08:52 (screen off) was never corrected when the screen came on at
 * 10:00:23. On return the first frame drew, then every traversal ended in
 * "Not drawing due to screen off" until some unrelated display change
 * (the touch-boost refresh rate dropping, once the tapping stopped) finally
 * delivered an event and the window "resumed drawing after screen turned
 * on". Tapping prolonged it: each tap re-boosted the rate.
 *
 * The window's cached state is not readable from here, so the SYMPTOM is
 * watched instead: shortly after a resume the decor is invalidated, and if
 * no draw pass follows while the display says ON, the window is stale. The
 * cure is what cured it in the log — a display change: the window asks for
 * the nearest other refresh rate for a moment, which switches the mode and
 * sends every listener a display event; if the device offers no other mode,
 * or the nudge does nothing, the activity is recreated (a fresh window reads
 * the display state afresh). Both are written to the freeze log.
 */
object DisplayWake {
    private const val FIRST_CHECK_MS = 450L
    private const val DRAW_WAIT_MS = 250L
    private const val AFTER_NUDGE_MS = 500L

    fun onResume(activity: Activity) {
        val decor = activity.window?.decorView ?: return
        var draws = 0
        val listener = ViewTreeObserver.OnDrawListener { draws++ }
        runCatching { decor.viewTreeObserver.addOnDrawListener(listener) }.onFailure { return }
        fun stop() = runCatching { if (decor.viewTreeObserver.isAlive) decor.viewTreeObserver.removeOnDrawListener(listener) }
        decor.postDelayed({
            if (activity.isFinishing || activity.isDestroyed) { stop(); return@postDelayed }
            // The first frame after a return draws even on a stale window;
            // the test is whether a LATER invalidate still draws.
            val before = draws
            decor.invalidate()
            decor.postDelayed({
                if (activity.isFinishing || activity.isDestroyed) { stop(); return@postDelayed }
                if (draws > before || displayState(activity) != Display.STATE_ON) { stop(); return@postDelayed }
                val nudged = nudge(activity)
                FreezeWatch.event(
                    "display-stale: screen ON but the window drew nothing ${DRAW_WAIT_MS}ms after an invalidate " +
                        "(the Android 15 cached-process display-event gap) — " + if (nudged) "nudged the refresh rate" else "no other display mode, recreating",
                )
                if (!nudged) { stop(); activity.recreate(); return@postDelayed }
                val afterNudge = draws
                decor.invalidate()
                decor.postDelayed({
                    stop()
                    if (activity.isFinishing || activity.isDestroyed) return@postDelayed
                    if (draws > afterNudge) FreezeWatch.event("display-stale: drawing again after the nudge")
                    else { FreezeWatch.event("display-stale: still not drawing after the nudge — recreating"); activity.recreate() }
                }, AFTER_NUDGE_MS)
            }, DRAW_WAIT_MS)
        }, FIRST_CHECK_MS)
    }

    private fun display(activity: Activity): Display? = runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) activity.display
        else @Suppress("DEPRECATION") activity.windowManager.defaultDisplay
    }.getOrNull()

    private fun displayState(activity: Activity): Int = display(activity)?.state ?: Display.STATE_UNKNOWN

    /** Ask for the nearest other refresh rate at this resolution for a moment; true when there was one. */
    private fun nudge(activity: Activity): Boolean {
        val w = activity.window ?: return false
        val d = display(activity) ?: return false
        val cur = runCatching { d.mode }.getOrNull() ?: return false
        val other = runCatching { d.supportedModes.toList() }.getOrDefault(emptyList())
            .filter { it.physicalWidth == cur.physicalWidth && it.physicalHeight == cur.physicalHeight && abs(it.refreshRate - cur.refreshRate) > 0.5f }
            .minByOrNull { abs(it.refreshRate - cur.refreshRate) } ?: return false
        val lp = w.attributes
        val prevMode = lp.preferredDisplayModeId
        lp.preferredDisplayModeId = other.modeId
        runCatching { w.attributes = lp }.onFailure { return false }
        w.decorView.postDelayed({
            runCatching {
                val back = w.attributes
                back.preferredDisplayModeId = prevMode
                w.attributes = back
            }
        }, 300L)
        return true
    }
}
