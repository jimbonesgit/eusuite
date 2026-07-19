@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
package com.eumeter.app.ui.screens.home

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.eumeter.app.domain.model.Metric
import com.eumeter.app.domain.model.Panel
import com.eumeter.app.domain.model.PanelWithMetrics
import com.eumeter.app.ui.components.grid.PanelGridItem
import com.eumeter.app.ui.components.grid.PanelGridLayout
import com.eumeter.app.ui.components.panel.PanelCard
import com.eumeter.app.ui.components.panel.CompoundFrontFace
import com.eumeter.app.ui.components.panel.SingleMetricPanel
import com.eumeter.app.ui.components.panel.SliderOverlay
import java.util.Date
import androidx.compose.foundation.layout.BoxWithConstraints
import com.eumeter.app.ui.components.grid.GRID_COLUMNS
import kotlin.math.roundToInt
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.TextButton
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.focus.focusRequester
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.ui.Alignment
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FloatingActionButtonDefaults
import androidx.compose.ui.text.style.TextAlign

import androidx.compose.ui.zIndex
import androidx.compose.runtime.derivedStateOf
import androidx.compose.ui.unit.IntOffset
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.foundation.layout.imePadding
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.OpenInFull
import androidx.compose.material.icons.outlined.OpenInNew
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.widthIn
import com.eumeter.app.ui.components.panel.PanelEditSheet
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.material.icons.outlined.DragHandle
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.ArrowForwardIos
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import kotlin.math.abs
import com.eumeter.app.ui.util.label

