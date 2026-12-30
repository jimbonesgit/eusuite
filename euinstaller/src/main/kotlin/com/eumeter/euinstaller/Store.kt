package com.eumeter.euinstaller

import android.content.Context
import com.eumeter.euinstaller.core.Done
import org.json.JSONArray
import org.json.JSONObject

/** euinstaller's own settings and memory on this phone. */
class Store(ctx: Context) {
    private val p = ctx.applicationContext.getSharedPreferences("euinstaller", Context.MODE_PRIVATE)

    /** Updates go on by themselves (once a day, on Wi-Fi or another unmetered network). On unless switched off. */
    var auto: Boolean get() = p.getBoolean("auto", true); set(v) = p.edit().putBoolean("auto", v).apply()
    /** Say so in a notification when an update needs the person (Android asks for that permission when this is switched on). */
    var tell: Boolean get() = p.getBoolean("tell", false); set(v) = p.edit().putBoolean("tell", v).apply()
    /** The time of the last list believed: an older one is refused. */
    var lastPublished: String? get() = p.getString("published", null); set(v) = p.edit().putString("published", v).apply()
    /** The same for the early list, by itself: switching "Try early builds" never makes a newer list of one kind refuse the other's. */
    var earlyPublished: String? get() = p.getString("published.early", null); set(v) = p.edit().putString("published.early", v).apply()

    /**
     * "Try early builds": off unless the person switches it on, in euinstaller's settings, on this device. Kept as a file
     * in Android's no-backup folder and not among the settings, because eusafe's sealed backup carries those: put back on
     * another phone, they must not switch it on there. Nothing sets it but the switch (no link, no other app, no file).
     */
    var early: Boolean get() = earlyMark.exists(); set(v) { if (v) runCatching { earlyMark.createNewFile() } else earlyMark.delete() }
    private val earlyMark = java.io.File(ctx.applicationContext.noBackupFilesDir, "early-builds")
    /** The files put on as early builds of this app (SHA-256, the last few): an install that is one of them is an early build. */
    fun earlyFiles(pkg: String): List<String> = p.getString("early.$pkg", null)?.split('|').orEmpty()
    fun addEarlyFile(pkg: String, sum: String) = p.edit().putString("early.$pkg", (earlyFiles(pkg) - sum + sum).takeLast(20).joinToString("|")).apply()

    /** When the list was last read, and what came of it (shown on the page). */
    var lastCheck: Long get() = p.getLong("checked", 0); set(v) = p.edit().putLong("checked", v).apply()
    var lastResult: String? get() = p.getString("result", null); set(v) = p.edit().putString("result", v).apply()
    /** When the DAILY check last read its list (not a look at the page, which puts nothing on): what a nudge goes by (core/Nudge.kt). */
    var lastDaily: Long get() = p.getLong("daily", 0); set(v) = p.edit().putLong("daily", v).apply()
    /** When a family app's nudge was last taken. */
    var lastNudge: Long get() = p.getLong("nudged", 0); set(v) = p.edit().putLong("nudged", v).apply()

    /** What was pressed on the page and is not on yet, by package: gone on with where Android ended euinstaller on the way (Updater.held). */
    var wanted: List<String> get() = p.getString("wanted", null)?.split('|')?.filter { it.isNotEmpty() }.orEmpty()
        set(v) = p.edit().putString("wanted", v.joinToString("|")).apply()

    /** A debug build's tests only: the list's address on the test computer (Updater.testList). */
    var testList: String? get() = p.getString("test.list", null); set(v) = p.edit().putString("test.list", v).apply()

    /** The source an app's install was built from, and that install's time (install-phone.sh says so: [BuiltFrom]). */
    fun builtFrom(pkg: String): Pair<String, Long>? = runCatching {
        JSONObject(p.getString("from", "{}")!!).optJSONObject(pkg)?.let { it.getString("commit") to it.getLong("at") }
    }.getOrNull()

    fun setBuiltFrom(pkg: String, commit: String, at: Long) {
        val all = runCatching { JSONObject(p.getString("from", "{}")!!) }.getOrDefault(JSONObject())
        all.put(pkg, JSONObject().put("commit", commit).put("at", at))
        p.edit().putString("from", all.toString()).apply()
    }

    /** An installed APK's SHA-256, kept while that install stands (hashing a 300 MB APK at every look would be slow). */
    fun cachedHash(pkg: String, path: String, at: Long): String? =
        p.getString("hash.$pkg", null)?.split('|')?.takeIf { it.size == 3 && it[0] == path && it[1] == at.toString() }?.get(2)

    /** The file euinstaller last put on as this app, from the public list (SHA-256); [decide]'s "follows the list". */
    fun publicFile(pkg: String): String? = p.getString("public.$pkg", null)
    fun setPublicFile(pkg: String, sum: String) = p.edit().putString("public.$pkg", sum).apply()

    /** The list's file an install (by its time) was found to be the same as, by its source ([decide]'s "once found the same"). */
    fun sameAs(pkg: String, at: Long): String? = p.getString("same.$pkg", null)?.split('|')?.takeIf { it.size == 2 && it[1] == at.toString() }?.get(0)
    fun setSameAs(pkg: String, at: Long, sum: String) = p.edit().putString("same.$pkg", "$sum|$at").apply()

    fun putHash(pkg: String, path: String, at: Long, sum: String) = p.edit().putString("hash.$pkg", "$path|$at|$sum").apply()

    /**
     * The line that says why Android asked about an update (core ONCE_WORDS) is said once on this phone, not at every
     * update: 0 never called for, 1 to be said, 2 said and seen.
     */
    var once: Int get() = p.getInt("once", 0); set(v) = p.edit().putInt("once", v).apply()

    /** What was handed to Android and is not answered yet, by session: euinstaller's own update ends it before the answer comes. */
    fun going(session: Int): Done? = p.getString("going.$session", null)?.let { runCatching { done(JSONObject(it)) }.getOrNull() }
    fun setGoing(session: Int, d: Done) {
        val e = p.edit()
        // (sessions never answered: nothing older than a week is kept)
        p.all.keys.filter { it.startsWith("going.") }.forEach { k -> if ((going(k.removePrefix("going.").toIntOrNull() ?: -1)?.at ?: 0) < d.at - 7 * 86_400_000L) e.remove(k) }
        e.putString("going.$session", json(d).toString()).apply()
    }
    fun endGoing(session: Int) = p.edit().remove("going.$session").apply()

    /** What was put on or updated lately, the newest first (the quiet lines under Updates). */
    fun lately(): List<Done> = runCatching {
        val a = JSONArray(p.getString("lately", "[]")); (0 until a.length()).map { done(a.getJSONObject(it)) }
    }.getOrDefault(emptyList())

    fun addLately(d: Done) {
        val a = JSONArray(); com.eumeter.euinstaller.core.lately(lately() + d).forEach { a.put(json(it)) }
        p.edit().putString("lately", a.toString()).apply()
    }

    private fun json(d: Done) = JSONObject().put("pkg", d.pkg).put("name", d.name).put("at", d.at).put("version", d.version)
        .put("byItself", d.byItself).put("fresh", d.fresh).put("perms", JSONArray(d.newPermissions))
    private fun done(o: JSONObject) = Done(o.getString("pkg"), o.getString("name"), o.getLong("at"), o.optString("version"), o.optBoolean("byItself"),
        o.optBoolean("fresh"), o.optJSONArray("perms")?.let { a -> (0 until a.length()).map { a.getString(it) } }.orEmpty())
}
