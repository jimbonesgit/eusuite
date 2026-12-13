package com.eumeter.euhome

import android.content.Context
import android.os.Bundle
import com.eumeter.common.AppBlocks
import com.eumeter.common.EuApps
import com.eumeter.common.LetThrough
import com.eumeter.common.UseRows
import com.eumeter.seam.EuOffers

/**
 * EUHOME'S FAMILY DOOR (eu-seam, `com.eumeter.euhome.family`): app blocks
 * for eumeter's routines (eu-common AppBlocks; docs/ROUTINES.md §8). Only
 * eumeter may ask — the caller as Android names it, on a door already
 * guarded by the family's signature permission; anyone else is answered
 * as if euhome were absent.
 */
class EuhomeOffers : EuOffers {
    override fun offers(ctx: Context): List<String> = listOf(AppBlocks.OP_START, AppBlocks.OP_STOP, AppBlocks.OP_STATE, LetThrough.OP_PEOPLE, "use")

    override fun answer(ctx: Context, method: String, arg: String?, extras: Bundle?): Bundle? = null

    override fun answer(ctx: Context, method: String, arg: String?, extras: Bundle?, caller: String?): Bundle? {
        if (caller != EuApps.EUMETER.androidPackage) return null
        return when (method) {
            AppBlocks.OP_START -> {
                val asked = AppBlocks.parse(arg) ?: return Bundle().apply { putBoolean("ok", false); putString("why", "unreadable") }
                val a = Blocks.start(ctx, asked)
                Bundle().apply {
                    putBoolean("ok", a.ok)
                    a.why?.let { putString("why", it) }
                    // "ready" = something will keep the apps closed: on AND running (it was the
                    // settings switch alone, so eumeter said nothing when the service was dead)
                    putBoolean("ready", Blocks.ready(ctx))
                    a.block?.let { putLong("endAt", it.endAt); putInt("apps", it.apps) }
                }
            }
            // Nothing sent over the seam ends a running block (H4): a firm one answers "firm" as ever, a gentle one
            // "ask": eumeter's End opens this app's page on the block's own ask (MainActivity.EXTRA_END), the one
            // way a gentle block is closed. Only a block already over is settled here.
            AppBlocks.OP_STOP -> {
                val id = arg ?: return null
                AppBlocks.seamStopRefusal(Blocks.get(ctx, id), System.currentTimeMillis())?.let { why ->
                    return Bundle().apply { putBoolean("ok", false); putString("why", why) }
                }
                val a = Blocks.stop(ctx, id)
                Bundle().apply { putBoolean("ok", a.ok); a.why?.let { putString("why", it) } }
            }
            AppBlocks.OP_STATE -> Bundle().apply {
                putBoolean("ready", Blocks.ready(ctx))
                putString("blocks", AppBlocks.listJson(Blocks.pending(ctx).filterNot(BlockTrial::isTrial)))
            }
            // LET THROUGH (§8.6): the sets and people eumeter's chooser may show — names
            // and keys only, never a number — and what euhome has to apply a choice
            LetThrough.OP_PEOPLE -> Bundle().apply { putString("offer", People.offer(ctx).toJson()) }
            // block-use rows: finished blocks, for eumeter's record (FamilyUseImportUseCase)
            "use" -> {
                val parts = arg?.split("..")
                val from = parts?.getOrNull(0)?.toLongOrNull() ?: 0L
                val to = parts?.getOrNull(1)?.toLongOrNull() ?: System.currentTimeMillis()
                Bundle().apply { putString("rows", UseRows.file(Blocks.rows(ctx, from, to))) }
            }
            else -> null
        }
    }
}
