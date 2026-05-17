package com.eumeter.app.ui.screens.home

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.eumeter.app.domain.model.Metric
import com.eumeter.app.domain.model.PanelWithMetrics
import com.eumeter.app.ui.components.grid.PanelGridItem
import com.eumeter.app.ui.components.grid.PanelGridLayout
import com.eumeter.app.ui.components.panel.PanelCard
import com.eumeter.app.ui.components.panel.SliderOverlay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import androidx.compose.foundation.layout.BoxWithConstraints
import com.eumeter.app.ui.components.grid.GRID_COLUMNS
import kotlin.math.roundToInt
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.TextButton
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.ui.Alignment
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FloatingActionButtonDefaults
import androidx.compose.ui.text.style.TextAlign

import com.eumeter.app.ui.components.panel.PanelEditOverlay
import com.eumeter.app.ui.components.panel.PanelEditSheet

@Composable
fun HomeScreen(
    onNavigateToManage: () -> Unit,
    onCreatePanel: () -> Unit,
    onNavigateToLog: () -> Unit,
    onNavigateToSettings: () -> Unit,
    viewModel: HomeViewModel = hiltViewModel(),
) {
    val uiState     by viewModel.uiState.collectAsStateWithLifecycle()
    val allMetrics  by viewModel.allMetrics.collectAsStateWithLifecycle()
    val sliderState by viewModel.sliderState.collectAsStateWithLifecycle()
    val timerStates   by viewModel.timerStates.collectAsStateWithLifecycle()
    val editModeActive         by viewModel.editModeActive.collectAsStateWithLifecycle()
    val recentlyLoggedMetricIds by viewModel.recentlyLoggedMetricIds.collectAsStateWithLifecycle()
    val manualEntryState by viewModel.manualEntryState.collectAsStateWithLifecycle()

    Box(modifier = Modifier.fillMaxSize()) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp),
    ) {
        Spacer(Modifier.height(16.dp))
        HomeHeader(
            onCreateClick = onCreatePanel,
            onNavigate    = { dest ->
                when (dest) {
                    "manage"   -> onNavigateToManage()
                    "log"      -> onNavigateToLog()
                    "settings" -> onNavigateToSettings()
                }
            },
        )
        Spacer(Modifier.height(24.dp))

        when (val state = uiState) {
            is HomeUiState.Loading -> { /* Empty — grid appears as data loads */ }

            is HomeUiState.Success -> {
                if (state.panels.isEmpty()) {
                    HomeEmptyState(onCreatePanel = onCreatePanel)
                } else {
                    HomePanelGrid(
                        panels                  = state.panels,
                        allMetrics              = allMetrics,
                        timerStates             = timerStates,
                        editModeActive          = editModeActive,
                        recentlyLoggedMetricIds = recentlyLoggedMetricIds,
                        viewModel               = viewModel,
                        onCreatePanel           = onCreatePanel,
                    )
                }
            }

            is HomeUiState.Error -> {
                Text(
                    text  = state.message,
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
    } // end Column

    // Full-screen slider overlay — shown when a numeric/integer panel activates the slider
    val activeSlider = sliderState
    if (activeSlider != null) {
        SliderOverlay(
            state    = activeSlider,
            onCommit = { viewModel.commitSlider() },
            onCancel = { viewModel.cancelSlider() },
            onChange = { value -> viewModel.updateSlider(value) },
        )
    }

    // Manual numeric entry dialog — opens when the edit icon is released during slider
    val activeManual = manualEntryState
    if (activeManual != null) {
        ManualEntryDialog(
            state    = activeManual,
            onCommit = { text -> viewModel.commitManualEntry(text) },
            onCancel = { viewModel.cancelManualEntry() },
        )
    }

        // Done button when edit mode is active
        AnimatedVisibility(
            visible = editModeActive,
            enter   = fadeIn(),
            exit    = fadeOut(),
            modifier = Modifier
                .align(Alignment.TopEnd)
                .statusBarsPadding()
                .padding(top = 8.dp, end = 16.dp),
        ) {
            ExtendedFloatingActionButton(
                text        = { Text("Done") },
                icon        = { Icon(Icons.Outlined.Check, contentDescription = null) },
                onClick     = { viewModel.exitEditMode() },
                elevation   = FloatingActionButtonDefaults.loweredElevation(),
                containerColor = MaterialTheme.colorScheme.primaryContainer,
                contentColor   = MaterialTheme.colorScheme.onPrimaryContainer,
            )
        }
    } // end blank-tap Box
}

@Composable
private fun HomeHeader(
    onCreateClick: () -> Unit,
    onNavigate: (String) -> Unit,
) {
    var menuExpanded by remember { mutableStateOf(false) }
    Row(
        modifier          = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text  = timeAwareGreeting(),
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onBackground,
            )
            Text(
                text  = todayDateString(),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        IconButton(onClick = onCreateClick) {
            Icon(
                imageVector        = Icons.Outlined.Add,
                contentDescription = "Add panel",
                tint               = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Box {
            IconButton(onClick = { menuExpanded = true }) {
                Icon(
                    imageVector        = Icons.Outlined.Settings,
                    contentDescription = "Menu",
                    tint               = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            DropdownMenu(
                expanded         = menuExpanded,
                onDismissRequest = { menuExpanded = false },
            ) {
                DropdownMenuItem(
                    text    = { Text("Manage metrics") },
                    onClick = { menuExpanded = false; onNavigate("manage") },
                )
                DropdownMenuItem(
                    text    = { Text("View log") },
                    onClick = { menuExpanded = false; onNavigate("log") },
                )
                DropdownMenuItem(
                    text    = { Text("Settings") },
                    onClick = { menuExpanded = false; onNavigate("settings") },
                )
            }
        }
    }
}

@Composable
private fun HomeEmptyState(onCreatePanel: () -> Unit) {
    Box(
        modifier          = Modifier
            .fillMaxWidth()
            .height(320.dp),
        contentAlignment  = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text      = "Welcome to eumeter",
                style     = MaterialTheme.typography.headlineMedium,
                color     = MaterialTheme.colorScheme.onBackground,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(12.dp))
            Text(
                text      = "Create your first panel to start tracking.\nOr use the Pulse button below to log how you feel.",
                style     = MaterialTheme.typography.bodyLarge,
                color     = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(24.dp))
            androidx.compose.material3.FilledTonalButton(onClick = onCreatePanel) {
                Text("Add a panel")
            }
        }
    }
}

@Composable
private fun HomePanelGrid(
    panels                  : List<PanelWithMetrics>,
    allMetrics              : List<Metric>,
    timerStates             : Map<Long, HomeViewModel.TimerState>,
    editModeActive          : Boolean,
    recentlyLoggedMetricIds : Set<Long>,
    viewModel               : HomeViewModel,
    onCreatePanel           : () -> Unit,
) {
    val density = androidx.compose.ui.platform.LocalDensity.current
    val gapDp   = 8.dp
    val gapPx   = with(density) { gapDp.toPx() }
    val totalGapPx  = gapPx * (GRID_COLUMNS - 1)
    val cellHeightPx = with(density) { 96.dp.toPx() }

    // Accumulators for drag (reposition) and resize, keyed by panelId
    val dragAccum      = remember { mutableMapOf<Long, androidx.compose.ui.geometry.Offset>() }
    val dragStartGrid  = remember { mutableMapOf<Long, Pair<Int, Int>>() }
    val resizeAccum    = remember { mutableMapOf<Long, androidx.compose.ui.geometry.Offset>() }

    // Which panel currently has its settings sheet open (null = none).
    var settingsForPanelId by remember { mutableStateOf<Long?>(null) }

    BoxWithConstraints {
        val cellWidthPx = (with(density) { maxWidth.toPx() } - totalGapPx) / GRID_COLUMNS

        val items = panels.map { pwm ->
            PanelGridItem(
                panel   = pwm.panel,
                content = {
                    PanelEditOverlay(
                        editMode    = editModeActive,
                        onRemove    = { viewModel.removePanel(pwm.panel.id) },
                        onOpenSettings = { settingsForPanelId = pwm.panel.id },
                        onDragStart = {
                            dragAccum[pwm.panel.id] = androidx.compose.ui.geometry.Offset.Zero
                            dragStartGrid[pwm.panel.id] = pwm.panel.gridCol to pwm.panel.gridRow
                        },
                        onDrag      = { delta ->
                            dragAccum[pwm.panel.id] =
                                (dragAccum[pwm.panel.id] ?: androidx.compose.ui.geometry.Offset.Zero) + delta
                        },
                        onDragEnd   = {
                            val acc = dragAccum.remove(pwm.panel.id) ?: return@PanelEditOverlay
                            val (startCol, startRow) = dragStartGrid.remove(pwm.panel.id)
                                ?: return@PanelEditOverlay
                            val dCols = (acc.x / cellWidthPx).roundToInt()
                            val dRows = (acc.y / cellHeightPx).roundToInt()
                            val newCol = (startCol + dCols).coerceIn(0, GRID_COLUMNS - pwm.panel.gridColSpan)
                            val newRow = (startRow + dRows).coerceAtLeast(0)
                            if (newCol != startCol || newRow != startRow) {
                                viewModel.updatePanelGrid(
                                    pwm.panel.id, newCol, newRow,
                                    pwm.panel.gridColSpan, pwm.panel.gridRowSpan,
                                )
                            }
                        },
                        onResizeDrag = { dx, dy ->
                            val prev = resizeAccum.getOrDefault(pwm.panel.id, androidx.compose.ui.geometry.Offset.Zero)
                            resizeAccum[pwm.panel.id] = prev + androidx.compose.ui.geometry.Offset(dx, dy)
                        },
                        onResizeEnd  = {
                            val acc = resizeAccum.remove(pwm.panel.id) ?: return@PanelEditOverlay
                            val dCols = (acc.x / cellWidthPx).roundToInt()
                            val dRows = (acc.y / cellHeightPx).roundToInt()
                            val newCols = (pwm.panel.gridColSpan + dCols).coerceIn(1, GRID_COLUMNS)
                            val newRows = (pwm.panel.gridRowSpan + dRows).coerceIn(1, 4)
                            if (newCols != pwm.panel.gridColSpan || newRows != pwm.panel.gridRowSpan) {
                                viewModel.updatePanelGrid(
                                    pwm.panel.id, pwm.panel.gridCol, pwm.panel.gridRow, newCols, newRows,
                                )
                            }
                        },
                    ) {
                    PanelCard(
                        panelWithMetrics        = pwm,
                        allMetrics              = allMetrics,
                        timerStates             = timerStates,
                        recentlyLoggedMetricIds = recentlyLoggedMetricIds,
                        onTapBoolean      = { metricId, explicitValue ->
                            val currentBool = pwm.latestEntries[metricId]?.valueBool
                            viewModel.tapBoolean(metricId, currentBool, explicitValue)
                        },
                        onTapIncrement    = { metricId, current, increment ->
                            viewModel.tapIncrementNumeric(metricId, current, increment)
                        },
                        onTapIncrementInt = { metricId, current, increment ->
                            viewModel.tapIncrement(metricId, current, increment)
                        },
                        onLogString       = { metricId, text ->
                            viewModel.logString(metricId, text)
                        },
                        onLogChoice       = { metricId, selected ->
                            viewModel.logMultipleChoice(metricId, selected)
                        },
                        onSliderRelease   = { metricId, value ->
                            viewModel.logNumericValue(metricId, value)
                            viewModel.dismissSlider()
                        },
                        onSliderReleaseInt = { metricId, value ->
                            viewModel.logIntValue(metricId, value)
                            viewModel.dismissSlider()
                        },
                        onSliderActivate  = { metricId, value, min, max, isInteger, unit ->
                            viewModel.activateSlider(metricId, value, min, max, isInteger, unit)
                        },
                        onSizeChange      = { colSpan, rowSpan ->
                            viewModel.updatePanelGrid(
                                pwm.panel.id, pwm.panel.gridCol, pwm.panel.gridRow, colSpan, rowSpan,
                            )
                        },
                        onMetricsChange   = { metricIds ->
                            viewModel.updatePanelMetrics(pwm.panel.id, metricIds)
                        },
                        onDisplayConfigChange = { config ->
                            viewModel.updatePanelDisplayConfig(pwm.panel.id, config)
                        },
                        onDelete = {
                            viewModel.removePanel(pwm.panel.id)
                        },
                        onTimerTap  = { metricId ->
                            val s       = timerStates[metricId]
                            val metric  = pwm.metrics.firstOrNull { it.id == metricId }
                            val cfg     = try { org.json.JSONObject(metric?.config ?: "{}") } catch (_: Exception) { org.json.JSONObject() }
                            val isCountdown = cfg.optBoolean("enableCountdown", false)
                            val targetMs = if (isCountdown) cfg.optInt("countdownMinutes", 5).toLong() * 60_000L else null
                            if (s?.isRunning == true) viewModel.pauseTimer(metricId)
                            else viewModel.startTimer(metricId, targetMs)
                        },
                        onTimerStop = { metricId ->
                            viewModel.stopAndLogTimer(metricId)
                        },
                        onLongPress = { viewModel.enterEditMode() },
                        onManualEntry = { metricId, isInteger, unit, current ->
                            viewModel.activateManualEntry(metricId, isInteger, unit, current)
                        },
                    )
                    } // end PanelEditOverlay content
                },
            )
        }
        // Settings sheet for the currently-targeted panel (modal — position-independent)
        val targetId = settingsForPanelId
        if (targetId != null) {
            val targetPwm = panels.firstOrNull { it.panel.id == targetId }
            if (targetPwm != null) {
                PanelEditSheet(
                    panelWithMetrics      = targetPwm,
                    allMetrics            = allMetrics,
                    onDismiss             = { settingsForPanelId = null },
                    onSizeChange          = { col, row ->
                        viewModel.updatePanelGrid(
                            targetPwm.panel.id,
                            targetPwm.panel.gridCol, targetPwm.panel.gridRow,
                            col, row,
                        )
                    },
                    onMetricsChange       = { ids -> viewModel.updatePanelMetrics(targetPwm.panel.id, ids) },
                    onDisplayConfigChange = { cfg -> viewModel.updatePanelDisplayConfig(targetPwm.panel.id, cfg) },
                    onDelete              = { viewModel.removePanel(targetPwm.panel.id) },
                )
            } else {
                // Panel disappeared (deleted) — close the sheet
                settingsForPanelId = null
            }
        }

        Column(modifier = Modifier.fillMaxWidth()) {
            PanelGridLayout(items = items)
            // Tappable blank area below the panel grid
            Box(
                modifier         = Modifier
                    .fillMaxWidth()
                    .height(160.dp)
                    .clickable { onCreatePanel() },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text  = "+ add a panel",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f),
                )
            }
        }
    }
}

// ── Manual numeric entry dialog ──────────────────────────────────────────────

@Composable
private fun ManualEntryDialog(
    state   : HomeViewModel.ManualEntryState,
    onCommit: (String) -> Unit,
    onCancel: () -> Unit,
) {
    var text by remember(state.metricId) { mutableStateOf(state.current) }
    AlertDialog(
        onDismissRequest = onCancel,
        title = {
            Text(
                text  = if (state.unit.isNotBlank()) "Enter value (${state.unit})" else "Enter value",
                style = MaterialTheme.typography.titleSmall,
            )
        },
        text = {
            OutlinedTextField(
                value         = text,
                onValueChange = { text = it },
                singleLine    = true,
                isError       = state.parseError,
                supportingText = if (state.parseError) {
                    { Text(if (state.isInteger) "Enter a whole number" else "Enter a number") }
                } else null,
                keyboardOptions = KeyboardOptions(
                    keyboardType = if (state.isInteger) KeyboardType.Number else KeyboardType.Decimal,
                    imeAction    = ImeAction.Done,
                ),
                keyboardActions = KeyboardActions(onDone = { onCommit(text) }),
            )
        },
        confirmButton = {
            TextButton(onClick = { onCommit(text) }) { Text("Save") }
        },
        dismissButton = {
            TextButton(onClick = onCancel) { Text("Cancel") }
        },
    )
}

private fun timeAwareGreeting(): String {
    val hour = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)
    return when {
        hour < 12 -> "Good morning"
        hour < 17 -> "Good afternoon"
        hour < 21 -> "Good evening"
        else      -> "Good night"
    }
}

private fun todayDateString(): String =
    SimpleDateFormat("EEEE, d MMMM", Locale.getDefault()).format(Date())
