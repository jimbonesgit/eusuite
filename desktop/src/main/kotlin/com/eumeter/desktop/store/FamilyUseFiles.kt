package com.eumeter.desktop.store

import com.eumeter.common.UseRows
import com.eumeter.app.domain.sync.SyncStamp
import org.json.JSONObject
import java.io.File

/**
 * THE FAMILY'S USE STREAMS on this computer (docs/INTEGRATION.md §3.2):
 * the sealed daily files other family apps' rows become in the record —
 * `messages-use/<writer>/<date>.csv` (eumessages' mirror rows) and
 * `weather-use/…` (euweather's hours lived through), sealed by the phone's eumeter. One reader for every stream in the common shape
 * (eu-common's UseRows); phone-use and browser-use keep their own readers,
 * their files predating the shape.
 *
 * On demand, never at load; each file parsed once while its size and time
 * hold (a sealed file never changes).
 */
object FamilyUseFiles {
    /** The streams in the common shape that eumeter reads. */
    val STREAMS: List<UseRows.Stream> = listOf(UseRows.MESSAGES, UseRows.WEATHER, UseRows.CLOCK, com.eumeter.common.AppBlocks.BLOCK_STREAM)

    private data class Parsed(val sig: String, val rows: List<UseRows.Row>)
    private val cache = HashMap<String, Parsed>()

    /** The stream and key ("arrivals", "app:<pkg>") a metric stands for, or null. */
    fun keyOf(config: String?): Pair<UseRows.Stream, String>? {
        val o = runCatching { JSONObject(config ?: "{}") }.getOrNull() ?: return null
        return STREAMS.firstNotNullOfOrNull { s -> o.optString(s.configKey, "").takeIf { it.isNotBlank() }?.let { s to it } }
    }

    /** The day before [date]: a message heard just before midnight on one device and just after on another is still one (UseRows.folded). */
    private fun dayBefore(date: String): String = runCatching { java.time.LocalDate.parse(date).minusDays(1).toString() }.getOrDefault(date)

    private fun dayFiles(folder: File, stream: UseRows.Stream, sinceDate: String?): List<File> =
        File(folder, stream.dir).listFiles { f -> f.isDirectory }.orEmpty()
            .flatMap { dir -> dir.listFiles { f -> f.isFile && f.name.endsWith(".csv") }.orEmpty().toList() }
            .filter { f -> sinceDate == null || (UseRows.dateOfFile(f.name) ?: "") >= sinceDate }

    /**
     * Every writer's rows as a view counts them: a message that reached the phone and this computer is in both
     * writers' files and is ONE here (UseRows.folded; the files keep every row). The same on every device that
     * holds the same files.
     */
    @Synchronized
    fun rows(folder: File, stream: UseRows.Stream, sinceDate: String?): List<UseRows.Row> {
        val folds = stream.dir == UseRows.MESSAGES.dir
        val byWriter = dayFiles(folder, stream, if (folds) sinceDate?.let(::dayBefore) else sinceDate).groupBy({ it.parentFile.name }) { f ->
            val sig = "${f.length()}:${f.lastModified()}"
            (cache[f.path]?.takeIf { it.sig == sig }
                ?: Parsed(sig, runCatching { UseRows.parse(f.readText()) }.getOrDefault(emptyList())).also { cache[f.path] = it }).rows
        }.mapValues { it.value.flatten() }
        val all = UseRows.folded(stream, byWriter)
        // the day before was read only so that a pair across midnight folds: its own rows are not asked for
        return if (folds && sinceDate != null) all.filter { it.localDate >= sinceDate } else all
    }

    fun signature(folder: File, sinceDate: String?): String =
        STREAMS.joinToString("|") { s -> dayFiles(folder, s, sinceDate).joinToString(",") { "${it.name}:${it.length()}" } }

    /** The rows as entry rows of [metricRow] — read-only, backfilled, locked; null when it isn't such a metric. */
    fun entryRows(folder: File, metricRow: JSONObject, sinceDate: String? = null): List<JSONObject>? {
        val (stream, key) = keyOf(metricRow.optString("config")) ?: return null
        return rows(folder, stream, sinceDate).filter { UseRows.matches(stream, key, it) }.map { r ->
            val numeric = UseRows.numeric(stream, r)
            JSONObject()
                .put("uid", SyncStamp.importUid(stream.source, r.kind, r.subject, r.start.toString()))
                .put("metricUid", metricRow.optString("uid"))
                .put("metricId", metricRow.optLong("id"))
                .put("timestamp", r.end)
                .apply { if (numeric != null) put("valueNumeric", numeric) else put("valueInt", r.value) }
                .put("isBackfill", true)
                .put("editLockedAt", r.end)
                .apply { r.tzOffsetMin?.let { put("tzOffsetMin", it) }; r.tzId?.let { put("tzId", it) } }
                // what the row was (a stopwatch's, timer's or alarm's name), as the entry's note — as on the phone
                .apply { if (r.label.isNotBlank()) put("note", r.label) }
        }.distinctBy { it.optString("uid") }
    }
}
