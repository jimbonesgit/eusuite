package com.eumeter.euinstaller

import android.content.Context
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
    /** When the list was last read, and what came of it (shown on the page). */
    var lastCheck: Long get() = p.getLong("checked", 0); set(v) = p.edit().putLong("checked", v).apply()
    var lastResult: String? get() = p.getString("result", null); set(v) = p.edit().putString("result", v).apply()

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
}
