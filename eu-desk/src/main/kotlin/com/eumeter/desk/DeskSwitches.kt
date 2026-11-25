package com.eumeter.desk

import com.eumeter.common.EuApps
import com.eumeter.common.FamilySwitches
import org.json.JSONObject

/**
 * AN APP'S OWN SWITCHES OVER THE FAMILY SOCKET, on the desktop (eu-common
 * [FamilySwitches]; docs/TRACKED.md): eumeter's "What is recorded" shows
 * them and turns them, the app keeps them.
 *
 * **The app's half** — in its socket handler, before its own ops:
 *
 *     DeskSwitches.answer(op, req, switches)?.let { return it }
 *
 * with `switches` a short list of [FamilySwitches.Offer] (the ids of
 * docs/TRACKED.md, the getter and setter its own settings use), and
 * [OPS] added to the offers it gives [FamilySocket]. The socket is the
 * person's own (folder 0700, socket 0600), as for every other op.
 *
 * **eumeter's half** — [list] and [set]: null when the app isn't running or
 * doesn't offer its switches yet. Only a running app answers; eumeter never
 * writes another app's files.
 */
object DeskSwitches {
    /** What an app that answers adds to its offers. */
    val OPS: List<String> = listOf(FamilySwitches.OP_LIST, FamilySwitches.OP_SET)

    /** The answer to the two ops; null for any other op (the app's own handler goes on). */
    fun answer(op: String, req: JSONObject, offers: List<FamilySwitches.Offer>): JSONObject? = when (op) {
        FamilySwitches.OP_LIST -> FamilySocket.ok().put(FamilySwitches.KEY_JSON, FamilySwitches.encode(FamilySwitches.list(offers)))
        FamilySwitches.OP_SET -> FamilySwitches.turn(offers, req.optString("arg"))
            ?.let { FamilySocket.ok().put(FamilySwitches.KEY_JSON, FamilySwitches.encode(it)) }
            ?: FamilySocket.err("no-such-switch")
        else -> null
    }

    /** The running [app]'s switches as they stand, by id; null when it doesn't offer them (or isn't running). Blocking. */
    fun list(app: EuApps.App): Map<String, Boolean>? = states(app)?.associate { it.id to it.on }

    /** The same, in the app's order and with the names it gives (for a switch per app or per program). */
    fun states(app: EuApps.App): List<FamilySwitches.State>? =
        FamilySocket.ask(app, JSONObject().put("op", FamilySwitches.OP_LIST))?.takeIf { it.optBoolean("ok") }
            ?.optString(FamilySwitches.KEY_JSON)?.let { FamilySwitches.decode(it) }

    /** Turns the running [app]'s switch [id]; how it stands afterwards, or null when nothing answered. Blocking. */
    fun set(app: EuApps.App, id: String, on: Boolean): Boolean? =
        FamilySocket.ask(app, JSONObject().put("op", FamilySwitches.OP_SET).put("arg", FamilySwitches.encodeSet(id, on)))
            ?.takeIf { it.optBoolean("ok") }?.optString(FamilySwitches.KEY_JSON)
            ?.let { text -> FamilySwitches.decode(text).firstOrNull { it.id == id }?.on }
}
