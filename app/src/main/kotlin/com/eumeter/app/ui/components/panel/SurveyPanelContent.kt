package com.eumeter.app.ui.components.panel

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.ui.graphics.lerp as colorLerp
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.eumeter.app.domain.model.Metric
import com.eumeter.app.ui.util.completeColor
import com.eumeter.app.ui.util.contrastingContentColor
import com.eumeter.app.ui.util.incompleteColor
import com.eumeter.app.ui.util.label

/**
 * Survey launcher panel: tap to open the full-screen survey entry flow.
 *
 * Colour reflects the metric's binary "survey entered" companion entries — the
 * same goal-saturation / active-this-period model as other panel types, so
 * "at least N per period" goals and rolling expiry work here too.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun SurveyPanelContent(
    metric: Metric,
    recentlyLogged: Boolean = false,
    goalSaturation: Float? = null,
    activeThisPeriod: Boolean = true,
    onOpenSurvey: () -> Unit,
    onLongPress: () -> Unit,
    onViewData : () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    // Per docs/design-system/COLOUR.md, matching StringPanelContent: continuous
    // lerp when a goal is configured; otherwise activity colour.
    val surfaceColor by animateColorAsState(
        targetValue   = when {
            recentlyLogged         -> metric.completeColor()
            goalSaturation != null -> colorLerp(metric.incompleteColor(), metric.completeColor(), goalSaturation)
            activeThisPeriod       -> metric.completeColor()
            else                   -> metric.incompleteColor()
        },
        animationSpec = tween(if (recentlyLogged) 0 else 2500),
        label         = "survey_panel_colour",
    )
    val contentColor = contrastingContentColor(surfaceColor)

    Surface(
        shape    = MaterialTheme.shapes.medium,
        color    = surfaceColor,
        modifier = modifier
            .fillMaxSize()
            .combinedClickable(onClick = onOpenSurvey, onDoubleClick = onViewData, onLongClick = onLongPress),
    ) {
        Column(
            modifier            = Modifier.fillMaxSize().padding(10.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text      = metric.label(),
                style     = MaterialTheme.typography.bodySmall,
                color     = contentColor,
                textAlign = TextAlign.Center,
                maxLines  = 2,
                overflow  = TextOverflow.Ellipsis,
            )
            Text(
                text      = "survey",
                style     = MaterialTheme.typography.labelSmall,
                color     = contentColor.copy(alpha = 0.6f),
                textAlign = TextAlign.Center,
                maxLines  = 1,
            )
        }
    }
}
