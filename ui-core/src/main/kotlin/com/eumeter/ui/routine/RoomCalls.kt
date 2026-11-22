package com.eumeter.ui.routine

import com.eumeter.common.HouseRules
import org.json.JSONObject

/**
 * A ROOM CALLS A ROUTINE (docs/ROUTINES.md §11.3; Jim, 2026-11-22:
 * "routines once defined can be called by anything, a room starting a
 * session"). The room names the routine in its own house rules
 * (HouseRules.startRoutines / endRoutines: any number); each is an ordinary one
 * of the general record and runs as it always does, so what it records
 * goes to the general record and nothing of the room goes with it.
 *
 * This is the pure half: given the sessions this device FOLLOWED at the
 * last look and the ones it follows now, which calls are owed. Each app's
 * engine keeps the last look and runs the calls.
 *
 *  - A session that appears, started no longer than [lateMs] ago, calls its
 *    room's start routine once. One joined hours later calls nothing: its
 *    start is long past.
 *  - A session followed at the last look and gone now has ended (or was
 *    left): its room's end routine is called, at the moment it was noticed.
 *  - The first look after the app starts ([firstLook]) owes nothing for
 *    what ended while it was not looking (nobody knows when), and still
 *    knows, from the look it kept, which starts it has already called.
 */
object RoomCalls {
    /** A running session this device follows. */
    data class Live(val sessionUid: String, val roomUid: String, val startedAt: Long)

    data class Call(val routineUid: String, val roomUid: String, val sessionUid: String, val start: Boolean, val at: Long) {
        val slot: String get() = Routines.roomSlotLabel(roomUid, sessionUid, start)
    }

    fun calls(
        before: Map<String, Live>,
        firstLook: Boolean,
        now: Collection<Live>,
        rulesOf: (roomUid: String) -> HouseRules,
        at: Long,
        lateMs: Long,
    ): List<Call> {
        val out = ArrayList<Call>()
        val seen = before
        val live = now.associateBy { it.sessionUid }
        for (s in now.sortedBy { it.startedAt }) {
            if (s.sessionUid in seen) continue
            if (at - s.startedAt > lateMs) continue
            // every routine the room's start calls, in the room's order: each once per session (its own derived rows)
            rulesOf(s.roomUid).startRoutines.forEach { out += Call(it, s.roomUid, s.sessionUid, start = true, at = maxOf(s.startedAt, at - lateMs)) }
        }
        if (!firstLook) for (s in seen.values.sortedBy { it.startedAt }) {
            if (s.sessionUid in live) continue
            rulesOf(s.roomUid).endRoutines.forEach { out += Call(it, s.roomUid, s.sessionUid, start = false, at = at) }
        }
        return out
    }

    /** The look to keep for next time. */
    fun remember(now: Collection<Live>): Map<String, Live> = now.associateBy { it.sessionUid }

    fun encode(look: Map<String, Live>): String = JSONObject().also { o ->
        look.values.forEach { o.put(it.sessionUid, JSONObject().put("room", it.roomUid).put("startedAt", it.startedAt)) }
    }.toString()

    fun decode(text: String?): Map<String, Live> = runCatching {
        val o = JSONObject(text ?: return emptyMap())
        val out = LinkedHashMap<String, Live>()
        for (k in o.keys()) o.optJSONObject(k)?.let { out[k] = Live(k, it.optString("room"), it.optLong("startedAt")) }
        out
    }.getOrDefault(emptyMap())
}
