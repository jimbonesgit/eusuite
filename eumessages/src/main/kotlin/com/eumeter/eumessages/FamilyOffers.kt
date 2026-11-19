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
 *    Always answered: with the bell off, `keep` = off and no items. Opening one is eumessages' HeldActivity (explicit, FAMILY_SEAM).
 *  - `trayClear` — lets everything since arg (or the holding's start) go.
 *  - `trayKeep` — eumeter's bell sets what it keeps (arg off|messages|all); eumeter only.
 */
class FamilyOffers : EuOffers {
    override fun offers(ctx: Context): List<String> {
        val store = Store.get(ctx)
        return buildList {
            if (store.shareWithEumeter) add("use")
            // the bell is always answered, so eumeter's bell is always there (Jim, 2026-11-19);
            // with the bell off it says so and offers to turn it on
            add("tray"); add("trayClear"); add("trayKeep")
        }
    }

    override fun answer(ctx: Context, method: String, arg: String?, extras: Bundle?): Bundle? = null

    override fun answer(ctx: Context, method: String, arg: String?, extras: Bundle?, caller: String?): Bundle? {
        if (method == "trayKeep") {
            // what the bell keeps, chosen from eumeter's bell itself — eumeter only
            if (caller != com.eumeter.common.EuApps.EUMETER.androidPackage) return null
            val k = arg?.takeIf { it in setOf("off", "messages", "all") } ?: return null
            val store = Store.get(ctx)
            store.bellKeep = k
            Tray.settle(ctx)
            return Bundle()
        }
        if (method == "tray" || method == "trayClear") {
            val from = arg?.toLongOrNull()
            if (method == "trayClear") { Tray.clear(ctx, from ?: 0L); return Bundle() }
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

    /**
     * Everything eumessages keeps, for eulock's sealed backups
     * (docs/EULOCK_PROTECT.md): a consistent snapshot of messages.db (VACUUM
     * INTO), the pictures and faces beside it, and its settings — streamed,
     * for eulock alone (EuBackup).
     */
    override fun backup(ctx: Context): com.eumeter.seam.EuBackup.Source = com.eumeter.seam.EuBackup.Source { out ->
        val store = Store.get(ctx)
        com.eumeter.seam.EuBackup.writeAppData(ctx, out, mapOf(
            "messages.db" to { f: java.io.File -> com.eumeter.seam.EuBackup.snapshot(store.writableDatabase, ctx.getDatabasePath("messages.db"), f) },
        ))
    }

    /** A backup handed back by eulock: staged, and put in place when eumessages next starts (App). */
    override fun restore(ctx: Context): com.eumeter.seam.EuBackup.Sink =
        com.eumeter.seam.EuBackup.Sink { input -> com.eumeter.seam.EuBackup.stageRestore(ctx, input, "eumessages") }
}
