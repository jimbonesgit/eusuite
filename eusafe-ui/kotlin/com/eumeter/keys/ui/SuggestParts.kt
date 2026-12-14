package com.eumeter.keys.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.eumeter.keys.core.Choice
import com.eumeter.keys.core.Recipe

/**
 * A suggested password with its controls, right where it is offered
 * (docs/EUSAFE.md, "Suggested passwords"): the password itself, with its
 * copy icon; its length; symbols on or off; capitals and digits behind "More"; and
 * "Another". Changing anything asks for a new one through [onChoice]; nothing
 * here is a setting kept anywhere but by the caller.
 *
 * What the site itself fixed ([Recipe.limits]) is said in one line and its
 * switches are not offered: a switch that cannot move is not shown.
 */
@Composable
fun SuggestControls(recipe: Recipe, password: String, onChoice: (Choice) -> Unit, onAnother: () -> Unit, onCopy: (() -> Unit)? = null) {
    val l = recipe.limits
    val c = recipe.choice
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            // Not selectable on purpose: a copy must go through [onCopy], which HOLDS the password before it is on the
            // clipboard (a selection copied by hand would leave with nothing kept). The copy icon is beside it.
            Text(password, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            if (onCopy != null) IconAction(Icons.Outlined.ContentCopy, "Copy the password", onClick = onCopy)
            IconAction(Icons.Outlined.Sync, "Make another", onClick = onAnother)
        }
        l.note()?.let { Hint(it) }
        Text("${c.length} characters", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (l.max > l.min) Slider(c.length.toFloat(), { onChoice(c.copy(length = it.toInt())) },
            valueRange = l.min.toFloat()..l.max.toFloat(), steps = (l.max - l.min - 1).coerceAtLeast(0))
        if (l.symbols == null && l.symbolSet.isNotEmpty()) SwitchRow("Symbols", c.symbols) { onChoice(c.copy(symbols = it)) }
        if (l.upper == null || l.digits == null) Fold("More") {
            Column {
                if (l.upper == null) SwitchRow("Capitals", c.upper) { onChoice(c.copy(upper = it)) }
                if (l.digits == null) SwitchRow("Digits", c.digits) { onChoice(c.copy(digits = it)) }
            }
        }
    }
}
