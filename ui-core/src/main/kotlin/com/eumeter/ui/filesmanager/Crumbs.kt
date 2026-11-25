package com.eumeter.ui.filesmanager

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.eumeter.look.EuLabel

/**
 * WHERE YOU ARE, AND THE WAY UP (docs/EUFILES_RECORD_OPS.md §7.2): ⌂ (eufiles'
 * top, one tap from anywhere), "…" when a jump's landing hides the path above
 * it, then each place down to [here] — the last one is where you are, not a
 * button. Scrolled to its end, so on a phone the current place is the one in
 * view. The same row in folders and in eumeter's record.
 */
@Composable
internal fun <T> CrumbRow(crumbs: List<Crumb<T>>, here: T, onTop: () -> Unit, onMore: () -> Unit, onCrumb: (T) -> Unit, modifier: Modifier = Modifier,
                         /** A crumb as somewhere to drop things (eufiles' folders: DropRules); plain by default. */
                         crumbModifier: @Composable (T) -> Modifier = { Modifier }) {
    val scroll = rememberScrollState()
    LaunchedEffect(crumbs.size, scroll.maxValue) { scroll.scrollTo(scroll.maxValue) }
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Row(modifier.horizontalScroll(scroll).padding(start = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        crumbs.forEachIndexed { i, c ->
            if (i > 0) Text("›", color = muted)
            when (c) {
                Crumb.Top -> IconButton(onClick = onTop) { Icon(Icons.Outlined.Home, "eufiles' top", tint = muted, modifier = Modifier.size(20.dp)) }
                Crumb.More -> TextButton(onClick = onMore) { EuLabel("…") }
                is Crumb.At -> if (c.place == here && i == crumbs.lastIndex)
                    Text(c.name, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, maxLines = 1,
                        modifier = Modifier.padding(horizontal = 12.dp))
                else TextButton(onClick = { onCrumb(c.place) }, modifier = crumbModifier(c.place)) { EuLabel(c.name) }
            }
        }
    }
}
