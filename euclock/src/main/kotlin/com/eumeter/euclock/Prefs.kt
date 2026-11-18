package com.eumeter.euclock

import android.content.Context

enum class ThemeMode { DARK, LIGHT, SYSTEM }

/** euclock's few settings (Settings page; the quick ones also behind the gear). */
class Prefs(ctx: Context) {
    private val p = ctx.applicationContext.getSharedPreferences("euclock", Context.MODE_PRIVATE)

    /** The family is warm and dark; euclock too unless asked otherwise. */
    var theme: ThemeMode
        get() = runCatching { ThemeMode.valueOf(p.getString("theme", null) ?: "DARK") }.getOrDefault(ThemeMode.DARK)
        set(v) = p.edit().putString("theme", v.name).apply()

    /** Show each running stopwatch in the notifications (Lap, Stop). */
    var notifications: Boolean
        get() = p.getBoolean("notifications", true)
        set(v) = p.edit().putBoolean("notifications", v).apply()

    /** The notification ask has been shown once (euclock never asks twice on its own). */
    var askedNotifications: Boolean
        get() = p.getBoolean("askedNotifications", false)
        set(v) = p.edit().putBoolean("askedNotifications", v).apply()
}
