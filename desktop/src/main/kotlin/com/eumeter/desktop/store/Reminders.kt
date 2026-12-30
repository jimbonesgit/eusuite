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
class ReminderTicker(
    private val store: DesktopStore,
    /** How a nudge reaches the person: (title, body, icon). The system's
     *  own notifications in the app; tests pass a recorder, so a test run
     *  never pops notifications on the machine it runs on. */
    private val notifier: (String, String, String) -> Unit = ::systemNotify,
    /** A reminder is about to notify: (metric id, firing uid) — its panels'
     *  dot (DesktopNotifs). */
    private val onShown: (Long, String) -> Unit = DesktopNotifs::fired,
    /** An alarm is about to notify: (metric id, the ring's instant). Its
     *  note is taken down again once the ring is dealt with elsewhere. */
    private val onAlarmShown: (Long, Long) -> Unit = DesktopNotifs::alarmFired,
) {

    private companion object {
        /** An alarm ring older than this at tick time is not announced. */
        const val ALARM_STALE_MS = 10 * 60_000L
        /** The phone stamps a ring's entry with the moment it fired, which
         *  can sit a little either side of the scheduled instant. */
        const val RING_SLACK_MS = 60_000L
        /** A reminder moment further behind the tick than this was MISSED
         *  here (the laptop slept, eumeter was closed) — see [waiting]. */
        const val LATE_MS = 2 * 60_000L
        /** How long a missed moment waits for the phone's word on it. */
        const val SETTLE_MS = 3 * 60_000L
    }

    /**
     * MISSED MOMENTS WAIT FOR THE SYNC (Jim, 2026-11-30: "marking a notif
     * reminder done on mobile, never seemed to sync back to desktop").
     * A moment this computer slept through was, as a rule, handled on the
     * phone: fired, answered, the one-off taken out of the set. Writing it
     * here at once — before the phone's rows have come in — wrote a fresh
     * unanswered firing and the stale set with NEWER stamps than the
     * phone's answer, so the merge (newest wins) undid the Done on both
     * devices. And it replayed a nudge already dealt with. So a late moment
     * with no firing here yet waits [SETTLE_MS] (the wake's sync), then is
     * looked at again: handled elsewhere by then, nothing is written; still
     * unknown, it fires as before. (metric uid, moment) → when to look.
     */
    private val waiting = LinkedHashMap<Pair<String, Long>, Long>()

    private val fmt = SimpleDateFormat("HH:mm", Locale.US)

    /** Fires everything due in (from, to]. Returns how many items fired. */
    fun tick(from: Long, to: Long): Int {
        var fired = 0
        fun reminders() = store.rows(T.METRICS).filter { it.isLive && it.optString("inputType") == "REMINDER" }
        // The missed moments whose wait is over: looked at again, alone —
        // each against the row as it is NOW (the sync may have moved it).
        val due = synchronized(waiting) {
            waiting.filterValues { it <= to }.keys.toList().also { it.forEach(waiting::remove) }
        }
        for ((metricUid, at) in due) {
            val metric = reminders().firstOrNull { it.optString("uid") == metricUid } ?: continue
            fired += fireMetric(metric, at - 1, at, to, deferLate = false)
        }
        reminders().forEach { metric ->
            fired += fireMetric(metric, from, to, to, deferLate = true)
            // MISSED BEFORE THIS WINDOW (eumeter closed through it): an armed
            // dated one-off still to fire, within a day — waits like any late one.
            val config = metric.optString("config").ifBlank { null }
            val items = parseReminders(config)
            com.eumeter.ui.time.missedReminderFirings(items, to).forEach { (i, _, at) ->
                if (at > from) return@forEach
                val uid = SyncStamp.reminderFireUid(metric.optString("uid"), at, items[i].text)
                if (store.row(T.ENTRIES, uid) != null) return@forEach
                synchronized(waiting) { waiting.putIfAbsent(metric.optString("uid") to at, to + SETTLE_MS) }
            }
        }
        return fired
    }

    /** One metric's moments in (from, to]; [now] is the tick's time. */
    private fun fireMetric(metric: JSONObject, from: Long, to: Long, now: Long, deferLate: Boolean): Int {
        var fired = 0
        run {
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
                        // Slept through, and nothing here about it yet: wait
                        // for the phone's word before writing anything.
                        if (deferLate && existing == null && now - occurrence > LATE_MS) {
                            synchronized(waiting) { waiting.putIfAbsent(metric.optString("uid") to occurrence, now + SETTLE_MS) }
                            if (sched.spec is AlarmSpec.Once) break
                            continue
                        }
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
                            onShown(metric.optLong("id"), fireUid)
                            notify(item.wordsAt(occurrence), "${metric.optString("name")} · ${fmt.format(Date(occurrence))}")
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
                        // ONCE IT HAS PASSED, THE PANEL GOES — when asked for:
                        // a single reminder that just fired with nothing left
                        // to come is archived and taken off the grid; its
                        // firing stays in the record (Jim, 2026-10-01).
                        if (com.eumeter.ui.time.reminderClearsWhenPassed(next) &&
                            com.eumeter.ui.time.reminderMode(next) == "single" &&
                            com.eumeter.ui.time.nextReminderAt(parseReminders(next), now) == null
                        ) {
                            Ops.removePanelsOf(store, metric.optString("uid"))
                            Ops.setMetricArchived(store, metric, true)
                        }
                    }
                }
            }
        return fired
    }

    /**
     * The reminders whose notification here is DONE WITH ELSEWHERE: of the
     * ones showing ([shown]: metric id → its firing's uid), those whose
     * firing is answered (here, or on the phone and synced in), deleted, or
     * whose reminder was marked done. Their notification is withdrawn and
     * their dot goes — before, the dot followed the record but the
     * notification itself stayed in the system's list, as though the
     * phone's Done had never arrived.
     */
    fun answeredElsewhere(shown: Map<Long, String>): List<Long> = shown.mapNotNull { (metricId, fireUid) ->
        val row = store.row(T.ENTRIES, fireUid) ?: return@mapNotNull null
        val metric = store.rows(T.METRICS).firstOrNull { it.optLong("id") == metricId }
        val doneThere = metric != null &&
            fireUid in com.eumeter.ui.time.doneReminderEntryUids(metric.optString("config").ifBlank { null })
        metricId.takeIf { !row.isLive || !row.isNull("valueInt") || doneThere }
    }

    /**
     * ALARMS ON THE DESKTOP ARE A NOTE, NOT A RING (Jim, 2026-09-24:
     * "phone rings, desktop just a notif if you happen to be using it").
     * One native notification per alarm whose ring fell in (from, to] —
     * and NOTHING WRITTEN: the phone owns the ring entry and its response
     * latency; a desktop row would duplicate it or record a response
     * nobody gave. A ring more than [ALARM_STALE_MS] old is skipped, so
     * waking a laptop never replays the morning's alarms, and several
     * rings of one alarm inside a long window collapse to the latest.
     * Main record only, like reminders.
     */
    fun tickAlarms(from: Long, to: Long): Int {
        var fired = 0
        com.eumeter.ui.time.DayStart.set(RecordSettings.dayChangeTime(store))
        com.eumeter.ui.time.DayStart.setWeekStart(RecordSettings.weekStartDay(store))
        store.rows(T.METRICS)
            .filter { it.isLive && !it.optBoolean("isArchived") && it.optString("inputType") == "ALARM" }
            .forEach { metric ->
                val config = metric.optString("config").ifBlank { null }
                if (!com.eumeter.ui.time.alarmsOn(config)) return@forEach
                val latest = com.eumeter.ui.time.parseAlarmSpecs(config).mapNotNull { spec ->
                    var cursor = from
                    var last: Long? = null
                    var walked = 0
                    while (walked++ < 64) {
                        val at = spec.nextAt(cursor) ?: break
                        if (at > to) break
                        last = at
                        cursor = at
                    }
                    last
                }.maxOrNull() ?: return@forEach
                if (to - latest > ALARM_STALE_MS) return@forEach
                val name = metric.optString("name")
                val title = com.eumeter.ui.time.alarmMessage(config) ?: name.ifBlank { "Alarm" }
                // Turned off on the phone already, and that is here: nothing to say.
                if (!ringSettled(metric, latest)) {
                    onAlarmShown(metric.optLong("id"), latest)
                    notify(title, "Alarm · ${fmt.format(Date(latest))}", icon = "alarm-clock")
                    fired++
                }
                // A ONE-OFF STANDS DOWN ONCE IT HAS RUNG — the phone's rule
                // (AlarmEngine.onFired), now kept here too. Without it a
                // desktop that never heard back from the phone showed the
                // same "one-off" every day, and its panel stayed lit: "one
                // off alarms should reset after ringing, right now they
                // stay armed so it acts more like a daily repeat" (Jim,
                // 2026-10-09). The switch, not the time: a tap arms it
                // again for the next time the clock reads it.
                val specs = com.eumeter.ui.time.parseAlarmSpecs(config)
                if (specs.isNotEmpty() && specs.all { it is AlarmSpec.Once }) {
                    // The switch alone, on the config AS IT STANDS when written: the
                    // copy read at the top of this pass could be older than an edit
                    // that came in since (a sync), and writing it back undid that edit.
                    store.editRow(T.METRICS, metric.optString("uid")) {
                        val cfg = runCatching { JSONObject(optString("config").ifBlank { "{}" }) }.getOrElse { JSONObject() }
                        cfg.put("alarmsOn", false)
                        put("config", cfg.toString())
                    }
                }
            }
        return fired
    }

    /** The phone's word on the ring at [ringAt] is in the record: its one
     *  entry (off, missed, did not ring), written when the ring ended. */
    private fun ringSettled(metric: JSONObject, ringAt: Long): Boolean =
        store.entriesOf(metric.optString("uid")).any {
            !it.optBoolean("isReset") && !it.optBoolean("isSummary") && it.optLong("timestamp") >= ringAt - RING_SLACK_MS
        }

    /**
     * The alarms whose note here is DONE WITH ELSEWHERE: of the ones showing
     * ([shown]: metric id → the ring's instant), those whose ring the phone
     * has since written down (turned off, or written off as missed) and
     * synced in, and those whose alarm is gone, archived or switched off.
     * Before, an alarm's note stayed up on the desktop however long ago it
     * was cleared on the phone: only reminders were looked at (Jim,
     * 2026-12-09).
     */
    fun alarmsAnsweredElsewhere(shown: Map<Long, Long>): List<Long> = shown.mapNotNull { (metricId, ringAt) ->
        val metric = store.rows(T.METRICS).firstOrNull { it.optLong("id") == metricId }
        val gone = metric == null || !metric.isLive || metric.optBoolean("isArchived") || metric.optString("inputType") != "ALARM"
        metricId.takeIf { gone || ringSettled(metric!!, ringAt) }
    }

    /** The system's own notification — native chrome, native sound rules.
     *  Quietly a no-op where nothing can post one; the entry is
     *  recorded either way, and the phone notified regardless. */
    private fun notify(title: String, body: String, icon: String = "appointment-soon") =
        notifier(title, body, icon)
}

/** Through DesktopNotifs: named eumeter, dismissals heard where possible. */
private fun systemNotify(title: String, body: String, icon: String) = DesktopNotifs.post(title, body, icon)
