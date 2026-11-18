package com.eumeter.eumessages

import android.content.Context
import android.os.Bundle
import com.eumeter.common.UseRows
import com.eumeter.seam.EuOffers

/**
 * WHAT EUMESSAGES OFFERS THE FAMILY on the phone (eu-seam; named in the
 * manifest's com.eumeter.seam.offers).
 *
 *  - `use` — the mirror's rows for a stretch of time, for eumeter to keep as
 *    its own data (messages-use): one row per message that ARRIVED, its time
 *    and its app. Never who, never what. Only while the person has turned
 *    "Let eumeter record these" on (Settings › Mirror); null otherwise,
 *    which eumeter reads as "absent".
 *
 * arg: "<fromMs>..<toMs>". Answer: `rows` = the rows as CSV (UseRows'
 * common header), `through` = the time they are complete up to.
 *
 *  - `tray` — what waits in the tray (Tray.kt), for eumeter's bell: arg =
 *    from (ms; absent = since the current holding began). Answer: `holding`
 *    (none|messages|all), `since`, `room`, `items` (JSON: id, pkg, app,
 *    title, text, at, conv). A window: eumeter shows it and keeps nothing.
 *    Only while "Follow eumeter's rooms" or "Keep notifications in the tray"
 *    is on. Opening one is eumessages' HeldActivity (explicit, FAMILY_SEAM).
 *  - `trayClear` — lets everything since arg (or the holding's start) go.
 */
class FamilyOffers : EuOffers {
    override fun offers(ctx: Context): List<String> {
        val store = Store.get(ctx)
        return buildList {
            if (store.shareWithEumeter) add("use")
            if (store.followRooms || store.trayAlways) { add("tray"); add("trayClear") }
        }
    }

    override fun answer(ctx: Context, method: String, arg: String?, extras: Bundle?): Bundle? {
        if (method == "tray" || method == "trayClear") {
            val store = Store.get(ctx)
            if (!store.followRooms && !store.trayAlways) return null
            val from = arg?.toLongOrNull()
            if (method == "trayClear") { Tray.clear(ctx, from ?: Tray.since(store)); return Bundle() }
            return Tray.answer(ctx, from)
        }
        if (method != "use") return null
        val store = Store.get(ctx)
        if (!store.shareWithEumeter) return null
        val (from, to) = arg?.split("..")?.mapNotNull { it.toLongOrNull() }?.takeIf { it.size == 2 }
            ?.let { it[0] to it[1] } ?: return null
        val zone = java.util.TimeZone.getDefault()
        val rows = store.arrivals(from).filter { (t, _) -> t < to }.map { (t, pkg) ->
            UseRows.Row("arrival", pkg, t, t, zone.getOffset(t) / 60_000, zone.id)
        }
        return Bundle().apply {
            putString("rows", UseRows.file(rows))
            putLong("through", minOf(to, System.currentTimeMillis()))
        }
    }
}
