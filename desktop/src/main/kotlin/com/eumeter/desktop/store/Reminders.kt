package com.eumeter.desktop.store

import com.eumeter.app.domain.sync.SyncStamp
import com.eumeter.desktop.model.T
import com.eumeter.desktop.model.isLive
import com.eumeter.ui.time.AlarmSpec
import com.eumeter.ui.time.parseReminders
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * Desktop reminder firing: a minute-grain tick while the app runs. No OS
 * scheduler here on purpose (the phone is the always-on device); while
 * eumeter desktop is open it notifies NATIVELY — notify-send, the system's
 * own notification path, wearing the system's theme and obeying its
 * do-not-disturb — and records the firing.
 *
 * CONVERGENT with the phone: the entry uid is SyncStamp.reminderFireUid of
 * (metric uid, scheduled instant, item text) — both devices notifying for
 * the same moment write the SAME row, and the merge collapses them, the
 * way period resets converge. A firing already present (our own earlier
 * tick, or the phone's synced in first) still notifies but never re-logs.
 *
 * MAIN RECORD ONLY: this ticks the general store. A room's reminders fire
 * on the phone — desktop room stores are opened ad hoc and a background
 * ticker on them would outlive the visit.
 */
class ReminderTicker(private val store: DesktopStore) {

    private val fmt = SimpleDateFormat("HH:mm", Locale.US)

    /** Fires everything due in (from, to]. Returns how many items fired. */
    fun tick(from: Long, to: Long): Int {
        var fired = 0
        store.rows(T.METRICS)
            .filter { it.isLive && it.optString("inputType") == "REMINDER" }
            .forEach { metric ->
                val config = metric.optString("config").ifBlank { null }
                val items = parseReminders(config)
                // (item, schedule) pairs — a one-off among several times
                // stands down alone (the phone's rule).
                val disarm = mutableSetOf<Pair<Int, Int>>()
                items.forEachIndexed { index, item ->
                    if (!item.armed) return@forEachIndexed
                    item.schedules.forEachIndexed { schedIndex, sched ->
                    if (!sched.armed) return@forEachIndexed
                    // WALK the occurrences, don't take just the first: the
                    // tick window is normally 30s, but a laptop suspend
                    // stretches it to hours — an every-15-minutes reminder
                    // has dozens of due occurrences in that window, and
                    // logging only one left the desktop's record a subset
                    // of the phone's. Capped so a machine off for a month
                    // can't spin here; the phone carries the full history
                    // regardless (same uids — union merges clean).
                    var cursor = from
                    var walked = 0
                    while (walked < 64) {
                        val occurrence = sched.spec.nextAt(cursor) ?: break
                        if (occurrence > to) break
                        cursor = occurrence
                        walked++

                        val fireUid = SyncStamp.reminderFireUid(
                            metric.optString("uid"), occurrence, item.text,
                        )
                        val existing = store.row(T.ENTRIES, fireUid)
                        if (existing == null) {
                            store.newRow(T.ENTRIES) {
                                put("uid", fireUid)
                                put("timestamp", occurrence)
                                put("tzOffsetMin", TimeZone.getDefault().getOffset(occurrence) / 60_000)
                                put("tzId", TimeZone.getDefault().id)
                                put("metricId", metric.optLong("id"))
                                put("metricUid", metric.optString("uid"))
                                put("valueText", item.text)
                                put("note", "🔔 " + fmt.format(Date(occurrence)))
                                put("isSummary", false)
                                put("isReset", false)
                                put("isBackfill", false)
                                put("inRoomOnly", false)
                            }
                        }
                        // Notify unless the firing was already ANSWERED —
                        // waking a laptop must not replay nudges the user
                        // handled on the phone hours ago. Unanswered ones
                        // still nudge (both devices notifying is chosen).
                        if (existing == null || existing.isNull("valueInt")) {
                            notify(item.text, "${metric.optString("name")} · ${fmt.format(Date(occurrence))}")
                        }
                        fired++
                        if (sched.spec is AlarmSpec.Once) {
                            disarm += index to schedIndex
                            break
                        }
                    }
                    }
                }
                if (disarm.isNotEmpty()) {
                    // Patch armed flags in the RAW config — re-serialising
                    // the specs rewrote "3 weeks" as "21 days".
                    com.eumeter.ui.time.configWithReminderSchedulesDisarmed(config, disarm)?.let { next ->
                        store.editRow(T.METRICS, metric.optString("uid")) {
                            put("config", next)
                        }
                    }
                }
            }
        return fired
    }

    /** The system's own notification — native chrome, native sound rules.
     *  Quietly a no-op where notify-send isn't installed; the entry is
     *  recorded either way, and the phone notified regardless. */
    private fun notify(title: String, body: String) {
        runCatching {
            ProcessBuilder(
                "notify-send", "--app-name=eumeter",
                "--icon=appointment-soon", title, body,
            )
                .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                .redirectError(ProcessBuilder.Redirect.DISCARD)
                .start()
        }
    }
}
