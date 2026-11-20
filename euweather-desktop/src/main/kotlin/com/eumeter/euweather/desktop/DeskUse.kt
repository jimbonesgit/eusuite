package com.eumeter.euweather.desktop

import com.eumeter.common.FamilyClock
import com.eumeter.common.UseRows
import com.eumeter.desk.FamilySocket
import com.eumeter.euweather.Store
import com.eumeter.euweather.core.History
import org.json.JSONObject

/**
 * EUWEATHER'S `use` ON THE DESKTOP — the phone's FamilyOffers `use`, over
 * euweather's family socket: the weather lived through (core/History.kt) as
 * weather-use rows whose hour falls in `arg` = "<fromMs>..<toMs>" (the last
 * fortnight when none is given, as on the phone), for eumeter desktop to keep
 * as its own data. Only while Settings › Weather history keeps it AND "Let
 * eumeter record these" is on — the phone's two switches, the same keys;
 * otherwise `{ok:false, error:"off"}`, which a caller reads as nothing offered.
 */
object DeskUse {
    const val OP = "use"
    private const val DAY_MS = 86_400_000L

    fun answer(store: Store, req: JSONObject, now: Long = System.currentTimeMillis()): JSONObject {
        if (!store.keepingHistory || !store.offeringHistory) return FamilySocket.err("off")
        val arg = req.optString("arg").ifBlank { null }
        val (from, to) = if (arg == null) (now - 14 * DAY_MS) to now
            else FamilyClock.parseWindow(arg) ?: return FamilySocket.err("bad-window")
        val rows = History.rows(store.history(from, to))
        return FamilySocket.ok()
            .put("rows", UseRows.file(rows))
            .put("through", minOf(to, now))
    }
}
