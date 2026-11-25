package com.eumeter.euclock.core

import com.eumeter.common.FamilyClock
import org.json.JSONArray
import org.json.JSONObject

/**
 * EUTIME'S OWN TIMERS, KEPT (docs/EUTIME.md §8 point 4) — only where
 * eumeter isn't: a timer is a thing on the grid (name, length, sound), started
 * again and again. Each start is a countdown of the own engine (OwnBook's
 * timers, rung by OwnEngine, unchanged); [runId] says which one is this
 * timer's while it runs. With eumeter, every timer is one of its TIMER
 * metrics instead, and these are handed over ([handOver]).
 *
 * Pure: the shelf in, the shelf out; the hosts (phone Ringing, desktop
 * DeskClocks) keep it in `own-timers.json`.
 */
data class TimerDef(val id: String, val name: String, val secs: Long, val sound: String = "", val runId: String? = null) {
    fun toJson(): JSONObject = JSONObject().put("id", id).put("name", name).put("secs", secs).apply {
        if (sound.isNotBlank()) put("sound", sound)
        runId?.let { put("run", it) }
    }

    companion object {
        fun from(o: JSONObject): TimerDef? {
            val id = o.optString("id").ifBlank { return null }
            val secs = o.optLong("secs").takeIf { it > 0 } ?: return null
            return TimerDef(id, o.optString("name"), secs, o.optString("sound", ""), o.optString("run", "").ifBlank { null })
        }
    }
}

object TimerShelf {
    const val FILE = "own-timers.json"

    fun parse(text: String?): List<TimerDef> = runCatching {
        val a = JSONArray(text ?: return emptyList())
        (0 until a.length()).mapNotNull { a.optJSONObject(it)?.let(TimerDef::from) }
    }.getOrDefault(emptyList())

    fun write(defs: List<TimerDef>): String = JSONArray().apply { defs.forEach { put(it.toJson()) } }.toString()

    /**
     * The shelf as the screens see it, beside the own engine's countdowns: each
     * kept timer an idle or running TIMER item (its run is the engine's, when
     * [runId] still runs there); a countdown that belongs to no kept timer is
     * a one-off ("Start once"), listed as quick.
     */
    fun listing(defs: List<TimerDef>, own: OwnBook, now: Long): List<FamilyClock.Item> {
        val ringing = own.rings.filter { it.snoozedUntil == null }.map { it.id }.toSet()
        val taken = HashSet<String>()
        val kept = defs.map { d ->
            val t = d.runId?.let { own.timer(it) }
            t?.let { taken += it.id }
            FamilyClock.Item(uid = d.id, kind = FamilyClock.Kind.TIMER, name = d.name, armed = true, next = t?.run?.dueAt,
                rings = listOfNotNull(t?.run?.dueAt?.takeIf { it <= now + 86_400_000L }), timerSecs = d.secs, run = t?.run,
                ringing = t != null && (t.id in ringing || t.run.finishedAt != null), sound = d.sound).linked(t?.tie)
        }
        val onceOff = own.timers.filter { it.id !in taken }.map { t ->
            FamilyClock.Item(uid = t.id, kind = FamilyClock.Kind.TIMER, name = t.name, armed = true, next = t.run.dueAt,
                rings = listOfNotNull(t.run.dueAt?.takeIf { it <= now + 86_400_000L }), timerSecs = (t.run.targetMs ?: 0L) / 1000L,
                run = t.run, quick = true, ringing = t.id in ringing || t.run.finishedAt != null, sound = t.sound).linked(t.tie)
        }
        return kept + onceOff
    }

    /** The item saying where its run is recorded (an own countdown's link is its run's: [OwnTimer.tie]). */
    private fun FamilyClock.Item.linked(tie: Tie?): FamilyClock.Item =
        if (tie == null) this else copy(link = tie.metricUid, linkName = tie.metricName, linkUnit = tie.unit)

    /** [defs] with [e] made or changed (a create gets [newId]); the timer's length, name and sound. */
    fun edited(defs: List<TimerDef>, e: FamilyClock.Edit, newId: () -> String): Pair<List<TimerDef>, String> {
        val old = e.uid?.let { u -> defs.firstOrNull { it.id == u } }
        val d = (old ?: TimerDef(newId(), "", 300L)).let { d ->
            d.copy(name = e.name?.trim() ?: d.name, secs = e.timerSecs?.takeIf { it > 0 } ?: d.secs, sound = e.sound ?: d.sound)
        }
        return (if (old != null) defs.map { if (it.id == d.id) d else it } else defs + d) to d.id
    }

    /** What a kept timer's run is, in the own engine (null when it isn't running). */
    fun runOf(defs: List<TimerDef>, uid: String?): String? = defs.firstOrNull { it.id == uid }?.runId

    /** The edit that makes [d] one of eumeter's TIMER metrics at the hand-over. */
    fun handOver(d: TimerDef): FamilyClock.Edit =
        FamilyClock.Edit(kind = FamilyClock.Kind.TIMER, name = d.name.ifBlank { null }, timerSecs = d.secs, sound = d.sound.ifBlank { null })
}

/**
 * THE LENGTHS OFFERED FOR A ONE-TAP TIMER until the person changes the list
 * (seconds; the phone's and the desktop's settings both start from this).
 * 30 min and 2 h were missing (Jim, 2026-11-23: "no 30m quick timer
 * option? Or multi hours?"); any other length is typed ("Other…").
 */
object TimerPresets {
    val DEFAULT = listOf(1L, 3, 5, 10, 15, 25, 30, 45, 60, 120).map { it * 60 }
    /** What was added on 2026-11-23. */
    val ADDED = listOf(30 * 60L, 120 * 60L)
    /** The settings key that says a list kept before then has been given them, once. */
    const val TOPPED_UP = "presets30m2h"
    /** A list the person had changed before [ADDED] were offered, with them put in at their places. */
    fun topUp(kept: List<Long>): List<Long> = if (kept.containsAll(ADDED)) kept else (kept + ADDED).distinct().sorted()
}
