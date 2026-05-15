package com.eumeter.app.ui.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.eumeter.app.R

/**
 * Eumeter brand logo — the canonical bitmap from `logo_eu.png`.
 *
 * Bundled at res/drawable/ic_eumeter_logo.png. Single source of truth for the in-app
 * logo render. The launcher icon (mipmap density buckets, ic_launcher_foreground.png)
 * is derived from the same source PNG so they always match.
 */
@Composable
fun EumeterLogo(
    modifier: Modifier = Modifier,
    size: Dp = 64.dp,
    alpha: Float = 1f,
) {
    Image(
        painter            = painterResource(id = R.drawable.ic_eumeter_logo),
        contentDescription = "eumeter",
        modifier           = modifier.size(size).alpha(alpha),
    )
}
