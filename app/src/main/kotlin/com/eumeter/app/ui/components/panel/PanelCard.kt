package com.eumeter.app.ui.components.panel

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.MaterialTheme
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
import com.eumeter.app.domain.model.PanelWithMetrics
import com.eumeter.app.ui.screens.home.HomeViewModel

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun PanelCard(
    panelWithMetrics: PanelWithMetrics,
    allMetrics: List<Metric>,
    timerStates: Map<Long, HomeViewModel.TimerState> = emptyMap(),
    recentlyLoggedMetricIds: Set<Long> = emptySet(),
    onTapBoolean: (metricId: Long, current: Boolean?) -> Unit,
    onTapIncrement: (metricId: Long, current: Double?, increment: Double) -> Unit,
    onTapIncrementInt: (metricId: Long, current: Long?, increment: Long) -> Unit,
    onLogString: (metricId: Long, text: String) -> Unit,
    onLogChoice: (metricId: Long, selected: String) -> Unit,
    onSliderRelease: (metricId: Long, value: Double) -> Unit,
    onSliderReleaseInt: (metricId: Long, value: Long) -> Unit,
    onSliderActivate: (metricId: Long, value: Float, min: Float, max: Float, isInteger: Boolean, unit: String) -> Unit,
    onSizeChange: (colSpan: Int, rowSpan: Int) -> Unit,
    onMetricsChange: (List<Long>) -> Unit,
    onDisplayConfigChange: (String) -> Unit,
    onDelete: () -> Unit,
    onTimerTap: (metricId: Long) -> Unit = {},
    onTimerStop: (metricId: Long) -> Unit = {},
    onLongPress: () -> Unit = {},
    onManualEntry: (metricId: Long, isInteger: Boolean, unit: String, current: String) -> Unit = { _, _, _, _ -> },
    modifier: Modifier = Modifier,
) {
    val metrics = panelWithMetrics.metrics
    if (metrics.isEmpty()) return

    var showEditSheet by remember { mutableStateOf(false) }

    if (showEditSheet) {
        PanelEditSheet(
            panelWithMetrics      = panelWithMetrics,
            allMetrics            = allMetrics,
            onDismiss             = { showEditSheet = false },
            onSizeChange          = onSizeChange,
            onMetricsChange       = onMetricsChange,
            onDisplayConfigChange = onDisplayConfigChange,
            onDelete              = onDelete,
        )
    }

    if (metrics.size == 1) {
        SingleMetricPanel(
            metric         = metrics[0],
            latestEntry    = panelWithMetrics.latestEntries[metrics[0].id],
            displayConfig  = panelWithMetrics.panel.displayConfig,
            timerState     = timerStates[metrics[0].id],
            recentlyLogged = metrics[0].id in recentlyLoggedMetricIds,
            periodTotal    = panelWithMetrics.periodTotals[metrics[0].id],
            periodCount    = panelWithMetrics.periodCounts[metrics[0].id] ?: 0,
            onTapBoolean      = onTapBoolean,
            onTapIncrement    = onTapIncrement,
            onTapIncrementInt = onTapIncrementInt,
            onLogString       = onLogString,
            onLogChoice       = onLogChoice,
            onSliderRelease    = onSliderRelease,
            onSliderReleaseInt = onSliderReleaseInt,
            onSliderActivate   = onSliderActivate,
            onLongPress        = onLongPress,
            onGearRelease      = { showEditSheet = true },
            onManualEntry      = onManualEntry,
            onTimerTap         = { onTimerTap(metrics[0].id) },
            onTimerStop        = { onTimerStop(metrics[0].id) },
            modifier           = modifier,
        )
    } else {
        val pagerState = rememberPagerState { metrics.size }
        Box(modifier = modifier) {
        Surface(
            shape    = MaterialTheme.shapes.medium,
            color    = MaterialTheme.colorScheme.surfaceVariant,
            modifier = Modifier.fillMaxSize().combinedClickable(onLongClick = onLongPress, onClick = {}),
        ) {
            HorizontalPager(state = pagerState, modifier = Modifier.fillMaxSize()) { page ->
                val metric = metrics[page]
                SingleMetricPanel(
                    metric            = metric,
                    latestEntry       = panelWithMetrics.latestEntries[metric.id],
                    displayConfig     = panelWithMetrics.panel.displayConfig,
                    timerState        = timerStates[metric.id],
                    recentlyLogged    = metric.id in recentlyLoggedMetricIds,
                    periodTotal       = panelWithMetrics.periodTotals[metric.id],
                    periodCount       = panelWithMetrics.periodCounts[metric.id] ?: 0,
                    onTapBoolean      = onTapBoolean,
                    onTapIncrement    = onTapIncrement,
                    onTapIncrementInt = onTapIncrementInt,
                    onLogString       = onLogString,
                    onLogChoice       = onLogChoice,
                    onSliderRelease    = onSliderRelease,
                    onSliderReleaseInt = onSliderReleaseInt,
                    onSliderActivate   = onSliderActivate,
                    onLongPress        = onLongPress,
                    onGearRelease      = { showEditSheet = true },
                    onManualEntry      = onManualEntry,
                    onTimerTap         = { onTimerTap(metric.id) },
                    onTimerStop        = { onTimerStop(metric.id) },
                )
            }
        }
        // Compound-satisfied star overlay
        if (panelWithMetrics.compoundSatisfied) {
            Text(
                text     = "★",
                style    = MaterialTheme.typography.labelSmall,
                color    = MaterialTheme.colorScheme.primary,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(6.dp),
            )
        }
        }
    }
}

