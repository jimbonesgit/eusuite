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
 * shown from the app that keeps them (eumessages for messages-use) — a
 * window, nothing stored twice. Every other device reads the sealed daily
 * files (FamilyUseImportUseCase). Absent app, switch off, slow answer: no
 * entries, never an error.
 *
 * Cached for a minute: home tiles ask on every change of the record, and a
 * seam call may take a moment.
 */
object FamilyUseLive {
    /** How far back a view reads: a fortnight covers daily and weekly periods. */
    const val WINDOW_MS = 14 * 24 * 3_600_000L
    private const val TTL_MS = 60_000L

    @Volatile private var cached: Pair<Long, List<UseRows.Row>>? = null

    /** The metric's messages-use key ("arrivals" or "app:<pkg>"), or null when it isn't one. */
    fun messagesKey(config: String?): String? =
        runCatching { JSONObject(config ?: "{}").optString(UseRows.MESSAGES.configKey, "") }.getOrDefault("").takeIf { it.isNotBlank() }

    /** Blocking (off the main thread): the recent arrivals, from cache or eumessages. */
    fun recent(ctx: Context): List<UseRows.Row> {
        val now = System.currentTimeMillis()
        cached?.let { (at, rows) -> if (now - at < TTL_MS) return rows }
        val rows = EuSeam.call(ctx, EuApps.EUMESSAGES, "use", "${now - WINDOW_MS}..$now")
            ?.getString("rows")?.let { UseRows.parse(it) }.orEmpty()
        cached = now to rows
        return rows
    }

    /** [rows] that [key] stands for, as entries of [metricId] (read-only, like phone-use's). */
    fun entries(rows: List<UseRows.Row>, key: String, metricId: Long): List<MetricEntry> {
        val pkg = key.removePrefix("app:").takeIf { key.startsWith("app:") }
        return rows.filter { pkg == null || it.subject == pkg }.mapIndexed { i, r ->
            MetricEntry(
                id = -(1_000_000_000L + (r.start % 1_000_000_000L) * 10 + (i % 10)),
                metricId = metricId,
                timestamp = r.start,
                valueInt = r.value,
                isBackfill = true,
                editLockedAt = r.start,
                tzOffsetMin = r.tzOffsetMin,
                tzId = r.tzId,
                uid = SyncStamp.importUid(UseRows.MESSAGES.source, r.kind, r.subject, r.start.toString()),
            )
        }
    }
}
