package com.eumeter.ui.files

import com.eumeter.look.*

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * AN OFF SWITCH HAS TO BE SEEN. [euSwitchColors] draws the off thumb and
 * border in `onSurfaceVariant` and the track in `surfaceContainerHighest`;
 * these are the pairs it puts next to each other, held to 3:1 (WCAG's floor
 * for a control's parts) in both looks. Material's own choice, `outline`,
 * is the divider colour in the dark palette (1.1:1 on the track).
 */
class SwitchContrastTest {
    private fun lum(c: Color): Double {
        fun ch(v: Float): Double = if (v <= 0.03928f) v / 12.92 else ((v + 0.055) / 1.055).pow(2.4)
        return 0.2126 * ch(c.red) + 0.7152 * ch(c.green) + 0.0722 * ch(c.blue)
    }
    private fun ratio(a: Color, b: Color): Double { val x = lum(a); val y = lum(b); return (max(x, y) + 0.05) / (min(x, y) + 0.05) }

    private fun check(name: String, s: ColorScheme) {
        for ((what, ground) in listOf("track" to s.surfaceContainerHighest, "surface" to s.surface, "page" to s.background, "dialog" to s.surfaceContainerHigh, "menu" to s.surfaceContainer)) {
            val r = ratio(s.onSurfaceVariant, ground)
            assertTrue("$name: off thumb/border on the $what is $r:1", r >= 3.0)
        }
    }

    @Test fun `off switch reads in the dark look`() = check("dark", EuFamilyTheme.dark)
    @Test fun `off switch reads in the light look`() = check("light", EuFamilyTheme.light)
}
