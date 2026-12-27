// SPDX-License-Identifier: GPL-3.0-only
package com.eumeter.eukeyboard.fit

import android.content.SharedPreferences
import helium314.keyboard.keyboard.KeyboardActionListener.SwipeAction
import helium314.keyboard.latin.settings.Settings

/**
 * "COMING FROM": the keyboard a person's hands know (Jim, 2026-12-26: "have different options for 'coming from' according
 * to different devices and things so its always easy to switch to eukeyboard from your muscle memory").
 *
 * ONE TABLE OF STARTING VALUES. For each keyboard, a named set of settings that exist anyway, each with the value it
 * starts from, and what is a place and not a setting (the rows' heights, [EuFit]; the layouts of the bottom row and of the
 * signs, [layouts]; the small signs on the letters, [hints]). Nothing of it is ever written into the person's settings:
 * [EuPrefs] answers from here only for a setting the person never set. So a setting of the person's is never touched by
 * choosing, and choosing something else, or [NONE], undoes it to the letter.
 *
 * WHERE THE FIGURES COME FROM. Gboard's are measured (docs/EUKEYBOARD.md §15). The other keyboards' are REMEMBERED and not
 * checked against the real thing ([Origin.measured] false; the page says so): they are the shape a hand knows, not a copy.
 * Other makers' names stand here only to say where a person comes from; nothing of theirs is drawn, copied or bundled.
 */
object EuFrom {
    const val NONE = "none"
    const val GBOARD = "gboard"
    const val SAMSUNG = "samsung"
    const val SWIFTKEY = "swiftkey"
    const val IPHONE = "iphone"
    const val HELIBOARD = "heliboard"

    /**
     * [id]: as it is stored. [rows]: upright, from one row to the next and the gap in it, in dp (null: Gboard's by the
     * screen's width, or HeliBoard's own for [HELIBOARD]). [settings]: HeliBoard's setting → where it starts.
     */
    class Origin(val id: String, val measured: Boolean, val rows: Pair<Float, Float>? = null, val settings: Map<String, Any> = emptyMap(),
                 val layouts: Map<String, String> = emptyMap(), val hints: List<String>? = null)

    // which of a held key's letters and signs come, and in which order (HeliBoard's PopupKeysUtils)
    private const val ACCENTS_ONLY = "language_priority:true|number:false|symbols:false|layout:true|language:true"
    private const val SIGN_FIRST = "symbols:true|language_priority:true|number:true|layout:true|language:true"
    private const val SIGN_SHOWN = "symbols:true|number:false|language_priority:false|layout:false|language:false"

    /** In the order the choice shows them. */
    val ALL: List<Origin> = listOf(
        Origin(NONE, true),
        Origin(GBOARD, true),
        Origin(SAMSUNG, false, 53f to 9f, mapOf(
            Settings.PREF_SHOW_NUMBER_ROW to true,
            Settings.PREF_SHOW_EMOJI_KEY to false,
            Settings.PREF_SHOW_HINTS to false,
            Settings.PREF_POPUP_KEYS_ORDER to ACCENTS_ONLY,
            Settings.PREF_DELETE_SWIPE to false,
            Settings.PREF_POPUP_ON to true,
        ), mapOf("symbols" to "eu_symbols_samsung", "symbols_shifted" to "eu_symbols_shifted_samsung")),
        Origin(SWIFTKEY, false, 56f to 8f, mapOf(
            Settings.PREF_SHOW_EMOJI_KEY to true,
            Settings.PREF_POPUP_KEYS_ORDER to SIGN_FIRST,
            Settings.PREF_POPUP_KEYS_HINT_ORDER to SIGN_SHOWN,
            Settings.PREF_SPACE_HORIZONTAL_SWIPE to SwipeAction.SWITCH_LANGUAGE.name,
            Settings.PREF_POPUP_ON to false,
        ), mapOf("functional_keys" to "eu_functional_keys_swiftkey"),
            // the sign on each letter, by its place on the keyboard: q% w^ e~ … a@ s# … z_ x$ …
            listOf("% ^ ~ | [ ] < > { }", "@ # & * - + = ( )", "_ $$$ \" ' : ; /")),
        Origin(IPHONE, false, 56f to 12f, mapOf(
            Settings.PREF_SHOW_EMOJI_KEY to true,
            Settings.PREF_SHOW_HINTS to false,
            Settings.PREF_POPUP_KEYS_ORDER to ACCENTS_ONLY,
            Settings.PREF_DELETE_SWIPE to false,
            Settings.PREF_POPUP_ON to true,
            Settings.PREF_SOUND_ON to true,
        ), mapOf("functional_keys" to "eu_functional_keys_iphone", "symbols" to "eu_symbols_iphone", "symbols_shifted" to "eu_symbols_shifted_iphone")),
        Origin(HELIBOARD, true),
    )

