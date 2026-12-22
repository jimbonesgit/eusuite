package com.eumeter.app.domain.usecase

import android.content.Context
import com.eumeter.app.domain.model.MetricEntry
import com.eumeter.app.domain.sync.SyncStamp
import com.eumeter.common.EuApps
import com.eumeter.common.UseRows
import com.eumeter.seam.EuSeam
import kotlinx.coroutines.flow.first
import org.json.JSONObject

/**
 * A FAMILY USE METRIC'S ENTRIES ON THIS PHONE, read at the moment they are
 * shown from the app that keeps them (eumessages for messages-use, euweather
 * for weather-use) — a window, nothing stored twice. Every other device
 * reads the sealed daily files (FamilyUseImportUseCase). Absent app, switch
 * off, slow answer: no entries, never an error. messages-use is also read
 * from the sealed files of every device ([recent]): the computer hears
 * messages too, and one that reached both is one.
 *
 * Cached for a minute per stream: home tiles ask on every change of the
 * record, and a seam call may take a moment.
 */
object FamilyUseLive {
    /** How far back a view reads when it asks for no more: a fortnight covers daily and weekly periods. */
    const val WINDOW_MS = 14 * 24 * 3_600_000L
    private const val TTL_MS = 60_000L
    /** The most one question to an app covers: a month of the busiest stream stays well inside what one answer may carry. */
    private const val CHUNK_MS = 31 * 24 * 3_600_000L

    /** What is held of a stream's past, [from] to [through]: the past does not change, so it is asked for once. */
    private class Held(val from: Long, val through: Long, val rows: List<UseRows.Row>)
    private val held = java.util.concurrent.ConcurrentHashMap<String, Held>()

    private fun ask(ctx: Context, app: EuApps.App, from: Long, to: Long): List<UseRows.Row>? =
        EuSeam.call(ctx, app, "use", "$from..$to")?.let { UseRows.parse(it.getString("rows").orEmpty()) }

    /** The streams eumeter reads live, and the app each comes from. */
    val STREAMS: Map<UseRows.Stream, EuApps.App> = linkedMapOf(
        UseRows.MESSAGES to EuApps.EUMESSAGES,
        UseRows.WEATHER to EuApps.EUWEATHER,
        UseRows.CLOCK to EuApps.EUTIME,
        com.eumeter.common.AppBlocks.BLOCK_STREAM to EuApps.EUHOME,
    )

    private val cached = java.util.concurrent.ConcurrentHashMap<String, Pair<Long, List<UseRows.Row>>>()

    /** The stream and key a metric stands for ("arrivals", "app:<pkg>", "temp"…), or null when it isn't one. */
    fun keyOf(config: String?): Pair<UseRows.Stream, String>? {
        val o = runCatching { JSONObject(config ?: "{}") }.getOrNull() ?: return null
        return STREAMS.keys.firstNotNullOfOrNull { s -> o.optString(s.configKey, "").takeIf { it.isNotBlank() }?.let { s to it } }
    }

    /**
     * Blocking (off the main thread): the stream's rows from [since] to now,
     * from cache or its app. Asked for nothing, the last fortnight.
     *
     * [since] is where the asking tile's period begins (ui-core useReadSince),
     * 0 for everything. It was always a fortnight, so a monthly tile or one
     * that never resets showed 14 days as its whole period (2026-12-08). The
     * recent part is asked for again each minute, as it was; what lies before
     * it is asked for once, a month to a question, and kept while the app
     * runs. "Everything" asks first for all the rest in one answer; where
     * that is too much for one answer, a year in months and then again.
     */
    @Synchronized
    fun recent(ctx: Context, stream: UseRows.Stream, since: Long = Long.MAX_VALUE): List<UseRows.Row> {
        val mine = live(ctx, stream, since)
        // MESSAGES ARE HEARD ON THE COMPUTER TOO (2026-12-22): its sealed days, carried here with the record, are
        // read beside this phone's own, and a message that reached both is counted once (FamilyUseSealed,
        // UseRows.folded), as the computer counts it. Every other stream is this phone's alone, as it was.
        if (stream.dir != UseRows.MESSAGES.dir) return mine
        val want = minOf(since, System.currentTimeMillis() - WINDOW_MS).coerceAtLeast(0L)
        return runCatching {
            val settings = dagger.hilt.android.EntryPointAccessors
                .fromApplication(ctx.applicationContext, com.eumeter.app.ui.widgets.WidgetsEntryPoint::class.java).settings()
            val (folder, own) = kotlinx.coroutines.runBlocking {
                (settings.storageFolderUri.first() ?: return@runBlocking null) to settings.getOrCreateInstallId()
            } ?: return mine
            val sealed = FamilyUseSealed.reader(ctx, folder, stream).byWriter(FamilyUseSealed.sinceDate(want))
            if (sealed.isEmpty()) mine else FamilyUseSealed.shown(stream, own, mine, sealed).filter { it.end >= want }
        }.getOrDefault(mine)
    }

    /** This phone's own rows, from the app that keeps them. */
    private fun live(ctx: Context, stream: UseRows.Stream, since: Long): List<UseRows.Row> {
        val now = System.currentTimeMillis()
        val app = STREAMS[stream] ?: return emptyList()
        var past = held[stream.dir]
        val edge = past?.through ?: (now - WINDOW_MS)
        val fresh = cached[stream.dir]?.takeIf { now - it.first < TTL_MS }?.second ?: run {
            val rows = ask(ctx, app, edge, now)
            cached[stream.dir] = now to rows.orEmpty()
            // the app is absent or its switch is off: no entries, as ever
            rows ?: return emptyList()
        }
        // An app that has run for months: the recent part is cut back to a fortnight, the rest joins the past.
        if (past != null && now - past.through > CHUNK_MS + WINDOW_MS) {
            val to = now - WINDOW_MS
            past = Held(past.from, to, past.rows + fresh.filter { it.end < to }).also { held[stream.dir] = it }
        }
        val want = minOf(since, now - WINDOW_MS).coerceAtLeast(0L)
        if (want < (past?.from ?: edge)) {
            var from = past?.from ?: edge
            val rows = ArrayList(past?.rows.orEmpty())
            if (want == 0L) {
                var rounds = 0
                all@ while (from > 0L && rounds++ < 20) {
                    val rest = ask(ctx, app, 0L, from)
                    if (rest != null) { rows += rest; from = 0L; break }
                    for (i in 0 until 12) {
                        val part = ask(ctx, app, from - CHUNK_MS, from) ?: break@all
                        rows += part; from -= CHUNK_MS
                    }
                }
            } else while (from > want) {
                val a = maxOf(want, from - CHUNK_MS)
                val part = ask(ctx, app, a, from) ?: break
                rows += part; from = a
            }
            past = Held(from, edge, rows).also { held[stream.dir] = it }
        }
        if (past == null) return fresh
        // a row on the edge between two questions is one row
        val seen = HashSet<Triple<String, String, Long>>()
        return (past.rows + fresh).filter { it.end >= want && seen.add(Triple(it.kind, it.subject, it.start)) }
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
