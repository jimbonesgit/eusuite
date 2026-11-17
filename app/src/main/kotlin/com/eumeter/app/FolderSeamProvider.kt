package com.eumeter.app

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.net.Uri
import android.os.Binder
import android.os.Bundle
import com.eumeter.app.ui.widgets.WidgetsEntryPoint
import dagger.hilt.android.EntryPointAccessors
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking

/**
 * WHERE EUMETER'S FOLDER IS — and nothing else (Jim, 2026-11-17: eufiles
 * "should be able to recognise [eumeter] and just need to be given
 * permission"). eufiles connects to the eumeter folder to list each
 * device's folders there; until now that meant walking the system folder
 * picker from the top. Over this seam it learns the folder's LOCATION, so
 * it can open the picker already on it (or, holding All-files access, use
 * the path) — one consent instead of a search.
 *
 *   "where" → "tree": the folder's tree URI as eumeter keeps it, absent
 *             when no folder has been chosen yet
 *
 * Our own signed apps only (FOLDER_SEAM). It hands out a location, never
 * access and never a byte of the record: the caller still needs Android's
 * own grant to look inside. Adds no permission to eumeter.
 */
class FolderSeamProvider : ContentProvider() {
    override fun onCreate(): Boolean = true

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle? {
        if (method != "where") return null
        val ctx = context?.applicationContext ?: return null
        val token = Binder.clearCallingIdentity()
        try {
            val settings = EntryPointAccessors.fromApplication(ctx, WidgetsEntryPoint::class.java).settings()
            val tree = runBlocking { settings.storageFolderUri.first() }
            return Bundle().apply { if (!tree.isNullOrBlank()) putString("tree", tree) }
        } finally { Binder.restoreCallingIdentity(token) }
    }

    override fun query(uri: Uri, projection: Array<String>?, selection: String?, selectionArgs: Array<String>?, sortOrder: String?): Cursor? = null
    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<String>?): Int = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<String>?): Int = 0
}
