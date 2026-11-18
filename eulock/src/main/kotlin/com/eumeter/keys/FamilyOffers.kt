package com.eumeter.keys

import android.content.Context
import android.os.Bundle
import com.eumeter.seam.EuCarry
import com.eumeter.seam.EuOffers

/**
 * WHAT EULOCK OFFERS THE FAMILY on the phone (eu-seam): only its carry
 * folder, to eusync, while Protect › "Carry with eusync" is on (EuCarry) —
 * which holds sealed backups only (files/carry/backups/, carried as
 * eusuite/eulock/backups). Nothing of the vault, and no key, is ever offered.
 */
class FamilyOffers : EuOffers {
    override fun offers(ctx: Context): List<String> = EuCarry.offers(ctx)
    override fun answer(ctx: Context, method: String, arg: String?, extras: Bundle?): Bundle? = null
    override fun answer(ctx: Context, method: String, arg: String?, extras: Bundle?, caller: String?): Bundle? =
        EuCarry.answer(ctx, method, arg, extras, caller)
}
