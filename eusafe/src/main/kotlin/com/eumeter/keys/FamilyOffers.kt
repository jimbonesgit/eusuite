package com.eumeter.keys

import android.content.Context
import android.os.Bundle
import com.eumeter.seam.EuCarry
import com.eumeter.seam.EuOffers

/**
 * WHAT EUSAFE OFFERS THE FAMILY on the phone (eu-seam): only its carry
 * folder, to eusync, while Protect › "Carry with eusync" is on (EuCarry) —
 * which holds sealed backups only (files/carry/backups/, carried as
 * eusuite/eulock/backups). Nothing of the vault, and no key, is ever offered
 * here. (At an unlock eusafe itself hands a family app its own carry key, through
 * that app's door, when it asks: AndroidProtect.giveCarryKey; docs/EUSAFE_PROTECT.md §6.)
 * And, to eumeter alone, Protect's switches for its "What is recorded" (ProtectSwitches).
 */
class FamilyOffers : EuOffers {
    override fun offers(ctx: Context): List<String> { CarryWants.settle(ctx); return EuCarry.offers(ctx) + com.eumeter.seam.EuSwitches.OPS }
    override fun answer(ctx: Context, method: String, arg: String?, extras: Bundle?): Bundle? = null
    override fun answer(ctx: Context, method: String, arg: String?, extras: Bundle?, caller: String?): Bundle? {
        // eumeter's "What is recorded": which apps are sealed into backups, and carrying them (ProtectSwitches; eumeter alone)
        if (method in com.eumeter.seam.EuSwitches.OPS) {
            if (!com.eumeter.common.FamilySwitches.mayCallerAsk(caller)) return null
            val runner = com.eumeter.keys.ui.ProtectRunner(AndroidProtect(ctx))
            return com.eumeter.seam.EuSwitches.answer(method, arg, caller,
                com.eumeter.keys.ui.ProtectSwitches.offers(runner) { ProtectWorker.soon(ctx) })
        }
        if (method in EuCarry.METHODS) CarryWants.settle(ctx)
        return EuCarry.answer(ctx, method, arg, extras, caller)
    }
}
