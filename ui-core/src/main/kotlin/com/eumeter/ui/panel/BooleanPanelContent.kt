package com.eumeter.ui.panel

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp as colorLerp
import androidx.compose.ui.unit.dp
import com.eumeter.ui.model.PanelMetric
import com.eumeter.ui.model.PanelEntry
import com.eumeter.ui.model.effectiveEntryBehavior
import com.eumeter.ui.gesture.LocalPointerDialect
import com.eumeter.ui.gesture.PanelGestureEvent
import com.eumeter.ui.gesture.PointerDialect
import com.eumeter.ui.gesture.panelGestures
import com.eumeter.ui.util.completeColor
import com.eumeter.ui.util.contrastingContentColor
import com.eumeter.ui.util.incompleteColor
import com.eumeter.ui.util.label
import org.json.JSONObject

/**
 * Boolean panel.
 *
 * `tapMode` in [displayConfig] controls tap behaviour:
 * - "toggle" (default): whole panel tap toggles the value
 * - "split": left half logs FALSE, right half logs TRUE; a faint divider line is shown
 *
 * [onTap] receives the explicit Boolean value to log (not the old "current").
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun BooleanPanelContent(
    metric: PanelMetric,
    latestEntry: PanelEntry?,
    displayConfig: String,
    recentlyLogged: Boolean = false,
    /** Pre-computed goal satisfaction using the goal-period window (wider than reset period when dissociated). */
    goalSatisfied: Boolean? = null,
    /** Rendered goal saturation [0,1] with DIM_FACTOR already applied for GoalExpr-driven metrics.
     *  Non-null iff a goal is configured. When present, drives a continuous colour lerp
     *  (falseColor → accentColor) instead of the legacy binary switch. */
    goalSaturation: Float? = null,
    /** Whether the metric has ≥1 user entry in the current reset period. Drives dimmed-vs-full colour. */
    activeThisPeriod: Boolean = true,
    onTap: (Boolean?) -> Unit,
    onLongPress: () -> Unit,
    onViewData: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    // tapMode and stateMode are stored in Metric.config (user-configured per metric).
    // displayConfig (panel) holds only panel-level visual settings (showValue, etc.)
    val metricCfg = remember(metric.config) {
        try { JSONObject(metric.config ?: "{}") } catch (_: Exception) { JSONObject() }
    }
    val tapMode = metricCfg.optString("tapMode", "toggle")
    val isSplit = tapMode == "split"
    val entryBehavior = effectiveEntryBehavior(metricCfg, metric.inputType)
    // In timestamped+toggle each tap logs a fixed value (no prior state to flip).
    // Default "true" if unset for backward compatibility.
    val toggleTapValue: Boolean? = if (entryBehavior == "timestamped" && tapMode == "toggle") {
        metricCfg.optString("tapMeans", "true") != "false"
    } else null

    val isTrue = latestEntry?.valueBool == true

    // Goal: key absent = no goal; "goalValue": true/false = goal target
    val goalSet = remember(metric.config) {
        try { JSONObject(metric.config ?: "{}").has("goalValue") }
        catch (_: Exception) { false }
    }
    val goalTargetTrue = remember(metric.config) {
        try { JSONObject(metric.config ?: "{}").optBoolean("goalValue", true) }
        catch (_: Exception) { true }
    }
    val goalMet = goalSet && (isTrue == goalTargetTrue)

    val showValue = remember(metric.config) {
        try { JSONObject(metric.config ?: "{}").optBoolean("showValue", true) }
        catch (_: Exception) { true }
    }
    // Timestamped Boolean: every tap is an independent event, so the panel must
    // not stay lit indefinitely. The background and value glyph illuminate during
    // the recentlyLogged pulse window, then fade to a neutral resting state.
    val isTimestamped = entryBehavior == "timestamped"
    val valueAlpha by animateFloatAsState(
        targetValue   = when {
            isTimestamped  -> if (recentlyLogged) 1f else 0f
            showValue      -> 1f
            recentlyLogged -> 1f
            else           -> 0f
        },
        animationSpec = tween(
            when {
                isTimestamped && !recentlyLogged -> 600
                !showValue && !recentlyLogged    -> 800
                else                             -> 0
            }
        ),
        label         = "bool_value_alpha",
    )
    val accentColor = metric.completeColor()
    val falseColor  = metric.incompleteColor()

    // Goal-met → complete slot; otherwise → incomplete slot.
    // Boolean panels with no goal configured behave as before: the value itself
    // drives which slot is shown (true → complete, false → incomplete). This
    // keeps the existing two-tone visual without introducing a third state.
    // goalSatisfied (from the use case) uses the goal-period window and handles
    // the daily-reset synthetic-entry problem; fall back to local goalMet if absent.
    val isComplete = if (goalSet) (goalSatisfied ?: goalMet) else isTrue

    // Universal resting colour — see docs/design-system/COLOUR.md.
    // Same value (metric.incompleteColor(), default BoolFalseDefault) as Numeric /
    // String / MultipleChoice panels, so timestamped-Boolean fades back to the
    // exact same grey those panels rest at after a log flash.
    val neutralColor = falseColor
    val backgroundColor by animateColorAsState(
        targetValue   = when {
            // Log flash fires for all boolean types.
            isTimestamped && recentlyLogged -> accentColor
            // Goal saturation applies to all boolean types (timestamped or not).
            // DIM_FACTOR for "met but not refreshed this period" is pre-baked by the use case.
            goalSaturation != null          -> colorLerp(falseColor, accentColor, goalSaturation)
            // No goal, timestamped, NEVER resets: perma-grey — moments
            // happened, nothing stands (the log flash still fires above).
            isTimestamped && rememberNeverEvent(metric) -> neutralColor
            // No goal, timestamped: partial when active this period (leaves room for flash feedback).
            isTimestamped                   -> if (activeThisPeriod) colorLerp(falseColor, accentColor, 0.5f) else neutralColor
            // No goal, until-changed: current value drives the colour.
            isComplete                      -> accentColor
            else                            -> falseColor
        },
        animationSpec = tween(if (isTimestamped && !recentlyLogged) 2500 else 300),
        label         = "bool_bg",
    )
    val contentColor = contrastingContentColor(backgroundColor)

    // PRESS CUE — Mouse dialect only, so the phone's look stays exactly as
    // it is. A click's true/false colour change can only land after the
    // double-click disambiguation window plus the write round-trip; this
    // tint answers on the DOWN, so a click is never met with a still panel.
    val pressCue = LocalPointerDialect.current == PointerDialect.Mouse
    var pressedFalse by remember { mutableStateOf(false) }
    var pressedTrue  by remember { mutableStateOf(false) }

    Surface(
        shape    = MaterialTheme.shapes.medium,
        color    = backgroundColor,
        modifier = modifier.fillMaxSize(),
    ) {
        if (isSplit) {
            // Split-tap: left = false, right = true
            Row(modifier = Modifier.fillMaxSize()) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .panelGestures(key = metric.id to "false") { event ->
                            if (pressCue) pressedFalse = event is PanelGestureEvent.Down
                            when (event) {
                                is PanelGestureEvent.Tap      -> onTap(false)
                                is PanelGestureEvent.EditMode -> onLongPress()
                                is PanelGestureEvent.DoubleTap -> onViewData()
                                else                          -> Unit
                            }
                        },
                ) {
                    val cueAlpha by pressCueAlpha(pressedFalse)
                    if (cueAlpha > 0f) {
                        Box(Modifier.fillMaxSize().background(contentColor.copy(alpha = cueAlpha)))
                    }
                }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .panelGestures(key = metric.id to "true") { event ->
                            if (pressCue) pressedTrue = event is PanelGestureEvent.Down
                            when (event) {
                                is PanelGestureEvent.Tap      -> onTap(true)
                                is PanelGestureEvent.EditMode -> onLongPress()
                                is PanelGestureEvent.DoubleTap -> onViewData()
                                else                          -> Unit
                            }
                        },
                ) {
                    val cueAlpha by pressCueAlpha(pressedTrue)
                    if (cueAlpha > 0f) {
                        Box(Modifier.fillMaxSize().background(contentColor.copy(alpha = cueAlpha)))
                    }
                }
            }
            // Faint divider line down the centre
            Canvas(modifier = Modifier.fillMaxSize()) {
                drawLine(
                    color       = contentColor.copy(alpha = 0.25f),
                    start       = Offset(size.width / 2f, 12f),
                    end         = Offset(size.width / 2f, size.height - 12f),
                    strokeWidth = 1.5f,
                )
            }
            // Labels — name only; the divider line alone
            // distinguishes the two tap halves (left = false, right = true).
            Box(modifier = Modifier.fillMaxSize()) {
                // One line in a one-row tile: two were cut through at the bottom.
                androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxSize()) {
                PanelName(
                    text     = metric.label(),
                    style    = MaterialTheme.typography.bodySmall,
                    displayConfig = displayConfig,
                    color    = contentColor.copy(alpha = 0.9f),
                    maxLines = if (maxHeight < 64.dp) 1 else 2,
                    alone    = true,
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(start = 10.dp, end = 10.dp, top = 10.dp),
                )
                }
            }
        } else {
            // Toggle mode — whole panel tap
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .panelGestures(key = metric.id to "toggle") { event ->
                        if (pressCue) pressedTrue = event is PanelGestureEvent.Down
                        when (event) {
                            // null → view model toggles; non-null → log fixed value
                            is PanelGestureEvent.Tap      -> onTap(toggleTapValue)
                            is PanelGestureEvent.EditMode -> onLongPress()
                            is PanelGestureEvent.DoubleTap -> onViewData()
                            else                          -> Unit
                        }
                    },
            ) {
                val cueAlpha by pressCueAlpha(pressedTrue)
                if (cueAlpha > 0f) {
                    Box(Modifier.fillMaxSize().background(contentColor.copy(alpha = cueAlpha)))
                }
                // No big centre glyph — the panel-wide fill colour (see backgroundColor
                // animation above) is the only true/false indication.
                // One line in a one-row tile: two were cut through at the bottom.
                androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxSize()) {
                PanelName(
                    text     = metric.label(),
                    style    = MaterialTheme.typography.bodySmall,
                    displayConfig = displayConfig,
                    color    = contentColor.copy(alpha = 0.9f),
                    maxLines = if (maxHeight < 64.dp) 1 else 2,
                    alone    = true,
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(start = 10.dp, end = 10.dp, top = 10.dp),
                )
                }
            }
        }
    }
}

/** See [com.eumeter.ui.model.eventNeverResets]: timestamped + never-reset
 *  stays unlit — nothing is standing "active". */
@androidx.compose.runtime.Composable
private fun rememberNeverEvent(metric: com.eumeter.ui.model.PanelMetric): Boolean =
    androidx.compose.runtime.remember(metric.config) {
        com.eumeter.ui.model.eventNeverResets(metric.config, metric.inputType)
    }
