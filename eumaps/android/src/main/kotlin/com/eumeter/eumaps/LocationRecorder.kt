package com.eumeter.eumaps

import android.Manifest
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.location.LocationRequest
import android.os.Build
import org.json.JSONObject

/**
 * "RECORD WHERE I GO" (Settings, and the one gentle card that asks): off until the person says
 * yes. Then Android hands eumaps location fixes in the background, and each one is kept
 * ([LocationLog]) and, when Settings › "Saved places for eumeter's routines" is on, read for
 * arriving at and leaving saved places ([PlaceTriggers]).
 *
 * Battery first, no foreground service, no Play services:
 *  - the PASSIVE provider: fixes other apps (or eumaps' own map) already asked for, at no cost —
 *    at most one every [PASSIVE_MIN_MS], and only after [PASSIVE_MIN_M] of movement;
 *  - one low-power listener of eumaps' own: Android's fused provider at "balanced power"
 *    (Android 12+, part of the platform), else the network provider (Wi-Fi and cell towers) — every
 *    [OWN_MIN_MS] at the most, and only after [OWN_MIN_M] of movement. Never GPS of its own.
 * Both are PendingIntent requests: they reach [LocationReceiver] with eumaps closed, and Android
 * rations background apps to a few fixes an hour anyway. A restart or an update drops them; opening
 * eumaps sets them up again, and so does the receiver after an update (MY_PACKAGE_REPLACED). After a
 * RESTART (BOOT_COMPLETED) the receiver starts again only if the person chose that ([startAtBoot]):
 * asked once when recording begins ("Start again after the phone restarts?" Yes / No, neither
 * preselected — Jim, 2026-11-20: "always let user decide"), and a switch in Settings › Where I go.
 * Undecided counts as no; with recording off a restart does nothing whatever the choice.
 *
 * Turning it off removes both requests at once; a fix already on its way is dropped.
 */
object LocationRecorder {
    private const val PREFS = "location_record"
    private const val KEY_ON = "on"
    private const val KEY_BOOT = "boot"
    const val ACTION_FIX = "com.eumeter.eumaps.action.LOCATION_FIX"
    private const val PASSIVE_MIN_MS = 2 * 60_000L
    private const val PASSIVE_MIN_M = 50f
    private const val OWN_MIN_MS = 5 * 60_000L
    private const val OWN_MIN_M = 75f

