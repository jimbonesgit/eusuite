// SPDX-License-Identifier: GPL-3.0-only
package com.eumeter.eukeyboard.fit

import android.view.inputmethod.InputMethodSubtype
import helium314.keyboard.latin.utils.SubtypeSettings
import helium314.keyboard.latin.utils.locale
import java.util.Locale

/**
 * THE PERSON'S FIRST LANGUAGE: the phone's own language if it is switched on in the keyboard, or else the first in
 * the list (the same one the language key goes back to). The keyboard starts in it every time it comes up
 * (Jim, 2026-12-28: "bringing up fresh context go back to default keyboard").
 */
object EuBase {
    @JvmStatic fun subtype(): InputMethodSubtype? = runCatching {
        val enabled = SubtypeSettings.getEnabledSubtypes(true)
        val phone = SubtypeSettings.getSystemLocales().firstOrNull()?.language
        enabled.firstOrNull { it.locale().language == phone } ?: enabled.firstOrNull()
    }.getOrNull()

    /**
     * The dictionaries read beside [locale]'s own. English (Canada) has none of its own in the app: it reads the
     * British one, and the American one with it, so that "colour" and "analyze" are both words (Jim, 2026-12-28).
     */
    @JvmStatic fun also(locale: Locale): List<Locale> =
        if (locale.language == "en" && locale.country == "CA") listOf(Locale.US) else emptyList()
}