@Composable
fun HomeScreen(
    onNavigateToManage: () -> Unit,
    onCreatePanel: () -> Unit,
    onCreateMetricInPanel: (panelId: Long) -> Unit,
    onNavigateToLog: () -> Unit,
    onNavigateToSettings: () -> Unit,
    onEditMetric: (Long) -> Unit,
    /** Jump to the Log screen pre-filtered to this metric's entries. */
    onViewMetricLog: (Long) -> Unit = {},
    onOpenNote: (Long) -> Unit = {},
    onTakeSurvey: (surveyId: Long) -> Unit = {},
    onNavigateToSurveys: () -> Unit = {},
    onNavigateToTags: () -> Unit = {},
    viewModel: HomeViewModel = hiltViewModel(),
) {
    val uiState     by viewModel.uiState.collectAsStateWithLifecycle()
    val allMetrics  by viewModel.allMetrics.collectAsStateWithLifecycle()
    val sliderState by viewModel.sliderState.collectAsStateWithLifecycle()
    val timerStates   by viewModel.timerStates.collectAsStateWithLifecycle()
    val editModeActive         by viewModel.editModeActive.collectAsStateWithLifecycle()
    val currentPage            by viewModel.currentPage.collectAsStateWithLifecycle()
    // Close app when back is pressed on the home screen (root destination).
    val activity = androidx.compose.ui.platform.LocalContext.current as? android.app.Activity
    val context  = androidx.compose.ui.platform.LocalContext.current

    // Play configured sound when a countdown finishes.
    LaunchedEffect(Unit) {
        viewModel.countdownFinished.collect { metricId ->
            val panels = (viewModel.uiState.value as? HomeUiState.Success)?.panels ?: return@collect
            val panel  = panels.firstOrNull { it.metrics.any { m -> m.id == metricId } } ?: return@collect
            val sound  = try { org.json.JSONObject(panel.panel.displayConfig).optString("timerSound", "none") }
                         catch (_: Exception) { "none" }
            com.eumeter.app.ui.util.playTimerSound(context, sound)
        }
    }

    // Hoisted so it survives the toggle between scrollable/non-scrollable modes.
    val scrollState = rememberScrollState()
    var compoundManageId by remember { mutableStateOf<Long?>(null) }
    var folderNavStack   by remember { mutableStateOf<List<Long>>(emptyList()) }
    // settingsPanelId drives the gear-icon PanelEditSheet. Lifted up here so the
    // sheet renders at the screen root (otherwise it nests inside HomePanelGrid
    // → verticalScroll Column and Box.fillMaxSize collapses to wrap-content).
    var settingsPanelId  by remember { mutableStateOf<Long?>(null) }
    val recentlyLoggedMetricIds by viewModel.recentlyLoggedMetricIds.collectAsStateWithLifecycle()
    val manualEntryState by viewModel.manualEntryState.collectAsStateWithLifecycle()

    // Back: close folder-access overlay, then compound manage, then exit edit-mode, then exit app.
    BackHandler(enabled = true) {
        when {
            folderNavStack.isNotEmpty() -> folderNavStack = folderNavStack.dropLast(1)
            compoundManageId != null -> compoundManageId = null
            editModeActive           -> viewModel.exitEditMode()
            else                     -> activity?.finish()
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
    // Pages get at least the full viewport height so horizontal page swipes
    // work anywhere on screen — including low, panel-free dead space.
    val pagerMinHeight = maxHeight
    Column(
        modifier = Modifier
            .statusBarsPadding()
            .navigationBarsPadding()
            // Scroll is always enabled. In edit mode the gesture surface inside HomePanelGrid
            // consumes all events that land on panels, so there is no conflict with drag/resize.
            // Dead-space drags (touching between panels) propagate unconsumed to this scroll,
            // letting the user reach panels below the fold.
            .let {
                if (editModeActive) it.fillMaxWidth().verticalScroll(scrollState)
                // No global clickable here — taps on panels must NEVER fire onCreatePanel.
                // Add-panel-on-empty-tap is handled inside HomePanelGrid via a hit-tested
                // pointerInput that only fires when the tap lands outside every panel,
                // plus the dedicated "+ add a panel" zone below the grid.
                else it.fillMaxSize().verticalScroll(scrollState)
            }
            .padding(horizontal = 16.dp),
    ) {
        HomeHeader(
            onCreateClick = onCreatePanel,
            onNavigate    = { dest ->
                when (dest) {
                    "manage"   -> onNavigateToManage()
                    "surveys"  -> onNavigateToSurveys()
                    "tags"     -> onNavigateToTags()
                    "log"      -> onNavigateToLog()
                    "settings" -> onNavigateToSettings()
                }
            },
        )
        Spacer(Modifier.height(24.dp))

        when (val state = uiState) {
            is HomeUiState.Loading -> { /* Empty — grid appears as data loads */ }

            is HomeUiState.Success -> {
                // ── Home pages: filter to the current page; keep currentPage valid
                // when a page empties out (its last panel moved/deleted).
                val pages = viewModel.pagesOf(state.panels)
                LaunchedEffect(pages, currentPage) {
                    if (currentPage !in pages) {
                        viewModel.setCurrentPage(
                            pages.minByOrNull { abs(it - currentPage) } ?: 0
                        )
                    }
                }
                // ── Real pager between home pages ─────────────────────────
                // Finger-tracked, velocity-flung, launcher-feel — replaces the
                // old release-threshold detector that snapped content with no
                // motion during the gesture. Frozen in edit mode: there, pages
                // change only via panel-drag edge dwells.
                val pagesLatest by rememberUpdatedState(pages)
                val pagerState = rememberPagerState(
                    initialPage = pages.indexOf(currentPage).coerceAtLeast(0),
                ) { pagesLatest.size }

                // Programmatic page changes (dots, edge-dwell flips,
                // emptied-page correction) animate the pager.
                LaunchedEffect(currentPage, pages) {
                    val idx = pages.indexOf(currentPage)
                    if (idx >= 0 && idx != pagerState.currentPage) {
                        // Programmatic flip (edge-dwell carry, dot tap, emptied
                        // page): also reset the shared vertical scroll — the new
                        // page may be shorter, and keeping the old offset showed
                        // a dark empty void ("frozen" mid-drag feel).
                        launch { scrollState.animateScrollTo(0) }
                        pagerState.animateScrollToPage(idx)
                    }
                }
                // User swipes settle → currentPage follows.
                LaunchedEffect(pagerState) {
                    snapshotFlow { pagerState.settledPage }.collect { idx ->
                        pagesLatest.getOrNull(idx)?.let { viewModel.setCurrentPage(it) }
                    }
                }

                if (pages.size > 1) {
                    PageIndicatorDots(
                        pages       = pages,
                        // Driven by the pager, not settled state, so the dots
                        // hand over mid-swipe like a launcher's.
                        currentPage = pages.getOrNull(pagerState.currentPage) ?: currentPage,
                        onSelect    = { viewModel.setCurrentPage(it) },
                    )
                    Spacer(Modifier.height(8.dp))
                }

                if (state.panels.isEmpty()) {
                    HomeEmptyState(onCreatePanel = onCreatePanel)
                } else {
                    HorizontalPager(
                        state                   = pagerState,
                        // Swiping between pages works in edit mode too: panel
                        // manipulations consume their events, so only dead-space
                        // horizontal drags reach the pager.
                        userScrollEnabled       = true,
                        beyondViewportPageCount = 1,
                        verticalAlignment       = Alignment.Top,
                        modifier                = Modifier.heightIn(min = pagerMinHeight),
                    ) { pageIdx ->
                        val pageValue  = pages.getOrNull(pageIdx) ?: return@HorizontalPager
                        val pagePanels = state.panels.filter { it.panel.gridPage == pageValue }
                        HomePanelGrid(
                            panels                  = pagePanels,
                            allMetrics              = allMetrics,
                            timerStates             = timerStates,
                            editModeActive          = editModeActive,
                            recentlyLoggedMetricIds = recentlyLoggedMetricIds,
                            viewModel               = viewModel,
                            onCreatePanel           = onCreatePanel,
                            onCompoundTap           = { panelId -> compoundManageId = panelId },
                            onFolderOpen            = { panelId -> folderNavStack = listOf(panelId) },
                            onEditMetric            = onEditMetric,
                            onViewMetricLog         = onViewMetricLog,
                            onTimerStart            = { metricId, targetMs -> viewModel.startTimer(metricId, targetMs) },
                            onOpenSettings          = { panelId -> settingsPanelId = panelId },
                            onAddMetricToPanel      = { panelId -> onCreateMetricInPanel(panelId) },
                            onOpenNote              = onOpenNote,
                            onTakeSurvey            = onTakeSurvey,
                        )
                    }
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
        Spacer(Modifier.height(96.dp))
    } // end Column

    // ── Page-edge drop-zone bars: full screen height, rendered at screen
    // level (the per-page grids only span their own content height).
    val dragEdgeDir by viewModel.dragEdgeDir.collectAsStateWithLifecycle()
    if (dragEdgeDir != null) {
        PageEdgeBar(hovered = dragEdgeDir == -1, modifier = Modifier.align(Alignment.CenterStart).zIndex(14f))
        PageEdgeBar(hovered = dragEdgeDir == +1, modifier = Modifier.align(Alignment.CenterEnd).zIndex(14f))
    }

    // Gradient fade — visually separates the scrolling grid from the
    // floating pulse/hue/note strip rendered above by PulseOverlay.
    Box(
        Modifier
            .align(Alignment.BottomCenter)
            .fillMaxWidth()
            .height(100.dp)
            .background(
                Brush.verticalGradient(
                    colors = listOf(
                        Color.Transparent,
                        MaterialTheme.colorScheme.background,
                    )
                )
            )
    )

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

    // Folder-access log overlay — tap mode: user tapped a compound panel to open it like a folder
    val logFolderId = folderNavStack.lastOrNull()
    if (logFolderId != null) {
        val panels = (uiState as? HomeUiState.Success)?.panels ?: emptyList()
        // Panels from all levels are needed to resolve child-panel lookups; we search recursively.
        fun findPanelAnywhere(id: Long, list: List<PanelWithMetrics>): PanelWithMetrics? {
            for (pwm in list) {
                if (pwm.panel.id == id) return pwm
                val found = findPanelAnywhere(id, pwm.childPanels)
                if (found != null) return found
            }
            return null
        }
        val target = findPanelAnywhere(logFolderId, panels)
        if (target != null) {
            CompoundFolderAccessOverlay(
                panelWithMetrics        = target,
                timerStates             = timerStates,
                recentlyLoggedMetricIds = recentlyLoggedMetricIds,
                showBack                = folderNavStack.size > 1,
                onBack                  = { folderNavStack = folderNavStack.dropLast(1) },
                onClose                 = { folderNavStack = emptyList() },
                onPushChildPanel        = { childId -> folderNavStack = folderNavStack + childId },
                onTapBoolean            = { metricId, explicitValue ->
                    viewModel.tapBoolean(metricId, target.latestEntries[metricId]?.valueBool, explicitValue)
                },
                onTapIncrement          = { metricId, current, increment ->
                    viewModel.tapIncrementNumeric(metricId, current, increment)
                },
                onTapIncrementInt       = { metricId, current, increment ->
                    viewModel.tapIncrement(metricId, current, increment)
                },
                onLogString             = { metricId, text -> viewModel.logString(metricId, text) },
                onLogChoice             = { metricId, selected -> viewModel.logMultipleChoice(metricId, selected) },
                onSliderActivate        = { metricId, value, min, max, isInteger, unit ->
                    viewModel.activateSlider(metricId, value, min, max, isInteger, unit)
                },
                onManualEntry           = { metricId, isInteger, unit, current ->
                    viewModel.activateManualEntry(metricId, isInteger, unit, current)
                },
                onTimerTap    = { metricId ->
                    val s = timerStates[metricId]
                    when {
                        s?.isRunning == true -> viewModel.pauseTimer(metricId)
                        s != null            -> viewModel.startTimer(metricId, null)
                    }
                },
                onTimerStart  = { metricId, targetMs -> viewModel.startTimer(metricId, targetMs) },
                onTimerStop   = { metricId -> viewModel.stopAndLogTimer(metricId) },
                onTimerCancel = { metricId -> viewModel.resetTimer(metricId) },
                onOpenNote    = onOpenNote,
                onTakeSurvey  = onTakeSurvey,
            )
        } else {
            folderNavStack = emptyList()
        }
    }

    // Compound folder overlay — shows when user taps a compound panel
    val compoundPanelId = compoundManageId
    if (compoundPanelId != null) {        val panels = (uiState as? HomeUiState.Success)?.panels ?: emptyList()
        val target = panels.firstOrNull { it.panel.id == compoundPanelId }
        if (target != null) {
            CompoundFolderOverlay(
                panelWithMetrics = target,
                onClose       = { compoundManageId = null },
                onReorder     = { ids -> viewModel.updatePanelMetrics(compoundPanelId, ids); compoundManageId = null },
                onPullOut     = { metricId -> viewModel.splitMetricFromPanel(compoundPanelId, metricId); compoundManageId = null },
                onEditMetric  = { metricId -> compoundManageId = null; onEditMetric(metricId) },
                onViewMetricLog = { metricId -> compoundManageId = null; onViewMetricLog(metricId) },
                onAddMetric   = { compoundManageId = null; onCreateMetricInPanel(compoundPanelId) },
            )
        } else {
            compoundManageId = null
        }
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
        // Panel edit sheet — rendered at screen-root level so its fillMaxSize
        // actually fills the screen. settingsPanelId is set by the gear tap in
        // EditPanelGrid (via HomePanelGrid.onOpenSettings).
        val settingsId = settingsPanelId
        if (settingsId != null) {
            val allPanels = (uiState as? HomeUiState.Success)?.panels ?: emptyList()
            fun findSettingsTarget(id: Long, list: List<PanelWithMetrics>): PanelWithMetrics? {
                for (pwm in list) {
                    if (pwm.panel.id == id) return pwm
                    val found = findSettingsTarget(id, pwm.childPanels)
                    if (found != null) return found
                }
                return null
            }
            val targetPwm = findSettingsTarget(settingsId, allPanels)
            if (targetPwm == null) {
                settingsPanelId = null
            } else if (targetPwm.metrics.size == 1) {
                // Single-metric panel — editing IS metric editing. Route to the
                // full metric editor; size is adjustable via drag, no extra sheet needed.
                val onlyMetricId = targetPwm.metrics[0].id
                LaunchedEffect(settingsId, onlyMetricId) {
                    settingsPanelId = null
                    onEditMetric(onlyMetricId)
                }
            } else {
                PanelEditSheet(
                    panelWithMetrics      = targetPwm,
                    allMetrics            = allMetrics,
                    onDismiss             = { settingsPanelId = null },
                    onSizeChange          = { col, row ->
                        viewModel.updatePanelGrid(targetPwm.panel.id, targetPwm.panel.gridCol, targetPwm.panel.gridRow, col, row)
                    },
                    onMetricsChange       = { ids -> viewModel.updatePanelMetrics(targetPwm.panel.id, ids) },
                    onDisplayConfigChange = { cfg -> viewModel.updatePanelDisplayConfig(targetPwm.panel.id, cfg) },
                    onDelete              = { viewModel.removePanel(targetPwm.panel.id) },
                    onEditMetric          = { metricId ->
                        // Keep settingsPanelId set so the sheet reopens when the
                        // metric editor pops back to HomeScreen.
                        onEditMetric(metricId)
                    },
                )
            }
        }
    } // end blank-tap Box
}

@Composable
private fun HomeHeader(
    onCreateClick: () -> Unit,
    onNavigate: (String) -> Unit,
) {
    var menuExpanded by remember { mutableStateOf(false) }
    // Close dropdown on back instead of exiting the app.
    BackHandler(enabled = menuExpanded) { menuExpanded = false }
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
                    text    = { Text("Manage surveys") },
                    onClick = { menuExpanded = false; onNavigate("surveys") },
                )
                DropdownMenuItem(
                    text    = { Text("Manage tags") },
                    onClick = { menuExpanded = false; onNavigate("tags") },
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

/** One dot per home page; the current page's dot is larger and tinted. */
@Composable
private fun PageIndicatorDots(
    pages: List<Int>,
    currentPage: Int,
    onSelect: (Int) -> Unit,
) {
    Row(
        horizontalArrangement = Arrangement.Center,
        verticalAlignment     = Alignment.CenterVertically,
        modifier              = Modifier.fillMaxWidth(),
    ) {
        pages.forEach { page ->
            val active = page == currentPage
            Box(
                modifier = Modifier
                    .padding(horizontal = 5.dp)
                    .size(if (active) 7.dp else 5.dp)
                    .clip(CircleShape)
                    .background(
                        if (active) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.3f)
                    )
                    .clickable { onSelect(page) },
            )
        }
    }
}

/** Vertical page-edge drop-zone bar shown while a panel drag is in flight. */
@Composable
private fun PageEdgeBar(hovered: Boolean, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .fillMaxHeight()
            .width(20.dp)
            .background(
                MaterialTheme.colorScheme.primary.copy(alpha = if (hovered) 0.30f else 0.08f)
            ),
    )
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
    onCompoundTap           : (Long) -> Unit,
    onFolderOpen            : (Long) -> Unit,
    onEditMetric            : (Long) -> Unit,
    onViewMetricLog         : (Long) -> Unit = {},
    onTimerStart            : (metricId: Long, targetMs: Long?) -> Unit,
    onOpenSettings          : (panelId: Long) -> Unit,
    onAddMetricToPanel      : (panelId: Long) -> Unit = {},
    onOpenNote              : (metricId: Long) -> Unit = {},
    onTakeSurvey            : (surveyId: Long) -> Unit = {},
) {
    val density       = androidx.compose.ui.platform.LocalDensity.current
    val haptics       = LocalHapticFeedback.current
    val gapPx         = with(density) { 8.dp.toPx() }
    val cellHeightPx  = with(density) { 36.dp.toPx() }
    // Page-edge drop zone width (edit-mode drags).
    val pageEdgePx    = with(density) { 28.dp.toPx() }

    // settingsId lifted to HomeScreen so PanelEditSheet renders at screen root and
    // its fillMaxSize() actually reaches the full screen (otherwise this composable
    // sits inside a verticalScroll Column and the sheet collapses to wrap-content).
    var undoPanelId         by remember { mutableStateOf<Long?>(null) }
    var editFolderNavStack   by remember { mutableStateOf<List<Long>>(emptyList()) }
    val lastRemovedPanel by viewModel.lastRemovedPanel.collectAsStateWithLifecycle()

    // Auto-dismiss undo overlay after 3 seconds
    LaunchedEffect(undoPanelId) {
        if (undoPanelId != null) {
            delay(3_000L)
            undoPanelId = null
        }
    }

    // Auto-dismiss remove-undo overlay after a longer window (8s) — removal is
    // more destructive than a merge so we keep the safety net visible longer.
    LaunchedEffect(lastRemovedPanel) {
        if (lastRemovedPanel != null) {
            delay(8_000L)
            viewModel.clearRemoveUndo()
        }
    }

    // Transition-drag state: drives the floating tile + ghost from the moment the
    // long-press fires in normal mode until the finger is released. Lives at this
    // (Column-ancestor) level so the driving pointerInput persists across the
    // normal-grid ↔ EditPanelGrid swap.
    var tDragId      by remember { mutableStateOf<Long?>(null) }
    var tDragColSpan by remember { mutableIntStateOf(1) }
    var tDragRowSpan by remember { mutableIntStateOf(1) }
    var tDragGrabX   by remember { mutableStateOf(0f) }
    var tDragGrabY   by remember { mutableStateOf(0f) }
    var tFingerX     by remember { mutableStateOf(0f) }
    var tFingerY     by remember { mutableStateOf(0f) }

    val panelsLatest by rememberUpdatedState(newValue = panels)

    LaunchedEffect(editModeActive) {
        if (!editModeActive) {
            undoPanelId         = null
            editFolderNavStack  = emptyList()
            tDragId             = null
            viewModel.setDragEdgeDir(null)
            viewModel.clearRemoveUndo()
        }
    }

  BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
    val widthPx     = with(density) { maxWidth.toPx() }
    val cellWidthPx = (widthPx - gapPx * (GRID_COLUMNS - 1)) / GRID_COLUMNS
    val colStride   = cellWidthPx + gapPx
    val rowStride   = cellHeightPx + gapPx

    Box(
      modifier = Modifier.fillMaxWidth(),
    ) {
    Column(modifier = Modifier.fillMaxWidth()) {
        // The normal grid and EditPanelGrid share this Box so both can be mounted
        // simultaneously during the long-press → drag handoff. While tDragId != null,
        // the normal grid stays mounted (invisible-ish: its originating tile is
        // alpha=0, others are covered by EditPanelGrid on top) so the per-tile
        // pointerInput coroutine that initiated the drag keeps running through to
        // finger-up. Without this, the gate-flip from normal→edit would unmount
        // the coroutine mid-gesture and the drag would die.
        Box(modifier = Modifier.fillMaxWidth()) {
        // —— Normal grid: mounted in normal mode, AND during a transition drag.
        if (!editModeActive || tDragId != null) {
            val items = panels.map { pwm ->
                PanelGridItem(
                    panel   = pwm.panel,
                    content = {
                        // Per-tile long-press detector. Single responsibility now: detect the
                        // hold, populate `armedPickup` with (panelId, grab-offset, finger pos),
                        // flip edit mode, and EXIT. The still-held finger is then picked up by
                        // a fresh pointerInput inside EditPanelGrid (see `armedPickup` plumbing)
                        // as if it were a brand-new tap-and-hold-to-drag — this is the
                        // workaround: code-wise two sequential actions, UX-wise one continuous
                        // hold.
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .graphicsLayer {
                                    // Hide the originating tile while it's being dragged
                                    // (EditPanelGrid renders its own origin-placeholder).
                                    alpha = if (tDragId == pwm.panel.id) 0f else 1f
                                }
                                .pointerInput(pwm.panel.id) {
                                    awaitEachGesture {
                                        val down = awaitFirstDown(
                                            requireUnconsumed = false,
                                            pass              = PointerEventPass.Initial,
                                        )
                                        val startPos     = down.position // tile-local
                                        val longPressMs  = com.eumeter.app.ui.gesture.GestureSpec.HOLD_EDIT_MS
                                        val slopPx       = with(density) {
                                            com.eumeter.app.ui.gesture.GestureSpec.TAP_MAX_DRIFT_DP.toPx()
                                        }

                                        // Wait for long-press to fire WITHOUT consuming, so
                                        // a quick tap or a clear scroll-drag still works.
                                        var triggered = false
                                        val deadline  = System.currentTimeMillis() + longPressMs
                                        while (true) {
                                            val remaining = deadline - System.currentTimeMillis()
                                            if (remaining <= 0L) { triggered = true; break }
                                            val ev = try {
                                                withTimeout(remaining) {
                                                    awaitPointerEvent(PointerEventPass.Initial)
                                                }
                                            } catch (_: androidx.compose.ui.input.pointer.PointerEventTimeoutCancellationException) {
                                                triggered = true
                                                null
                                            }
                                            if (triggered) break
                                            val ch = ev?.changes?.firstOrNull { it.id == down.id }
                                            if (ch == null || !ch.pressed) break
                                            val drift = (ch.position - startPos).getDistance()
                                            if (drift > slopPx) break
                                        }
                                        if (!triggered) return@awaitEachGesture

                                        // Long-press fired. Arm the pickup, flip edit mode,
                                        // EXIT this coroutine. Tracking is handed off to
                                        // Long-press fired. Seed the HomeScreen-hoisted drag
                                        // state, flip edit mode, and continue tracking the
                                        // still-held finger in THIS SAME coroutine through to
                                        // release. The normal grid stays mounted while
                                        // tDragId != null (see gate) so this coroutine
                                        // survives the gate flip into EditPanelGrid. The
                                        // transition-drag overlay (below) reads tFingerX/Y and
                                        // renders the floating tile + ghost on top of
                                        // whichever grid is currently visible.
                                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                        val panel = pwm.panel
                                        val pid   = panel.id
                                        val pcol  = panel.gridCol
                                        val prow  = panel.gridRow
                                        val pcs   = panel.gridColSpan
                                        val prs   = panel.gridRowSpan
                                        val tileX = pcol * colStride
                                        val tileY = prow * rowStride
                                        tDragId      = pid
                                        viewModel.setDragEdgeDir(0)
                                        tDragColSpan = pcs
                                        tDragRowSpan = prs
                                        tDragGrabX   = startPos.x
                                        tDragGrabY   = startPos.y
                                        tFingerX     = tileX + startPos.x
                                        tFingerY     = tileY + startPos.y
                                        viewModel.enterEditMode()

                                        // Track moves until finger-up, then resolve the drop.
                                        // Dwelling at a screen edge (launcher-style) carries the
                                        // panel to the adjacent home page. Releasing at the edge
                                        // does NOT move pages — only a sustained edge-hold does.
                                        var edgeDir    = 0
                                        var edgeFlipAt = Long.MAX_VALUE
                                        while (true) {
                                            val ev = if (edgeDir != 0) {
                                                val remaining = edgeFlipAt - System.currentTimeMillis()
                                                if (remaining <= 0L) {
                                                    // The page flip recomposes the grid for the new
                                                    // page, which can retire this tile's coroutine —
                                                    // clear the drag state FIRST, then move. The user
                                                    // re-grabs the panel (still in edit mode) to
                                                    // fine-tune its spot on the new page.
                                                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                                    tDragId = null
                                                    viewModel.movePanelToAdjacentPage(pid, edgeDir)
                                                    break
                                                }
                                                try {
                                                    withTimeout(remaining) { awaitPointerEvent(PointerEventPass.Initial) }
                                                } catch (_: androidx.compose.ui.input.pointer.PointerEventTimeoutCancellationException) {
                                                    null
                                                }
                                            } else awaitPointerEvent(PointerEventPass.Initial)
                                            if (ev == null) continue
                                            val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                                            ch.consume()
                                            tFingerX = tileX + ch.position.x
                                            tFingerY = tileY + ch.position.y
                                            val dir = when {
                                                tFingerX < pageEdgePx           -> -1
                                                tFingerX > widthPx - pageEdgePx -> +1
                                                else                            -> 0
                                            }
                                            if (dir != edgeDir) {
                                                edgeDir    = dir
                                                edgeFlipAt = if (dir != 0)
                                                    System.currentTimeMillis() + com.eumeter.app.ui.gesture.GestureSpec.PAGE_FLIP_DWELL_MS
                                                else Long.MAX_VALUE
                                            }
                                            viewModel.setDragEdgeDir(dir)
                                            if (!ch.pressed) {
                                                val wx = tFingerX - tDragGrabX
                                                val wy = tFingerY - tDragGrabY
                                                val landCol = (wx / colStride).roundToInt()
                                                    .coerceIn(0, GRID_COLUMNS - pcs)
                                                val landRow = (wy / rowStride).roundToInt()
                                                    .coerceAtLeast(0)
                                                val gs = panelGhostStateFor(
                                                    pid, landCol, landRow, pcs, prs,
                                                    panelsLatest, tFingerX, tFingerY,
                                                    colStride, rowStride,
                                                    cellWidthPx, cellHeightPx, gapPx,
                                                )
                                                when (gs) {
                                                    PanelGhostState.VALID -> {
                                                        if (landCol != pcol || landRow != prow) {
                                                            viewModel.updatePanelGrid(pid, landCol, landRow, pcs, prs)
                                                        }
                                                    }
                                                    PanelGhostState.DISPLACE -> {
                                                        val tgt = panelDisplaceTargetFor(
                                                            pid, landCol, landRow, pcs, prs, panelsLatest,
                                                        )
                                                        if (tgt != null) viewModel.movePanelWithDisplacement(
                                                            pid, landCol, landRow, pcs, prs, tgt,
                                                        )
                                                    }
                                                    PanelGhostState.COMPOUND -> {
                                                        val tgt = panelDisplaceTargetFor(
                                                            pid, landCol, landRow, pcs, prs, panelsLatest,
                                                        )
                                                        if (tgt != null) {
                                                            viewModel.mergePanelInto(pid, tgt)
                                                            undoPanelId          = tgt
                                                            editFolderNavStack   = emptyList()
                                                        }
                                                    }
                                                    PanelGhostState.INVALID -> { /* snap back */ }
                                                }
                                                tDragId = null
                                                break
                                            }
                                        }
                                        viewModel.setDragEdgeDir(null)
                                    }
                                },
                        ) {
                        PanelCard(
                            panelWithMetrics        = pwm,
                            allMetrics              = allMetrics,
                            timerStates             = timerStates,
                            recentlyLoggedMetricIds = recentlyLoggedMetricIds,
                            onTapBoolean      = { metricId, explicitValue ->
                                viewModel.tapBoolean(metricId, pwm.latestEntries[metricId]?.valueBool, explicitValue)
                            },
                            onTapIncrement    = { metricId, current, increment ->
                                viewModel.tapIncrementNumeric(metricId, current, increment)
                            },
                            onTapIncrementInt = { metricId, current, increment ->
                                viewModel.tapIncrement(metricId, current, increment)
                            },
                            onLogString       = { metricId, text -> viewModel.logString(metricId, text) },
                            onLogChoice       = { metricId, selected -> viewModel.logMultipleChoice(metricId, selected) },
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
                                viewModel.updatePanelGrid(pwm.panel.id, pwm.panel.gridCol, pwm.panel.gridRow, colSpan, rowSpan)
                            },
                            onMetricsChange   = { metricIds -> viewModel.updatePanelMetrics(pwm.panel.id, metricIds) },
                            onDisplayConfigChange = { config -> viewModel.updatePanelDisplayConfig(pwm.panel.id, config) },
                            onDelete          = { viewModel.removePanel(pwm.panel.id) },
                            onTimerTap    = { metricId ->
                                val s = timerStates[metricId]
                                when {
                                    s?.isRunning == true -> viewModel.pauseTimer(metricId)
                                    s != null            -> viewModel.startTimer(metricId, null)
                                }
                            },
                            onTimerStart  = { metricId, targetMs -> onTimerStart(metricId, targetMs) },
                            onTimerStop   = { metricId -> viewModel.stopAndLogTimer(metricId) },
                            onTimerCancel = { metricId -> viewModel.resetTimer(metricId) },
                            onCompoundTap = {
                                if (!editModeActive) {
                                    // Front summary page (when enabled) is the
                                    // tap target that opens the folder grid.
                                    // Metric pages handle their own taps.
                                    onFolderOpen(pwm.panel.id)
                                }
                                // In edit mode, EditPanelGrid owns compound-panel taps.
                            },
                            onLongPress   = {
                                // Fallback only: the per-tile pointerInput above normally
                                // claims the long-press first. This fires if the user
                                // long-pressed inside a child element whose own gesture
                                // handler beat us (e.g., a slider thumb area).
                                viewModel.enterEditMode()
                            },
                            onManualEntry = { metricId, isInteger, unit, current ->
                                viewModel.activateManualEntry(metricId, isInteger, unit, current)
                            },
                            onOpenNote    = onOpenNote,
                            onTakeSurvey  = onTakeSurvey,
                        )
                        } // end wrapping drag Box
                    },
                )
            }
            PanelGridLayout(
                items     = items,
                modifier  = Modifier.pointerInput(panelsLatest, colStride, rowStride, cellWidthPx, cellHeightPx, gapPx) {
                    // Empty-space tap → create new panel. Runs on the Final pass so panels'
                    // own pointer handlers see every event first. We also hit-test against
                    // panel rectangles: if the down lands on any panel, we bail entirely so
                    // we can never compete with in-panel interactions (taps, holds, drags,
                    // sliders, etc.). Only a clean tap (small drift, short time) on the
                    // dead-space gaps between panels triggers onCreatePanel.
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Final)
                        val dx = down.position.x
                        val dy = down.position.y
                        val onPanel = panelsLatest.any { p ->
                            val tx = p.panel.gridCol * colStride
                            val ty = p.panel.gridRow * rowStride
                            val tw = p.panel.gridColSpan * cellWidthPx + (p.panel.gridColSpan - 1) * gapPx
                            val th = p.panel.gridRowSpan * cellHeightPx + (p.panel.gridRowSpan - 1) * gapPx
                            dx >= tx && dx <= tx + tw && dy >= ty && dy <= ty + th
                        }
                        if (onPanel) return@awaitEachGesture
                        val tapMaxDriftPx = with(density) { com.eumeter.app.ui.gesture.GestureSpec.TAP_MAX_DRIFT_DP.toPx() }
                        val deadline = System.currentTimeMillis() + com.eumeter.app.ui.gesture.GestureSpec.TAP_MAX_MS
                        var isTap = true
                        while (true) {
                            val remaining = deadline - System.currentTimeMillis()
                            if (remaining <= 0L) { isTap = false; break }
                            val ev = try {
                                withTimeout(remaining) { awaitPointerEvent(PointerEventPass.Final) }
                            } catch (_: androidx.compose.ui.input.pointer.PointerEventTimeoutCancellationException) {
                                isTap = false; null
                            }
                            if (!isTap) break
                            val ch = ev?.changes?.firstOrNull { it.id == down.id } ?: break
                            if ((ch.position - down.position).getDistance() > tapMaxDriftPx) isTap = false
                            if (!ch.pressed) break
                        }
                        if (isTap) onCreatePanel()
                    }
                },
                // Dead-space horizontal swipes are the HorizontalPager's job now
                // (HomeScreen) — finger-tracked instead of snap-on-release.
            )
        } // end normal-grid branch (mounted in normal mode OR during transition drag)

        // —— EditPanelGrid: mounted whenever edit mode is active. During the
        // transition drag both grids are mounted; the per-tile coroutine in the
        // normal grid below us owns the in-flight finger, so EditPanelGrid's
        // own gesture surface will see it as inactive until the finger lifts
        // and a fresh gesture begins.
        if (editModeActive) {
            EditPanelGrid(
                panels            = panels,
                externalDragId    = tDragId,
                onMove            = { id, c, r, cs, rs ->
                    viewModel.updatePanelGrid(id, c, r, cs, rs)
                },
                onDisplace        = { movId, newCol, newRow, newColSpan, newRowSpan, tgtId ->
                    viewModel.movePanelWithDisplacement(movId, newCol, newRow, newColSpan, newRowSpan, tgtId)
                },
                onCompound        = { movId, tgtId ->
                    viewModel.mergePanelInto(movId, tgtId)
                    undoPanelId          = tgtId
                    editFolderNavStack   = emptyList()
                },
                onRemove          = { id -> viewModel.removePanel(id) },
                onOpenSettings    = { id -> onOpenSettings(id) },
                onResizeWithPush  = { panelId, pcol, prow, finCs, finRs, pushes ->
                    viewModel.resizePanelWithPush(panelId, pcol, prow, finCs, finRs, pushes)
                },
                onMoveToPage      = { id, dir -> viewModel.movePanelToAdjacentPage(id, dir) },
                onEdgeHover       = { viewModel.setDragEdgeDir(it) },
                onDeadSpaceTap    = { viewModel.exitEditMode() },
                openFolderPanelId = editFolderNavStack.lastOrNull(),
                openFolderNavDepth = editFolderNavStack.size,
                onOpenFolder      = { id -> editFolderNavStack = editFolderNavStack + id; undoPanelId = null },
                onCloseFolder     = { editFolderNavStack = emptyList() },
                onFolderBack      = { if (editFolderNavStack.size > 1) editFolderNavStack = editFolderNavStack.dropLast(1) else editFolderNavStack = emptyList() },
                onExtractMetric   = { panelId, metricId ->
                    viewModel.splitMetricFromPanel(panelId, metricId)
                    editFolderNavStack = emptyList()
                },
                onReorderMetrics  = { panelId, ids -> viewModel.updatePanelMetrics(panelId, ids) },
                onReorderFolderItems = { panelId, mPos, cPos -> viewModel.updateFolderOrder(panelId, mPos, cPos) },
                onEditMetric      = onEditMetric,
                onViewMetricLog   = onViewMetricLog,
                onEditChildPanel  = { childId -> onOpenSettings(childId) },
                onDetachChildPanel = { childId -> viewModel.detachChildPanel(childId); editFolderNavStack = emptyList() },
                onAddMetricToPanel = { panelId -> editFolderNavStack = emptyList(); onAddMetricToPanel(panelId) },
                undoPanelId       = undoPanelId,
                onUndoMerge       = { viewModel.undoLastMerge(); undoPanelId = null },
                onDismissUndo     = { undoPanelId = null },
                undoRemovedPanel  = lastRemovedPanel?.panel,
                onUndoRemove      = { viewModel.undoLastRemove() },
                onDismissRemoveUndo = { viewModel.clearRemoveUndo() },
            )
        }
        } // end shared Box (normal-grid + EditPanelGrid overlay)

        Box(
            modifier         = Modifier
                .fillMaxWidth()
                // Pure dead space below the grid: keeps sparse pages tall enough
                // that the pager has plenty of surface to grab horizontally.
                .height(160.dp)
                .let { if (!editModeActive && panels.size < 4) it.clickable { onCreatePanel() } else it },
            contentAlignment = Alignment.Center,
        ) {
            if (!editModeActive && panels.size < 4) {
                Text(
                    text  = "+ add a panel",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f),
                )
            }
        }
    }

    // ── Transition-drag overlay: ghost outline + floating tile that follow the
    // finger from the moment the long-press fires through to release. Rendered
    // on top of (and outside) the Column so it's visible regardless of which
    // branch (normal grid / EditPanelGrid) is currently mounted.
    val tid = tDragId
    if (tid != null) {
        // Page-edge drop zones are rendered at HomeScreen level (full height),
        // driven by viewModel.dragEdgeDir.
        val pwm = panelsLatest.firstOrNull { it.panel.id == tid }
        if (pwm != null) {
            val wx = tFingerX - tDragGrabX
            val wy = tFingerY - tDragGrabY
            val gc = (wx / colStride).roundToInt().coerceIn(0, GRID_COLUMNS - tDragColSpan)
            val gr = (wy / rowStride).roundToInt().coerceAtLeast(0)
            val gs = panelGhostStateFor(tid, gc, gr, tDragColSpan, tDragRowSpan, panelsLatest, tFingerX, tFingerY, colStride, rowStride, cellWidthPx, cellHeightPx, gapPx)
            val ghostColor = when (gs) {
                PanelGhostState.VALID    -> MaterialTheme.colorScheme.primary
                PanelGhostState.DISPLACE -> MaterialTheme.colorScheme.secondary
                PanelGhostState.COMPOUND -> MaterialTheme.colorScheme.tertiary
                PanelGhostState.INVALID  -> MaterialTheme.colorScheme.error
            }
            val tileW = tDragColSpan * cellWidthPx + (tDragColSpan - 1) * gapPx
            val tileH = tDragRowSpan * cellHeightPx + (tDragRowSpan - 1) * gapPx
            Box(
                modifier = Modifier
                    .offset { IntOffset((gc * colStride).roundToInt(), (gr * rowStride).roundToInt()) }
                    .width(with(density) { tileW.toDp() })
                    .height(with(density) { tileH.toDp() })
                    .zIndex(15f)
                    .border(width = 2.dp, color = ghostColor, shape = MaterialTheme.shapes.medium)
                    .clip(MaterialTheme.shapes.medium)
                    .background(ghostColor.copy(alpha = 0.15f)),
            )
            EditPanelTile(
                pwm                 = pwm,
                widthPx             = tileW,
                heightPx            = tileH,
                isOriginPlaceholder = false,
                isFloating          = true,
                modifier            = Modifier
                    .offset { IntOffset((tFingerX - tDragGrabX).roundToInt(), (tFingerY - tDragGrabY).roundToInt()) }
                    .zIndex(20f)
                    .shadow(elevation = 16.dp, shape = MaterialTheme.shapes.medium),
            )
        }
    }
    } // end Box (parent gesture surface)
  } // end BoxWithConstraints
    // NB: PanelEditSheet is now rendered at the HomeScreen root level so it can
    // actually fill the screen. See HomeScreen for the call site.
}



