package com.eumeter.app.family

import android.app.Activity
import android.content.Context
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import com.eumeter.app.data.local.SettingsDataStore
import com.eumeter.app.domain.model.Metric
import com.eumeter.app.domain.model.Panel
import com.eumeter.app.domain.repository.MetricRepository
import com.eumeter.app.domain.repository.PanelRepository
import com.eumeter.app.domain.usecase.NewLooseNoteUseCase
import com.eumeter.app.ui.theme.EumeterTheme
import com.eumeter.common.EuApps
import com.eumeter.look.EuLabel
import com.eumeter.look.EuSwitchRow
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import javax.inject.Inject

/**
 * ANOTHER FAMILY APP ADDS A REMINDER (docs/INTEGRATION.md §3.4, stage 7):
 * eumessages' "answer later" → "remind me in eumeter", carrying the
 * conversation's link, so the reminder opens it when tapped.
 *
 * It changes the record, so the person decides: the first time an app asks,
 * eumeter shows what it wants to add and where, and the person says yes
 * once, or yes always for that app (and into which reminders tile). Turned
 * off again in Settings › Family. Only signed-alike apps can start this
 * (FAMILY_SEAM), and only by startActivityForResult — Android then names
 * the caller, so an app can't pass itself off as another.
 *
 * Extras: `text` (required), `at` (ms; absent = no time), `link` (eu://…).
 * Result: RESULT_OK when added.
 */
@AndroidEntryPoint
class CaptureActivity : ComponentActivity() {
    @Inject lateinit var metrics: MetricRepository
    @Inject lateinit var panels: PanelRepository
    @Inject lateinit var looseNotes: NewLooseNoteUseCase
    @Inject lateinit var settings: SettingsDataStore
    @Inject lateinit var logMetricEntry: com.eumeter.app.domain.usecase.LogMetricEntryUseCase

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val app = callingPackage?.let { EuApps.byPackage(it) }
        if (intent.getStringExtra(EXTRA_KIND) == KIND_ENTRY) {
            if (app == null || app == EuApps.EUMETER) { setResult(Activity.RESULT_CANCELED); finish(); return }
            entry(app)
            return
        }
        val text = intent.getStringExtra(EXTRA_TEXT)?.trim().orEmpty().take(500)
        if (app == null || app == EuApps.EUMETER || text.isBlank()) { setResult(Activity.RESULT_CANCELED); finish(); return }
        val at = intent.getLongExtra(EXTRA_AT, 0L).takeIf { it > 0 }
        val link = intent.getStringExtra(EXTRA_LINK)?.takeIf { com.eumeter.common.EuLink.parse(it) != null }.orEmpty()
        val item = itemJson(text, at, link)

