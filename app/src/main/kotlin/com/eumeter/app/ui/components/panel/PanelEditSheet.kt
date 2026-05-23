package com.eumeter.app.ui.components.panel

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.IconButton
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.eumeter.app.domain.model.Metric
import com.eumeter.app.domain.model.Panel
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.geometry.Offset
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.Surface
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.draw.scale
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import com.eumeter.app.ui.components.pulse.internal.HueFieldCanvas
import com.eumeter.app.ui.components.pulse.internal.computeArcAngles
import com.eumeter.app.ui.components.pulse.internal.hueArcColorAt
import com.eumeter.app.ui.components.pulse.internal.hueArcContains
import com.eumeter.app.domain.model.PanelWithMetrics
import com.eumeter.app.domain.model.SatRule
import org.json.JSONObject

// Preset swatches shown in the color section
private val COLOR_SWATCHES = listOf(
    null,                // "default" — no override
    "#D4860A",          // AmberGlow
    "#8FD46A",          // bioluminescent green
    "#5B8FD4",          // cool blue
    "#D45B8F",          // pink
    "#8F5BD4",          // purple
    "#D4D45B",          // yellow
    "#D4555B",          // red
)

/**
 * Bottom sheet shown when the user long-presses a panel.
 * Covers: size (colSpan × rowSpan), compound metrics, display options.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun PanelEditSheet(
    panelWithMetrics: PanelWithMetrics,
    allMetrics: List<Metric>,       // all non-archived metrics for compound picker
    onDismiss: () -> Unit,
    onSizeChange: (colSpan: Int, rowSpan: Int) -> Unit,
    onMetricsChange: (List<Long>) -> Unit,
    onDisplayConfigChange: (String) -> Unit,
    onDelete: () -> Unit,
    onEditMetric: (Long) -> Unit,
) {
    val panel = panelWithMetrics.panel
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = false)

    // Parse existing displayConfig
    val cfg = remember(panel.displayConfig) {
        try { JSONObject(panel.displayConfig) } catch (_: Exception) { JSONObject() }
    }

    var colSpan by remember { mutableStateOf(panel.gridColSpan) }
    var rowSpan by remember { mutableStateOf(panel.gridRowSpan) }
    // Ordered list — preserves compound panel display order.
    var selectedMetricIds by remember {
        mutableStateOf(panelWithMetrics.metrics.map { it.id })
    }
    var showValue      by remember { mutableStateOf(cfg.optBoolean("showValue", true)) }
    var colorHex       by remember { mutableStateOf<String?>(cfg.optString("colorHex").ifBlank { null }) }
    var falseColorHex  by remember { mutableStateOf<String?>(cfg.optString("falseColorHex").ifBlank { null }) }
    var valueMode      by remember { mutableStateOf(cfg.optString("valueMode", "latest")) }

    // Full period config — matches metric creation screen format
    // Support both old chip labels ("daily"/"weekly") and new "fixed"/"rolling"
    val cfgPeriodModeRaw = cfg.optString("periodMode", "rolling")
    val initPeriodMode2 = if (cfgPeriodModeRaw == "fixed" || cfgPeriodModeRaw == "daily" ||
        cfgPeriodModeRaw == "weekly") "fixed" else "rolling"
    val cfgPeriodHoursD = cfg.optDouble("periodHours", 24.0)
    val initPeriodValue = when {
        cfgPeriodHoursD > 0 && cfgPeriodHoursD < 1.0 -> "${(cfgPeriodHoursD * 60.0 + 0.5).toInt().coerceAtLeast(1)}"
        cfgPeriodHoursD >= 24.0 && cfgPeriodHoursD % 24.0 < 0.01 -> "${(cfgPeriodHoursD / 24.0).toInt()}"
        else -> "${cfgPeriodHoursD.toInt().coerceAtLeast(1)}"
    }
    val initPeriodUnit = when {
        cfgPeriodHoursD > 0 && cfgPeriodHoursD < 1.0 -> "minutes"
        cfgPeriodHoursD >= 24.0 && cfgPeriodHoursD % 24.0 < 0.01 -> "days"
        else -> "hours"
    }
    // Parse anchor → fixedPeriodType + fixedPeriodTime + weekdays / days-of-month
    val cfgAnchorRaw = when (cfgPeriodModeRaw) {
        "daily"  -> cfg.optString("periodResetAnchor", "04:00").ifBlank { "04:00" }
        "weekly" -> cfg.optString("periodResetAnchor", "MON 04:00").ifBlank { "MON 04:00" }
        else     -> cfg.optString("periodResetAnchor", "04:00")
    }
    val anchorParts = cfgAnchorRaw.trim().split(" ")
    val initFixedType: String; val initFixedTime: String
    val initFixedWeekdays: List<String>; val initFixedDaysOfMonth: List<Int>
    if (anchorParts.size >= 2) {
        val dp = anchorParts[0]; initFixedTime = anchorParts[1]
        if (dp.any { it.isLetter() }) {
            initFixedType = "weekly"
            initFixedWeekdays = dp.split(",").map { it.trim().uppercase() }.filter { it.isNotBlank() }
            initFixedDaysOfMonth = listOf(1)
        } else {
            initFixedType = "monthly"
            initFixedWeekdays = listOf("MON")
            initFixedDaysOfMonth = dp.split(",").mapNotNull { it.trim().toIntOrNull() }.ifEmpty { listOf(1) }
        }
    } else {
        initFixedType = when (cfgPeriodModeRaw) { "weekly" -> "weekly"; else -> "daily" }
        initFixedTime = cfgAnchorRaw.ifBlank { "04:00" }
        initFixedWeekdays = listOf("MON"); initFixedDaysOfMonth = listOf(1)
    }
    var periodMode2          by remember { mutableStateOf(initPeriodMode2) }
    var periodValue2         by remember { mutableStateOf(initPeriodValue) }
    var periodUnit2          by remember { mutableStateOf(initPeriodUnit) }
    var fixedPeriodType2     by remember { mutableStateOf(initFixedType) }
    var fixedPeriodTime2     by remember { mutableStateOf(initFixedTime) }
    var fixedPeriodWeekdays2    by remember { mutableStateOf(initFixedWeekdays) }
    var fixedPeriodDaysOfMonth2 by remember { mutableStateOf(initFixedDaysOfMonth) }
    var enableStopwatch by remember { mutableStateOf(cfg.optBoolean("enableStopwatch", false)) }
    var enableCountdown by remember { mutableStateOf(cfg.optBoolean("enableCountdown", false)) }
    var countdownMinutes by remember { mutableStateOf(cfg.optInt("countdownMinutes", 5)) }

    val isCompound by remember { derivedStateOf { selectedMetricIds.size > 1 } }
    var showFrontPage    by remember { mutableStateOf(cfg.optBoolean("showFrontPage", false)) }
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

    val hasNumericOrInteger = panelWithMetrics.metrics.any {
        it.inputType == Metric.InputType.NUMERIC || it.inputType == Metric.InputType.INTEGER
    }
    val hasBoolean = panelWithMetrics.metrics.any { it.inputType == Metric.InputType.BOOLEAN }

    // Hue arc state — tap mode (huePanelOpen) + drag mode (isHueDragActive), matching PulseOverlay
    val density          = LocalDensity.current
    var hueActiveFor     by remember { mutableStateOf<String?>(null) }   // "panel" | "false"
    var huePanelOpen     by remember { mutableStateOf(false) }           // tap mode: arc stays open
    var isHueDragActive  by remember { mutableStateOf(false) }           // drag mode: arc follows finger
    var hueAnchor        by remember { mutableStateOf(Offset.Zero) }     // swatch centre, box-local
    var hueDragOffset    by remember { mutableStateOf(Offset.Zero) }     // drag-mode offset from anchor
    var hueTapPreviewPos by remember { mutableStateOf(Offset.Zero) }     // tap-mode preview position
    // Persisted preview position per swatch — restored on re-open so the existing
    // choice is indicated. Same pattern as PulseOverlay.lastHueTapPos.
    var lastPanelHueTapPos by remember { mutableStateOf(Offset.Zero) }
    var lastFalseHueTapPos by remember { mutableStateOf(Offset.Zero) }
    var colorSwatchPos   by remember { mutableStateOf(Offset.Zero) }
    var falseSwatchPos   by remember { mutableStateOf(Offset.Zero) }
    var containerRootPos by remember { mutableStateOf(Offset.Zero) }
    var containerWidthPx by remember { mutableStateOf(0f) }
    val hueInnerR        = with(density) { 40.dp.toPx() }
    val arcMarginPx      = with(density) { 6.dp.toPx() }
    val hueOuterR        = if (hueAnchor == Offset.Zero || containerWidthPx == 0f)
        with(density) { 260.dp.toPx() }
    else
        (hueAnchor.x - arcMarginPx).coerceAtLeast(with(density) { 200.dp.toPx() })
    val arcAngles        = if (hueAnchor == Offset.Zero || containerWidthPx == 0f)
        200f to 140f
    else
        computeArcAngles(hueAnchor.x, containerWidthPx, hueOuterR, arcMarginPx)
    val arcStartDeg      = arcAngles.first
    val arcSweepDeg      = arcAngles.second
    val hueThumbScreen   = hueAnchor + hueDragOffset
    val hueThumbInsideArc = isHueDragActive &&
        hueArcContains(hueThumbScreen, hueAnchor, hueInnerR, hueOuterR, arcStartDeg, arcSweepDeg)
    var lastHueArcColor  by remember { mutableStateOf(Color.Gray) }
    val hueThumbColor    = when {
        hueThumbInsideArc              ->
            hueArcColorAt(hueThumbScreen, hueAnchor, hueInnerR, hueOuterR, arcStartDeg, arcSweepDeg)
        hueTapPreviewPos != Offset.Zero ->
            hueArcColorAt(hueTapPreviewPos, hueAnchor, hueInnerR, hueOuterR, arcStartDeg, arcSweepDeg)
        else                           -> lastHueArcColor
    }
    SideEffect { if (hueThumbInsideArc || hueTapPreviewPos != Offset.Zero) lastHueArcColor = hueThumbColor }

    // Background tint + cancel button geometry (matching PulseOverlay)
    val fadeFullPx        = with(density) { 30.dp.toPx() }
    val hueDist           = kotlin.math.sqrt((hueDragOffset.x * hueDragOffset.x + hueDragOffset.y * hueDragOffset.y).toDouble()).toFloat()
    val hueFieldAlpha     = when {
        huePanelOpen    -> 1f
        isHueDragActive -> (hueDist / fadeFullPx).coerceIn(0f, 1f)
        else            -> 0f
    }
    val cancelButtonSizeDp = 64.dp
    val cancelButtonSizePx = with(density) { cancelButtonSizeDp.toPx() }
    val cancelGapPx        = with(density) { 24.dp.toPx() }
    val cancelHitPaddingPx = with(density) { 8.dp.toPx() }
    val cancelHitRadiusPx  = cancelButtonSizePx / 2f + cancelHitPaddingPx
    fun cancelCenter(anchor: Offset): Offset = Offset(
        anchor.x,
        anchor.y - hueOuterR - cancelGapPx - cancelButtonSizePx / 2f,
    )
    fun isOverCancel(pos: Offset, anchor: Offset): Boolean {
        if (pos == Offset.Zero || anchor == Offset.Zero) return false
        val c  = cancelCenter(anchor)
        val dx = pos.x - c.x
        val dy = pos.y - c.y
        return dx * dx + dy * dy <= cancelHitRadiusPx * cancelHitRadiusPx
    }

    // Live commit helpers: push every change immediately so the user sees the panel
    // update behind the sheet and changes can't be lost via unexpected dismissal.
    fun pushDisplayConfig() {
        val out = JSONObject()
        out.put("showValue", showValue)
        colorHex?.let { out.put("colorHex", it) }
        falseColorHex?.let { out.put("falseColorHex", it) }
        out.put("valueMode", valueMode)
        // Period — new format matching metric config (periodMode = "rolling"/"fixed")
        out.put("periodMode", periodMode2)
        if (periodMode2 == "rolling") {
            periodValue2.toDoubleOrNull()?.let { v ->
                val h = when (periodUnit2) {
                    "minutes" -> v / 60.0
                    "days"    -> v * 24.0
                    else      -> v
                }
                out.put("periodHours", h)
            }
        } else {
            val anchor = when (fixedPeriodType2) {
                "weekly"  -> "${fixedPeriodWeekdays2.sorted().joinToString(",")} $fixedPeriodTime2"
                "monthly" -> "${fixedPeriodDaysOfMonth2.sorted().joinToString(",")} $fixedPeriodTime2"
                else      -> fixedPeriodTime2
            }
            out.put("periodResetAnchor", anchor)
        }
        if (enableStopwatch) out.put("enableStopwatch", true)
        if (enableCountdown) {
            out.put("enableCountdown", true)
            out.put("countdownMinutes", countdownMinutes)
        }
        if (isCompound) {
            out.put("satisfactionMode", satisfactionMode)
            if (satisfactionMode == "custom") out.put("satisfactionRule", satisfactionRule.toJson())
            if (showFrontPage) out.put("showFrontPage", true)
            if (frontNumericMode != "none") out.put("frontNumericMode", frontNumericMode)
        }
        onDisplayConfigChange(out.toString())
    }
    fun pushSize() {
        onSizeChange(colSpan, rowSpan)
    }
    fun pushMetrics() {
        onMetricsChange(selectedMetricIds)
    }

    ModalBottomSheet(
        onDismissRequest = { onDismiss() },
        sheetState       = sheetState,
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .onGloballyPositioned { coords ->
                    containerRootPos = coords.positionInRoot()
                    containerWidthPx = coords.size.width.toFloat()
                },
        ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text("Panel settings", style = MaterialTheme.typography.titleMedium)
            HorizontalDivider()

            // ── Size ─────────────────────────────────────────────────────────
            SheetSection(title = "Size") {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("Width", style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                        StepperRow(value = colSpan, min = 1, max = 4,
                            onValueChange = { colSpan = it; pushSize() })
                    }
                    Spacer(Modifier.width(16.dp))
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("Height", style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                        StepperRow(value = rowSpan, min = 1, max = 4,
                            onValueChange = { rowSpan = it; pushSize() })
                    }
                }
            }
            HorizontalDivider()

            // ── Metrics on this panel ─────────────────────────────────────────
            // Sheet is only opened for compound panels (size > 1). Single-metric
            // panels route the gear tap to MetricDetailScreen instead.
            SheetSection(title = "Metrics on this panel") {
                // Ordered list with reorder arrows and Remove button
                selectedMetricIds.forEachIndexed { index, metricId ->
                    val metric = allMetrics.firstOrNull { it.id == metricId } ?: return@forEachIndexed
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier          = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text     = metric.name,
                            style    = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.weight(1f),
                        )
                        IconButton(onClick = { onEditMetric(metricId) }) {
                            Icon(Icons.Outlined.Settings, contentDescription = "Edit metric")
                        }
                        IconButton(
                            onClick = {
                                if (index > 0) {
                                    val m = selectedMetricIds.toMutableList()
                                    m[index] = m[index - 1]; m[index - 1] = metricId
                                    selectedMetricIds = m; pushMetrics()
                                }
                            },
                            enabled = index > 0,
                        ) {
                            Icon(Icons.Outlined.KeyboardArrowUp, contentDescription = "Move up")
                        }
                        IconButton(
                            onClick = {
                                if (index < selectedMetricIds.size - 1) {
                                    val m = selectedMetricIds.toMutableList()
                                    m[index] = m[index + 1]; m[index + 1] = metricId
                                    selectedMetricIds = m; pushMetrics()
                                }
                            },
                            enabled = index < selectedMetricIds.size - 1,
                        ) {
                            Icon(Icons.Outlined.KeyboardArrowDown, contentDescription = "Move down")
                        }
                        IconButton(
                            onClick = {
                                val m = selectedMetricIds.toMutableList()
                                m.removeAt(index)
                                selectedMetricIds = m; pushMetrics()
                            },
                        ) {
                            Icon(Icons.Outlined.Delete, contentDescription = "Remove from panel",
                                tint = MaterialTheme.colorScheme.error)
                        }
                    }
                }
                // Add more: chips for active metrics not yet on this panel
                val addable = allMetrics.filter { !it.isArchived && it.id !in selectedMetricIds }
                if (addable.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text  = "Add to panel:",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        addable.forEach { metric ->
                            FilterChip(
                                selected = false,
                                onClick  = { selectedMetricIds = selectedMetricIds + metric.id; pushMetrics() },
                                label    = { Text(metric.name) },
                            )
                        }
                    }
                }
            }
            HorizontalDivider()

            // ── Compound front page ───────────────────────────────────────────
            if (isCompound) {
                SheetSection(title = "Shared front page") {
                    SwitchRow(
                        label           = "Show front summary page",
                        checked         = showFrontPage,
                        onCheckedChange = { showFrontPage = it; pushDisplayConfig() },
                    )
                    if (showFrontPage) {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text  = "Goal combines as:",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(
                                "any"    to "Any",
                                "all"    to "All",
                                "custom" to "Custom",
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
                                    label    = { Text(label) },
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
                        if (hasNumericOrInteger) {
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
                                            label    = { Text(label) },
                                        )
                                    }
                            }
                        }
                    }
                }
                HorizontalDivider()
            }

            // ── Display options ───────────────────────────────────────────────
            SheetSection(title = "Display") {
                SwitchRow(label = "Show current value", checked = showValue,
                    onCheckedChange = { showValue = it; pushDisplayConfig() })

                Text("Panel colour", style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 8.dp))
                Text("Tints the panel fill, goal progress, and true state",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    COLOR_SWATCHES.forEach { hex ->
                        val isSelected = hex == colorHex
                        val bg = if (hex != null) {
                            try { Color(android.graphics.Color.parseColor(hex)) }
                            catch (_: Exception) { MaterialTheme.colorScheme.surfaceVariant }
                        } else MaterialTheme.colorScheme.surfaceVariant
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
                                .clickable { colorHex = hex; pushDisplayConfig() },
                            contentAlignment = Alignment.Center,
                        ) {
                            if (hex == null) Text("✕", style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                            if (isSelected && hex != null) Icon(
                                Icons.Outlined.Check, contentDescription = null,
                                modifier = Modifier.size(16.dp), tint = Color.White)
                        }
                    }
                    // Custom colour swatch — tap to open the hue arc (same as home screen)
                    val isCustomPanel    = colorHex != null && colorHex !in COLOR_SWATCHES
                    val panelPickerLive  = hueActiveFor == "panel" &&
                        (isHueDragActive || (huePanelOpen && hueTapPreviewPos != Offset.Zero))
                    val customPanelBg = when {
                        panelPickerLive -> hueThumbColor
                        isCustomPanel   ->
                            try { Color(android.graphics.Color.parseColor(colorHex!!)) }
                            catch (_: Exception) { MaterialTheme.colorScheme.surfaceVariant }
                        else            -> MaterialTheme.colorScheme.surfaceVariant
                    }
                    Box(
                        modifier = Modifier
                            .padding(vertical = 4.dp)
                            .size(32.dp)
                            .clip(CircleShape)
                            .background(customPanelBg)
                            .border(
                                width = if (isCustomPanel || hueActiveFor == "panel") 2.dp else 0.dp,
                                color = MaterialTheme.colorScheme.onSurface,
                                shape = CircleShape,
                            )
                            .onGloballyPositioned { coords ->
                                val center = coords.positionInRoot() +
                                    Offset(coords.size.width / 2f, coords.size.height / 2f)
                                colorSwatchPos = center - containerRootPos
                            }
                            .pointerInput(Unit) {
                                awaitEachGesture {
                                    val down         = awaitFirstDown()
                                    down.consume()
                                    val anchor       = colorSwatchPos
                                    val buttonCenter = Offset(size.width / 2f, size.height / 2f)
                                    val downTimeMs   = System.currentTimeMillis()
                                    var activated    = false
                                    while (true) {
                                        val event   = awaitPointerEvent()
                                        val change  = event.changes.firstOrNull { it.id == down.id }
                                        val elapsed = System.currentTimeMillis() - downTimeMs
                                        if (change == null) {
                                            if (activated) {
                                                isHueDragActive = false
                                                hueDragOffset   = Offset.Zero
                                            }
                                            break
                                        }
                                        change.consume()
                                        if (!change.pressed) {
                                            if (activated) {
                                                val thumb = anchor + hueDragOffset
                                                if (isOverCancel(thumb, anchor)) {
                                                    // released over cancel — clear the custom selection
                                                    colorHex            = null
                                                    lastPanelHueTapPos  = Offset.Zero
                                                    pushDisplayConfig()
                                                } else if (hueArcContains(thumb, anchor, hueInnerR, hueOuterR, arcStartDeg, arcSweepDeg)) {
                                                    val picked = hueArcColorAt(thumb, anchor, hueInnerR, hueOuterR, arcStartDeg, arcSweepDeg)
                                                    colorHex = "#%02X%02X%02X".format(
                                                        (picked.red   * 255).toInt(),
                                                        (picked.green * 255).toInt(),
                                                        (picked.blue  * 255).toInt(),
                                                    )
                                                    lastPanelHueTapPos = thumb
                                                    pushDisplayConfig()
                                                }
                                                isHueDragActive  = false
                                                hueDragOffset    = Offset.Zero
                                                hueActiveFor     = null
                                            } else {
                                                // quick tap — open tap mode (arc stays open for subsequent arc taps)
                                                hueAnchor        = anchor
                                                hueActiveFor     = "panel"
                                                hueTapPreviewPos = lastPanelHueTapPos
                                                huePanelOpen     = true
                                            }
                                            break
                                        }
                                        if (event.type == PointerEventType.Move) {
                                            if (!activated && elapsed >= 120L) {
                                                activated       = true
                                                hueAnchor       = anchor
                                                hueActiveFor    = "panel"
                                                isHueDragActive = true
                                                hueDragOffset   = Offset.Zero
                                            }
                                            if (activated) {
                                                hueDragOffset = change.position - buttonCenter
                                            }
                                        } else if (!activated && elapsed >= 120L) {
                                            activated       = true
                                            hueAnchor       = anchor
                                            hueActiveFor    = "panel"
                                            isHueDragActive = true
                                            hueDragOffset   = Offset.Zero
                                        }
                                    }
                                }
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        val panelPickerOpen = hueActiveFor == "panel" && huePanelOpen
                        when {
                            panelPickerOpen   -> Icon(Icons.Outlined.Palette, contentDescription = "Commit colour",
                                modifier = Modifier.size(18.dp), tint = Color.White)
                            isCustomPanel     -> Icon(Icons.Outlined.Check, contentDescription = null,
                                modifier = Modifier.size(16.dp), tint = Color.White)
                            else              -> Text("…", style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
                com.eumeter.app.ui.components.colour.FavouriteColoursRow(
                    selectedHex = colorHex,
                    presets     = COLOR_SWATCHES,
                    onSelectHex = { hex -> colorHex = hex; pushDisplayConfig() },
                )
            }
            HorizontalDivider()

            // ── Boolean: false-state colour ───────────────────────────────────
            if (hasBoolean) {
                SheetSection(title = "False-state colour") {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        COLOR_SWATCHES.forEach { hex ->
                            val isSelected = hex == falseColorHex
                            val bg = if (hex != null) {
                                try { Color(android.graphics.Color.parseColor(hex)) }
                                catch (_: Exception) { MaterialTheme.colorScheme.surfaceVariant }
                            } else MaterialTheme.colorScheme.surfaceVariant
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
                                    .clickable { falseColorHex = hex; pushDisplayConfig() },
                                contentAlignment = Alignment.Center,
                            ) {
                                if (hex == null) Text("✕", style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                                if (isSelected && hex != null) Icon(
                                    Icons.Outlined.Check, contentDescription = null,
                                    modifier = Modifier.size(16.dp), tint = Color.White)
                            }
                        }
                        // Custom colour swatch — tap to open the hue arc (same as home screen)
                        val isCustomFalse    = falseColorHex != null && falseColorHex !in COLOR_SWATCHES
                        val falsePickerLive  = hueActiveFor == "false" &&
                            (isHueDragActive || (huePanelOpen && hueTapPreviewPos != Offset.Zero))
                        val customFalseBg = when {
                            falsePickerLive -> hueThumbColor
                            isCustomFalse   ->
                                try { Color(android.graphics.Color.parseColor(falseColorHex!!)) }
                                catch (_: Exception) { MaterialTheme.colorScheme.surfaceVariant }
                            else            -> MaterialTheme.colorScheme.surfaceVariant
                        }
                        Box(
                            modifier = Modifier
                                .padding(vertical = 4.dp)
                                .size(32.dp)
                                .clip(CircleShape)
                                .background(customFalseBg)
                                .border(
                                    width = if (isCustomFalse || hueActiveFor == "false") 2.dp else 0.dp,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    shape = CircleShape,
                                )
                                .onGloballyPositioned { coords ->
                                    val center = coords.positionInRoot() +
                                        Offset(coords.size.width / 2f, coords.size.height / 2f)
                                    falseSwatchPos = center - containerRootPos
                                }
                                .pointerInput(Unit) {
                                    awaitEachGesture {
                                        val down         = awaitFirstDown()
                                        down.consume()
                                        val anchor       = falseSwatchPos
                                        val buttonCenter = Offset(size.width / 2f, size.height / 2f)
                                        val downTimeMs   = System.currentTimeMillis()
                                        var activated    = false
                                        while (true) {
                                            val event   = awaitPointerEvent()
                                            val change  = event.changes.firstOrNull { it.id == down.id }
                                            val elapsed = System.currentTimeMillis() - downTimeMs
                                            if (change == null) {
                                                if (activated) {
                                                    isHueDragActive = false
                                                    hueDragOffset   = Offset.Zero
                                                }
                                                break
                                            }
                                            change.consume()
                                            if (!change.pressed) {
                                                if (activated) {
                                                    val thumb = anchor + hueDragOffset
                                                    if (isOverCancel(thumb, anchor)) {
                                                        // released over cancel — clear the custom selection
                                                        falseColorHex      = null
                                                        lastFalseHueTapPos = Offset.Zero
                                                        pushDisplayConfig()
                                                    } else if (hueArcContains(thumb, anchor, hueInnerR, hueOuterR, arcStartDeg, arcSweepDeg)) {
                                                        val picked = hueArcColorAt(thumb, anchor, hueInnerR, hueOuterR, arcStartDeg, arcSweepDeg)
                                                        falseColorHex = "#%02X%02X%02X".format(
                                                            (picked.red   * 255).toInt(),
                                                            (picked.green * 255).toInt(),
                                                            (picked.blue  * 255).toInt(),
                                                        )
                                                        lastFalseHueTapPos = thumb
                                                        pushDisplayConfig()
                                                    }
                                                    isHueDragActive  = false
                                                    hueDragOffset    = Offset.Zero
                                                    hueActiveFor     = null
                                                } else {
                                                    // quick tap — open tap mode
                                                    hueAnchor        = anchor
                                                    hueActiveFor     = "false"
                                                    hueTapPreviewPos = lastFalseHueTapPos
                                                    huePanelOpen     = true
                                                }
                                                break
                                            }
                                            if (event.type == PointerEventType.Move) {
                                                if (!activated && elapsed >= 120L) {
                                                    activated       = true
                                                    hueAnchor       = anchor
                                                    hueActiveFor    = "false"
                                                    isHueDragActive = true
                                                    hueDragOffset   = Offset.Zero
                                                }
                                                if (activated) {
                                                    hueDragOffset = change.position - buttonCenter
                                                }
                                            } else if (!activated && elapsed >= 120L) {
                                                activated       = true
                                                hueAnchor       = anchor
                                                hueActiveFor    = "false"
                                                isHueDragActive = true
                                                hueDragOffset   = Offset.Zero
                                            }
                                        }
                                    }
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            val falsePickerOpen = hueActiveFor == "false" && huePanelOpen
                            when {
                                falsePickerOpen -> Icon(Icons.Outlined.Palette, contentDescription = "Commit colour",
                                    modifier = Modifier.size(18.dp), tint = Color.White)
                                isCustomFalse   -> Icon(Icons.Outlined.Check, contentDescription = null,
                                    modifier = Modifier.size(16.dp), tint = Color.White)
                                else            -> Text("…", style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                    com.eumeter.app.ui.components.colour.FavouriteColoursRow(
                        selectedHex = falseColorHex,
                        presets     = COLOR_SWATCHES,
                        onSelectHex = { hex -> falseColorHex = hex; pushDisplayConfig() },
                    )
                }
                HorizontalDivider()
            }

            // ── Value display mode (NUMERIC / INTEGER only) ───────────────────
            if (hasNumericOrInteger) {
                SheetSection(title = "Display value") {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("latest" to "Latest", "total" to "Period total").forEach { (key, label) ->
                            FilterChip(
                                selected = valueMode == key,
                                onClick  = { valueMode = key; pushDisplayConfig() },
                                label    = { Text(label) },
                            )
                        }
                    }
                }
                HorizontalDivider()
            }

            // ── Reset period ──────────────────────────────────────────────────
            SheetSection(title = "Reset period") {
                // Rolling / Fixed toggle
                Text("Resets", style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(4.dp))
                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    listOf("rolling" to "Rolling", "fixed" to "Fixed").forEachIndexed { i, (v, lbl) ->
                        SegmentedButton(
                            selected = periodMode2 == v,
                            onClick  = { periodMode2 = v; pushDisplayConfig() },
                            shape    = SegmentedButtonDefaults.itemShape(index = i, count = 2),
                            label    = { Text(lbl) },
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))

                if (periodMode2 == "rolling") {
                    OutlinedTextField(
                        value         = periodValue2,
                        onValueChange = { periodValue2 = it; pushDisplayConfig() },
                        label         = { Text("Every") },
                        singleLine    = true,
                        modifier      = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(6.dp))
                    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                        listOf("minutes" to "Min", "hours" to "Hours", "days" to "Days")
                            .forEachIndexed { i, (v, lbl) ->
                                SegmentedButton(
                                    selected = periodUnit2 == v,
                                    onClick  = { periodUnit2 = v; pushDisplayConfig() },
                                    shape    = SegmentedButtonDefaults.itemShape(index = i, count = 3),
                                    label    = { Text(lbl) },
                                )
                            }
                    }
                } else {
                    // Fixed period type
                    Text("Frequency", style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(4.dp))
                    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                        listOf("daily" to "Daily", "weekly" to "Weekly", "monthly" to "Monthly")
                            .forEachIndexed { i, (v, lbl) ->
                                SegmentedButton(
                                    selected = fixedPeriodType2 == v,
                                    onClick  = { fixedPeriodType2 = v; pushDisplayConfig() },
                                    shape    = SegmentedButtonDefaults.itemShape(index = i, count = 3),
                                    label    = { Text(lbl) },
                                )
                            }
                    }
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value         = fixedPeriodTime2,
                        onValueChange = { fixedPeriodTime2 = it; pushDisplayConfig() },
                        label         = { Text("At time (HH:MM)") },
                        singleLine    = true,
                        modifier      = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        "New period starts at this time — e.g. 04:00 means 4am",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (fixedPeriodType2 == "weekly") {
                        Spacer(Modifier.height(6.dp))
                        Text("Days", style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.height(4.dp))
                        Row(
                            horizontalArrangement = Arrangement.SpaceEvenly,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            listOf("MON" to "Mo", "TUE" to "Tu", "WED" to "We", "THU" to "Th",
                                   "FRI" to "Fr", "SAT" to "Sa", "SUN" to "Su")
                                .forEach { (value, label) ->
                                    FilterChip(
                                        selected = value in fixedPeriodWeekdays2,
                                        onClick  = {
                                            val newDays = if (value in fixedPeriodWeekdays2)
                                                (fixedPeriodWeekdays2 - value).ifEmpty { listOf(value) }
                                            else fixedPeriodWeekdays2 + value
                                            fixedPeriodWeekdays2 = newDays; pushDisplayConfig()
                                        },
                                        label = { Text(label) },
                                    )
                                }
                        }
                    }
                    if (fixedPeriodType2 == "monthly") {
                        Spacer(Modifier.height(6.dp))
                        Text("Days of month", style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.height(4.dp))
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            verticalArrangement   = Arrangement.spacedBy(4.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            (1..31).forEach { day ->
                                FilterChip(
                                    selected = day in fixedPeriodDaysOfMonth2,
                                    onClick  = {
                                        val newDays = if (day in fixedPeriodDaysOfMonth2)
                                            (fixedPeriodDaysOfMonth2 - day).ifEmpty { listOf(day) }
                                        else fixedPeriodDaysOfMonth2 + day
                                        fixedPeriodDaysOfMonth2 = newDays; pushDisplayConfig()
                                    },
                                    label = { Text(day.toString()) },
                                )
                            }
                        }
                    }
                }
            }
            HorizontalDivider()

            // ── Timer (INTEGER / NUMERIC panels only) ─────────────────────────
            if (hasNumericOrInteger) {
                SheetSection(title = "Timer") {
                    SwitchRow(
                        label          = "Stopwatch",
                        checked        = enableStopwatch,
                        onCheckedChange = {
                            enableStopwatch = it
                            if (it) enableCountdown = false
                            pushDisplayConfig()
                        },
                    )
                    SwitchRow(
                        label          = "Countdown",
                        checked        = enableCountdown,
                        onCheckedChange = {
                            enableCountdown = it
                            if (it) enableStopwatch = false
                            pushDisplayConfig()
                        },
                    )
                    if (enableCountdown) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier          = Modifier.padding(top = 4.dp),
                        ) {
                            Text(
                                "Duration (minutes):",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Spacer(Modifier.width(8.dp))
                            StepperRow(
                                value         = countdownMinutes,
                                min           = 1,
                                max           = 999,
                                step          = 1,
                                onValueChange = { countdownMinutes = it; pushDisplayConfig() },
                            )
                        }
                    }
                }
                HorizontalDivider()
            }

            // ── Delete ────────────────────────────────────────────────────────
            TextButton(
                onClick  = { onDelete(); onDismiss() },
                modifier = Modifier.align(Alignment.End),
            ) {
                Icon(Icons.Outlined.Delete, contentDescription = null,
                    tint = MaterialTheme.colorScheme.error)
                Spacer(Modifier.width(4.dp))
                Text("Remove panel", color = MaterialTheme.colorScheme.error)
            }

            // Done — primary confirmation action
            androidx.compose.material3.FilledTonalButton(
                onClick  = onDismiss,
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
            ) { Text("Done") }
        }

        // ── Hue arc overlay — same HueFieldCanvas as PulseOverlay ─────────────────
        // Background hue tint — fills the container with the candidate colour
        if (hueFieldAlpha > 0f) {
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .background(hueThumbColor.copy(alpha = hueFieldAlpha.coerceAtMost(1f))),
            )
        }
        if (huePanelOpen || isHueDragActive) {
            HueFieldCanvas(
                alpha          = 1f,
                anchorScreen   = hueAnchor,
                innerRadiusPx  = hueInnerR,
                outerRadiusPx  = hueOuterR,
                arcStartDeg    = arcStartDeg,
                arcSweepDeg    = arcSweepDeg,
                thumbScreenPos = if (isHueDragActive) hueThumbScreen else hueTapPreviewPos,
                thumbColor     = hueThumbColor,
                modifier       = Modifier.matchParentSize(),
            )
            // Tap-mode overlay: taps in arc preview; tap on swatch commits; outside closes
            if (huePanelOpen && !isHueDragActive) {
                Box(
                    modifier = Modifier
                        .matchParentSize()
                        .pointerInput(hueAnchor, hueInnerR, hueOuterR, arcStartDeg, arcSweepDeg) {
                            awaitEachGesture {
                                val down = awaitFirstDown(requireUnconsumed = false)
                                var lastPos = down.position
                                down.consume()
                                while (true) {
                                    val event  = awaitPointerEvent()
                                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                    lastPos = change.position
                                    change.consume()
                                    if (!change.pressed) {
                                        val insideArc = hueArcContains(lastPos, hueAnchor, hueInnerR, hueOuterR, arcStartDeg, arcSweepDeg)
                                        val dx = lastPos.x - hueAnchor.x
                                        val dy = lastPos.y - hueAnchor.y
                                        val onSwatch = kotlin.math.sqrt((dx * dx + dy * dy).toDouble()).toFloat() < 20.dp.toPx()
                                        val onCancel = isOverCancel(lastPos, hueAnchor)
                                        if (onCancel) {
                                            // tap on cancel button = clear the custom selection
                                            if (hueActiveFor == "panel") {
                                                colorHex           = null
                                                lastPanelHueTapPos = Offset.Zero
                                            } else {
                                                falseColorHex      = null
                                                lastFalseHueTapPos = Offset.Zero
                                            }
                                            pushDisplayConfig()
                                            hueTapPreviewPos = Offset.Zero
                                            huePanelOpen     = false
                                            hueActiveFor     = null
                                        } else if (onSwatch) {
                                            // tap on swatch = commit whatever is previewed
                                            val pos = if (hueTapPreviewPos != Offset.Zero) hueTapPreviewPos else Offset.Zero
                                            if (pos != Offset.Zero) {
                                                val picked = hueArcColorAt(pos, hueAnchor, hueInnerR, hueOuterR, arcStartDeg, arcSweepDeg)
                                                if (hueActiveFor == "panel") {
                                                    colorHex = "#%02X%02X%02X".format(
                                                        (picked.red   * 255).toInt(),
                                                        (picked.green * 255).toInt(),
                                                        (picked.blue  * 255).toInt(),
                                                    )
                                                    lastPanelHueTapPos = pos
                                                    pushDisplayConfig()
                                                } else {
                                                    falseColorHex = "#%02X%02X%02X".format(
                                                        (picked.red   * 255).toInt(),
                                                        (picked.green * 255).toInt(),
                                                        (picked.blue  * 255).toInt(),
                                                    )
                                                    lastFalseHueTapPos = pos
                                                    pushDisplayConfig()
                                                }
                                            }
                                            hueTapPreviewPos = Offset.Zero
                                            huePanelOpen     = false
                                            hueActiveFor     = null
                                        } else if (insideArc) {
                                            // tap inside arc = update preview (not commit)
                                            hueTapPreviewPos = lastPos
                                            if (hueActiveFor == "panel") lastPanelHueTapPos = lastPos
                                            else                          lastFalseHueTapPos = lastPos
                                        } else {
                                            // tap outside arc = dismiss without clearing
                                            hueTapPreviewPos = Offset.Zero
                                            huePanelOpen     = false
                                            hueActiveFor     = null
                                        }
                                        break
                                    } else if (hueArcContains(lastPos, hueAnchor, hueInnerR, hueOuterR, arcStartDeg, arcSweepDeg)) {
                                        hueTapPreviewPos = lastPos
                                        if (hueActiveFor == "panel") lastPanelHueTapPos = lastPos
                                        else                          lastFalseHueTapPos = lastPos
                                    }
                                }
                            }
                        },
                )
            }
            // Cancel button — sits above the arc, glows when the finger hovers over it
            val cancelFingerPos = when {
                isHueDragActive             -> hueThumbScreen
                hueTapPreviewPos != Offset.Zero -> hueTapPreviewPos
                else                        -> Offset.Zero
            }
            val cancelHovered = isOverCancel(cancelFingerPos, hueAnchor)
            val cancelScale by animateFloatAsState(
                targetValue   = if (cancelHovered) 1.18f else 1f,
                animationSpec = tween(120),
                label         = "cancelScale",
            )
            val cancelOffsetX = (hueAnchor.x - cancelButtonSizePx / 2f).toInt()
            val cancelOffsetY = (hueAnchor.y - hueOuterR - cancelGapPx - cancelButtonSizePx).toInt()
            Surface(
                onClick = {
                    // Surface cancel button = clear the custom selection
                    if (hueActiveFor == "panel") {
                        colorHex           = null
                        lastPanelHueTapPos = Offset.Zero
                    } else if (hueActiveFor == "false") {
                        falseColorHex      = null
                        lastFalseHueTapPos = Offset.Zero
                    }
                    pushDisplayConfig()
                    hueTapPreviewPos = Offset.Zero
                    huePanelOpen     = false
                    isHueDragActive  = false
                    hueDragOffset    = Offset.Zero
                    hueActiveFor     = null
                },
                shape        = CircleShape,
                color        = if (cancelHovered) Color.White.copy(alpha = 0.92f)
                               else Color.Black.copy(alpha = 0.55f),
                contentColor = if (cancelHovered) Color.Black else Color.White,
                modifier     = Modifier
                    .offset { IntOffset(cancelOffsetX, cancelOffsetY) }
                    .scale(cancelScale)
                    .size(cancelButtonSizeDp)
                    .border(
                        width = if (cancelHovered) 3.dp else 0.dp,
                        color = if (cancelHovered) Color.White else Color.Transparent,
                        shape = CircleShape,
                    ),
            ) {
                Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                    Icon(
                        imageVector        = Icons.Outlined.Close,
                        contentDescription = "Cancel hue selection",
                        modifier           = Modifier.size(32.dp),
                    )
                }
            }
        }
        } // end Box
    }
}

// ── Shared helpers ────────────────────────────────────────────────────────────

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
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun StepperRow(
    value: Int,
    min: Int,
    max: Int,
    step: Int = 1,
    onValueChange: (Int) -> Unit,
) {
    Row(verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        TextButton(
            onClick  = { if (value - step >= min) onValueChange(value - step) },
            enabled  = value > min,
        ) { Text("−") }
        Text(value.toString(), style = MaterialTheme.typography.titleMedium)
        TextButton(
            onClick  = { if (value + step <= max) onValueChange(value + step) },
            enabled  = value < max,
        ) { Text("+") }
    }
}

/**
 * Recursive editor for a [SatRule.Group] node.
 *
 * Renders an AND/OR toggle, the list of children (leaves as metric rows,
 * sub-groups as nested editors), and buttons to add a metric or a new sub-group.
 * [onRemove] is null for the root node (cannot be removed).
 */