// ── Compound folder overlay — Android-homescreen-folder-style drag UX ────────
@Composable
private fun CompoundFolderOverlay(
    panelWithMetrics: PanelWithMetrics,
    onClose       : () -> Unit,
    onReorder     : (List<Long>) -> Unit,
    onPullOut     : (metricId: Long) -> Unit,
    onEditMetric  : (metricId: Long) -> Unit,
    onViewMetricLog: (metricId: Long) -> Unit = {},
    onAddMetric   : () -> Unit,
) {
    val density = LocalDensity.current
    var order by remember(panelWithMetrics.metrics) { mutableStateOf(panelWithMetrics.metrics.map { it.id }) }
    var dragIndex     by remember { mutableStateOf(-1) }
    var dragOffsetY   by remember { mutableStateOf(0f) }
    var dragOffsetX   by remember { mutableStateOf(0f) }
    var itemHeightPx  by remember { mutableStateOf(64f) }
    var folderWidthPx by remember { mutableStateOf(1f) }

    // Full-screen scrim — tap to cancel
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.6f))
            .clickable { onClose() },
        contentAlignment = Alignment.Center,
    ) {
        // NB: deliberately NOT using `Surface` here — Surface always clips its
        // content to the supplied shape, which would hide the dragged metric
        // row the moment it leaves the folder horizontally (the detach-out
        // affordance). Hand-rolled Box with shadow(clip = false) + background
        // gives the same visual but lets the dragged row stay fully opaque
        // outside the folder bounds so users can see they're about to drop
        // it out to its own panel.
        val folderShape = MaterialTheme.shapes.large
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp)
                .shadow(elevation = 4.dp, shape = folderShape, clip = false)
                .background(
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    shape = folderShape,
                )
                // Consume all pointer events so taps inside the card don't trigger scrim
                .pointerInput(Unit) {
                    awaitEachGesture { awaitFirstDown(requireUnconsumed = false).also { it.consume() } }
                }
                .onSizeChanged { folderWidthPx = it.width.toFloat() },
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .padding(top = 20.dp, bottom = 16.dp),
            ) {
                val overlayPanelName = remember(panelWithMetrics.panel.displayConfig) {
                    try { org.json.JSONObject(panelWithMetrics.panel.displayConfig).optString("panelName", "") }
                    catch (_: Exception) { "" }
                }.takeIf { it.isNotBlank() } ?: "Compound panel"
                Text(
                    text  = overlayPanelName,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text  = "Drag to reorder · Drag sideways to detach",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                HorizontalDivider(modifier = Modifier.padding(vertical = 10.dp))

                val metricListScroll = rememberScrollState()
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 320.dp)
                        .verticalScroll(metricListScroll),
                ) {
                order.forEachIndexed { index, metricId ->
                    val metric = panelWithMetrics.metrics.firstOrNull { it.id == metricId } ?: return@forEachIndexed
                    val entry  = panelWithMetrics.latestEntries[metricId]
                    val isDragging = dragIndex == index
                    // Shift non-dragged items to make room at the target position
                    val targetIdx = if (dragIndex >= 0 && itemHeightPx > 0)
                        (dragIndex + (dragOffsetY / itemHeightPx).toInt())
                            .coerceIn(0, order.size - 1) else -1
                    val shiftY = if (!isDragging && dragIndex >= 0 && itemHeightPx > 0) {
                        when {
                            dragIndex < index && index <= targetIdx -> -itemHeightPx
                            dragIndex > index && index >= targetIdx -> itemHeightPx
                            else -> 0f
                        }
                    } else 0f
                    val valueStr = entry?.valueNumeric?.let { "%.4g".format(it) }
                        ?: entry?.valueInt?.let { "$it" }
                        ?: entry?.valueBool?.let { if (it) "yes" else "no" }
                        ?: entry?.valueText?.take(14)
                        ?: ""
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .onSizeChanged { itemHeightPx = it.height.toFloat() }
                            .graphicsLayer {
                                translationY  = if (isDragging) dragOffsetY else shiftY
                                translationX  = if (isDragging) dragOffsetX else 0f
                                shadowElevation = if (isDragging) 12f else 0f
                            }
                            .zIndex(if (isDragging) 1f else 0f)
                            .padding(vertical = 4.dp),
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            // Explicit white — this Box uses .background() rather than a
                            // Surface, so LocalContentColor never gets switched to
                            // onSurface and Text falls back to Color.Black. Also: when
                            // the row is dragged sideways out of the folder it sits over
                            // the dark scrim/homescreen, where only white reads.
                            Text(
                                text  = metric.label(),
                                style = MaterialTheme.typography.bodyMedium,
                                color = Color.White,
                            )
                            if (valueStr.isNotBlank()) {
                                Text(
                                    text  = valueStr,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color.White.copy(alpha = 0.7f),
                                )
                            }
                        }
                        IconButton(
                            onClick  = { onViewMetricLog(metricId) },
                            modifier = Modifier.size(36.dp),
                        ) {
                            Icon(
                                imageVector        = Icons.Outlined.History,
                                contentDescription = "View entries in log",
                                tint               = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier           = Modifier.size(20.dp),
                            )
                        }
                        IconButton(
                            onClick  = { onEditMetric(metricId) },
                            modifier = Modifier.size(36.dp),
                        ) {
                            Icon(
                                imageVector        = Icons.Outlined.Settings,
                                contentDescription = "Edit metric",
                                tint               = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier           = Modifier.size(20.dp),
                            )
                        }
                        Icon(
                            imageVector        = Icons.Outlined.DragHandle,
                            contentDescription = "Drag to reorder",
                            tint               = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier           = Modifier
                                .size(24.dp)
                                .pointerInput(index, metricId) {
                                    detectDragGestures(
                                        onDragStart = { dragIndex = index; dragOffsetY = 0f; dragOffsetX = 0f },
                                        onDrag      = { _, delta ->
                                            dragOffsetY += delta.y
                                            dragOffsetX += delta.x
                                        },
                                        onDragEnd   = {
                                            if (abs(dragOffsetX) > folderWidthPx * 0.35f && order.size > 1) {
                                                // Pull-out: detach this metric into its own panel
                                                onPullOut(metricId)
                                            } else {
                                                // Reorder
                                                val tgt = (dragIndex + (dragOffsetY / itemHeightPx).toInt())
                                                    .coerceIn(0, order.size - 1)
                                                if (tgt != dragIndex) {
                                                    val m = order.toMutableList()
                                                    m.removeAt(dragIndex)
                                                    m.add(tgt, metricId)
                                                    order = m
                                                }
                                            }
                                            dragIndex = -1; dragOffsetY = 0f; dragOffsetX = 0f
                                        },
                                        onDragCancel = {
                                            dragIndex = -1; dragOffsetY = 0f; dragOffsetX = 0f
                                        },
                                    )
                                },
                        )
                    }
                }
                } // end metric list

                HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
                Row(
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment     = Alignment.CenterVertically,
                    modifier              = Modifier.fillMaxWidth(),
                ) {
                    TextButton(onClick = onAddMetric) {
                        Icon(
                            imageVector        = Icons.Outlined.Add,
                            contentDescription = null,
                            modifier           = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(4.dp))
                        Text("New metric")
                    }
                    Row {
                        TextButton(onClick = onClose) { Text("Cancel") }
                        Spacer(Modifier.width(8.dp))
                        FilledTonalButton(onClick = { onReorder(order) }) { Text("Done") }
                    }
                }
            }
        }
    }
}

