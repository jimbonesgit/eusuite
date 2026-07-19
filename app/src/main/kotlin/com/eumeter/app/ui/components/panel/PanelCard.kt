package com.eumeter.app.ui.components.panel

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.ui.geometry.Offset
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.eumeter.app.domain.model.Metric
import com.eumeter.app.domain.model.MetricEntry
import com.eumeter.app.domain.model.PanelWithMetrics
import com.eumeter.app.ui.gesture.PanelGestureEvent
import com.eumeter.app.ui.gesture.panelGestures
import com.eumeter.app.ui.screens.home.HomeViewModel
import com.eumeter.app.ui.theme.AmberGlow
import com.eumeter.app.ui.theme.BoolFalseDefault
import com.eumeter.app.ui.util.completeColor
import com.eumeter.app.ui.util.contrastingContentColor
import com.eumeter.app.ui.util.incompleteColor
import com.eumeter.app.ui.util.label
import com.eumeter.app.ui.util.parseColorOrDefault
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
    onTimerStart: (metricId: Long, targetMs: Long?) -> Unit = { _, _ -> },
    onTimerStop: (metricId: Long) -> Unit = {},
    onTimerCancel: (metricId: Long) -> Unit = {},
    onCompoundTap: () -> Unit = {},
    onLongPress: () -> Unit = {},
    onManualEntry: (metricId: Long, isInteger: Boolean, unit: String, current: String) -> Unit = { _, _, _, _ -> },
    onOpenNote: (metricId: Long) -> Unit = {},
    onTakeSurvey: (surveyId: Long) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val metrics = panelWithMetrics.metrics

    // Spacer panel: no metrics, displayConfig marks it as a spacer.
    val isSpacerPanel = metrics.isEmpty() && runCatching {
        JSONObject(panelWithMetrics.panel.displayConfig).optBoolean("spacer", false)
    }.getOrDefault(false)
    if (isSpacerPanel) {
        SpacerPanelContent(
            displayConfig = panelWithMetrics.panel.displayConfig,
            onLongPress   = onLongPress,
            modifier      = modifier,
        )
        return
    }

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
            goalSatisfied  = panelWithMetrics.metricSatisfied[metrics[0].id],
            goalSaturation = panelWithMetrics.metricSaturation[metrics[0].id],
            activeThisPeriod = panelWithMetrics.metricActiveThisPeriod[metrics[0].id] ?: true,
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
            onTimerTap    = { onTimerTap(metrics[0].id) },
            onTimerStart  = { targetMs -> onTimerStart(metrics[0].id, targetMs) },
            onTimerStop   = { onTimerStop(metrics[0].id) },
            onTimerCancel = { onTimerCancel(metrics[0].id) },
            onOpenNote    = onOpenNote,
            onTakeSurvey  = onTakeSurvey,
            modifier      = modifier,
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
                onTimerTap    = onTimerTap,
                onTimerStart  = onTimerStart,
                onTimerStop   = onTimerStop,
                onTimerCancel = onTimerCancel,
                onCompoundTap = onCompoundTap,
                onOpenNote    = onOpenNote,
                onTakeSurvey  = onTakeSurvey,
                modifier                = modifier,
            )
    }
}

