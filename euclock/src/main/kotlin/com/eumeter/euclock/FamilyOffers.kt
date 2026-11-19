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
 * The runs and laps go to eumeter as `clock-use` rows in C2 (docs/EUCLOCK.md
 * §4), behind a switch that is off until the person turns it on, as every
 * app's `use` is.
 */
class FamilyOffers : EuOffers {
    override fun offers(ctx: Context): List<String> = listOf(FamilyTriggers.OP_OFFER)
    override fun answer(ctx: Context, method: String, arg: String?, extras: Bundle?): Bundle? = null
    override fun answer(ctx: Context, method: String, arg: String?, extras: Bundle?, caller: String?): Bundle? = when (method) {
        FamilyTriggers.OP_OFFER -> EuTriggers.answerOffer(ClockTriggers.OFFERS, caller)
        else -> null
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