// ── Compound folder access overlay — tap mode: open folder for direct logging ─
// Shown in normal (non-edit) mode when the user taps a compound panel configured
// with navigationMode = "tap". Each metric is presented as an interactive panel
// item so the user can log directly without swiping.
@Composable
private fun CompoundFolderAccessOverlay(
    panelWithMetrics        : PanelWithMetrics,
    timerStates             : Map<Long, HomeViewModel.TimerState>,
    recentlyLoggedMetricIds : Set<Long>,
    showBack         : Boolean = false,
    onBack           : () -> Unit = {},
    onClose          : () -> Unit,
    onPushChildPanel : (panelId: Long) -> Unit = {},
    onTapBoolean     : (metricId: Long, current: Boolean?) -> Unit,
    onTapIncrement   : (metricId: Long, current: Double?, increment: Double) -> Unit,
    onTapIncrementInt: (metricId: Long, current: Long?, increment: Long) -> Unit,
    onLogString      : (metricId: Long, text: String) -> Unit,
    onLogChoice      : (metricId: Long, selected: String) -> Unit,
    onSliderActivate : (metricId: Long, value: Float, min: Float, max: Float, isInteger: Boolean, unit: String) -> Unit,
    onManualEntry    : (metricId: Long, isInteger: Boolean, unit: String, current: String) -> Unit,
    onTimerTap       : (metricId: Long) -> Unit,
    onTimerStart     : (metricId: Long, targetMs: Long?) -> Unit,
    onTimerStop      : (metricId: Long) -> Unit,
    onTimerCancel    : (metricId: Long) -> Unit,
    onOpenNote       : (metricId: Long) -> Unit = {},
    onTakeSurvey     : (surveyId: Long) -> Unit = {},
) {
    BackHandler { onClose() }
    // Full-screen scrim — tap outside to close
    Box(
        modifier         = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.6f))
            .clickable { onClose() },
        contentAlignment = Alignment.Center,
    ) {
        val folderShape = MaterialTheme.shapes.large
        Box(
            modifier = Modifier
                .widthIn(max = 380.dp)
                .padding(horizontal = 24.dp)
                .shadow(elevation = 4.dp, shape = folderShape, clip = false)
                .background(MaterialTheme.colorScheme.surfaceContainerHigh, shape = folderShape)
                // Consume pointer events inside the card so taps don't propagate to the scrim
                .pointerInput(Unit) {
                    awaitEachGesture { awaitFirstDown(requireUnconsumed = false).also { it.consume() } }
                },
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .padding(top = 16.dp, bottom = 12.dp),
            ) {
                // Header
                Row(
                    modifier              = Modifier.fillMaxWidth(),
                    verticalAlignment     = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    // The enclosing card is a Box+background (not a Surface), so
                    // LocalContentColor is never set to onSurface and text/icons would
                    // fall back to near-invisible black on the dark card — set the
                    // colour explicitly. (Same class of bug as the dragged-row text.)
                    if (showBack) {
                        IconButton(onClick = onBack) {
                            Icon(
                                Icons.AutoMirrored.Outlined.ArrowBack,
                                contentDescription = "Back",
                                tint               = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                    }
                    val panelName = runCatching {
                        org.json.JSONObject(panelWithMetrics.panel.displayConfig)
                            .optString("panelName", "")
                    }.getOrDefault("")
                    Text(
                        text     = panelName.ifBlank {
                            panelWithMetrics.metrics.firstOrNull()?.label() ?: "Panel"
                        },
                        style    = MaterialTheme.typography.titleMedium,
                        color    = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(onClick = onClose) {
                        Icon(
                            Icons.Outlined.Close,
                            contentDescription = "Close",
                            tint               = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }
                HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
                // Metrics and child panels interleaved by position — all equal 88dp tiles
                val overlayItems = remember(panelWithMetrics.metrics, panelWithMetrics.childPanels, panelWithMetrics.metricPositions) {
                    buildList<Pair<Int, Any>> {
                        panelWithMetrics.metrics.forEach { m ->
                            add((panelWithMetrics.metricPositions[m.id] ?: Int.MAX_VALUE) to m)
                        }
                        panelWithMetrics.childPanels.forEach { c ->
                            add(c.panel.positionInParent to c)
                        }
                    }.sortedBy { it.first }
                }
                // Two-column grid, consistent with the home screen layout, instead
                // of a single stack of full-width rows.
                overlayItems.chunked(2).forEach { rowItems ->
                    Row(
                        modifier              = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                      rowItems.forEach { (_, item) ->
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(88.dp),
                        ) {
                        when (item) {
                            is Metric -> SingleMetricPanel(
                                metric            = item,
                                latestEntry       = panelWithMetrics.latestEntries[item.id],
                                displayConfig     = panelWithMetrics.panel.displayConfig,
                                timerState        = timerStates[item.id],
                                recentlyLogged    = item.id in recentlyLoggedMetricIds,
                                periodTotal       = panelWithMetrics.periodTotals[item.id],
                                periodCount       = panelWithMetrics.periodCounts[item.id] ?: 0,
                                goalSatisfied     = panelWithMetrics.metricSatisfied[item.id],
                                goalSaturation    = panelWithMetrics.metricSaturation[item.id],
                                activeThisPeriod  = panelWithMetrics.metricActiveThisPeriod[item.id] ?: true,
                                onTapBoolean      = onTapBoolean,
                                onTapIncrement    = onTapIncrement,
                                onTapIncrementInt = onTapIncrementInt,
                                onLogString       = onLogString,
                                onLogChoice       = onLogChoice,
                                onSliderRelease   = { _, _ -> },
                                onSliderReleaseInt = { _, _ -> },
                                onSliderActivate  = onSliderActivate,
                                onLongPress       = onClose,
                                onManualEntry     = onManualEntry,
                                onTimerTap    = { onTimerTap(item.id) },
                                onTimerStart  = { targetMs -> onTimerStart(item.id, targetMs) },
                                onTimerStop   = { onTimerStop(item.id) },
                                onTimerCancel = { onTimerCancel(item.id) },
                                onOpenNote    = onOpenNote,
                                onTakeSurvey  = onTakeSurvey,
                                modifier      = Modifier.fillMaxSize(),
                            )
                            is PanelWithMetrics -> CompoundFrontFace(
                                panelWithMetrics = item,
                                displayConfig    = item.panel.displayConfig,
                                onLongPress      = onClose,
                                onTap            = { onPushChildPanel(item.panel.id) },
                                modifier         = Modifier.fillMaxSize(),
                            )
                        }
                        }
                      }
                      // Keep a lone trailing tile at half-width rather than stretched.
                      if (rowItems.size == 1) Spacer(modifier = Modifier.weight(1f))
                    }
                }
            }
        }
    }
}

// ──────────────────────────────────────────────────────────────────────────────
// Edit-mode grid: ONE pointerInput at the root handles all gestures.
// Tiles are purely visual (no nested pointerInputs to fight). On DOWN we
// manually hit-test which panel and which zone (settings pill / remove pill
// / resize pill / panel body) was touched, then dispatch.
//
// Drag-to-move uses ABSOLUTE finger tracking with a grab-offset so the
// widget stays anchored to the finger — Android-homescreen feel.
// ──────────────────────────────────────────────────────────────────────────────

@Composable
private fun EditPanelGrid(
    panels           : List<PanelWithMetrics>,
    onMove           : (id: Long, col: Int, row: Int, colSpan: Int, rowSpan: Int) -> Unit,
    onDisplace       : (movingId: Long, newCol: Int, newRow: Int, newColSpan: Int, newRowSpan: Int, displacedId: Long) -> Unit,
    onCompound       : (movingId: Long, targetId: Long) -> Unit,
    onRemove         : (id: Long) -> Unit,
    onOpenSettings   : (id: Long) -> Unit,
    onResizeWithPush  : (panelId: Long, pcol: Int, prow: Int, finCs: Int, finRs: Int, pushes: List<Triple<Long, Int, Int>>) -> Unit = { _, _, _, _, _, _ -> },
    onMoveToPage      : (id: Long, direction: Int) -> Unit = { _, _ -> },
    onEdgeHover       : (Int?) -> Unit = {},
    externalDragId    : Long? = null,
    onDeadSpaceTap    : () -> Unit = {},
    openFolderPanelId : Long? = null,
    openFolderNavDepth: Int = 0,
    onOpenFolder      : (Long) -> Unit = {},
    onCloseFolder     : () -> Unit = {},
    onFolderBack      : () -> Unit = {},
    onExtractMetric   : (panelId: Long, metricId: Long) -> Unit = { _, _ -> },
    onReorderMetrics  : (panelId: Long, metricIds: List<Long>) -> Unit = { _, _ -> },
    onReorderFolderItems: (panelId: Long, metricPositions: List<Pair<Long, Int>>, childPositions: List<Pair<Long, Int>>) -> Unit = { _, _, _ -> },
    onEditMetric      : (metricId: Long) -> Unit = {},
    onViewMetricLog   : (metricId: Long) -> Unit = {},
    onEditChildPanel  : (panelId: Long) -> Unit = {},
    onDetachChildPanel: (childId: Long) -> Unit = {},
    onAddMetricToPanel: (panelId: Long) -> Unit = {},
    undoPanelId       : Long? = null,
    onUndoMerge       : () -> Unit = {},
    onDismissUndo     : () -> Unit = {},
    undoRemovedPanel  : Panel? = null,
    onUndoRemove      : () -> Unit = {},
    onDismissRemoveUndo: () -> Unit = {},
) {
    val density      = androidx.compose.ui.platform.LocalDensity.current
    val haptics      = LocalHapticFeedback.current
    val gapPx        = with(density) { 8.dp.toPx() }
    val cellHeightPx = with(density) { 36.dp.toPx() }
    // Page-edge drop zone width — drops here move the panel to the adjacent page.
    val pageEdgePx   = with(density) { 28.dp.toPx() }
    // 28dp pill + 4dp padding from corner edge (with a little slack)
    val pillZonePx   = with(density) { 36.dp.toPx() }
    // Drift thresholds — pulled from GestureSpec so they scale with density
    // and stay consistent with the rest of the gesture system (see §3 invariants).
    val tapSlopPx    = with(density) { com.eumeter.app.ui.gesture.GestureSpec.TAP_MAX_DRIFT_DP.toPx() }
    val dragSlopPx   = with(density) { com.eumeter.app.ui.gesture.GestureSpec.DRAG_ACTIVATE_DP.toPx() }

    // Keep gesture lambda's view of the panel list fresh without restarting the coroutine.
    val panelsLatest     by rememberUpdatedState(newValue = panels)
    val openFolderLatest by rememberUpdatedState(newValue = openFolderPanelId)

    // ── Drag-to-move state ────────────────────────────────────────────────
    var dragId      by remember { mutableStateOf<Long?>(null) }
    var dragColSpan by remember { mutableStateOf(1) }
    var dragRowSpan by remember { mutableStateOf(1) }
    var dragGrabX   by remember { mutableStateOf(0f) }   // finger offset from tile top-left
    var dragGrabY   by remember { mutableStateOf(0f) }
    var fingerX     by remember { mutableStateOf(0f) }   // current finger position (canvas-local)
    var fingerY     by remember { mutableStateOf(0f) }

    // ── Resize state ──────────────────────────────────────────────────────
    var resizeId       by remember { mutableStateOf<Long?>(null) }
    var resizeColSpan  by remember { mutableStateOf(1) }
    var resizeRowSpan  by remember { mutableStateOf(1) }

    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
        val widthPx     = with(density) { maxWidth.toPx() }
        val cellWidthPx = (widthPx - gapPx * (GRID_COLUMNS - 1)) / GRID_COLUMNS
        val colStride   = cellWidthPx + gapPx
        val rowStride   = cellHeightPx + gapPx

        // Canvas height = enough for existing panels + 2 rows slack for drop targets.
        val maxRowEnd      = panels.maxOfOrNull { it.panel.gridRow + it.panel.gridRowSpan } ?: 4
        val canvasRows     = maxRowEnd + 2
        val canvasHeightDp = with(density) { (canvasRows * rowStride).toDp() }

        // Ghost (landing target) cell — recomputes only when finger crosses a cell boundary.
        val ghost by remember(colStride, rowStride) {
            derivedStateOf {
                val id = dragId ?: return@derivedStateOf null
                val wx = fingerX - dragGrabX
                val wy = fingerY - dragGrabY
                val gc = (wx / colStride).roundToInt().coerceIn(0, GRID_COLUMNS - dragColSpan)
                val gr = (wy / rowStride).roundToInt().coerceAtLeast(0)
                Triple(gc, gr, panelGhostStateFor(id, gc, gr, dragColSpan, dragRowSpan, panelsLatest, fingerX, fingerY, colStride, rowStride, cellWidthPx, cellHeightPx, gapPx))
            }
        }

        // Compound target — the panel the drag would merge into on release.
        val compoundTargetId by remember {
            derivedStateOf {
                val g = ghost ?: return@derivedStateOf null
                val (gc, gr, gs) = g
                if (gs != PanelGhostState.COMPOUND) return@derivedStateOf null
                panelDisplaceTargetFor(dragId ?: return@derivedStateOf null, gc, gr, dragColSpan, dragRowSpan, panelsLatest)
            }
        }

        // Pulsing glow animation shown on the compound target tile.
        val compoundGlowTransition = rememberInfiniteTransition(label = "compoundGlow")
        val compoundGlowAlpha by compoundGlowTransition.animateFloat(
            initialValue   = 0.25f,
            targetValue    = 0.75f,
            animationSpec  = infiniteRepeatable(
                animation    = tween(durationMillis = 600),
                repeatMode   = RepeatMode.Reverse,
            ),
            label = "compoundGlowAlpha",
        )

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(canvasHeightDp),
        ) {
            // ── 1. Visual tiles (no pointerInputs; root gesture surface handles all input) ──
            panelsLatest.forEach { pwm ->
                val effective = if (resizeId == pwm.panel.id) {
                    pwm.panel.copy(gridColSpan = resizeColSpan, gridRowSpan = resizeRowSpan)
                } else pwm.panel
                val isDragging = dragId == pwm.panel.id || externalDragId == pwm.panel.id
                val tileW = effective.gridColSpan * cellWidthPx + (effective.gridColSpan - 1) * gapPx
                val tileH = effective.gridRowSpan * cellHeightPx + (effective.gridRowSpan - 1) * gapPx

                EditPanelTile(
                    pwm                 = pwm,
                    widthPx             = tileW,
                    heightPx            = tileH,
                    isOriginPlaceholder = isDragging,
                    isCompoundTarget    = (!isDragging && compoundTargetId == pwm.panel.id),
                    compoundGlowAlpha   = if (!isDragging && compoundTargetId == pwm.panel.id) compoundGlowAlpha else 0f,
                    modifier            = Modifier.offset {
                        IntOffset(
                            (effective.gridCol * colStride).roundToInt(),
                            (effective.gridRow * rowStride).roundToInt(),
                        )
                    },
                )
            }

            // ── 2. Landing ghost outline (only during drag) ───────────────────
            val g = ghost
            if (g != null) {
                val (gc, gr, gs) = g
                val ghostW = dragColSpan * cellWidthPx + (dragColSpan - 1) * gapPx
                val ghostH = dragRowSpan * cellHeightPx + (dragRowSpan - 1) * gapPx
                val ghostColor = when (gs) {
                    PanelGhostState.VALID     -> MaterialTheme.colorScheme.primary
                    PanelGhostState.DISPLACE  -> MaterialTheme.colorScheme.secondary
                    PanelGhostState.COMPOUND  -> MaterialTheme.colorScheme.tertiary
                    PanelGhostState.INVALID   -> MaterialTheme.colorScheme.error
                }
                Box(
                    modifier = Modifier
                        .offset {
                            IntOffset(
                                (gc * colStride).roundToInt(),
                                (gr * rowStride).roundToInt(),
                            )
                        }
                        .width(with(density) { ghostW.toDp() })
                        .height(with(density) { ghostH.toDp() })
                        .zIndex(15f)
                        .border(width = 2.dp, color = ghostColor, shape = MaterialTheme.shapes.medium)
                        .clip(MaterialTheme.shapes.medium)
                        .background(ghostColor.copy(alpha = 0.15f)),
                )
            }

            // ── 3. Floating panel (follows finger; rendered on top) ───────────
            val floatId = dragId
            if (floatId != null) {
                val floatPwm = panelsLatest.firstOrNull { it.panel.id == floatId }
                if (floatPwm != null) {
                    val floatW = dragColSpan * cellWidthPx + (dragColSpan - 1) * gapPx
                    val floatH = dragRowSpan * cellHeightPx + (dragRowSpan - 1) * gapPx
                    EditPanelTile(
                        pwm                 = floatPwm,
                        widthPx             = floatW,
                        heightPx            = floatH,
                        isOriginPlaceholder = false,
                        isFloating          = true,
                        modifier            = Modifier
                            .offset {
                                IntOffset(
                                    (fingerX - dragGrabX).roundToInt(),
                                    (fingerY - dragGrabY).roundToInt(),
                                )
                            }
                            .zIndex(20f)
                            .shadow(elevation = 16.dp, shape = MaterialTheme.shapes.medium),
                    )
                }
            }

            // Page-edge drop zones are rendered at HomeScreen level (full
            // height), driven by onEdgeHover → viewModel.dragEdgeDir.

            // ── 4. Gesture surface (LAST sibling = topmost, gets pointer events first) ──
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .zIndex(30f)
                    .pointerInput(colStride, rowStride) {
                        // ── Normal gesture loop ─────────────────────────────────────────
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            val dx   = down.position.x
                            val dy   = down.position.y
                            val list = panelsLatest

                            // If a folder is open, any touch that reaches this gesture surface
                            // (i.e. was NOT consumed by the folder popup above) closes the folder.
                            if (openFolderLatest != null) {
                                while (true) {
                                    val ev = awaitPointerEvent()
                                    val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                                    ch.consume()
                                    if (!ch.pressed) { onCloseFolder(); break }
                                }
                                return@awaitEachGesture
                            }

                            // Hit-test: find the panel under the finger (if any).
                            val hit = list.firstOrNull { p ->
                                val tx = p.panel.gridCol * colStride
                                val ty = p.panel.gridRow * rowStride
                                val tw = p.panel.gridColSpan * cellWidthPx + (p.panel.gridColSpan - 1) * gapPx
                                val th = p.panel.gridRowSpan * cellHeightPx + (p.panel.gridRowSpan - 1) * gapPx
                                dx >= tx && dx <= tx + tw && dy >= ty && dy <= ty + th
                            }
                            if (hit == null) {
                                // Dead space — tap exits edit mode; do NOT consume drag events
                                // so vertical drags propagate to the outer verticalScroll and
                                // the user can scroll to panels below the fold.
                                var isTap = true
                                while (true) {
                                    val ev = awaitPointerEvent()
                                    val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                                    if ((ch.position - down.position).getDistance() > tapSlopPx) isTap = false
                                    if (!ch.pressed) {
                                        if (isTap) { ch.consume(); onDeadSpaceTap() }
                                        break
                                    }
                                }
                                return@awaitEachGesture
                            }

                            val tileX = hit.panel.gridCol * colStride
                            val tileY = hit.panel.gridRow * rowStride
                            val tileW = hit.panel.gridColSpan * cellWidthPx + (hit.panel.gridColSpan - 1) * gapPx
                            val tileH = hit.panel.gridRowSpan * cellHeightPx + (hit.panel.gridRowSpan - 1) * gapPx
                            val localX = dx - tileX
                            val localY = dy - tileY

                            // Clamp pill zones to half-tile so they NEVER overlap on small
                            // tiles — without this, a narrow tile's top-right corner would
                            // satisfy both inSettings and inRemove and the when{} order would
                            // silently pick the wrong one.
                            val pillW = minOf(pillZonePx, tileW / 2f)
                            val pillH = minOf(pillZonePx, tileH / 2f)
                            val inSettings = localX < pillW && localY < pillH
                            val inRemove   = localX > tileW - pillW && localY < pillH
                            val inResize   = localX > tileW - pillW && localY > tileH - pillH

                            down.consume()

                            when {
                                inSettings -> {
                                    var click = true
                                    while (true) {
                                        val ev = awaitPointerEvent()
                                        val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                                        ch.consume()
                                        if ((ch.position - down.position).getDistance() > tapSlopPx) click = false
                                        if (!ch.pressed) { if (click) onOpenSettings(hit.panel.id); break }
                                    }
                                }
                                inRemove -> {
                                    var click = true
                                    while (true) {
                                        val ev = awaitPointerEvent()
                                        val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                                        ch.consume()
                                        if ((ch.position - down.position).getDistance() > tapSlopPx) click = false
                                        if (!ch.pressed) { if (click) onRemove(hit.panel.id); break }
                                    }
                                }
                                inResize -> {
                                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                    val pid     = hit.panel.id
                                    val pcol    = hit.panel.gridCol
                                    val prow    = hit.panel.gridRow
                                    val startCs = hit.panel.gridColSpan
                                    val startRs = hit.panel.gridRowSpan
                                    resizeId      = pid
                                    resizeColSpan = startCs
                                    resizeRowSpan = startRs
                                    var accX = 0f
                                    var accY = 0f
                                    while (true) {
                                        val ev = awaitPointerEvent()
                                        val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                                        ch.consume()
                                        val d = ch.position - ch.previousPosition
                                        accX += d.x
                                        accY += d.y
                                        // Allow any candidate size — overlapping panels will be
                                        // pushed to free cells on release.
                                        resizeColSpan = (startCs + (accX / colStride).roundToInt()).coerceIn(1, GRID_COLUMNS - pcol)
                                        resizeRowSpan = (startRs + (accY / rowStride).roundToInt()).coerceIn(1, 16)
                                        if (!ch.pressed) {
                                            val finCs = resizeColSpan
                                            val finRs = resizeRowSpan
                                            resizeId = null
                                            if (finCs != startCs || finRs != startRs) {
                                                val pushes = panelResizePushFor(pid, pcol, prow, finCs, finRs, panelsLatest)
                                                onResizeWithPush(pid, pcol, prow, finCs, finRs, pushes)
                                            }
                                            break
                                        }
                                    }
                                }
                                else -> {
                                    // Tap vs drag — uniform for ALL panels. A drag begins only
                                    // once the finger travels DRAG_ACTIVATE_DP (a sustained,
                                    // deliberate drag); a quick tap opens the folder (compound)
                                    // or does nothing (single). A tap must NEVER relocate a
                                    // panel — starting the drag on touch-down meant a stray tap
                                    // near the screen edge teleported the panel to a new page.
                                    val isCompoundPanel = hit.metrics.size > 1
                                    var startDrag = false
                                    var lastX = dx
                                    var lastY = dy
                                    while (true) {
                                        val ev = awaitPointerEvent()
                                        val ch = ev.changes.firstOrNull { it.id == down.id } ?: return@awaitEachGesture
                                        ch.consume()
                                        lastX = ch.position.x
                                        lastY = ch.position.y
                                        val drift = (ch.position - down.position).getDistance()
                                        if (!ch.pressed) {
                                            if (drift < dragSlopPx && isCompoundPanel) {
                                                if (openFolderLatest == hit.panel.id) onCloseFolder()
                                                else onOpenFolder(hit.panel.id)
                                            }
                                            return@awaitEachGesture
                                        }
                                        if (drift >= dragSlopPx) { startDrag = true; break }
                                    }
                                    if (!startDrag) return@awaitEachGesture

                                    // ── Drag-to-move (sustained drag confirmed) ──
                                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                    val pid  = hit.panel.id
                                    val pcs  = hit.panel.gridColSpan
                                    val prs  = hit.panel.gridRowSpan
                                    dragId      = pid
                                    onEdgeHover(0)
                                    dragColSpan = pcs
                                    dragRowSpan = prs
                                    dragGrabX   = localX
                                    dragGrabY   = localY
                                    fingerX     = lastX
                                    fingerY     = lastY
                                    // Launcher-style page carry: dwelling at a screen edge moves
                                    // the panel to the adjacent page (creating it if needed) and
                                    // the pager slides there. This page's grid slides out with
                                    // the gesture, so the drag ends on the flip — re-grab the
                                    // panel on the new page to fine-tune. Releasing at the edge
                                    // does NOT flip; only the sustained hold does.
                                    var edgeDir    = 0
                                    var edgeFlipAt = Long.MAX_VALUE
                                    while (true) {
                                        val ev = if (edgeDir != 0) {
                                            val remaining = edgeFlipAt - System.currentTimeMillis()
                                            if (remaining <= 0L) {
                                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                                dragId = null
                                                onMoveToPage(pid, edgeDir)
                                                break
                                            } else {
                                                try {
                                                    withTimeout(remaining) { awaitPointerEvent() }
                                                } catch (_: androidx.compose.ui.input.pointer.PointerEventTimeoutCancellationException) {
                                                    null
                                                }
                                            }
                                        } else awaitPointerEvent()
                                        if (ev == null) continue
                                        val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                                        ch.consume()
                                        fingerX = ch.position.x
                                        fingerY = ch.position.y
                                        val dir = when {
                                            fingerX < pageEdgePx           -> -1
                                            fingerX > widthPx - pageEdgePx -> +1
                                            else                           -> 0
                                        }
                                        if (dir != edgeDir) {
                                            edgeDir    = dir
                                            edgeFlipAt = if (dir != 0)
                                                System.currentTimeMillis() +
                                                    com.eumeter.app.ui.gesture.GestureSpec.PAGE_FLIP_DWELL_MS
                                            else Long.MAX_VALUE
                                        }
                                        onEdgeHover(dir)
                                        if (!ch.pressed) {
                                            val wx = fingerX - dragGrabX
                                            val wy = fingerY - dragGrabY
                                            val landCol = (wx / colStride).roundToInt()
                                                .coerceIn(0, GRID_COLUMNS - pcs)
                                            val landRow = (wy / rowStride).roundToInt()
                                                .coerceAtLeast(0)
                                            val gs = panelGhostStateFor(pid, landCol, landRow, pcs, prs, panelsLatest, fingerX, fingerY, colStride, rowStride, cellWidthPx, cellHeightPx, gapPx)
                                            dragId = null
                                            // The panel's coords may have changed mid-drag (edge
                                            // flips re-home it on the new page) — compare against
                                            // its CURRENT position, not the drag-start snapshot.
                                            val cur = panelsLatest.firstOrNull { it.panel.id == pid }?.panel
                                            when (gs) {
                                                PanelGhostState.VALID -> {
                                                    if (cur == null || landCol != cur.gridCol || landRow != cur.gridRow) {
                                                        onMove(pid, landCol, landRow, pcs, prs)
                                                    }
                                                }
                                                PanelGhostState.DISPLACE -> {
                                                    val tgt = panelDisplaceTargetFor(pid, landCol, landRow, pcs, prs, panelsLatest)
                                                    if (tgt != null) onDisplace(pid, landCol, landRow, pcs, prs, tgt)
                                                }
                                                PanelGhostState.COMPOUND -> {
                                                    val tgt = panelDisplaceTargetFor(pid, landCol, landRow, pcs, prs, panelsLatest)
                                                    if (tgt != null) onCompound(pid, tgt)
                                                }
                                                PanelGhostState.INVALID -> { /* snap back */ }
                                            }
                                            break
                                        }
                                    }
                                    onEdgeHover(null)
                                }
                            }
                        }
                    },
            )

            // ── 5. Undo button — anchored below the panel that was just merged ─────────
            val undoTargetPwm = if (undoPanelId != null)
                panelsLatest.firstOrNull { it.panel.id == undoPanelId } else null
            var undoSwipeOffsetX by remember(undoPanelId) { mutableStateOf(0f) }
            val undoDismissThreshPx = with(density) { 80.dp.toPx() }
            if (undoTargetPwm != null) {
                val uw = undoTargetPwm.panel.gridColSpan * cellWidthPx + (undoTargetPwm.panel.gridColSpan - 1) * gapPx
                val uh = undoTargetPwm.panel.gridRowSpan * cellHeightPx + (undoTargetPwm.panel.gridRowSpan - 1) * gapPx
                Box(
                    modifier = Modifier
                        .offset {
                            IntOffset(
                                (undoTargetPwm.panel.gridCol * colStride).roundToInt(),
                                (undoTargetPwm.panel.gridRow * rowStride + uh + gapPx).roundToInt(),
                            )
                        }
                        .width(with(density) { uw.toDp() })
                        .zIndex(40f),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        modifier = Modifier
                            .graphicsLayer { translationX = undoSwipeOffsetX }
                            .pointerInput(undoPanelId) {
                                detectHorizontalDragGestures(
                                    onDragEnd    = {
                                        if (abs(undoSwipeOffsetX) > undoDismissThreshPx) onDismissUndo()
                                        else undoSwipeOffsetX = 0f
                                    },
                                    onDragCancel = { undoSwipeOffsetX = 0f },
                                    onHorizontalDrag = { change, dragAmount ->
                                        change.consume()
                                        undoSwipeOffsetX += dragAmount
                                    },
                                )
                            },
                    ) {
                        FilledTonalButton(onClick = onUndoMerge) { Text("Undo merge", softWrap = false) }
                    }
                }
            }

            // ── 5b. Undo remove ─ anchored at the deleted panel's old grid cell ──────
            // The panel no longer exists in `panels`, so we anchor by the snapshot's
            // grid coords. Stays even while the user keeps interacting with the grid
            // until they swipe it away, undo it, or auto-dismiss kicks in.
            val removedPanel = undoRemovedPanel
            if (removedPanel != null) {
                val rw = removedPanel.gridColSpan * cellWidthPx + (removedPanel.gridColSpan - 1) * gapPx
                val rh = removedPanel.gridRowSpan * cellHeightPx + (removedPanel.gridRowSpan - 1) * gapPx
                var removeUndoSwipeX by remember(removedPanel) { mutableStateOf(0f) }
                Box(
                    modifier = Modifier
                        .offset {
                            IntOffset(
                                (removedPanel.gridCol * colStride).roundToInt(),
                                (removedPanel.gridRow * rowStride).roundToInt(),
                            )
                        }
                        .width(with(density) { rw.toDp() })
                        .height(with(density) { rh.toDp() })
                        .zIndex(40f),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        modifier = Modifier
                            .graphicsLayer { translationX = removeUndoSwipeX }
                            .pointerInput(removedPanel) {
                                detectHorizontalDragGestures(
                                    onDragEnd    = {
                                        if (abs(removeUndoSwipeX) > undoDismissThreshPx) onDismissRemoveUndo()
                                        else removeUndoSwipeX = 0f
                                    },
                                    onDragCancel = { removeUndoSwipeX = 0f },
                                    onHorizontalDrag = { change, dragAmount ->
                                        change.consume()
                                        removeUndoSwipeX += dragAmount
                                    },
                                )
                            },
                    ) {
                        FilledTonalButton(onClick = onUndoRemove) { Text("Undo remove", maxLines = 1, softWrap = false) }
                    }
                }
            }

            // ── 6. Edit-mode folder popup — anchored below the open compound panel ───
            fun findPanelAnywhere(id: Long, list: List<PanelWithMetrics>): PanelWithMetrics? {
                for (pwm in list) {
                    if (pwm.panel.id == id) return pwm
                    val found = findPanelAnywhere(id, pwm.childPanels)
                    if (found != null) return found
                }
                return null
            }
            val folderTargetPwm = if (openFolderPanelId != null)
                findPanelAnywhere(openFolderPanelId, panelsLatest) else null
            if (folderTargetPwm != null) {
                // Child panels retain stale grid coords from before they were merged, so
                // always anchor the popup position to the top-level panel that contains it.
                val anchorPwm = if (folderTargetPwm.panel.parentPanelId == null) {
                    folderTargetPwm
                } else {
                    panelsLatest.firstOrNull { top ->
                        findPanelAnywhere(openFolderPanelId!!, top.childPanels) != null
                    } ?: folderTargetPwm
                }
                val fp_left = anchorPwm.panel.gridCol * colStride
                val fp_top  = anchorPwm.panel.gridRow * rowStride
                val fp_h    = anchorPwm.panel.gridRowSpan * cellHeightPx + (anchorPwm.panel.gridRowSpan - 1) * gapPx
                val popupWidthPx = with(density) { 280.dp.toPx() }
                    .coerceAtMost(widthPx - with(density) { 32.dp.toPx() })
                val popupLeftPx = fp_left
                    .coerceAtMost(widthPx - popupWidthPx)
                    .coerceAtLeast(0f)
                EditFolderPopup(
                    pwm              = folderTargetPwm,
                    showBack         = openFolderNavDepth > 1,
                    onBack           = onFolderBack,
                    onClose          = onCloseFolder,
                    onExtract        = { metricId -> onExtractMetric(folderTargetPwm.panel.id, metricId) },
                    onEditMetric     = { metricId -> onEditMetric(metricId) },
                    onViewMetricLog  = { metricId -> onViewMetricLog(metricId) },
                    onReorderFolderItems = { mPos, cPos -> onReorderFolderItems(folderTargetPwm.panel.id, mPos, cPos) },
                    onAddMetric      = { onAddMetricToPanel(folderTargetPwm.panel.id) },
                    onOpenChildPanel = { childId -> onOpenFolder(childId) },
                    onDetachChild    = { childId -> onDetachChildPanel(childId) },
                    onEditChildPanel = { childId -> onEditChildPanel(childId) },
                    modifier  = Modifier
                        .offset {
                            IntOffset(popupLeftPx.roundToInt(), (fp_top + fp_h + gapPx).roundToInt())
                        }
                        .width(with(density) { popupWidthPx.toDp() })
                        .zIndex(40f),
                )
            }
        }
    }
}

