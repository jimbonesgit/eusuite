package com.eumeter.app.ui.components.panel

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.eumeter.app.domain.model.Metric

// Survey system is deferred. This placeholder is shown if a SURVEY-type panel is ever rendered.
@Composable
fun SurveyPanelPlaceholder(
    metric: Metric,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape  = MaterialTheme.shapes.medium,
        color  = MaterialTheme.colorScheme.surfaceVariant,
        modifier = modifier.fillMaxSize(),
    ) {
        Box(
            modifier         = Modifier.fillMaxSize().padding(12.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text  = metric.name,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