@Composable
private fun RuleGroupEditor(
    group: SatRule.Group,
    metrics: List<Metric>,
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
        // AND / OR toggle + optional remove-group button
        Row(verticalAlignment = Alignment.CenterVertically) {
            SingleChoiceSegmentedButtonRow(modifier = Modifier.weight(1f)) {
                SegmentedButton(
                    shape    = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
                    selected = group.isAnd,
                    onClick  = { onUpdate(group.copy(isAnd = true)) },
                    label    = { Text("AND") },
                )
                SegmentedButton(
                    shape    = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
                    selected = !group.isAnd,
                    onClick  = { onUpdate(group.copy(isAnd = false)) },
                    label    = { Text("OR") },
                )
            }
            if (onRemove != null) {
                IconButton(onClick = onRemove) {
                    Icon(Icons.Outlined.Delete, contentDescription = "Remove group")
                }
            }
        }

        // Children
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
                            text     = metric?.name ?: "Unknown",
                            style    = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.weight(1f),
                        )
                        IconButton(onClick = {
                            onUpdate(group.copy(children = group.children.toMutableList().also { it.removeAt(idx) }))
                        }) {
                            Icon(Icons.Outlined.Delete, contentDescription = "Remove metric")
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

        // Add-metric and add-group buttons
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Box {
                var showPicker by remember { mutableStateOf(false) }
                TextButton(onClick = { showPicker = true }) { Text("+ Metric") }
                DropdownMenu(
                    expanded         = showPicker,
                    onDismissRequest = { showPicker = false },
                ) {
                    metrics.forEach { m ->
                        DropdownMenuItem(
                            text    = { Text(m.name) },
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
            }) { Text("+ Group") }
        }
    }
}
