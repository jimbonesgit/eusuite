package com.eumeter.app.ui.components.panel

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.dp
import com.eumeter.app.domain.model.Metric
import com.eumeter.app.domain.model.MetricEntry
import com.eumeter.app.domain.model.PanelWithMetrics

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun PanelCard(
    panelWithMetrics: PanelWithMetrics,
    onTapBoolean: (metricId: Long, current: Boolean?) -> Unit,
    onTapIncrement: (metricId: Long, current: Double?, increment: Double) -> Unit,
    onTapIncrementInt: (metricId: Long, current: Long?, increment: Long) -> Unit,
    onLogString: (metricId: Long, text: String) -> Unit,
    onLogChoice: (metricId: Long, selected: String) -> Unit,
    onSliderRelease: (metricId: Long, value: Double) -> Unit,
    onSliderReleaseInt: (metricId: Long, value: Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    val metrics = panelWithMetrics.metrics
    if (metrics.isEmpty()) return

    // Compound panel: HorizontalPager between metrics; single metric skips pager overhead
    if (metrics.size == 1) {
        SingleMetricPanel(
            metric      = metrics[0],
            latestEntry = panelWithMetrics.latestEntries[metrics[0].id],
            onTapBoolean    = onTapBoolean,
            onTapIncrement  = onTapIncrement,
            onTapIncrementInt = onTapIncrementInt,
            onLogString     = onLogString,
            onLogChoice     = onLogChoice,
            onSliderRelease = onSliderRelease,
            onSliderReleaseInt = onSliderReleaseInt,
            modifier        = modifier,
        )
    } else {
        val pagerState = rememberPagerState { metrics.size }
        Surface(
            shape         = MaterialTheme.shapes.medium,
            color         = MaterialTheme.colorScheme.surfaceVariant,
            modifier      = modifier,
        ) {
            HorizontalPager(
                state    = pagerState,
                modifier = Modifier.fillMaxSize(),
            ) { page ->
                val metric = metrics[page]
                SingleMetricPanel(
                    metric            = metric,
                    latestEntry       = panelWithMetrics.latestEntries[metric.id],
                    onTapBoolean      = onTapBoolean,
                    onTapIncrement    = onTapIncrement,
                    onTapIncrementInt = onTapIncrementInt,
                    onLogString       = onLogString,
                    onLogChoice       = onLogChoice,
                    onSliderRelease   = onSliderRelease,
                    onSliderReleaseInt = onSliderReleaseInt,
                )
            }
        }
    }
}

@Composable
private fun SingleMetricPanel(
    metric: Metric,
    latestEntry: MetricEntry?,
    onTapBoolean: (metricId: Long, current: Boolean?) -> Unit,
    onTapIncrement: (metricId: Long, current: Double?, increment: Double) -> Unit,
    onTapIncrementInt: (metricId: Long, current: Long?, increment: Long) -> Unit,
    onLogString: (metricId: Long, text: String) -> Unit,
    onLogChoice: (metricId: Long, selected: String) -> Unit,
    onSliderRelease: (metricId: Long, value: Double) -> Unit,
    onSliderReleaseInt: (metricId: Long, value: Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    when (metric.inputType) {
        Metric.InputType.BOOLEAN ->
            BooleanPanelContent(
                metric      = metric,
                latestEntry = latestEntry,
                onTap       = { onTapBoolean(metric.id, latestEntry?.valueBool) },
                modifier    = modifier,
            )

        Metric.InputType.NUMERIC ->
            NumericPanelContent(
                metric            = metric,
                latestEntry       = latestEntry,
                onTap             = { onTapIncrement(metric.id, latestEntry?.valueNumeric, 1.0) },
                onSliderRelease   = { value -> onSliderRelease(metric.id, value) },
                modifier          = modifier,
            )

        Metric.InputType.INTEGER ->
            IntegerPanelContent(
                metric             = metric,
                latestEntry        = latestEntry,
                onTap              = { onTapIncrementInt(metric.id, latestEntry?.valueInt, 1L) },
                onSliderReleaseInt = { value -> onSliderReleaseInt(metric.id, value) },
                modifier           = modifier,
            )

        Metric.InputType.STRING ->
            StringPanelContent(
                metric      = metric,
                latestEntry = latestEntry,
                onLogString = { text -> onLogString(metric.id, text) },
                modifier    = modifier,
            )

        Metric.InputType.MULTIPLE_CHOICE ->
            MultipleChoicePanelContent(
                metric      = metric,
                latestEntry = latestEntry,
                onLogChoice = { selected -> onLogChoice(metric.id, selected) },
                modifier    = modifier,
            )

        Metric.InputType.SURVEY ->
            SurveyPanelPlaceholder(metric = metric, modifier = modifier)
    }
}
