package com.eumeter.app.family

import android.content.Context
import android.os.Bundle
import com.eumeter.common.FamilyContext
import com.eumeter.seam.EuOffers

/**
 * WHAT EUMETER OFFERS THE FAMILY over its door on the phone (eu-seam; named
 * by the manifest's com.eumeter.seam.offers).
 *
 *  - `context` — where the person is: room uid and name, session, house
 *    rules ([FamilyContext]); for an app that starts after the last
 *    announcement. Nothing of the record beyond that.
 */
class EumeterOffers : EuOffers {
    override fun offers(ctx: Context): List<String> = listOf("context")

    override fun answer(ctx: Context, method: String, arg: String?, extras: Bundle?): Bundle? = when (method) {
        "context" -> Bundle().apply { putString(FamilyContext.EXTRA_JSON, FamilyAnnouncer.latest.toJson().toString()) }
        else -> null
    }
}
