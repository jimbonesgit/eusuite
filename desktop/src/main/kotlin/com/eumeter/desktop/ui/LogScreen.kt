package com.eumeter.desktop.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.eumeter.desktop.model.T
import com.eumeter.desktop.model.dayKeyOf
import com.eumeter.desktop.model.formatAt
import com.eumeter.desktop.model.intOrNull
import com.eumeter.desktop.model.isLive
import com.eumeter.desktop.model.rowUid
import com.eumeter.desktop.model.strOrNull
import com.eumeter.desktop.model.timestampMs
import com.eumeter.desktop.store.DesktopStore
import org.json.JSONObject

private data class LogItem(
    val table: String,
    val uid: String,
    val ts: Long,
    val tzOffsetMin: Int?,
    val kindLabel: String,
    val title: String,
    val body: String?,
    val tags: String?,
    val accent: Color?,
)

@Composable
fun LogScreen(store: DesktopStore) {
    var filter by remember { mutableStateOf<String?>(null) }
    var editing by remember { mutableStateOf<LogItem?>(null) }

    val metricNames = store.rows(T.METRICS).associate { it.optLong("id") to it.optString("name") }
    val items = buildList {
        store.rows(T.PULSES).filter { it.isLive }.forEach { r ->
            add(LogItem(T.PULSES, r.rowUid, r.timestampMs, r.intOrNull("tzOffsetMin"),
                "pulse", "pulse ${r.optInt("score")}", r.strOrNull("note"), r.strOrNull("tags"), AmberGlow))
        }
        store.rows(T.NOTES).filter { it.isLive && it.optString("type") != "PERIOD_REPORT" }.forEach { r ->
            val word = r.optString("type") == "WORD"
            add(LogItem(T.NOTES, r.rowUid, r.timestampMs, r.intOrNull("tzOffsetMin"),
                if (word) "word" else "note",
                if (word) r.optString("text") else "quick note",
                if (word) null else r.strOrNull("text"), r.strOrNull("tags"), null))
        }
        store.rows(T.HUES).filter { it.isLive }.forEach { r ->
            add(LogItem(T.HUES, r.rowUid, r.timestampMs, r.intOrNull("tzOffsetMin"),
                "hue", "hue", null, r.strOrNull("tags"), Color(r.optInt("colorArgb"))))
        }
        store.rows(T.AUDIO).filter { it.isLive }.forEach { r ->
            val secs = (r.optLong("durationMs") / 1000)
            add(LogItem(T.AUDIO, r.rowUid, r.timestampMs, r.intOrNull("tzOffsetMin"),
                "audio", "recording %d:%02d".format(secs / 60, secs % 60),
                r.strOrNull("text"), r.strOrNull("tags"), null))
        }
        store.rows(T.ENTRIES).filter { it.isLive && !it.optBoolean("isSummary") && !it.optBoolean("isReset") }
            .forEach { r ->
                val name = metricNames[r.optLong("metricId")] ?: "metric"
                val value = r.strOrNull("valueText")
                    ?: r.opt("valueNumeric")?.takeIf { !r.isNull("valueNumeric") }?.toString()
                    ?: r.opt("valueInt")?.takeIf { !r.isNull("valueInt") }?.toString()
                    ?: r.opt("valueBool")?.takeIf { !r.isNull("valueBool") }?.toString()
                add(LogItem(T.ENTRIES, r.rowUid, r.timestampMs, r.intOrNull("tzOffsetMin"),
                    "entry", listOfNotNull(name, value).joinToString(" · "),
                    r.strOrNull("note"), r.strOrNull("tags"), GoldBright))
            }
    }
        .filter { filter == null || it.kindLabel == filter }
        .sortedByDescending { it.ts }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
            listOf(null, "pulse", "note", "word", "hue", "audio", "entry").forEach { f ->
                FilterChip(
                    selected = filter == f,
                    onClick = { filter = f },
                    label = { Text(f ?: "all") },
                    modifier = Modifier.padding(end = 8.dp),
                )
            }
        }
        if (items.isEmpty()) {
            EmptyHint("Nothing here yet.")
            return@Column
        }
        ScrollableList(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
            var lastDay: String? = null
            items.forEach { item ->
                val day = dayKeyOf(item.ts, item.tzOffsetMin)
                if (day != lastDay) {
                    lastDay = day
                    item(key = "day-$day-${item.uid}") {
                        Text(day, style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(top = 16.dp, bottom = 4.dp))
                    }
                }
                item(key = "${item.table}-${item.uid}") {
                    Surface(
                        color = MaterialTheme.colorScheme.surface,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp)
                            .handCursor()
                            .clickable { editing = item },
                    ) {
                        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            item.accent?.let {
                                Spacer(Modifier.size(10.dp).clip(CircleShape).background(it))
                                Spacer(Modifier.width(10.dp))
                            }
                            Column(Modifier.weight(1f)) {
                                Text(item.title, style = MaterialTheme.typography.bodyLarge)
                                item.body?.takeIf { it.isNotBlank() }?.let {
                                    Text(it, style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                item.tags?.takeIf { it.isNotBlank() }?.let {
                                    Text(it, style = MaterialTheme.typography.bodySmall,
                                        color = AmberGlowDim)
                                }
                            }
                            Text(
                                "${formatAt(item.ts, item.tzOffsetMin, "HH:mm")} · ${item.kindLabel}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
    }

    editing?.let { item ->
        val textField = when (item.table) {
            T.PULSES, T.ENTRIES -> "note"
            T.NOTES, T.AUDIO -> "text"
            else -> null
        }
        EditCaptureDialog(
            title = item.title,
            textLabel = textField?.let { "note" },
            initialText = item.body ?: "",
            initialTags = item.tags ?: "",
            onDismiss = { editing = null },
            onDelete = {
                store.tombstone(item.table, item.uid)
                editing = null
            },
            onSave = { text, tags ->
                store.editRow(item.table, item.uid) {
                    if (textField != null) {
                        when {
                            text.isNotBlank() -> put(textField, text)
                            // notes.text is REQUIRED (a blank note is a delete,
                            // not an empty field) — leave it untouched.
                            item.table != T.NOTES -> put(textField, JSONObject.NULL)
                        }
                    }
                    if (tags.isBlank()) put("tags", JSONObject.NULL) else put("tags", tags)
                }
                editing = null
            },
        )
    }
}
