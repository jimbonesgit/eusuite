package com.eumeter.app.ui.components.panel

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.eumeter.app.domain.model.Metric
import com.eumeter.app.domain.model.MetricEntry
import com.eumeter.app.ui.util.activeColor
import com.eumeter.app.ui.util.completeColor
import com.eumeter.app.ui.util.incompleteColor
import org.json.JSONObject

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun StringPanelContent(
    metric: Metric,
    latestEntry: MetricEntry?,
    displayConfig: String = "{}",
    recentlyLogged: Boolean = false,
    periodCount: Int = 0,
    onLogString: (String) -> Unit,
    onLongPress: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var showInput by remember { mutableStateOf(false) }
    var inputText by remember { mutableStateOf("") }

    val satisfactionCount = remember(metric.config) {
        try { JSONObject(metric.config ?: "{}").optInt("satisfactionCount", 0) }
        catch (_: Exception) { 0 }
    }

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
        label         = "string_value_alpha",
    )

    // Per docs/design-system/COLOUR.md: incomplete colour at rest, complete
    // colour as the just-logged flash. Universal across all panel types.
    val surfaceColor by animateColorAsState(
        targetValue   = if (recentlyLogged) metric.completeColor()
                        else metric.incompleteColor(),
        animationSpec = tween(if (recentlyLogged) 0 else 2500),
        label         = "log_flash",
    )

    Surface(
        shape    = MaterialTheme.shapes.medium,
        color    = surfaceColor,
        modifier = modifier
            .fillMaxSize()
            .combinedClickable(onClick = { showInput = true }, onLongClick = onLongPress),
    ) {
        Box(
            modifier         = Modifier.fillMaxSize().padding(12.dp),
            contentAlignment = Alignment.BottomStart,
        ) {
            Column {
                Text(
                    text     = metric.name,
                    style    = MaterialTheme.typography.labelLarge,
                    color    = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val display = latestEntry?.valueText
                if (display != null) {
                    Text(
                        text  = display,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = valueAlpha),
                        maxLines = 2,
                    )
                }
            }
            // Goal progress bar
            if (satisfactionCount > 0) {
                val goalMet    = periodCount >= satisfactionCount
                val goalColor  = metric.activeColor(goalMet)
                val trackColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f)
                val progress = (periodCount.toFloat() / satisfactionCount).coerceIn(0f, 1f)
                Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(4.dp)
                        .align(Alignment.BottomStart),
                ) {
                    drawRect(color = trackColor, size = size)
                    drawRect(color = goalColor, size = size.copy(width = size.width * progress))
                }
            }
        }
    }

    if (showInput) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { showInput = false },
            title  = { Text(metric.name) },
            text   = {
                OutlinedTextField(
                    value         = inputText,
                    onValueChange = { inputText = it },
                    placeholder   = { Text("Enter value…") },
                    singleLine    = false,
                    maxLines      = 4,
                    modifier      = Modifier.fillMaxWidth(),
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
                ) { Text("Log") }
            },
            dismissButton = {
                androidx.compose.material3.TextButton(onClick = { showInput = false }) {
                    Text("Cancel")
                }
            },
        )
    }
}
