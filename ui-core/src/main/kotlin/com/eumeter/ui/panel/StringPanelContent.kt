package com.eumeter.ui.panel

import com.eumeter.look.EuLabel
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
import com.eumeter.ui.model.PanelMetric
import com.eumeter.ui.model.PanelEntry
import com.eumeter.ui.gesture.LocalPointerDialect
import com.eumeter.ui.gesture.PanelGestureEvent
import com.eumeter.ui.gesture.PointerDialect
import com.eumeter.ui.gesture.panelGestures
import com.eumeter.ui.util.activeColor
import com.eumeter.ui.util.completeColor
import com.eumeter.ui.util.contrastingContentColor
import com.eumeter.ui.util.incompleteColor
import com.eumeter.ui.util.label
import org.json.JSONObject

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun StringPanelContent(
    metric: PanelMetric,
    latestEntry: PanelEntry?,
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
    /**
     * When set, a tap asks the HOST to collect the text instead of opening
     * this panel's own dialog — the desktop hoists entry into an overlay
     * confined to its tab, where a window-modal dialog would block the tab
     * strip. Null (the default, and the phone) keeps the dialog below.
     */
    onRequestInput: (() -> Unit)? = null,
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

    val openInput = { onRequestInput?.invoke() ?: run { showInput = true } }

    // MOUSE speaks the gesture machine (fast tap resolution, right-click
    // edit, press cue); TOUCH keeps the combinedClickable it has always had,
    // so the phone's feel is untouched. combinedClickable waits the SYSTEM
    // double-click timeout before delivering every single click — the very
    // lag the mouse dialect exists to remove.
    val mouseDialect = LocalPointerDialect.current == PointerDialect.Mouse
    var pressed by remember { mutableStateOf(false) }
    val clickModifier = if (mouseDialect) {
        Modifier.panelGestures(key = metric.id) { event ->
            pressed = event is PanelGestureEvent.Down
            when (event) {
                is PanelGestureEvent.Tap       -> openInput()
                is PanelGestureEvent.DoubleTap -> onViewData()
                is PanelGestureEvent.EditMode  -> onLongPress()
                else                           -> Unit
            }
        }
    } else {
        Modifier.combinedClickable(onClick = openInput, onDoubleClick = onViewData, onLongClick = onLongPress)
    }

    Surface(
        shape    = MaterialTheme.shapes.medium,
        color    = surfaceColor,
        modifier = modifier
            .fillMaxSize()
            .then(clickModifier),
    ) {
        // Name — always visible at 0.7f. If value overlaps on small panels,
        // the value's own background covers it naturally.
        Box(
            modifier         = Modifier.fillMaxSize().padding(horizontal = 8.dp),
            contentAlignment = Alignment.TopStart,
        ) {
            PanelName(
                text     = metric.label(),
                style    = MaterialTheme.typography.bodySmall,
                displayConfig = displayConfig,
                color    = contentColor.copy(alpha = 0.7f),
                maxLines = 2,
                modifier = Modifier.padding(top = 10.dp),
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
        if (pressed) {
            Box(Modifier.fillMaxSize().background(contentColor.copy(alpha = 0.12f)))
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
                // Ghosted while empty, as Duration's is: never a Save that
                // silently does nothing.
                FilledTonalButton(
                    enabled = inputText.isNotBlank(),
                    onClick = {
                        if (inputText.isNotBlank()) {
                            onLogString(inputText.trim())
                            inputText  = ""
                            showInput = false
                        }
                    }
                ) { EuLabel("Save") }
            },
            dismissButton = {
                androidx.compose.material3.TextButton(onClick = { showInput = false }) {
                    EuLabel("Cancel")
                }
            },
        )
    }
}

/** True when illumination should stay OFF despite entries existing: no reset
 *  period AND timestamped (event) semantics — a moment happened, but nothing
 *  is standing. Until-changed metrics keep their lit state. */
@androidx.compose.runtime.Composable
private fun rememberEventNeverResets(metric: com.eumeter.ui.model.PanelMetric): Boolean =
    androidx.compose.runtime.remember(metric.config) {
        com.eumeter.ui.model.eventNeverResets(metric.config, metric.inputType)
    }
