// SPDX-License-Identifier: GPL-3.0-only
package com.eumeter.eukeyboard.fit

import android.content.Context
import android.content.SharedPreferences
import android.content.res.Configuration
import android.content.res.Resources
import android.view.View
import helium314.keyboard.latin.R
import helium314.keyboard.latin.common.Constants.Separators
import helium314.keyboard.latin.settings.Defaults
import helium314.keyboard.latin.settings.Settings
import helium314.keyboard.latin.utils.Log
import helium314.keyboard.latin.utils.ResourceUtils
import helium314.keyboard.latin.utils.SubtypeSettings

/**
 * THE STARTING STATE OF THE KEYS: one choice, "Coming from" ([EuFrom]): none of these (the default, which lies as Gboard
 * does), Gboard, Samsung's keyboard, SwiftKey, the iPhone's, or HeliBoard.
 *
 * It is a starting state and not a cage. Each time HeliBoard reads its settings, the DEFAULTS of its own size
 * settings are set here for the screen as it is now (EuFit has the arithmetic and what was measured); a default
 * is only what a setting is while the person has not set it, so:
 *  - someone who never touched a size gets Gboard's places without doing anything, on a new install and on an
 *    update alike (nothing is written, so there is no "old default" stored anywhere to tell apart);
 *  - someone who set a size, to any value, keeps it;
 *  - every slider in Appearance still moves from there, and "as in HeliBoard" gives HeliBoard's own back.
 *
 * With it go the two things that are places and not sizes: which keys stand between the comma and the space bar
 * (Gboard: the emoji key with one language; with several, no key at all and a space bar one key wider, emoji
 * and the language under a hold of the comma), and
 * the second symbols page. The look is not touched: colours, icons and shapes are the family's.
 */
object EuStart {
    const val PREF = "eu_start_like"
    /** How the language key chooses: "base" (back to the first language after typing in another) or "round". */
    const val PREF_SWITCH = "eu_language_switch"
    const val BASE = "base"
    const val ROUND = "round"
    /** Whether a hold of the comma also offers one-handed and floating. Off to start: people fell into them. */
    const val PREF_MODES = "eu_modes_keys"
    private const val PREF_DONE = "eu_start_done"
    private const val TAG = "EuStart"

    /** The keyboard the person comes from. */
    @JvmField @Volatile var from: EuFrom.Origin = EuFrom.of(EuFrom.NONE)
    /** Whether the starting state is ours (Gboard's places, or one of the others) and not HeliBoard's own. */
    private val ours get() = from.id != EuFrom.HELIBOARD

    /** What the emoji key's and the language key's switches are while the person has not set them. */
    @JvmField @Volatile var emojiKey = false
    @JvmField @Volatile var languageKey = false

    /** Whether one-handed and floating are offered under the comma (TextKeyData). */
    @JvmField @Volatile var modes = false

    /** The file a layout starts from, given HeliBoard's own [own]: of the bottom row or a page of signs (Defaults.kt). */
    @JvmStatic fun layout(own: String): String = from.layouts[own] ?: when {
        !ours -> own
        own == "symbols_shifted" -> "eu_symbols_shifted"
        own == "functional_keys" -> "eu_functional_keys"
        else -> own
    }

    /**
     * The file a keyboard's keys are read from (LayoutParser), given the one HeliBoard would read ([own]). Japanese
     * on QWERTY, with a starting state of ours, is read from Gboard's romaji keyboard as measured: the
     * second row begins at the edge and ends in ー, and the bottom row is 、 ? space 。 ◀ ▶. The subtype itself
     * stays "Japanese on QWERTY", so nobody's switched-on keyboard changes its name; someone who chose other
     * letters for Japanese, or a bottom row of their own, keeps them.
     */
    @JvmStatic fun layoutFor(type: String, language: String?, main: String?, own: String): String = when {
        !ours || language != "ja" || main != "qwerty" -> own
        type == "MAIN" -> "eu_japanese_romaji"
        type == "FUNCTIONAL" && (own.startsWith("eu_functional_keys") || own == "functional_keys") -> "functional_keys_japanese_romaji"
        else -> own
    }

    /** Whether the language key goes back to the first language (EuFit.next). */
    @JvmField @Volatile var base = true

    /** Called where HeliBoard reads its settings, before it reads them. Never throws: the defaults then stand as they were. */
    @JvmStatic fun refresh(context: Context, prefs: SharedPreferences) {
        try {
            from = EuFrom.of(prefs.getString(PREF, null))
            base = prefs.getString(PREF_SWITCH, BASE) != ROUND
            val languages = languages(prefs)
            once(prefs, languages)
            modes = prefs.getBoolean(PREF_MODES, false)
            // between the comma and the space bar, as Gboard has it for this many languages
            emojiKey = ours && languages == 1
            // with several languages Gboard has neither key there: its space bar is a key wider (measured), and the
            // language is changed under a hold of the comma or of the space bar. The key itself is one switch away.
            languageKey = false
            sizes(context, prefs)
        } catch (e: Throwable) {
            Log.w(TAG, "the defaults are left as they were: ${e.javaClass.simpleName}")
        }
    }

