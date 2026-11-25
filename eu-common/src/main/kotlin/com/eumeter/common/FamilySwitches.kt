package com.eumeter.common

import org.json.JSONArray
import org.json.JSONObject

/**
 * AN APP'S OWN SWITCHES, SEEN AND TURNED FROM EUMETER'S "WHAT IS RECORDED"
 * (docs/TRACKED.md; Jim, 2026-11-23: one "what's being tracked manager that
 * shows and has switches for all the data across apps").
 *
 * The switch stays where it always was, in the app that owns it, in that
 * app's own settings and storage. This is only a second hand on the same
 * switch: turning it here is the person turning it (the switch flipped IS
 * the consent; no second opt-in anywhere).
 *
 * Two ops over the family door (phone: methods on `com.eumeter.<app>.family`;
 * desktop: ops on the app's family socket):
 *
 *  - [OP_LIST] → every switch the app lets eumeter see, as [encode]s:
 *    `[{"id":"use","on":false}, …]`. An app that doesn't know the op is
 *    absent, as always, and eumeter then shows only what it can read some
 *    other way.
 *  - [OP_SET] with [encodeSet] (`use=on`) → turns one; answers the list again.
 *
 * Only [MASTER] (eumeter) may ask either: what is on is itself something
 * about the person. The ids are the app's own and are listed per app in
 * docs/TRACKED.md §4; eumeter never shows an id it doesn't know by name.
 */
object FamilySwitches {
    /** The seam method (phone) and socket op (desktop) that lists an app's switches. */
    const val OP_LIST = "switches"
    /** The one that turns a switch. */
    const val OP_SET = "switch"
    /** The answer's key: the list, as JSON text. */
    const val KEY_JSON = "switches"

    /** The one app that may see and turn the others' switches. */
    val MASTER: EuApps.App = EuApps.EUMETER

    /** True when [callerPackage] (as Android names it) may ask. */
    fun mayCallerAsk(callerPackage: String?): Boolean =
        callerPackage != null && callerPackage == MASTER.androidPackage

    /**
     * One switch as it stands. [name] is said only by a switch whose id
     * eumeter can't know beforehand (one per app or per program the person
     * has: eusafe's backups, the programs eumessages reads): what to call it.
     */
    data class State(val id: String, val on: Boolean, val name: String? = null)

    fun encode(states: List<State>): String =
        JSONArray().apply {
            states.forEach { put(JSONObject().put("id", it.id).put("on", it.on).apply { it.name?.let { n -> put("name", n) } }) }
        }.toString()

    /** Reads [encode]'s text; anything malformed is left out, never guessed. */
    fun decode(text: String?): List<State> = runCatching {
        val a = JSONArray(text ?: return emptyList())
        (0 until a.length()).mapNotNull { i ->
            val o = a.optJSONObject(i) ?: return@mapNotNull null
            val id = o.optString("id").takeIf { it.isNotBlank() } ?: return@mapNotNull null
            if (!o.has("on") || o.opt("on") !is Boolean) return@mapNotNull null
            State(id, o.getBoolean("on"), o.optString("name").takeIf { it.isNotBlank() })
        }
    }.getOrDefault(emptyList())

    /** `use=on` */
    fun encodeSet(id: String, on: Boolean): String = id + "=" + TonesFamily.encode(on)

    /** Reads [encodeSet]'s text; null for anything else. */
    fun decodeSet(arg: String?): State? {
        val at = arg?.lastIndexOf('=')?.takeIf { it > 0 } ?: return null
        val on = TonesFamily.decode(arg.substring(at + 1)) ?: return null
        return State(arg.substring(0, at).trim().takeIf { it.isNotEmpty() } ?: return null, on)
    }

    /**
     * One switch an app offers: how to read it and how to turn it. [set] is
     * the same code the app's own settings screen calls, so everything that
     * follows from the switch there follows here too.
     */
    class Offer(val id: String, val get: () -> Boolean, val set: (Boolean) -> Unit, val name: String? = null)

    /** The list of [offers] as they stand. */
    fun list(offers: List<Offer>): List<State> = offers.map { State(it.id, runCatching { it.get() }.getOrDefault(false), it.name) }

    /**
     * Turns the switch [arg] names ([encodeSet]) among [offers]. The list as
     * it stands afterwards, or null when [arg] names none of them (nothing is
     * turned then).
     */
    fun turn(offers: List<Offer>, arg: String?): List<State>? {
        val ask = decodeSet(arg) ?: return null
        val offer = offers.firstOrNull { it.id == ask.id } ?: return null
        runCatching { offer.set(ask.on) }
        return list(offers)
    }
}
