package com.eumeter.euclock

import android.content.Context
import android.os.Bundle
import com.eumeter.seam.EuOffers

/**
 * WHAT EUCLOCK OFFERS THE FAMILY on the phone (eu-seam). Its door answers
 * `hello` (the provider does that itself) and nothing more yet: the runs and
 * laps go to eumeter as `clock-use` rows in C2 (docs/EUCLOCK.md §4), behind a
 * switch that is off until the person turns it on, as every app's `use` is.
 */
class FamilyOffers : EuOffers {
    override fun offers(ctx: Context): List<String> = emptyList()
    override fun answer(ctx: Context, method: String, arg: String?, extras: Bundle?): Bundle? = null
}
