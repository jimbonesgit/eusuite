package com.eumeter.app.widget

import android.content.Context
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.appWidgetBackground
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.state.getAppWidgetState
import androidx.glance.action.actionStartActivity
import androidx.glance.action.clickable
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.fillMaxSize
import androidx.glance.state.PreferencesGlanceStateDefinition
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import com.eumeter.app.MainActivity
import com.eumeter.app.domain.model.Metric
import com.eumeter.app.domain.model.PanelWithMetrics
import com.eumeter.ui.theme.BackgroundDeep
import com.eumeter.ui.theme.OnSurfaceWarm
import kotlinx.coroutines.flow.first

/**
 * The second widget type: ONE metric as a single full-bleed cell — the
 * widget IS the panel tile, sized from 1×1 up. Chosen in
 * [MetricWidgetConfigActivity]; tap behaviour matches the panel widget
 * (toggle booleans, increment counters, open surveys, otherwise open the app).
 */
class MetricWidget : GlanceAppWidget() {

    override val stateDefinition = PreferencesGlanceStateDefinition
    override val sizeMode = SizeMode.Exact

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val prefs    = getAppWidgetState(context, PreferencesGlanceStateDefinition, id)
        val metricId = prefs[METRIC_ID_KEY]
        val entry    = widgetEntryPoint(context)

        var owner : PanelWithMetrics? = null
        var metric: Metric?           = null
        if (metricId != null) {
            // Find the metric's owning panel so goal colours match the app.
            val panels = runCatching { entry.observePanels()().first() }.getOrDefault(emptyList())
            val hit = panels.asSequence()
                .flatMap { flattenWidgetMetrics(it).asSequence() }
                .firstOrNull { it.second.id == metricId }
            if (hit != null) {
                owner  = hit.first
                metric = hit.second
            } else {
                // Not on any home panel (archived, or panel deleted) — still render it.
                metric = runCatching { entry.metricRepository().getMetricById(metricId) }.getOrNull()
            }
        }
        val live = WidgetLive.now(entry)
        provideContent { MetricWidgetContent(owner, metric, live) }
    }

    companion object {
        val METRIC_ID_KEY = longPreferencesKey("metricId")
    }
}

class MetricWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = MetricWidget()
}

@androidx.compose.runtime.Composable
private fun MetricWidgetContent(owner: PanelWithMetrics?, metric: Metric?, live: WidgetLive) {
    if (metric == null) {
        Box(
            modifier = GlanceModifier
                .fillMaxSize()
                .appWidgetBackground()
                .background(ColorProvider(BackgroundDeep))
                .cornerRadius(16.dp)
                .clickable(actionStartActivity<MainActivity>()),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text  = "Metric not found\nTap to open eumeter",
                style = TextStyle(color = ColorProvider(OnSurfaceWarm.copy(alpha = 0.7f)), fontSize = 11.sp),
            )
        }
        return
    }

    Box(GlanceModifier.fillMaxSize().appWidgetBackground().cornerRadius(16.dp)) {
        WidgetMetricCell(
            owner    = owner,
            metric   = metric,
            big      = true,
            modifier = GlanceModifier.fillMaxSize(),
            live     = live,
        )
    }
}