@OptIn(ExperimentalFoundationApi::class)
// Pages used by CompoundSlidingPanel: optional front page, direct metrics, child panels.
private sealed class PanelPage {
    object FrontFace : PanelPage()
    data class MetricPage(val metric: Metric) : PanelPage()
    data class ChildPage(val child: PanelWithMetrics) : PanelPage()
}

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
    onTimerTap    : (metricId: Long) -> Unit,
    onTimerStart  : (metricId: Long, targetMs: Long?) -> Unit,
    onTimerStop   : (metricId: Long) -> Unit,
    onTimerCancel : (metricId: Long) -> Unit,
    onCompoundTap : () -> Unit,
    onOpenNote    : (metricId: Long) -> Unit = {},
    onTakeSurvey  : (surveyId: Long) -> Unit = {},
    modifier      : Modifier = Modifier,
) {
    val satisfiedColor = remember(displayConfig) {
        try { parseColorOrDefault(JSONObject(displayConfig).optString("colorHex", ""), AmberGlow) }
        catch (_: Exception) { AmberGlow }
    }
    val partialIllumination = remember(displayConfig) {
        try { JSONObject(displayConfig).optBoolean("partialIllumination", true) }
        catch (_: Exception) { true }
    }
    val bgColor by animateColorAsState(
        targetValue   = when {
            partialIllumination -> when {
                !panelWithMetrics.compoundSatisfied          -> BoolFalseDefault
                panelWithMetrics.compoundActiveThisPeriod    -> satisfiedColor
                else -> lerp(BoolFalseDefault, satisfiedColor, 0.45f)
            }
            else -> when {
                panelWithMetrics.compoundActiveThisPeriod -> satisfiedColor
                else                                      -> BoolFalseDefault
            }
        },
        animationSpec = tween(300),
        label         = "compound_bg",
    )
    val showFrontPage = remember(displayConfig) {
        try { JSONObject(displayConfig).optBoolean("showFrontPage", false) }
        catch (_: Exception) { false }
    }
    val pageItems: List<PanelPage> = remember(metrics, panelWithMetrics.childPanels, panelWithMetrics.metricPositions, showFrontPage) {
        buildList {
            if (showFrontPage) add(PanelPage.FrontFace)
            // Interleave metrics and child panels in unified position order so that
            // reordering in the folder popup is reflected when swiping through the panel.
            val combined = buildList {
                metrics.forEach { m ->
                    add((panelWithMetrics.metricPositions[m.id] ?: Int.MAX_VALUE) to PanelPage.MetricPage(m))
                }
                panelWithMetrics.childPanels.forEach { c ->
                    add(c.panel.positionInParent to PanelPage.ChildPage(c))
                }
            }
            combined.sortedBy { it.first }.forEach { add(it.second) }
        }
    }
    val totalItems = pageItems.size
    // Wrap-around carousel: large virtual count starting in the middle.
    val pagerState = rememberPagerState(initialPage = totalItems * 1000) { totalItems * 2000 }
    LaunchedEffect(totalItems) { pagerState.scrollToPage(totalItems * 1000) }
    Box(modifier = modifier) {
        Surface(
            shape    = MaterialTheme.shapes.medium,
            color    = bgColor,
            modifier = Modifier.fillMaxSize().panelGestures(key = panelWithMetrics.panel.id) { event ->
                // Compound sliding panel: only edit-mode is meaningful at the
                // outer surface. Horizontal drift is consumed by the inner
                // HorizontalPager, which the state machine sees as Cancel.
                if (event is PanelGestureEvent.EditMode) onLongPress()
            },
        ) {
            HorizontalPager(state = pagerState, modifier = Modifier.fillMaxSize()) { page ->
                when (val item = pageItems[page % totalItems]) {
                    is PanelPage.FrontFace -> {
                        CompoundFrontFace(
                            panelWithMetrics = panelWithMetrics,
                            displayConfig    = displayConfig,
                            onLongPress      = onLongPress,
                            onTap            = onCompoundTap,
                        )
                    }
                    is PanelPage.MetricPage -> {
                        SingleMetricPanel(
                            metric            = item.metric,
                            latestEntry       = panelWithMetrics.latestEntries[item.metric.id],
                            displayConfig     = displayConfig,
                            timerState        = timerStates[item.metric.id],
                            recentlyLogged    = item.metric.id in recentlyLoggedMetricIds,
                            periodTotal       = panelWithMetrics.periodTotals[item.metric.id],
                            periodCount       = panelWithMetrics.periodCounts[item.metric.id] ?: 0,
                            goalSatisfied     = panelWithMetrics.metricSatisfied[item.metric.id],
                            goalSaturation    = panelWithMetrics.metricSaturation[item.metric.id],
                            activeThisPeriod  = panelWithMetrics.metricActiveThisPeriod[item.metric.id] ?: true,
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
                            onTimerTap    = { onTimerTap(item.metric.id) },
                            onTimerStart  = { targetMs -> onTimerStart(item.metric.id, targetMs) },
                            onTimerStop   = { onTimerStop(item.metric.id) },
                            onTimerCancel = { onTimerCancel(item.metric.id) },
                            onOpenNote    = onOpenNote,
                            onTakeSurvey  = onTakeSurvey,
                        )
                    }
                    is PanelPage.ChildPage -> {
                        // Child panel page: shows the child's CompoundFrontFace.
                        // A 2dp top border signals it is nested within the outer panel.
                        Box(modifier = Modifier.fillMaxSize()) {
                            CompoundFrontFace(
                                panelWithMetrics = item.child,
                                displayConfig    = item.child.panel.displayConfig,
                                onLongPress      = onLongPress,
                                onTap            = onCompoundTap,
                            )
                            // Visual indicator: thin top border marks this as a child page
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(2.dp)
                                    .background(MaterialTheme.colorScheme.secondary.copy(alpha = 0.6f))
                                    .align(Alignment.TopStart),
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun CompoundFrontFace(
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
    val allIntegerMetrics = numericMetrics.isNotEmpty() && numericMetrics.all { it.inputType == Metric.InputType.INTEGER }
    val numericAggregate: Double? = if ((frontNumericMode == "sum" || frontNumericMode == "average") &&
        numericMetrics.isNotEmpty()) {
        val sum = if (frontNumericMode == "sum") {
            numericMetrics.sumOf { m ->
                panelWithMetrics.periodTotals[m.id] ?: 0.0
            }
        } else {
            // "average" mode: accumulate metrics contribute their period total;
            // non-accumulate metrics contribute their latest entry value.
            numericMetrics.sumOf { m ->
                val mAccum = try { JSONObject(m.config ?: "{}").optBoolean("accumulate", m.inputType == Metric.InputType.INTEGER) } catch (_: Exception) { m.inputType == Metric.InputType.INTEGER }
                if (mAccum) {
                    panelWithMetrics.periodTotals[m.id] ?: 0.0
                } else {
                    panelWithMetrics.latestEntries[m.id]?.valueNumeric
                        ?: panelWithMetrics.latestEntries[m.id]?.valueInt?.toDouble()
                        ?: 0.0
                }
            }
        }
        if (frontNumericMode == "average") sum / numericMetrics.size else sum
    } else null

    val satisfiedColor = remember(displayConfig) {
        try { parseColorOrDefault(JSONObject(displayConfig).optString("colorHex", ""), AmberGlow) }
        catch (_: Exception) { AmberGlow }
    }
    val partialIllumination = remember(displayConfig) {
        try { JSONObject(displayConfig).optBoolean("partialIllumination", true) }
        catch (_: Exception) { true }
    }
    val bgColor by animateColorAsState(
        targetValue   = when {
            partialIllumination -> when {
                !panelWithMetrics.compoundSatisfied          -> BoolFalseDefault
                panelWithMetrics.compoundActiveThisPeriod    -> satisfiedColor
                else -> lerp(BoolFalseDefault, satisfiedColor, 0.45f)
            }
            else -> when {
                panelWithMetrics.compoundActiveThisPeriod -> satisfiedColor
                else                                      -> BoolFalseDefault
            }
        },
        animationSpec = tween(300),
        label         = "compound_front_bg",
    )
    val contentColor = contrastingContentColor(bgColor)

    Surface(
        shape    = MaterialTheme.shapes.medium,
        color    = bgColor,
        modifier = modifier.fillMaxSize()
            .panelGestures(key = panelWithMetrics.panel.id to "front") { event ->
                when (event) {
                    is PanelGestureEvent.Tap      -> onTap()
                    is PanelGestureEvent.EditMode -> onLongPress()
                    else                          -> Unit
                }
            },
    ) {
        val scrollState = rememberScrollState()
        val noScrollPropagation = remember {
            object : NestedScrollConnection {
                override fun onPostScroll(
                    consumed: androidx.compose.ui.geometry.Offset,
                    available: androidx.compose.ui.geometry.Offset,
                    source: NestedScrollSource,
                ): androidx.compose.ui.geometry.Offset = available
            }
        }
        Box(Modifier.fillMaxSize().nestedScroll(noScrollPropagation)) {
            Column(
                modifier            = Modifier
                    .fillMaxWidth()
                    .verticalScroll(scrollState)
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                val panelName = try {
                    JSONObject(panelWithMetrics.panel.displayConfig).optString("panelName", "")
                } catch (_: Exception) { "" }
                if (panelName.isNotBlank()) {
                    Text(
                        text = panelName,
                        style = MaterialTheme.typography.bodySmall,
                        color = contentColor,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(bottom = 2.dp)
                    )
                }
                if (numericAggregate != null) {
                    val label = if (frontNumericMode == "average") "Avg" else "Sum"
                    Text(
                        text  = "$label: ${if (allIntegerMetrics) Math.round(numericAggregate).toString() else formatCompoundValue(numericAggregate)}",
                        style = MaterialTheme.typography.labelLarge,
                        color = contentColor,
                    )
                }
                metrics.forEach { metric ->
                    val entry    = panelWithMetrics.latestEntries[metric.id]
                    val isAccum  = try { JSONObject(metric.config ?: "{}").optBoolean("accumulate", metric.inputType == Metric.InputType.INTEGER) } catch (_: Exception) { metric.inputType == Metric.InputType.INTEGER }
                    val isBool    = metric.inputType == Metric.InputType.BOOLEAN
                    val boolEntry = if (isBool) entry?.valueBool else null
                    val valueStr: String? = if (isAccum) {
                        val total = panelWithMetrics.periodTotals[metric.id]
                        if (total != null) {
                            if (metric.inputType == Metric.InputType.INTEGER) Math.round(total).toString()
                            else formatCompoundValue(total)
                        } else null
                    } else {
                        compoundFrontValueStr(entry)
                    }
                    val showValue = try { JSONObject(metric.config ?: "{}").optBoolean("showValue", true) } catch (_: Exception) { true }
                    Row(
                        modifier              = Modifier.fillMaxWidth(),
                        verticalAlignment     = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text     = metric.label(),
                            style    = MaterialTheme.typography.labelSmall,
                            color    = contentColor.copy(alpha = 0.7f),
                            // Compound-panel rows must be equal height: exactly
                            // one line per metric/child panel, always. (Wrapping
                            // applies only to a metric's own full panel.)
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f).padding(end = 4.dp),
                        )
                        if (showValue) {
                            if (isBool && boolEntry != null) {
                                val metSatisfied = panelWithMetrics.metricSatisfied[metric.id]
                                val metActive    = panelWithMetrics.metricActiveThisPeriod[metric.id] ?: true
                                // Only override colour for the one new case: goal met but not active.
                                // Everything else uses the original alpha-based dot so nothing else changes.
                                val dotColor = if (metSatisfied == true && !metActive) {
                                    contentColor.copy(alpha = 0.55f)
                                } else {
                                    val dotAlpha = (panelWithMetrics.metricSaturation[metric.id]
                                        ?: if (boolEntry) 1f else 0.25f).coerceAtLeast(0.25f)
                                    contentColor.copy(alpha = dotAlpha)
                                }
                                Box(
                                    modifier = Modifier
                                        .size(7.dp)
                                        .clip(androidx.compose.foundation.shape.CircleShape)
                                        .background(dotColor),
                                )
                            } else if (!isBool && valueStr != null) {
                                Text(
                                    text     = valueStr,
                                    style    = MaterialTheme.typography.labelSmall,
                                    color    = contentColor,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
                // Child panel rows — each child expanded into its metrics,
                // grouped under the child panel name and visually indented with a left accent bar.
                panelWithMetrics.childPanels.forEach { childPwm ->
                    val childName = remember(childPwm.panel.displayConfig) {
                        try { JSONObject(childPwm.panel.displayConfig).optString("panelName", "") }
                        catch (_: Exception) { "" }
                    }.ifBlank { childPwm.metrics.firstOrNull()?.label() ?: "Panel" }
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 3.dp)
                            .drawBehind {
                                drawRect(
                                    color = contentColor.copy(alpha = 0.35f),
                                    size  = androidx.compose.ui.geometry.Size(3f, size.height),
                                )
                            }
                            .padding(start = 7.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        // Child panel name header
                        Text(
                            text     = childName,
                            style    = MaterialTheme.typography.labelSmall,
                            color    = contentColor.copy(alpha = 0.45f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        // Child metrics expanded inline
                        childPwm.metrics.forEach { childMetric ->
                            val childEntry   = childPwm.latestEntries[childMetric.id]
                            val childIsAccum = try { JSONObject(childMetric.config ?: "{}").optBoolean("accumulate", childMetric.inputType == Metric.InputType.INTEGER) } catch (_: Exception) { childMetric.inputType == Metric.InputType.INTEGER }
                            val childIsBool  = childMetric.inputType == Metric.InputType.BOOLEAN
                            val childBool    = if (childIsBool) childEntry?.valueBool else null
                            val childValue: String? = if (childIsAccum) {
                                val t = childPwm.periodTotals[childMetric.id]
                                if (t != null) {
                                    if (childMetric.inputType == Metric.InputType.INTEGER) Math.round(t).toString()
                                    else formatCompoundValue(t)
                                } else null
                            } else {
                                compoundFrontValueStr(childEntry)
                            }
                            val childShowValue = try { JSONObject(childMetric.config ?: "{}").optBoolean("showValue", true) } catch (_: Exception) { true }
                            Row(
                                modifier              = Modifier.fillMaxWidth(),
                                verticalAlignment     = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(
                                    text     = childMetric.label(),
                                    style    = MaterialTheme.typography.labelSmall,
                                    color    = contentColor.copy(alpha = 0.7f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f).padding(end = 4.dp),
                                )
                                if (childShowValue) {
                                    if (childIsBool && childBool != null) {
                                        val childMetSatisfied = childPwm.metricSatisfied[childMetric.id]
                                        val childMetActive    = childPwm.metricActiveThisPeriod[childMetric.id] ?: true
                                        val dotColor = if (childMetSatisfied == true && !childMetActive) {
                                            contentColor.copy(alpha = 0.55f)
                                        } else {
                                            val dotAlpha = (childPwm.metricSaturation[childMetric.id]
                                                ?: if (childBool) 1f else 0.25f).coerceAtLeast(0.25f)
                                            contentColor.copy(alpha = dotAlpha)
                                        }
                                        Box(
                                            modifier = Modifier
                                                .size(7.dp)
                                                .clip(androidx.compose.foundation.shape.CircleShape)
                                                .background(dotColor),
                                        )
                                    } else if (!childIsBool && childValue != null) {
                                            Text(
                                                text     = childValue,
                                                style    = MaterialTheme.typography.labelSmall,
                                                color    = contentColor,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                    }
                            }
                        }
                        // Grandchild panels — single summary row per panel
                        childPwm.childPanels.forEach { grandPwm ->
                            val grandName = remember(grandPwm.panel.displayConfig) {
                                try { JSONObject(grandPwm.panel.displayConfig).optString("panelName", "") }
                                catch (_: Exception) { "" }
                            }.ifBlank { grandPwm.metrics.firstOrNull()?.label() ?: "Panel" }
                            Row(
                                modifier              = Modifier.fillMaxWidth(),
                                verticalAlignment     = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(
                                    text     = grandName,
                                    style    = MaterialTheme.typography.labelSmall,
                                    color    = contentColor.copy(alpha = 0.45f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f).padding(end = 4.dp),
                                )
                                val grandSatisfiedColor = try {
                                    parseColorOrDefault(JSONObject(grandPwm.panel.displayConfig).optString("colorHex", ""), AmberGlow)
                                } catch (_: Exception) { AmberGlow }
                                val grandSat = grandPwm.compoundSaturation.coerceIn(0f, 1f)
                                val grandArcColor = when {
                                    grandPwm.compoundSatisfied && grandPwm.compoundActiveThisPeriod  -> grandSatisfiedColor
                                    grandPwm.compoundSatisfied && !grandPwm.compoundActiveThisPeriod -> lerp(contentColor.copy(alpha = 0.2f), grandSatisfiedColor, 0.45f)
                                    else                                                              -> grandSatisfiedColor
                                }
                                val grandArcSweep = when {
                                    grandPwm.compoundSatisfied -> 360f
                                    else                       -> 360f * grandSat
                                }
                                Canvas(modifier = Modifier.size(8.dp)) {
                                    val r = size.minDimension / 2f
                                    val c = Offset(r, r)
                                    drawCircle(color = contentColor.copy(alpha = 0.2f), radius = r, center = c)
                                    if (grandArcSweep > 0f) {
                                        drawArc(
                                            color      = grandArcColor,
                                            startAngle = -90f,
                                            sweepAngle = grandArcSweep,
                                            useCenter  = true,
                                            size       = size,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
            // Overflow fade — hints that more rows exist below
            if (scrollState.value < scrollState.maxValue) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth()
                        .height(36.dp)
                        .background(Brush.verticalGradient(listOf(Color.Transparent, bgColor))),
                )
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
    onTimerTap   : () -> Unit = {},
    onTimerStart : (Long?) -> Unit = {},
    onTimerStop  : () -> Unit = {},
    onTimerCancel: () -> Unit = {},
    goalSatisfied    : Boolean? = null,
    activeThisPeriod : Boolean = true,
    /** Rendered goal saturation [0,1] with DIM_FACTOR already applied. Non-null iff a goal is
     *  configured. Threaded down to each panel content composable for continuous colour lerp. */
    goalSaturation   : Float? = null,
    onOpenNote: (metricId: Long) -> Unit = {},
    onTakeSurvey: (surveyId: Long) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    BoxWithConstraints(modifier = modifier) {
    when (metric.inputType) {
        Metric.InputType.BOOLEAN ->
            BooleanPanelContent(
                metric           = metric,
                latestEntry      = latestEntry,
                displayConfig    = displayConfig,
                recentlyLogged   = recentlyLogged,
                goalSatisfied    = goalSatisfied,
                goalSaturation   = goalSaturation,
                activeThisPeriod = activeThisPeriod,
                onTap            = { value -> onTapBoolean(metric.id, value) },
                onLongPress      = onLongPress,
                modifier         = modifier,
            )

        Metric.InputType.NUMERIC -> {
            val isTimerEntry = remember(metric.config) {
                try { org.json.JSONObject(metric.config ?: "{}").optString("entryMethod", "") == "timer" }
                catch (_: Exception) { false }
            }
            if (isTimerEntry)
                TimerPanelContent(
                    metric        = metric,
                    timerState    = timerState,
                    recentlyLogged = recentlyLogged,
                    latestEntry   = latestEntry,
                    onTimerTap    = onTimerTap,
                    onTimerStart  = onTimerStart,
                    onTimerStop   = onTimerStop,
                    onTimerCancel = onTimerCancel,
                    onLongPress   = onLongPress,
                    onManualEntry = {
                        val current = timerState?.let { "${it.elapsedMs / 1000}" } ?: ""
                        onManualEntry(metric.id, false, "s", current)
                    },
                    modifier      = modifier,
                )
            else
                NumericPanelContent(
                    metric           = metric,
                    latestEntry      = latestEntry,
                    timerState       = timerState,
                    displayConfig    = displayConfig,
                    recentlyLogged   = recentlyLogged,
                    periodTotal      = periodTotal,
                    goalSatisfied    = goalSatisfied,
                    goalSaturation   = goalSaturation,
                    activeThisPeriod = activeThisPeriod,
                    onTap            = { onTapIncrement(metric.id, latestEntry?.valueNumeric, configTapIncrementNumeric(metric.config)) },
                    onSliderRelease  = { value -> onSliderRelease(metric.id, value) },
                    onSliderActivate = { value, min, max -> onSliderActivate(metric.id, value, min, max, false, metric.unit ?: "") },
                    onLongPress      = onLongPress,
                    onManualEntry    = { onManualEntry(metric.id, false, metric.unit ?: "", latestEntry?.valueNumeric?.let { "%.4g".format(it) } ?: "") },
                    onTimerTap    = onTimerTap,
                    onTimerStop   = onTimerStop,
                    onTimerCancel = onTimerCancel,
                    modifier      = modifier,
                )
        }

        Metric.InputType.INTEGER -> {
            val isTimerEntry = remember(metric.config) {
                try { org.json.JSONObject(metric.config ?: "{}").optString("entryMethod", "") == "timer" }
                catch (_: Exception) { false }
            }
            if (isTimerEntry)
                TimerPanelContent(
                    metric        = metric,
                    timerState    = timerState,
                    recentlyLogged = recentlyLogged,
                    latestEntry   = latestEntry,
                    onTimerTap    = onTimerTap,
                    onTimerStart  = onTimerStart,
                    onTimerStop   = onTimerStop,
                    onTimerCancel = onTimerCancel,
                    onLongPress   = onLongPress,
                    onManualEntry = {
                        val current = timerState?.let { "${it.elapsedMs / 1000}" } ?: ""
                        onManualEntry(metric.id, true, "s", current)
                    },
                    modifier      = modifier,
                )
            else
                IntegerPanelContent(
                    metric             = metric,
                    latestEntry        = latestEntry,
                    timerState         = timerState,
                    displayConfig      = displayConfig,
                    recentlyLogged     = recentlyLogged,
                    periodTotal        = periodTotal,
                    goalSatisfied      = goalSatisfied,
                    goalSaturation     = goalSaturation,
                    activeThisPeriod   = activeThisPeriod,
                    onTap              = { onTapIncrementInt(metric.id, latestEntry?.valueInt, configTapIncrementInt(metric.config)) },
                    onSliderReleaseInt = { value -> onSliderReleaseInt(metric.id, value) },
                    onSliderActivate   = { value, min, max -> onSliderActivate(metric.id, value, min, max, true, metric.unit ?: "") },
                    onLongPress        = onLongPress,
                    onManualEntry      = { onManualEntry(metric.id, true, metric.unit ?: "", latestEntry?.valueInt?.toString() ?: "") },
                    onTimerTap    = onTimerTap,
                    onTimerStop   = onTimerStop,
                    onTimerCancel = onTimerCancel,
                    modifier      = modifier,
                )
        }

        Metric.InputType.STRING ->
            StringPanelContent(
                metric         = metric,
                latestEntry    = latestEntry,
                displayConfig  = displayConfig,
                recentlyLogged = recentlyLogged,
                periodCount    = periodCount,
                goalSaturation = goalSaturation,
                activeThisPeriod = activeThisPeriod,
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
                goalSaturation = goalSaturation,
                activeThisPeriod = activeThisPeriod,
                onLogChoice    = { selected -> onLogChoice(metric.id, selected) },
                onLongPress    = onLongPress,
                modifier       = modifier,
            )

        Metric.InputType.SURVEY ->
            SurveyPanelContent(
                metric           = metric,
                recentlyLogged   = recentlyLogged,
                goalSaturation   = goalSaturation,
                activeThisPeriod = activeThisPeriod,
                onOpenSurvey     = { metric.surveyId?.let(onTakeSurvey) },
                onLongPress      = onLongPress,
                modifier         = modifier,
            )

        Metric.InputType.SPACER -> {}

        Metric.InputType.NOTE ->
            NotePanelContent(
                metric      = metric,
                latestEntry = latestEntry,
                onOpenNote  = { onOpenNote(metric.id) },
                onLongPress = onLongPress,
                modifier    = modifier,
            )
    }
    }
}

private fun formatCompoundValue(v: Double): String =
    if (v == v.toLong().toDouble()) v.toLong().toString() else "%.1f".format(v)

private fun compoundFrontValueStr(entry: MetricEntry?): String? = when {
    entry?.valueNumeric != null -> formatCompoundValue(entry.valueNumeric)
    entry?.valueInt     != null -> "${entry.valueInt}"
    entry?.valueBool    != null -> null  // booleans rendered as dot, not text
    entry?.valueText    != null -> entry.valueText.take(14)
    else                        -> null  // no entry — show nothing
}

private fun configTapIncrementNumeric(config: String?): Double =
    try { org.json.JSONObject(config ?: "{}").optDouble("tapIncrement", 1.0) }
    catch (_: Exception) { 1.0 }

private fun configTapIncrementInt(config: String?): Long =
    try { org.json.JSONObject(config ?: "{}").optDouble("tapIncrement", 1.0).toLong().coerceAtLeast(1L) }
    catch (_: Exception) { 1L }

