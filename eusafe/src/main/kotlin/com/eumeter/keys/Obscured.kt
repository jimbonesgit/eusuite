package com.eumeter.keys

import android.app.Activity
import android.view.MotionEvent

/**
 * A TAP THAT CAME THROUGH, OR BESIDE, ANOTHER APP'S WINDOW IS NOT TAKEN (2026-12-24, docs/EUSAFE.md §14.41).
 *
 * An app allowed to draw over others can lay a window over eusafe: over a button, to have a tap meant for itself
 * land on "Fill anyway"; or over the words only, leaving the button bare, so the person reads the other app's
 * words and presses eusafe's button. Android marks a touch for both cases. Until this date eusafe looked at the
 * first only, on one view of the fill prompt, and its questions were separate dialog windows that looked at neither.
 *
 *  - [COVERED]: another app's window is over the very point touched. Dropped on every screen of eusafe.
 *  - [BESIDE]: another app's window is somewhere over eusafe's window. Dropped on the prompts that come up over
 *    other apps and end in something going out (filling, a passkey): there the words decide, and they must be
 *    eusafe's. On eusafe's own screen it is let through: a chat bubble at the screen's edge would otherwise shut
 *    the whole app, and nothing there goes out to another app at a tap.
 *
 * Android's own windows and accessibility services are not "another app" to this mark. What is dropped is said, so
 * a dead button is never a riddle.
 *
 * AND OTHER APPS' WINDOWS ARE HIDDEN OUTRIGHT while a screen of eusafe is in front ([hide]; Android 12 and later).
 * That takes the permission HIDE_OVERLAY_WINDOWS, which eusafe holds since 2026-12-24 by Jim's word that day ("yes
 * to … the permission"; it had been asked of him, docs/FOR_JIM_DECISIONS.md B21.8): granted at install, never asked
 * of the person, and it gives eusafe sight of nothing and reach into nothing. The dropping of touches above stays,
 * for Android 11 and for whatever a phone's maker lets through. One window with that mark hides them for as long as
 * it is on screen, so a question that opens as a window of its own over an eusafe screen is covered too; on
 * Android 11 such windows get [guardWindows].
 */
object Obscured {
    const val COVERED = MotionEvent.FLAG_WINDOW_IS_OBSCURED
    const val BESIDE = MotionEvent.FLAG_WINDOW_IS_PARTIALLY_OBSCURED

    /** Whether a touch with these [flags] is dropped; [prompt]: on a prompt over another app. */
    fun drops(flags: Int, prompt: Boolean): Boolean = flags and COVERED != 0 || (prompt && flags and BESIDE != 0)

    /** While this activity's window is in front, Android shows no other app's window over the screen (Android 12+; before that, the dropped touches alone). */
    fun hide(activity: Activity) {
        // NOTHING OF EUSAFE'S OWN SCREENS IS ANOTHER AUTOFILL SERVICE'S TO READ OR FILL (2026-12-24, docs/EUSAFE.md §14.45):
        // where the person's autofill service is another app's, a box of eusafe's (a login's password while it is
        // edited, the PIN) would be handed to that service like any app's. The whole window says it is not for
        // autofill, its boxes with it. Set here because every screen of eusafe comes through here.
        runCatching { activity.window.decorView.importantForAutofill = android.view.View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS }
        if (android.os.Build.VERSION.SDK_INT >= 31) runCatching { activity.window.setHideOverlayWindows(true) }
        runCatching { activity.window.decorView.viewTreeObserver.addOnWindowFocusChangeListener { guardWindows() } }
    }

    /** eusafe's own screen is treated as a prompt (a tap beside another app's window is dropped too) while its unlock is in front. */
    fun asPrompt(locked: Boolean): Boolean = locked

    /**
     * THE WINDOWS OF THEIR OWN: a question inside eusafe's own screens ("Delete this login?", the generator, a menu)
     * is a window of its own, which the activity's [drop] never sees. Each time a screen of eusafe loses or gains
     * the front, as it does when such a window opens over it, every window of eusafe is told to take no touch that
     * came through another app's window (Android's own filter: the [COVERED] case; such a touch is dropped without
     * a word, unlike [drop]'s). The [BESIDE] case is NOT caught in those windows. On Android 12 and later they are
     * covered by [hide] as well, but for another app's see-through screen on top, which is no overlay window; on
     * Android 11 this filter is all they have. Returns how many windows were newly told. NEVER SEEN AT WORK: on the
     * emulator (Android 17) the hiding leaves no window of another app to tap through, and there is no Android 11
     * phone or image here (docs/EUSAFE.md §14.43, §14.44).
     */
    internal fun guardWindows(): Int = runCatching {
        android.view.inspector.WindowInspector.getGlobalWindowViews().count { v ->
            // (and no window of eusafe is another autofill service's to read: a question's window is a view tree of
            // its own, which the mark on the activity's window in [hide] does not reach; 2026-12-24, §14.46)
            if (v.importantForAutofill != android.view.View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS) v.importantForAutofill = android.view.View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
            (!v.filterTouchesWhenObscured).also { if (it) v.filterTouchesWhenObscured = true }
        }
    }.getOrDefault(0)

    private var saidAt = 0L

    /** True where [ev] is dropped: the activity's dispatchTouchEvent then takes it and passes nothing on. */
    fun drop(activity: Activity, ev: MotionEvent, prompt: Boolean): Boolean {
        if (!drops(ev.flags, prompt)) return false
        val now = android.os.SystemClock.elapsedRealtime()
        if (ev.actionMasked == MotionEvent.ACTION_DOWN && now - saidAt > 4_000) {
            saidAt = now
            android.widget.Toast.makeText(activity, "Another app is drawing over the screen (a bubble, a floating button, a filter). eusafe takes no tap while it does: close it and try again.", android.widget.Toast.LENGTH_LONG).show()
        }
        return true
    }
}
