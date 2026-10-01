package com.eumeter.desktop.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import kotlinx.coroutines.flow.first
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.eumeter.desktop.model.T
import com.eumeter.desktop.model.isLive
import com.eumeter.desktop.model.strOrNull
import com.eumeter.desktop.model.lngOrNull
import com.eumeter.desktop.store.DesktopStore
import com.eumeter.ui.reminder.reminderTimesSummary
import com.eumeter.ui.util.parseReminderEditItems

/**
 * EVERY REMINDER, from the rail. Reminders lived only behind their home
 * panels; a reminder whose panel was on another page, or in a drawer, had
 * no other way in (Jim, 2026-09-23). One row per reminder metric with
 * its schedule; a click opens the same manager the panel opens.
 */
@Composable
fun RemindersScreen(
    store: DesktopStore,
    /** The open set as a restorable token ("reminders:<uid>"), so a
     *  restart reopens it; [initialDeep] is the token to reopen once. */
    onDeepChanged: (String?) -> Unit = {},
    initialDeep: String? = null,
    onConsumedDeep: () -> Unit = {},
) {
    val revision by store.revision.collectAsState()
    // The reminder's own settings open HERE, over the manager, and Save or
    // Cancel land back in it — never in the metric manager, which is not
    // where the person came from (Jim, 2026-09-23). Held in EditorDrafts
    // so a tab switch mid-edit comes back to the same form.
    val draftKey = rememberSaveable { "reminders:" + java.util.UUID.randomUUID() }
    val draft = remember(draftKey) { EditorDrafts.of(draftKey) }
    var editingUid by draft.uid
    var editingForm by draft.form
    val reminders = remember(revision) {
        store.rows(T.METRICS)
            .filter { it.isLive && !it.optBoolean("isArchived") && it.optString("inputType") == "REMINDER" }
            .sortedBy { it.optString("name").lowercase() }
    }
    var openUid by rememberSaveable { mutableStateOf<String?>(null) }
    com.eumeter.ui.LocalDismissHandler.current.Register(openUid != null) { openUid = null }
    androidx.compose.runtime.LaunchedEffect(initialDeep) {
        val d = initialDeep ?: return@LaunchedEffect
        if (d.startsWith("reminders:")) {
            val uid = d.removePrefix("reminders:")
            // Wait for the record to hold it (a room's store may still be
            // loading) rather than opening onto nothing and giving up.
            kotlinx.coroutines.withTimeoutOrNull(10_000L) {
                androidx.compose.runtime.snapshotFlow { store.revision.value }
                    .first { store.row(T.METRICS, uid) != null }
            }
            if (store.row(T.METRICS, uid) != null) openUid = uid
        }
        onConsumedDeep()
    }
    androidx.compose.runtime.LaunchedEffect(openUid, initialDeep) {
        if (initialDeep == null) onDeepChanged(openUid?.let { "reminders:$it" })
    }
    val open = openUid?.let { uid -> reminders.firstOrNull { it.optString("uid") == uid } }
    editingForm?.let { form ->
        val existing = editingUid?.let { store.row(T.METRICS, it) }
        MetricEditorScreen(
            store = store,
            form = form,
            onFormChange = { editingForm = it },
            isNew = existing == null,
            hasEntries = true,
            onCancel = { editingForm = null; editingUid = null },
            onSave = {
                com.eumeter.desktop.store.Ops.saveMetricForm(store, form, existing)
                editingForm = null; editingUid = null
            },
        )
        return
    }
    if (open != null) {
        ReminderManagerPane(
            store = store,
            metric = open,
            onBack = { openUid = null },
            onOpenSettings = {
                editingUid = open.optString("uid")
                editingForm = com.eumeter.ui.model.metricFormOf(
                    name = open.optString("name"),
                    inputType = runCatching {
                        com.eumeter.ui.model.PanelInputType.valueOf(open.optString("inputType"))
                    }.getOrDefault(com.eumeter.ui.model.PanelInputType.REMINDER),
                    config = open.strOrNull("config"),
                    unit = open.strOrNull("unit"),
                    icon = open.strOrNull("icon"),
                    completeColorHex = open.strOrNull("completeColorHex"),
                    incompleteColorHex = open.strOrNull("incompleteColorHex"),
                    description = open.strOrNull("description"),
                    groupTag = open.strOrNull("groupTag"),
                    tags = open.strOrNull("tags"),
                    surveyId = open.lngOrNull("surveyId"),
                    editLockMode = open.strOrNull("editLockMode"),
                    editGraceMinutes = open.optInt("editGraceMinutes", 5),
                )
            },
        )
        return
    }
    Column(Modifier.fillMaxSize().padding(16.dp)) {
        Text("Reminders", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.height(8.dp))
        if (reminders.isEmpty()) EmptyHint("No reminders yet — add one from the home grid's + menu.")
        ScrollableList(Modifier.weight(1f)) {
            items(reminders.size, key = { reminders[it].optString("uid") }) { i ->
                val m = reminders[i]
                val items = remember(m.optString("config")) { parseReminderEditItems(m.optString("config").ifBlank { null }) }
                val summary = items.map { reminderTimesSummary(it) }.filter { it.isNotBlank() }
                    .joinToString(" · ")
                Surface(
                    color = MaterialTheme.colorScheme.surface,
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp)
                        .handCursor()
                        .clickable { openUid = m.optString("uid") },
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(10.dp)) {
                        Column(Modifier.weight(1f)) {
                            Text(m.optString("name").ifBlank { "Reminder" }, style = MaterialTheme.typography.bodyMedium,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(summary, style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
    }
}
