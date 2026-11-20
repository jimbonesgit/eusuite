package com.eumeter.euclock

import android.content.Context
import android.os.Bundle
import com.eumeter.common.FamilyTriggers
import com.eumeter.seam.EuOffers
import com.eumeter.seam.EuTriggers

/**
 * WHAT EUCLOCK OFFERS THE FAMILY on the phone (eu-seam). Its door answers
 * `hello` (the provider does that itself) and:
 *  - `triggers` — for eumeter's routines (docs/ROUTINES.md R2): "A stopwatch
 *    starts" and "A stopwatch stops". Answered to eumeter alone. A firing
 *    carries only the moment and the run's own id — never its name, tags or
 *    laps — and is sent only while a routine uses that trigger ([ClockTriggers]).
 *
 *  - `use` — the `clock-use` rows (eu-common ClockUse: one per stopwatch
 *    run and per lap; where euclock rings alone, its own timers and alarm
 *    rings) for "<fromMs>..<toMs>", for eumeter to keep as its own data —
 *    only while "Let eumeter record these" is on (Data page), off until the
 *    person turns it on, as every app's `use` is. The very rows euclock's
 *    own data page reads. Answered to eumeter alone.
 */
class FamilyOffers : EuOffers {
    override fun offers(ctx: Context): List<String> =
        listOf(FamilyTriggers.OP_OFFER) + if (Prefs(ctx).shareWithEumeter) listOf("use") else emptyList()
    override fun answer(ctx: Context, method: String, arg: String?, extras: Bundle?): Bundle? = null
    override fun answer(ctx: Context, method: String, arg: String?, extras: Bundle?, caller: String?): Bundle? = when (method) {
        FamilyTriggers.OP_OFFER -> EuTriggers.answerOffer(ClockTriggers.OFFERS, caller)
        "use" -> use(ctx, arg, caller)
        else -> null
    }

    private fun use(ctx: Context, arg: String?, caller: String?): Bundle? {
        if (caller != com.eumeter.common.EuApps.EUMETER.androidPackage || !Prefs(ctx).shareWithEumeter) return null
        val (from, to) = com.eumeter.common.FamilyClock.parseWindow(arg) ?: return null
        val rows = com.eumeter.euclock.core.ClockRows.inWindow(
            com.eumeter.euclock.core.ClockRows.all(ClockStore.get(ctx).book.value, OwnEngine.get(ctx).events.value), from, to)
        return Bundle().apply {
            putString("rows", com.eumeter.common.UseRows.file(rows))
            putLong("through", minOf(to, System.currentTimeMillis()))
        }
    }
}

/** euclock's routine triggers (R2): what it offers, and telling eumeter when one happens. */
object ClockTriggers {
    const val START = "start"
    const val STOP = "stop"

    val OFFERS = FamilyTriggers.Offers("euclock", listOf(
        FamilyTriggers.Offer(START, "A stopwatch starts", note = "Fires on this phone the moment a stopwatch is started in euclock."),
        FamilyTriggers.Offer(STOP, "A stopwatch stops", note = "Fires on this phone when a stopwatch is stopped in euclock (Stop, not Pause)."),
    ))

    /** Tells eumeter (when a routine wants it); returns at once. [run] = the stopwatch's own id. */
    fun fire(ctx: Context, trigger: String, run: String, at: Long) {
        runCatching {
            EuTriggers.fire(ctx, FamilyTriggers.Fire("euclock", trigger, emptyMap(), at, "$trigger:$run",
                if (trigger == START) "Stopwatch started" else "Stopwatch stopped"))
        }
    }
}
