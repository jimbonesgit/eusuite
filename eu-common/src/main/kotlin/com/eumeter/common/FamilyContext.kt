package com.eumeter.common

import org.json.JSONObject

/**
 * A ROOM'S HOUSE RULES (docs/INTEGRATION.md §3.5): what the person asked
 * the family to do while a session of the room runs. Every rule is OFF in a
 * new room — a room is first of all a separate place (Jim, 2026-11-18:
 * "always opt-in, not automatic"). Kept in the room's own config under
 * "houseRules", so it syncs with the room's row: a shared room's rules reach
 * every participant, and each participant's own apps follow them on their
 * own device.
 */
data class HouseRules(
    /**
     * Notifications reach the person ONLY through eumeter's bell while the
     * rules are in force: eumessages takes each one down as it comes, keeps it
     * in the bell, and keeps the phone quiet (Jim, 2026-11-18: the second
     * of the two axes — "do the notifs show to the user other than this").
     * Keeping notifications in the bell at all is not a room's business: it
     * is eumessages' own setting, across eumeter.
     */
    val onlyInBell: Boolean = false,
    /** eumeter's own: a session of this room shows what the phone did during it (phone use, messages arrived). Never told to the family. */
    val sessionWindow: Boolean = false,
    /**
     * HIDE THE CLOCK (Jim, 2026-11-22: "make it possible to use in limited
     * way without knowledge of time"): while the rules are in force the
     * family's own surfaces show no time of day (docs/ROUTINES.md §11.4).
     * Told to the family, so euhome's own notifications follow.
     */
    val hideClock: Boolean = false,
    /**
     * eumeter's own: the routine this room CALLS when its session starts /
     * ends (docs/ROUTINES.md §11.3) — a routine's uid from the general
     * record, run on a device that has it. Never told to the family.
     */
    val startRoutine: String? = null,
    val endRoutine: String? = null,
    /**
     * WITH [hideClock], ALSO OUTSIDE THE FAMILY'S OWN SURFACES (Jim,
     * 2026-11-22, his answer 15): euhome covers the status bar's clock in
     * other apps, and the lock screen's where it can find it. Acted on only
     * on a phone that has euhome with its "Hide the clock" access on; means
     * nothing without [hideClock].
     */
    val hideClockOutside: Boolean = false,
) {
    /** Anything the family apps are asked to do (sessionWindow and the routines are eumeter's own). */
    val asksFamily: Boolean get() = onlyInBell || hideClock

    /** Nothing is set at all. */
    val none: Boolean get() = !asksFamily && !sessionWindow && startRoutine == null && endRoutine == null

    fun toJson(withOwn: Boolean = true): JSONObject = JSONObject().apply {
        if (onlyInBell) put("onlyInBell", true)
        if (hideClock) put("hideClock", true)
        if (hideClock && hideClockOutside) put("hideClockOutside", true)
        if (withOwn && sessionWindow) put("sessionWindow", true)
        if (withOwn) startRoutine?.let { put("startRoutine", it) }
        if (withOwn) endRoutine?.let { put("endRoutine", it) }
    }

    companion object {
        val NONE = HouseRules()

        fun parse(o: JSONObject?): HouseRules {
            o ?: return NONE
            // rooms set earlier on 2026-11-18 held messages/everything and/or went quiet: all of that is "only in the bell" now
            val legacy = o.optString("hold").let { it == "messages" || it == "all" } || o.optBoolean("holdMessages") || o.optBoolean("quiet")
            return HouseRules(
                o.optBoolean("onlyInBell") || legacy, o.optBoolean("sessionWindow"), o.optBoolean("hideClock"),
                o.optString("startRoutine").takeIf { it.isNotBlank() }, o.optString("endRoutine").takeIf { it.isNotBlank() },
                o.optBoolean("hideClock") && o.optBoolean("hideClockOutside"),
            )
        }

        /** The rules in a room's config JSON (none when absent or unreadable). */
        fun of(roomConfig: String?): HouseRules = runCatching {
            parse(JSONObject(roomConfig ?: "{}").optJSONObject(FamilyContext.RULES_KEY))
        }.getOrDefault(NONE)

        /** The rules this build knows by name: [into] rewrites these and keeps any other (a later build's rule). */
        private val KNOWN = listOf("onlyInBell", "hideClock", "hideClockOutside", "sessionWindow", "startRoutine", "endRoutine", "hold", "holdMessages", "quiet")

        /**
         * [roomConfig] with [rules] set (other keys untouched; no key at all
         * when nothing is on). A rule this build does not know, written by a
         * later one, is kept as it stands.
         */
        fun into(roomConfig: String?, rules: HouseRules): String {
            val o = runCatching { JSONObject(roomConfig ?: "{}") }.getOrDefault(JSONObject())
            val next = rules.toJson()
            o.optJSONObject(FamilyContext.RULES_KEY)?.let { old ->
                for (k in old.keys()) if (k !in KNOWN && !next.has(k)) next.put(k, old.get(k))
            }
            if (next.length() == 0) o.remove(FamilyContext.RULES_KEY) else o.put(FamilyContext.RULES_KEY, next)
            return o.toString()
        }
    }
}

