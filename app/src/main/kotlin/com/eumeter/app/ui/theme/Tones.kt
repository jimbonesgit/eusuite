package com.eumeter.app.ui.theme

import android.content.Context
import com.eumeter.look.EuTide

/**
 * "Tones follow the day and seasons" (Settings › Appearance): on by default,
 * this phone only — a preference of the device, never the record. The look
 * itself is eu-look's [EuTide]; this keeps the switch and hands it over.
 */
object Tones {
    private const val PREFS = "eumeter_look"
    private const val KEY = "tones_follow_day"

    fun follows(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY, true)

    fun setFollows(context: Context, on: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY, on).apply()
        EuTide.enabled = on
    }

    /** At start-up: the theme reads the device's choice. */
    fun load(context: Context) { EuTide.enabled = follows(context) }
}
