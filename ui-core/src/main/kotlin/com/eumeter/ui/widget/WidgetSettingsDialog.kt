package com.eumeter.ui.widget

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.clickable
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp

/**
 * A widget's own settings, the same on both devices: what it opens HERE
 * ([linkSection], which each device supplies), and how it shows. Lives in
 * the panel's settings (long-press, like every panel); a tap on a ghosted
 * widget opens the same thing as a dialog, to link it on the spot. Every
 * choice offers "Default", which follows Settings → Widgets.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun WidgetSettingsSection(
    spec: WidgetSpec,
    linkedHere: Boolean,
    onChange: (WidgetSpec) -> Unit,
    linkSection: @Composable (spec: WidgetSpec, onChange: (WidgetSpec) -> Unit) -> Unit,
) {
    val defaults = LocalWidgetDefaults.current
    Column(Modifier.fillMaxWidth()) {
        val here = LocalWidgetHost.current
        val family = here?.familyApp(spec)
        if (!linkedHere) Text(
            if (family != null && spec.kind != WidgetKind.SHORTCUT) FamilyTiles.inSettings(family, here.onPhone)
            else "Not set up on this device yet: it stays faded here until you choose what it opens.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(bottom = 8.dp),
        )
        linkSection(spec, onChange)
        // A CLOCK'S PLACE (Jim, 2026-10-27: "world clocks as widgets …
        // select time zone or always local"). Here, or any city.
        if (spec.kind == WidgetKind.CLOCK) {
            var picking by remember { mutableStateOf(false) }
            Text("Shows the time", style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(top = 12.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FilterChip(selected = spec.zone.isBlank(), onClick = { onChange(spec.copy(zone = "")); picking = false }, label = { Text("Here") })
                val z = WorldZones.all.firstOrNull { it.id == spec.zone }
                FilterChip(
                    selected = spec.zone.isNotBlank(), onClick = { picking = !picking },
                    label = { Text(if (z != null) "${z.city} (${z.offsetLabel()})" else "A place\u2026") },
                )
            }
            if (picking) WorldClockPicker(onPick = { z -> onChange(spec.copy(zone = z.id)); picking = false })
            com.eumeter.look.EuSwitchRow("Hidden until tapped", spec.peek, { onChange(spec.copy(peek = it)) }, Modifier.padding(top = 8.dp),
                about = "A tap shows the time, another hides it again, also while eumeter hides the clock.")
        }
        // THE DOT, per panel (Jim, 2026-10-29: "each panel should of
        // course be able to turn off notif dots") — only where the device
        // can know, and only for a widget that opens an app.
        val host = LocalWidgetHost.current
        if (host?.notificationDots == true && (spec.kind == WidgetKind.APP || spec.kind.basic)) {
            androidx.compose.foundation.layout.Row(
                verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
            ) {
                Text("Notification dot", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                com.eumeter.look.EuSwitch(checked = spec.dot, onCheckedChange = { onChange(spec.copy(dot = it)) })
            }
        }
        // A WEBSITE TILE THAT COUNTS (Jim, 2026-11-14): off unless asked
        // for, and offered only where the numbers can be read and the tile
        // stands for a site.
        if (host?.browserCounts == true && spec.site.isNotBlank()) {
            Text("Count visits", style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(top = 12.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("" to "Off", VISITS_DAY to "Today", VISITS_WEEK to "7 days", VISITS_MONTH to "30 days", VISITS_ALL to "All").forEach { (v, label) ->
                    FilterChip(selected = spec.visits == v, onClick = { onChange(spec.copy(visits = v)) }, label = { Text(label) })
                }
            }
            if (spec.visits.isNotBlank()) Text(
                "Your visits to ${spec.site} in eubrowser, shown on the tile. Counted only while Pages visited is on in Settings › eubrowser.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
        Text("Show", style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(top = 12.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            FilterChip(selected = spec.display == null, onClick = { onChange(spec.copy(display = null)) },
                label = { Text("Default (${defaults.display.title.lowercase()})") })
            WidgetDisplay.entries.forEach { d ->
                FilterChip(selected = spec.display == d, onClick = { onChange(spec.copy(display = d)) },
                    label = { Text(d.title) })
            }
        }
        // The panel has ONE colour (its Colour section); the old plain-or-
        // glowing choice is gone (Jim, 2026-10-28).
        if (spec.displayOr(defaults) != WidgetDisplay.NAME) {
            Text("App icon", style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(top = 8.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FilterChip(selected = spec.iconMode == null, onClick = { onChange(spec.copy(iconMode = null)) },
                    label = { Text("Default (${defaults.look.iconMode.title.lowercase()})") })
                WidgetIconMode.entries.forEach { m ->
                    FilterChip(selected = spec.iconMode == m, onClick = { onChange(spec.copy(iconMode = m)) },
                        label = { Text(m.title) })
                }
            }
        }
    }
}

/** The same section as a dialog — a tap on a ghosted widget, to link it on the spot. */
@Composable
fun WidgetSettingsDialog(
    name: String,
    spec: WidgetSpec,
    linkedHere: Boolean,
    onSave: (WidgetSpec) -> Unit,
    onDismiss: () -> Unit,
    linkSection: @Composable (spec: WidgetSpec, onChange: (WidgetSpec) -> Unit) -> Unit,
) {
    var draft by remember(spec) { mutableStateOf(spec) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(name) },
        text = {
            Column(Modifier.fillMaxWidth().heightIn(max = 520.dp).verticalScroll(rememberScrollState())) {
                WidgetSettingsSection(draft, linkedHere, { draft = it }, linkSection)
            }
        },
        confirmButton = { TextButton(onClick = { onSave(draft) }) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** Settings → Widgets: the record's defaults, the same control on both devices. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun WidgetDefaultsSettings(
    defaults: WidgetDefaults,
    onDisplay: (WidgetDisplay) -> Unit,
    onLook: (WidgetLook) -> Unit,
) {
    Column(Modifier.fillMaxWidth()) {
        Text("Widgets show", style = MaterialTheme.typography.labelMedium)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            WidgetDisplay.entries.forEach { d ->
                FilterChip(selected = defaults.display == d, onClick = { onDisplay(d) }, label = { Text(d.title) })
            }
        }
        // THE LOOK (Jim, 2026-10-28): one choice that dresses every widget
        // not coloured by hand — its face and how an app's icon is coloured.
        Text("Widgets look", style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(top = 8.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            WidgetLook.entries.forEach { l ->
                FilterChip(selected = defaults.look == l, onClick = { onLook(l) }, label = { Text(l.title) })
            }
        }
        Text(
            defaults.look.hint + " Any widget you have coloured or set an icon for keeps that; the rest can choose in their tile settings (long-press).",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 6.dp),
        )
    }
}

/** A city for a world clock: search, then a row per zone with its offset and time now. */
@Composable
fun WorldClockPicker(onPick: (WorldZones.Zone) -> Unit) {
    var query by remember { mutableStateOf("") }
    val shown = remember(query) { WorldZones.search(query).take(200) }
    Column(Modifier.fillMaxWidth()) {
        com.eumeter.look.EuOutlinedTextField(
            value = query, onValueChange = { query = it }, singleLine = true,
            label = { Text("City") }, placeholder = { Text("Tokyo") }, modifier = Modifier.fillMaxWidth(),
        )
        LazyColumn(Modifier.fillMaxWidth().heightIn(max = 260.dp)) {
            items(shown, key = { it.id }) { z ->
                Column(
                    Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small).clickable { onPick(z) }
                        .padding(horizontal = 8.dp, vertical = 8.dp),
                ) {
                    Text(z.city, style = MaterialTheme.typography.bodyLarge)
                    Text(
                        "${z.region} \u00b7 ${z.offsetLabel()} \u00b7 ${WorldZones.timeIn(z.id)}",
                        style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}
