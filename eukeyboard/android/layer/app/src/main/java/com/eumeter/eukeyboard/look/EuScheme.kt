// SPDX-License-Identifier: GPL-3.0-only
package com.eumeter.eukeyboard.look

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color

/**
 * The family's tones for eukeyboard's settings pages (eu-look EuPalette; the values are filled in by
 * eukeyboard/android/apply.py when the layer is laid, so they cannot drift). Warm dark grey grounds, never black;
 * amber for what can be pressed; warm off-white text. The logo's orange and amber are for the mark, and for the one
 * piece of real news the keyboard has: a new word offered to keep ([News]).
 */
object EuScheme {
    const val OURS = true

    val Ground = Color(0x{{BackgroundDeep}})
    val Surface = Color(0x{{SurfaceDark}})
    val Raised = Color(0x{{SurfaceElevated}})
    val Over = Color(0x{{SurfaceOverlay}})
    val Amber = Color(0x{{AmberGlow}})
    val AmberDim = Color(0x{{AmberGlowDim}})
    val Text = Color(0x{{OnSurfaceWarm}})
    val Muted = Color(0x{{OnSurfaceMuted}})
    val Outline = Color(0x{{OutlineSubtle}})
    val Error = Color(0x{{WarmError}})
    /** Real news only (Jim, 2026-12-09). As an Android colour int for the keyboard's own views. */
    const val News: Int = 0x{{LogoAmber}}.toInt()

    private val dark = darkColorScheme(
        primary = Amber, onPrimary = Ground, primaryContainer = AmberDim, onPrimaryContainer = Text,
        secondary = Amber, onSecondary = Ground, secondaryContainer = Over, onSecondaryContainer = Text,
        tertiary = Amber, onTertiary = Ground, tertiaryContainer = Over, onTertiaryContainer = Text,
        background = Ground, onBackground = Text, surface = Ground, onSurface = Text,
        surfaceVariant = Raised, onSurfaceVariant = Muted, surfaceTint = Amber,
        surfaceContainerLowest = Ground, surfaceContainerLow = Surface, surfaceContainer = Surface,
        surfaceContainerHigh = Raised, surfaceContainerHighest = Over, surfaceBright = Over, surfaceDim = Ground,
        outline = Muted, outlineVariant = Outline, error = Error, onError = Text,
        inverseSurface = Text, inverseOnSurface = Ground, inversePrimary = AmberDim,
    )
    private val light = lightColorScheme(
        primary = AmberDim, onPrimary = Color(0x{{LightPage}}), primaryContainer = Color(0x{{LightTop}}), onPrimaryContainer = Color(0x{{LightInk}}),
        secondary = AmberDim, onSecondary = Color(0x{{LightPage}}), secondaryContainer = Color(0x{{LightTop}}), onSecondaryContainer = Color(0x{{LightInk}}),
        background = Color(0x{{LightPage}}), onBackground = Color(0x{{LightInk}}), surface = Color(0x{{LightPage}}), onSurface = Color(0x{{LightInk}}),
        surfaceVariant = Color(0x{{LightTop}}), onSurfaceVariant = Color(0x{{LightInk}}), surfaceTint = AmberDim,
        surfaceContainerLowest = Color(0x{{LightPage}}), surfaceContainerLow = Color(0x{{LightPage}}), surfaceContainer = Color(0x{{LightTop}}),
        surfaceContainerHigh = Color(0x{{LightTop}}), surfaceContainerHighest = Color(0x{{LightTop}}),
        error = Error,
    )

    fun of(dark: Boolean): ColorScheme = if (dark) this.dark else light
}
