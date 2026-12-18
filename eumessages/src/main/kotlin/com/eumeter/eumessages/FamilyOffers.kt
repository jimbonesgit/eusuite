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
 *  - `through` — the conversations the person set "always through", for
 *    euhome alone: its "only in the bell" lets them pass (Jim, 2026-11-20:
 *    "always thru convos should override"). App + eumessages' conversation
 *    key (a shortcut id or "t:" + title), never a message. Always answered:
 *    it is the person's own setting acting where they set it.
 *
 *  - `carryList` / `carryRead` / `carryWrite` / `carryDelete` — the carry folder (eu-seam EuCarry), to eusync
 *    alone, while Settings › Computer › "Carry with eusync" is on: the phone's messages sealed with eumessages'
 *    own key (PhoneCarry, ThreadCarry; docs/EUSAFE_PROTECT.md P4). `carryKeyWanted` in hello while on without a
 *    key; `carryKeyIn` takes it, from eusafe alone.
 *
 * (eumeter's bell — `tray`, `trayClear`, `trayKeep` — was answered here
 * 2026-11-18..20; it is euhome's now, every switch in eumeter.)
 */
class FamilyOffers : EuOffers {
    override fun offers(ctx: Context): List<String> {
        val store = Store.get(ctx)
        return buildList {
            if (store.shareWithEumeter) add("use")
            add(com.eumeter.common.NotifBell.Through.METHOD)
            add(com.eumeter.common.LinkFamily.IN)
            addAll(com.eumeter.seam.EuSwitches.OPS)
            // Settings › Computer › Carry with eusync (PhoneCarry): the carry folder to eusync, and a key wanted from eusafe
            addAll(com.eumeter.seam.EuCarry.offers(ctx))
            if (PhoneCarry.on(ctx)) add(if (PhoneCarry.hasKey(ctx)) com.eumeter.common.SealedCarry.HAS else com.eumeter.common.SealedCarry.WANTED)
        }
    }

    override fun answer(ctx: Context, method: String, arg: String?, extras: Bundle?): Bundle? = null

    override fun answer(ctx: Context, method: String, arg: String?, extras: Bundle?, caller: String?): Bundle? {
        // eusync's Nearby hands over a line from the computer, or its msg channel going up / down (Link, riding);
        // eusync alone, by the package Android names
        if (method == com.eumeter.common.LinkFamily.IN) {
            if (caller != com.eumeter.common.EuApps.EUSYNC.androidPackage) return null
            Link.fromEusync(ctx, extras?.getString("line"), extras?.getString("event"))
            return Bundle().apply { putBoolean("ok", true) }
        }
        // eumeter's "What is recorded": Settings › Mirror › "Let eumeter record these", the same setter (eumeter alone)
        if (method in com.eumeter.seam.EuSwitches.OPS) {
            val store = Store.get(ctx)
            return com.eumeter.seam.EuSwitches.answer(method, arg, caller,
                listOf(com.eumeter.common.FamilySwitches.Offer("use", { store.shareWithEumeter }, { store.shareWithEumeter = it })))
        }
        if (method == com.eumeter.common.NotifBell.Through.METHOD) {
            if (caller != com.eumeter.common.EuApps.EUHOME.androidPackage) return null
            return Bundle().apply { putString(com.eumeter.common.NotifBell.Through.KEY_KEYS, com.eumeter.common.NotifBell.Through.format(Store.get(ctx).throughConvs())) }
        }
        // the carry's key, from eusafe alone (PhoneCarry), and the carry folder to eusync alone (EuCarry); the
        // journal brought up to date as eusync looks (what it finds already written it carries now, the rest next time)
        if (method == com.eumeter.common.SealedCarry.KEY_IN) return PhoneCarry.keyIn(ctx, extras, caller)
        if (method in com.eumeter.seam.EuCarry.METHODS) {
            if (method == "carryList" && caller == com.eumeter.common.EuApps.EUSYNC.androidPackage) PhoneCarry.kick(ctx)
            return com.eumeter.seam.EuCarry.answer(ctx, method, arg, extras, caller)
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
     * Everything eumessages keeps, for eusafe's sealed backups
     * (docs/EUSAFE_PROTECT.md): a consistent snapshot of messages.db (VACUUM
     * INTO), the pictures and faces beside it, and its settings — streamed,
     * for eusafe alone (EuBackup).
     */
    override fun backup(ctx: Context): com.eumeter.seam.EuBackup.Source = com.eumeter.seam.EuBackup.Source { out ->
        val store = Store.get(ctx)
        com.eumeter.seam.EuBackup.writeAppData(ctx, out, mapOf(
            "messages.db" to { f: java.io.File -> com.eumeter.seam.EuBackup.snapshot(store.writableDatabase, ctx.getDatabasePath("messages.db"), f) },
        ), skipFiles = ThreadCarry::keptOutOfBackup)
    }

    /** A backup handed back by eusafe: staged, and put in place when eumessages next starts (App). */
    override fun restore(ctx: Context): com.eumeter.seam.EuBackup.Sink =
        com.eumeter.seam.EuBackup.Sink { input -> com.eumeter.seam.EuBackup.stageRestore(ctx, input, "eumessages") }
}
