package com.eumeter.eumessages

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.os.Bundle

/** A conversation another app has published as a shortcut, as the home app sees it. */
data class Shortcut(val pkg: String, val id: String, val label: String, val longLabel: String, val categories: String, val rank: Int, val changed: Long)

/**
 * WHAT THE HOME APP CAN DO FOR EUMESSAGES. Android shows other apps'
 * conversation shortcuts (each chat in WhatsApp, in Signal…) only to the
 * phone's home app. When eumeter is that app, it passes three things on
 * over a signature-only seam (eumeter's MessagesSeamProvider): the list of
 * an app's chats, each chat's picture, and "open this exact chat".
 *
 * Everything here is a bonus: without eumeter installed, or with another
 * home app, every call answers "not available" and eumessages carries on
 * with what it has by itself.
 */
object Launcher {
    private val seam = Uri.parse("content://com.eumeter.app.messages")
    @Volatile private var known = false
    @Volatile private var checkedAt = 0L

    private fun call(context: Context, method: String, arg: String? = null, extras: Bundle? = null): Bundle? =
        runCatching { context.contentResolver.call(seam, method, arg, extras) }.getOrNull()?.takeIf { it.getBoolean("launcher") }

    /** Is eumeter the home app right now? (Asked at most every half minute.) */
    fun available(context: Context): Boolean {
        val now = System.currentTimeMillis()
        if (now - checkedAt > 30_000) { known = call(context, "state") != null; checkedAt = now }
        return known
    }

    /** The app's chats, the most recently changed first (never A–Z). Empty when not available. */
    fun shortcuts(context: Context, pkg: String): List<Shortcut> {
        val b = call(context, "shortcuts", pkg) ?: return emptyList()
        val ids = b.getStringArray("ids") ?: return emptyList()
        val labels = b.getStringArray("labels"); val long = b.getStringArray("longLabels"); val cats = b.getStringArray("categories")
        val ranks = b.getIntArray("ranks"); val changed = b.getLongArray("changed"); val manifest = b.getBooleanArray("manifest")
        return ids.indices.filter { manifest?.getOrNull(it) != true }       // an app's fixed shortcuts ("New chat", "Camera") are not conversations
            .map { i -> Shortcut(pkg, ids[i], labels?.getOrNull(i).orEmpty(), long?.getOrNull(i).orEmpty(), cats?.getOrNull(i).orEmpty(), ranks?.getOrNull(i) ?: 0, changed?.getOrNull(i) ?: 0) }
            .filter { it.label.isNotBlank() }
            .sortedWith(compareByDescending<Shortcut> { it.changed }.thenBy { it.rank })
    }

    @Suppress("DEPRECATION")
    fun icon(context: Context, pkg: String, id: String): Bitmap? =
        call(context, "icon", pkg, Bundle().apply { putString("id", id) })?.getParcelable("icon") as? Bitmap

    /** Opens that exact chat in its own app. */
    fun start(context: Context, pkg: String, id: String): Boolean =
        call(context, "start", pkg, Bundle().apply { putString("id", id) })?.getBoolean("ok") == true
}
