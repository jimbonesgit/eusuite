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
 *  - [lastKnown]: the newest place any provider last knew (where another map app has just put the
 *    phone). Nothing is switched on for it; the page shows it at once.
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

    private fun json(l: Location) = json(l.latitude, l.longitude, if (l.hasAccuracy()) l.accuracy else null, l.time)

    /** The newest place the phone last knew, as [json]; "" when it knows none or location is not allowed. */
    @SuppressLint("MissingPermission")
    fun lastKnown(ctx: Context): String {
        if (!allowed(ctx)) return ""
        val lm = ctx.getSystemService(LocationManager::class.java) ?: return ""
        val newest = runCatching { lm.getProviders(true) }.getOrDefault(emptyList())
            .mapNotNull { p -> runCatching { lm.getLastKnownLocation(p) }.getOrNull() }
            .maxByOrNull { it.time } ?: return ""
        return json(newest)
    }

    /** A round of questions still open; [cancel] ends it (the app put away, or a new round). */
    class Asking internal constructor(private val stop: () -> Unit) { fun cancel() = stop() }

    /**
     * One fresh answer from every provider that is on, each handed to [onFix] (as [json]) on the main
     * thread as it comes. null when location is not allowed or nothing is on.
     */
    @SuppressLint("MissingPermission")
    fun ask(ctx: Context, onFix: (String) -> Unit): Asking? {
        if (!allowed(ctx)) return null
        val lm = ctx.getSystemService(LocationManager::class.java) ?: return null
        val on = runCatching { lm.getProviders(true) }.getOrDefault(emptyList()).filter { it != LocationManager.PASSIVE_PROVIDER }
        if (on.isEmpty()) return null
        if (Build.VERSION.SDK_INT >= 30) {
            val signal = CancellationSignal()
            for (p in on) runCatching { lm.getCurrentLocation(p, signal, ctx.mainExecutor) { l -> if (l != null && !signal.isCanceled) onFix(json(l)) } }
            return Asking { signal.cancel() }
        }
        val listeners = ArrayList<LocationListener>()
        for (p in on) {
            val listener = object : LocationListener {
                override fun onLocationChanged(l: Location) { onFix(json(l)) }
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
