package com.eumeter.keys.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowForwardIos
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

// The family's parts that eusafe needs and ui-core has (EuFamilyParts.kt):
// eusafe does not compile ui-core — it stays small enough to read whole — so
// these are written to the same shape and the same look (docs/FAMILY_UI.md).

/** A row that leads to a page (the family's EuNavRow): label, what is behind it, the arrow. */
@Composable
fun NavRow(label: String, about: String? = null, onClick: () -> Unit) = NavRow(label, about, null, onClick)

/** The same row with a line of [news] under its label. */
@Composable
fun NavRow(label: String, about: String?, news: String?, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
            // [news]: something the person could not have known (a password found in a breach), in the accent; never their own doing
            if (news != null) Text(news, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
            if (about != null) Text(about, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Icon(Icons.AutoMirrored.Outlined.ArrowForwardIos, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(16.dp))
    }
}

/**
 * A door: one thing eusafe does for the person, in a sentence, and one tap
 * to start. The welcome page and an empty home are made of these.
 */
@Composable
fun Door(icon: ImageVector, title: String, about: String, enabled: Boolean = true, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainer, RoundedCornerShape(12.dp))
            .clickable(enabled = enabled, onClick = onClick).padding(horizontal = 16.dp, vertical = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(28.dp))
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(about, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Icon(Icons.AutoMirrored.Outlined.ArrowForwardIos, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(16.dp))
    }
}

/** Where set-up stands: "Step 2 of 5" over a bar in as many parts. */
@Composable
fun Steps(step: Int, of: Int) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Step $step of $of", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            for (i in 1..of) Box(
                Modifier.weight(1f).height(4.dp)
                    .background(if (i <= step) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHigh, RoundedCornerShape(2.dp)),
            )
        }
    }
}

