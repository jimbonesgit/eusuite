package org.mozilla.fenix.theme

import android.app.Activity
import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.core.content.ContextCompat
import org.mozilla.fenix.R
import org.mozilla.fenix.ext.components
import kotlin.math.roundToInt

/**
 * eubrowser (layer file, laid by eubrowser/android/apply.py): "Tones follow the day and seasons", eubrowser's own
 * switch for the family's tide (eu-look EuTide; the recipe here is [EubrowserTide], the Compose screens take it in
 * EubrowserTideTheme.kt).
 *
 * The choice is kept as every family app keeps it on the phone (eu-seam TonesPref): the app's private preferences
 * "eu-tones", key "follow", on unless the person turned it off. eumeter's "Apply to all family apps" sets it through
 * eubrowser's family door (EubrowserFamilyProvider, method "tones").
 *
 * The older screens (Settings and the other View screens) take their colours from the activity's Android theme,
 * which cannot change while it is open: [tide] lays one of the overlays in eubrowser_tide_styles.xml (made from
 * eu-look's EuTide itself by eubrowser/android/tests/tide_test.sh --write) over it as it is made. Those come in
 * coarser steps than the Compose screens' (the day in 9, the year in 5) and change when the activity is made again
 * (a new start, a theme change, the switch); a step is far below what an eye sees. [window] moves the window's own
 * ground behind the home page (Firefox sets it from a fixed colour, or the home's gradient, outside any theme).
 *
 * Never moved: a private tab's grounds, the OLED theme, a wallpaper the person chose, and web pages (their own
 * colours, always).
 */
object EubrowserTones {
    private const val PREFS = "eu-tones"
    private const val KEY = "follow"

    @Volatile private var loaded = false

    fun enabled(ctx: Context): Boolean =
        ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY, true)

    /** The kept choice into [EubrowserTide.enabled], once per process (the activity calls [tide] before any screen). */
    fun load(ctx: Context) {
        if (loaded) return
        EubrowserTide.enabled = enabled(ctx)
        loaded = true
    }

    /** The person (or eumeter's "Apply to all") turned the switch: keep it; the Compose screens show it at once. */
    fun set(ctx: Context, on: Boolean) {
        ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY, on).apply()
        EubrowserTide.enabled = on
        loaded = true
    }

    private fun following(activity: Activity): Boolean {
        load(activity)
        return EubrowserTide.enabled && !activity.components.settings.shouldUseOledTheme
    }

    /**
     * Today's grounds over [theme] (the activity's, just set), when the tones follow and the theme is Firefox's own
     * light or dark (its surface says which); the private theme, or any other, is left as it is.
     */
    fun tide(activity: Activity, theme: Resources.Theme) {
        if (!following(activity)) return
        val v = TypedValue()
        if (!theme.resolveAttribute(com.google.android.material.R.attr.colorSurface, v, true)) return
        if (v.type < TypedValue.TYPE_FIRST_COLOR_INT || v.type > TypedValue.TYPE_LAST_COLOR_INT) return
        val dark = when (v.data) {
            EubrowserTideStyles.DARK_SURFACE -> true
            EubrowserTideStyles.LIGHT_SURFACE -> false
            else -> return
        }
        val t = EubrowserTide.now()
        val d = ((t.day + 1f) / EubrowserTideStyles.DAY_STEP).roundToInt().coerceIn(0, EubrowserTideStyles.DAYS - 1)
        val s = ((t.season + 1f) / EubrowserTideStyles.SEASON_STEP).roundToInt().coerceIn(0, EubrowserTideStyles.SEASONS - 1)
        theme.applyStyle(EubrowserTideStyles.style(dark, d, s), true)
    }

    /**
     * The window's ground behind the home page, moved by today's tide: Firefox's plain surface, or ([homeGradient])
     * the home's own gradient (the family's warm dark in the dark theme). False, and nothing done, when the tones
     * do not follow: the caller then sets Firefox's own as before. Never called for a private tab.
     */
    fun window(activity: Activity, homeGradient: Boolean): Boolean {
        if (!following(activity)) return false
        val window = activity.window ?: return false
        val dark = (activity.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
        fun colour(id: Int) = Color(ContextCompat.getColor(activity, id))
        val texts = listOf(colour(R.color.fx_mobile_on_background), colour(R.color.fx_mobile_on_surface), colour(R.color.fx_mobile_on_surface_variant))
        val t = EubrowserTide.now()
        fun moved(id: Int) = EubrowserTide.shadeReadable(colour(id), texts, t, dark).toArgb()
        window.setBackgroundDrawable(
            if (homeGradient) {
                GradientDrawable(
                    GradientDrawable.Orientation.TOP_BOTTOM,
                    intArrayOf(moved(R.color.homepage_edge_to_edge_gradient_start), moved(R.color.homepage_edge_to_edge_gradient_end)),
                )
            } else {
                ColorDrawable(moved(R.color.fx_mobile_surface))
            },
        )
        return true
    }
}
