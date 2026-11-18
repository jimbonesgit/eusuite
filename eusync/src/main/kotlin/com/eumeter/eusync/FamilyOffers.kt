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
        return if (carrying) listOf(CARRIER) else emptyList()
    }

    override fun answer(ctx: Context, method: String, arg: String?, extras: Bundle?): Bundle? = null

    companion object {
        const val CARRIER = "carrier"
    }
}