// Visual-only tile used in edit mode. NO pointerInputs — gesture surface above handles input.
@Composable
private fun EditPanelTile(
    pwm                 : PanelWithMetrics,
    widthPx             : Float,
    heightPx            : Float,
    isOriginPlaceholder : Boolean,
    isFloating          : Boolean = false,
    isCompoundTarget    : Boolean = false,
    compoundGlowAlpha   : Float   = 0f,
    modifier            : Modifier = Modifier,
) {
    val density  = androidx.compose.ui.platform.LocalDensity.current
    val widthDp  = with(density) { widthPx.toDp() }
    val heightDp = with(density) { heightPx.toDp() }

    if (isOriginPlaceholder) {
        Box(
            modifier = modifier
                .width(widthDp)
                .height(heightDp)
                .clip(MaterialTheme.shapes.medium)
                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.3f))
                .border(
                    width = 1.dp,
                    color = MaterialTheme.colorScheme.outline.copy(alpha = 0.4f),
                    shape = MaterialTheme.shapes.medium,
                ),
        )
        return
    }

    val isCompound = pwm.metrics.size > 1
    val isSpacerPanel = pwm.metrics.isEmpty() && runCatching {
        org.json.JSONObject(pwm.panel.displayConfig).optBoolean("spacer", false)
    }.getOrDefault(false)
    val spacerBg: Color? = if (isSpacerPanel) runCatching {
        val hex = org.json.JSONObject(pwm.panel.displayConfig).optString("spacerColor", "")
        if (hex.isBlank()) null else Color(android.graphics.Color.parseColor(hex))
    }.getOrNull() else null

    Box(
        modifier = modifier
            .width(widthDp)
            .height(heightDp)
            .clip(MaterialTheme.shapes.medium)
            .background(
                when {
                    spacerBg != null -> spacerBg
                    isFloating       -> MaterialTheme.colorScheme.surfaceContainerHighest
                    else             -> MaterialTheme.colorScheme.surfaceContainerHigh
                }
            )
            .border(
                width = if (isFloating) 2.dp else 2.dp,
                color = if (isCompound) MaterialTheme.colorScheme.secondary
                        else MaterialTheme.colorScheme.primary,
                shape = MaterialTheme.shapes.medium,
            ),
    ) {
        Column(
            modifier            = Modifier
                .fillMaxSize()
                .padding(horizontal = 12.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            val panelName = try {
                org.json.JSONObject(pwm.panel.displayConfig).optString("panelName", "")
            } catch (_: Exception) { "" }
            val label = when {
                isSpacerPanel          -> "Spacer"
                panelName.isNotBlank() -> panelName
                else -> pwm.metrics.joinToString(separator = " · ") { it.label() }
                            .ifBlank { "Panel" }
            }
            Text(
                text      = label,
                style     = MaterialTheme.typography.bodyMedium,
                color     = MaterialTheme.colorScheme.onSurface,
                maxLines  = 3,
                textAlign = TextAlign.Center,
            )
        }

        EditPillVisual(
            modifier       = Modifier.align(Alignment.TopStart).padding(4.dp),
            containerColor = MaterialTheme.colorScheme.secondaryContainer,
            iconTint       = MaterialTheme.colorScheme.onSecondaryContainer,
            icon           = Icons.Outlined.Settings,
            contentDesc    = "Panel settings",
        )
        EditPillVisual(
            modifier       = Modifier.align(Alignment.TopEnd).padding(4.dp),
            containerColor = MaterialTheme.colorScheme.errorContainer,
            iconTint       = MaterialTheme.colorScheme.onErrorContainer,
            icon           = Icons.Outlined.Close,
            contentDesc    = "Remove panel",
        )
        EditPillVisual(
            modifier       = Modifier.align(Alignment.BottomEnd).padding(4.dp),
            containerColor = MaterialTheme.colorScheme.primary,
            iconTint       = MaterialTheme.colorScheme.onPrimary,
            icon           = Icons.Outlined.OpenInFull,
            contentDesc    = "Resize panel",
        )

        // Compound badge — folder icon + metric count at bottom-start
        if (isCompound) {
            Row(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(4.dp)
                    .shadow(elevation = 3.dp, shape = MaterialTheme.shapes.extraSmall)
                    .clip(MaterialTheme.shapes.extraSmall)
                    .background(MaterialTheme.colorScheme.secondaryContainer)
                    .padding(horizontal = 6.dp, vertical = 3.dp),
                verticalAlignment     = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Icon(
                    imageVector        = Icons.Outlined.Folder,
                    contentDescription = null,
                    tint               = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier           = Modifier.size(10.dp),
                )
                Text(
                    text  = "${pwm.metrics.size}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                )
            }
        }

        // Compound-merge glow overlay — pulses when a drag is centered over this tile.
        if (isCompoundTarget && compoundGlowAlpha > 0f) {
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .clip(MaterialTheme.shapes.medium)
                    .background(MaterialTheme.colorScheme.tertiary.copy(alpha = compoundGlowAlpha * 0.35f))
                    .border(
                        width = 2.dp,
                        color = MaterialTheme.colorScheme.tertiary.copy(alpha = compoundGlowAlpha),
                        shape = MaterialTheme.shapes.medium,
                    ),
            )
        }
    }
}

