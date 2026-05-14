package com.eumeter.app.ui.components.panel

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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.eumeter.app.domain.model.Metric
import com.eumeter.app.domain.model.MetricEntry

@Composable
fun StringPanelContent(
    metric: Metric,
    latestEntry: MetricEntry?,
    onLogString: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    var showInput by remember { mutableStateOf(false) }
    var inputText by remember { mutableStateOf("") }

    Surface(
        shape    = MaterialTheme.shapes.medium,
        color    = MaterialTheme.colorScheme.surfaceVariant,
        modifier = modifier.fillMaxSize(),
        onClick  = { showInput = true },
    ) {
        Box(
            modifier         = Modifier.fillMaxSize().padding(12.dp),
            contentAlignment = Alignment.BottomStart,
        ) {
            Column {
                Text(
                    text  = metric.name,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                val display = latestEntry?.valueText
                if (display != null) {
                    Text(
                        text  = display,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                    )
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