/** A list's section head (the family's): quiet words over a hairline, its tools at the end. */
@Composable
fun ListHead(title: String, onClick: (() -> Unit)? = null, folded: Boolean? = null, tools: @Composable RowScope.() -> Unit = {}) {
    Column {
        // [onClick]/[folded]: a head whose list folds shut shows the family's fold arrow at its end, and takes the tap
        Row(Modifier.fillMaxWidth().height(40.dp).let { if (onClick != null) it.clickable(onClick = onClick) else it }, verticalAlignment = Alignment.CenterVertically) {
            Text(title, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, modifier = Modifier.weight(1f))
            tools()
            if (folded != null) Icon(if (folded) Icons.Outlined.KeyboardArrowDown else Icons.Outlined.KeyboardArrowUp, contentDescription = if (folded) "Open" else "Close",
                tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        HorizontalDivider()
    }
}

/**
 * Depth behind a fold: the row says what is inside, a tap opens it. The
 * arrow is the family's (Down while closed, Up while open).
 */
@Composable
fun Fold(title: String, about: String? = null, startOpen: Boolean = false, content: @Composable () -> Unit) {
    var open by remember { mutableStateOf(startOpen) }
    Row(Modifier.fillMaxWidth().clickable { open = !open }.padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
            if (about != null) Text(about, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Icon(if (open) Icons.Outlined.KeyboardArrowUp else Icons.Outlined.KeyboardArrowDown, contentDescription = if (open) "Close" else "Open",
            tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    if (open) content()
}

// ---- the gear ---------------------------------------------------------------------

/**
 * The gear at the top right of home, as in every eu app (ui-core's
 * EuGearMenu, mirrored): a tap drops down the few settings worth changing
 * without leaving the page; the last items, under a rule, are always
 * "Other eu apps" (on a phone) and "Open settings".
 */
@Composable
fun GearMenu(onOpenSettings: () -> Unit, items: @Composable GearMenuScope.() -> Unit = {}) {
    var open by remember { mutableStateOf(false) }
    val scope = remember { GearMenuScope { open = false } }
    Box {
        IconButton(onClick = { open = true }) { Icon(Icons.Outlined.Settings, contentDescription = "Quick settings") }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            scope.items()
            HorizontalDivider()
            com.eumeter.look.EuOthersItem(close = { open = false }, style = MaterialTheme.typography.bodyLarge)
            com.eumeter.look.EuMenuItem(text = { MenuLabel("Open settings") }, onClick = { open = false; onOpenSettings() })
        }
    }
}

@Composable
private fun MenuLabel(text: String, modifier: Modifier = Modifier, color: Color = Color.Unspecified, style: TextStyle = MaterialTheme.typography.bodyLarge) =
    Text(text, modifier = modifier, color = color, style = style, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)

/**
 * eusafe's switch, in the family's switch colours (ui-core's `euSwitchColors`,
 * kept in step by hand: eusafe compiles none of ui-core). On is the accent;
 * off is drawn in the muted text colour on the top surface step, so it can be
 * seen — Material's own off thumb and border are `outline`, a border colour.
 */
@Composable
fun LockSwitch(checked: Boolean, onCheckedChange: ((Boolean) -> Unit)?, modifier: Modifier = Modifier, enabled: Boolean = true) {
    val c = MaterialTheme.colorScheme
    androidx.compose.material3.Switch(
        checked = checked, onCheckedChange = onCheckedChange, enabled = enabled,
        // on the desktop at GNOME's size, as the family's EuSwitch (eu-look EuDesk)
        modifier = com.eumeter.look.euDeskSwitch(modifier),
        colors = androidx.compose.material3.SwitchDefaults.colors(
            uncheckedThumbColor = c.onSurfaceVariant, uncheckedBorderColor = c.onSurfaceVariant,
            uncheckedTrackColor = c.surfaceContainerHighest, uncheckedIconColor = c.surfaceContainerHighest,
        ),
    )
}

/** What goes in a [GearMenu] above "Open settings". */
class GearMenuScope internal constructor(private val close: () -> Unit) {
    /** On or off. [onChange] decides what a tap does; [closes] when that leads somewhere (a switch that asks first). */
    @Composable
    fun Switch(label: String, checked: Boolean, enabled: Boolean = true, closes: Boolean = false, onChange: (Boolean) -> Unit) {
        val flip = { on: Boolean -> if (closes) close(); onChange(on) }
        com.eumeter.look.EuMenuItem(
            text = { MenuLabel(label) },
            onClick = { flip(!checked) },
            enabled = enabled,
            trailingIcon = {
                LockSwitch(checked, flip, enabled = enabled, modifier = Modifier.graphicsLayer(scaleX = 0.8f, scaleY = 0.8f))
            },
        )
    }

    /** One of several: the row reads "label   chosen"; a tap unfolds the others, a pick folds them again. */
    @Composable
    fun Choice(label: String, options: List<String>, selected: Int, onSelect: (Int) -> Unit) {
        var unfolded by remember { mutableStateOf(false) }
        com.eumeter.look.EuMenuItem(
            text = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    MenuLabel(label)
                    Spacer(Modifier.weight(1f))
                    Spacer(Modifier.width(24.dp))
                    MenuLabel(options.getOrElse(selected) { "" }, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodyMedium)
                }
            },
            onClick = { if (options.size == 2) onSelect(if (selected == 0) 1 else 0) else unfolded = !unfolded },
            trailingIcon = if (options.size > 2) {
                { Icon(if (unfolded) Icons.Outlined.KeyboardArrowUp else Icons.Outlined.KeyboardArrowDown, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant) }
            } else null,
        )
        if (unfolded) options.forEachIndexed { i, name ->
            com.eumeter.look.EuMenuItem(
                text = {
                    MenuLabel(name, modifier = Modifier.padding(start = 16.dp), color = if (i == selected) MaterialTheme.colorScheme.primary else Color.Unspecified,
                        style = MaterialTheme.typography.bodyMedium)
                },
                onClick = { onSelect(i); unfolded = false },
                trailingIcon = if (i == selected) {
                    { Icon(Icons.Outlined.Check, contentDescription = "Chosen", tint = MaterialTheme.colorScheme.primary) }
                } else null,
            )
        }
    }

    /** A plain act: does it and closes the menu. */
    @Composable
    fun Action(label: String, enabled: Boolean = true, onClick: () -> Unit) {
        com.eumeter.look.EuMenuItem(text = { MenuLabel(label) }, onClick = { close(); onClick() }, enabled = enabled)
    }

    @Composable
    fun Divider() { HorizontalDivider() }
}