@Composable
private fun SingleMetricPanel(
    metric: Metric,
    latestEntry: MetricEntry?,
    displayConfig: String,
    timerState: HomeViewModel.TimerState?,
    recentlyLogged: Boolean = false,
    periodTotal: Double? = null,
    periodCount: Int = 0,
    onTapBoolean: (metricId: Long, current: Boolean?) -> Unit,
    onTapIncrement: (metricId: Long, current: Double?, increment: Double) -> Unit,
    onTapIncrementInt: (metricId: Long, current: Long?, increment: Long) -> Unit,
    onLogString: (metricId: Long, text: String) -> Unit,
    onLogChoice: (metricId: Long, selected: String) -> Unit,
    onSliderRelease: (metricId: Long, value: Double) -> Unit,
    onSliderReleaseInt: (metricId: Long, value: Long) -> Unit,
    onSliderActivate: (metricId: Long, value: Float, min: Float, max: Float, isInteger: Boolean, unit: String) -> Unit,
    onLongPress: () -> Unit,
    onGearRelease: () -> Unit = {},
    onManualEntry: (metricId: Long, isInteger: Boolean, unit: String, current: String) -> Unit = { _, _, _, _ -> },
    onTimerTap: () -> Unit = {},
    onTimerStop: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    when (metric.inputType) {
        Metric.InputType.BOOLEAN ->
            BooleanPanelContent(
                metric         = metric,
                latestEntry    = latestEntry,
                displayConfig  = displayConfig,
                recentlyLogged = recentlyLogged,
                onTap          = { value -> onTapBoolean(metric.id, value) },
                onLongPress    = onLongPress,
                modifier       = modifier,
            )

        Metric.InputType.NUMERIC ->
            NumericPanelContent(
                metric           = metric,
                latestEntry      = latestEntry,
                timerState       = timerState,
                displayConfig    = displayConfig,
                recentlyLogged   = recentlyLogged,
                periodTotal      = periodTotal,
                onTap            = { onTapIncrement(metric.id, latestEntry?.valueNumeric, configTapIncrementNumeric(metric.config)) },
                onSliderRelease  = { value -> onSliderRelease(metric.id, value) },
                onSliderActivate = { value, min, max -> onSliderActivate(metric.id, value, min, max, false, metric.unit ?: "") },
                onLongPress      = onLongPress,
                onGearRelease    = onGearRelease,
                onManualEntry    = { onManualEntry(metric.id, false, metric.unit ?: "", latestEntry?.valueNumeric?.let { "%.4g".format(it) } ?: "") },
                onTimerTap       = onTimerTap,
                onTimerStop      = onTimerStop,
                modifier         = modifier,
            )

        Metric.InputType.INTEGER ->
            IntegerPanelContent(
                metric             = metric,
                latestEntry        = latestEntry,
                timerState         = timerState,
                displayConfig      = displayConfig,
                recentlyLogged     = recentlyLogged,
                periodTotal        = periodTotal,
                onTap              = { onTapIncrementInt(metric.id, latestEntry?.valueInt, configTapIncrementInt(metric.config)) },
                onSliderReleaseInt = { value -> onSliderReleaseInt(metric.id, value) },
                onSliderActivate   = { value, min, max -> onSliderActivate(metric.id, value, min, max, true, metric.unit ?: "") },
                onLongPress        = onLongPress,
                onGearRelease      = onGearRelease,
                onManualEntry      = { onManualEntry(metric.id, true, metric.unit ?: "", latestEntry?.valueInt?.toString() ?: "") },
                onTimerTap         = onTimerTap,
                onTimerStop        = onTimerStop,
                modifier           = modifier,
            )

        Metric.InputType.STRING ->
            StringPanelContent(
                metric         = metric,
                latestEntry    = latestEntry,
                displayConfig  = displayConfig,
                recentlyLogged = recentlyLogged,
                periodCount    = periodCount,
                onLogString    = { text -> onLogString(metric.id, text) },
                onLongPress    = onLongPress,
                modifier       = modifier,
            )

        Metric.InputType.MULTIPLE_CHOICE ->
            MultipleChoicePanelContent(
                metric         = metric,
                latestEntry    = latestEntry,
                displayConfig  = displayConfig,
                recentlyLogged = recentlyLogged,
                periodCount    = periodCount,
                onLogChoice    = { selected -> onLogChoice(metric.id, selected) },
                onLongPress    = onLongPress,
                modifier       = modifier,
            )

        Metric.InputType.SURVEY ->
            SurveyPanelPlaceholder(metric = metric, onLongPress = onLongPress, modifier = modifier)
    }
}

private fun configTapIncrementNumeric(config: String?): Double =
    try { org.json.JSONObject(config ?: "{}").optDouble("tapIncrement", 1.0) }
    catch (_: Exception) { 1.0 }

private fun configTapIncrementInt(config: String?): Long =
    try { org.json.JSONObject(config ?: "{}").optDouble("tapIncrement", 1.0).toLong().coerceAtLeast(1L) }
    catch (_: Exception) { 1L }

