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
import androidx.glance.appwidget.action.actionStartActivity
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
import com.eumeter.app.ui.toPanelEntry
import com.eumeter.app.ui.toPanelMetric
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
                // Not on any home panel (archived, or panel deleted) — still render it,
                // and from its own entries: with no tile to read it had no value at all,
                // so a counter at 12 showed "0", a yes showed "—", and it was drawn lit
                // whatever its goal or period said (2026-12-08).
                metric = runCatching { entry.metricRepository().getMetricById(metricId) }.getOrNull()
                owner  = metric?.let { m -> runCatching { looseMetricAsTile(entry, m) }.getOrNull() }
            }
        }
        // NOTHING TO SHOW (its metric was deleted, or none was ever picked):
        // a tap reopens the chooser for THIS widget, to point it elsewhere.
        val repick = if (metric != null) null else runCatching {
            val appWidgetId = androidx.glance.appwidget.GlanceAppWidgetManager(context).getAppWidgetId(id)
            android.content.Intent(context, MetricWidgetConfigActivity::class.java)
                .putExtra(android.appwidget.AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId)
                // One intent per widget, so two orphaned widgets never share one.
                .setData(android.net.Uri.parse("eumeter-widget://metric/$appWidgetId"))
                .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
        }.getOrNull()
        provideContent { MetricWidgetContent(owner, metric, repick, wasSet = metricId != null) }
    }

    companion object {
        val METRIC_ID_KEY = longPreferencesKey("metricId")
    }
}

class MetricWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = MetricWidget()
    override fun onReceive(context: android.content.Context, intent: android.content.Intent) {
        super.onReceive(context, intent)
        WidgetResetTick.armSoon(context)
    }
}

@androidx.compose.runtime.Composable
private fun MetricWidgetContent(owner: PanelWithMetrics?, metric: Metric?, repick: android.content.Intent?, wasSet: Boolean) {
    if (metric == null) {
        Box(
            modifier = GlanceModifier
                .fillMaxSize()
                .appWidgetBackground()
                .background(ColorProvider(BackgroundDeep))
                .cornerRadius(16.dp)
                .clickable(if (repick != null) actionStartActivity(repick) else actionStartActivity<MainActivity>()),
            contentAlignment = Alignment.Center,
        ) {
            // Plainly what happened, and both ways on: pick another here, or
            // remove the widget the launcher's way (a hold).
            Text(
                text  = (if (wasSet) "Its metric was deleted.\n" else "No metric chosen.\n") +
                    "Tap to pick another \u00b7 hold to remove",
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
        )
    }
}

/**
 * A METRIC THAT IS ON NO TILE, JUDGED AS A TILE OF ITS OWN WOULD BE, for the
 * one-metric widget: its own entries, read by the shared engine (ui-core
 * enrichPanels, the rules the tiles are drawn by: which entry counts now,
 * the period's total, the goal, lit or not), handed back in the shape the
 * widget's cell reads.
 */
internal suspend fun looseMetricAsTile(entry: WidgetEntryPoint, metric: Metric): PanelWithMetrics {
    val rows = entry.metricRepository().observeEntriesForMetric(metric.id).first()
    val byId = rows.associateBy { it.id }
    val tile = com.eumeter.ui.model.enrichPanels(
        listOf(com.eumeter.ui.model.PanelWithContent(
            com.eumeter.ui.model.PanelBox(-1, 0, 0), listOf(metric.toPanelMetric()), metricPositions = mapOf(metric.id to 0),
        )),
        rows.map { it.toPanelEntry() },
        publishChoices = false,
    ).first()
    return PanelWithMetrics(
        panel = com.eumeter.app.domain.model.Panel(id = -1, gridCol = 0, gridRow = 0),
        metrics = listOf(metric),
        // the row itself where the engine chose one; where it made the reset's value up, that value
        latestEntries = tile.latestEntries.mapValues { (_, e) ->
            e?.let { byId[it.id]?.takeIf { row -> row.timestamp == e.timestamp }
                ?: com.eumeter.app.domain.model.MetricEntry(metricId = metric.id, timestamp = e.timestamp, valueBool = e.valueBool) }
        },
        periodTotals = tile.periodTotals,
        periodCounts = tile.periodCounts,
        metricSatisfied = tile.metricSatisfied,
        compoundSatisfied = tile.compoundSatisfied,
        metricSaturation = tile.metricSaturation,
        compoundSaturation = tile.compoundSaturation,
        metricActiveThisPeriod = tile.metricActiveThisPeriod,
        compoundActiveThisPeriod = tile.compoundActiveThisPeriod,
        metricPositions = mapOf(metric.id to 0),
        metricDimState = tile.metricDimState,
        metricProgress = tile.metricProgress,
        metricFill = tile.metricFill,
    )
}
