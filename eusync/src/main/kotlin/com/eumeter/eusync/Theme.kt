package com.eumeter.eusync

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import com.eumeter.look.EuFamily
import com.eumeter.look.EuFamilyTheme
import com.eumeter.look.EuPalette
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/**
 * eusync wears the family's look (docs/FAMILY_UI.md) — the theme itself is
 * ui-core's [EuFamilyTheme], taken in at build time, so the palette, type
 * and shapes cannot drift from eumeter's. These names are the same roles
 * for the places that colour something by hand; eusync stays deliberately
 * plainer: it is a utility.
 */
object EuColors {
    val BackgroundDeep = EuPalette.BackgroundDeep
    val SurfaceDark = EuPalette.SurfaceDark
    val SurfaceElevated = EuPalette.SurfaceElevated
    val AmberGlow = EuPalette.AmberGlow
    val GoldBright = EuPalette.GoldBright
    val OnSurfaceWarm = EuPalette.OnSurfaceWarm
    val OnSurfaceMuted = EuPalette.OnSurfaceMuted
    val OutlineSubtle = EuPalette.OutlineSubtle
    val WarmError = EuPalette.WarmError
}

@Composable
fun EusyncTheme(content: @Composable () -> Unit) {
    EuFamily(dark = true, content = content)
}

/** The one card shape everything uses — consistency by having no options. */
@Composable
fun SectionCard(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        color = EuColors.SurfaceDark,
    ) {
        Column(
            Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            content = content,
        )
    }
}

/** Small status chip ("hosting", "joined", "drive", "webdav"). */
@Composable
fun Chip(text: String, emphasized: Boolean = false) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelSmall,
        color = if (emphasized) EuColors.AmberGlow else EuColors.OnSurfaceMuted,
        modifier = Modifier
            .border(1.dp, EuColors.OutlineSubtle, RoundedCornerShape(50))
            .background(EuColors.SurfaceElevated, RoundedCornerShape(50))
            .padding(horizontal = 10.dp, vertical = 3.dp),
    )
}

@Composable
fun Hint(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelSmall,
        color = EuColors.OnSurfaceMuted,
    )
}
