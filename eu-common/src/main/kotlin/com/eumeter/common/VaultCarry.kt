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
     * @param carrying eusync carries a record here, so it has somewhere to take a vault; false: it is not set up yet.
     * @param running the vault is being carried, or waits its turn, now. [line]: what is happening, in words.
     * @param waiting something of the vault here has not been sent; null: nothing of it is here.
     * @param at when the vault was last carried whole, both ways; 0: never.
     * @param why why the last try did not work; null: it did, or there was none.
     * @param stored the record's storage holds an eusafe vault, as far as eusync has seen (2026-12-21: a device with
     *   none yet says "your vault is in eusync, bring it here" first, never "set up eusafe"); null: an older eusync.
     */
    data class State(val carrying: Boolean, val running: Boolean, val waiting: Boolean?, val at: Long, val why: String? = null, val line: String = "", val stored: Boolean? = null) {
        /** Everything here is there too. */
        val sent: Boolean get() = waiting == false && at > 0
        fun toJson(): String = JSONObject().put("carrying", carrying).put("running", running).put("at", at).put("line", line)
            .apply { waiting?.let { put("waiting", it) }; why?.let { put("why", it) }; stored?.let { put("stored", it) } }.toString()
    }

    fun parse(json: String?): State? = runCatching {
        val o = JSONObject(json ?: return null)
        State(o.getBoolean("carrying"), o.optBoolean("running"), if (o.has("waiting")) o.getBoolean("waiting") else null, o.optLong("at"),
            o.optString("why").takeIf { it.isNotBlank() }?.take(300), o.optString("line").take(200),
            if (o.has("stored")) o.optBoolean("stored") else null)
    }.getOrNull()
}