@Composable
private fun EditPillVisual(
    modifier       : Modifier,
    containerColor : Color,
    iconTint       : Color,
    icon           : ImageVector,
    contentDesc    : String,
) {
    Box(
        modifier         = modifier
            .clip(CircleShape)
            .background(containerColor)
            .size(28.dp),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector        = icon,
            contentDescription = contentDesc,
            tint               = iconTint,
            modifier           = Modifier.size(14.dp),
        )
    }
}

// ── Manual numeric entry dialog ──────────────────────────────────────────────

@Composable
private fun ManualEntryDialog(
    state   : HomeViewModel.ManualEntryState,
    onCommit: (String) -> Unit,
    onCancel: () -> Unit,
) {
    var text by remember(state.metricId) { mutableStateOf("") }
    val focusRequester = remember { androidx.compose.ui.focus.FocusRequester() }
    LaunchedEffect(state.metricId) { focusRequester.requestFocus() }
    ModalBottomSheet(
        onDismissRequest = onCancel,
        sheetState       = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 16.dp),
        ) {
            Text(
                text  = buildString {
                    append(state.metricLabel.ifBlank { "Value" })
                    if (state.unit.isNotBlank()) append(" \u00b7 ${state.unit}")
                },
                style = MaterialTheme.typography.titleSmall,
            )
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
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp)
                    .focusRequester(focusRequester),
            )
            Row(
                modifier              = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp),
                horizontalArrangement = Arrangement.End,
            ) {
                TextButton(onClick = onCancel) { Text("Cancel") }
                TextButton(onClick = { onCommit(text) }) { Text("Save") }
            }
        }
    }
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
    com.eumeter.app.ui.util.DateFormatting.dayFormat().format(Date())

