package com.eumeter.seam

import android.content.Context
import android.os.Bundle
import com.eumeter.common.EuApps
import com.eumeter.common.TonesFamily
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * THIS APP'S "TONES FOLLOW THE DAY AND SEASONS", on the phone: kept in the
 * app's own private preferences, on unless the person turned it off.
 * (The look is eu-look's EuTide/EuTones; see TonesFamily for the family rule.)
 *
 * eumeter's "Apply to all family apps" reaches it through the family door:
 * the method [TonesFamily.OP] is answered by [EuFamilyProvider] itself, for
 * every app, so no app's offers need to know it. A call to an app that isn't
 * running starts its process (Android starts a provider for its caller), so
 * an app that is closed takes the value too.
 */
object TonesPref {
    private const val PREFS = "eu-tones"
    private const val KEY = "follow"

    @Volatile private var listener: ((Boolean) -> Unit)? = null

    fun enabled(ctx: Context): Boolean =
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY, true)

    /** Keeps [on] and shows it in this process (when the app has bound its look). */
    fun set(ctx: Context, on: Boolean) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY, on).apply()
        listener?.invoke(on)
    }

    /**
     * At start-up (before setContent): [show] gets the stored choice now and
     * every later change, including one from eumeter. Returns the saver for
     * eu-look's `EuTones.save`.
     */
    fun bind(ctx: Context, show: (Boolean) -> Unit): (Boolean) -> Unit {
        val app = ctx.applicationContext
        listener = show
        show(enabled(app))
        return { on -> set(app, on) }
    }

    /** The door's answer to [TonesFamily.OP]; null (absent) unless eumeter asks with a value. */
    internal fun answer(ctx: Context, arg: String?, caller: String?): Bundle? {
        if (!TonesFamily.mayCallerSet(caller)) return null
        val on = TonesFamily.decode(arg) ?: return null
        set(ctx, on)
        return Bundle().apply { putBoolean("ok", true); putBoolean("on", on) }
    }

    /** A cold start can take a while; still bounded, so a stuck app reads as absent. */
    private const val SET_TIMEOUT_MS = 6_000L

    /**
     * eumeter's master key: sets every installed family app's switch to [on],
     * all at once. Blocking (call off the main thread). Returns the apps that
     * took it; the rest are absent (not installed, older, or too slow).
     */
    fun setAll(ctx: Context, on: Boolean): List<EuApps.App> {
        val targets = TonesFamily.phoneTargets().filter { EuSeam.installed(ctx, it) }
        if (targets.isEmpty()) return emptyList()
        val pool = Executors.newFixedThreadPool(targets.size)
        return try {
            targets.map { app ->
                app to pool.submit(Callable {
                    EuSeam.call(ctx, app, TonesFamily.OP, TonesFamily.encode(on), timeoutMs = SET_TIMEOUT_MS)?.getBoolean("ok") == true
                })
            }.filter { (_, f) -> runCatching { f.get(SET_TIMEOUT_MS + 1_000, TimeUnit.MILLISECONDS) }.getOrDefault(false) }
                .map { it.first }
        } finally { pool.shutdownNow() }
    }
}
