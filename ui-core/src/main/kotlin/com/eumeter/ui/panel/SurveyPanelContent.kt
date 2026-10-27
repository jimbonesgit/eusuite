package com.eumeter.ui.panel

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.eumeter.ui.gesture.LocalPointerDialect
import com.eumeter.ui.gesture.PanelGestureEvent
import com.eumeter.ui.gesture.PointerDialect
import com.eumeter.ui.gesture.panelGestures
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.lerp as colorLerp
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.eumeter.ui.model.PanelMetric
import com.eumeter.ui.util.completeColor
import com.eumeter.ui.util.contrastingContentColor
import com.eumeter.ui.util.incompleteColor
import com.eumeter.ui.util.label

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
    metric: PanelMetric,
    displayConfig: String = "{}",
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

    // MOUSE speaks the gesture machine, TOUCH keeps combinedClickable —
    // same split, same reason as StringPanelContent (the system double-click
    // timeout delays every single click on desktop).
    val mouseDialect = LocalPointerDialect.current == PointerDialect.Mouse
    var pressed by remember { mutableStateOf(false) }
    val clickModifier = if (mouseDialect) {
        Modifier.panelGestures(key = metric.id) { event ->
            pressed = event is PanelGestureEvent.Down
            when (event) {
                is PanelGestureEvent.Tap       -> onOpenSurvey()
                is PanelGestureEvent.DoubleTap -> onViewData()
                is PanelGestureEvent.EditMode  -> onLongPress()
                else                           -> Unit
            }
        }
    } else {
        Modifier.combinedClickable(onClick = onOpenSurvey, onDoubleClick = onViewData, onLongClick = onLongPress)
    }

    Surface(
        shape    = MaterialTheme.shapes.medium,
        color    = surfaceColor,
        modifier = modifier
            .fillMaxSize()
            .then(clickModifier),
    ) {
        if (pressed) {
            Box(Modifier.fillMaxSize().background(contentColor.copy(alpha = 0.12f)))
        }
        Column(
            modifier            = Modifier.fillMaxSize().padding(10.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            PanelName(
                text      = metric.label(),
                style     = MaterialTheme.typography.bodySmall,
                displayConfig = displayConfig,
                color     = contentColor,
                textAlign = TextAlign.Center,
                maxLines  = 2,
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
