package com.eumeter.desktop.store

import com.eumeter.app.domain.sync.PhoneUseFormat
import org.json.JSONObject
import java.io.File

/**
 * The phone's usage events, read from the sealed daily files the phone
 * writes (PhoneUseFormat) — ON DEMAND, never at load: only a phone-use
 * metric's data view, or one of them on home, asks. Each file is parsed
 * once and kept while its size and time are unchanged (a sealed file never
 * changes, so in practice once).
 */
object PhoneUseFiles {
    private data class Parsed(val sig: String, val events: List<PhoneUseFormat.Event>)
    private val cache = HashMap<String, Parsed>()

    private fun dayFiles(folder: File, sinceDate: String?): List<File> =
        File(folder, PhoneUseFormat.DIR).listFiles { f -> f.isDirectory }.orEmpty()
            .flatMap { dir -> dir.listFiles { f -> f.isFile && f.name.endsWith(".csv") }.orEmpty().toList() }
            .filter { f -> sinceDate == null || (PhoneUseFormat.dateOfFile(f.name) ?: "") >= sinceDate }

    fun events(folder: File, key: PhoneUseFormat.Key, sinceDate: String? = null): List<PhoneUseFormat.Event> =
        allEvents(folder, sinceDate).filter { it.kind == key.kind && it.pkg == key.pkg }

    /** Every event in the files from [sinceDate] (through [untilDate]), each once. */
    @Synchronized
    fun allEvents(folder: File, sinceDate: String? = null, untilDate: String? = null): List<PhoneUseFormat.Event> =
        dayFiles(folder, sinceDate)
            .filter { f -> untilDate == null || (PhoneUseFormat.dateOfFile(f.name) ?: "") <= untilDate }
            .flatMap { f ->
                val sig = "${f.length()}:${f.lastModified()}"
                val parsed = cache[f.path]?.takeIf { it.sig == sig }
                    ?: Parsed(sig, runCatching { PhoneUseFormat.parse(f.readText()) }.getOrDefault(emptyList()))
                        .also { cache[f.path] = it }
                parsed.events
            }.distinctBy { it.uid }

    /** "yyyy-MM-dd" of [ms] on this computer's clock, shifted by [days]. */
    fun dateOf(ms: Long, days: Int = 0): String {
        val c = java.util.Calendar.getInstance().apply { timeInMillis = ms; add(java.util.Calendar.DAY_OF_YEAR, days) }
        return "%04d-%02d-%02d".format(c.get(java.util.Calendar.YEAR), c.get(java.util.Calendar.MONTH) + 1, c.get(java.util.Calendar.DAY_OF_MONTH))
    }

    /** A signature of the files a home view reads, so it recomputes when a new day lands. */
    fun signature(folder: File, sinceDate: String?): String =
        dayFiles(folder, sinceDate).joinToString("|") { "${it.name}:${it.length()}" }

    /** The events as entry rows of [metricRow] — read-only, backfilled, locked. */
    fun entryRows(folder: File, metricRow: JSONObject, sinceDate: String? = null): List<JSONObject>? {
        val key = PhoneUseFormat.keyOf(metricRow.optString("config")) ?: return null
        val config = metricRow.optString("config")
        return events(folder, key, sinceDate).flatMap { e ->
            // A stretch that ran across the metric's reset is cut there, as on the phone (ui-core useStretchParts;
            // 2026-12-08): each part an entry in the period it was lived in, the last keeping the stretch's own uid.
            val parts = if (e.kind == "unlock" || e.end <= e.start) listOf(e.start to e.end)
                else com.eumeter.ui.data.useStretchParts(e.start, e.end, e.tzOffsetMin, config)
            var left = e.value
            parts.mapIndexed { i, (a, b) ->
                val last = i == parts.lastIndex
                val value = if (last) left else ((b - a) / 1000L).coerceAtMost(left)
                left -= value
                JSONObject()
                    .put("uid", if (last) e.uid else e.uid + ":" + i)
                    .put("metricUid", metricRow.optString("uid"))
                    .put("metricId", metricRow.optLong("id"))
                    .put("timestamp", b)
                    .put("valueInt", value)
                    .put("isBackfill", true)
                    .put("editLockedAt", b)
                    .apply {
                        e.tzOffsetMin?.let { put("tzOffsetMin", it) }
                        e.tzId?.let { put("tzId", it) }
                    }
            }
        }
    }

    /** "yyyy-MM-dd" [days] ago — the oldest file a home panel needs. */
    fun dateDaysAgo(days: Int): String {
        val c = java.util.Calendar.getInstance().apply { add(java.util.Calendar.DAY_OF_YEAR, -days) }
        return "%04d-%02d-%02d".format(c.get(java.util.Calendar.YEAR), c.get(java.util.Calendar.MONTH) + 1, c.get(java.util.Calendar.DAY_OF_MONTH))
    }
}