    private fun sizes(context: Context, prefs: SharedPreferences) {
        val res = context.resources
        val dm = res.displayMetrics
        val landscape = res.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        val at = if (landscape) 1 else 0     // HeliBoard's index: lying down 1, folded 2 (left as HeliBoard has it)
        // a start of another maker's counts its number row in; Gboard's leaves it to HeliBoard, as it always did
        val five = from.rows != null && prefs.getBoolean(Settings.PREF_SHOW_NUMBER_ROW, Defaults.PREF_SHOW_NUMBER_ROW)
        val s = if (ours) EuFit.start(dm.widthPixels, dm.heightPixels, dm.density, landscape,
            ResourceUtils.getDefaultKeyboardHeight(res, five), from.rows, if (five) 5 else 4) else null
        Defaults.PREF_KEYBOARD_HEIGHT_SCALE[at] = s?.height ?: 1f
        Defaults.PREF_BOTTOM_PADDING_SCALE[at] = s?.bottom ?: if (landscape) 0f else 1f
        Defaults.PREF_KEY_GAP_SCALE[at] = s?.gap ?: 1f
        if (!landscape) Defaults.PREF_SIDE_PADDING_SCALE[0] = s?.side ?: 0f
    }

    /**
     * The height of the strip above the keys, in px. HeliBoard's own everywhere but on a phone held upright with
     * a starting state of ours: there it is Gboard's ([EuFit.STRIP_DP]), so the keyboard's top edge is
     * where Gboard's is. It is not a setting of HeliBoard's, so there is no value of the person's to keep; coming
     * from HeliBoard it is HeliBoard's 40 dp again.
     */
    @JvmStatic fun strip(res: Resources): Float {
        val own = res.getDimension(R.dimen.config_suggestions_strip_height)
        val d = res.displayMetrics.density
        return if (ours && kotlin.math.abs(own - EuFit.STRIP_OWN_DP * d) < 1f) EuFit.STRIP_DP * d else own
    }

    /** The strip's box ([container], strip_container.xml) is made as high as [strip] says. Never throws. */
    @JvmStatic fun fitStrip(container: View?) {
        try {
            val lp = container?.layoutParams ?: return
            val h = strip(container.resources).toInt()
            if (lp.height != h) { lp.height = h; container.layoutParams = lp }
        } catch (e: Throwable) {
            Log.w(TAG, "the strip is left as high as it was: ${e.javaClass.simpleName}")
        }
    }

    /** How many languages are switched on. Nothing switched on by hand means the phone's own languages are used. */
    private fun languages(prefs: SharedPreferences): Int {
        val set = prefs.getString(Settings.PREF_ENABLED_SUBTYPES, Defaults.PREF_ENABLED_SUBTYPES).orEmpty()
        if (set.isNotBlank()) return set.split(Separators.SETS).count { it.isNotBlank() }.coerceAtLeast(1)
        return runCatching { SubtypeSettings.getEnabledSubtypes(true).size }.getOrDefault(1).coerceAtLeast(1)
    }

    /**
     * Once, at the first start after this was built (Jim, 2026-12-23, typing on his phone: "I often accidentally
     * hit emoji button aiming for spacebar"): with several languages on, Gboard has no emoji key beside the space
     * bar, which is a key wider there. An emoji key that was switched on in that state goes back to its default
     * (under a hold of the comma, as in Gboard); Preferences still has the switch, and it is not touched again.
     */
    private fun once(prefs: SharedPreferences, languages: Int) {
        if (prefs.getInt(PREF_DONE, 0) >= 1) return
        val e = prefs.edit().putInt(PREF_DONE, 1)
        if (languages > 1 && prefs.getBoolean(Settings.PREF_SHOW_EMOJI_KEY, false)) e.remove(Settings.PREF_SHOW_EMOJI_KEY)
        // someone who is in one-handed or floating now, or was, keeps the two keys under the comma
        val uses = prefs.all.any { (k, v) -> v == true &&
            (k.startsWith(Settings.PREF_ONE_HANDED_MODE_PREFIX) || k.startsWith(Settings.PREF_FLOATING_ENABLED_PREFIX)) }
        if (uses && !prefs.contains(PREF_MODES)) e.putBoolean(PREF_MODES, true)
        e.apply()
    }
}
