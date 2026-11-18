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
    /** What eumessages keeps back while the rules are in force. */
    val hold: Hold = Hold.NONE,
    /** When they stop: true = what was held is brought to the person; false = it stays in the tray until looked at. */
    val bringAtEnd: Boolean = true,
    /** euhome turns do-not-disturb on. */
    val quiet: Boolean = false,
    /** eumeter's own: a session of this room shows what the phone did during it (phone use, messages arrived). Never told to the family. */
    val sessionWindow: Boolean = false,
) {
    enum class Hold { NONE, MESSAGES, ALL }

    /** Anything the family apps are asked to do (sessionWindow is eumeter's own). */
    val asksFamily: Boolean get() = hold != Hold.NONE || quiet

    fun toJson(withOwn: Boolean = true): JSONObject = JSONObject().apply {
        if (hold != Hold.NONE) put("hold", hold.name.lowercase())
        if (!bringAtEnd) put("bringAtEnd", false)
        if (quiet) put("quiet", true)
        if (withOwn && sessionWindow) put("sessionWindow", true)
    }

    companion object {
        val NONE = HouseRules()

        fun parse(o: JSONObject?): HouseRules {
            o ?: return NONE
            val hold = when (o.optString("hold").lowercase()) {
                "messages" -> Hold.MESSAGES
                "all" -> Hold.ALL
                // rooms set before 2026-11-18 had one switch for messages
                else -> if (o.optBoolean("holdMessages")) Hold.MESSAGES else Hold.NONE
            }
            return HouseRules(hold, o.optBoolean("bringAtEnd", true), o.optBoolean("quiet"), o.optBoolean("sessionWindow"))
        }

        /** The rules in a room's config JSON (none when absent or unreadable). */
        fun of(roomConfig: String?): HouseRules = runCatching {
            parse(JSONObject(roomConfig ?: "{}").optJSONObject(FamilyContext.RULES_KEY))
        }.getOrDefault(NONE)

        /** [roomConfig] with [rules] set (other keys untouched; no key at all when nothing is on). */
        fun into(roomConfig: String?, rules: HouseRules): String {
            val o = runCatching { JSONObject(roomConfig ?: "{}") }.getOrDefault(JSONObject())
            if (!rules.asksFamily && !rules.sessionWindow) o.remove(FamilyContext.RULES_KEY)
            else o.put(FamilyContext.RULES_KEY, rules.toJson())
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
) {
    val inRoom: Boolean get() = roomUid != null
    /** What eumessages holds right now. */
    val holding: HouseRules.Hold get() = if (rulesOn) rules.hold else HouseRules.Hold.NONE
    /** euhome keeps do-not-disturb on right now. */
    val quietNow: Boolean get() = rulesOn && rules.quiet

    fun toJson(): JSONObject = JSONObject().apply {
        put("version", 2)
        roomUid?.let { put("roomUid", it) }
        roomName?.let { put("roomName", it) }
        put("inSession", inSession)
        put("rulesOn", rulesOn)
        if (since > 0) put("since", since)
        put("rules", rules.toJson(withOwn = false))
        // version 1's words, for a follower built before version 2
        put("holdMessages", holding != HouseRules.Hold.NONE)
        put("quiet", quietNow)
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
                o.optBoolean("rulesOn"), o.optLong("since", 0L), HouseRules.parse(o.optJSONObject("rules")),
            ) else FamilyContext(
                // version 1: in force while in the room
                uid, o.optString("roomName").takeIf { it.isNotBlank() }, o.optBoolean("inSession"),
                rulesOn = uid != null,
                rules = HouseRules(if (o.optBoolean("holdMessages")) HouseRules.Hold.MESSAGES else HouseRules.Hold.NONE, quiet = o.optBoolean("quiet")),
            )
        }.getOrDefault(NONE)
    }
}
