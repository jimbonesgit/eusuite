package com.eumeter.eusync

import android.content.BroadcastReceiver
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.database.Cursor
import android.net.Uri
import org.json.JSONObject

/**
 * A DEBUG BUILD ONLY: eusync carries with a stand-in for Google Drive on the test computer instead of Google
 * (eusync/tests/standin_drive.py; [GoogleStandIn]), and back:
 *   adb shell am broadcast -n com.eumeter.eusync/.TestDrive --es url http://10.0.2.2:<port> --es folder <a folder id there>
 *   adb shell am broadcast -n com.eumeter.eusync/.TestDrive            (back to Google; the made-up record is taken away)
 * Only the emulator's name for its own computer is taken (10.0.2.2); anything else is refused and Google stays.
 * And only on an emulator that holds nothing real ([refusal]): install-phone.sh puts debug builds on a person's own
 * phone, where a record carried to a stand-in would be compared with an empty folder. There it answers why not and
 * changes nothing.
 *
 * With `folder`, a made-up record is put in eusync's list: the main record, carried in that folder of the stand-in.
 * It has no folder of eumeter's behind it (the place it names does not exist), so a run of the record itself fails
 * and says so; what this is for needs none: eusafe's ask for its vault ([EusyncWorker.vaultNow]) leaves the record
 * alone and carries eusafe's folder through the family's door, the whole real way.
 */
class TestDrive : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        refusal(ctx)?.let { resultData = "refused: $it"; return }
        val url = intent.getStringExtra("url")?.trimEnd('/')?.takeIf { it.startsWith(HOST) }
        val folder = intent.getStringExtra("folder")?.takeIf { url != null && it.isNotBlank() }
        val prefs = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val store = EusyncStore.get(ctx)
        prefs.getString(ROOM, null)?.let { store.removeRoom(it) }
        prefs.edit().apply {
            if (url == null) remove(KEY) else putString(KEY, url)
            if (folder == null) remove(ROOM) else putString(ROOM, folder)
        }.commit()
        GoogleStandIn.base = url
        if (folder != null) store.putRoom(EusyncStore.Room(
            key = folder, name = "A made-up record", recipe = "gdrive", endpoint = JSONObject().put("folderId", folder),
            localDirUri = "content://com.eumeter.eusync.teststart/no-record-here", hosting = true, kind = "main",
        ))
        resultData = if (url == null) "Google" else "$url" + (folder?.let { ", a made-up record in $it" } ?: "")
    }

    companion object {
        const val HOST = "http://10.0.2.2:"
        const val PREFS = "test_drive"
        const val KEY = "url"
        const val ROOM = "room"

        /** Why this is no phone for a stand-in; null on an emulator with no sign-in and no record but the made-up one. */
        fun refusal(ctx: Context): String? {
            val made = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(ROOM, null)
            return when {
                android.os.Build.HARDWARE !in setOf("ranchu", "goldfish") -> "not an emulator"
                com.google.android.gms.auth.api.signin.GoogleSignIn.getLastSignedInAccount(ctx) != null -> "a Google account is signed in here"
                EusyncStore.get(ctx).rooms().any { it.key != made } -> "this eusync has a record of its own"
                else -> null
            }
        }
    }
}

/** Runs before anything of the app when its process starts: the stand-in chosen last time is in place again. */
class TestDriveStart : ContentProvider() {
    override fun onCreate(): Boolean {
        val ctx = context ?: return true
        GoogleStandIn.base = if (android.os.Build.HARDWARE in setOf("ranchu", "goldfish")) ctx.getSharedPreferences(TestDrive.PREFS, Context.MODE_PRIVATE).getString(TestDrive.KEY, null) else null
        return true
    }
    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor? = null
    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = 0
}