    /** The one stored under [id]; [NONE] for anything not known (a choice of a newer build, say). */
    fun of(id: String?): Origin = ALL.firstOrNull { it.id == id } ?: ALL.first()

    /** What a person set by hand that this start would have otherwise: the setting → their value. */
    fun own(origin: Origin, set: Map<String, Any?>): Map<String, Any> = set.entries.mapNotNull { (k, v) -> v?.let { k to it } }
        .filter { (k, v) -> (k in origin.settings && origin.settings[k] != v) || isPlace(k) }.toMap()

    /** The sizes, and the layouts of the bottom row and the signs: every start has something to say about them. */
    private fun isPlace(key: String) = PLACES.any { key.startsWith(it) } || key in LAYOUTS
    private val PLACES = listOf(Settings.PREF_KEYBOARD_HEIGHT_SCALE_PREFIX, Settings.PREF_BOTTOM_PADDING_SCALE_PREFIX,
        Settings.PREF_KEY_GAP_SCALE_PREFIX, Settings.PREF_SIDE_PADDING_SCALE_PREFIX, Settings.PREF_BOTTOM_ROW_SCALE_PREFIX)
    private val LAYOUTS = listOf("FUNCTIONAL", "SYMBOLS", "MORE_SYMBOLS").map { Settings.PREF_LAYOUT_PREFIX + it }

    // ── "Follow it in these too", and its Undo: the person's values are put aside, not thrown away ──
    /** Where they are put aside: one line for each, "setting<TAB>type<TAB>value". */
    const val PREF_ASIDE = "eu_from_aside"

    fun pack(values: Map<String, Any>): String = values.entries.sortedBy { it.key }.mapNotNull { (k, v) ->
        when (v) { is Boolean -> "b" to "$v"; is Int -> "i" to "$v"; is Long -> "l" to "$v"; is Float -> "f" to "$v"; is String -> "s" to v; else -> null }
            ?.let { (t, s) -> "$k\t$t\t" + s.replace("\\", "\\\\").replace("\n", "\\n").replace("\t", "\\t") }
    }.joinToString("\n")

    fun unpack(text: String?): Map<String, Any> = text.orEmpty().lines().mapNotNull { l ->
        val f = l.split("\t"); if (f.size != 3) return@mapNotNull null
        val s = Regex("\\\\(.)").replace(f[2]) { when (it.groupValues[1]) { "n" -> "\n"; "t" -> "\t"; else -> it.groupValues[1] } }
        when (f[1]) { "b" -> s.toBooleanStrictOrNull(); "i" -> s.toIntOrNull(); "l" -> s.toLongOrNull(); "f" -> s.toFloatOrNull(); "s" -> s; else -> null }?.let { f[0] to it }
    }.toMap()

    /** The settings in [own] follow the start from now on; what they were is put aside for [undo]. */
    fun follow(prefs: SharedPreferences, own: Map<String, Any>) {
        val e = prefs.edit().putString(PREF_ASIDE, pack(unpack(prefs.getString(PREF_ASIDE, "")) + own))
        own.keys.forEach { e.remove(it) }
        e.apply()
    }
    /** Every setting put aside is the person's again, unless they have set it anew since. */
    fun undo(prefs: SharedPreferences) {
        val e = prefs.edit().remove(PREF_ASIDE)
        for ((k, v) in unpack(prefs.getString(PREF_ASIDE, ""))) if (!prefs.contains(k)) when (v) {
            is Boolean -> e.putBoolean(k, v); is Int -> e.putInt(k, v); is Long -> e.putLong(k, v); is Float -> e.putFloat(k, v); is String -> e.putString(k, v)
        }
        e.apply()
    }
}
