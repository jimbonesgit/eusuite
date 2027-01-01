package com.eumeter.eumaps

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.CancellationSignal
import android.os.Looper
import java.util.Locale

/**
 * WHERE YOU ARE, AT ONCE (Jim, 2026-12-28: "takes forever to find me despite google maps being used for
 * GPS that very minute, the phone knows where it is"). The page's own way (the WebView's geolocation)
 * asks ONE of the phone's providers for a new answer and never reads what the phone already knows: the
 * satellites when a precise place is asked, which indoors can take a long while or never come. Two
 * phone things mend that, both only where location was ALREADY allowed for eumaps (no new permission):
 *
 *  - [lastKnown]: the best of the places every provider last knew (where another map app has just put the
 *    phone) and the last one eumaps recorded, which still stands after a restart of the phone, when Android
 *    itself knows none. Nothing is switched on for it; the page reads it before it draws anything.
 *  - [ask]: one fresh answer asked of every provider that is on (fused, network, satellites) at the
 *    same moment. Each answer goes to the page as it comes; the page keeps the finest.
 *
 * Nothing here is kept or sent: the answers go to the page and nowhere else.
 */
object HereNow {
    private fun allowed(ctx: Context) =
        ctx.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            ctx.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

    /** What the page reads: { lat, lon, accuracy (metres), at (the fix's own clock time, ms) }. */
    fun json(lat: Double, lon: Double, accuracy: Float?, at: Long): String =
        String.format(Locale.ROOT, "{\"lat\":%.6f,\"lon\":%.6f,\"accuracy\":%s,\"at\":%d}", lat, lon,
            if (accuracy != null && accuracy > 0f && !accuracy.isNaN() && !accuracy.isInfinite()) String.format(Locale.ROOT, "%.1f", accuracy) else "null", at)

    /** A place the phone was at, when, and how finely that is known (metres). */
    data class Known(val lat: Double, val lon: Double, val accuracy: Float?, val at: Long) {
        fun json() = json(lat, lon, accuracy, at)
    }

    /** (When: by how long ago the phone itself counts it, so a clock set wrong, or the satellites' own, makes no place old.) */
    private fun known(l: Location) = Known(l.latitude, l.longitude, if (l.hasAccuracy()) l.accuracy else null,
        System.currentTimeMillis() - maxOf(0L, android.os.SystemClock.elapsedRealtimeNanos() - l.elapsedRealtimeNanos) / 1_000_000)

    /**
     * Which of them says best where the phone is at [now]: its own circle, widened by a walk's pace for its age.
     * So a satellite fix of a minute ago is kept over a mast's circle of now, and a fix of this morning is not.
     */
    fun best(of: List<Known>, now: Long): Known? =
        of.filter { it.at > 0 }.minByOrNull { (it.accuracy ?: 2000f) + maxOf(0L, now - it.at) / 1000.0 * 1.4 }

    /** Where the phone most likely is, from what is already known; null when nothing is or location is not allowed. */
    @SuppressLint("MissingPermission")
    fun lastKnown(ctx: Context): Known? {
        if (!allowed(ctx)) return null
        val lm = ctx.getSystemService(LocationManager::class.java) ?: return null
        val all = runCatching { lm.allProviders }.getOrDefault(emptyList())
            .mapNotNull { p -> runCatching { lm.getLastKnownLocation(p) }.getOrNull() }.map(::known)
        return best(all + listOfNotNull(LocationLog.last(ctx)), System.currentTimeMillis())
    }

    /** A round of questions still open; [cancel] ends it (the app put away, or a new round). */
    class Asking internal constructor(private val stop: () -> Unit) { fun cancel() = stop() }

    /**
     * One fresh answer from every provider that is on, each handed to [onFix] on the main
     * thread as it comes. null when location is not allowed or nothing is on.
     */
    @SuppressLint("MissingPermission")
    fun ask(ctx: Context, onFix: (Known) -> Unit): Asking? {
        if (!allowed(ctx)) return null
        val lm = ctx.getSystemService(LocationManager::class.java) ?: return null
        val on = runCatching { lm.getProviders(true) }.getOrDefault(emptyList()).filter { it != LocationManager.PASSIVE_PROVIDER }
        if (on.isEmpty()) return null
        if (Build.VERSION.SDK_INT >= 30) {
            val signal = CancellationSignal()
            for (p in on) runCatching { lm.getCurrentLocation(p, signal, ctx.mainExecutor) { l -> if (l != null && !signal.isCanceled) onFix(known(l)) } }
            return Asking { signal.cancel() }
        }
        val listeners = ArrayList<LocationListener>()
        for (p in on) {
            val listener = object : LocationListener {
                override fun onLocationChanged(l: Location) { onFix(known(l)) }
                @Deprecated("called by Android before 10") override fun onStatusChanged(provider: String?, status: Int, extras: android.os.Bundle?) {}
                override fun onProviderEnabled(provider: String) {}
                override fun onProviderDisabled(provider: String) {}
            }
            @Suppress("DEPRECATION")
            if (runCatching { lm.requestSingleUpdate(p, listener, Looper.getMainLooper()) }.isSuccess) listeners += listener
        }
        return Asking { for (l in listeners) runCatching { lm.removeUpdates(l) } }
    }
}
