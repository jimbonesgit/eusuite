package com.eumeter.desktop.store

import com.eumeter.app.domain.sync.SyncStamp
import com.eumeter.common.ClockUse
import com.eumeter.common.EuApps
import com.eumeter.common.SafeFile
import com.eumeter.common.UseRows
import com.eumeter.desk.FamilySocket
import com.eumeter.desktop.model.T
import com.eumeter.ui.model.MetricForm
import com.eumeter.ui.model.PanelInputType
import com.eumeter.ui.model.toConfigJson
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * WHAT THE FAMILY APPS ON THIS COMPUTER KNOW, KEPT AS EUMETER'S OWN DATA —
 * the desktop half of the phone's FamilyUseImportUseCase (docs/INTEGRATION.md
 * §3.2). First (and so far only) stream here: clock-use from euclock
 * desktop, asked over its family socket (`use`, its DeskUse), answered only
 * while "Let eumeter record these" is on in euclock's Data page — that switch
 * is the consent; eumeter asks for nothing more.
 *
 * The rows become the SAME SEALED DAILY FILES the phone writes,
 *
 *     clock-use/<this computer's writerId>/<yyyy-MM-dd>.csv
 *
 * a day sealed once it is over everywhere (the phone's rule), never
 * rewritten, main record only — which [FamilyUseFiles] already reads on
 * every device. The metrics are the phone's: one archived row per kind
 * under the same derived uid (SyncStamp.importUid), so the phone's and this
 * computer's rows land on one metric.
 *
 * Asked a day at a time (the socket carries 64 KB a line), at most a
 * fortnight back, from the day after the newest file this computer sealed.
 */
object DesktopFamilyUse {
    private const val HOUR_MS = 3_600_000L
    private const val DAY_MS = 24 * HOUR_MS
    private const val LOOKBACK_DAYS = 14L
    private const val FROM_CLOCK = "From euclock (Data › Let eumeter record these): one row per stopwatch run and per lap."

    /** Every hour while the record is open; the first look a minute after start. Cancelled with the record. */
    suspend fun loop(store: DesktopStore) {
        delay(60_000L)
        while (true) {
            val kinds = withContext(Dispatchers.IO) { runCatching { sealClock(store.folder, store.writerId, System.currentTimeMillis()) }.getOrDefault(emptySet()) }
            if (kinds.isNotEmpty()) runCatching { ensureClockMetrics(store, kinds) }
            delay(HOUR_MS)
        }
    }

    /** The last date that is over everywhere (UTC midnight + a day + 12 h has passed) — the phone's rule. */
    internal fun lastOver(now: Long): java.time.LocalDate =
        java.time.LocalDate.ofEpochDay(Math.floorDiv(now - DAY_MS - 12 * HOUR_MS, DAY_MS))

    /**
     * Seals each finished, unsealed day euclock offers; returns the kinds of
     * row seen (for their metrics). Nothing when euclock isn't running or its
     * switch is off. [ask] is the socket (tests hand in their own).
     */
    internal fun sealClock(
        folder: File, writer: String, now: Long,
        ask: (from: Long, to: Long) -> String? = { from, to -> askEuclock(from, to) },
    ): Set<String> {
        val dir = File(File(folder, UseRows.CLOCK.dir), writer)
        val have = dir.listFiles { f -> f.isFile }.orEmpty().mapNotNull { UseRows.dateOfFile(it.name) }.toSet()
        val last = lastOver(now)
        val newest = have.maxOrNull()?.let { java.time.LocalDate.parse(it) }
        var day = maxOf(last.minusDays(LOOKBACK_DAYS - 1), newest?.plusDays(1) ?: java.time.LocalDate.MIN)
        val kinds = HashSet<String>()
        while (!day.isAfter(last)) {
            val date = day.toString()
            // every row whose local date is this day starts within 14 h of its UTC edges
            val from = day.toEpochDay() * DAY_MS - 14 * HOUR_MS
            val to = (day.toEpochDay() + 1) * DAY_MS + 14 * HOUR_MS
            val text = ask(from, to) ?: return kinds           // euclock absent or its switch off: try again later
            val rows = UseRows.parse(text).filter { it.localDate == date }
            if (rows.isNotEmpty() && date !in have) {
                dir.mkdirs()
                SafeFile.writeText(File(dir, UseRows.fileName(date)), UseRows.file(rows))
                rows.mapTo(kinds) { it.kind }
            }
            day = day.plusDays(1)
        }
        return kinds
    }

    private fun askEuclock(from: Long, to: Long): String? =
        FamilySocket.ask(EuApps.EUCLOCK, JSONObject().put("op", "use").put("arg", "$from..$to"), 4_000)
            ?.takeIf { it.optBoolean("ok") }?.optString("rows")

    /** One archived metric per kind, under the phone's derived uid; a deleted one stays deleted. */
    fun ensureClockMetrics(store: DesktopStore, kinds: Set<String>) {
        val stream = UseRows.CLOCK
        val have = store.rows(T.METRICS).map { it.optString("uid") }.toSet()      // every row, deleted ones too
        for (kind in kinds.sorted()) {
            val uid = SyncStamp.importUid(stream.source, "metric", kind)
            if (uid in have) continue
            val base = MetricForm(name = ClockUse.label(kind), inputType = PanelInputType.NUMERIC, accumulate = true)
            val form = if (ClockUse.isDuration(kind)) base.copy(unit = "s") else base
            store.newRow(T.METRICS) {
                val now = System.currentTimeMillis()
                put("uid", uid)
                put("name", Ops.freeMetricName(store, form.name))
                put("inputType", form.storedInputType.name)
                put("config", JSONObject(form.toConfigJson()).put(stream.configKey, kind).toString())
                put("description", FROM_CLOCK)
                put("isArchived", true)
                put("createdAt", now)
                put("lifecycleLog", JSONArray()
                    .put(JSONObject().put("event", "CREATED").put("timestamp", now))
                    .put(JSONObject().put("event", "ARCHIVED").put("timestamp", now)).toString())
            }
        }
    }
}
