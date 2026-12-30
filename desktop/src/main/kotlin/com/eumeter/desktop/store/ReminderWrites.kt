package com.eumeter.desktop.store

import com.eumeter.desktop.model.T
import com.eumeter.desktop.model.isLive
import com.eumeter.desktop.model.strOrNull
import com.eumeter.desktop.model.timestampMs
import com.eumeter.ui.reminder.rebaseReminderItems
import com.eumeter.ui.reminder.reminderNoteSeen
import com.eumeter.ui.reminder.reminderNoteUnseen
import com.eumeter.ui.reminder.reminderNoteWithText
import com.eumeter.ui.time.configWithReminderArmed
import com.eumeter.ui.util.ReminderEditItem
import com.eumeter.ui.util.parseReminderEditItems
import org.json.JSONObject

/**
 * WHAT THE REMINDER MANAGER WRITES ON A COMPUTER (the phone's ReminderEngine
 * half), one place for eumeter's own manager (ui/ReminderManagerPane) and for
 * eutime and eucalendar, which show the same reminders through eumeter's door
 * (ClockDesk, FamilyClock.OP_REMINDERS).
 *
 * EVERY WRITE READS THE ROW AS IT IS NOW, under the store's lock — never the
 * config a screen was built from. A second write in the same event, the
 * leave-save of a pane composed long ago, a sync that landed since: each used
 * to put an older config back. A change that comes to nothing writes nothing.
 */
internal object ReminderWrites {
    private fun configOf(store: DesktopStore, uid: String): String? = store.row(T.METRICS, uid)?.optString("config")?.ifBlank { null }

    fun replace(store: DesktopStore, uid: String, base: List<ReminderEditItem>, next: List<ReminderEditItem>) = store.atomically {
        val now = configOf(store, uid)
        val out = com.eumeter.ui.time.configWithReminders(now, rebaseReminderItems(base, next, parseReminderEditItems(now)))
        if (out != now) store.editRow(T.METRICS, uid) { put("config", out) }
    }

    fun arm(store: DesktopStore, uid: String, index: Int, on: Boolean) = store.atomically {
        val now = configOf(store, uid)
        configWithReminderArmed(now, index, on)?.takeIf { it != now }?.let { out -> store.editRow(T.METRICS, uid) { put("config", out) } }
    }

    /**
     * DONE IS A RECORD, AND REVERSIBLE: the reminder moves out of the set
     * (kept aside under the completion row's uid) and the completion is
     * written as a row of the metric, a firing answered by hand. Returns that
     * row's uid, or null when [index] names nothing.
     */
    fun done(store: DesktopStore, uid: String, index: Int, entryUid: String = com.eumeter.app.domain.sync.SyncStamp.newUid()): String? {
        val done = store.atomically {
            val at = System.currentTimeMillis()
            val was = configOf(store, uid)
            val words = com.eumeter.ui.time.parseReminders(was).getOrNull(index)?.text
            val waiting = store.entriesOf(uid).filter { it.isLive && it.isNull("valueInt") && it.strOrNull("valueText") == words && it.strOrNull("note")?.startsWith("🔔") == true }
                .map { it.optString("uid") to it.timestampMs }
            val tick = com.eumeter.ui.time.reminderTicked(was, index, entryUid, at, waiting) ?: return@atomically null
            val text = tick.text
            val metricId = store.row(T.METRICS, uid)?.optLong("id") ?: return@atomically null
            store.editRow(T.METRICS, uid) { put("config", tick.config) }
            // a ring of an event's reminder that waited: that one is answered
            tick.ring?.let { ring -> seen(store, ring, at); return@atomically ring }
            store.newRow(T.ENTRIES) {
                put("uid", entryUid)
                put("timestamp", at)
                put("tzOffsetMin", java.util.TimeZone.getDefault().getOffset(at) / 60_000)
                put("tzId", java.util.TimeZone.getDefault().id)
                put("metricId", metricId)
                put("metricUid", uid)
                put("valueText", text)
                put("valueInt", 0L)
                put("note", "✓ done " + clock(at))
                put("isSummary", false)
                put("isReset", false)
                put("isBackfill", false)
                put("inRoomOnly", false)
            }
            entryUid
        }
        // "When a reminder is marked done" (routines, R3). Never throws.
        if (done != null) DesktopRoutineEvents.tell(DesktopRoutineEvents.Event.ReminderDone(store, uid, done, System.currentTimeMillis()))
        return done
    }

    /** Undo of [done]. A FIRING answered from a notification is a real event: it rang. It is un-answered, as on the phone; only a completion's own row goes. */
    fun restore(store: DesktopStore, uid: String, entryUid: String) = store.atomically {
        val was = configOf(store, uid)
        com.eumeter.ui.time.configWithReminderRestored(was, entryUid)?.let { out ->
            store.editRow(T.METRICS, uid) { put("config", out) }
            val entryUid = com.eumeter.ui.time.doneReminderRow(was, entryUid)
            val row = store.row(T.ENTRIES, entryUid)?.takeIf { it.isLive } ?: return@let
            if (row.strOrNull("note")?.startsWith("🔔") == true) store.editRow(T.ENTRIES, entryUid) {
                put("valueInt", JSONObject.NULL); put("note", reminderNoteUnseen(row.strOrNull("note")) ?: JSONObject.NULL)
            } else store.tombstone(T.ENTRIES, entryUid)
        }
    }

    /** A past ring was seen to: the phone's ReminderEngine.respond. A one-off with nothing left to come leaves the set, kept aside under the ring's uid. */
    fun answer(store: DesktopStore, uid: String, entryUid: String): Boolean = store.atomically {
        val row = store.row(T.ENTRIES, entryUid)?.takeIf { it.isLive && it.optString("metricUid") == uid } ?: return@atomically false
        if (!row.isNull("valueInt")) return@atomically true
        val now = System.currentTimeMillis()
        seen(store, entryUid, now)
        com.eumeter.ui.time.configAfterReminderAnswered(configOf(store, uid), row.strOrNull("valueText"), row.timestampMs, entryUid, now)
            ?.let { out -> store.editRow(T.METRICS, uid) { put("config", out) } }
        true
    }

    /**
     * The person's note on a past firing of [metricUid]'s set, written into
     * the firing's own row: only the words change, the stamp the ticker or
     * the phone put there stays. A note that changes nothing writes nothing.
     */
    fun note(store: DesktopStore, metricUid: String, entryUid: String, text: String) = store.atomically {
        val row = store.row(T.ENTRIES, entryUid) ?: return@atomically
        if (!row.isLive || row.optString("metricUid") != metricUid) return@atomically
        val now = row.strOrNull("note")
        val next = reminderNoteWithText(now, text)
        if (next != now) store.editRow(T.ENTRIES, entryUid) { put("note", next ?: JSONObject.NULL) }
    }

    /** The ring [entryUid] seen to at [now]: how long it waited, and when. */
    private fun seen(store: DesktopStore, entryUid: String, now: Long) {
        val row = store.row(T.ENTRIES, entryUid) ?: return
        val noted = reminderNoteSeen(row.strOrNull("note"), clock(now))
        store.editRow(T.ENTRIES, entryUid) { put("valueInt", ((now - row.timestampMs) / 1000L).coerceAtLeast(0L)); put("note", noted) }
    }

    private fun clock(ms: Long) = java.text.SimpleDateFormat("HH:mm", java.util.Locale.US).format(java.util.Date(ms))
}
