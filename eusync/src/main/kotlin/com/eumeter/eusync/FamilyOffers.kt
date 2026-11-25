package com.eumeter.eusync

import android.content.Context
import android.os.Bundle
import com.eumeter.seam.EuOffers

/**
 * WHAT EUSYNC OFFERS THE FAMILY on the phone (eu-seam):
 *  - `carrier` — eusync carries the family apps' carry folders (EuCarry) to
 *    `<record>/eusuite/` and back (docs/EUSUITE.md). Offered only while
 *    eusync carries a record here, so an app's "Carry … with eusync" switch
 *    appears only when it would do something. Nothing to call: it is a
 *    statement in hello, and each app's own switch stays off until its
 *    person turns it on.
 */
class FamilyOffers : EuOffers {
    override fun offers(ctx: Context): List<String> {
        val carrying = runCatching {
            EusyncStore.get(ctx).rooms().any { it.kind == "main" && it.mirrored }
        }.getOrDefault(false)
        return (if (carrying) listOf(CARRIER) else emptyList()) + com.eumeter.seam.EuSwitches.OPS
    }

    override fun answer(ctx: Context, method: String, arg: String?, extras: Bundle?): Bundle? = null

    /**
     * eumeter's "What is recorded" (docs/TRACKED.md §4), to eumeter alone: `runs` = Settings ›
     * "Runs on its own" (on = not paused), the very value that switch keeps. Carrying itself is
     * set up here (an account, a folder) and is never turned from elsewhere.
     */
    override fun answer(ctx: Context, method: String, arg: String?, extras: Bundle?, caller: String?): Bundle? {
        if (method !in com.eumeter.seam.EuSwitches.OPS) return null
        val store = EusyncStore.get(ctx)
        return com.eumeter.seam.EuSwitches.answer(method, arg, caller,
            listOf(com.eumeter.common.FamilySwitches.Offer(RUNS, { !store.paused }, { on -> store.paused = !on })))
    }

    companion object {
        const val CARRIER = "carrier"
        const val RUNS = "runs"
    }
}
