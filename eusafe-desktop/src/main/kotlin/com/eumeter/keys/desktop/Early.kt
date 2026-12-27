package com.eumeter.keys.desktop

import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.font.createFontFamilyResolver
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.sp

/**
 * WHAT THE FIRST WINDOW NEEDS, BEGUN BESIDE JAVA'S OWN START AND NOT AFTER IT (2026-12-26, docs/EUSAFE.md §14.56). The first line of
 * text a window draws has the drawing library come up and look at this computer's fonts, which needs neither a window nor the
 * window system. Each window did it again for itself. So a thread of its own lays out a line of made-up text at once, and
 * every window of eusafe's uses the fonts it found ([fonts]). Nothing of
 * eusafe's own is read here; where it fails, a window looks for itself, as before.
 */
internal object Early {
    private val resolver by lazy { createFontFamilyResolver() }
    @Volatile private var reading: Thread? = null

    fun begin() { reading = Thread({ runCatching { read() }; Steps.at("fonts ready") }, "eusafe-fonts").apply { isDaemon = true; start() } }

    /** The fonts, once read. Waited for where they are being read at this moment: a second look beside the first would take as long again. */
    val fonts: FontFamily.Resolver get() { reading?.let { it.join(3_000); reading = null }; return resolver }

    private fun read() {
        for (weight in listOf(FontWeight.W400, FontWeight.W500))
            androidx.compose.ui.text.Paragraph("eusafe HH\u2022\u2026", TextStyle(fontFamily = FontFamily.Default, fontWeight = weight, fontSize = 16.sp), Constraints(maxWidth = 1000), Density(1f), resolver).width
    }
}
