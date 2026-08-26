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
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/**
 * eusync wears eumeter's exact skin — same warm bioluminescent dark
 * palette (mirrored from app ui/theme/Color.kt) so the two apps read as one
 * family, with eusync deliberately plainer: it is a utility.
 */
object EuColors {
    val BackgroundDeep = Color(0xFF0D0A08)
    val SurfaceDark = Color(0xFF161210)
    val SurfaceElevated = Color(0xFF1E1916)
    val AmberGlow = Color(0xFFD4860A)
    val GoldBright = Color(0xFFE8B84B)
    val OnSurfaceWarm = Color(0xFFF2E8DC)
    val OnSurfaceMuted = Color(0xFF9A8878)
    val OutlineSubtle = Color(0xFF2A2420)
    val WarmError = Color(0xFFCF4A35)
}

@Composable
fun EusyncTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = EuColors.AmberGlow,
            onPrimary = Color(0xFF1A1206),
            secondary = EuColors.GoldBright,
            background = EuColors.BackgroundDeep,
            surface = EuColors.SurfaceDark,
            surfaceVariant = EuColors.SurfaceElevated,
            onBackground = EuColors.OnSurfaceWarm,
            onSurface = EuColors.OnSurfaceWarm,
            onSurfaceVariant = EuColors.OnSurfaceMuted,
            outline = EuColors.OutlineSubtle,
            error = EuColors.WarmError,
        ),
        content = content,
    )
}

/** The one card shape everything uses — consistency by having no options. */
@Composable
fun SectionCard(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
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
