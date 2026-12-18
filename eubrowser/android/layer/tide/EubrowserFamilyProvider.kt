package org.mozilla.fenix.theme

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.net.Uri
import android.os.Bundle

/**
 * eubrowser (layer file, laid by eubrowser/android/apply.py): eubrowser's family door on the phone,
 * `com.eumeter.eubrowser.family`, guarded by the family's signature-level FAMILY_SEAM (eu-seam's manifest says what
 * that is: granted silently, only to apps signed with the family's key, never asked of a person, reaching nothing but
 * the family's own doors).
 *
 * It answers only what eu-seam's EuFamilyProvider answers for every family app and eubrowser has: "hello", and
 * "tones" (eu-common TonesFamily: eumeter's "Apply to all family apps", "on"/"off", only eumeter may set it), the same
 * switch as Settings › Customize › "Tones follow the day and seasons". Anything else is absent (null).
 */
class EubrowserFamilyProvider : ContentProvider() {
    override fun onCreate() = true

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle? = runCatching {
        when (method) {
            "hello" -> Bundle().apply {
                putString("app", "eubrowser")
                putInt("version", 1)
                putStringArrayList("offers", arrayListOf("tones"))
            }
            "tones" -> tones(arg)
            else -> null
        }
    }.getOrNull()

    /** eu-seam TonesPref.answer's rule, as eubrowser has no eu-seam: eumeter only, a plain on/off only, else absent. */
    private fun tones(arg: String?): Bundle? {
        if (callingPackage != "com.eumeter.app") return null
        val on = when (arg?.trim()?.lowercase()) {
            "on", "true", "1" -> true
            "off", "false", "0" -> false
            else -> return null
        }
        EubrowserTones.set(context ?: return null, on)
        return Bundle().apply { putBoolean("ok", true); putBoolean("on", on) }
    }

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor? = null
    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?) = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?) = 0
}
