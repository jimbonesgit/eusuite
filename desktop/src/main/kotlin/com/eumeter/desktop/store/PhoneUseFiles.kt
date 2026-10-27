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

    @Synchronized
    fun events(folder: File, key: PhoneUseFormat.Key, sinceDate: String? = null): List<PhoneUseFormat.Event> =
        dayFiles(folder, sinceDate).flatMap { f ->
            val sig = "${f.length()}:${f.lastModified()}"
            val parsed = cache[f.path]?.takeIf { it.sig == sig }
                ?: Parsed(sig, runCatching { PhoneUseFormat.parse(f.readText()) }.getOrDefault(emptyList()))
                    .also { cache[f.path] = it }
            parsed.events
        }.filter { it.kind == key.kind && it.pkg == key.pkg }
            .distinctBy { it.uid }

    /** A signature of the files a home view reads, so it recomputes when a new day lands. */
    fun signature(folder: File, sinceDate: String?): String =
        dayFiles(folder, sinceDate).joinToString("|") { "${it.name}:${it.length()}" }

    /** The events as entry rows of [metricRow] — read-only, backfilled, locked. */
    fun entryRows(folder: File, metricRow: JSONObject, sinceDate: String? = null): List<JSONObject>? {
        val key = PhoneUseFormat.keyOf(metricRow.optString("config")) ?: return null
        return events(folder, key, sinceDate).map { e ->
            JSONObject()
                .put("uid", e.uid)
                .put("metricUid", metricRow.optString("uid"))
                .put("metricId", metricRow.optLong("id"))
                .put("timestamp", e.end)
                .put("valueInt", e.value)
                .put("isBackfill", true)
                .put("editLockedAt", e.end)
                .apply {
                    e.tzOffsetMin?.let { put("tzOffsetMin", it) }
                    e.tzId?.let { put("tzId", it) }
                }
        }
    }

    /** "yyyy-MM-dd" [days] ago — the oldest file a home panel needs. */
    fun dateDaysAgo(days: Int): String {
        val c = java.util.Calendar.getInstance().apply { add(java.util.Calendar.DAY_OF_YEAR, -days) }
        return "%04d-%02d-%02d".format(c.get(java.util.Calendar.YEAR), c.get(java.util.Calendar.MONTH) + 1, c.get(java.util.Calendar.DAY_OF_MONTH))
    }
}