    private fun prefs(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** The person said yes (and has not switched it off since). */
    fun wanted(ctx: Context): Boolean = prefs(ctx).getBoolean(KEY_ON, false)

    /** Start again after a restart: true / false as the person chose, null while they have not been asked. */
    fun startAtBootChoice(ctx: Context): Boolean? = prefs(ctx).let { if (it.contains(KEY_BOOT)) it.getBoolean(KEY_BOOT, false) else null }

    /** What the boot receiver obeys: only an explicit yes. */
    fun startAtBoot(ctx: Context): Boolean = startAtBootChoice(ctx) == true

    fun setStartAtBoot(ctx: Context, on: Boolean) { prefs(ctx).edit().putBoolean(KEY_BOOT, on).apply() }

    /** The boot receiver's whole rule: recording wanted AND the person said yes to starting at boot. */
    fun shouldStartAtBoot(wanted: Boolean, bootChoice: Boolean?): Boolean = wanted && bootChoice == true

    private fun has(ctx: Context, p: String) = ctx.checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED
    fun hasForeground(ctx: Context) = has(ctx, Manifest.permission.ACCESS_FINE_LOCATION) || has(ctx, Manifest.permission.ACCESS_COARSE_LOCATION)
    fun hasPrecise(ctx: Context) = has(ctx, Manifest.permission.ACCESS_FINE_LOCATION)
    /** "Allow all the time" (Android 10+); before Android 10 the ordinary permission covers the background. */
    fun hasBackground(ctx: Context) = hasForeground(ctx) && (Build.VERSION.SDK_INT < 29 || has(ctx, Manifest.permission.ACCESS_BACKGROUND_LOCATION))

    /** Recording right now: wanted, and Android allows it. */
    fun recording(ctx: Context) = wanted(ctx) && hasBackground(ctx)

    /** What the page shows (MainActivity's bridge: recordState). */
    fun state(ctx: Context, allTheTimeLabel: String?): JSONObject = JSONObject()
        .put("wanted", wanted(ctx))
        .put("foreground", hasForeground(ctx))
        .put("precise", hasPrecise(ctx))
        .put("background", hasBackground(ctx))
        .put("recording", recording(ctx))
        // Start again after a restart: true / false, or absent while the person has not been asked.
        .apply { startAtBootChoice(ctx)?.let { put("boot", it) } }
        // Android 11+ sends the person to its settings for "Allow all the time"; the page explains that step first, in the phone's own words.
        .put("settingsStep", Build.VERSION.SDK_INT >= 30)
        .put("allTheTime", allTheTimeLabel ?: "Allow all the time")

    /** The switch. On starts recording as soon as Android allows it; off stops it at once. */
    fun setWanted(ctx: Context, on: Boolean) {
        val was = wanted(ctx)
        prefs(ctx).edit().putBoolean(KEY_ON, on).apply()
        if (on) {
            if (!was) PlaceTriggers.restart(ctx) // a new watch: what it remembered from the map is not a background record
            start(ctx)
        } else stop(ctx)
    }

    private fun intent(ctx: Context, which: Int): PendingIntent {
        val i = Intent(ctx, LocationReceiver::class.java).setAction(ACTION_FIX).putExtra("which", which)
        // Mutable: Android writes the fix into it. Explicit (our own receiver), so nobody else can fill it.
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
        return PendingIntent.getBroadcast(ctx, 4100 + which, i, flags)
    }

    /** Asks Android for fixes (again). Does nothing unless [recording]. */
    fun start(ctx: Context) {
        if (!recording(ctx)) return
        val lm = ctx.getSystemService(LocationManager::class.java) ?: return
        try {
            if (lm.allProviders.contains(LocationManager.PASSIVE_PROVIDER)) lm.requestLocationUpdates(LocationManager.PASSIVE_PROVIDER, PASSIVE_MIN_MS, PASSIVE_MIN_M, intent(ctx, 0))
            if (Build.VERSION.SDK_INT >= 31 && lm.hasProvider(LocationManager.FUSED_PROVIDER)) {
                val req = LocationRequest.Builder(OWN_MIN_MS)
                    .setQuality(LocationRequest.QUALITY_BALANCED_POWER_ACCURACY)
                    .setMinUpdateIntervalMillis(OWN_MIN_MS)
                    .setMinUpdateDistanceMeters(OWN_MIN_M)
                    .build()
                lm.requestLocationUpdates(LocationManager.FUSED_PROVIDER, req, intent(ctx, 1))
            } else if (lm.allProviders.contains(LocationManager.NETWORK_PROVIDER)) {
                lm.requestLocationUpdates(LocationManager.NETWORK_PROVIDER, OWN_MIN_MS, OWN_MIN_M, intent(ctx, 1))
            }
        } catch (_: SecurityException) {
            // The permission was taken away in Android's settings: nothing is recorded; the page says so.
        } catch (_: IllegalArgumentException) { }
    }

    /** Stops every request at once. */
    fun stop(ctx: Context) {
        val lm = ctx.getSystemService(LocationManager::class.java) ?: return
        for (w in 0..1) runCatching { val pi = intent(ctx, w); lm.removeUpdates(pi); pi.cancel() }
    }

    /** One fix from Android: kept, and read for saved places. Dropped when recording is off. */
    fun received(ctx: Context, fixes: List<Location>) {
        if (!recording(ctx)) { stop(ctx); return }
        for (loc in fixes.sortedBy { it.time }) {
            if (!LocationLog.append(ctx, loc)) continue
            runCatching {
                PlaceTriggers.position(ctx, loc.latitude, loc.longitude, if (loc.hasAccuracy()) loc.accuracy.toDouble() else 9999.0, if (loc.time > 0) loc.time else System.currentTimeMillis())
            }
        }
    }
}

/** Where Android delivers the fixes, and where recording is set up again after a restart or an update. */
class LocationReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        when (intent.action) {
            // A restart: only when the person chose "Start again after the phone restarts" (and recording is on).
            Intent.ACTION_BOOT_COMPLETED ->
                if (LocationRecorder.shouldStartAtBoot(LocationRecorder.wanted(ctx), LocationRecorder.startAtBootChoice(ctx))) LocationRecorder.start(ctx)
            // An update of eumaps itself: recording that was running carries on (start() does nothing unless recording).
            Intent.ACTION_MY_PACKAGE_REPLACED -> LocationRecorder.start(ctx)
            LocationRecorder.ACTION_FIX -> {
                val fixes = ArrayList<Location>()
                if (Build.VERSION.SDK_INT >= 33) {
                    intent.getParcelableArrayListExtra(LocationManager.KEY_LOCATIONS, Location::class.java)?.let { fixes += it }
                    if (fixes.isEmpty()) intent.getParcelableExtra(LocationManager.KEY_LOCATION_CHANGED, Location::class.java)?.let { fixes += it }
                } else {
                    @Suppress("DEPRECATION")
                    if (Build.VERSION.SDK_INT >= 31) intent.getParcelableArrayListExtra<Location>(LocationManager.KEY_LOCATIONS)?.let { fixes += it }
                    @Suppress("DEPRECATION")
                    if (fixes.isEmpty()) intent.getParcelableExtra<Location>(LocationManager.KEY_LOCATION_CHANGED)?.let { fixes += it }
                }
                if (fixes.isNotEmpty()) LocationRecorder.received(ctx.applicationContext, fixes)
            }
        }
    }
}
