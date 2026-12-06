package com.eumeter.desktop.ui

import androidx.compose.material.icons.outlined.Close
import com.eumeter.look.EuLabel
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import com.eumeter.look.EuSwitch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.eumeter.ui.model.PanelInputType
import com.eumeter.ui.model.PanelMetric
import com.eumeter.ui.model.PanelWithContent
import com.eumeter.ui.model.SatRule
import com.eumeter.ui.util.COLOUR_PRESETS
import com.eumeter.ui.util.label
import com.eumeter.ui.util.parseColorOrDefault
import org.json.JSONObject

// A PORT OF the phone's PanelEditSheet.kt (compound panels and spacers —
// single-metric panels go straight to the metric editor, as on the phone)
// and its DrawerSettingsDialog (HomeScreen.kt). Same sections, same strings,
// same live-commit behaviour: every change is pushed at once so the panel
// updates behind the dialog. What could not be copied: the bottom-sheet
// swipe-down (touch) — this is a dialog with the same Done button — and the
// hue-arc drag picker, for which the shared HueWheel stands in.

private val COLOR_SWATCHES: List<String?> = COLOUR_PRESETS

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
internal fun PanelSettingsDialog(
    panelWithMetrics: PanelWithContent,
    allMetrics: List<PanelMetric>,
    onDismiss: () -> Unit,
    onDisplayConfigChange: (String) -> Unit,
    /** Null where the tile's settings are opened from somewhere a tile is not removed from (Manage goals). */
    onDelete: (() -> Unit)?,
    onDuplicate: (() -> Unit)? = null,
) {
    val panel = panelWithMetrics.panel
    val cfg = remember(panel.displayConfig) {
        try { JSONObject(panel.displayConfig) } catch (_: Exception) { JSONObject() }
    }
    val isSpacerPanel = panelWithMetrics.metrics.isEmpty() && cfg.optBoolean("spacer", false)
    // A WIDGET: no goal, no data — what it opens, how it shows, its colour.
    val widgetMetric = panelWithMetrics.metrics.singleOrNull()
        ?.takeIf { it.inputType == com.eumeter.ui.model.PanelInputType.WIDGET }
    val isWidgetPanel = widgetMetric != null
    val selectedMetricIds = remember { panelWithMetrics.metrics.map { it.id } }
    var colorHex by remember { mutableStateOf<String?>(
        if (isSpacerPanel) cfg.optString("spacerColor").ifBlank { null }
        else cfg.optString("colorHex").ifBlank { null }
    ) }
    val isCompound by remember { derivedStateOf { selectedMetricIds.size > 1 } }
    var panelName        by remember { mutableStateOf(cfg.optString("panelName", "")) }
    var showFrontPage    by remember { mutableStateOf(cfg.optBoolean("showFrontPage", true)) }
    var satisfactionMode by remember { mutableStateOf(cfg.optString("satisfactionMode", "all")) }
    var satisfactionRule by remember {
        mutableStateOf(
            if (cfg.has("satisfactionRule"))
                SatRule.fromJson(cfg.getJSONObject("satisfactionRule"))
                    ?.let { it as? SatRule.Group }
                    ?: SatRule.defaultFor(selectedMetricIds)
            else
                SatRule.defaultFor(selectedMetricIds)
        )
    }
    var frontNumericMode by remember { mutableStateOf(cfg.optString("frontNumericMode", "none")) }
    var frontStyle       by remember { mutableStateOf(cfg.optString(com.eumeter.ui.panel.FRONT_STYLE_KEY, com.eumeter.ui.panel.FRONT_STYLE_LIST)) }
    var partialIllumination by remember { mutableStateOf(cfg.optBoolean("partialIllumination", true)) }
    // TEXT STYLING — the power-user knobs, folded away. Off by default and
    // absent from the stored config until something is actually changed, so
    // an untouched panel is byte-identical to what it was before this
    // existed (and a panel from a device that has never heard of text
    // styling reads as the default, not as an override to zero).
    var textStyle by remember {
        mutableStateOf(com.eumeter.ui.panel.PanelTextStyle.of(panelWithMetrics.panel.displayConfig))
    }
    var textStyleOpen by remember { mutableStateOf(false) }
    // THE PANEL'S ICON (PanelIcon): a glyph beside or instead of the name.
    var icon by remember { mutableStateOf(com.eumeter.ui.panel.PanelIcon.of(cfg)) }
    val hasNumericOrInteger = panelWithMetrics.metrics.any {
        it.inputType == PanelInputType.NUMERIC || it.inputType == PanelInputType.INTEGER
    }

    // Live commit: push every change immediately, exactly as the phone does.
    // Keys the phone's sheet does not model (the panel's own period settings,
    // valueMode, timerSound) ride through untouched.
    fun pushDisplayConfig() {
        if (isSpacerPanel) {
            val out = JSONObject()
            out.put("spacer", true)
            colorHex?.let { out.put("spacerColor", it) }
            onDisplayConfigChange(out.toString())
            return
        }
        val out = JSONObject(cfg.toString())
        val ours = listOf(
            "colorHex", "satisfactionMode", "panelName", "satisfactionRule",
            "showFrontPage", "frontNumericMode", "partialIllumination",
            "textStyle", "icon", com.eumeter.ui.panel.FRONT_STYLE_KEY,
        )
        ours.forEach { out.remove(it) }
        if (!textStyle.isDefault) out.put("textStyle", textStyle.toJson())
        if (!icon.isDefault) out.put("icon", icon.toJson())
        colorHex?.let { out.put("colorHex", it) }
        if (satisfactionMode != "all") out.put("satisfactionMode", satisfactionMode)
        if (isCompound) {
            if (panelName.isNotBlank()) out.put("panelName", panelName.trim())
            if (satisfactionMode == "custom") out.put("satisfactionRule", satisfactionRule.toJson())
            out.put("showFrontPage", showFrontPage)
            if (frontNumericMode != "none") out.put("frontNumericMode", frontNumericMode)
            if (frontStyle == com.eumeter.ui.panel.FRONT_STYLE_ICONS) out.put(com.eumeter.ui.panel.FRONT_STYLE_KEY, frontStyle)
            if (!partialIllumination) out.put("partialIllumination", false)
        }
        onDisplayConfigChange(out.toString())
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Tile settings", style = MaterialTheme.typography.titleMedium) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 520.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                HorizontalDivider()

                if (isCompound) {
                    SheetSection(title = "Shared front page") {
                        com.eumeter.look.EuOutlinedTextField(
                            value         = panelName,
                            onValueChange = { panelName = it; pushDisplayConfig() },
                            label         = { Text("Drawer name (optional)") },
                            singleLine    = true,
                            modifier      = Modifier.fillMaxWidth(),
                        )
                        SwitchRow(
                            label           = "Show front summary page",
                            checked         = showFrontPage,
                            onCheckedChange = { showFrontPage = it; pushDisplayConfig() },
                        )
                        if (showFrontPage) com.eumeter.look.EuViewRow(
                            listView = frontStyle != com.eumeter.ui.panel.FRONT_STYLE_ICONS,
                            onChange = { frontStyle = if (it) com.eumeter.ui.panel.FRONT_STYLE_LIST else com.eumeter.ui.panel.FRONT_STYLE_ICONS; pushDisplayConfig() },
                            label    = "Front page",
                        )
                        if (showFrontPage && hasNumericOrInteger) {
                            Spacer(Modifier.height(8.dp))
                            Text(
                                text  = "Numeric summary:",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                listOf("none" to "None", "sum" to "Sum", "average" to "Average")
                                    .forEach { (key, label) ->
                                        FilterChip(
                                            selected = frontNumericMode == key,
                                            onClick  = { frontNumericMode = key; pushDisplayConfig() },
                                            label    = { EuLabel(label) },
                                        )
                                    }
                            }
                        }
                    }
                    HorizontalDivider()
                    SheetSection(title = "Goal state") {
                        // A BUILT GOAL (docs/GOAL_LOGIC_SPEC.md Part 10.8): with one the
                        // tile follows it, and the rule chips step aside until "Use the
                        // rule instead". It is one key of the stored config, written at
                        // once like every other choice here.
                        val builtGoal = com.eumeter.ui.goal.storedGoalJson(panel.displayConfig, com.eumeter.ui.goal.PANEL_GOAL_KEY)
                        if (builtGoal == null) {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(
                                "any"          to "Any",
                                "all"          to "All",
                                "custom"       to "Custom",
                                "always-true"  to "Always met",
                                "always-false" to "Always unmet",
                            ).forEach { (key, label) ->
                                FilterChip(
                                    selected = satisfactionMode == key,
                                    onClick  = {
                                        satisfactionMode = key
                                        if (key == "custom" && satisfactionRule.children.isEmpty()) {
                                            satisfactionRule = SatRule.defaultFor(selectedMetricIds)
                                        }
                                        pushDisplayConfig()
                                    },
                                    label    = { EuLabel(label) },
                                )
                            }
                        }
                        if (satisfactionMode == "custom") {
                            Spacer(Modifier.height(8.dp))
                            RuleGroupEditor(
                                group     = satisfactionRule,
                                metrics   = allMetrics.filter { it.id in selectedMetricIds },
                                onUpdate  = { satisfactionRule = it; pushDisplayConfig() },
                                onRemove  = null,
                            )
                        }
                        } // no built goal
                        com.eumeter.ui.goal.GoalField(
                            goalJson   = builtGoal,
                            onChange   = { e ->
                                onDisplayConfigChange(com.eumeter.ui.goal.withStoredGoal(panel.displayConfig, e, com.eumeter.ui.goal.PANEL_GOAL_KEY))
                            },
                            owner      = remember(panelWithMetrics) { com.eumeter.ui.goal.goalOwnerOf(panelWithMetrics) },
                            seed       = { com.eumeter.ui.goal.TileRule.asExpr(panelWithMetrics) },
                            // The tile as it stands was judged by the engine already; a goal still being edited is not judged here.
                            result     = { e -> if (com.eumeter.ui.goal.readableGoal(builtGoal) == e) com.eumeter.ui.goal.GoalNow.read(panelWithMetrics) else null },
                            simpleWord = "Use the rule instead",
                        )
                        Spacer(Modifier.height(4.dp))
                        SwitchRow(
                            label           = "Partial illumination",
                            checked         = partialIllumination,
                            onCheckedChange = { partialIllumination = it; pushDisplayConfig() },
                        )
                        Text(
                            text  = "When off, the tile only glows if active this period (ignores goal history)",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        // The tile's own colour and bar (docs/TILE_COLOUR_CHANNELS.md): the editor every tile has.
                        // Written on its own, as the built goal is; untouched, nothing is stored and the face is as ever.
                        Spacer(Modifier.height(8.dp))
                        com.eumeter.ui.panel.CompoundTileLookEditor(
                            displayConfig = panel.displayConfig,
                            panelId = panel.id,
                            onDisplayConfigChange = onDisplayConfigChange,
                        )
                    }
                    HorizontalDivider()
                }

                // ── Icon ──────────────────────────────────────────────────
                // Any panel can wear a glyph — one of eumeter's, or a tiny
                // picture — beside its name or instead of it. A widget keeps
                // its own "Show" choice (below), so only the glyph is offered.
                if (!isSpacerPanel) {
                    SheetSection(title = "Icon") {
                        com.eumeter.ui.panel.PanelIconSection(
                            icon = icon,
                            showChoice = !isWidgetPanel,
                            onChange = { icon = it; pushDisplayConfig() },
                            onPickImage = {
                                val f = pickTinyIconFile() ?: return@PanelIconSection
                                val b64 = encodeTinyIcon(f) ?: return@PanelIconSection
                                icon = icon.copy(
                                    image = b64, name = null,
                                    show = if (icon.show == com.eumeter.ui.panel.PanelIcon.Show.NAME && !isWidgetPanel)
                                        com.eumeter.ui.panel.PanelIcon.Show.BOTH else icon.show,
                                )
                                pushDisplayConfig()
                            },
                        )
                    }
                    HorizontalDivider()
                }
                if (widgetMetric != null) {
                    SheetSection(title = "Widget") { DesktopWidgetSettings(widgetMetric.id, widgetMetric.config) }
                    HorizontalDivider()
                }
                if (!isSpacerPanel && !isCompound && !isWidgetPanel) SheetSection(title = "Goal state") {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(
                            "all"          to "Natural",
                            "always-true"  to "Always met",
                            "always-false" to "Always unmet",
                        ).forEach { (key, label) ->
                            FilterChip(
                                selected = if (key == "all")
                                    satisfactionMode !in setOf("always-true", "always-false")
                                else
                                    satisfactionMode == key,
                                onClick  = {
                                    satisfactionMode = if (key == "all") "all" else key
                                    pushDisplayConfig()
                                },
                                label    = { EuLabel(label) },
                            )
                        }
                    }
                }
                if (!isSpacerPanel && !isCompound && !isWidgetPanel) HorizontalDivider()

                if (isSpacerPanel || showFrontPage || isWidgetPanel) {
                SheetSection(title = if (isSpacerPanel || isWidgetPanel) "Colour" else "Display") {
                    if (!isSpacerPanel) {
                    Text("Tile colour", style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 8.dp))
                    if (!isWidgetPanel) Text("Tints the shared front summary page",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        COLOR_SWATCHES.forEach { hex ->
                            val isSelected = hex == colorHex
                            val bg = parseColorOrDefault(hex, MaterialTheme.colorScheme.surfaceVariant)
                            Box(
                                modifier = Modifier
                                    .padding(vertical = 4.dp)
                                    .size(32.dp)
                                    .clip(CircleShape)
                                    .background(bg)
                                    .border(
                                        width = if (isSelected) 2.dp else 0.dp,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        shape = CircleShape,
                                    )
                                    .clickable { colorHex = hex; pushDisplayConfig() }
                                    .handCursor(),
                                contentAlignment = Alignment.Center,
                            ) {
                                if (hex == null) androidx.compose.material3.Icon(androidx.compose.material.icons.Icons.Outlined.Close, contentDescription = "No colour",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(14.dp))
                                if (isSelected && hex != null) Icon(
                                    Icons.Outlined.Check, contentDescription = null,
                                    modifier = Modifier.size(16.dp), tint = Color.White)
                            }
                        }
                    }
                    // Custom colour: the shared hue wheel in place of the arc drag.
                    val isCustomPanel = colorHex != null && colorHex !in COLOR_SWATCHES
                    var wheelOpen by remember { mutableStateOf(false) }
                    Box(
                        modifier = Modifier
                            .padding(vertical = 4.dp)
                            .size(64.dp)
                            .clip(CircleShape)
                            .background(
                                if (isCustomPanel) parseColorOrDefault(colorHex, MaterialTheme.colorScheme.surfaceVariant)
                                else MaterialTheme.colorScheme.surfaceVariant,
                            )
                            .border(
                                width = if (isCustomPanel) 2.dp else 0.dp,
                                color = MaterialTheme.colorScheme.onSurface,
                                shape = CircleShape,
                            )
                            .clickable { wheelOpen = true }
                            .handCursor(),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (isCustomPanel) Icon(Icons.Outlined.Check, contentDescription = null,
                            modifier = Modifier.size(28.dp), tint = Color.White)
                        else Text("…", style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (wheelOpen) {
                        AlertDialog(
                            onDismissRequest = { wheelOpen = false },
                            title = { Text("Custom colour") },
                            text = {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    com.eumeter.ui.capture.HueWheel(
                                        onPick = { c ->
                                            colorHex = "#%02X%02X%02X".format(
                                                (c.red * 255).toInt(), (c.green * 255).toInt(), (c.blue * 255).toInt(),
                                            )
                                            pushDisplayConfig()
                                            wheelOpen = false
                                        },
                                    )
                                    // Wherever the wheel is, the field is —
                                    // see HexField. This dialog carries its
                                    // own copy of the custom-colour popup
                                    // rather than sharing ColourPickerRow's,
                                    // so it needs the field explicitly.
                                    Spacer(Modifier.height(12.dp))
                                    HexField(
                                        initial = colorHex.takeIf { isCustomPanel },
                                        onCommit = { hex ->
                                            colorHex = hex
                                            pushDisplayConfig()
                                            wheelOpen = false
                                        },
                                    )
                                }
                            },
                            confirmButton = {
                                if (isCustomPanel) TextButton(onClick = { colorHex = null; pushDisplayConfig(); wheelOpen = false }) { EuLabel("Clear") }
                            },
                            dismissButton = { TextButton(onClick = { wheelOpen = false }) { EuLabel("Cancel") } },
                        )
                    }
                }
                HorizontalDivider()
                }

                // ── Text (advanced) ───────────────────────────────────────
                // BURIED, ON PURPOSE. A panel's type decides its layout and
                // every default about it; this is the small set of overrides
                // for someone who wants one panel to read differently —
                // bigger, quieter, centred, in their own colour. Folded away
                // so it costs nothing to everyone who never opens it (Jim:
                // "just for power users buried somewhere").
                TextButton(
                    onClick = { textStyleOpen = !textStyleOpen },
                    modifier = Modifier.handCursor(),
                ) {
                    Text(
                        "Text" + if (!textStyle.isDefault) " · customised" else "",
                            maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.width(6.dp))
                    // a fold: Down while closed, Up while open (docs/FAMILY_UI.md §4)
                    Icon(
                        if (textStyleOpen) com.eumeter.look.EuIcons.Previous else com.eumeter.look.EuIcons.Next,
                        contentDescription = null, modifier = Modifier.size(18.dp),
                    )
                }
                if (textStyleOpen) {
                    fun set(next: com.eumeter.ui.panel.PanelTextStyle) {
                        textStyle = next
                        pushDisplayConfig()
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Size", style = MaterialTheme.typography.labelMedium,
                                modifier = Modifier.width(64.dp))
                            TextButton(
                                onClick = { set(textStyle.copy(sizeDelta = (textStyle.sizeDelta - 1).coerceAtLeast(-8))) },
                                modifier = Modifier.handCursor(),
                            ) { EuLabel("–") }
                            Text(
                                if (textStyle.sizeDelta == 0) "default"
                                else (if (textStyle.sizeDelta > 0) "+" else "") + textStyle.sizeDelta,
                                style = MaterialTheme.typography.bodySmall,
                            )
                            TextButton(
                                onClick = { set(textStyle.copy(sizeDelta = (textStyle.sizeDelta + 1).coerceAtMost(16))) },
                                modifier = Modifier.handCursor(),
                            ) { EuLabel("+") }
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Weight", style = MaterialTheme.typography.labelMedium,
                                modifier = Modifier.width(64.dp))
                            listOf<Pair<String, Boolean?>>(
                                "default" to null, "normal" to false, "bold" to true,
                            ).forEach { (label, value) ->
                                TextButton(
                                    onClick = { set(textStyle.copy(bold = value)) },
                                    modifier = Modifier.handCursor(),
                                ) {
                                    Text(
                                        label,
                                        color = if (textStyle.bold == value) MaterialTheme.colorScheme.primary
                                        else MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Align", style = MaterialTheme.typography.labelMedium,
                                modifier = Modifier.width(64.dp))
                            listOf<Pair<String, androidx.compose.ui.text.style.TextAlign?>>(
                                "default" to null,
                                "left" to androidx.compose.ui.text.style.TextAlign.Start,
                                "centre" to androidx.compose.ui.text.style.TextAlign.Center,
                                "right" to androidx.compose.ui.text.style.TextAlign.End,
                            ).forEach { (label, value) ->
                                TextButton(
                                    onClick = { set(textStyle.copy(align = value)) },
                                    modifier = Modifier.handCursor(),
                                ) {
                                    Text(
                                        label,
                                        color = if (textStyle.align == value) MaterialTheme.colorScheme.primary
                                        else MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            androidx.compose.material3.Checkbox(
                                checked = textStyle.italic,
                                onCheckedChange = { set(textStyle.copy(italic = it)) },
                            )
                            Text("Italic", style = MaterialTheme.typography.bodySmall)
                            Spacer(Modifier.width(12.dp))
                            androidx.compose.material3.Checkbox(
                                checked = textStyle.monospace,
                                onCheckedChange = { set(textStyle.copy(monospace = it)) },
                            )
                            Text("Monospace", style = MaterialTheme.typography.bodySmall)
                        }
                        // Its own colour, or the panel's contrast-computed one.
                        HexField(
                            initial = textStyle.colorHex,
                            onCommit = { hex -> set(textStyle.copy(colorHex = hex)) },
                        )
                        if (!textStyle.isDefault) {
                            TextButton(
                                onClick = { set(com.eumeter.ui.panel.PanelTextStyle.NONE) },
                                modifier = Modifier.handCursor(),
                            ) { EuLabel("Reset text to default") }
                        }
                    }
                    HorizontalDivider()
                }

                // A ROUTINE'S TILE: its gear leads to the routine itself (the phone's PanelEditSheet).
                val routineUid = widgetMetric?.let { com.eumeter.ui.widget.WidgetSpec.parse(it.config) }
                    ?.takeIf { it.kind == com.eumeter.ui.widget.WidgetKind.ROUTINE }?.routineUid
                if (!routineUid.isNullOrBlank() && com.eumeter.ui.routine.RoutineTiles.runs(routineUid)) {
                    TextButton(onClick = { onDismiss(); com.eumeter.ui.routine.RoutineTiles.edit?.invoke(routineUid) }, modifier = Modifier.handCursor()) {
                        EuLabel("Edit the routine")
                    }
                }
                if (onDuplicate != null) {
                    TextButton(onClick = { onDuplicate(); onDismiss() }) {
                        EuLabel("Duplicate tile")
                    }
                }
                // SAY WHICH THING IS GOING. In a drawer a panel looks like
                // a file, and "Remove panel" reads as "delete the note" —
                // two very different losses, and the one a user is most
                // likely to be upset to have guessed wrong about (Jim).
                // On a drawer surface the button says what it actually does
                // and what it leaves behind; the note itself is only ever
                // deleted from the metric editor.
                val inDrawer = panel.drawerUid != null
                if (onDelete != null) TextButton(
                    onClick  = { onDelete(); onDismiss() },
                    modifier = Modifier.align(Alignment.End),
                ) {
                    Icon(Icons.Outlined.Delete, contentDescription = null,
                        tint = MaterialTheme.colorScheme.error)
                    Spacer(Modifier.width(4.dp))
                    Text(
                        if (inDrawer) "Take off this shelf — the note stays filed"
                        else "Remove tile",
                        color = MaterialTheme.colorScheme.error,
                        maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        },
        confirmButton = {
            FilledTonalButton(onClick = onDismiss, modifier = Modifier.handCursor()) { EuLabel("Done") }
        },
    )
}

@Composable
private fun SheetSection(title: String, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(title, style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurface)
        content()
    }
}

@Composable
private fun SwitchRow(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(
        modifier          = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.weight(1f))
        EuSwitch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

/** Recursive editor for a [SatRule.Group] node — the phone's, verbatim. */
@Composable
private fun RuleGroupEditor(
    group: SatRule.Group,
    metrics: List<PanelMetric>,
    onUpdate: (SatRule.Group) -> Unit,
    onRemove: (() -> Unit)?,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.small)
            .padding(8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            SingleChoiceSegmentedButtonRow(modifier = Modifier.weight(1f)) {
                SegmentedButton(
                    shape    = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
                    selected = group.isAnd,
                    onClick  = { onUpdate(group.copy(isAnd = true)) },
                    label    = { EuLabel("AND") },
                )
                SegmentedButton(
                    shape    = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
                    selected = !group.isAnd,
                    onClick  = { onUpdate(group.copy(isAnd = false)) },
                    label    = { EuLabel("OR") },
                )
            }
            if (onRemove != null) {
                IconButton(onClick = onRemove) {
                    Icon(Icons.Outlined.Delete, contentDescription = "Remove group", tint = MaterialTheme.colorScheme.error)
                }
            }
        }
        group.children.forEachIndexed { idx, child ->
            when (child) {
                is SatRule.Leaf -> {
                    val metric = metrics.find { it.id == child.metricId }
                    Row(
                        verticalAlignment     = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier              = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text     = metric?.label() ?: "Unknown",
                            style    = MaterialTheme.typography.bodyMedium,
                            color    = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.weight(1f),
                        )
                        IconButton(onClick = {
                            onUpdate(group.copy(children = group.children.toMutableList().also { it.removeAt(idx) }))
                        }) {
                            Icon(Icons.Outlined.Delete, contentDescription = "Remove metric", tint = MaterialTheme.colorScheme.error)
                        }
                    }
                }
                is SatRule.Group -> {
                    RuleGroupEditor(
                        group    = child,
                        metrics  = metrics,
                        onUpdate = { updated ->
                            val newChildren = group.children.toMutableList()
                            newChildren[idx] = updated
                            onUpdate(group.copy(children = newChildren))
                        },
                        onRemove = {
                            onUpdate(group.copy(children = group.children.toMutableList().also { it.removeAt(idx) }))
                        },
                    )
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Box {
                var showPicker by remember { mutableStateOf(false) }
                TextButton(onClick = { showPicker = true }) { EuLabel("+ Metric") }
                DropdownMenu(
                    expanded         = showPicker,
                    onDismissRequest = { showPicker = false },
                ) {
                    metrics.forEach { m ->
                        com.eumeter.look.EuMenuItem(
                            text    = { Text(text = m.label(), color = MaterialTheme.colorScheme.onSurface, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis) },
                            onClick = {
                                showPicker = false
                                onUpdate(group.copy(children = group.children + SatRule.Leaf(m.id)))
                            },
                        )
                    }
                }
            }
            TextButton(onClick = {
                val newGroup = SatRule.Group(isAnd = true, children = emptyList())
                onUpdate(group.copy(children = group.children + newGroup))
            }) { EuLabel("+ Group") }
        }
    }
}

/** The gear on a drawer door: rename, remove the door, or delete the drawer.
 *  The phone's DrawerSettingsDialog, on the desktop's drawer rows. */
@Composable
internal fun DrawerSettingsDialog(
    drawer      : JSONObject?,
    onRename    : (String) -> Unit,
    onDelete    : () -> Unit,
    onRemoveDoor: () -> Unit,
    onDismiss   : () -> Unit,
    /** The record's (or a room's) default cabinet — undeletable, door only. */
    isDefault   : Boolean = false,
    drawersInside: Int = 0,
) {
    var name by remember(drawer?.optString("uid")) { mutableStateOf(drawer?.optString("name") ?: "") }
    var confirmDelete by remember { mutableStateOf(false) }
    // A nested cabinet is still a cabinet (the phone says the same) — and its door a cabinet door.
    val kind = "cabinet"
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (drawer == null) "Cabinet door" else "This $kind") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (drawer == null) {
                    Text("This $kind door leads to a $kind that is no longer in the cabinet.")
                } else {
                    com.eumeter.look.EuOutlinedTextField(
                        value = name, onValueChange = { name = it },
                        label = { Text("Name") }, singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    if (isDefault) {
                        Text(
                            "This is the cabinet every standing note is filed in unless " +
                                "you file it elsewhere. It can't be deleted — but its $kind door " +
                                "can come off this screen, and go back on from Add.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (confirmDelete) {
                        Text(
                            "DELETE THIS ${kind.uppercase()} — not just its $kind door. " +
                                (if (drawersInside > 0) "The $drawersInside drawer${if (drawersInside == 1) "" else "s"} inside it go too. " else "") +
                                "Every note filed in it is archived (its history is kept) " +
                                "and can be brought back one at a time from Metrics. " +
                                "This reaches your other devices.",
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
                TextButton(onClick = onRemoveDoor) { EuLabel("Remove this $kind door only") }
            }
        },
        confirmButton = {
            if (drawer == null) TextButton(onClick = onRemoveDoor) { EuLabel("Remove $kind door") }
            else if (confirmDelete) TextButton(onClick = onDelete) { EuLabel("Delete $kind and its contents", color = MaterialTheme.colorScheme.error) }
            else TextButton(onClick = { onRename(name) }, enabled = name.isNotBlank()) { EuLabel("Save") }
        },
        dismissButton = {
            Row {
                if (drawer != null && !confirmDelete && !isDefault) {
                    TextButton(onClick = { confirmDelete = true }) {
                        Text("Delete…", color = MaterialTheme.colorScheme.error, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                    }
                }
                TextButton(onClick = onDismiss) { EuLabel("Cancel") }
            }
        },
    )
}
