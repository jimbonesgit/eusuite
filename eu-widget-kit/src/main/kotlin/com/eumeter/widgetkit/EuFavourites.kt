package com.eumeter.widgetkit

import android.content.Context
import android.net.Uri

/**
 * FAVOURITE COLOURS, SHARED. When eumeter is installed (and signed like this
 * app) the list IS eumeter's own — the colours starred in its pickers show
 * here, and one starred here shows there. Without eumeter the app keeps a
 * list of its own, so the widgets are whole on any phone and any launcher.
 *
 * Blocking (a provider call or a small file): call off the main thread.
 */
object EuFavourites {
    private val EUMETER: Uri = Uri.parse("content://com.eumeter.app.colours")

    fun list(ctx: Context): List<String> = remote(ctx, "list", null) ?: local(ctx)

    fun add(ctx: Context, hex: String): List<String> {
        val h = normaliseHex(hex) ?: return list(ctx)
        return remote(ctx, "add", h) ?: (local(ctx).let { if (h in it) it else it + h }).also { keep(ctx, it) }
    }

    fun remove(ctx: Context, hex: String): List<String> {
        val h = normaliseHex(hex) ?: return list(ctx)
        return remote(ctx, "remove", h) ?: (local(ctx) - h).also { keep(ctx, it) }
    }

    /** True when the list shown is eumeter's (said on the set-up screen, so it is no surprise). */
    fun shared(ctx: Context): Boolean = remote(ctx, "list", null) != null

    private fun remote(ctx: Context, method: String, arg: String?): List<String>? = runCatching {
        ctx.contentResolver.call(EUMETER, method, arg, null)?.getStringArrayList("colours")
            ?.mapNotNull { normaliseHex(it) }
    }.getOrNull()

    private fun prefs(ctx: Context) = ctx.applicationContext.getSharedPreferences("eu-widget-kit", Context.MODE_PRIVATE)
    private fun local(ctx: Context): List<String> =
        prefs(ctx).getString("favourites", "").orEmpty().split(',').mapNotNull { normaliseHex(it) }
    private fun keep(ctx: Context, list: List<String>) { prefs(ctx).edit().putString("favourites", list.joinToString(",")).apply() }
}
