package com.eumeter.look

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * EVERY STYLE OF THE FAMILY'S THEME NAMES ITS FONT, though it is only "the default one" (2026-12-26). It looks redundant and is not: with
 * none named, a computer's drawing library looks through every font there is for the first line of each weight, in every window
 * of every desktop app, and then takes the very same one. On a computer with 1592 font families that was 0.3 to 0.6 seconds a weight,
 * against 0.04; it was the longest part of the wait for eusafe's unlock box.
 */
class FontNamedTest {
    private fun Typography.all(): Map<String, TextStyle> = mapOf("displayLarge" to displayLarge, "displayMedium" to displayMedium, "displaySmall" to displaySmall,
        "headlineLarge" to headlineLarge, "headlineMedium" to headlineMedium, "headlineSmall" to headlineSmall, "titleLarge" to titleLarge, "titleMedium" to titleMedium,
        "titleSmall" to titleSmall, "bodyLarge" to bodyLarge, "bodyMedium" to bodyMedium, "bodySmall" to bodySmall, "labelLarge" to labelLarge,
        "labelMedium" to labelMedium, "labelSmall" to labelSmall)

    @Test fun noStyleLeavesItsFontUnnamed() = assertEquals("a style with no font named", emptyList<String>(), EuFamilyTheme.typography.all().filter { it.value.fontFamily == null }.keys.toList())

    @Test fun theFamilysOwnSixAreTheDefaultFont() = with(EuFamilyTheme.typography) {
        for (s in listOf(titleLarge, titleMedium, bodyLarge, bodyMedium, labelLarge, labelSmall)) assertEquals(FontFamily.Default, s.fontFamily)
    }
}
