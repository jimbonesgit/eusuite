package com.eumeter.seam

import android.content.ContentProvider
import android.content.ContentValues
import android.content.pm.PackageManager
import android.database.Cursor
import android.net.Uri
import android.os.Bundle

/**
 * THE ONE DOOR each family app opens to the others on the phone
 * (authority `com.eumeter.<name>.family`, guarded by FAMILY_SEAM).
 *
 * It answers `hello` itself — `{version, app, offers}` — and `tones`
 * (eumeter setting this app's tones switch: [TonesPref]), and passes every
 * other method to the app's [EuOffers], found by the manifest meta-data
 * `com.eumeter.seam.offers`. Not a table: query/insert/update/delete are
 * refused; everything goes through `call`.
 *
 * Found lazily and by name, not registered in Application.onCreate: Android
 * starts providers BEFORE the application object, so a registry filled
 * there could be empty when the first call lands.
 */
class EuFamilyProvider : ContentProvider() {

    @Volatile private var offers: EuOffers? = null
    @Volatile private var looked = false

    override fun onCreate(): Boolean {
        // every family app follows eumeter's "Hide the clock" from its first moment (ClockFollow)
        context?.let { c -> runCatching { ClockFollow.start(c) } }
        // and knows its screen in front, so what it opens in another family app lies over it (EuSeam.open)
        context?.let { c -> runCatching { EuFront.start(c) } }
        // and says "check, if you have not lately" to euinstaller, where there is one (EuNudge: later, on a thread of its own)
        context?.let { c -> runCatching { EuNudge.atStart(c) } }
        return true
    }

    private fun offers(): EuOffers? {
        if (looked) return offers
        synchronized(this) {
            if (!looked) {
                offers = runCatching {
                    val ctx = context ?: return@runCatching null
                    val info = ctx.packageManager.getApplicationInfo(ctx.packageName, PackageManager.GET_META_DATA)
                    val name = info.metaData?.getString(META_OFFERS) ?: return@runCatching null
                    val cls = Class.forName(if (name.startsWith(".")) ctx.packageName + name else name)
                    cls.getDeclaredConstructor().newInstance() as EuOffers
                }.getOrNull()
                looked = true
            }
        }
        return offers
    }

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle? {
        val ctx = context ?: return null
        return runCatching {
            when (method) {
                EuSeam.HELLO -> Bundle().apply {
                    putInt(EuSeam.KEY_VERSION, EuSeam.VERSION)
                    putString(EuSeam.KEY_APP, com.eumeter.common.EuApps.byPackage(ctx.packageName)?.name ?: ctx.packageName)
                    putStringArrayList(EuSeam.KEY_OFFERS, ArrayList(offers()?.offers(ctx).orEmpty() + com.eumeter.common.TonesFamily.OP + backupOffers(ctx)))
                }
                // every app's tones switch, set by eumeter's "Apply to all family apps" (TonesPref)
                com.eumeter.common.TonesFamily.OP -> TonesPref.answer(ctx, arg, callingPackage)?.apply {
                    putInt(EuSeam.KEY_VERSION, EuSeam.VERSION)
                }
                // how a restore handed over by eusafe went (EuBackup)
                EuBackup.RESTORE_STATUS -> EuBackup.answerStatus(callingPackage)
                else -> offers()?.answer(ctx, method, arg, extras, callingPackage)?.apply {
                    if (!containsKey(EuSeam.KEY_VERSION)) putInt(EuSeam.KEY_VERSION, EuSeam.VERSION)
                }
            }
        }.getOrNull()
    }

    /** `backup` / `restore`, listed when the app answers them (EuBackup). */
    private fun backupOffers(ctx: android.content.Context): List<String> {
        val o = offers() ?: return emptyList()
        return buildList {
            if (runCatching { o.backup(ctx) }.getOrNull() != null) add(EuBackup.BACKUP)
            if (runCatching { o.restore(ctx) }.getOrNull() != null) add(EuBackup.RESTORE)
        }
    }

    /**
     * THE FILES THIS DOOR OPENS: `…/backup` (read) and `…/restore` (write),
     * streamed through a pipe, for eusafe alone ([EuBackup]); any other path
     * only when the app's [EuOffers.openFile] answers it (it checks the
     * caller), else absent.
     */
    override fun openFile(uri: Uri, mode: String): android.os.ParcelFileDescriptor? {
        val ctx = context ?: throw java.io.FileNotFoundException("absent")
        return when (uri.pathSegments.firstOrNull()) {
            EuBackup.BACKUP, EuBackup.RESTORE -> EuBackup.open(ctx, offers(), uri, mode, callingPackage)
            else -> offers()?.openFile(ctx, uri, mode, callingPackage) ?: throw java.io.FileNotFoundException("absent")
        }
    }

    override fun query(uri: Uri, p: Array<out String>?, s: String?, a: Array<out String>?, o: String?): Cursor? = null
    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, s: String?, a: Array<out String>?): Int = 0
    override fun update(uri: Uri, values: ContentValues?, s: String?, a: Array<out String>?): Int = 0

    companion object {
        const val META_OFFERS = "com.eumeter.seam.offers"
    }
}
