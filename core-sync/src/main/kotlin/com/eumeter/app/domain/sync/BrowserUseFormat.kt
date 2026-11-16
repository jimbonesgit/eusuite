package com.eumeter.app.domain.sync

import org.json.JSONObject

/**
 * BROWSER USE ON DISK AND IN THE RECORD (Jim, 2026-11-13) — the twin of
 * [PhoneUseFormat], for what eubrowser hands over.
 *
 * The principle: nothing is recorded by default, but whatever a browser
 * keeps about a person anyway is theirs to have here. Opt-in per kind, in
 * eumeter. eubrowser writes raw rows to an OUTBOX in its own folder
 * (eubrowser/desktop/eumeter_outbox.py defines the protocol); eumeter —
 * the only writer of its record, and still without internet — copies each
 * finished day in as a SEALED DAILY FILE
 *
 *     browser-use/<writerId>/<yyyy-MM-dd>.csv
 *
 * written once and never changed, main record only, never under rooms/.
 * One occurrence a line (raw rows — views summarise):
 *
 *     kind,site,start,end,tzOffsetMin,tzId,value,url,title
 *
 * kind = visit | download | bookmark | session | blocked. start/end are
 * epoch ms (a visit has start == end). url and title are filled only at
 * the deeper level the person may choose; the basic level is the site's
 * name alone. For `blocked`, site names the tracker type and value is
 * Firefox's own count for that day.
 *
 * The METRICS are ordinary rows of the record (archived until brought to
 * home), marked by config key [CONFIG_KEY]: "visits", "downloads",
 * "bookmarks", "open" (time eubrowser was open), "blocked", or
 * "site:<name>" (visits to one site). Their entries are not stored
 * anywhere — they are these rows, read where a view needs them.
 */
object BrowserUseFormat {
    const val DIR = "browser-use"
    const val CONFIG_KEY = "browserUse"
    const val HEADER = "kind,site,start,end,tzOffsetMin,tzId,value,url,title"
    const val SOURCE = "browser-use"

    /** Which rows a metric stands for: the kind, and one site ("" = every site). */
    data class Key(val kind: String, val site: String) {
        fun takes(e: Event) = e.kind == kind && (site.isEmpty() || e.site == site)
    }

    private val plain = mapOf("visits" to "visit", "downloads" to "download", "bookmarks" to "bookmark", "open" to "session", "blocked" to "blocked")

    fun keyOf(config: String?): Key? {
        val v = runCatching { JSONObject(config ?: "{}").optString(CONFIG_KEY, "") }.getOrDefault("")
        return when {
            v.startsWith("site:") && v.length > 5 -> Key("visit", v.removePrefix("site:"))
            else -> plain[v]?.let { Key(it, "") }
        }
    }

    fun configValue(kind: String, site: String = ""): String =
        if (kind == "visit" && site.isNotEmpty()) "site:$site" else plain.entries.first { it.value == kind }.key

    /** The metric row's identity for a config value — derived, so two devices that both make it make ONE. */
    fun metricUid(configValue: String): String = SyncStamp.importUid(SOURCE, "metric", configValue)

    data class Event(
        val kind: String, val site: String, val start: Long, val end: Long,
        val tzOffsetMin: Int? = null, val tzId: String? = null,
        val count: Long? = null, val url: String = "", val title: String = "",
    ) {
        /** "yyyy-MM-dd" of [start] on the clock where it happened. */
        val localDate: String get() {
            val local = start + (tzOffsetMin ?: 0) * 60_000L
            val c = java.util.Calendar.getInstance(java.util.TimeZone.getTimeZone("UTC")).apply { timeInMillis = local }
            return "%04d-%02d-%02d".format(c.get(java.util.Calendar.YEAR), c.get(java.util.Calendar.MONTH) + 1, c.get(java.util.Calendar.DAY_OF_MONTH))
        }
        /** The entry it reads as: seconds open, trackers counted, or one occurrence. */
        val value: Long get() = when (kind) {
            "session" -> (end - start) / 1000L
            "blocked" -> count ?: 0L
            else -> 1L
        }
        /** Stable identity, the same on every device that reads it. */
        val uid: String get() = SyncStamp.importUid(SOURCE, kind, site, start.toString(), url)
    }

    fun parse(text: String): List<Event> = records(text).mapNotNull { p ->
        if (p.size < 4 || p[0] == "kind") return@mapNotNull null
        Event(
            p[0], p[1], p[2].toLongOrNull() ?: return@mapNotNull null, p[3].toLongOrNull() ?: return@mapNotNull null,
            tzOffsetMin = p.getOrNull(4)?.toIntOrNull(), tzId = p.getOrNull(5)?.takeIf { it.isNotBlank() },
            count = p.getOrNull(6)?.toLongOrNull(), url = p.getOrNull(7).orEmpty(), title = p.getOrNull(8).orEmpty(),
        )
    }

    /** CSV as eubrowser writes it: a field holding a comma, quote or line break is quoted, a quote doubled. */
    internal fun records(text: String): List<List<String>> {
        val out = ArrayList<List<String>>(); var row = ArrayList<String>(); val f = StringBuilder()
        var quoted = false; var i = 0
        fun endRow() { row.add(f.toString()); f.setLength(0); if (row.size > 1 || row[0].isNotEmpty()) out.add(row); row = ArrayList() }
        while (i < text.length) {
            val c = text[i]
            when {
                quoted && c == '"' && i + 1 < text.length && text[i + 1] == '"' -> { f.append('"'); i++ }
                c == '"' -> quoted = !quoted
                !quoted && c == ',' -> { row.add(f.toString()); f.setLength(0) }
                !quoted && c == '\n' -> endRow()
                !quoted && c == '\r' -> {}
                else -> f.append(c)
            }
            i++
        }
        if (f.isNotEmpty() || row.isNotEmpty()) endRow()
        return out
    }

    fun fileName(date: String) = "$date.csv"
    fun dateOfFile(name: String): String? = name.removeSuffix(".csv").takeIf { Regex("\\d{4}-\\d{2}-\\d{2}").matches(it) }
}
