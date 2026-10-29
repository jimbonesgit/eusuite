package com.eumeter.eulock

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.Bundle

/**
 * The seam eumeter reads notification PRESENCE over: one column, the
 * packages that have a notification right now. Protected by LOCK_SEAM
 * (signature), like the action receiver — only our own apps may ask.
 * Read-only; writes are refused.
 */
class NotifProvider : ContentProvider() {
    override fun onCreate(): Boolean = true

    override fun query(uri: Uri, projection: Array<String>?, selection: String?, selectionArgs: Array<String>?, sortOrder: String?): Cursor {
        val c = MatrixCursor(arrayOf(COLUMN_PACKAGE))
        NotifService.packages.sorted().forEach { c.addRow(arrayOf(it)) }
        return c
    }

    /** "state" → whether notification access is granted to eulock. */
    override fun call(method: String, arg: String?, extras: Bundle?): Bundle? {
        if (method != METHOD_STATE) return null
        val ctx = context ?: return null
        return Bundle().apply { putBoolean(KEY_ENABLED, NotifService.enabled(ctx)) }
    }

    override fun getType(uri: Uri): String = "vnd.android.cursor.dir/vnd.eumeter.eulock.notif"
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<String>?): Int = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<String>?): Int = 0

    companion object {
        const val AUTHORITY = "com.eumeter.eulock.notifs"
        val URI: Uri = Uri.parse("content://$AUTHORITY/packages")
        const val COLUMN_PACKAGE = "package"
        const val METHOD_STATE = "state"
        const val KEY_ENABLED = "enabled"
    }
}
