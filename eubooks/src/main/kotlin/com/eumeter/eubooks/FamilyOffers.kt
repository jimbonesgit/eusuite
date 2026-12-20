package com.eumeter.eubooks

import android.content.Context
import android.os.Bundle
import com.eumeter.seam.EuBackup
import com.eumeter.seam.EuCarry
import com.eumeter.seam.EuOffers

/**
 * WHAT EUBOOKS OFFERS THE FAMILY on the phone (eu-seam): its carry folder to eusync, while "Keep your books on all your
 * devices" is on (core BookCarry), and `backup` / `restore` for eusafe's sealed backups: the books, highlights, places and
 * settings. The copies eubooks makes of PDFs and Kindle files are left out: they are made again from the books.
 */
class FamilyOffers : EuOffers {
    override fun offers(ctx: Context): List<String> = EuCarry.offers(ctx)
    override fun answer(ctx: Context, method: String, arg: String?, extras: Bundle?): Bundle? = null
    override fun answer(ctx: Context, method: String, arg: String?, extras: Bundle?, caller: String?): Bundle? = EuCarry.answer(ctx, method, arg, extras, caller)

    override fun backup(ctx: Context): EuBackup.Source = EuBackup.Source { out ->
        EuBackup.writeAppData(ctx, out, skipFiles = { p -> p.startsWith("read/") || p.startsWith("carry/files/") || p.endsWith(".part") })
    }

    override fun restore(ctx: Context): EuBackup.Sink = EuBackup.Sink { input -> EuBackup.stageRestore(ctx, input, "eubooks") }
}
