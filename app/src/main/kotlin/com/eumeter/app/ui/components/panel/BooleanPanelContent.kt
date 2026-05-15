package com.eumeter.app.ui.components.panel

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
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
import com.eumeter.app.ui.theme.BoolFalseDefault
import com.eumeter.app.ui.theme.BoolTrueDefault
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
    val valueAlpha by animateFloatAsState(
        targetValue   = when {
            showValue      -> 1f
            recentlyLogged -> 1f
            else           -> 0f
        },
        animationSpec = tween(if (!showValue && !recentlyLogged) 800 else 0),
        label         = "bool_value_alpha",
    )
    val accentColor = metric.colorHex?.let { parseColor(it) } ?: BoolTrueDefault
    val falseColor = remember(displayConfig) {
        try {
            val hex = JSONObject(displayConfig).optString("falseColorHex", "")
            if (hex.isNotBlank()) parseColor(hex) else null
        } catch (_: Exception) { null }
    } ?: BoolFalseDefault

    val backgroundColor by animateColorAsState(
        targetValue   = if (isTrue) accentColor else falseColor,
        animationSpec = tween(300),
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
                        .combinedClickable(
                            onClick      = { onTap(false) },
                            onLongClick  = onLongPress,
                        ),
                )
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .combinedClickable(
                            onClick      = { onTap(true) },
                            onLongClick  = onLongPress,
                        ),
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
                Text(
                    text     = metric.name,
                    style    = MaterialTheme.typography.labelLarge,
                    color    = Color.White.copy(alpha = 0.9f),
                    modifier = Modifier.align(Alignment.BottomStart),
                )
                if (goalSet) {
                    Text(
                        text     = if (goalMet) "★" else "☆",
                        style    = MaterialTheme.typography.labelSmall,
                        color    = Color.White.copy(alpha = if (goalMet) 1f else 0.35f),
                        modifier = Modifier.align(Alignment.BottomEnd),
                    )
                }
            }
        } else {
            // Toggle mode — whole panel tap
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .combinedClickable(
                        onClick     = { onTap(null) },   // null → view model will toggle
                        onLongClick = onLongPress,
                    )
                    .padding(16.dp),
            ) {
                if (isTrue) {
                    Text(
                        text     = "✓",
                        style    = MaterialTheme.typography.displayMedium,
                        color    = Color.White.copy(alpha = 0.9f * valueAlpha),
                        modifier = Modifier.align(Alignment.Center),
                    )
                }
                Text(
                    text     = metric.name,
                    style    = MaterialTheme.typography.labelLarge,
                    color    = Color.White.copy(alpha = 0.9f),
                    modifier = Modifier.align(Alignment.BottomStart),
                )
                if (goalSet) {
                    Text(
                        text     = if (goalMet) "★" else "☆",
                        style    = MaterialTheme.typography.labelSmall,
                        color    = Color.White.copy(alpha = if (goalMet) 1f else 0.35f),
                        modifier = Modifier.align(Alignment.BottomEnd),
                    )
                }
            }
        }
    }
}

private fun parseColor(hex: String): Color = try {
    Color(android.graphics.Color.parseColor(if (hex.startsWith("#")) hex else "#$hex"))
} catch (_: Exception) {
    BoolTrueDefault
}

