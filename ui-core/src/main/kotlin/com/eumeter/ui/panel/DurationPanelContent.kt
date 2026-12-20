package com.eumeter.ui.panel

import com.eumeter.look.EuLabel
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.eumeter.ui.gesture.PanelGestureEvent
import com.eumeter.ui.gesture.panelGestures
import com.eumeter.ui.model.PanelEntry
import com.eumeter.ui.model.PanelMetric
import com.eumeter.ui.time.formatDurationSecs
import com.eumeter.ui.util.completeColor
import com.eumeter.ui.util.contrastingContentColor
import com.eumeter.ui.util.incompleteColor
import com.eumeter.ui.util.label

/**
 * Panel for DURATION metrics: how long something took, TYPED IN.
 *
 * The stopwatch and countdown that used to live here were removed whole
 * (2026-11-14) ahead of a rebuild; what is left is the one capture that
 * never depended on them. Tap = type a duration; double-tap = data view;
 * long-press = edit mode.
 */
@Composable
fun DurationPanelContent(
    metric        : PanelMetric,
    displayConfig : String = "{}",
    recentlyLogged: Boolean = false,
    latestEntry   : PanelEntry? = null,
    periodTotal   : Double? = null,
    onLongPress   : () -> Unit = {},
    onLogDuration : (secs: Long) -> Unit = {},
    onViewData    : () -> Unit = {},
    modifier      : Modifier = Modifier,
) {
    var showTypeIn by remember { mutableStateOf(false) }

    val bgColor by animateColorAsState(
        targetValue   = if (recentlyLogged) metric.completeColor() else metric.incompleteColor(),
        animationSpec = tween(if (recentlyLogged) 2500 else 300),
        label         = "duration_bg",
    )
    val contentColor = contrastingContentColor(bgColor)

    TileSurface(
        color    = bgColor,
        modifier = modifier
            .fillMaxSize()
            .panelGestures(key = metric.id) { event ->
                when (event) {
                    is PanelGestureEvent.Tap       -> showTypeIn = true
                    is PanelGestureEvent.DoubleTap -> onViewData()
                    is PanelGestureEvent.EditMode  -> onLongPress()
                    else                           -> Unit
                }
            },
    ) {
        Column(Modifier.fillMaxSize().padding(8.dp)) {
            PanelName(
                text          = metric.label(),
                style         = MaterialTheme.typography.bodySmall,
                displayConfig = displayConfig,
                color         = contentColor.copy(alpha = 0.7f),
                maxLines      = 2,
            )
            Spacer(Modifier.height(4.dp))
            val lastSecs  = latestEntry?.let { it.valueInt ?: it.valueNumeric?.toLong() }
            val totalSecs = periodTotal?.toLong()?.takeIf { it > 0L }
            Text(
                text     = (totalSecs ?: lastSecs)?.let { formatDurationSecs(it) } ?: "–",
                style    = MaterialTheme.typography.titleMedium,
                color    = contentColor,
                maxLines = 1,
            )
            if (totalSecs != null && lastSecs != null) {
                Text(
                    text     = "last ${formatDurationSecs(lastSecs)}",
                    style    = MaterialTheme.typography.labelSmall,
                    color    = contentColor.copy(alpha = 0.5f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.wholeOrNothing(),
                )
            }
        }
    }

    if (showTypeIn) {
        DurationInputDialog(
            title        = "Log a duration",
            confirmLabel = "Log",
            onDismiss    = { showTypeIn = false },
            onConfirm    = { secs ->
                showTypeIn = false
                onLogDuration(secs)
            },
        )
    }
}

/**
 * One duration input for everything: a single value in whichever unit the
 * user prefers — seconds, minutes, or hours — with a live preview of the
 * resulting time. No forced hours+minutes split.
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun DurationInputDialog(
    title       : String,
    confirmLabel: String,
    onDismiss   : () -> Unit,
    onConfirm   : (secs: Long) -> Unit,
) {
    var valueText by remember { mutableStateOf("") }
    var unit      by remember { mutableStateOf("min") }
    val secs: Long? = typedDurationSecs(valueText, unit)
    AlertDialog(
        onDismissRequest = onDismiss,
        title            = { Text(title) },
        text             = {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                com.eumeter.look.EuOutlinedTextField(
                    value           = valueText,
                    onValueChange   = { valueText = it },
                    singleLine      = true,
                    textStyle       = MaterialTheme.typography.headlineSmall.copy(
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    ),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier        = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(10.dp))
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    listOf("sec" to "sec", "min" to "min", "hr" to "hr").forEachIndexed { i, (v, lbl) ->
                        SegmentedButton(
                            selected = unit == v,
                            onClick  = { unit = v },
                            shape    = SegmentedButtonDefaults.itemShape(index = i, count = 3),
                            label    = { EuLabel(lbl) },
                        )
                    }
                }
                Spacer(Modifier.height(10.dp))
                Text(
                    text  = secs?.let { "= ${formatDurationSecs(it)}" } ?: " ",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.primary.copy(alpha = if (secs != null) 1f else 0f),
                )
            }
        },
        confirmButton    = {
            TextButton(
                enabled = secs != null,
                onClick = { secs?.let(onConfirm) },
            ) { EuLabel(confirmLabel) }
        },
        dismissButton    = { TextButton(onClick = onDismiss) { EuLabel("Cancel") } },
    )
}

/**
 * A typed duration in seconds: [text] in "sec", "hr" or (anything else) minutes, to the NEAREST second, null
 * when it is not a length. It was cut off (2026-12-08, second pass): 4.1 min is 245.99999999999997 as a double
 * and was logged as 245 s (04:05) where the person typed 04:06.
 */
internal fun typedDurationSecs(text: String, unit: String): Long? =
    text.trim().replace(',', '.').toDoubleOrNull()?.takeIf { it > 0.0 && !it.isInfinite() }?.let {
        Math.round(when (unit) {
            "sec" -> it
            "hr"  -> it * 3600.0
            else  -> it * 60.0
        })
    }?.takeIf { it > 0L }
