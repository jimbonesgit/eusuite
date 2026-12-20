package com.eumeter.seam

import android.app.Activity
import android.app.Application
import android.content.Context
import android.content.ContextWrapper
import android.os.Bundle
import java.lang.ref.WeakReference

/**
 * THE SCREEN THE PERSON IS ON in this app, so that a thing opened in another family app can be opened
 * ON TOP OF IT ([EuSeam.open]) and Back comes back here (Jim, 2026-12-20: "tapping an appointment or
 * reminder from calendar then back button, is horribly unintuitive"). Many callers hold only the
 * application context; this knows the activity in front. Started by [EuFamilyProvider] as the process starts.
 */
internal object EuFront {
    private var shown: WeakReference<Activity>? = null

    fun start(ctx: Context) {
        (ctx.applicationContext as? Application)?.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            override fun onActivityResumed(activity: Activity) { shown = WeakReference(activity) }
            override fun onActivityPaused(activity: Activity) { if (shown?.get() === activity) shown = null }
            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
            override fun onActivityStarted(activity: Activity) = Unit
            override fun onActivityStopped(activity: Activity) = Unit
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
            override fun onActivityDestroyed(activity: Activity) = Unit
        })
    }

    /** The activity [ctx] is or wraps, else the one in front; null when nothing of this app is on screen. */
    fun of(ctx: Context): Activity? {
        var c: Context? = ctx
        while (c is ContextWrapper) { if (c is Activity) return c.takeIf { !it.isFinishing }; c = c.baseContext }
        return shown?.get()?.takeIf { !it.isFinishing }
    }
}
