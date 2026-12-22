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
 *
 * [here]: KEPT HERE BESIDE EUMETER TOO (Jim, 2026-11-26: "I add a timer to
 * the grid but as soon as I reset it's gone"). A length started with one tap
 * (the row of lengths, the sheet's Start) is a timer ON THE GRID from then
 * on: when it ends, rings out or is reset it goes back to rest showing its
 * length, ready to start again, until the person deletes it. It stays
 * eutime's own (eumeter there or not), so a tap makes nothing in the
 * person's record (§11: a "Quick timer" metric was "the same offence"); it is
 * never handed over.
 */
data class TimerDef(val id: String, val name: String, val secs: Long, val sound: String = "", val runId: String? = null, val here: Boolean = false) {
    fun toJson(): JSONObject = JSONObject().put("id", id).put("name", name).put("secs", secs).apply {
        if (sound.isNotBlank()) put("sound", sound)
        runId?.let { put("run", it) }
        if (here) put("here", true)
    }

    companion object {
        fun from(o: JSONObject): TimerDef? {
            val id = o.optString("id").ifBlank { return null }
            val secs = o.optLong("secs").takeIf { it > 0 } ?: return null
            return TimerDef(id, o.optString("name"), secs, o.optString("sound", ""), o.optString("run", "").ifBlank { null }, o.optBoolean("here", false))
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
     * a one-off (started from outside the page: the system's "set a timer"),
     * listed as quick.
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

    /**
     * WHAT GOES TO EUMETER WHEN IT ARRIVES: a kept timer made while eumeter
     * wasn't there, and not running now ([running] says whether its run is
     * still in the own engine). One kept [TimerDef.here] never goes: it is
     * eutime's own by design.
     */
    fun toHandOver(defs: List<TimerDef>, running: (String) -> Boolean): List<TimerDef> =
        defs.filter { !it.here && (it.runId == null || !running(it.runId)) }

    /**
     * A LENGTH STARTED WITH ONE TAP, KEPT ON THE GRID: a new [TimerDef.here]
     * timer of [secs] (named [name], or by its length when blank), already
     * on its run [runId] when it is a running one-off being kept.
     */
    fun keptHere(defs: List<TimerDef>, secs: Long, name: String?, id: String, runId: String? = null, sound: String = ""): List<TimerDef> =
        defs + TimerDef(id, name?.trim().orEmpty(), secs, sound, runId, here = true)

    /**
     * THE TIMER ON THE GRID A ONE-TAP LENGTH STARTS, before any new one is
     * made: one at rest (no run) counting down [secs], named [name] (or both
     * unnamed). Tapping "5 min" again starts the 5-min tile that is there,
     * so the grid holds what the person built, never one more tile a tap.
     * Null: none is at rest (all running, or none of that length) — a new
     * one is kept.
     */
    fun resting(timers: List<FamilyClock.Item>, secs: Long, name: String?): FamilyClock.Item? {
        val n = name?.trim().orEmpty()
        return timers.firstOrNull { it.kind == FamilyClock.Kind.TIMER && it.run == null && !it.stopwatch && !it.quick && it.timerSecs == secs && it.name.trim() == n }
    }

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
    val DEFAULT = listOf(1L, 3, 5, 10, 15, 20, 25, 30, 45, 60, 120).map { it * 60 }
    /** What was added on 2026-11-23. */
    val ADDED = listOf(30 * 60L, 120 * 60L)
    /** The settings key that says a list kept before then has been given them, once. */
    const val TOPPED_UP = "presets30m2h"
    /** A list the person had changed before [ADDED] were offered, with them put in at their places. */
    fun topUp(kept: List<Long>, added: List<Long> = ADDED): List<Long> = if (kept.containsAll(added)) kept else (kept + added).distinct().sorted()
    /** What was added on 2026-12-22 (Jim: "had 15 and 25 but no 20"). */
    val ADDED_20 = listOf(20 * 60L)
    /** The settings key that says a kept list has been given [ADDED_20], once. */
    const val TOPPED_UP_20 = "presets20m"
}
