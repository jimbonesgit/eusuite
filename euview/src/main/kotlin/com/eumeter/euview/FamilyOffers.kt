package com.eumeter.euview

import android.content.Context
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import com.eumeter.common.FamilySwitches
import com.eumeter.seam.EuOffers
import com.eumeter.seam.EuSwitches
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * WHAT EUVIEW OFFERS THE FAMILY on the phone (eu-seam): only its switch for
 * eumeter's "What is recorded" (docs/TRACKED.md §4), answered to eumeter
 * alone (EuSwitches checks the caller):
 *  - `keep_recents` — Settings › "Remember recent files", through
 *    [Library.changeKeepRecents] (off forgets the list, as there).
 *
 * The open window's own Library is turned when there is one ([shown]), on
 * the main thread, so it can't later write back a list it still held.
 */
class FamilyOffers : EuOffers {
    override fun offers(ctx: Context): List<String> = EuSwitches.OPS
    override fun answer(ctx: Context, method: String, arg: String?, extras: Bundle?): Bundle? = null
    override fun answer(ctx: Context, method: String, arg: String?, extras: Bundle?, caller: String?): Bundle? =
        if (method in EuSwitches.OPS) EuSwitches.answer(method, arg, caller, switches(ctx)) else null

    private fun switches(ctx: Context): List<FamilySwitches.Offer> {
        val lib = shown?.get() ?: Library(ctx.applicationContext)
        return listOf(FamilySwitches.Offer("keep_recents", { lib.keepRecents }, { on -> onMain { lib.changeKeepRecents(on) } }))
    }

    private fun onMain(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) { block(); return }
        val done = CountDownLatch(1)
        Handler(Looper.getMainLooper()).post { try { block() } finally { done.countDown() } }
        done.await(3, TimeUnit.SECONDS)
    }

    companion object {
        /** The library the open window draws from (ViewActivity). */
        @Volatile var shown: java.lang.ref.WeakReference<Library>? = null
    }
}
