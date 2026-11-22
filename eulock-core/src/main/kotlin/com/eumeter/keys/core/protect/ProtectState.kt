package com.eumeter.keys.core.protect

import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.ZoneId

/**
 * WHAT THIS DEVICE REMEMBERS ABOUT PROTECTING, kept in eulock's private
 * storage (never synced): which apps the person switched on, which apps it
 * has already shown (so a newly installed one is "New"), where backups go,
 * how many versions are kept, and how each app's last run went — so the row
 * can say "last protected 07:10 · where" and a failure is said plainly the
 * next time eulock opens.
 */
data class ProtectState(
    val apps: Map<String, AppState> = emptyMap(),
    /** Every app ever listed here; one installed and not in this set is New. */
    val seen: Set<String> = emptySet(),
    /** The picked folder (a SAF tree on the phone, a path on the desktop); "" = none. */
    val folderRef: String = "",
    val folderLabel: String = "",
    /** Also into eulock's carry folder, which eusync carries as eusuite/eulock/backups. */
    val carry: Boolean = false,
    val keep: Keep = Keep(),
) {
    data class AppState(
        val on: Boolean = false,
        val lastOk: Long = 0,
        val lastWhere: String = "",
        /** The last failure, until a later run succeeds; "" = none. */
        val lastError: String = "",
        val lastErrorAt: Long = 0,
        /** The failure was shown on screen once. */
        val errorShown: Boolean = false,
        val lastSize: Long = 0,
        /** What the app offered last time it answered (the desktop asks only running apps). */
        val offers: Set<String> = emptySet(),
    )

    fun app(name: String) = apps[name] ?: AppState()
    fun with(name: String, f: (AppState) -> AppState) = copy(apps = apps + (name to f(app(name))))

    /** Installed apps not yet listed here, for the top of the list. */
    fun newOnes(installed: List<String>): List<String> = installed.filter { it !in seen }

    fun hasDestination() = folderRef.isNotEmpty() || carry

    /** Due once per calendar day (the person's own), and again after a failure. */
    fun due(name: String, now: Long, zone: ZoneId): Boolean {
        val a = app(name)
        if (!a.on) return false
        if (a.lastOk == 0L) return true
        val day = { t: Long -> Instant.ofEpochMilli(t).atZone(zone).toLocalDate() }
        return day(a.lastOk) != day(now) || (a.lastErrorAt > a.lastOk && now - a.lastErrorAt > RETRY_MS)
    }

    fun toJson(): String = JSONObject()
        .put("apps", JSONObject().also { o ->
            apps.forEach { (k, a) ->
                o.put(k, JSONObject().put("on", a.on).put("lastOk", a.lastOk).put("lastWhere", a.lastWhere)
                    .put("lastError", a.lastError).put("lastErrorAt", a.lastErrorAt).put("errorShown", a.errorShown)
                    .put("lastSize", a.lastSize).put("offers", JSONArray(a.offers.sorted())))
            }
        })
        .put("seen", JSONArray(seen.sorted())).put("folderRef", folderRef).put("folderLabel", folderLabel)
        .put("carry", carry).put("keep", keep.toText())
        .toString(2) + "\n"

    companion object {
        const val RETRY_MS = 60 * 60_000L

        /** True when there IS a state and it can't be read: [parse] then gives the empty one, which must be said, not passed off as "nothing was ever switched on". */
        fun damaged(text: String?): Boolean = !text.isNullOrBlank() && runCatching { JSONObject(text) }.isFailure

        fun parse(text: String?): ProtectState = runCatching {
            val o = JSONObject(text ?: return ProtectState())
            val apps = HashMap<String, AppState>()
            o.optJSONObject("apps")?.let { a ->
                a.keys().forEach { k ->
                    val j = a.getJSONObject(k)
                    apps[k] = AppState(j.optBoolean("on"), j.optLong("lastOk"), j.optString("lastWhere"), j.optString("lastError"),
                        j.optLong("lastErrorAt"), j.optBoolean("errorShown"), j.optLong("lastSize"),
                        j.optJSONArray("offers")?.let { arr -> List(arr.length()) { arr.getString(it) }.toSet() }.orEmpty())
                }
            }
            ProtectState(apps, o.optJSONArray("seen")?.let { s -> List(s.length()) { s.getString(it) }.toSet() }.orEmpty(),
                o.optString("folderRef"), o.optString("folderLabel"), o.optBoolean("carry"), Keep.parse(o.optString("keep")))
        }.getOrDefault(ProtectState())
    }
}
