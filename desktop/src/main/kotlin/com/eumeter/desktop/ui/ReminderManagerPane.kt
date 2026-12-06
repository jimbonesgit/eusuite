package com.eumeter.desktop.ui

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import com.eumeter.desktop.model.T
import com.eumeter.desktop.store.DesktopStore
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import com.eumeter.desktop.model.isLive
import com.eumeter.desktop.model.strOrNull
import com.eumeter.desktop.model.timestampMs
import com.eumeter.ui.reminder.ReminderFiring
import com.eumeter.ui.reminder.ReminderManagerContent
import com.eumeter.ui.reminder.rebaseReminderItems
import com.eumeter.ui.time.configWithReminderArmed
import com.eumeter.ui.util.parseReminderEditItems
import org.json.JSONObject

/**
 * THE REMINDER MANAGER on desktop — the phone's ReminderManagerScreen,
 * ported. A tap on a reminder panel opens it; the drawing is the shared
 * [ReminderManagerContent]; what is desktop here is only the store: every
 * valid change rewrites the metric's `reminders` config (the same path the
 * editor's Save takes), and arming patches one flag in place. The ticker
 * reads the config on its next pass, so a reminder added here is live at
 * once.
 */
@Composable
internal fun ReminderManagerPane(
    store: DesktopStore,
    metric: JSONObject,
    onBack: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    val uid = metric.optString("uid")
    val config = metric.optString("config").ifBlank { null }
    val items = remember(config) { parseReminderEditItems(config) }
    // Past firings, newest first — the rows the ticker (or the phone) wrote.
    val rev by store.revision.collectAsState()
    val history = remember(rev, uid, config) {
        val restorable = com.eumeter.ui.time.doneReminderEntryUids(config)
        store.entriesOf(uid)
            .filter { it.isLive && !it.optBoolean("isReset") && !it.optBoolean("isSummary") }
            .sortedByDescending { it.timestampMs }
            .take(40)
            .map {
                ReminderFiring(
                    it.timestampMs, it.optString("valueText"), !it.isNull("valueInt"),
                    uid = it.optString("uid"), restorable = it.optString("uid") in restorable,
                    note = com.eumeter.ui.reminder.reminderNoteText(it.strOrNull("note")),
                )
            }
    }
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        ReminderManagerContent(
            title = metric.optString("name").ifBlank { "Reminders" },
            items = items,
            // BOTH WRITES READ THE ROW AS IT IS NOW, under the store's lock —
            // never the config this composition was built from. A second
            // write in the same event (the flush, then the switch), the
            // leave-save of a pane composed long ago, a sync that landed
            // since: each used to put an older config back. The manager's
            // change is carried onto whatever the row holds at that instant,
            // and a change that comes to nothing writes nothing.
            onItemsChange = { base, next ->
                store.atomically {
                    val now = store.row(T.METRICS, uid)?.optString("config")?.ifBlank { null }
                    val merged = rebaseReminderItems(base, next, parseReminderEditItems(now))
                    val out = com.eumeter.ui.time.configWithReminders(now, merged)
                    if (out != now) store.editRow(T.METRICS, uid) { put("config", out) }
                }
            },
            onToggleArmed = { index, armed ->
                store.atomically {
                    val now = store.row(T.METRICS, uid)?.optString("config")?.ifBlank { null }
                    configWithReminderArmed(now, index, armed)?.takeIf { it != now }?.let { out ->
                        store.editRow(T.METRICS, uid) { put("config", out) }
                    }
                }
            },
            // DONE IS A RECORD, AND REVERSIBLE: the reminder moves out of the
            // set (kept aside under the completion row's uid) and the
            // completion is written as a row of the metric — a firing
            // answered by hand, which the history shows as "done" with
            // Restore beside it.
            onDone = { index ->
                store.atomically {
                    val now = store.row(T.METRICS, uid)?.optString("config")?.ifBlank { null }
                    val at = System.currentTimeMillis()
                    val entryUid = com.eumeter.app.domain.sync.SyncStamp.newUid()
                    val (out, text) = com.eumeter.ui.time.configWithReminderDone(now, index, entryUid, at)
                        ?: return@atomically null
                    store.editRow(T.METRICS, uid) { put("config", out) }
                    val fmt = java.text.SimpleDateFormat("HH:mm", java.util.Locale.US)
                    store.newRow(T.ENTRIES) {
                        put("uid", entryUid)
                        put("timestamp", at)
                        put("tzOffsetMin", java.util.TimeZone.getDefault().getOffset(at) / 60_000)
                        put("tzId", java.util.TimeZone.getDefault().id)
                        put("metricId", metric.optLong("id"))
                        put("metricUid", uid)
                        put("valueText", text)
                        put("valueInt", 0L)
                        put("note", "✓ done " + fmt.format(java.util.Date(at)))
                        put("isSummary", false)
                        put("isReset", false)
                        put("isBackfill", false)
                        put("inRoomOnly", false)
                    }
                    entryUid
                }.also { done ->
                    // "When a reminder is marked done" (routines, R3). Never throws.
                    if (done != null) com.eumeter.desktop.store.DesktopRoutineEvents.tell(
                        com.eumeter.desktop.store.DesktopRoutineEvents.Event.ReminderDone(store, uid, done, System.currentTimeMillis()),
                    )
                }
            },
            onRestore = { entryUid ->
                store.atomically {
                    val now = store.row(T.METRICS, uid)?.optString("config")?.ifBlank { null }
                    com.eumeter.ui.time.configWithReminderRestored(now, entryUid)?.let { out ->
                        store.editRow(T.METRICS, uid) { put("config", out) }
                        if (store.row(T.ENTRIES, entryUid) != null) store.tombstone(T.ENTRIES, entryUid)
                    }
                }
            },
            onHistoryNote = { entryUid, text -> setReminderHistoryNote(store, uid, entryUid, text) },
            onBack = onBack,
            onOpenSettings = onOpenSettings,
            history = history,
            // The tabs are the way out; a half-typed reminder waits for the
            // tab to come back.
            showBack = false,
            draftKey = "d:$uid",
            modifier = Modifier.fillMaxSize(),
        )
    }
}

/**
 * The person's note on a past firing of [metricUid]'s set, written into
 * the firing's own row. The row is read as it is NOW, under the store's
 * lock, and only the words change: the stamp the ticker or the phone put
 * there stays. A note that changes nothing writes nothing.
 */
internal fun setReminderHistoryNote(store: DesktopStore, metricUid: String, entryUid: String, text: String) {
    store.atomically {
        val row = store.row(T.ENTRIES, entryUid) ?: return@atomically
        if (!row.isLive || row.optString("metricUid") != metricUid) return@atomically
        val now = row.strOrNull("note")
        val next = com.eumeter.ui.reminder.reminderNoteWithText(now, text)
        if (next != now) store.editRow(T.ENTRIES, entryUid) { put("note", next ?: JSONObject.NULL) }
    }
}

private val MaterialTheme get() = androidx.compose.material3.MaterialTheme
