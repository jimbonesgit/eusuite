package com.eumeter.app

import android.content.ContentProvider
import android.content.ContentValues
import android.content.pm.LauncherApps
import android.content.pm.ShortcutInfo
import android.database.Cursor
import android.graphics.Bitmap
import android.graphics.Canvas
import android.net.Uri
import android.os.Binder
import android.os.Build
import android.os.Bundle
import android.os.Process

/**
 * THE SEAM EUMESSAGES SPEAKS OVER (Jim, 2026-11-13: "build off eumeter as
 * launcher"). Android lets only the phone's HOME APP see and open the
 * conversation shortcuts other apps publish (a chat in WhatsApp, in
 * Signal…). When eumeter is the home app it can therefore do three things
 * eumessages cannot do for itself, and this provider does exactly those,
 * for our own apps only (MESSAGES_SEAM is signature-level):
 *
 *   "shortcuts" (arg = package) → that app's conversation shortcuts: id, labels, rank, when last changed
 *   "icon"      (package, id)   → the shortcut's picture (the chat's face)
 *   "start"     (package, id)   → open that exact chat in its own app
 *   "state"                     → whether eumeter is the home app right now
 *
 * It adds NO permission to eumeter and reads nothing of eumeter's record:
 * it only passes on what Android already hands the home app. When eumeter
 * is not the home app every call answers launcher=false and does nothing.
 */
class MessagesSeamProvider : ContentProvider() {
    override fun onCreate(): Boolean = true

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle? {
        val ctx = context ?: return null
        val token = Binder.clearCallingIdentity()
        try {
            val apps = ctx.getSystemService(LauncherApps::class.java) ?: return null
            val home = runCatching { apps.hasShortcutHostPermission() }.getOrDefault(false)
            val out = Bundle().apply { putBoolean(KEY_LAUNCHER, home) }
            if (!home || method == METHOD_STATE) return out
            val pkg = arg ?: extras?.getString(KEY_PACKAGE) ?: return out
            val user = Process.myUserHandle()
            fun find(ids: List<String>?): List<ShortcutInfo> = runCatching {
                var flags = LauncherApps.ShortcutQuery.FLAG_MATCH_DYNAMIC or LauncherApps.ShortcutQuery.FLAG_MATCH_PINNED or LauncherApps.ShortcutQuery.FLAG_MATCH_MANIFEST
                // "cached" = the long-lived shortcut Android keeps for a chat once a message of it has been notified
                if (Build.VERSION.SDK_INT >= 30) flags = flags or LauncherApps.ShortcutQuery.FLAG_MATCH_CACHED
                val q = LauncherApps.ShortcutQuery().setPackage(pkg).setQueryFlags(flags)
                if (ids != null) q.setShortcutIds(ids)
                apps.getShortcuts(q, user).orEmpty()
            }.getOrDefault(emptyList())
            when (method) {
                METHOD_SHORTCUTS -> {
                    val list = find(null).filter { it.isEnabled }
                    out.putStringArray(KEY_IDS, list.map { it.id }.toTypedArray())
                    out.putStringArray(KEY_LABELS, list.map { it.shortLabel?.toString().orEmpty() }.toTypedArray())
                    out.putStringArray(KEY_LONG_LABELS, list.map { it.longLabel?.toString().orEmpty() }.toTypedArray())
                    out.putStringArray(KEY_CATEGORIES, list.map { it.categories?.joinToString(" ").orEmpty() }.toTypedArray())
                    out.putIntArray(KEY_RANKS, list.map { it.rank }.toIntArray())
                    out.putLongArray(KEY_CHANGED, list.map { it.lastChangedTimestamp }.toLongArray())
                    out.putBooleanArray(KEY_MANIFEST, list.map { it.isDeclaredInManifest }.toBooleanArray())
                }
                METHOD_ICON -> {
                    val info = find(listOf(extras?.getString(KEY_ID) ?: return out)).firstOrNull() ?: return out
                    val d = runCatching { apps.getShortcutIconDrawable(info, 0) }.getOrNull() ?: return out
                    val bmp = Bitmap.createBitmap(ICON_PX, ICON_PX, Bitmap.Config.ARGB_8888)
                    d.setBounds(0, 0, ICON_PX, ICON_PX); d.draw(Canvas(bmp))
                    out.putParcelable(KEY_ICON, bmp)
                }
                METHOD_START -> out.putBoolean(KEY_OK, runCatching {
                    apps.startShortcut(pkg, extras?.getString(KEY_ID) ?: return out, null, null, user); true
                }.getOrDefault(false))
            }
            return out
        } finally { Binder.restoreCallingIdentity(token) }
    }

    override fun query(uri: Uri, projection: Array<String>?, selection: String?, selectionArgs: Array<String>?, sortOrder: String?): Cursor? = null
    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<String>?): Int = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<String>?): Int = 0

    companion object {
        const val METHOD_STATE = "state"
        const val METHOD_SHORTCUTS = "shortcuts"
        const val METHOD_ICON = "icon"
        const val METHOD_START = "start"
        const val KEY_LAUNCHER = "launcher"
        const val KEY_PACKAGE = "package"
        const val KEY_ID = "id"
        const val KEY_IDS = "ids"
        const val KEY_LABELS = "labels"
        const val KEY_LONG_LABELS = "longLabels"
        const val KEY_CATEGORIES = "categories"
        const val KEY_RANKS = "ranks"
        const val KEY_CHANGED = "changed"
        const val KEY_MANIFEST = "manifest"
        const val KEY_ICON = "icon"
        const val KEY_OK = "ok"
        private const val ICON_PX = 192
    }
}
