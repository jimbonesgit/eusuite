package com.eumeter.app.widget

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
 * ONE SET OF FAVOURITE COLOURS FOR THE FAMILY (2026-11-17). The family's
 * home-screen widgets (the shared widget kit's set-up screen) offer the
 * favourites saved in eumeter's own colour pickers, and a colour starred
 * there is a favourite here — the same list (SettingsDataStore), not a copy.
 *
 *   "list"           → the favourites, in the order they were saved
 *   "add"    (arg)   → save "#RRGGBB"
 *   "remove" (arg)   → forget it
 *
 * Our own signed apps only (COLOUR_SEAM). It reads nothing else of eumeter.
 */
class ColourSeamProvider : ContentProvider() {
    override fun onCreate(): Boolean = true

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle? {
        val ctx = context?.applicationContext ?: return null
        val token = Binder.clearCallingIdentity()
        try {
            val settings = EntryPointAccessors.fromApplication(ctx, WidgetsEntryPoint::class.java).settings()
            val hex = arg?.trim()?.uppercase()?.takeIf { Regex("#[0-9A-F]{6}").matches(it) }
            return runBlocking {
                when (method) {
                    "add" -> if (hex != null) settings.addFavouriteColour(hex)
                    "remove" -> if (hex != null) settings.removeFavouriteColour(hex)
                }
                Bundle().apply { putStringArrayList("colours", ArrayList(settings.favouriteColours.first())) }
            }
        } finally { Binder.restoreCallingIdentity(token) }
    }

    override fun query(uri: Uri, projection: Array<String>?, selection: String?, selectionArgs: Array<String>?, sortOrder: String?): Cursor? = null
    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<String>?): Int = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<String>?): Int = 0
}