/**
 * WHERE THE PERSON IS IN EUMETER, told to the family (docs/INTEGRATION.md
 * §3.5): which room they are in, whether a session runs, and that room's
 * house rules with whether they are IN FORCE now. Nothing else about the
 * room ever leaves eumeter: no content, no entries, no members.
 *
 * The rules are in force while the room's session runs (Jim, 2026-11-18:
 * "hold until session ends") — or, for a room that does not use sessions,
 * while the person is in it. [since] is when they came into force, so a
 * follower can show "since the session started".
 *
 * eumeter announces it (a broadcast guarded by FAMILY_SEAM on the phone; the
 * `context` op and $XDG_RUNTIME_DIR/eu/context.json on a computer) and
 * answers `context` for an app that started late. Each follower acts only
 * behind its own "Follow eumeter's rooms" switch, on its own device.
 */
data class FamilyContext(
    /** The room being looked at, or holding a session; null = general, no room. */
    val roomUid: String? = null,
    val roomName: String? = null,
    /** A session of that room is running. */
    val inSession: Boolean = false,
    /** The room's rules are in force now. */
    val rulesOn: Boolean = false,
    /** When they came into force (the session's start), ms; 0 = not in force. */
    val since: Long = 0L,
    val rules: HouseRules = HouseRules.NONE,
    /**
     * The clock is hidden for a reason that is not the room's rule: a
     * routine's "Hide the clock" step is running (docs/ROUTINES.md §11.4).
     * Room or no room.
     */
    val hideClock: Boolean = false,
    /**
     * The clock is to be covered OUTSIDE the family's own surfaces too, right
     * now, whatever asked (a room's rule or a routine's step marked "and in
     * other apps"): euhome's cover (docs/ROUTINES.md §11.4). Only ever true
     * while [hideClockNow] is.
     */
    val hideClockOutside: Boolean = false,
    /**
     * When that cover ends by itself, ms (a routine's step); 0 = no set end
     * (a room's session). euhome lifts its cover at this instant even if
     * eumeter is not running to say so.
     */
    val hideClockOutsideUntil: Long = 0L,
) {
    val inRoom: Boolean get() = roomUid != null
    /** Notifications only in the bell, right now. */
    val onlyInBellNow: Boolean get() = rulesOn && rules.onlyInBell
    /** No time of day on the family's own surfaces, right now: the room's rule in force, or a routine's step. */
    val hideClockNow: Boolean get() = hideClock || (rulesOn && rules.hideClock)
    /** The clock covered in other apps too, right now. */
    val hideClockOutsideNow: Boolean get() = hideClockNow && hideClockOutside

    fun toJson(): JSONObject = JSONObject().apply {
        put("version", 2)
        roomUid?.let { put("roomUid", it) }
        roomName?.let { put("roomName", it) }
        put("inSession", inSession)
        put("rulesOn", rulesOn)
        if (since > 0) put("since", since)
        put("rules", rules.toJson(withOwn = false))
        if (hideClock) put("hideClock", true)
        if (hideClockOutsideNow) {
            put("hideClockOutside", true)
            if (hideClockOutsideUntil > 0) put("hideClockOutsideUntil", hideClockOutsideUntil)
        }
        // version 1's words, for a follower built before version 2
        put("holdMessages", onlyInBellNow)
        put("quiet", onlyInBellNow)
    }

    companion object {
        const val ACTION = "com.eumeter.family.CONTEXT"
        const val EXTRA_JSON = "context"
        const val RULES_KEY = "houseRules"

        val NONE = FamilyContext()

        fun parse(text: String?): FamilyContext = runCatching {
            val o = JSONObject(text ?: return NONE)
            val uid = o.optString("roomUid").takeIf { it.isNotBlank() }
            if (o.has("rules")) FamilyContext(
                uid, o.optString("roomName").takeIf { it.isNotBlank() }, o.optBoolean("inSession"),
                o.optBoolean("rulesOn"), o.optLong("since", 0L),
                // the family is never told eumeter's own rules, and never keeps them from another's word
                HouseRules.parse(o.optJSONObject("rules")).copy(sessionWindow = false, startRoutine = null, endRoutine = null),
                o.optBoolean("hideClock"),
                o.optBoolean("hideClockOutside"), o.optLong("hideClockOutsideUntil", 0L),
            ) else FamilyContext(
                // version 1: in force while in the room
                uid, o.optString("roomName").takeIf { it.isNotBlank() }, o.optBoolean("inSession"),
                rulesOn = uid != null,
                rules = HouseRules(onlyInBell = o.optBoolean("holdMessages") || o.optBoolean("quiet")),
            )
        }.getOrDefault(NONE)
    }
}
