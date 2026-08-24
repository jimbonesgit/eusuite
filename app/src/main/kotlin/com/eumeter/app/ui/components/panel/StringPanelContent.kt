package com.eumeter.app.ui.components.panel

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.lerp as colorLerp
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.eumeter.app.domain.model.Metric
import com.eumeter.app.domain.model.MetricEntry
import com.eumeter.app.ui.util.activeColor
import com.eumeter.app.ui.util.completeColor
import com.eumeter.app.ui.util.contrastingContentColor
import com.eumeter.app.ui.util.incompleteColor
import com.eumeter.app.ui.util.label
import org.json.JSONObject

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun StringPanelContent(
    metric: Metric,
    latestEntry: MetricEntry?,
    displayConfig: String = "{}",
    recentlyLogged: Boolean = false,
    periodCount: Int = 0,
    /** Rendered goal saturation [0,1] with DIM_FACTOR already applied. Non-null iff a goal is
     *  configured. When present, drives a continuous colour lerp instead of the log-flash-only logic. */
    goalSaturation: Float? = null,
    activeThisPeriod: Boolean = true,
    onLogString: (String) -> Unit,
    onLongPress: () -> Unit,
    onViewData : () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    var showInput by remember { mutableStateOf(false) }
    var inputText by remember { mutableStateOf("") }
    val focusRequester = remember { FocusRequester() }
    LaunchedEffect(showInput) { if (showInput) focusRequester.requestFocus() }

    val satisfactionCount = remember(metric.config) {
        try { JSONObject(metric.config ?: "{}").optInt("satisfactionCount", 0) }
        catch (_: Exception) { 0 }
    }

    val showValue = remember(metric.config) {
        try { JSONObject(metric.config ?: "{}").optBoolean("showValue", true) }
        catch (_: Exception) { true }
    }
    val valueAlpha by animateFloatAsState(
        targetValue   = when {
            showValue      -> 1f
            recentlyLogged -> 1f
            else           -> 0f
        },
        animationSpec = tween(if (!showValue && !recentlyLogged) 800 else 0),
        label         = "string_value_alpha",
    )

    // Per docs/design-system/COLOUR.md: incomplete colour at rest, complete
    // colour as the just-logged flash. When goalSaturation is available, the
    // panel uses a continuous lerp (incompleteColor → completeColor) so goal
    // progress is visible even without a recent log flash.
    val surfaceColor by animateColorAsState(
        targetValue   = when {
            recentlyLogged         -> metric.completeColor()
            // goalSaturation is the pre-baked render value: lerp it directly.
            // DIM_FACTOR (0.85) for "met but not fresh" is already applied by the use case.
            goalSaturation != null -> colorLerp(metric.incompleteColor(), metric.completeColor(), goalSaturation)
            // No reset period, no goal (Jim, 2026-08-19): TIMESTAMPED
            // entries stay unlit — each entry is a moment, nothing stands
            // "active". UNTIL-CHANGED stays lit after the first entry — the
            // value is standing until changed. With a reset period, both
            // light on the period's first entry (at-least-one-since-reset).
            activeThisPeriod && rememberEventNeverResets(metric) -> metric.incompleteColor()
            activeThisPeriod       -> metric.completeColor()
            else                   -> metric.incompleteColor()
        },
        animationSpec = tween(if (recentlyLogged) 0 else 2500),
        label         = "log_flash",
    )
    val contentColor = contrastingContentColor(surfaceColor)

    Surface(
        shape    = MaterialTheme.shapes.medium,
        color    = surfaceColor,
        modifier = modifier
            .fillMaxSize()
            .combinedClickable(onClick = { showInput = true }, onDoubleClick = onViewData, onLongClick = onLongPress),
    ) {
        // Name — always visible at 0.7f. If value overlaps on small panels,
        // the value's own background covers it naturally.
        Box(
            modifier         = Modifier.fillMaxSize().padding(horizontal = 8.dp),
            contentAlignment = Alignment.BottomStart,
        ) {
            Text(
                text     = metric.label(),
                style    = MaterialTheme.typography.bodySmall,
                color    = contentColor.copy(alpha = 0.7f),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(bottom = 12.dp),
            )
        }
        // Value — shifted down from center toward original position; overlays name on small panels
        val display = latestEntry?.valueText
        if (display != null) {
            Box(
                modifier         = Modifier.fillMaxSize().padding(horizontal = 8.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text     = display,
                    style    = MaterialTheme.typography.bodyMedium,
                    color    = contentColor.copy(alpha = valueAlpha),
                    maxLines = 4,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .background(surfaceColor.copy(alpha = valueAlpha))
                        .padding(horizontal = 4.dp),
                )
            }
        }
    }

    if (showInput) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { showInput = false },
            title  = { Text(metric.label()) },
            text   = {
                OutlinedTextField(
                    value         = inputText,
                    onValueChange = { inputText = it },
                    singleLine    = false,
                    maxLines      = 4,
                    modifier      = Modifier.fillMaxWidth().focusRequester(focusRequester),
                )
            },
            confirmButton = {
                FilledTonalButton(
                    onClick = {
                        if (inputText.isNotBlank()) {
                            onLogString(inputText.trim())
                            inputText  = ""
                            showInput = false
                        }
                    }
                ) { Text("Save") }
            },
            dismissButton = {
                androidx.compose.material3.TextButton(onClick = { showInput = false }) {
                    Text("Cancel")
                }
            },
        )
    }
}

/** True when illumination should stay OFF despite entries existing: no reset
 *  period AND timestamped (event) semantics — a moment happened, but nothing
 *  is standing. Until-changed metrics keep their lit state. */
@androidx.compose.runtime.Composable
private fun rememberEventNeverResets(metric: com.eumeter.app.domain.model.Metric): Boolean =
    androidx.compose.runtime.remember(metric.config) {
        com.eumeter.app.domain.eventNeverResets(metric.config, metric.inputType)
    }
