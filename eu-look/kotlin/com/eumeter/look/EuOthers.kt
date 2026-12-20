package com.eumeter.look

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp

/**
 * THE WAY FROM ONE FAMILY APP TO ANOTHER, the same in every app (Jim, 2026-12-20: "consistent
 * navigation like at the top links between apps"): a line in the gear's menu, "Other eu apps", just
 * above "Open settings", unfolding the ones that are HERE, icon and name. One that is not installed is
 * not named: nothing is advertised. The one opened last from this menu comes first; then the family's
 * own order, never the alphabet.
 *
 * What is installed is the device's to say: a phone app sets [list] as it starts (eu-look/android,
 * `euBarsAtStart`). Where nobody sets it (the computer, whose tab strips do this job) the line is not there.
 */
class EuOther(val name: String, val icon: ImageBitmap?, val open: () -> Unit)

object EuOthers {
    /** The family apps on this device but this one; read each time the line is unfolded. */
    var list: (() -> List<EuOther>)? = null
    /** Cheap: is there any at all? */
    var any: () -> Boolean = { false }
}

/** The line itself, for [EuGearMenuItems] alone, so that no app can put it anywhere else. */
@Composable
internal fun EuOthersItem(close: () -> Unit, style: TextStyle) {
    val list = EuOthers.list ?: return
    if (!remember { EuOthers.any() }) return
    var unfolded by remember { mutableStateOf(false) }
    EuMenuItem(
        text = { EuLabel("Other eu apps", style = style) },
        onClick = { unfolded = !unfolded },
        trailingIcon = { Icon(if (unfolded) EuIcons.Previous else EuIcons.Next, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant) },
    )
    if (unfolded) remember { list() }.forEach { app ->
        EuMenuItem(
            text = {
                Row(Modifier.padding(start = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (app.icon != null) Image(app.icon, null, Modifier.size(24.dp)) else Spacer(Modifier.size(24.dp))
                    Spacer(Modifier.width(12.dp))
                    EuLabel(app.name, style = style)
                }
            },
            onClick = { close(); app.open() },
        )
    }
}
