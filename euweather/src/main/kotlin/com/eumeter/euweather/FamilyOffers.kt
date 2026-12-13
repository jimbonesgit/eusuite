package com.eumeter.euweather

import android.content.Context
import android.os.Bundle
import com.eumeter.seam.EuCarry
import com.eumeter.seam.EuOffers

/**
 * WHAT EUWEATHER OFFERS THE FAMILY on the phone (eu-seam):
 *  - its carry folder to eusync, while "Carry places with eusync" is on (EuCarry);
 *  - `use` — the weather lived through (core/History.kt) as weather-use rows,
 *    for eumeter to keep as its own data; only while More › Weather history
 *    keeps it AND "Let eumeter record these" is on. arg = "from..to" (epoch ms);
 *  - `backup` / `restore` for eusafe's sealed backups (EuBackup);
 *  - `switches` / `switch` — its switches for eumeter's "What is recorded"
 *    (WeatherSwitches; eumeter alone, EuSwitches checks the caller);
 *  - `triggers` — for eumeter's routines (docs/ROUTINES.md §11.1b): the
 *    notices it already tells (rain within two hours, frost tonight, a
 *    weather to look out for beginning), answered to eumeter alone. A
 *    firing is sent when a notice is told (Background.kt Telling) and only
 *    while a routine uses it; it carries no place and no forecast.
 */
class FamilyOffers : EuOffers {
    override fun offers(ctx: Context): List<String> {
        val s = Store(ctx)
        return EuCarry.offers(ctx) + com.eumeter.seam.EuSwitches.OPS + com.eumeter.common.FamilyTriggers.OP_OFFER + if (s.keepingHistory && s.offeringHistory) listOf("use") else emptyList()
    }

    override fun answer(ctx: Context, method: String, arg: String?, extras: Bundle?): Bundle? = null

    override fun answer(ctx: Context, method: String, arg: String?, extras: Bundle?, caller: String?): Bundle? {
        if (method in com.eumeter.seam.EuSwitches.OPS)
            return com.eumeter.seam.EuSwitches.answer(method, arg, caller, WeatherSwitches.offers(liveStore(ctx), phone = true))
        if (method == com.eumeter.common.FamilyTriggers.OP_OFFER) return com.eumeter.seam.EuTriggers.answerOffer(
            com.eumeter.euweather.core.WeatherTriggerOffers.offers("this phone", liveStore(ctx).conditions), caller,
        )
        if (method != "use") return EuCarry.answer(ctx, method, arg, extras, caller)
        val s = Store(ctx)
        if (!s.keepingHistory || !s.offeringHistory) return null
        val now = System.currentTimeMillis()
        val from = arg?.substringBefore("..")?.toLongOrNull() ?: (now - 14 * 86_400_000L)
        val to = arg?.substringAfter("..", "")?.toLongOrNull() ?: now
        val rows = com.eumeter.euweather.core.History.rows(s.history(from, to))
        return Bundle().apply { putString("rows", com.eumeter.common.UseRows.file(rows)) }
    }

    companion object {
        /** The store the open screen draws from (MainActivity), so a switch turned from eumeter shows at once there. */
        @Volatile var shown: java.lang.ref.WeakReference<Store>? = null
        private fun liveStore(ctx: Context): Store = shown?.get() ?: Store(ctx)
    }

    /**
     * For eusafe's sealed backups (docs/EUSAFE_PROTECT.md): the places and
     * settings (preferences), the weather history and the carry folder. The
     * last forecasts aren't kept: they are the service's, fetched again.
     */
    override fun backup(ctx: Context): com.eumeter.seam.EuBackup.Source = com.eumeter.seam.EuBackup.Source { out ->
        com.eumeter.seam.EuBackup.writeAppData(ctx, out, skipFiles = { p ->
            !p.contains('/') && (p.startsWith("forecast_") || p.startsWith("models_") || p.endsWith(".tmp"))
        })
    }

    /** Handed back by eusafe: staged, put in place when euweather next starts (App). */
    override fun restore(ctx: Context): com.eumeter.seam.EuBackup.Sink =
        com.eumeter.seam.EuBackup.Sink { input -> com.eumeter.seam.EuBackup.stageRestore(ctx, input, "euweather") }
}
