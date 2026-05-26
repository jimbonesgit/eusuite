package com.eumeter.app.ui.screens.manage

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.AddHome
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.eumeter.app.domain.model.Metric
import kotlinx.coroutines.launch

@Composable
fun ManageScreen(
    onBack: () -> Unit,
    onCreateMetric: () -> Unit,
    onEditMetric: (Long) -> Unit,
    viewModel: ManageViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val metricIdsWithPanels by viewModel.metricIdsWithPanels.collectAsStateWithLifecycle()
    var selectedTab by remember { mutableStateOf(0) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back")
            }
            Text(
                text     = "Manage Metrics",
                style    = MaterialTheme.typography.titleLarge,
                modifier = Modifier.weight(1f),
            )
            IconButton(onClick = onCreateMetric) {
                Icon(Icons.Outlined.Add, contentDescription = "Add metric")
            }
        }

        HorizontalDivider()

        val tabLabels = listOf("All", "Active", "Archived")
        TabRow(selectedTabIndex = selectedTab) {
            tabLabels.forEachIndexed { index, label ->
                Tab(
                    selected = selectedTab == index,
                    onClick  = { selectedTab = index },
                    text     = { Text(label) },
                )
            }
        }
        Spacer(Modifier.height(8.dp))

        when (val state = uiState) {
            is ManageUiState.Loading -> { /* brief — Room emits almost immediately */ }
            is ManageUiState.Error   -> Text(state.message, color = MaterialTheme.colorScheme.error)
            is ManageUiState.Success -> {
                val displayedMetrics = when (selectedTab) {
                    1    -> state.metrics.filter { !it.isArchived }
                    2    -> state.metrics.filter { it.isArchived }
                    else -> state.metrics
                }
                if (displayedMetrics.isEmpty()) {
                    Box(
                        modifier         = Modifier.fillMaxWidth().height(200.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text      = "No metrics yet.\nTap + to create your first one.",
                            style     = MaterialTheme.typography.bodyMedium,
                            color     = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                        )
                    }
                } else {
                    LazyColumn(contentPadding = PaddingValues(bottom = 96.dp)) {
                        items(displayedMetrics, key = { it.id }) { metric ->
                            MetricListItem(
                                metric          = metric,
                                hasPanel        = metric.id in metricIdsWithPanels,
                                onEdit          = { onEditMetric(metric.id) },
                                onToggleArchive = { viewModel.toggleArchive(metric) },
                                onAddToHome     = { viewModel.addToHome(metric.id) },
                            )
                            HorizontalDivider()
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MetricListItem(
    metric: Metric,
    hasPanel: Boolean,
    onEdit: () -> Unit,
    onToggleArchive: () -> Unit,
    onAddToHome: () -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier          = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text  = metric.name,
                style = MaterialTheme.typography.titleMedium,
                color = if (metric.isArchived)
                    MaterialTheme.colorScheme.onSurfaceVariant
                else
                    MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text  = metric.inputType.displayName + (metric.unit?.let { " · $it" } ?: ""),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (!metric.isArchived && !hasPanel) {
            IconButton(onClick = onAddToHome) {
                Icon(
                    imageVector        = Icons.Outlined.AddHome,
                    contentDescription = "Add to home screen",
                    tint               = MaterialTheme.colorScheme.primary,
                )
            }
        }
        TextButton(onClick = onEdit) { Text("Edit") }
        TextButton(onClick = onToggleArchive) {
            Text(if (metric.isArchived) "Unarchive" else "Archive")
        }
    }
}

// Full metric edit screen — shares CreateMetricUiState shape with MetricDetailViewModel
@Composable
fun MetricDetailScreen(
    metricId: Long,
    onBack: () -> Unit,
    viewModel: MetricDetailViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    // ── Swipe-down-to-save ─────────────────────────────────────────────────────
    // Drag down anywhere on the scrolling form (while it's at its top) to
    // pull the screen down, and release past the threshold to save. On
    // release past threshold we animate the screen sliding the rest of the
    // way off-screen (matching the gesture direction) before calling save();
    // the existing savedSuccessfully LaunchedEffect then triggers onBack().
    val density = LocalDensity.current
    val dismissThresholdPx = with(density) { 80.dp.toPx() }
    var pulledDown by remember { mutableFloatStateOf(0f) }
    var containerHeightPx by remember { mutableFloatStateOf(0f) }
    var isDismissing by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(state.savedSuccessfully) {
        if (state.savedSuccessfully) onBack()
    }
    val nestedScrollConn = remember {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (isDismissing) return Offset.Zero
                if (source == NestedScrollSource.UserInput && available.y < 0f && pulledDown > 0f) {
                    val consume = kotlin.math.max(available.y, -pulledDown)
                    pulledDown += consume
                    return Offset(0f, consume)
                }
                return Offset.Zero
            }
            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (isDismissing) return Offset.Zero
                if (source == NestedScrollSource.UserInput && available.y > 0f) {
                    pulledDown += available.y
                    return Offset(0f, available.y)
                }
                return Offset.Zero
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .onSizeChanged { containerHeightPx = it.height.toFloat() }
            .graphicsLayer { translationY = pulledDown }
            .nestedScroll(nestedScrollConn)
            .pointerInput(Unit) {
                // Observer-only: detect when all pointers lift and decide
                // whether to animate-and-save (past threshold) or snap back.
                awaitPointerEventScope {
                    while (true) {
                        val ev = awaitPointerEvent(PointerEventPass.Final)
                        val allUp = ev.changes.all { !it.pressed }
                        if (allUp && pulledDown > 0f && !isDismissing) {
                            if (pulledDown > dismissThresholdPx) {
                                isDismissing = true
                                val from = pulledDown
                                val to   = if (containerHeightPx > 0f) containerHeightPx else from + 1200f
                                scope.launch {
                                    animate(
                                        initialValue = from,
                                        targetValue  = to,
                                        animationSpec = tween(durationMillis = 220),
                                    ) { v, _ -> pulledDown = v }
                                    viewModel.save()
                                }
                            } else {
                                val from = pulledDown
                                scope.launch {
                                    animate(
                                        initialValue = from,
                                        targetValue  = 0f,
                                        animationSpec = tween(durationMillis = 180),
                                    ) { v, _ -> pulledDown = v }
                                }
                            }
                        }
                    }
                }
            }
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
    ) {
        // Visual drag handle — swipe gesture is handled by the
        // NestedScrollConnection above; this is purely an affordance.
        Box(
            modifier         = Modifier
                .fillMaxWidth()
                .height(28.dp),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                modifier = Modifier
                    .width(40.dp)
                    .height(4.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)),
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back")
            }
            Text("Edit Metric", style = MaterialTheme.typography.titleLarge)
        }

        Spacer(Modifier.height(16.dp))

        OutlinedTextField(
            value         = state.name,
            onValueChange = { viewModel.update { copy(name = it) } },
            label         = { Text("Name") },
            singleLine    = true,
            modifier      = Modifier.fillMaxWidth(),
            isError       = state.error != null && state.name.isBlank(),
        )

        Spacer(Modifier.height(12.dp))

        // Type is read-only in edit mode (changing type would corrupt entries).
        // Disabled (greyed) so it's clearly intentional rather than looking
        // tappable but inert.
        OutlinedTextField(
            value         = state.inputType.displayName,
            onValueChange = {},
            readOnly      = true,
            enabled       = false,
            label         = { Text("Type") },
            supportingText = { Text("Type can't be changed after creation") },
            modifier      = Modifier.fillMaxWidth(),
        )

        Spacer(Modifier.height(12.dp))

        // Delegate type-specific fields to the same composable used by CreateMetricScreen
        // (unit lives inside that composable, scoped to numeric types only)
        MetricTypeFields(state = state, onUpdate = viewModel::update)

        state.error?.let { err ->
            Spacer(Modifier.height(8.dp))
            Text(err, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        }

        Spacer(Modifier.height(24.dp))

        FilledTonalButton(
            onClick  = viewModel::save,
            enabled  = !state.isSaving,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(if (state.isSaving) "Saving…" else "Save Changes")
        }
        Spacer(Modifier.height(96.dp))
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun <T> SegmentedSelector(
    label   : String?,
    options : List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit,
) {
    if (label != null) {
        Text(label, style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(4.dp))
    }
    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
        options.forEachIndexed { i, (value, text) ->
            SegmentedButton(
                selected = selected == value,
                onClick  = { onSelect(value) },
                shape    = SegmentedButtonDefaults.itemShape(index = i, count = options.size),
                label    = { Text(text) },
            )
        }
    }
    Spacer(Modifier.height(8.dp))
}

/**
 * Shared period/reset controls used by both NUMERIC and BOOLEAN (reset) metric types.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun PeriodResetFields(
    state   : CreateMetricUiState,
    onUpdate: (CreateMetricUiState.() -> CreateMetricUiState) -> Unit,
) {
    SegmentedSelector(
        label    = "Resets",
        options  = listOf("never" to "Never", "rolling" to "Rolling", "fixed" to "Fixed"),
        selected = state.periodMode,
        onSelect = { onUpdate { copy(periodMode = it) } },
    )
    if (state.periodMode == "rolling") {
        OutlinedTextField(
            value         = state.periodValue,
            onValueChange = { onUpdate { copy(periodValue = it) } },
            label         = { Text("Every") },
            singleLine    = true,
            modifier      = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(6.dp))
        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
            listOf("minutes" to "Min", "hours" to "Hours", "days" to "Days")
                .forEachIndexed { i, (v, lbl) ->
                    SegmentedButton(
                        selected = state.periodUnit == v,
                        onClick  = { onUpdate { copy(periodUnit = v) } },
                        shape    = SegmentedButtonDefaults.itemShape(index = i, count = 3),
                        label    = { Text(lbl) },
                    )
                }
        }
    } else if (state.periodMode == "fixed") {
        Spacer(Modifier.height(4.dp))
        SegmentedSelector(
            label    = "Frequency",
            options  = listOf("daily" to "Daily", "weekly" to "Weekly", "monthly" to "Monthly"),
            selected = state.fixedPeriodType,
            onSelect = { onUpdate { copy(fixedPeriodType = it) } },
        )
        OutlinedTextField(
            value         = state.fixedPeriodTime,
            onValueChange = { onUpdate { copy(fixedPeriodTime = it) } },
            label         = { Text("At time (HH:MM)") },
            singleLine    = true,
            modifier      = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(2.dp))
        Text(
            "New period starts at this time — e.g. 04:00 means 4am (start of morning, not end of night)",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (state.fixedPeriodType == "weekly") {
            Spacer(Modifier.height(4.dp))
            Text("Days", style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(4.dp))
            Row(
                horizontalArrangement = Arrangement.SpaceEvenly,
                modifier = Modifier.fillMaxWidth(),
            ) {
                listOf("MON" to "Mo", "TUE" to "Tu", "WED" to "We", "THU" to "Th",
                       "FRI" to "Fr", "SAT" to "Sa", "SUN" to "Su").forEach { (value, label) ->
                    FilterChip(
                        selected = value in state.fixedPeriodWeekdays,
                        onClick  = {
                            onUpdate {
                                val newDays = if (value in fixedPeriodWeekdays)
                                    (fixedPeriodWeekdays - value).ifEmpty { listOf(value) }
                                else
                                    fixedPeriodWeekdays + value
                                copy(fixedPeriodWeekdays = newDays)
                            }
                        },
                        label    = { Text(label) },
                    )
                }
            }
        }
        if (state.fixedPeriodType == "monthly") {
            Spacer(Modifier.height(4.dp))
            Text("Days", style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(4.dp))
            androidx.compose.foundation.layout.FlowRow(
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalArrangement   = Arrangement.spacedBy(4.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                (1..31).forEach { day ->
                    FilterChip(
                        selected = day in state.fixedPeriodDaysOfMonth,
                        onClick  = {
                            onUpdate {
                                val newDays = if (day in fixedPeriodDaysOfMonth)
                                    (fixedPeriodDaysOfMonth - day).ifEmpty { listOf(day) }
                                else
                                    fixedPeriodDaysOfMonth + day
                                copy(fixedPeriodDaysOfMonth = newDays)
                            }
                        },
                        label    = { Text(day.toString()) },
                    )
                }
            }
        }
    }
}

/**
 * Type-specific configuration fields shared between CreateMetricScreen and MetricDetailScreen.
 * Also includes the shared description / colour / editLockMode fields.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun MetricTypeFields(
    state   : CreateMetricUiState,
    onUpdate: (CreateMetricUiState.() -> CreateMetricUiState) -> Unit,
) {
    when (state.inputType) {
        Metric.InputType.NUMERIC, Metric.InputType.INTEGER -> {
            OutlinedTextField(
                value         = state.unit,
                onValueChange = { onUpdate { copy(unit = it) } },
                label         = { Text("Unit (optional, e.g. min, km)") },
                singleLine    = true,
                modifier      = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(8.dp))
            SegmentedSelector(
                label    = "Number mode",
                options  = listOf(false to "New entry", true to "Accumulate"),
                selected = state.accumulate,
                onSelect = { onUpdate { copy(accumulate = it) } },
            )
            Spacer(Modifier.height(8.dp))
            SegmentedSelector(
                label    = "Decimal values",
                options  = listOf(true to "Allow decimals", false to "Integers only"),
                selected = state.allowDecimals,
                onSelect = { onUpdate { copy(allowDecimals = it) } },
            )
            Spacer(Modifier.height(8.dp))
            // Entry method selector
            val entryMethodOptions = if (state.accumulate) listOf("tap" to "Tap increment", "slider" to "Slider", "free" to "Free entry") else listOf("slider" to "Slider", "free" to "Free entry")
            SegmentedSelector(
                label    = "Entry method",
                options  = entryMethodOptions,
                selected = state.entryMethod,
                onSelect = { onUpdate { copy(entryMethod = it) } },
            )
            Spacer(Modifier.height(4.dp))
            if (state.entryMethod == "tap" && state.accumulate) {
                OutlinedTextField(
                    value         = state.tapIncrement,
                    onValueChange = { onUpdate { copy(tapIncrement = it) } },
                    label         = { Text("Tap increment") },
                    singleLine    = true,
                    modifier      = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(8.dp))
            }
            if (state.entryMethod == "slider") {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value         = state.sliderMin,
                        onValueChange = { onUpdate { copy(sliderMin = it) } },
                        label         = { Text("Slider min") },
                        singleLine    = true,
                        modifier      = Modifier.weight(1f),
                    )
                    OutlinedTextField(
                        value         = state.sliderMax,
                        onValueChange = { onUpdate { copy(sliderMax = it) } },
                        label         = { Text("Slider max") },
                        singleLine    = true,
                        modifier      = Modifier.weight(1f),
                    )
                }
                Spacer(Modifier.height(8.dp))
                // Slider scale: linear (default) or log. Log requires min > 0
                // at runtime; the panel falls back to linear if min ≤ 0.
                SegmentedSelector(
                    label    = "Slider scale",
                    options  = listOf("linear" to "Linear", "log" to "Log"),
                    selected = state.sliderScale,
                    onSelect = { onUpdate { copy(sliderScale = it) } },
                )
                Spacer(Modifier.height(8.dp))
            }
            // Reset interval comes before the goal — matches the Boolean editor
            // ordering so the user sees "every <period>" framing before being
            // asked what counts as success within that period.
            PeriodResetFields(state = state, onUpdate = onUpdate)
            Spacer(Modifier.height(8.dp))
            SegmentedSelector(
                label    = "Goal",
                options  = listOf(
                    "none"      to "None",
                    "count"     to "Count",
                    "threshold" to "Threshold",
                    "record"    to "Record",
                ),
                selected = state.numericGoalType,
                onSelect = { onUpdate { copy(numericGoalType = it) } },
            )
            if (state.numericGoalType == "threshold") {
                SegmentedSelector(
                    label    = "Measure",
                    options  = listOf("latest" to "Latest entry", "total" to "Period total"),
                    selected = state.numericGoalSubtype,
                    onSelect = { onUpdate { copy(numericGoalSubtype = it) } },
                )
            }
            if (state.numericGoalType == "record") {
                SegmentedSelector(
                    label    = "Record",
                    options  = listOf("high" to "Highest", "low" to "Lowest"),
                    selected = state.numericGoalSubtype,
                    onSelect = { onUpdate { copy(numericGoalSubtype = it) } },
                )
            }
            if (state.numericGoalType in setOf("count", "threshold")) {
                Spacer(Modifier.height(4.dp))
                OutlinedTextField(
                    value         = state.goalValue,
                    onValueChange = { onUpdate { copy(goalValue = it) } },
                    label         = { Text(if (state.numericGoalType == "count") "Target entries" else "Target value") },
                    singleLine    = true,
                    modifier      = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(8.dp))
            }
            if (state.numericGoalType == "threshold") {
                SegmentedSelector(
                    label    = "Direction",
                    options  = listOf("over" to "Over", "under" to "Under"),
                    selected = state.goalDirection,
                    onSelect = { onUpdate { copy(goalDirection = it) } },
                )
            }
            Spacer(Modifier.height(8.dp))
            SegmentedSelector(
                label    = "Timer",
                options  = listOf("none" to "None", "stopwatch" to "Stopwatch", "countdown" to "Countdown"),
                selected = state.timerMode,
                onSelect = { onUpdate { copy(timerMode = it) } },
            )
            if (state.timerMode == "countdown") {
                Spacer(Modifier.height(4.dp))
                OutlinedTextField(
                    value         = state.countdownMinutes,
                    onValueChange = { onUpdate { copy(countdownMinutes = it) } },
                    label         = { Text("Countdown duration (minutes)") },
                    singleLine    = true,
                    modifier      = Modifier.fillMaxWidth(),
                )
            }
        }
        Metric.InputType.BOOLEAN -> {
            Spacer(Modifier.height(4.dp))
            SegmentedSelector(
                label    = "State mode",
                options  = listOf(
                    "timestamped"           to "Timestamp",
                    "daily-reset"           to "Reset",
                    "persist-until-changed" to "Until changed",
                ),
                selected = state.stateMode,
                onSelect = { newMode ->
                    onUpdate {
                        copy(
                            stateMode    = newMode,
                            // Split tap mode requires timestamped — flip back to toggle otherwise.
                            tapMode      = if (newMode != "timestamped" && tapMode == "split") "toggle" else tapMode,
                            // Count goal requires timestamped — clear it otherwise.
                            boolGoalType = if (newMode != "timestamped" && boolGoalType == "count") "" else boolGoalType,
                        )
                    }
                },
            )
            // Tap mode only matters in timestamped state mode — in reset / until-changed
            // there is a single current value, so only "toggle" is meaningful and the
            // control is hidden. Group all state-mode-specific options in a tonal
            // panel so it's visually clear they are consequences of the State mode
            // choice above.
            val stateModeLabel = when (state.stateMode) {
                "timestamped" -> "Timestamp"
                "daily-reset" -> "Reset"
                else          -> ""
            }
            if (state.stateMode == "timestamped" || state.stateMode == "daily-reset") {
                Spacer(Modifier.height(8.dp))
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
                            shape = RoundedCornerShape(8.dp),
                        )
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                ) {
                    Text(
                        text  = "Options for $stateModeLabel",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(6.dp))
                    if (state.stateMode == "timestamped") {
                        SegmentedSelector(
                            label    = "Tap mode",
                            options  = listOf("toggle" to "Toggle", "split" to "Split"),
                            selected = state.tapMode,
                            onSelect = { onUpdate { copy(tapMode = it) } },
                        )
                        // In timestamped+toggle there is no prior state to flip, so each
                        // tap must represent a fixed value. Let the user choose what.
                        if (state.tapMode == "toggle") {
                            Spacer(Modifier.height(4.dp))
                            SegmentedSelector(
                                label    = "Tap means",
                                options  = listOf("true" to "Yes", "false" to "No"),
                                selected = state.tapMeans.ifBlank { "true" },
                                onSelect = { onUpdate { copy(tapMeans = it) } },
                            )
                        }
                    }
                    if (state.stateMode == "daily-reset") {
                        PeriodResetFields(state = state, onUpdate = onUpdate)
                    }
                }
            }
            Spacer(Modifier.height(4.dp))
            SegmentedSelector(
                label    = "Goal",
                options  = buildList {
                    add("" to "None")
                    add("target" to "Target")
                    if (state.stateMode == "timestamped") add("count" to "Count")
                },
                selected = state.boolGoalType,
                onSelect = { newType ->
                    onUpdate {
                        copy(
                            boolGoalType  = newType,
                            boolGoalValue = if (newType == "target" && boolGoalValue.isBlank()) "true" else boolGoalValue,
                            boolGoalCount = if (newType == "count" && boolGoalCount.isBlank()) "1" else boolGoalCount,
                        )
                    }
                },
            )
            if (state.boolGoalType == "target") {
                SegmentedSelector(
                    label    = "Target value",
                    options  = listOf("true" to "Yes", "false" to "No"),
                    selected = state.boolGoalValue.ifBlank { "true" },
                    onSelect = { onUpdate { copy(boolGoalValue = it) } },
                )
            }
            if (state.boolGoalType == "count") {
                Spacer(Modifier.height(4.dp))
                OutlinedTextField(
                    value         = state.boolGoalCount,
                    onValueChange = { onUpdate { copy(boolGoalCount = it) } },
                    label         = { Text("Times per period") },
                    singleLine    = true,
                    modifier      = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(4.dp))
            }
        }
        Metric.InputType.MULTIPLE_CHOICE -> {
            Text("Options", style = MaterialTheme.typography.labelLarge)
            Spacer(Modifier.height(4.dp))
            var newOption by remember { mutableStateOf("") }
            androidx.compose.foundation.layout.FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                state.multipleChoiceOptions.forEachIndexed { index, option ->
                    androidx.compose.material3.AssistChip(
                        onClick = {},
                        label = {
                            Text(
                                text = option,
                                maxLines = 2,
                                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.widthIn(max = 160.dp)
                            )
                        },
                        trailingIcon = {
                            IconButton(onClick = {
                                onUpdate { copy(multipleChoiceOptions = multipleChoiceOptions.toMutableList().also { it.removeAt(index) }) }
                            }) {
                                Icon(Icons.Outlined.Close, contentDescription = "Remove option")
                            }
                        },
                        modifier = Modifier.padding(vertical = 2.dp)
                    )
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedTextField(
                    value         = newOption,
                    onValueChange = { newOption = it },
                    label         = { Text("Add option") },
                    singleLine    = true,
                    modifier      = Modifier.weight(1f),
                )
                FilledTonalButton(
                    onClick  = {
                        if (newOption.isNotBlank()) {
                            onUpdate { copy(multipleChoiceOptions = multipleChoiceOptions + newOption.trim()) }
                            newOption = ""
                        }
                    },
                    enabled = newOption.isNotBlank(),
                    modifier = Modifier.align(Alignment.CenterVertically),
                ) { Text("Add") }
            }
            Spacer(Modifier.height(8.dp))
            FilterChip(
                selected = state.allowFreeEntry,
                onClick  = { onUpdate { copy(allowFreeEntry = !allowFreeEntry) } },
                label    = { Text("Allow free-text entry") },
            )
            Spacer(Modifier.height(8.dp))
            // Reset interval before goal — matches Boolean editor ordering.
            PeriodResetFields(state = state, onUpdate = onUpdate)
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value         = state.satisfactionCount,
                onValueChange = { onUpdate { copy(satisfactionCount = it) } },
                label         = { Text("Goal: entries in period") },
                singleLine    = true,
                modifier      = Modifier.fillMaxWidth(),
            )
        }
        Metric.InputType.STRING -> {
            Spacer(Modifier.height(8.dp))
            // Reset interval before goal — matches Boolean editor ordering.
            PeriodResetFields(state = state, onUpdate = onUpdate)
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value         = state.satisfactionCount,
                onValueChange = { onUpdate { copy(satisfactionCount = it) } },
                label         = { Text("Goal: entries in period") },
                singleLine    = true,
                modifier      = Modifier.fillMaxWidth(),
            )
        }
        else -> {}
    }

    Spacer(Modifier.height(12.dp))

    // ── Shared fields for all types ─────────────────────────────────────────
    // Display name (collapsed by default; shown when user taps the button)
    var showDisplayName by remember { mutableStateOf(state.displayName.isNotBlank()) }
    if (!showDisplayName) {
        TextButton(onClick = { showDisplayName = true }) { Text("+ Home screen label (if different from name)") }
    } else {
        OutlinedTextField(
            value         = state.displayName,
            onValueChange = { onUpdate { copy(displayName = it) } },
            label         = { Text("Home screen label") },
            singleLine    = true,
            modifier      = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(8.dp))
    }

    // Description (collapsed by default)
    var showDescription by remember { mutableStateOf(state.description.isNotBlank()) }
    if (!showDescription) {
        TextButton(onClick = { showDescription = true }) { Text("+ Description") }
    } else {
        OutlinedTextField(
            value         = state.description,
            onValueChange = { onUpdate { copy(description = it) } },
            label         = { Text("Description") },
            singleLine    = false,
            maxLines      = 3,
            modifier      = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(8.dp))
    }

    // ── Complete colour (always visible — defaults to amber) ─────────────
    // See docs/design-system/COLOUR.md. This slot is the metric's "goal-met"
    // colour, applied to every panel renderer when the goal is satisfied (or
    // as the metric's identity colour for metrics without a goal).
    Text("Complete colour", style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant)
    ColourPickerRow(
        selectedHex = state.completeColorHex.ifBlank { null },
        onSelectHex = { hex -> onUpdate { copy(completeColorHex = hex ?: "") } },
    )
    Spacer(Modifier.height(8.dp))

    // ── Incomplete colour (opt-in — defaults to warm grey) ───────────────
    // Hidden behind a "+ add incomplete colour" button. Shown by panels when
    // there is a goal and it is not yet met.
    var showIncompleteColour by remember { mutableStateOf(state.incompleteColorHex.isNotBlank()) }
    if (!showIncompleteColour) {
        TextButton(onClick = { showIncompleteColour = true }) { Text("+ add custom incomplete colour") }
    } else {
        Row(
            verticalAlignment     = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier              = Modifier.fillMaxWidth(),
        ) {
            Text("Incomplete colour", style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            TextButton(onClick = { onUpdate { copy(incompleteColorHex = "") }; showIncompleteColour = false }) {
                Text("Remove")
            }
        }
        ColourPickerRow(
            selectedHex = state.incompleteColorHex.ifBlank { null },
            onSelectHex = { hex -> onUpdate { copy(incompleteColorHex = hex ?: "") } },
        )
        Spacer(Modifier.height(8.dp))
    }
    SegmentedSelector(
        label    = "Edit lock",
        options  = listOf(
            Metric.EditLockMode.GRACE_WINDOW    to "Grace window",
            Metric.EditLockMode.ALWAYS_EDITABLE to "Always editable",
        ),
        selected = state.editLockMode,
        onSelect = { onUpdate { copy(editLockMode = it) } },
    )
    if (state.editLockMode == Metric.EditLockMode.GRACE_WINDOW) {
        OutlinedTextField(
            value         = state.editGraceMinutes,
            onValueChange = { onUpdate { copy(editGraceMinutes = it) } },
            label         = { Text("Grace window (minutes)") },
            singleLine    = true,
            modifier      = Modifier.fillMaxWidth(),
        )
    }
}

// ── Colour picker helpers ─────────────────────────────────────────────────
// Preset list lives in ui/util/ColorUtils.kt (shared with PanelEditSheet).
private val METRIC_COLOUR_PRESETS: List<String?> = com.eumeter.app.ui.util.COLOUR_PRESETS

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ColourPickerRow(
    selectedHex: String?,
    onSelectHex: (String?) -> Unit,
) {
    androidx.compose.foundation.layout.Column(modifier = Modifier.fillMaxWidth()) {
        // ── Presets ────────────────────────────────────────────────────
        androidx.compose.foundation.layout.FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier              = Modifier.fillMaxWidth(),
        ) {
            METRIC_COLOUR_PRESETS.forEach { hex ->
                val isSelected = hex == selectedHex
                val bg = com.eumeter.app.ui.util.parseColorOrDefault(hex, MaterialTheme.colorScheme.surfaceVariant)
                Box(
                    modifier = Modifier
                        .padding(vertical = 4.dp)
                        .size(32.dp)
                        .clip(CircleShape)
                        .background(bg)
                        .border(
                            width = if (isSelected) 2.dp else 0.dp,
                            color = MaterialTheme.colorScheme.onSurface,
                            shape = CircleShape,
                        )
                        .clickable { onSelectHex(hex) },
                    contentAlignment = Alignment.Center,
                ) {
                    if (hex == null) Text("✕", style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (isSelected && hex != null) Icon(
                        Icons.Outlined.Check, contentDescription = null,
                        modifier = Modifier.size(16.dp), tint = Color.White)
                }
            }
        }

        // ── Custom zone (visually separated from presets) ──────────────
        Spacer(Modifier.height(12.dp))
        Text(
            text  = "Custom",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(4.dp))
        val isCustom = selectedHex != null && selectedHex !in METRIC_COLOUR_PRESETS
        com.eumeter.app.ui.components.colour.FavouriteColoursRow(
            selectedHex = selectedHex,
            presets     = METRIC_COLOUR_PRESETS,
            onSelectHex = { hex -> onSelectHex(hex) },
            alwaysShow  = true,
            paneLayout  = true,
            leadingContent = {
                com.eumeter.app.ui.components.pulse.internal.HueArcSwatch(
                    currentHex   = if (isCustom) selectedHex else null,
                    onCommit     = { hex -> onSelectHex(hex) },
                    onClear      = { onSelectHex(null) },
                    swatchSizeDp = 64.dp,
                )
            },
        )
    }
}
