package com.eumeter.seam

import android.content.Context

/**
 * THIS APP'S THEME CHOICE, on the phone, for an app that has no theme
 * setting of its own (eu-look EuTheme: "dark", "light" or "system"). Kept in
 * the app's own private preferences; nothing kept = dark (docs/FAMILY_UI.md §19).
 *
 *     EuTheme.keptIn(ThemePref.get(this)) { ThemePref.set(this, it) }
 */
object ThemePref {
    private const val PREFS = "eu-theme"
    private const val KEY = "choice"

    /** The stored word, or null when the person never chose. */
    fun get(ctx: Context): String? =
        ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, null)

    fun set(ctx: Context, key: String) {
        ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY, key).apply()
    }
}
