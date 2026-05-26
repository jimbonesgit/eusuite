package com.eumeter.app.ui.components.panel

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.ui.geometry.Offset
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.eumeter.app.domain.model.Metric
import com.eumeter.app.domain.model.MetricEntry
import com.eumeter.app.domain.model.PanelWithMetrics
import com.eumeter.app.ui.gesture.PanelGestureEvent
import com.eumeter.app.ui.gesture.panelGestures
import com.eumeter.app.ui.screens.home.HomeViewModel
import com.eumeter.app.ui.theme.BoolFalseDefault
import org.json.JSONObject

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
    onTimerCancel: (metricId: Long) -> Unit = {},
    onTimerMenuDragReveal: (metricId: Long) -> Unit = {},
    onTimerMenuDragUpdate: (metricId: Long, Offset) -> Unit = { _, _ -> },
    onTimerMenuDragRelease: (metricId: Long, Offset) -> Unit = { _, _ -> },
    onTimerButtonPositioned: (metricId: Long, Offset) -> Unit = { _, _ -> },
    onCompoundTap: () -> Unit = {},
    onLongPress: () -> Unit = {},
    onManualEntry: (metricId: Long, isInteger: Boolean, unit: String, current: String) -> Unit = { _, _, _, _ -> },
    modifier: Modifier = Modifier,
) {
    val metrics = panelWithMetrics.metrics
    if (metrics.isEmpty()) return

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
            onManualEntry      = onManualEntry,
            onTimerTap              = { onTimerTap(metrics[0].id) },
            onTimerStop             = { onTimerStop(metrics[0].id) },
            onTimerCancel           = { onTimerCancel(metrics[0].id) },
            onTimerMenuDragReveal   = { onTimerMenuDragReveal(metrics[0].id) },
            onTimerMenuDragUpdate   = { pos -> onTimerMenuDragUpdate(metrics[0].id, pos) },
            onTimerMenuDragRelease  = { pos -> onTimerMenuDragRelease(metrics[0].id, pos) },
            onTimerButtonPositioned = { center -> onTimerButtonPositioned(metrics[0].id, center) },
            modifier                = modifier,
        )
    } else {
        val displayConfig  = panelWithMetrics.panel.displayConfig
        // Compound panels always use the swipe pager. If the front
        // summary page is enabled it acts as both a summary AND a
        // tap target that opens the folder grid (see CompoundFrontFace
        // onTap = onCompoundTap below).
        CompoundSlidingPanel(
                panelWithMetrics        = panelWithMetrics,
                metrics                 = metrics,
                displayConfig           = displayConfig,
                timerStates             = timerStates,
                recentlyLoggedMetricIds = recentlyLoggedMetricIds,
                onTapBoolean            = onTapBoolean,
                onTapIncrement          = onTapIncrement,
                onTapIncrementInt       = onTapIncrementInt,
                onLogString             = onLogString,
                onLogChoice             = onLogChoice,
                onSliderRelease         = onSliderRelease,
                onSliderReleaseInt      = onSliderReleaseInt,
                onSliderActivate        = onSliderActivate,
                onLongPress             = onLongPress,
                onManualEntry           = onManualEntry,
                onTimerTap              = onTimerTap,
                onTimerStop             = onTimerStop,
                onTimerCancel           = onTimerCancel,
                onTimerMenuDragReveal   = onTimerMenuDragReveal,
                onTimerMenuDragUpdate   = onTimerMenuDragUpdate,
                onTimerMenuDragRelease  = onTimerMenuDragRelease,
                onTimerButtonPositioned = onTimerButtonPositioned,
                onCompoundTap           = onCompoundTap,
                modifier                = modifier,
            )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun CompoundSlidingPanel(
    panelWithMetrics        : PanelWithMetrics,
    metrics                 : List<Metric>,
    displayConfig           : String,
    timerStates             : Map<Long, HomeViewModel.TimerState>,
    recentlyLoggedMetricIds : Set<Long>,
    onTapBoolean      : (metricId: Long, current: Boolean?) -> Unit,
    onTapIncrement    : (metricId: Long, current: Double?, increment: Double) -> Unit,
    onTapIncrementInt : (metricId: Long, current: Long?, increment: Long) -> Unit,
    onLogString       : (metricId: Long, text: String) -> Unit,
    onLogChoice       : (metricId: Long, selected: String) -> Unit,
    onSliderRelease   : (metricId: Long, value: Double) -> Unit,
    onSliderReleaseInt: (metricId: Long, value: Long) -> Unit,
    onSliderActivate  : (metricId: Long, value: Float, min: Float, max: Float, isInteger: Boolean, unit: String) -> Unit,
    onLongPress       : () -> Unit,
    onManualEntry     : (metricId: Long, isInteger: Boolean, unit: String, current: String) -> Unit,
    onTimerTap        : (metricId: Long) -> Unit,
    onTimerStop       : (metricId: Long) -> Unit,
    onTimerCancel     : (metricId: Long) -> Unit,
    onTimerMenuDragReveal   : (metricId: Long) -> Unit,
    onTimerMenuDragUpdate   : (metricId: Long, Offset) -> Unit,
    onTimerMenuDragRelease  : (metricId: Long, Offset) -> Unit,
    onTimerButtonPositioned : (metricId: Long, Offset) -> Unit,
    onCompoundTap     : () -> Unit,
    modifier          : Modifier = Modifier,
) {
    val showFrontPage = remember(displayConfig) {
        try { JSONObject(displayConfig).optBoolean("showFrontPage", false) }
        catch (_: Exception) { false }
    }
    // Pages: optional front page at virtual index 0, then each metric in order.
    val pageItems: List<Metric?> = remember(metrics, showFrontPage) {
        if (showFrontPage) listOf(null) + metrics else metrics
    }
    val totalItems = pageItems.size
    // Wrap-around carousel: large virtual count starting in the middle.
    val pagerState = rememberPagerState(initialPage = totalItems * 1000) { totalItems * 2000 }
    LaunchedEffect(totalItems) { pagerState.scrollToPage(totalItems * 1000) }
    Box(modifier = modifier) {
        Surface(
            shape    = MaterialTheme.shapes.medium,
            // Universal incomplete-slot grey (see docs/design-system/COLOUR.md)
            // so compound panels match the resting colour of single-metric panels.
            color    = BoolFalseDefault,
            modifier = Modifier.fillMaxSize().panelGestures(key = panelWithMetrics.panel.id) { event ->
                // Compound sliding panel: only edit-mode is meaningful at the
                // outer surface. Horizontal drift is consumed by the inner
                // HorizontalPager, which the state machine sees as Cancel.
                if (event is PanelGestureEvent.EditMode) onLongPress()
            },
        ) {
            HorizontalPager(state = pagerState, modifier = Modifier.fillMaxSize()) { page ->
                val item = pageItems[page % totalItems]
                if (item == null) {
                    CompoundFrontFace(
                        panelWithMetrics = panelWithMetrics,
                        displayConfig    = displayConfig,
                        onLongPress      = onLongPress,
                        onTap            = onCompoundTap,
                    )
                } else {
                    SingleMetricPanel(
                        metric            = item,
                        latestEntry       = panelWithMetrics.latestEntries[item.id],
                        displayConfig     = displayConfig,
                        timerState        = timerStates[item.id],
                        recentlyLogged    = item.id in recentlyLoggedMetricIds,
                        periodTotal       = panelWithMetrics.periodTotals[item.id],
                        periodCount       = panelWithMetrics.periodCounts[item.id] ?: 0,
                        onTapBoolean      = onTapBoolean,
                        onTapIncrement    = onTapIncrement,
                        onTapIncrementInt = onTapIncrementInt,
                        onLogString       = onLogString,
                        onLogChoice       = onLogChoice,
                        onSliderRelease    = onSliderRelease,
                        onSliderReleaseInt = onSliderReleaseInt,
                        onSliderActivate   = onSliderActivate,
                        onLongPress        = onLongPress,
                        onManualEntry      = onManualEntry,
                        onTimerTap              = { onTimerTap(item.id) },
                        onTimerStop             = { onTimerStop(item.id) },
                        onTimerCancel           = { onTimerCancel(item.id) },
                        onTimerMenuDragReveal   = { onTimerMenuDragReveal(item.id) },
                        onTimerMenuDragUpdate   = { pos -> onTimerMenuDragUpdate(item.id, pos) },
                        onTimerMenuDragRelease  = { pos -> onTimerMenuDragRelease(item.id, pos) },
                        onTimerButtonPositioned = { center -> onTimerButtonPositioned(item.id, center) },
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun CompoundFrontFace(
    panelWithMetrics: PanelWithMetrics,
    displayConfig   : String,
    onLongPress     : () -> Unit,
    onTap           : () -> Unit = {},
    modifier        : Modifier = Modifier,
) {
    val frontNumericMode = remember(displayConfig) {
        try { JSONObject(displayConfig).optString("frontNumericMode", "none") }
        catch (_: Exception) { "none" }
    }
    val metrics       = panelWithMetrics.metrics
    val satisfiedCount = panelWithMetrics.metricSatisfied.values.count { it }
    val total         = metrics.size

    val numericMetrics = metrics.filter {
        it.inputType == Metric.InputType.NUMERIC || it.inputType == Metric.InputType.INTEGER
    }
    val numericAggregate: Double? = if ((frontNumericMode == "sum" || frontNumericMode == "average") &&
        numericMetrics.isNotEmpty()) {
        val sum = if (frontNumericMode == "sum") {
            numericMetrics.sumOf { m ->
                panelWithMetrics.periodTotals[m.id] ?: 0.0
            }
        } else {
            numericMetrics.sumOf { m ->
                panelWithMetrics.latestEntries[m.id]?.valueNumeric
                    ?: panelWithMetrics.latestEntries[m.id]?.valueInt?.toDouble()
                    ?: 0.0
            }
        }
        if (frontNumericMode == "average") sum / numericMetrics.size else sum
    } else null

    val trackColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f)
    val fillColor  = MaterialTheme.colorScheme.primary

    Surface(
        shape    = MaterialTheme.shapes.medium,
        // Universal incomplete-slot grey — see docs/design-system/COLOUR.md.
        color    = BoolFalseDefault,
        modifier = modifier.fillMaxSize()
            .panelGestures(key = panelWithMetrics.panel.id to "front") { event ->
                when (event) {
                    is PanelGestureEvent.Tap      -> onTap()
                    is PanelGestureEvent.EditMode -> onLongPress()
                    else                          -> Unit
                }
            },
    ) {
        Box(Modifier.fillMaxSize()) {
            Column(
                modifier            = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                val panelName = try {
                    JSONObject(panelWithMetrics.panel.displayConfig).optString("panelName", "")
                } catch (_: Exception) { "" }
                if (panelName.isNotBlank()) {
                    Text(
                        text = panelName,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(bottom = 2.dp)
                    )
                }
                if (numericAggregate != null) {
                    val label = if (frontNumericMode == "average") "Avg" else "Sum"
                    Text(
                        text  = "$label: ${ "%.4g".format(numericAggregate) }",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                metrics.forEach { metric ->
                    val entry     = panelWithMetrics.latestEntries[metric.id]
                    val valueStr  = compoundFrontValueStr(entry)
                    val satisfied = panelWithMetrics.metricSatisfied[metric.id] ?: false
                    Row(
                        modifier             = Modifier.fillMaxWidth(),
                        verticalAlignment    = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text     = metric.name,
                            style    = MaterialTheme.typography.labelSmall,
                            color    = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f).padding(end = 4.dp),
                        )
                        Text(
                            text  = valueStr,
                            style = MaterialTheme.typography.bodySmall,
                            color = if (satisfied) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }
            }
            // Satisfaction progress bar at bottom
            if (total > 0) {
                val progress = if (panelWithMetrics.compoundSatisfied) 1f
                               else (satisfiedCount.toFloat() / total).coerceIn(0f, 1f)
                Canvas(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth()
                        .height(3.dp),
                ) {
                    drawRect(color = trackColor, size = size)
                    if (progress > 0f) {
                        drawRect(
                            color = fillColor,
                            size  = Size(size.width * progress, size.height),
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun SingleMetricPanel(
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
    onManualEntry: (metricId: Long, isInteger: Boolean, unit: String, current: String) -> Unit = { _, _, _, _ -> },
    onTimerTap: () -> Unit = {},
    onTimerStop: () -> Unit = {},
    onTimerCancel: () -> Unit = {},
    onTimerMenuDragReveal   : () -> Unit = {},
    onTimerMenuDragUpdate   : (Offset) -> Unit = {},
    onTimerMenuDragRelease  : (Offset) -> Unit = {},
    onTimerButtonPositioned : (Offset) -> Unit = {},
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
                onManualEntry    = { onManualEntry(metric.id, false, metric.unit ?: "", latestEntry?.valueNumeric?.let { "%.4g".format(it) } ?: "") },
                onTimerTap              = onTimerTap,
                onTimerStop             = onTimerStop,
                onTimerCancel           = onTimerCancel,
                onTimerMenuDragReveal   = onTimerMenuDragReveal,
                onTimerMenuDragUpdate   = onTimerMenuDragUpdate,
                onTimerMenuDragRelease  = onTimerMenuDragRelease,
                onTimerButtonPositioned = onTimerButtonPositioned,
                modifier                = modifier,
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
                onManualEntry      = { onManualEntry(metric.id, true, metric.unit ?: "", latestEntry?.valueInt?.toString() ?: "") },
                onTimerTap              = onTimerTap,
                onTimerStop             = onTimerStop,
                onTimerCancel           = onTimerCancel,
                onTimerMenuDragReveal   = onTimerMenuDragReveal,
                onTimerMenuDragUpdate   = onTimerMenuDragUpdate,
                onTimerMenuDragRelease  = onTimerMenuDragRelease,
                onTimerButtonPositioned = onTimerButtonPositioned,
                modifier                = modifier,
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

private fun compoundFrontValueStr(entry: MetricEntry?): String = when {
    entry?.valueNumeric != null -> "%.4g".format(entry.valueNumeric)
    entry?.valueInt     != null -> "${entry.valueInt}"
    entry?.valueBool    != null -> if (entry.valueBool == true) "yes" else "no"
    entry?.valueText    != null -> entry.valueText.take(14)
    else                        -> "—"
}

private fun configTapIncrementNumeric(config: String?): Double =
    try { org.json.JSONObject(config ?: "{}").optDouble("tapIncrement", 1.0) }
    catch (_: Exception) { 1.0 }

private fun configTapIncrementInt(config: String?): Long =
    try { org.json.JSONObject(config ?: "{}").optDouble("tapIncrement", 1.0).toLong().coerceAtLeast(1L) }
    catch (_: Exception) { 1L }

