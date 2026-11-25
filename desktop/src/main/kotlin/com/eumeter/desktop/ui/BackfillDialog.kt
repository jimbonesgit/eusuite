package com.eumeter.desktop.ui

import com.eumeter.look.EuLabel
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.eumeter.desktop.model.T
import com.eumeter.desktop.model.isLive
import com.eumeter.desktop.model.timestampMs
import com.eumeter.desktop.store.DesktopStore
import com.eumeter.desktop.store.TapLog
import com.eumeter.ui.cabinet.FoldGroup
import com.eumeter.ui.cabinet.FoldRow
import com.eumeter.ui.cabinet.FoldedGroups
import com.eumeter.ui.cabinet.foldMatches
import com.eumeter.ui.model.PanelInputType
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date

/**
 * ADD PAST ENTRY — the phone's backfill sheet (LogScreen.BackfillEntrySheet),
 * ported field for field: searchable metric picker, absolute date and time
 * pickers defaulting to now, the future guard, the "becomes current state"
 * caution (same deliberate design: no hidden state-restoring entries are
 * fabricated — the user decides with eyes open), type-appropriate value
 * input, optional note. Entries save flagged isBackfill, exactly as there.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun BackfillDialog(
    store: DesktopStore,
    onDismiss: () -> Unit,
    onSave: (
        metricRow: JSONObject, timestampMs: Long,
        valueNumeric: Double?, valueInt: Long?, valueBool: Boolean?, valueText: String?,
        note: String?,
    ) -> Unit,
) {
    // The phone's eligibility filter: live, unarchived, and a type whose
    // value a person can state after the fact.
    val metrics = remember(store) {
        store.rows(T.METRICS).filter { row ->
            row.isLive && !row.optBoolean("isArchived") &&
                row.optString("inputType") !in
                setOf("SPACER", "WIDGET", "SURVEY", "ROOM", "NOTE", "TODO")
        }
    }

    var metric by remember { mutableStateOf<JSONObject?>(null) }
    // Where each metric lives, in the order things live — the routine
    // picker's order, never A–Z (the phone does the same).
    val places = remember(store) {
        runCatching { com.eumeter.desktop.store.DesktopRoutines.choices(store).map { it.uid to it.place } }.getOrDefault(emptyList())
    }

    val nowCal = remember { Calendar.getInstance() }
    var dateMs by remember { mutableStateOf(System.currentTimeMillis()) }
    var hour by remember { mutableStateOf(nowCal.get(Calendar.HOUR_OF_DAY)) }
    var minute by remember { mutableStateOf(nowCal.get(Calendar.MINUTE)) }
    var showDatePicker by remember { mutableStateOf(false) }
    var showTimePicker by remember { mutableStateOf(false) }

    var numberText by remember { mutableStateOf("") }
    var textValue by remember { mutableStateOf("") }
    var boolValue by remember { mutableStateOf<Boolean?>(null) }
    var choice by remember { mutableStateOf<String?>(null) }
    var noteText by remember { mutableStateOf("") }

    val timestampMs = remember(dateMs, hour, minute) {
        Calendar.getInstance().apply {
            timeInMillis = dateMs
            set(Calendar.HOUR_OF_DAY, hour)
            set(Calendar.MINUTE, minute)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
    }

    val m = metric
    val inputType = m?.optString("inputType")
    val choiceOptions = remember(m) {
        runCatching {
            val arr = JSONObject(m?.optString("config").orEmpty().ifBlank { "{}" })
                .optJSONArray("options")
            buildList { if (arr != null) repeat(arr.length()) { i -> add(arr.getString(i)) } }
        }.getOrDefault(emptyList())
    }
    val valueReady = when (inputType) {
        null -> false
        "BOOLEAN" -> boolValue != null
        "NUMERIC", "INTEGER" -> numberText.toDoubleOrNull() != null
        "MULTIPLE_CHOICE" -> !choice.isNullOrBlank() || textValue.isNotBlank()
        else -> textValue.isNotBlank()
    }
    val inFuture = timestampMs > System.currentTimeMillis()
    // The phone's caution, same rule: no live entry after the chosen time
    // means this backfill becomes the metric's CURRENT state.
    val becomesCurrent = remember(m, timestampMs) {
        val uid = m?.optString("uid") ?: return@remember false
        if (timestampMs > System.currentTimeMillis()) return@remember false
        val latest = store.entriesOf(uid)
            .filter { !it.optBoolean("isReset") }
            .maxByOrNull { it.timestampMs }?.timestampMs
        latest == null || timestampMs > latest
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add past entry") },
        text = {
            Column(
                Modifier
                    .heightIn(max = 460.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    "For data you forgot to log at the time. Saved entries are marked “added later”.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                // ── Metric — as on the phone: the field searches; below it
                // the metrics sit in their kinds, every kind folded until
                // tapped. Typing opens whatever matches; nothing is capped.
                var picking by remember { mutableStateOf(true) }
                var metricQuery by remember { mutableStateOf("") }
                OutlinedTextField(
                    value = if (picking) metricQuery else (m?.let { TapLog.labelOf(it) } ?: ""),
                    onValueChange = { metricQuery = it; picking = true },
                    label = { Text("Metric") },
                    placeholder = { Text("Type to search…") },
                    singleLine = true,
                    trailingIcon = {
                        IconButton(onClick = { picking = !picking }, modifier = Modifier.handCursor()) {
                            ExposedDropdownMenuDefaults.TrailingIcon(picking)
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
                if (picking) {
                    val groups = remember(metrics, places, metricQuery) {
                        com.eumeter.ui.cabinet.placedMetricGroups(
                            items = metrics.filter { foldMatches(metricQuery, TapLog.labelOf(it), kindOf(it)?.displayName.orEmpty()) },
                            places = places,
                            idOf = { it.optString("uid") },
                            nameOf = { TapLog.labelOf(it) },
                            ageOf = { it.optLong("createdAt") },
                        )
                    }
                    FoldedGroups(groups, metricQuery, itemKey = { it.optString("uid") }, maxHeight = 320.dp) { candidate ->
                        FoldRow(TapLog.labelOf(candidate), onClick = {
                            metric = candidate
                            metricQuery = ""
                            numberText = ""; textValue = ""; boolValue = null; choice = null
                            picking = false
                        })
                    }
                }
                // ── When ─────────────────────────────────────────────────
                val dayFmt = remember { SimpleDateFormat(com.eumeter.common.EuDate.WITH_DAY) }
                val timeFmt = remember { SimpleDateFormat("HH:mm") }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = { showDatePicker = true },
                        modifier = Modifier.weight(1.5f).handCursor(),
                    ) { EuLabel(dayFmt.format(Date(timestampMs))) }
                    OutlinedButton(
                        onClick = { showTimePicker = true },
                        modifier = Modifier.weight(1f).handCursor(),
                    ) { EuLabel(timeFmt.format(Date(timestampMs))) }
                }
                if (inFuture) {
                    Text(
                        "That time is in the future.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                if (becomesCurrent && m != null) {
                    Text(
                        "No entry exists after this time — this will become the metric's most recent entry, and tiles will show it as the current value.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.tertiary,
                    )
                }
                // ── Value (type-appropriate), the phone's forms ──────────
                when (inputType) {
                    "BOOLEAN" -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = boolValue == true, onClick = { boolValue = true },
                            label = { EuLabel("Yes") }, modifier = Modifier.handCursor(),
                        )
                        FilterChip(
                            selected = boolValue == false, onClick = { boolValue = false },
                            label = { EuLabel("No") }, modifier = Modifier.handCursor(),
                        )
                    }
                    "NUMERIC", "INTEGER" -> OutlinedTextField(
                        value = numberText,
                        onValueChange = { numberText = it },
                        label = {
                            val unit = m?.optString("unit").orEmpty()
                            Text("Value" + (unit.takeIf { it.isNotBlank() }?.let { " ($it)" } ?: ""))
                        },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    "MULTIPLE_CHOICE" -> Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                    ) {
                        choiceOptions.forEach { option ->
                            FilterChip(
                                selected = choice == option,
                                onClick = { choice = option; textValue = "" },
                                label = { EuLabel(option) },
                                modifier = Modifier.handCursor(),
                            )
                        }
                    }
                    "STRING" -> OutlinedTextField(
                        value = textValue,
                        onValueChange = { textValue = it },
                        label = { Text("Value") },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    else -> {}
                }
                OutlinedTextField(
                    value = noteText,
                    onValueChange = { noteText = it },
                    label = { Text("Note (optional)") },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            FilledTonalButton(
                enabled = m != null && valueReady && !inFuture,
                onClick = onClick@{
                    val mm = m ?: return@onClick
                    val note = noteText.trim().ifBlank { null }
                    when (mm.optString("inputType")) {
                        "BOOLEAN" -> onSave(mm, timestampMs, null, null, boolValue, null, note)
                        "NUMERIC" -> onSave(mm, timestampMs, numberText.toDoubleOrNull(), null, null, null, note)
                        "INTEGER" -> onSave(mm, timestampMs, null, numberText.toDoubleOrNull()?.toLong(), null, null, note)
                        "MULTIPLE_CHOICE" -> onSave(mm, timestampMs, null, null, null, choice ?: textValue.trim(), note)
                        else -> onSave(mm, timestampMs, null, null, null, textValue.trim(), note)
                    }
                },
                modifier = Modifier.handCursor(),
            ) { EuLabel("Save entry") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.handCursor()) { EuLabel("Cancel") }
        },
    )

    if (showDatePicker) {
        val dpState = rememberDatePickerState(initialSelectedDateMillis = timestampMs)
        DatePickerDialog(
            onDismissRequest = { showDatePicker = false },
            confirmButton = {
                TextButton(onClick = {
                    dpState.selectedDateMillis?.let { utcMs ->
                        // DatePicker reports UTC-midnight of the chosen date;
                        // re-anchor that calendar date locally (the phone's fix).
                        val utc = Calendar.getInstance(java.util.TimeZone.getTimeZone("UTC"))
                            .apply { timeInMillis = utcMs }
                        dateMs = Calendar.getInstance().apply {
                            set(
                                utc.get(Calendar.YEAR),
                                utc.get(Calendar.MONTH),
                                utc.get(Calendar.DAY_OF_MONTH),
                                12, 0, 0,
                            )
                        }.timeInMillis
                    }
                    showDatePicker = false
                }) { EuLabel("OK") }
            },
            dismissButton = {
                TextButton(onClick = { showDatePicker = false }) { EuLabel("Cancel") }
            },
        ) { DatePicker(state = dpState) }
    }

    if (showTimePicker) {
        val tpState = rememberTimePickerState(initialHour = hour, initialMinute = minute, is24Hour = true)
        AlertDialog(
            onDismissRequest = { showTimePicker = false },
            title = { Text("Time") },
            text = { TimePicker(state = tpState) },
            confirmButton = {
                TextButton(onClick = {
                    hour = tpState.hour
                    minute = tpState.minute
                    showTimePicker = false
                }) { EuLabel("OK") }
            },
            dismissButton = {
                TextButton(onClick = { showTimePicker = false }) { EuLabel("Cancel") }
            },
        )
    }
}

/** The row's input type as the shared kind, or null for a kind this build does not know. */
private fun kindOf(row: JSONObject): PanelInputType? =
    runCatching { PanelInputType.valueOf(row.optString("inputType").uppercase()) }.getOrNull()
