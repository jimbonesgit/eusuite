package com.eumeter.ui.capture

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Eumeter brand logo — the canonical bitmap from `logo_eu.png`.
 *
 * The artwork is the same on both platforms; only LOADING it differs, since
 * Android resolves an R.drawable and desktop reads its own resources. So the
 * painter is supplied by the platform through [LocalEumeterLogo] and the
 * drawing lives here. Without a provider the logo simply does not draw,
 * which is the honest outcome — better than a placeholder pretending to be
 * the brand.
 */
val LocalEumeterLogo: ProvidableCompositionLocal<Painter?> = compositionLocalOf { null }

@Composable
fun EumeterLogo(
    modifier: Modifier = Modifier,
    size: Dp = 64.dp,
    alpha: Float = 1f,
) {
    val painter = LocalEumeterLogo.current ?: return
    Image(
        painter = painter,
        contentDescription = "eumeter",
        modifier = modifier.size(size).alpha(alpha),
    )
}
