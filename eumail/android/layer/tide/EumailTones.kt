package com.fsck.k9.ui.base

import android.content.Context
import android.content.res.Resources
import android.util.TypedValue
import kotlin.math.roundToInt
import net.thunderbird.components.ui.bolt.theme.EumailTide

/**
 * eumail (layer file, laid into legacy/ui/base by eumail/android/apply.py): "Tones follow the day and seasons",
 * eumail's own switch for the family's tide (eu-look EuTide; the Compose screens follow it through
 * [EumailTide], laid into Thunderbird's theme library).
 *
 * The choice is kept as every family app keeps it on the phone (eu-seam TonesPref): the app's private
 * preferences "eu-tones", key "follow", on unless the person turned it off. eumeter's "Apply to all family apps"
 * sets it through eumail's family door (EumailFamilyProvider, method "tones").
 *
 * The older screens (mail list, a mail, the composer, settings) take their colours from Android themes, which
 * cannot be changed while a screen is open: [tide] lays one of the overlays in eumail_tide_styles.xml (made from
 * eu-look's EuTide itself by eumail/android/tests/tide_test.sh --write) over a screen's theme as the screen is made.
 * Those come in coarser steps than the Compose screens' (the day in 9, the year in 5) and change when a screen is
 * opened again; a step is far below what an eye sees.
 */
object EumailTones {
    private const val PREFS = "eu-tones"
    private const val KEY = "follow"

    @Volatile private var loaded = false

    fun enabled(ctx: Context): Boolean =
        ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY, true)

    /** The kept choice into [EumailTide.enabled], once per process (every screen is a BaseActivity: it calls [tide] first). */
    fun load(ctx: Context) {
        if (loaded) return
        EumailTide.enabled = enabled(ctx)
        loaded = true
    }

    /** The person (or eumeter's "Apply to all") turned the switch: keep it, and the Compose screens show it at once. */
    @JvmStatic
    fun set(ctx: Context, on: Boolean) {
        ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY, on).apply()
        EumailTide.enabled = on
        loaded = true
    }

    /**
     * Today's grounds over [theme] (a screen's, just made), when the tones follow and the theme is the family's own
     * dark or light (its surface says which); any other theme is left as it is.
     */
    @JvmStatic
    fun tide(ctx: Context, theme: Resources.Theme) {
        load(ctx)
        if (!EumailTide.enabled) return
        val v = TypedValue()
        if (!theme.resolveAttribute(com.google.android.material.R.attr.colorSurface, v, true)) return
        if (v.type < TypedValue.TYPE_FIRST_COLOR_INT || v.type > TypedValue.TYPE_LAST_COLOR_INT) return
        val dark = when (v.data) {
            EumailTideStyles.DARK_SURFACE -> true
            EumailTideStyles.LIGHT_SURFACE -> false
            else -> return
        }
        val t = EumailTide.now()
        val d = ((t.day + 1f) / EumailTideStyles.DAY_STEP).roundToInt().coerceIn(0, EumailTideStyles.DAYS - 1)
        val s = ((t.season + 1f) / EumailTideStyles.SEASON_STEP).roundToInt().coerceIn(0, EumailTideStyles.SEASONS - 1)
        theme.applyStyle(EumailTideStyles.style(dark, d, s), true)
    }
}
