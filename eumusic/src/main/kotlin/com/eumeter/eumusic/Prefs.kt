package com.eumeter.eumusic

import android.content.Context

/** eumusic's own settings on this phone. What was played is never written down. */
class Prefs(ctx: Context) {
    private val p = ctx.applicationContext.getSharedPreferences("eumusic", Context.MODE_PRIVATE)
    private fun text(k: String) = p.getString(k, null)
    private fun set(k: String, v: String?) = p.edit().putString(k, v).apply()

    /** Starting one pauses the others. */
    var oneAtATime: Boolean get() = p.getBoolean("one", true); set(v) = p.edit().putBoolean("one", v).apply()
    /** The apps that have a tile (core Shelf). */
    var shelf: String? get() = text("shelf"); set(v) = set("shelf", v)
    /** Apps whose tile was taken off. */
    var off: Set<String> get() = p.getStringSet("off", emptySet()).orEmpty().toSet(); set(v) = p.edit().putStringSet("off", v).apply()
    /** Where the tiles stand (ui-core FolderLayout). */
    var layout: String? get() = text("layout"); set(v) = set("layout", v)
}
