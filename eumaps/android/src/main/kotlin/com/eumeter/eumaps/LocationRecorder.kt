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
 * BY MOVEMENT, NOT BY THE CLOCK (Jim, 2026-12-30: "just be smarter … let it do intelligent stuff if the gps is on").
 * No foreground service, no notification, no Play services. What a closed app really gets was read in Android's own
 * source (LocationProviderManager, GeofenceManager; docs/DECISIONS.md 2027/01/01), and the two requests follow it:
 *  - the PASSIVE one hears every fix any app causes, at no cost. Android slows a closed app's request by raising its
 *    interval and nothing else: what its smallest wait and distance let through still comes. Those were 2 minutes and
 *    50 m, which threw away nearly all of a way another map app was following; they are now a few metres. So while
 *    anything on the phone has the satellites on (a map app, a run, eumaps itself in front), the whole way is kept;
 *  - eumaps' OWN request. Android answers a closed app's at most about every 30 minutes, whatever is asked, so the
 *    few answers are made good ones: satellite quality while the person is on the move ([Movement]), Wi-Fi and masts
 *    at rest. With eumaps in front Android does not hold it back, and it is asked every 10 s on the move.
 * So alone and closed, the record is a few good points an hour, never a whole way; nothing here says otherwise.
 * Both are PendingIntent requests: they reach [LocationReceiver] with eumaps closed. A restart or an update drops them; opening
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
    private const val KEY_MOVING = "moving"
    private const val KEY_AT_LAT = "atLat"
    private const val KEY_AT_LON = "atLon"
    private const val KEY_SINCE = "since"
    private const val KEY_AT_ACC = "atAcc"
    const val ACTION_FIX = "com.eumeter.eumaps.action.LOCATION_FIX"

    /** What eumaps asks for by itself: satellite quality or not, how often, and after how far. */
    data class Ask(val fine: Boolean, val intervalMs: Long, val minM: Float)
    object Asks {
        const val PASSIVE_MIN_MS = 2_000L
        /** At rest a fix has to be a little way off to be heard: a phone beside a bed wanders by itself. */
        fun passiveM(moving: Boolean) = if (moving) 5f else 25f
        /** On the move every fix counts, one in the same spot too: that is how coming to rest is noticed. */
        fun own(moving: Boolean) = if (moving) Ask(true, 10_000L, 0f) else Ask(false, 5 * 60_000L, 40f)
    }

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
        ask(ctx, lm, movement(ctx)?.moving == true)
    }

    /** Both requests, as the person's moving or resting wants them; each takes the place of the one before. */
    private fun ask(ctx: Context, lm: LocationManager, moving: Boolean) {
        val ask = Asks.own(moving)
        try {
            if (lm.allProviders.contains(LocationManager.PASSIVE_PROVIDER)) lm.requestLocationUpdates(LocationManager.PASSIVE_PROVIDER, Asks.PASSIVE_MIN_MS, Asks.passiveM(moving), intent(ctx, 0))
            if (Build.VERSION.SDK_INT >= 31 && lm.hasProvider(LocationManager.FUSED_PROVIDER)) {
                val req = LocationRequest.Builder(ask.intervalMs)
                    .setQuality(if (ask.fine) LocationRequest.QUALITY_HIGH_ACCURACY else LocationRequest.QUALITY_BALANCED_POWER_ACCURACY)
                    .setMinUpdateIntervalMillis(minOf(ask.intervalMs, 60_000L))
                    .setMinUpdateDistanceMeters(ask.minM)
                    .build()
                lm.requestLocationUpdates(LocationManager.FUSED_PROVIDER, req, intent(ctx, 1))
                return
            }
            // Before Android 12, or without a fused provider: Wi-Fi and masts always, the satellites beside them on the move.
            if (lm.allProviders.contains(LocationManager.NETWORK_PROVIDER)) lm.requestLocationUpdates(LocationManager.NETWORK_PROVIDER, ask.intervalMs, ask.minM, intent(ctx, 1))
            if (ask.fine && hasPrecise(ctx) && lm.allProviders.contains(LocationManager.GPS_PROVIDER)) lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, ask.intervalMs, ask.minM, intent(ctx, 2))
            else runCatching { lm.removeUpdates(intent(ctx, 2)) }
        } catch (_: SecurityException) {
            // The permission was taken away in Android's settings: nothing is recorded; the page says so.
        } catch (_: IllegalArgumentException) { }
    }

    /** Moving or at rest, and since when: kept between fixes, since eumaps is not running between them. */
    private fun movement(ctx: Context): Movement.State? = prefs(ctx).let { p ->
        if (!p.contains(KEY_SINCE)) null
        else Movement.State(p.getBoolean(KEY_MOVING, false), Double.fromBits(p.getLong(KEY_AT_LAT, 0)), Double.fromBits(p.getLong(KEY_AT_LON, 0)), p.getLong(KEY_SINCE, 0), p.getFloat(KEY_AT_ACC, 100f).toDouble())
    }

    private fun keepMovement(ctx: Context, s: Movement.State) {
        prefs(ctx).edit().putBoolean(KEY_MOVING, s.moving).putLong(KEY_AT_LAT, s.lat.toRawBits()).putLong(KEY_AT_LON, s.lon.toRawBits()).putLong(KEY_SINCE, s.since).putFloat(KEY_AT_ACC, s.accuracy.toFloat()).apply()
    }

    /** Stops every request at once. */
    fun stop(ctx: Context) {
        val lm = ctx.getSystemService(LocationManager::class.java) ?: return
        prefs(ctx).edit().remove(KEY_MOVING).remove(KEY_AT_LAT).remove(KEY_AT_LON).remove(KEY_SINCE).remove(KEY_AT_ACC).apply()
        for (w in 0..2) runCatching { val pi = intent(ctx, w); lm.removeUpdates(pi); pi.cancel() }
    }

    /** What Android handed over, every fix of it: kept, and read for movement and for saved places. Dropped when recording is off. */
    fun received(ctx: Context, fixes: List<Location>) {
        if (!recording(ctx)) { stop(ctx); return }
        val was = movement(ctx)
        var now = was
        for (loc in fixes.sortedBy { it.time }) {
            if (!LocationLog.append(ctx, loc)) continue
            now = Movement.step(now, Movement.Fix(if (loc.time > 0) loc.time else System.currentTimeMillis(), loc.latitude, loc.longitude, if (loc.hasAccuracy()) loc.accuracy.toDouble() else null))
            runCatching {
                PlaceTriggers.position(ctx, loc.latitude, loc.longitude, if (loc.hasAccuracy()) loc.accuracy.toDouble() else 9999.0, if (loc.time > 0) loc.time else System.currentTimeMillis())
            }
        }
        if (now != null && now != was) keepMovement(ctx, now)
        // Setting off or come to rest: asked for differently from now on.
        if (now != null && now.moving != (was?.moving ?: false)) ctx.getSystemService(LocationManager::class.java)?.let { ask(ctx, it, now.moving) }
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
