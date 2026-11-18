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

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val app = callingPackage?.let { EuApps.byPackage(it) }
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
    }
}
