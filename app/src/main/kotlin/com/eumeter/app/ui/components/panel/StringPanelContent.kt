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
    onLogString: (String) -> Unit,
    onLongPress: () -> Unit,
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
    // colour as the just-logged flash. Universal across all panel types.
    val surfaceColor by animateColorAsState(
        targetValue   = if (recentlyLogged) metric.completeColor()
                        else metric.incompleteColor(),
        animationSpec = tween(if (recentlyLogged) 0 else 2500),
        label         = "log_flash",
    )
    val contentColor = contrastingContentColor(surfaceColor)

    Surface(
        shape    = MaterialTheme.shapes.medium,
        color    = surfaceColor,
        modifier = modifier
            .fillMaxSize()
            .combinedClickable(onClick = { showInput = true }, onLongClick = onLongPress),
    ) {
        Box(
            modifier         = Modifier.fillMaxSize().padding(horizontal = 8.dp, vertical = 12.dp),
            contentAlignment = Alignment.BottomStart,
        ) {
            Column {
                val display = latestEntry?.valueText
                if (display != null) {
                    Text(
                        text     = display,
                        style    = MaterialTheme.typography.bodyMedium,
                        color    = contentColor.copy(alpha = valueAlpha),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Text(
                    text     = metric.label(),
                    style    = MaterialTheme.typography.bodySmall,
                    color    = contentColor.copy(alpha = 0.7f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            // Goal progress bar
            if (satisfactionCount > 0) {
                val goalMet    = periodCount >= satisfactionCount
                val goalColor  = metric.activeColor(goalMet)
                val trackColor = contentColor.copy(alpha = 0.12f)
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