// ── Panel grid drag helpers ───────────────────────────────────────────────────

/** Indicates the outcome of dropping a dragged panel at a given grid position. */
private enum class PanelGhostState { VALID, DISPLACE, COMPOUND, INVALID }

/**
 * Returns the drop state for a panel being dragged to (col, row) with the given span.
 *  VALID    — position is unoccupied and in-bounds
 *  COMPOUND — overlaps exactly one panel AND the drag center is close to the target center
 *  DISPLACE — overlaps exactly one panel (edge overlap; bump it aside)
 *  INVALID  — out of bounds or overlaps 2+ panels
 */
private fun panelGhostStateFor(
    movingId    : Long,
    col         : Int, row         : Int,
    colSpan     : Int, rowSpan     : Int,
    panels      : List<com.eumeter.app.domain.model.PanelWithMetrics>,
    fingerX     : Float = -1f,
    fingerY     : Float = -1f,
    colStride   : Float = 0f,
    rowStride   : Float = 0f,
    cellWidthPx : Float = 0f,
    cellHeightPx: Float = 0f,
    gapPx       : Float = 0f,
): PanelGhostState {
    if (col < 0 || col + colSpan > com.eumeter.app.ui.components.grid.GRID_COLUMNS || row < 0) return PanelGhostState.INVALID
    val overlapping = panels.filter { p ->
        if (p.panel.id == movingId) return@filter false
        val cp = col < p.panel.gridCol + p.panel.gridColSpan && col + colSpan > p.panel.gridCol
        val rp = row < p.panel.gridRow + p.panel.gridRowSpan && row + rowSpan > p.panel.gridRow
        cp && rp
    }
    if (overlapping.size > 1) return PanelGhostState.INVALID
    if (overlapping.isEmpty()) return PanelGhostState.VALID
    // Spacers can never be part of a compound — always DISPLACE in both directions.
    val movingIsSpacerPanel = panels.firstOrNull { it.panel.id == movingId }
        ?.let { p -> p.metrics.isEmpty() && runCatching {
            org.json.JSONObject(p.panel.displayConfig).optBoolean("spacer", false)
        }.getOrDefault(false) } ?: false
    val targetIsSpacerPanel = overlapping[0].metrics.isEmpty() && runCatching {
        org.json.JSONObject(overlapping[0].panel.displayConfig).optBoolean("spacer", false)
    }.getOrDefault(false)
    if (movingIsSpacerPanel || targetIsSpacerPanel) return PanelGhostState.DISPLACE

    // Exactly one overlap — COMPOUND only if finger is near the target tile's pixel center.
    // Default to DISPLACE when finger info is unavailable.
    if (fingerX < 0f || colStride <= 0f) return PanelGhostState.DISPLACE
    val tgt      = overlapping[0].panel
    val tgtW     = tgt.gridColSpan * cellWidthPx + (tgt.gridColSpan - 1) * gapPx
    val tgtH     = tgt.gridRowSpan * cellHeightPx + (tgt.gridRowSpan - 1) * gapPx
    val tgtCx    = tgt.gridCol * colStride + tgtW / 2f
    val tgtCy    = tgt.gridRow * rowStride + tgtH / 2f
    val dx       = fingerX - tgtCx
    val dy       = fingerY - tgtCy
    val threshold = minOf(cellWidthPx, cellHeightPx) * 0.3f
    return if (dx * dx + dy * dy <= threshold * threshold) PanelGhostState.COMPOUND
           else PanelGhostState.DISPLACE
}