        lifecycleScope.launch {
            val choices = withContext(Dispatchers.IO) {
                metrics.observeActive().first()
                    .filter { it.inputType == Metric.InputType.REMINDER && !it.isArchived }
            }
            val allowedInto = Consent.target(this@CaptureActivity, app.name)?.let { uid ->
                withContext(Dispatchers.IO) { choices.firstOrNull { metrics.getMetricUid(it.id) == uid } }
            }
            if (allowedInto != null) {
                val ok = withContext(Dispatchers.IO) { runCatching { addTo(allowedInto.id, item) }.isSuccess }
                done(ok, allowedInto.name)
                return@launch
            }
            setContent {
                val dark by settings.isDarkTheme.collectAsState(initial = true)
                val accent by settings.themeColorHex.collectAsState(initial = null)
                EumeterTheme(darkTheme = dark, accentHex = accent) {
                    var into by remember { mutableStateOf(choices.firstOrNull()?.id ?: NEW) }
                    var always by remember { mutableStateOf(false) }
                    AlertDialog(
                        onDismissRequest = { setResult(Activity.RESULT_CANCELED); finish() },
                        title = { Text("A reminder from ${app.name}") },
                        text = {
                            Column(Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState())) {
                                Text("“$text”", style = MaterialTheme.typography.bodyLarge)
                                Text(
                                    (at?.let { "At " + when_(this@CaptureActivity, it) } ?: "No time") +
                                        if (link.isNotBlank()) " · opens it in ${com.eumeter.common.EuLink.parse(link)?.app ?: app.name}" else "",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(top = 4.dp, bottom = 10.dp),
                                )
                                Text("Into", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                for (m in choices) Choice(m.name, into == m.id) { into = m.id }
                                Choice("A new reminders tile on the home", into == NEW) { into = NEW }
                                EuSwitchRow(
                                    "Let ${app.name} add reminders without asking", always, { always = it },
                                    about = "Into the same tile, from now on. Settings › Family turns it off.",
                                )
                            }
                        },
                        confirmButton = {
                            TextButton(onClick = {
                                lifecycleScope.launch {
                                    val (id, name) = withContext(Dispatchers.IO) {
                                        val target = if (into == NEW) newTile() else into
                                        runCatching { addTo(target, item) }
                                        target to (metrics.getMetricById(target)?.name ?: "Reminders")
                                    }
                                    if (always) withContext(Dispatchers.IO) { metrics.getMetricUid(id) }?.let { Consent.allow(this@CaptureActivity, app.name, it) }
                                    done(true, name)
                                }
                            }) { EuLabel("Add") }
                        },
                        dismissButton = { TextButton(onClick = { setResult(Activity.RESULT_CANCELED); finish() }) { EuLabel("Not now") } },
                    )
                }
            }
        }
    }

    /**
     * AN ENTRY FROM ANOTHER FAMILY APP (INTEGRATION.md §3.3 `entry`;
     * docs/EUCLOCK.md C2): a length of time — euclock's stopwatch run or lap
     * — for one of eumeter's DURATION metrics. The metric is picked in this
     * chooser the first time; the caller keeps the uid it gets back and
     * names it next time. The person says yes once, or yes always for that
     * app (Settings › Family turns it off). Logged through eumeter's own
     * entry path, which decides the room: an entry made while a room's
     * session runs goes into that room's record, as any live entry does.
     *
     * Extras: `secs` (required, > 0), `at` (the moment it ended, ms; the
     * entry's time), `start` (ms, for the note), `metric` (a uid from before),
     * `name` (what a new metric would be called), `note`.
     * Result: RESULT_OK with `metric` (uid) and `metricName` when added.
     */
    private fun entry(app: EuApps.App) {
        val secs = intent.getLongExtra(EXTRA_SECS, 0L)
        if (secs <= 0L) { setResult(Activity.RESULT_CANCELED); finish(); return }
        val at = intent.getLongExtra(EXTRA_AT, 0L).takeIf { it > 0 } ?: System.currentTimeMillis()
        val start = intent.getLongExtra(EXTRA_START, 0L).takeIf { it > 0 }
        val wantedUid = intent.getStringExtra(EXTRA_METRIC)?.takeIf { it.isNotBlank() }
        val newName = intent.getStringExtra(EXTRA_NAME)?.trim()?.takeIf { it.isNotBlank() }?.take(80) ?: "Stopwatch"
        val note = intent.getStringExtra(EXTRA_NOTE)?.trim()?.take(300)?.takeIf { it.isNotBlank() }
        lifecycleScope.launch {
            val choices = withContext(Dispatchers.IO) {
                metrics.observeActive().first().filter { it.inputType == Metric.InputType.DURATION && !it.isArchived }
            }
            val wanted = wantedUid?.let { uid -> withContext(Dispatchers.IO) { choices.firstOrNull { metrics.getMetricUid(it.id) == uid } } }
            if (wanted != null && Consent.entriesAllowed(this@CaptureActivity, app.name)) {
                val ok = withContext(Dispatchers.IO) { runCatching { logEntry(wanted.id, secs, at, note) }.isSuccess }
                entryDone(ok, wanted.id, wanted.name)
                return@launch
            }
            setContent {
                val dark by settings.isDarkTheme.collectAsState(initial = true)
                val accent by settings.themeColorHex.collectAsState(initial = null)
                EumeterTheme(darkTheme = dark, accentHex = accent) {
                    var into by remember { mutableStateOf(wanted?.id ?: choices.firstOrNull()?.id ?: NEW) }
                    var always by remember { mutableStateOf(false) }
                    AlertDialog(
                        onDismissRequest = { setResult(Activity.RESULT_CANCELED); finish() },
                        title = { Text("A length of time from ${app.name}") },
                        text = {
                            Column(Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState())) {
                                Text(com.eumeter.ui.time.formatTimerWords(secs), style = MaterialTheme.typography.titleLarge)
                                Text(
                                    (start?.let { when_(this@CaptureActivity, it) + " – " } ?: "Ended ") + when_(this@CaptureActivity, at) +
                                        (note?.let { " · $it" } ?: ""),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(top = 4.dp, bottom = 10.dp),
                                )
                                Text("Into", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                for (m in choices) Choice(m.name, into == m.id) { into = m.id }
                                Choice("A new duration metric, “$newName”", into == NEW) { into = NEW }
                                EuSwitchRow(
                                    "Let ${app.name} add entries without asking", always, { always = it },
                                    about = "Into the metric it names. Settings › Family turns it off.",
                                )
                            }
                        },
                        confirmButton = {
                            TextButton(onClick = {
                                lifecycleScope.launch {
                                    val (id, name) = withContext(Dispatchers.IO) {
                                        val target = if (into == NEW) newDurationMetric(newName) else into
                                        runCatching { logEntry(target, secs, at, note) }
                                        target to (metrics.getMetricById(target)?.name ?: newName)
                                    }
                                    if (always) Consent.allowEntries(this@CaptureActivity, app.name)
                                    entryDone(true, id, name)
                                }
                            }) { EuLabel("Add") }
                        },
                        dismissButton = { TextButton(onClick = { setResult(Activity.RESULT_CANCELED); finish() }) { EuLabel("Not now") } },
                    )
                }
            }
        }
    }

    /** Through eumeter's own entry path (LogMetricEntryUseCase decides the room, as for any live entry). */
    private suspend fun logEntry(metricId: Long, secs: Long, at: Long, note: String?) {
        logMetricEntry(metricId = metricId, valueInt = secs, note = note, timestamp = at)
    }

    /** A new DURATION metric, archived-free, with no tile: the person puts it on the home if they want it there. */
    private suspend fun newDurationMetric(base: String): Long {
        var name = base; var n = 2
        while (metrics.getMetricByName(name) != null) name = "$base ·${n++}"
        return metrics.insertMetric(Metric(name = name, inputType = Metric.InputType.DURATION, createdAt = System.currentTimeMillis()))
    }

    private suspend fun entryDone(ok: Boolean, metricId: Long, name: String) {
        val uid = withContext(Dispatchers.IO) { metrics.getMetricUid(metricId) }
        if (ok) Toast.makeText(this, "Added to $name", Toast.LENGTH_SHORT).show()
        setResult(
            if (ok) Activity.RESULT_OK else Activity.RESULT_CANCELED,
            android.content.Intent().putExtra(EXTRA_METRIC, uid).putExtra(RESULT_METRIC_NAME, name),
        )
        finish()
    }

    @androidx.compose.runtime.Composable
    private fun Choice(label: String, on: Boolean, pick: () -> Unit) {
        Row(Modifier.fillMaxWidth().clickable(onClick = pick), verticalAlignment = Alignment.CenterVertically) {
            RadioButton(selected = on, onClick = pick)
            Text(label, style = MaterialTheme.typography.bodyMedium)
        }
    }

    private fun done(ok: Boolean, into: String) {
        if (ok) Toast.makeText(this, "Reminder added to $into", Toast.LENGTH_SHORT).show()
        setResult(if (ok) Activity.RESULT_OK else Activity.RESULT_CANCELED)
        finish()
    }

    /** Appends to the tile's reminders, read fresh at the write (never a stale copy over the record). */
    private suspend fun addTo(metricId: Long, item: JSONObject) {
        val m = metrics.getMetricById(metricId) ?: error("gone")
        val cfg = runCatching { JSONObject(m.config ?: "{}") }.getOrDefault(JSONObject())
        val arr = cfg.optJSONArray("reminders") ?: JSONArray()
        arr.put(item)
        cfg.put("reminders", arr)
        metrics.updateMetric(m.copy(config = cfg.toString()))
    }

    /** A new reminders tile on the main home's first page with room. */
    private suspend fun newTile(): Long {
        var name = "Reminders"; var n = 2
        while (metrics.getMetricByName(name) != null) name = "Reminders ·${n++}"
        val id = metrics.insertMetric(Metric(name = name, inputType = Metric.InputType.REMINDER, config = "{\"reminders\":[]}", createdAt = System.currentTimeMillis()))
        val (col, row) = looseNotes.freeCell(null, null, 0)
        panels.insertPanel(Panel(gridCol = col, gridRow = row, gridColSpan = 2, gridRowSpan = 2, gridPage = 0), listOf(id))
        return id
    }

    companion object {
        const val EXTRA_TEXT = "text"
        const val EXTRA_AT = "at"
        const val EXTRA_LINK = "link"
        /** "entry" = a length of time for a duration metric ([entry]); absent = a reminder. */
        const val EXTRA_KIND = "kind"
        const val KIND_ENTRY = "entry"
        const val EXTRA_SECS = "secs"
        const val EXTRA_START = "start"
        const val EXTRA_METRIC = "metric"
        const val EXTRA_NAME = "name"
        const val EXTRA_NOTE = "note"
        const val RESULT_METRIC_NAME = "metricName"
        private const val NEW = -1L

        /** A one-off at [at] (local day and time), or no time. */
        fun itemJson(text: String, at: Long?, link: String): JSONObject = JSONObject().apply {
            put("text", text)
            if (at == null) put("none", true)
            else {
                val c = java.util.Calendar.getInstance().apply { timeInMillis = at }
                put("anchor", "%02d:%02d".format(c.get(java.util.Calendar.HOUR_OF_DAY), c.get(java.util.Calendar.MINUTE)))
                put("once", true)
                put("date", "%04d-%02d-%02d".format(c.get(java.util.Calendar.YEAR), c.get(java.util.Calendar.MONTH) + 1, c.get(java.util.Calendar.DAY_OF_MONTH)))
            }
            put("armed", true)
            if (link.isNotBlank()) put("link", link)
        }

        private fun when_(ctx: Context, t: Long): String =
            android.text.format.DateUtils.formatDateTime(ctx, t, android.text.format.DateUtils.FORMAT_SHOW_TIME or android.text.format.DateUtils.FORMAT_SHOW_DATE or android.text.format.DateUtils.FORMAT_SHOW_WEEKDAY or android.text.format.DateUtils.FORMAT_ABBREV_ALL)
    }

    /** Which family apps may add without asking, and into which tile (by metric uid). Device-local. */
    object Consent {
        private fun prefs(ctx: Context) = ctx.getSharedPreferences("family-capture", Context.MODE_PRIVATE)
        fun target(ctx: Context, app: String): String? = prefs(ctx).getString("into-$app", null)
        fun allow(ctx: Context, app: String, metricUid: String) = prefs(ctx).edit().putString("into-$app", metricUid).apply()
        fun revoke(ctx: Context, app: String) = prefs(ctx).edit().remove("into-$app").apply()
        fun allowed(ctx: Context): Map<String, String> = prefs(ctx).all.filterKeys { it.startsWith("into-") }
            .mapKeys { it.key.removePrefix("into-") }.mapValues { it.value.toString() }
        /** Entries (lengths of time) without asking: per app, into the metric it names. Listed by [allowed] as "<app> · entries". */
        fun entriesAllowed(ctx: Context, app: String): Boolean = prefs(ctx).contains("into-$app$ENTRIES")
        fun allowEntries(ctx: Context, app: String) = prefs(ctx).edit().putString("into-$app$ENTRIES", "*").apply()
        const val ENTRIES = " · entries"
    }
}
