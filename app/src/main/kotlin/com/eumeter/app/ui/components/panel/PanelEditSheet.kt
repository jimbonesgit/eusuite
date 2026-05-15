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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.eumeter.app.domain.model.Metric
import com.eumeter.app.domain.model.Panel
import com.eumeter.app.domain.model.PanelWithMetrics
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
) {
    val panel = panelWithMetrics.panel
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = false)

    // Parse existing displayConfig
    val cfg = remember(panel.displayConfig) {
        try { JSONObject(panel.displayConfig) } catch (_: Exception) { JSONObject() }
    }

    var colSpan by remember { mutableStateOf(panel.gridColSpan) }
    var rowSpan by remember { mutableStateOf(panel.gridRowSpan) }
    var selectedMetricIds by remember {
        mutableStateOf(panelWithMetrics.metrics.map { it.id }.toSet())
    }
    var showValue      by remember { mutableStateOf(cfg.optBoolean("showValue", true)) }
    var colorHex       by remember { mutableStateOf<String?>(cfg.optString("colorHex").ifBlank { null }) }
    var falseColorHex  by remember { mutableStateOf<String?>(cfg.optString("falseColorHex").ifBlank { null }) }
    var valueMode      by remember { mutableStateOf(cfg.optString("valueMode", "latest")) }
    var periodMode     by remember { mutableStateOf(cfg.optString("periodMode", "rolling")) }
    var periodHours    by remember { mutableStateOf(cfg.optInt("periodHours", 24)) }
    var enableStopwatch by remember { mutableStateOf(cfg.optBoolean("enableStopwatch", false)) }
    var enableCountdown by remember { mutableStateOf(cfg.optBoolean("enableCountdown", false)) }
    var countdownMinutes by remember { mutableStateOf(cfg.optInt("countdownMinutes", 5)) }

    val hasNumericOrInteger = panelWithMetrics.metrics.any {
        it.inputType == Metric.InputType.NUMERIC || it.inputType == Metric.InputType.INTEGER
    }
    val hasBoolean = panelWithMetrics.metrics.any { it.inputType == Metric.InputType.BOOLEAN }

    // Live commit helpers: push every change immediately so the user sees the panel
    // update behind the sheet and changes can't be lost via unexpected dismissal.
    fun pushDisplayConfig() {
        val out = JSONObject()
        out.put("showValue", showValue)
        colorHex?.let { out.put("colorHex", it) }
        falseColorHex?.let { out.put("falseColorHex", it) }
        out.put("valueMode", valueMode)
        out.put("periodMode", periodMode)
        out.put("periodHours", periodHours)
        if (enableStopwatch) out.put("enableStopwatch", true)
        if (enableCountdown) {
            out.put("enableCountdown", true)
            out.put("countdownMinutes", countdownMinutes)
        }
        onDisplayConfigChange(out.toString())
    }
    fun pushSize() {
        onSizeChange(colSpan, rowSpan)
    }
    fun pushMetrics() {
        val newIds = allMetrics.filter { it.id in selectedMetricIds }.map { it.id }
        onMetricsChange(newIds)
    }

    ModalBottomSheet(
        onDismissRequest = { onDismiss() },
        sheetState       = sheetState,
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

            // ── Metrics (compound panel) ──────────────────────────────────────
            SheetSection(title = "Metrics on this panel") {
                val active = allMetrics.filter { !it.isArchived }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    active.forEach { metric ->
                        FilterChip(
                            selected = metric.id in selectedMetricIds,
                            onClick  = {
                                selectedMetricIds = if (metric.id in selectedMetricIds)
                                    selectedMetricIds - metric.id
                                else
                                    selectedMetricIds + metric.id
                                pushMetrics()
                            },
                            label = { Text(metric.name) },
                        )
                    }
                }
                if (active.isEmpty()) {
                    Text("No metrics yet — create one first.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            HorizontalDivider()

            // ── Display options ───────────────────────────────────────────────
            SheetSection(title = "Display") {
                SwitchRow(label = "Show current value", checked = showValue,
                    onCheckedChange = { showValue = it; pushDisplayConfig() })

                Text("Accent colour", style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 8.dp))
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
                }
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
                    }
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
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("rolling" to "Rolling", "daily" to "Daily", "weekly" to "Weekly", "manual" to "Manual")
                        .forEach { (key, label) ->
                            FilterChip(
                                selected = periodMode == key,
                                onClick  = { periodMode = key; pushDisplayConfig() },
                                label    = { Text(label) },
                            )
                        }
                }
                if (periodMode == "rolling") {
                    Row(verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(top = 4.dp)) {
                        Text("Hours:", style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.width(8.dp))
                        StepperRow(value = periodHours, min = 1, max = 168,
                            step = 1, onValueChange = { periodHours = it; pushDisplayConfig() })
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
