package com.eumeter.app.ui.components.panel

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.eumeter.app.domain.model.Metric
import com.eumeter.app.domain.model.MetricEntry
import com.eumeter.app.ui.theme.BoolFalseDefault
import com.eumeter.app.ui.theme.BoolTrueDefault

@Composable
fun BooleanPanelContent(
    metric: Metric,
    latestEntry: MetricEntry?,
    onTap: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val isTrue = latestEntry?.valueBool == true
    val accentColor = metric.colorHex?.let { parseColor(it) } ?: BoolTrueDefault

    val backgroundColor by animateColorAsState(
        targetValue = if (isTrue) accentColor else BoolFalseDefault,
        animationSpec = tween(300),
        label = "bool_bg",
    )

    Surface(
        shape    = MaterialTheme.shapes.medium,
        color    = backgroundColor,
        modifier = modifier
            .fillMaxSize()
            .clickable(onClick = onTap),
    ) {
        Box(
            modifier         = Modifier.fillMaxSize().padding(12.dp),
            contentAlignment = Alignment.BottomStart,
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text  = metric.name,
                    style = MaterialTheme.typography.labelLarge,
                    color = Color.White.copy(alpha = 0.9f),
                )
                if (isTrue) {
                    Text(
                        text  = "✓",
                        style = MaterialTheme.typography.bodyMedium,
                        color = Color.White.copy(alpha = 0.7f),
                    )
                }
            }
        }
    }
}

private fun parseColor(hex: String): Color {
    return try {
        Color(android.graphics.Color.parseColor(if (hex.startsWith("#")) hex else "#$hex"))
    } catch (_: Exception) {
        BoolTrueDefault
    }
}
