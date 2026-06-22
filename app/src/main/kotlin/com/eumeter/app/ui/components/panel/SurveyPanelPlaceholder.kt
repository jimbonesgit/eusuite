package com.eumeter.app.ui.components.panel

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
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
import com.eumeter.app.ui.theme.BoolFalseDefault
import com.eumeter.app.ui.util.label

// Survey system is deferred. This placeholder is shown if a SURVEY-type panel is ever rendered.
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun SurveyPanelPlaceholder(
    metric: Metric,
    onLongPress: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    Surface(
        shape  = MaterialTheme.shapes.medium,
        // Universal incomplete-slot grey — see docs/design-system/COLOUR.md.
        color  = BoolFalseDefault,
        modifier = modifier.fillMaxSize().combinedClickable(onClick = {}, onLongClick = onLongPress),
    ) {
        Box(
            modifier         = Modifier.fillMaxSize().padding(12.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text  = metric.label(),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
