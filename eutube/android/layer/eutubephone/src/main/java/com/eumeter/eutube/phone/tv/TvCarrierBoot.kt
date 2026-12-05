package com.eumeter.eutube.phone.tv

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.net.Uri

/**
 * Runs once when the app's process starts, before anything else of the app (a provider that
 * provides nothing: the way to be started without an edit to SmartTube's application class). If
 * the person left "Remote control from eutube" on, the TV listens again; otherwise nothing happens.
 */
class TvCarrierBoot : ContentProvider() {
    override fun onCreate(): Boolean {
        val context = context ?: return true
        try { TvCarrier.boot(context) } catch (e: Exception) { }
        return true
    }
    override fun query(uri: Uri, projection: Array<String>?, selection: String?, selectionArgs: Array<String>?, sortOrder: String?): Cursor? = null
    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<String>?): Int = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<String>?): Int = 0
}
