package com.eumeter.eureferences

import android.app.Application
import android.content.Context
import android.os.Bundle
import com.eumeter.seam.EuBackup
import com.eumeter.seam.EuCarry
import com.eumeter.seam.EuOffers
import java.io.File

/** Where the phone keeps the PDFs it asked for, and the words of the ask (docs/EUREFERENCES.md "A PDF on the phone, when asked for"). */
object PdfHome {
    fun keep(ctx: Context): File = File(ctx.filesDir, "pdf")
    /** In the answer to `carryList`: the files this phone wants, "files/<hash>\t<size>" a line. eusync brings the pieces of these and of no others. */
    const val WANT = "want"
    /** What eusync says in its hello when it honours [WANT]. Without it eureferences never opens its carry folder. */
    const val WANT_OFFER = "carryWant"
    /** Asked of eusync with the app's name: look at this app's carry folder now. */
    const val NOW = "carryNow"
    /** What eusync says in its hello when it carries the library's lines (docs/EUREFERENCES.md "The same library on every device"). */
    const val LIBRARY_OFFER = "carryLibrary"
}

/**
 * What eureferences offers the family over its door (eu-seam): its library and settings, to eusafe's sealed backups; and
 * its carry folder to eusync, once the person asked for a PDF and said eusync may bring it. With the folder's list goes
 * what this phone wants ([PdfHome.WANT]), which is all eusync is to bring.
 */
class FamilyOffers : EuOffers {
    override fun offers(ctx: Context): List<String> = EuCarry.offers(ctx)
    override fun answer(ctx: Context, method: String, arg: String?, extras: Bundle?): Bundle? = null
    override fun answer(ctx: Context, method: String, arg: String?, extras: Bundle?, caller: String?): Bundle? =
        EuCarry.answer(ctx, method, arg, extras, caller)?.also { b ->
            if (method == "carryList") b.putString(PdfHome.WANT, com.eumeter.eureferences.PdfKeep(EuCarry.root(ctx), PdfHome.keep(ctx)) { f, t -> com.eumeter.common.SafeFile.writeText(f, t) }.wantText())
        }
    // a PDF that was fetched can be fetched again, and pieces on their way are no part of the library: neither goes into a backup
    override fun backup(ctx: Context): EuBackup.Source = EuBackup.Source { out -> EuBackup.writeAppData(ctx, out, skipFiles = { it.endsWith(".tmp") || it.endsWith(".part") || it.startsWith("carry/files/") || (it.startsWith("pdf/") && it.endsWith(".pdf")) ||
        // which device this is, and its lines for the others, are not the library: a backup put back, here or on a new phone, joins the carried library as a device of its own
        it == "library/sync.json" || it.startsWith("carry/log/") }) }
    override fun restore(ctx: Context): EuBackup.Sink = EuBackup.Sink { input -> EuBackup.stageRestore(ctx, input, "eureferences") }
}

/** A backup handed back is put in place as the process starts, before the library is read. */
class ReferencesApplication : Application() {
    override fun onCreate() { EuBackup.applyPendingRestore(this); super.onCreate() }
}
