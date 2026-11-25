package com.eumeter.seam

import android.content.Context
import android.os.Bundle
import com.eumeter.common.EuApps
import com.eumeter.common.FamilySwitches

/**
 * AN APP'S OWN SWITCHES OVER THE FAMILY DOOR, on the phone (eu-common
 * [FamilySwitches]; docs/TRACKED.md): eumeter's "What is recorded" shows
 * them and turns them, the app keeps them.
 *
 * **The app's half** — in its `EuOffers`:
 *
 *     override fun offers(ctx) = … + EuSwitches.OPS
 *     override fun answer(ctx, method, arg, extras, caller) =
 *         EuSwitches.answer(method, arg, caller, switches(ctx)) ?: …
 *
 * where `switches(ctx)` is a short list of [FamilySwitches.Offer], each with
 * the id docs/TRACKED.md gives it and the very getter and setter the app's
 * own settings screen uses. Nothing is answered to anyone but eumeter.
 *
 * **eumeter's half** — [list] and [set], null when the app is absent or
 * doesn't offer its switches yet.
 */
object EuSwitches {
    /** What an app that answers adds to its offers. */
    val OPS: List<String> = listOf(FamilySwitches.OP_LIST, FamilySwitches.OP_SET)

    /** The door's answer to the two ops; null (absent) for any other method, any other caller, or a switch not offered. */
    fun answer(method: String, arg: String?, caller: String?, offers: List<FamilySwitches.Offer>): Bundle? {
        if (method != FamilySwitches.OP_LIST && method != FamilySwitches.OP_SET) return null
        if (!FamilySwitches.mayCallerAsk(caller)) return null
        val states = if (method == FamilySwitches.OP_SET) FamilySwitches.turn(offers, arg) ?: return null else FamilySwitches.list(offers)
        return Bundle().apply { putString(FamilySwitches.KEY_JSON, FamilySwitches.encode(states)) }
    }

    /** [app]'s switches as they stand, by id; null when it doesn't offer them (or is absent). Blocking: off the main thread. */
    fun list(ctx: Context, app: EuApps.App): Map<String, Boolean>? =
        states(ctx, app)?.associate { it.id to it.on }

    /** The same, in the app's order and with the names it gives (for a switch per app or per program). */
    fun states(ctx: Context, app: EuApps.App): List<FamilySwitches.State>? =
        EuSeam.call(ctx, app, FamilySwitches.OP_LIST)?.getString(FamilySwitches.KEY_JSON)?.let { FamilySwitches.decode(it) }

    /** Turns [app]'s switch [id]; how it stands afterwards, or null when nothing answered. A closed app is started by the call. */
    fun set(ctx: Context, app: EuApps.App, id: String, on: Boolean): Boolean? =
        EuSeam.call(ctx, app, FamilySwitches.OP_SET, FamilySwitches.encodeSet(id, on), timeoutMs = 6_000L)
            ?.getString(FamilySwitches.KEY_JSON)?.let { text -> FamilySwitches.decode(text).firstOrNull { it.id == id }?.on }
}
