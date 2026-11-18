package com.eumeter.euweather

import android.content.Context
import android.os.Bundle
import com.eumeter.seam.EuCarry
import com.eumeter.seam.EuOffers

/**
 * WHAT EUWEATHER OFFERS THE FAMILY on the phone (eu-seam): its carry folder
 * to eusync, while "Carry places with eusync" is on (EuCarry). Nothing else.
 */
class FamilyOffers : EuOffers {
    override fun offers(ctx: Context): List<String> = EuCarry.offers(ctx)
    override fun answer(ctx: Context, method: String, arg: String?, extras: Bundle?): Bundle? = null
    override fun answer(ctx: Context, method: String, arg: String?, extras: Bundle?, caller: String?): Bundle? =
        EuCarry.answer(ctx, method, arg, extras, caller)
}
