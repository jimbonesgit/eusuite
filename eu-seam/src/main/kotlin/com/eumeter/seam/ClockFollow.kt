package com.eumeter.seam

import android.app.Activity
import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.Bundle
import com.eumeter.common.EuApps
import com.eumeter.common.FamilyContext
import com.eumeter.common.HiddenClock

/**
 * EVERY FAMILY APP ON THE PHONE FOLLOWS EUMETER'S "HIDE THE CLOCK" (Jim,
 * 2026-11-22: "hidden across all apps, all all"; eu-common HiddenClock,
 * docs/ROUTINES.md §11.4), with no setting and no code of its own: this is
 * started by the family door every app already has ([EuFamilyProvider]).
 *
 * How the word arrives, the way the family already learns where the person
 * is: eumeter's FamilyContext broadcast (FAMILY_SEAM, signed-alike apps
 * only) while this process lives, and eumeter's `context` answer asked when
 * one of the app's screens comes to the front (so a process that was not
 * running, or missed a word, is right before anything is read). The last
 * word is kept, with its end, for what is drawn with no screen open (a
 * notification, a widget). No process is ever woken for it.
 *
 * Without eumeter on the phone nothing is hidden: each app is whole alone.
 */
object ClockFollow {
    private const val PREFS = "eu-clock"
    private const val KEY = "word"
    private const val PERMISSION = "com.eumeter.permission.FAMILY_SEAM"
    /** eumeter's door for "Show the clock" (any family app may ask). */
    const val OP_SHOW_CLOCK = "show-clock"
    private const val ASK_EVERY_MS = 20_000L

    @Volatile private var started = false
    @Volatile private var askedAt = 0L

    /** Once per process. eumeter itself decides (ui-core ClockHide) and follows nobody. */
    fun start(ctx: Context) {
        if (started) return
        started = true
        val app = ctx.applicationContext ?: ctx
        if (app.packageName == EuApps.EUMETER.androidPackage) return
        runCatching { HiddenClock.decode(app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, null)) }
        HiddenClock.listeners += { runCatching { app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY, HiddenClock.encode()).apply() } }
        val hear = object : BroadcastReceiver() {
            override fun onReceive(c: Context, intent: Intent) {
                if (intent.action == FamilyContext.ACTION) HiddenClock.follow(FamilyContext.parse(intent.getStringExtra(FamilyContext.EXTRA_JSON)))
            }
        }
        runCatching {
            val filter = IntentFilter(FamilyContext.ACTION)
            // only a sender holding the family's signature permission is heard
            if (Build.VERSION.SDK_INT >= 33) app.registerReceiver(hear, filter, PERMISSION, null, Context.RECEIVER_EXPORTED)
            else app.registerReceiver(hear, filter, PERMISSION, null)
        }
        (app as? Application)?.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            override fun onActivityResumed(activity: Activity) = ask(app)
            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
            override fun onActivityStarted(activity: Activity) = Unit
            override fun onActivityPaused(activity: Activity) = Unit
            override fun onActivityStopped(activity: Activity) = Unit
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
            override fun onActivityDestroyed(activity: Activity) = Unit
        })
    }

    /** Asks eumeter what holds now (a screen came to the front). Off the main thread; eumeter absent = nothing hidden. */
    fun ask(ctx: Context, force: Boolean = false) {
        val now = System.currentTimeMillis()
        if (!force && now - askedAt < ASK_EVERY_MS) return
        askedAt = now
        val app = ctx.applicationContext ?: ctx
        Thread({
            runCatching {
                if (!EuSeam.installed(app, EuApps.EUMETER)) { HiddenClock.set(false); return@runCatching }
                val reply = EuSeam.call(app, EuApps.EUMETER, "context") ?: return@runCatching
                HiddenClock.follow(FamilyContext.parse(reply.getString(FamilyContext.EXTRA_JSON)))
            }
        }, "eu-clock-ask").start()
    }

    /**
     * "SHOW THE CLOCK", from any family app (never a trap): eumeter is told,
     * which brings it back everywhere, and this app shows it at once without
     * waiting for the word to come round.
     */
    fun showAgain(ctx: Context) {
        val app = ctx.applicationContext ?: ctx
        HiddenClock.set(false)
        Thread({
            runCatching { EuSeam.call(app, EuApps.EUMETER, OP_SHOW_CLOCK) }
            ask(app, force = true)
        }, "eu-clock-show").start()
    }
}