/**
 * Returns the ID of the single panel that overlaps the given position, or null
 * if the overlap count is not exactly 1.
 */
private fun panelDisplaceTargetFor(
    movingId : Long,
    col      : Int, row     : Int,
    colSpan  : Int, rowSpan : Int,
    panels   : List<com.eumeter.app.domain.model.PanelWithMetrics>,
): Long? {
    val overlapping = panels.filter { p ->
        if (p.panel.id == movingId) return@filter false
        val cp = col < p.panel.gridCol + p.panel.gridColSpan && col + colSpan > p.panel.gridCol
        val rp = row < p.panel.gridRow + p.panel.gridRowSpan && row + rowSpan > p.panel.gridRow
        cp && rp
    }
    return if (overlapping.size == 1) overlapping[0].panel.id else null
}

/**
 * For a panel being resized to (finCs, finRs) at (pcol, prow), returns the list of
 * (panelId, newCol, newRow) for every panel that must be displaced to make room.
 * Panels are moved to the nearest free cell outside the resized footprint.
 */
private fun panelResizePushFor(
    resizePanelId : Long,
    pcol          : Int, prow  : Int,
    finCs         : Int, finRs : Int,
    panels        : List<com.eumeter.app.domain.model.PanelWithMetrics>,
): List<Triple<Long, Int, Int>> {
    val G = com.eumeter.app.ui.components.grid.GRID_COLUMNS
    val overlapping = panels.filter { p ->
        if (p.panel.id == resizePanelId) return@filter false
        val cp = pcol < p.panel.gridCol + p.panel.gridColSpan && pcol + finCs > p.panel.gridCol
        val rp = prow < p.panel.gridRow + p.panel.gridRowSpan && prow + finRs > p.panel.gridRow
        cp && rp
    }
    if (overlapping.isEmpty()) return emptyList()

    // Build occupied set: all panels except the resized one and those being displaced.
    val occupied = mutableSetOf<Pair<Int, Int>>()
    panels.forEach { p ->
        if (p.panel.id == resizePanelId) return@forEach
        if (overlapping.any { it.panel.id == p.panel.id }) return@forEach
        for (r in 0 until p.panel.gridRowSpan)
            for (c in 0 until p.panel.gridColSpan)
                occupied.add((p.panel.gridCol + c) to (p.panel.gridRow + r))
    }
    // Reserve the resized panel's new footprint.
    for (r in 0 until finRs) for (c in 0 until finCs) occupied.add((pcol + c) to (prow + r))

    val result = mutableListOf<Triple<Long, Int, Int>>()
    overlapping.forEach { pwm ->
        val p  = pwm.panel
        val cs = p.gridColSpan; val rs = p.gridRowSpan
        var bestDist = Int.MAX_VALUE
        var freeCol = 0; var freeRow = 0
        for (row in 0..999) {
            for (col in 0..(G - cs)) {
                val fits = (0 until rs).all { dr -> (0 until cs).all { dc -> ((col + dc) to (row + dr)) !in occupied } }
                if (fits) {
                    val dist = kotlin.math.abs(col - p.gridCol) + kotlin.math.abs(row - p.gridRow)
                    if (dist < bestDist) { bestDist = dist; freeCol = col; freeRow = row }
                }
            }
            if (row - p.gridRow > bestDist) break
        }
        result.add(Triple(p.id, freeCol, freeRow))
        // Mark the displaced panel's new position as occupied for subsequent pushes.
        for (r in 0 until rs) for (c in 0 until cs) occupied.add((freeCol + c) to (freeRow + r))
    }
    return result
}

// ── Edit-mode folder popup ────────────────────────────────────────────────────────────────────
// Appears anchored below a compound panel when it is tapped in edit mode.
// Each row: drag handle (free drag — Y reorders, sideways extracts) + tap ↗ button to extract.
// No scrim — tapping anywhere outside closes it (gesture surface handles that).
@Composable
private fun EditFolderPopup(
    pwm              : PanelWithMetrics,
    onClose          : () -> Unit,
    onExtract        : (metricId: Long) -> Unit,
    onEditMetric     : (metricId: Long) -> Unit = {},
    onViewMetricLog  : (metricId: Long) -> Unit = {},
    onReorderFolderItems: (metricPositions: List<Pair<Long, Int>>, childPositions: List<Pair<Long, Int>>) -> Unit = { _, _ -> },
    onAddMetric      : () -> Unit = {},
    showBack         : Boolean = false,
    onBack           : () -> Unit = {},
    onOpenChildPanel : (panelId: Long) -> Unit = {},
    onDetachChild    : (childId: Long) -> Unit = {},
    onEditChildPanel : (panelId: Long) -> Unit = {},
    modifier         : Modifier = Modifier,
) {
    // Unified list entry for both metrics and child panels
    data class FolderEntry(val id: Long, val isChild: Boolean, val name: String, val pos: Int)
    var order by remember(pwm.metrics, pwm.childPanels, pwm.metricPositions) {
        val metricEntries = pwm.metrics.map { m ->
            FolderEntry(m.id, false, m.label(), pwm.metricPositions[m.id] ?: 0)
        }
        val childEntries = pwm.childPanels.map { c ->
            val childName = runCatching {
                org.json.JSONObject(c.panel.displayConfig).optString("panelName", "")
            }.getOrDefault("").ifBlank { c.metrics.firstOrNull()?.label() ?: "Panel" }
            FolderEntry(c.panel.id, true, childName, c.panel.positionInParent)
        }
        mutableStateOf((metricEntries + childEntries).sortedBy { it.pos })
    }
    var dragIndex    by remember { mutableStateOf(-1) }
    var dragOffsetX  by remember { mutableStateOf(0f) }
    var dragOffsetY  by remember { mutableStateOf(0f) }
    var itemHeightPx by remember { mutableStateOf(56f) }
    var popupWidthPx by remember { mutableStateOf(1f) }

    // NB: deliberately NOT using `Surface` here — Surface clips content to its
    // shape, which would hide a dragged row the moment it leaves the popup bounds
    // (the detach-out affordance). Box with shadow(clip = false) + background
    // gives the same visual but lets the dragged row stay fully opaque while
    // flying outside the container.
    val popupShape = MaterialTheme.shapes.medium
    Box(
        modifier = modifier
            .onSizeChanged { popupWidthPx = it.width.toFloat() }
            .shadow(elevation = 8.dp, shape = popupShape, clip = false)
            .background(color = MaterialTheme.colorScheme.surfaceContainerHigh, shape = popupShape)
            // Consume all pointer events so taps inside don't fall through to the
            // gesture surface (which would close the folder).
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false).also { it.consume() }
                }
            },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
        ) {
            if (showBack) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth().padding(bottom = 4.dp),
                ) {
                    IconButton(onClick = onBack, modifier = Modifier.size(32.dp)) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back", modifier = Modifier.size(16.dp))
                    }
                    val panelName = runCatching {
                        org.json.JSONObject(pwm.panel.displayConfig).optString("panelName", "")
                    }.getOrDefault("")
                    Text(
                        text  = panelName.ifBlank { "Nested panel" },
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
            Text(
                text     = "Panel contents",
                style    = MaterialTheme.typography.labelMedium,
                color    = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(bottom = 2.dp),
            )
            Text(
                text  = "Drag to reorder  ·  drag sideways or tap ↗ to detach",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f),
                modifier = Modifier.padding(bottom = 8.dp),
            )
            order.forEachIndexed { visIndex, entry ->
                val isDragging = dragIndex == visIndex
                // Compute where the dragged row would land and shift others to make room.
                val targetIdx  = if (dragIndex >= 0 && itemHeightPx > 0)
                    (dragIndex + (dragOffsetY / itemHeightPx).toInt()).coerceIn(0, order.size - 1)
                else -1
                val shiftY = if (!isDragging && dragIndex >= 0 && itemHeightPx > 0) {
                    when {
                        dragIndex < visIndex && visIndex <= targetIdx -> -itemHeightPx
                        dragIndex > visIndex && visIndex >= targetIdx ->  itemHeightPx
                        else -> 0f
                    }
                } else 0f
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .onSizeChanged { itemHeightPx = it.height.toFloat() }
                        .graphicsLayer {
                            translationX    = if (isDragging) dragOffsetX else 0f
                            translationY    = if (isDragging) dragOffsetY else shiftY
                            shadowElevation = if (isDragging) 8f else 0f
                        }
                        .zIndex(if (isDragging) 1f else 0f)
                        .padding(vertical = 6.dp)
                        .let { if (entry.isChild) it.clickable { onOpenChildPanel(entry.id) } else it },
                ) {
                    // Visual accent bar distinguishes child-panel rows from metric rows
                    if (entry.isChild) {
                        Box(
                            modifier = Modifier
                                .width(3.dp)
                                .height(20.dp)
                                .background(
                                    color = MaterialTheme.colorScheme.secondary.copy(alpha = 0.7f),
                                    shape = MaterialTheme.shapes.extraSmall,
                                ),
                        )
                        Spacer(Modifier.width(6.dp))
                    }
                    Text(
                        text     = entry.name,
                        style    = MaterialTheme.typography.bodyMedium,
                        // Box.background() (no Surface) means LocalContentColor stays
                        // at the default (Color.Black). Forcing white keeps the name
                        // readable on the folder background AND on the homescreen
                        // scrim when this row is dragged sideways out of the popup.
                        color    = Color.White,
                        modifier = Modifier.weight(1f),
                    )
                    // History icon — metrics only: jump to this metric's entries in the log
                    if (!entry.isChild) {
                        IconButton(
                            onClick  = { onViewMetricLog(entry.id) },
                            modifier = Modifier.size(32.dp),
                        ) {
                            Icon(
                                imageVector        = Icons.Outlined.History,
                                contentDescription = "View entries in log",
                                tint               = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier           = Modifier.size(18.dp),
                            )
                        }
                    }
                    // Gear icon — for metrics: opens metric editor; for child panels: opens panel settings
                    IconButton(
                        onClick  = { if (entry.isChild) onEditChildPanel(entry.id) else onEditMetric(entry.id) },
                        modifier = Modifier.size(32.dp),
                    ) {
                        Icon(
                            imageVector        = Icons.Outlined.Settings,
                            contentDescription = if (entry.isChild) "Panel settings" else "Edit metric",
                            tint               = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier           = Modifier.size(16.dp),
                        )
                    }
                    // Tap to detach / extract
                    if (order.size > 1) {
                        IconButton(
                            onClick  = { if (entry.isChild) onDetachChild(entry.id) else onExtract(entry.id) },
                            modifier = Modifier.size(32.dp),
                        ) {
                            Icon(
                                imageVector        = Icons.Outlined.OpenInNew,
                                contentDescription = "Detach to own panel",
                                tint               = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier           = Modifier.size(16.dp),
                            )
                        }
                    }
                    // Drag handle — free drag: Y reorders, wide-X extracts/detaches
                    Icon(
                        imageVector        = Icons.Outlined.DragHandle,
                        contentDescription = "Drag to reorder; drag sideways to detach",
                        tint               = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier           = Modifier
                            .size(24.dp)
                            .pointerInput(visIndex, entry.id) {
                                detectDragGestures(
                                    onDragStart  = {
                                        dragIndex = visIndex
                                        dragOffsetX = 0f; dragOffsetY = 0f
                                    },
                                    onDrag = { _, delta ->
                                        dragOffsetX += delta.x
                                        dragOffsetY += delta.y
                                    },
                                    onDragEnd = {
                                        if (abs(dragOffsetX) > popupWidthPx * 0.35f && order.size > 1) {
                                            // Sideways — detach/extract
                                            if (entry.isChild) onDetachChild(entry.id) else onExtract(entry.id)
                                        } else {
                                            // Vertical drop — reorder
                                            val tgt = (dragIndex + (dragOffsetY / itemHeightPx).toInt())
                                                .coerceIn(0, order.size - 1)
                                            val newOrder = order.toMutableList().also { m ->
                                                val item = m.removeAt(dragIndex)
                                                m.add(tgt, item)
                                            }
                                            order = newOrder
                                            val metricPositions = newOrder.mapIndexedNotNull { idx, e ->
                                                if (!e.isChild) Pair(e.id, idx) else null
                                            }
                                            val childPositions = newOrder.mapIndexedNotNull { idx, e ->
                                                if (e.isChild) Pair(e.id, idx) else null
                                            }
                                            onReorderFolderItems(metricPositions, childPositions)
                                        }
                                        dragIndex = -1; dragOffsetX = 0f; dragOffsetY = 0f
                                    },
                                    onDragCancel = {
                                        dragIndex = -1; dragOffsetX = 0f; dragOffsetY = 0f
                                    },
                                )
                            },
                    )
                }
            }
            HorizontalDivider(modifier = Modifier.padding(top = 8.dp, bottom = 4.dp))
            Row(
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment     = Alignment.CenterVertically,
                modifier              = Modifier.fillMaxWidth(),
            ) {
                TextButton(onClick = onAddMetric) { Text("+ Add metric") }
                TextButton(onClick = onClose) { Text("Close") }
            }
        }
    }
}
