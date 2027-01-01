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
 * Read-only; writes are refused. Also the door to eumeter's bell (Bell.kt):
 * `bell`, `bellSettings`, `bellClear`.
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
        // EUMETER'S BELL (Bell.kt): eumeter's switches come with every ask, so
        // euhome always holds the latest and acts on them while eumeter sleeps.
        when (method) {
            METHOD_BELL, METHOD_BELL_SETTINGS -> {
                if (arg != null) Bell.setSettings(ctx, com.eumeter.common.NotifBell.Settings.parse(arg))
                return if (method == METHOD_BELL) Bell.answer(ctx) else Bundle()
            }
            // where the person is, said at once (the broadcast FamilyContextReceiver hears may be put off for minutes)
            METHOD_CONTEXT -> { Bell.adoptEarlierQuiet(ctx); Bell.follow(ctx, com.eumeter.common.FamilyContext.parse(arg)); return Bundle() }
            METHOD_BELL_CLEAR -> { Bell.clear(ctx, arg?.toLongOrNull() ?: 0L); return Bundle() }
            METHOD_BELL_SEEN -> { Bell.seen(ctx, arg?.toLongOrNull() ?: System.currentTimeMillis()); return Bundle() }
        }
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
        /** The bell: arg = eumeter's settings (NotifBell.Settings.format), answer = Bell.answer. */
        const val METHOD_BELL = "bell"
        /** eumeter's settings alone (arg as above). */
        const val METHOD_BELL_SETTINGS = "bellSettings"
        /** eumeter's word on where the person is: arg = FamilyContext's JSON. */
        const val METHOD_CONTEXT = "context"
        /** Lets everything (since arg ms) go from the bell. */
        const val METHOD_BELL_CLEAR = "bellClear"
        /** eumeter's bell was looked over at arg ms: what came before is seen, and not brought back one by one (Bell.afterward). */
        const val METHOD_BELL_SEEN = "bellSeen"
    }
}
