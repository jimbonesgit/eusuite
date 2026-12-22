package com.eumeter.desktop.store

import com.eumeter.app.domain.sync.SyncStamp
import com.eumeter.common.ClockUse
import com.eumeter.common.EuApps
import com.eumeter.common.SafeFile
import com.eumeter.common.UseRows
import com.eumeter.common.WeatherKind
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
 * §3.2). Each stream in [SOURCES] is asked of its app over the app's family
 * socket (`use`), answered only while that app's own switch is on ("Let
 * eumeter record these": eutime's Data page; euweather's Settings › Weather
 * history, which must also be keeping it) — that switch is the consent;
 * eumeter asks for nothing more. An app not running, or its switch off,
 * answers nothing, and nothing is written.
 *
 * The rows become the SAME SEALED DAILY FILES the phone writes,
 *
 *     <stream dir>/<this computer's writerId>/<yyyy-MM-dd>.csv
 *
 * (clock-use/, weather-use/), a day sealed once it is over everywhere (the
 * phone's rule), never rewritten, main record only — which [FamilyUseFiles]
 * already reads on every device. The metrics are the phone's: one archived
 * row per kind under the same derived uid (SyncStamp.importUid), name, unit
 * and description, so the phone's and this computer's rows land on one metric.
 *
 * Asked a day at a time (the socket carries 64 KB a line), at most a
 * fortnight back, from the day after the newest file this computer sealed.
 */
object DesktopFamilyUse {
    private const val HOUR_MS = 3_600_000L
    private const val DAY_MS = 24 * HOUR_MS
    private const val LOOKBACK_DAYS = 14L

    /** One app's stream: where it is asked, and the phone's metric for each kind of row (null = not a kind it knows). */
    class Source(
        val stream: UseRows.Stream,
        val app: EuApps.App,
        val about: String,
        /** The metrics a row belongs to, by their keys (most streams: its kind; messages-use: all arrivals, and its program's). */
        val keys: (UseRows.Row) -> List<String> = { listOf(it.kind) },
        val form: (kind: String) -> MetricForm?,
    )

    /** The phone's metrics for eutime's rows (FamilyUseImportUseCase.clock): lengths in seconds. */
    val CLOCK = Source(
        UseRows.CLOCK, EuApps.EUTIME,
        "From eutime (Data › Let eumeter record these): one row per stopwatch run and per lap.",
    ) { kind ->
        val base = MetricForm(name = ClockUse.label(kind), inputType = PanelInputType.NUMERIC, accumulate = true)
        if (ClockUse.isDuration(kind)) base.copy(unit = "s") else base
    }

    /** The phone's metrics for euweather's hours (FamilyUseImportUseCase.weather): one per quantity, in its own unit. */
    val WEATHER = Source(
        UseRows.WEATHER, EuApps.EUWEATHER,
        "From euweather (More › Weather history › Let eumeter record these): the weather model's reading of each hour gone by, where you were.",
    ) { id ->
        WeatherKind.of(id)?.let { k ->
            MetricForm(name = "Weather: " + k.label.lowercase(), inputType = PanelInputType.NUMERIC, accumulate = true)
                .copy(unit = k.unit, accumulate = k.accumulate, allowDecimals = k.scale > 1)
        }
    }

    /**
     * The phone's metrics for eumessages' rows (FamilyUseImportUseCase.messages): "Messages arrived" for all of
     * them and one per program ("Messages: WhatsApp"), under the same derived uids, so the phone's and this
     * computer's rows land on one metric. A row is a message that ARRIVED: its time and its program, never who,
     * never what. What a program is called comes with eumessages' answer ([names]); without it, its id.
     */
    val MESSAGES = Source(
        UseRows.MESSAGES, EuApps.EUMESSAGES,
        "From eumessages (Settings › What is kept › Let eumeter record these).",
        keys = { listOf(MESSAGES_ALL, MESSAGES_APP + it.subject) },
    ) { key ->
        when {
            key == MESSAGES_ALL -> MetricForm(name = "Messages arrived", inputType = PanelInputType.NUMERIC, accumulate = true)
            key.startsWith(MESSAGES_APP) -> key.removePrefix(MESSAGES_APP).let { pkg -> MetricForm(name = "Messages: " + (names[pkg] ?: pkg), inputType = PanelInputType.NUMERIC, accumulate = true) }
            else -> null
        }
    }
    const val MESSAGES_ALL = "arrivals"
    const val MESSAGES_APP = "app:"
    /** What an app calls the subjects of its rows (a program's id → its name), as its answers said. */
    internal val names = java.util.concurrent.ConcurrentHashMap<String, String>()

    val SOURCES: List<Source> = listOf(CLOCK, WEATHER, MESSAGES)

    /** Every hour while the record is open; the first look a minute after start. Cancelled with the record. */
    suspend fun loop(store: DesktopStore) {
        delay(60_000L)
        while (true) {
            for (src in SOURCES) {
                val kinds = withContext(Dispatchers.IO) {
                    runCatching { seal(src.stream, store.folder, store.writerId, System.currentTimeMillis(), src.keys) { f, t -> askApp(src.app, f, t) } }.getOrDefault(emptySet())
                }
                if (kinds.isNotEmpty()) runCatching { ensureMetrics(store, src, kinds) }
            }
            delay(HOUR_MS)
        }
    }

    /** The last date that is over everywhere (UTC midnight + a day + 12 h has passed) — the phone's rule. */
    internal fun lastOver(now: Long): java.time.LocalDate =
        java.time.LocalDate.ofEpochDay(Math.floorDiv(now - DAY_MS - 12 * HOUR_MS, DAY_MS))

    /**
     * Seals each finished, unsealed day the app offers for [stream]; returns
     * the kinds of row seen (for their metrics). Nothing when [ask] answers
     * null (the app isn't running or its switch is off).
     */
    internal fun seal(stream: UseRows.Stream, folder: File, writer: String, now: Long, ask: (from: Long, to: Long) -> String?): Set<String> =
        seal(stream, folder, writer, now, { listOf(it.kind) }, ask)

    /** …the same, naming the metrics each row belongs to by [keys] (a [Source]'s own). */
    internal fun seal(
        stream: UseRows.Stream, folder: File, writer: String, now: Long,
        keys: (UseRows.Row) -> List<String>, ask: (from: Long, to: Long) -> String?,
    ): Set<String> {
        val dir = File(File(folder, stream.dir), writer)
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
            val text = ask(from, to) ?: return kinds           // the app absent or its switch off: try again later
            val rows = UseRows.parse(text).filter { it.localDate == date }
            if (rows.isNotEmpty() && date !in have) {
                dir.mkdirs()
                SafeFile.writeText(File(dir, UseRows.fileName(date)), UseRows.file(rows))
                rows.flatMapTo(kinds, keys)
            }
            day = day.plusDays(1)
        }
        return kinds
    }

    private fun askApp(app: EuApps.App, from: Long, to: Long): String? =
        FamilySocket.ask(app, JSONObject().put("op", "use").put("arg", "$from..$to"), 4_000)
            ?.takeIf { it.optBoolean("ok") }
            ?.also { r -> r.optJSONObject("names")?.let { n -> for (k in n.keys()) n.optString(k).takeIf { it.isNotBlank() }?.let { names[k] = it.take(80) } } }
            ?.optString("rows")

    /** One archived metric per kind, under the phone's derived uid; a deleted one stays deleted. */
    fun ensureMetrics(store: DesktopStore, src: Source, kinds: Set<String>) {
        val stream = src.stream
        val have = store.rows(T.METRICS).map { it.optString("uid") }.toSet()      // every row, deleted ones too
        for (kind in kinds.sorted()) {
            val uid = SyncStamp.importUid(stream.source, "metric", kind)
            if (uid in have) continue
            val form = src.form(kind) ?: continue
            store.newRow(T.METRICS) {
                val now = System.currentTimeMillis()
                put("uid", uid)
                put("name", Ops.freeMetricName(store, form.name))
                put("inputType", form.storedInputType.name)
                put("config", JSONObject(form.toConfigJson()).put(stream.configKey, kind).toString())
                put("description", src.about)
                put("isArchived", true)
                put("createdAt", now)
                put("lifecycleLog", JSONArray()
                    .put(JSONObject().put("event", "CREATED").put("timestamp", now))
                    .put(JSONObject().put("event", "ARCHIVED").put("timestamp", now)).toString())
            }
        }
    }
}
