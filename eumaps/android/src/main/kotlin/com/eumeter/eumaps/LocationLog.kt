package com.eumeter.eumaps

import android.content.Context
import android.location.Location
import com.eumeter.common.SafeFile
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * WHERE I'VE BEEN — eumaps' own record of the person's location fixes (Jim, 2026-11-20:
 * "ask users if they want to record location … it never leaves the app except via eusync and
 * never goes back to anyone you don't share it with"). Off until they say yes (LocationRecorder).
 *
 * Raw rows, one per fix — never a summary (the family's rule: data, not summaries) — in sealed
 * daily files, the shape eumeter's phone-use rows have and eusync can carry without conflicts:
 *
 *     files/location/<device>/<yyyy-mm-dd>.csv
 *     at,lat,lon,accuracy_m,provider,zone
 *     1763647200000,51.339712,12.373105,24.0,network,Europe/Berlin
 *
 * `at` is the fix's own time (UTC ms); the date in the file name is the phone's local date when
 * the fix was taken, and `zone` says which zone that was (a trip abroad stays readable). Only this
 * device writes its folder, and only into today's file (or yesterday's, for a fix delivered just
 * after midnight): after that the file is never written again (sealed). Other devices' folders would arrive here only through eusync — not wired
 * yet: docs/EUSUITE.md rule 6 holds location history back until eusafe's seal exists. Until then
 * nothing here leaves the phone at all (the app's allowBackup is off, too).
 */
object LocationLog {
    const val HEADER = "at,lat,lon,accuracy_m,provider,zone"
    private const val PREFS = "location_log"
    private val lock = Any()

    fun root(ctx: Context): File = File(ctx.filesDir, "location")

    /** This device's folder name: made once, never the phone's name or any id Android gives. */
    fun device(ctx: Context): String {
        val p = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return p.getString("device", null) ?: java.util.UUID.randomUUID().toString().also { p.edit().putString("device", it).apply() }
    }

    private val DATE = Regex("^\\d{4}-\\d{2}-\\d{2}$")

    /**
     * Keeps one fix. The same fix delivered twice (the passive and the network listener both hear
     * it, or a stale one repeats) is kept once. Returns false when it was such a repeat.
     */
    fun append(ctx: Context, loc: Location): Boolean {
        if (!loc.latitude.isFinite() || !loc.longitude.isFinite()) return false
        val at = if (loc.time > 0) loc.time else System.currentTimeMillis()
        val zone = ZoneId.systemDefault()
        val date = Instant.ofEpochMilli(at).atZone(zone).toLocalDate().toString()
        val acc = if (loc.hasAccuracy()) "%.1f".format(java.util.Locale.ROOT, loc.accuracy) else ""
        val row = listOf(at.toString(), "%.6f".format(java.util.Locale.ROOT, loc.latitude), "%.6f".format(java.util.Locale.ROOT, loc.longitude), acc, (loc.provider ?: "").filter { it.isLetterOrDigit() || it == '_' }, zone.id).joinToString(",")
        synchronized(lock) {
            val p = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val lastAt = p.getLong("lastAt", 0L)
            val lastLat = p.getFloat("lastLat", Float.NaN).toDouble()
            val lastLon = p.getFloat("lastLon", Float.NaN).toDouble()
            if (at == lastAt) return false
            if (lastAt > 0 && kotlin.math.abs(at - lastAt) < 30_000 && com.eumeter.common.PlaceWatch.distanceM(lastLat, lastLon, loc.latitude, loc.longitude) < 10.0) return false
            // A fix older than the newest kept one is still a real fix, but never reopens a sealed day.
            if (date < LocalDate.now(zone).minusDays(1).toString()) return false
            val f = File(root(ctx), "${device(ctx)}/$date.csv")
            f.parentFile?.mkdirs()
            SafeFile.appendLines(f, if (f.exists() && f.length() > 0) listOf(row) else listOf(HEADER, row))
            p.edit().putLong("lastAt", at).putFloat("lastLat", loc.latitude.toFloat()).putFloat("lastLon", loc.longitude.toFloat()).putFloat("lastAcc", if (loc.hasAccuracy()) loc.accuracy else -1f).apply()
        }
        return true
    }

    /** The last fix kept (HereNow: where the phone was, when Android itself knows no place). */
    fun last(ctx: Context): HereNow.Known? {
        val p = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val at = p.getLong("lastAt", 0L)
        if (at <= 0 || !p.contains("lastLat") || !p.contains("lastLon")) return null
        return HereNow.Known(p.getFloat("lastLat", 0f).toDouble(), p.getFloat("lastLon", 0f).toDouble(), p.getFloat("lastAcc", -1f).takeIf { it > 0f }, at)
    }

    private fun dayFiles(ctx: Context, date: String? = null): List<File> =
        root(ctx).listFiles().orEmpty().filter { it.isDirectory }.flatMap { dir ->
            dir.listFiles().orEmpty().filter { it.isFile && it.name.endsWith(".csv") && DATE.matches(it.name.removeSuffix(".csv")) && (date == null || it.name == "$date.csv") }
        }

    /** The days with fixes, newest first: [{date, count}]. */
    fun days(ctx: Context): JSONArray {
        val counts = sortedMapOf<String, Int>(compareByDescending { it })
        synchronized(lock) {
            for (f in dayFiles(ctx)) {
                val n = runCatching { f.useLines { l -> l.count { it.isNotBlank() && !it.startsWith("at,") } } }.getOrDefault(0)
                if (n > 0) counts.merge(f.name.removeSuffix(".csv"), n, Int::plus)
            }
        }
        return JSONArray().apply { for ((d, n) in counts) put(JSONObject().put("date", d).put("count", n)) }
    }

    /** One day's fixes in time order: [[at, lat, lon, accuracy|null, provider], …]. */
    fun day(ctx: Context, date: String): JSONArray {
        if (!DATE.matches(date)) return JSONArray()
        val rows = ArrayList<List<String>>()
        synchronized(lock) {
            for (f in dayFiles(ctx, date)) runCatching {
                f.useLines { lines -> lines.filter { it.isNotBlank() && !it.startsWith("at,") }.forEach { rows += it.split(',') } }
            }
        }
        val out = JSONArray()
        for (r in rows.filter { it.size >= 3 }.sortedBy { it[0].toLongOrNull() ?: 0L }) {
            val at = r[0].toLongOrNull() ?: continue
            val lat = r[1].toDoubleOrNull() ?: continue
            val lon = r[2].toDoubleOrNull() ?: continue
            out.put(JSONArray().put(at).put(lat).put(lon).put(r.getOrNull(3)?.toDoubleOrNull() ?: JSONObject.NULL).put(r.getOrNull(4) ?: ""))
        }
        return out
    }

    /** Deletes one day (every device's file of it that is on this phone). */
    fun deleteDay(ctx: Context, date: String) {
        if (!DATE.matches(date)) return
        synchronized(lock) { for (f in dayFiles(ctx, date)) f.delete() }
    }

    /** Deletes every day. */
    fun deleteAll(ctx: Context) {
        synchronized(lock) {
            root(ctx).deleteRecursively()
            ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().remove("lastAt").remove("lastLat").remove("lastLon").remove("lastAcc").apply()
        }
    }
}
