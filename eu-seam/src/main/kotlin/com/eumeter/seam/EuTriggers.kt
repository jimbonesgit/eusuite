package com.eumeter.seam

import android.content.Context
import android.content.pm.PackageManager
import android.os.Bundle
import com.eumeter.common.EuApps
import com.eumeter.common.FamilyTriggers
import java.util.concurrent.Executors

/**
 * ROUTINE TRIGGERS ON THE PHONE (docs/ROUTINES.md R2; the shape is
 * eu-common's [FamilyTriggers]).
 *
 * An app that offers triggers:
 *  - lists [FamilyTriggers.OP_OFFER] in its [EuOffers.offers] and answers it
 *    with [answerOffer] — which answers eumeter alone (the caller as Android
 *    names it), so no other app ever learns, say, the names of saved places;
 *  - calls [fire] when one happens. It asks eumeter first which of its
 *    triggers routines use ([FamilyTriggers.OP_WANTED]) and sends only a
 *    wanted firing; eumeter absent, or nothing wanted, and nothing is sent.
 *
 * eumeter reads an app's offers with [offersOf], and checks a firing's
 * caller with [signedAlike] on top of the door's FAMILY_SEAM.
 *
 * Never on the main thread: [fire] hands its work to a background thread
 * of its own and returns at once.
 */
object EuTriggers {

    private val worker = Executors.newSingleThreadExecutor { r -> Thread(r, "eu-triggers").apply { isDaemon = true } }

    /** The offer answer for eumeter; null for any other caller (absent). */
    fun answerOffer(offers: FamilyTriggers.Offers, caller: String?): Bundle? {
        if (caller != EuApps.EUMETER.androidPackage) return null
        return Bundle().apply { putString(FamilyTriggers.KEY_JSON, FamilyTriggers.toJson(offers).toString()) }
    }

    /** What [app] offers, read by eumeter; null when absent or it offers none. Blocking. */
    fun offersOf(ctx: Context, app: EuApps.App): FamilyTriggers.Offers? {
        if (!EuSeam.installed(ctx, app)) return null
        val b = EuSeam.call(ctx, app, FamilyTriggers.OP_OFFER) ?: return null
        return FamilyTriggers.parseOffers(b.getString(FamilyTriggers.KEY_JSON))
            ?.takeIf { it.app == app.name && it.triggers.isNotEmpty() }
    }

    /** Which of the calling app's triggers eumeter's routines use (blocking; empty when eumeter is absent). */
    fun wanted(ctx: Context): List<FamilyTriggers.Want> {
        val b = EuSeam.call(ctx, EuApps.EUMETER, FamilyTriggers.OP_WANTED) ?: return emptyList()
        return FamilyTriggers.parseWants(b.getString(FamilyTriggers.KEY_JSON))
    }

    /**
     * Tells eumeter [fire] happened, when a routine wants it. Returns at once;
     * [done] (if given) hears, on the worker thread, whether eumeter took it.
     */
    fun fire(ctx: Context, fire: FamilyTriggers.Fire, done: ((Boolean) -> Unit)? = null) {
        val app = ctx.applicationContext
        worker.execute {
            val took = runCatching {
                if (!FamilyTriggers.wanted(wanted(app), fire)) return@runCatching false
                val b = EuSeam.call(app, EuApps.EUMETER, FamilyTriggers.OP_FIRE, FamilyTriggers.toJson(fire).toString())
                b?.getBoolean("ok", false) == true
            }.getOrDefault(false)
            runCatching { done?.invoke(took) }
        }
    }

    /** Is [pkg] signed with this app's key (a family app)? The door's FAMILY_SEAM already means so; this is the second lock. */
    fun signedAlike(ctx: Context, pkg: String?): Boolean = pkg != null && runCatching {
        ctx.packageManager.checkSignatures(ctx.packageName, pkg) == PackageManager.SIGNATURE_MATCH
    }.getOrDefault(false)
}
