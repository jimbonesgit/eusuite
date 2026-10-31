package com.eumeter.euhome

import com.eumeter.eulock.NotifService
import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.Bundle

/**
 * The seam eumeter reads notification PRESENCE over: one column, the
 * packages that have a notification right now. Protected by HOME_SEAM
 * (signature), like the action receiver — only our own apps may ask.
 * Read-only; writes are refused.
 */
class NotifProvider : ContentProvider() {
    override fun onCreate(): Boolean = true

    override fun query(uri: Uri, projection: Array<String>?, selection: String?, selectionArgs: Array<String>?, sortOrder: String?): Cursor {
        val c = MatrixCursor(arrayOf(COLUMN_PACKAGE))
        val ctx = context ?: return c
        NotifService.packages(ctx).sorted().forEach { c.addRow(arrayOf(it)) }
        return c
    }

    /** "state" → whether access is granted, whether the listener is bound,
     *  and how many apps have a notification; "refresh" → the listener
     *  rebuilds its set first (or is asked to bind), then the same. */
    override fun call(method: String, arg: String?, extras: Bundle?): Bundle? {
        val ctx = context ?: return null
        if (method == METHOD_REFRESH) NotifService.refreshNow(ctx)
        else if (method != METHOD_STATE) return null
        return Bundle().apply {
            putBoolean(KEY_ENABLED, NotifService.enabled(ctx))
            putBoolean(KEY_CONNECTED, NotifService.connected)
            putInt(KEY_COUNT, NotifService.packages(ctx).size)
        }
    }

    override fun getType(uri: Uri): String = "vnd.android.cursor.dir/vnd.eumeter.euhome.notif"
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<String>?): Int = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<String>?): Int = 0

    companion object {
        const val AUTHORITY = "com.eumeter.euhome.notifs"
        val URI: Uri = Uri.parse("content://$AUTHORITY/packages")
        const val COLUMN_PACKAGE = "package"
        const val METHOD_STATE = "state"
        const val METHOD_REFRESH = "refresh"
        const val KEY_ENABLED = "enabled"
        const val KEY_CONNECTED = "connected"
        const val KEY_COUNT = "count"
    }
}
