package com.eumeter.app.ui.components.panel

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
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
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.eumeter.app.domain.model.Metric
import com.eumeter.app.domain.model.MetricEntry
import com.eumeter.app.ui.gesture.PanelGestureEvent
import com.eumeter.app.ui.gesture.panelGestures
import com.eumeter.app.ui.util.completeColor
import com.eumeter.app.ui.util.incompleteColor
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
    metric: Metric,
    latestEntry: MetricEntry?,
    displayConfig: String,
    recentlyLogged: Boolean = false,
    onTap: (Boolean?) -> Unit,
    onLongPress: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // tapMode and stateMode are stored in Metric.config (user-configured per metric).
    // displayConfig (Panel) holds only panel-level visual settings (showValue, etc.)
    val metricCfg = remember(metric.config) {
        try { JSONObject(metric.config ?: "{}") } catch (_: Exception) { JSONObject() }
    }
    val tapMode = metricCfg.optString("tapMode", "toggle")
    val isSplit = tapMode == "split"
    val stateMode = metricCfg.optString("stateMode", "timestamped")
    // In timestamped+toggle each tap logs a fixed value (no prior state to flip).
    // Default "true" if unset for backward compatibility.
    val toggleTapValue: Boolean? = if (stateMode == "timestamped" && tapMode == "toggle") {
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

    val showValue = remember(displayConfig) {
        try { JSONObject(displayConfig).optBoolean("showValue", true) }
        catch (_: Exception) { true }
    }
    // Timestamped Boolean: every tap is an independent event, so the panel must
    // not stay lit indefinitely. The background and value glyph illuminate during
    // the recentlyLogged pulse window, then fade to a neutral resting state.
    val isTimestamped = stateMode == "timestamped"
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
    val isComplete = if (goalSet) goalMet else isTrue

    val neutralColor = MaterialTheme.colorScheme.surfaceVariant
    val backgroundColor by animateColorAsState(
        targetValue   = when {
            // Timestamped: pulse to the accent (complete) colour on every
            // tap regardless of value, then fade to neutral. Each tap is an
            // independent record; the accent flash signals "kept".
            isTimestamped && recentlyLogged  -> accentColor
            isTimestamped                    -> neutralColor
            isComplete                       -> accentColor
            else                             -> falseColor
        },
        animationSpec = tween(if (isTimestamped && !recentlyLogged) 600 else 300),
        label         = "bool_bg",
    )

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
                            when (event) {
                                is PanelGestureEvent.Tap      -> onTap(false)
                                is PanelGestureEvent.EditMode -> onLongPress()
                                else                          -> Unit
                            }
                        },
                )
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .panelGestures(key = metric.id to "true") { event ->
                            when (event) {
                                is PanelGestureEvent.Tap      -> onTap(true)
                                is PanelGestureEvent.EditMode -> onLongPress()
                                else                          -> Unit
                            }
                        },
                )
            }
            // Faint divider line down the centre
            Canvas(modifier = Modifier.fillMaxSize()) {
                drawLine(
                    color       = Color.White.copy(alpha = 0.25f),
                    start       = Offset(size.width / 2f, 12f),
                    end         = Offset(size.width / 2f, size.height - 12f),
                    strokeWidth = 1.5f,
                )
            }
            // Labels
            Box(modifier = Modifier.fillMaxSize().padding(16.dp)) {
                Text(
                    text     = "✗",
                    style    = MaterialTheme.typography.titleLarge,
                    color    = Color.White.copy(alpha = 0.6f * valueAlpha),
                    modifier = Modifier.align(Alignment.CenterStart),
                )
                Text(
                    text     = "✓",
                    style    = MaterialTheme.typography.titleLarge,
                    color    = Color.White.copy(alpha = 0.6f * valueAlpha),
                    modifier = Modifier.align(Alignment.CenterEnd),
                )
                // Name + optional goal star share the bottom row so they never overlap
                Row(
                    modifier             = Modifier.align(Alignment.BottomStart).fillMaxWidth(),
                    verticalAlignment    = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text     = metric.name,
                        style    = MaterialTheme.typography.labelLarge,
                        color    = Color.White.copy(alpha = 0.9f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false).padding(end = if (goalSet) 4.dp else 0.dp),
                    )
                    if (goalSet) {
                        Text(
                            text  = if (goalMet) "★" else "☆",
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White.copy(alpha = if (goalMet) 1f else 0.35f),
                        )
                    }
                }
            }
        } else {
            // Toggle mode — whole panel tap
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .panelGestures(key = metric.id to "toggle") { event ->
                        when (event) {
                            // null → view model toggles; non-null → log fixed value
                            is PanelGestureEvent.Tap      -> onTap(toggleTapValue)
                            is PanelGestureEvent.EditMode -> onLongPress()
                            else                          -> Unit
                        }
                    }
                    .padding(16.dp),
            ) {
                if (isTrue) {
                    // headlineLarge (32sp) keeps the checkmark prominent but gives the name room
                    Text(
                        text     = "✓",
                        style    = MaterialTheme.typography.headlineLarge,
                        color    = Color.White.copy(alpha = 0.9f * valueAlpha),
                        modifier = Modifier.align(Alignment.Center),
                    )
                }
                // Name + optional goal star share the bottom row so they never overlap
                Row(
                    modifier             = Modifier.align(Alignment.BottomStart).fillMaxWidth(),
                    verticalAlignment    = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text     = metric.name,
                        style    = MaterialTheme.typography.labelLarge,
                        color    = Color.White.copy(alpha = 0.9f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false).padding(end = if (goalSet) 4.dp else 0.dp),
                    )
                    if (goalSet) {
                        Text(
                            text  = if (goalMet) "★" else "☆",
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White.copy(alpha = if (goalMet) 1f else 0.35f),
                        )
                    }
                }
            }
        }
    }
}

