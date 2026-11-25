package com.eumeter.euclock

import android.content.Context
import android.os.Bundle
import com.eumeter.common.FamilyTriggers
import com.eumeter.seam.EuOffers
import com.eumeter.seam.EuTriggers

/**
 * WHAT EUTIME OFFERS THE FAMILY on the phone (eu-seam). Its door answers
 * `hello` (the provider does that itself) and:
 *  - `triggers` — for eumeter's routines (docs/ROUTINES.md R2): "A stopwatch
 *    starts" and "A stopwatch stops". Answered to eumeter alone. A firing
 *    carries the moment, the run's own id and, in its words, the stopwatch's
 *    name; it is sent only while a routine uses that trigger ([ClockTriggers]).
 *
 *  - `use` — the `clock-use` rows (eu-common ClockUse: one per stopwatch
 *    run and per lap; where eutime rings alone, its own timers and alarm
 *    rings) for "<fromMs>..<toMs>", for eumeter to keep as its own data —
 *    only while "Let eumeter record these" is on (Data page), off until the
 *    person turns it on, as every app's `use` is. The very rows eutime's
 *    own data page reads. Answered to eumeter alone.
 *  - `backup` / `restore` for eusafe's sealed backups (EuBackup; euweather's
 *    shape): the stopwatch book, own alarms, sounds and settings. A restore
 *    is staged and put in place when eutime next starts ([EuclockApp]).
 */
class FamilyOffers : EuOffers {
    override fun offers(ctx: Context): List<String> =
        listOf(FamilyTriggers.OP_OFFER) + com.eumeter.seam.EuSwitches.OPS + if (Prefs(ctx).shareWithEumeter) listOf("use") else emptyList()
    override fun answer(ctx: Context, method: String, arg: String?, extras: Bundle?): Bundle? = null
    override fun answer(ctx: Context, method: String, arg: String?, extras: Bundle?, caller: String?): Bundle? = when (method) {
        FamilyTriggers.OP_OFFER -> EuTriggers.answerOffer(ClockTriggers.OFFERS, caller)
        "use" -> use(ctx, arg, caller)
        // eumeter's "What is recorded": Data › "Let eumeter record these", the same setter (eumeter alone)
        in com.eumeter.seam.EuSwitches.OPS -> com.eumeter.seam.EuSwitches.answer(method, arg, caller, switches(ctx))
        else -> null
    }

    private fun switches(ctx: Context): List<com.eumeter.common.FamilySwitches.Offer> {
        val prefs = Prefs(ctx)
        return listOf(com.eumeter.common.FamilySwitches.Offer("use", { prefs.shareWithEumeter }, { prefs.shareWithEumeter = it }))
    }

    override fun backup(ctx: Context): com.eumeter.seam.EuBackup.Source = com.eumeter.seam.EuBackup.Source { out ->
        com.eumeter.seam.EuBackup.writeAppData(ctx, out, skipFiles = { p -> p.endsWith(".tmp") })
    }

    /** Handed back by eusafe: staged, put in place when eutime next starts (EuclockApp). */
    override fun restore(ctx: Context): com.eumeter.seam.EuBackup.Sink =
        com.eumeter.seam.EuBackup.Sink { input -> com.eumeter.seam.EuBackup.stageRestore(ctx, input, "eutime") }

    private fun use(ctx: Context, arg: String?, caller: String?): Bundle? {
        if (caller != com.eumeter.common.EuApps.EUMETER.androidPackage || !Prefs(ctx).shareWithEumeter) return null
        val (from, to) = com.eumeter.common.FamilyClock.parseWindow(arg) ?: return null
        val store = ClockStore.get(ctx)
        val rows = com.eumeter.euclock.core.ClockRows.inWindow(
            com.eumeter.euclock.core.ClockRows.all(store.keeper.history.value, OwnEngine.get(ctx).events.value, store.keeper.book.value), from, to)
        return Bundle().apply {
            putString("rows", com.eumeter.common.UseRows.file(rows))
            putLong("through", minOf(to, System.currentTimeMillis()))
        }
    }
}

/** eutime's routine triggers (R2): what it offers (core/Triggers.kt, shared with the desktop), and telling eumeter when one happens. */
object ClockTriggers {
    const val START = com.eumeter.euclock.core.ClockTriggerOffers.START
    const val STOP = com.eumeter.euclock.core.ClockTriggerOffers.STOP

    val OFFERS = com.eumeter.euclock.core.ClockTriggerOffers.offers("this phone")

    /** Tells eumeter (when a routine wants it); returns at once. [run] = the run's own id, [name] = the stopwatch's. */
    fun fire(ctx: Context, trigger: String, run: String, at: Long, name: String = "") {
        runCatching { EuTriggers.fire(ctx, com.eumeter.euclock.core.ClockTriggerOffers.fire(trigger, run, at, name)) }
    }
}
