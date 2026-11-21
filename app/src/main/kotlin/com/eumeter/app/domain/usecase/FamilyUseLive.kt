package com.eumeter.app.domain.usecase

import android.content.Context
import com.eumeter.app.domain.model.MetricEntry
import com.eumeter.app.domain.sync.SyncStamp
import com.eumeter.common.EuApps
import com.eumeter.common.UseRows
import com.eumeter.seam.EuSeam
import org.json.JSONObject

/**
 * A FAMILY USE METRIC'S ENTRIES ON THIS PHONE, read at the moment they are
 * shown from the app that keeps them (eumessages for messages-use, euweather
 * for weather-use) — a window, nothing stored twice. Every other device
 * reads the sealed daily files (FamilyUseImportUseCase). Absent app, switch
 * off, slow answer: no entries, never an error.
 *
 * Cached for a minute per stream: home tiles ask on every change of the
 * record, and a seam call may take a moment.
 */
object FamilyUseLive {
    /** How far back a view reads: a fortnight covers daily and weekly periods. */
    const val WINDOW_MS = 14 * 24 * 3_600_000L
    private const val TTL_MS = 60_000L

    /** The streams eumeter reads live, and the app each comes from. */
    val STREAMS: Map<UseRows.Stream, EuApps.App> = linkedMapOf(
        UseRows.MESSAGES to EuApps.EUMESSAGES,
        UseRows.WEATHER to EuApps.EUWEATHER,
        UseRows.CLOCK to EuApps.EUCLOCK,
        com.eumeter.common.AppBlocks.BLOCK_STREAM to EuApps.EUHOME,
    )

    private val cached = java.util.concurrent.ConcurrentHashMap<String, Pair<Long, List<UseRows.Row>>>()

    /** The stream and key a metric stands for ("arrivals", "app:<pkg>", "temp"…), or null when it isn't one. */
    fun keyOf(config: String?): Pair<UseRows.Stream, String>? {
        val o = runCatching { JSONObject(config ?: "{}") }.getOrNull() ?: return null
        return STREAMS.keys.firstNotNullOfOrNull { s -> o.optString(s.configKey, "").takeIf { it.isNotBlank() }?.let { s to it } }
    }

    /** Blocking (off the main thread): the stream's recent rows, from cache or its app. */
    fun recent(ctx: Context, stream: UseRows.Stream): List<UseRows.Row> {
        val now = System.currentTimeMillis()
        cached[stream.dir]?.let { (at, rows) -> if (now - at < TTL_MS) return rows }
        val app = STREAMS[stream] ?: return emptyList()
        val rows = EuSeam.call(ctx, app, "use", "${now - WINDOW_MS}..$now")
            ?.getString("rows")?.let { UseRows.parse(it) }.orEmpty()
        cached[stream.dir] = now to rows
        return rows
    }

    /** [rows] that [key] stands for, as entries of [metricId] (read-only, like phone-use's). */
    fun entries(stream: UseRows.Stream, rows: List<UseRows.Row>, key: String, metricId: Long): List<MetricEntry> =
        rows.filter { UseRows.matches(stream, key, it) }.mapIndexed { i, r ->
            val numeric = UseRows.numeric(stream, r)
            MetricEntry(
                id = -(1_000_000_000L + (r.end % 1_000_000_000L) * 10 + (i % 10)),
                metricId = metricId,
                timestamp = r.end,
                valueInt = if (numeric == null) r.value else null,
                valueNumeric = numeric,
                isBackfill = true,
                editLockedAt = r.end,
                tzOffsetMin = r.tzOffsetMin,
                tzId = r.tzId,
                // what the row was (the stopwatch's, timer's or alarm's name): the entry's note, shown wherever eumeter shows notes
                note = r.label.ifBlank { null },
                uid = SyncStamp.importUid(stream.source, r.kind, r.subject, r.start.toString()),
            )
        }
}
