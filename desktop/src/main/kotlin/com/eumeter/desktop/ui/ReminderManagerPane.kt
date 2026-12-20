package com.eumeter.desktop.ui

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import com.eumeter.desktop.model.T
import com.eumeter.desktop.store.DesktopStore
import com.eumeter.desktop.store.ReminderWrites
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import com.eumeter.desktop.model.isLive
import com.eumeter.desktop.model.strOrNull
import com.eumeter.desktop.model.timestampMs
import com.eumeter.ui.reminder.ReminderManagerContent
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
            .take(80)
            .map {
                com.eumeter.ui.reminder.reminderFiringOf(
                    it.timestampMs, it.strOrNull("valueText"), if (it.isNull("valueInt")) null else it.optLong("valueInt"), it.strOrNull("note"),
                    uid = it.optString("uid"), restorable = it.optString("uid") in restorable,
                )
            }
    }
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        ReminderManagerContent(
            title = metric.optString("name").ifBlank { "Reminders" },
            items = items,
            onItemsChange = { base, next -> ReminderWrites.replace(store, uid, base, next) },
            onToggleArmed = { index, armed -> ReminderWrites.arm(store, uid, index, armed) },
            onDone = { index -> ReminderWrites.done(store, uid, index) },
            onRestore = { entryUid -> ReminderWrites.restore(store, uid, entryUid) },
            onHistoryNote = { entryUid, text -> ReminderWrites.note(store, uid, entryUid, text) },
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

private val MaterialTheme get() = androidx.compose.material3.MaterialTheme
