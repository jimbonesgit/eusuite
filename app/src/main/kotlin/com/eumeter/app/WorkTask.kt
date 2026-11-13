package com.eumeter.app

import android.app.Activity
import android.app.ActivityOptions
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import kotlin.math.roundToInt

/**
 * THE WORK TASK (Jim, 2026-11-13: "task switching between note and browser
 * is hard because the note lives in the launcher, not its own app").
 *
 * While eumeter is the phone's home screen, the launcher's task is the HOME
 * task: Android never lists it in Recents, so a note opened inside it could
 * not be switched back to from a browser — Recents only ever showed the
 * browser. Anything opened FROM the home grid therefore opens in a second
 * task, [WorkTaskActivity] (own taskAffinity, singleTask), which Recents
 * treats as an ordinary app. The rules:
 *  - one work task, holding the last thing you opened from home — opening
 *    something else from home replaces what it shows;
 *  - the Home key goes to the home task as always (the work task stays in
 *    Recents, ready to switch back to);
 *  - backing out of the work task to the home destination closes the task
 *    and you land on the real home underneath.
 * When eumeter is NOT the default home nothing changes: everything opens
 * inside the one activity, exactly as before.
 */
object WorkTask {
    const val EXTRA_ROUTE = "workTaskRoute"

    /** When the work task last navigated to the route it was opened for.
     *  The destination's own entrance is skipped just after it: the
     *  window's launch animation already carried the screen in. */
    @Volatile var skipEnterAt: Long = 0L

    /** Should an entrance starting now be skipped? */
    fun skipEnter(): Boolean = System.currentTimeMillis() - skipEnterAt < 400

    /**
     * Open [route] in the work task if this is the launcher's own activity
     * and eumeter is the current home. Returns false when the caller should
     * navigate in place instead.
     */
    fun openFromHome(context: Context, route: String): Boolean {
        val act = context.findActivity() ?: return false
        if (act is WorkTaskActivity) return false
        if (!com.eumeter.app.data.launcher.Euhome.isDefaultHome(act)) return false
        val intent = Intent(act, WorkTaskActivity::class.java)
            .putExtra(EXTRA_ROUTE, route)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        // Grow out of the tapped panel when we know it (the same scale-up
        // Android uses for app icons); otherwise a quick fade over home.
        val view = act.window.decorView
        val opts = com.eumeter.app.ui.motion.MotionAnchor.peek()?.let { r ->
            ActivityOptions.makeScaleUpAnimation(
                view, r.left.roundToInt(), r.top.roundToInt(),
                r.width.roundToInt().coerceAtLeast(1), r.height.roundToInt().coerceAtLeast(1),
            )
        } ?: ActivityOptions.makeCustomAnimation(act, android.R.anim.fade_in, 0)
        return runCatching { act.startActivity(intent, opts.toBundle()); true }.getOrDefault(false)
    }

    tailrec fun Context.findActivity(): Activity? = when (this) {
        is Activity -> this
        is ContextWrapper -> baseContext.findActivity()
        else -> null
    }
}

/** The work task's activity — the same app, minus the HOME role. */
class WorkTaskActivity : MainActivity() {
    override val isWorkTask: Boolean get() = true
}
