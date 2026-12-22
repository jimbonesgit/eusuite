package com.eumeter.common

import org.json.JSONObject

/**
 * EUSAFE ASKS EUSYNC ABOUT ITS VAULT (2026-12-20, docs/EUSUITE.md §2): carry it now, and how that stands. One op,
 * `vault`, with the same words on the phone (the family door; eusafe alone is answered) and the computer (the
 * family socket). Not a byte of the vault goes this way: eusync reads and writes eusafe's carry folder as it always
 * has, and opens none of it.
 *
 * eusafe shows only what eusync says here. "Kept with eusync" used to be said as soon as eusafe had written its own
 * folder, which left the person believing the vault was safe elsewhere while it had never left the device.
 */
object VaultCarry {
    const val OP = "vault"
    /** Carry it now (both ways), then answer how it stands. */
    const val CARRY = "carry"
    /** Only how it stands. */
    const val STATE = "state"
    /**
     * This device stops carrying the vault and eusync removes what it keeps of it here (eusafe's Travel, 2026-12-21);
     * [TAKE]: it carries it again. Both answer how it stands. An eusync too old to know them answers without [State.left].
     */
    const val LEAVE = "leave"
    const val TAKE = "take"
    /**
     * Carry now what eusafe shares with people through rooms (its `with/` folder, eusync's people pass), both ways, then
     * answer how it stands: [State.people]. eusafe's Travel asks it before it takes that folder off the device
     * (2026-12-22), so that nothing written here is left unsent. The vault is not carried by it.
     */
    const val PEOPLE = "people"

    /**
     * @param carrying eusync carries a record here, so it has somewhere to take a vault; false: it is not set up yet.
     * @param running the vault is being carried, or waits its turn, now. [line]: what is happening, in words.
     * @param waiting something of the vault here has not been sent; null: nothing of it is here.
     * @param at when the vault was last carried whole, both ways; 0: never.
     * @param why why the last try did not work; null: it did, or there was none.
     * @param stored the record's storage holds an eusafe vault, as far as eusync has seen (2026-12-21: a device with
     *   none yet says "your vault is in eusync, bring it here" first, never "set up eusafe"); null: an older eusync.
     * @param left this device does not carry the vault AND eusync keeps nothing of it here; false: it carries it, or
     *   something of it is still in eusync's keeping; null: an eusync too old to be asked.
     * @param people something eusafe shares through a room is on this device and has not been sent to that room's
     *   storage (or eusafe could not be asked); false: nothing of it waits; null: an eusync too old to say.
     *   [running] is also true while that is being carried.
     */
    data class State(val carrying: Boolean, val running: Boolean, val waiting: Boolean?, val at: Long, val why: String? = null, val line: String = "", val stored: Boolean? = null, val left: Boolean? = null,
        val people: Boolean? = null) {
        /** Everything here is there too. */
        val sent: Boolean get() = waiting == false && at > 0
        fun toJson(): String = JSONObject().put("carrying", carrying).put("running", running).put("at", at).put("line", line)
            .apply { waiting?.let { put("waiting", it) }; why?.let { put("why", it) }; stored?.let { put("stored", it) }; left?.let { put("left", it) }; people?.let { put("people", it) } }.toString()
    }

    fun parse(json: String?): State? = runCatching {
        val o = JSONObject(json ?: return null)
        State(o.getBoolean("carrying"), o.optBoolean("running"), if (o.has("waiting")) o.getBoolean("waiting") else null, o.optLong("at"),
            o.optString("why").takeIf { it.isNotBlank() }?.take(300), o.optString("line").take(200),
            if (o.has("stored")) o.optBoolean("stored") else null, if (o.has("left")) o.optBoolean("left") else null,
            if (o.has("people")) o.optBoolean("people") else null)
    }.getOrNull()
}
