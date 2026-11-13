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
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.MeetingRoom
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.AddHome
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.MenuAnchorType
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
import androidx.compose.material3.MultiChoiceSegmentedButtonRow
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.Switch
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.eumeter.app.domain.model.Metric
import com.eumeter.app.ui.components.TagPickerSection
import com.eumeter.app.ui.screens.settings.SettingsViewModel
import com.eumeter.app.ui.screens.settings.TagsManageContent
import com.eumeter.app.ui.screens.survey.SurveysManageContent
import com.eumeter.ui.util.TimerEditItem
import com.eumeter.app.ui.label
import com.eumeter.app.ui.util.timerSoundOptions
import kotlinx.coroutines.launch

/**
 * The manage hub: one obvious place for everything you administer — Metrics,
 * Surveys, and Tags as top-level sections. [initialSection] lets entry points
 * (home gear menu items) land directly on the right section.
 */
@Composable
fun ManageScreen(
    onBack: () -> Unit,
    onCreateMetric: () -> Unit,
    onEditMetric: (Long) -> Unit,
    onCreateSurvey: () -> Unit = {},
    onEditSurvey: (Long) -> Unit = {},
    onTakeSurvey: (Long) -> Unit = {},
    initialSection: String = "metrics",
    viewModel: ManageViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val metricIdsWithPanels by viewModel.metricIdsWithPanels.collectAsStateWithLifecycle()
    var selectedTab by remember { mutableStateOf(1) }
    var pendingDeleteMetric by remember { mutableStateOf<Metric?>(null) }

    val sections = listOf("metrics" to "Metrics", "surveys" to "Surveys", "rooms" to "Rooms", "tags" to "Tags")
    var section by rememberSaveable {
        mutableStateOf(if (sections.any { it.first == initialSection }) initialSection else "metrics")
    }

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
                text     = "Manage",
                style    = MaterialTheme.typography.titleLarge,
                modifier = Modifier.weight(1f),
            )
            if (section == "metrics") {
                IconButton(onClick = onCreateMetric) {
                    Icon(Icons.Outlined.Add, contentDescription = "Add metric")
                }
            }
        }

        // ── Section tabs: Metrics / Surveys / Tags ────────────────────────
        TabRow(selectedTabIndex = sections.indexOfFirst { it.first == section }.coerceAtLeast(0)) {
            sections.forEach { (key, label) ->
                Tab(
                    selected = section == key,
                    onClick  = { section = key },
                    text     = { Text(label) },
                )
            }
        }

        when (section) {
            "surveys" -> {
                SurveysManageContent(
                    onCreateSurvey = onCreateSurvey,
                    onEditSurvey   = onEditSurvey,
                    onTakeSurvey   = onTakeSurvey,
                )
                return@Column
            }
            "rooms" -> {
                RoomsManageContent()
                return@Column
            }
            "tags" -> {
                TagsManageContent()
                return@Column
            }
        }

        // ── Metrics section ───────────────────────────────────────────────
        Spacer(Modifier.height(4.dp))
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
                // STANDING NOTES ARE NOT METRICS HERE (Jim). They are
                // filed in cabinets and drawers — that is where they are
                // found, opened, renamed, moved and archived. Listing every
                // note beside the numbers made this list unusable the moment
                // a vault came in, and said the opposite of what the cabinet
                // spec says about where notes live.
                val metrics = state.metrics.filter { !it.inputType.isNoteLike }
                val displayedMetrics = when (selectedTab) {
                    1    -> metrics.filter { !it.isArchived }
                    2    -> metrics.filter { it.isArchived }
                    else -> metrics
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
                                onDeleteRequest = { pendingDeleteMetric = metric },
                            )
                            HorizontalDivider()
                        }
                    }
                }
            }
        }
    }

    // ── Permanent delete confirmation ─────────────────────────────────────────
    pendingDeleteMetric?.let { metric ->
        AlertDialog(
            onDismissRequest = { pendingDeleteMetric = null },
            title   = { Text("Delete \"${metric.label()}\"?") },
            text    = { Text("This will permanently delete the metric and all its entries. This cannot be undone.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.deleteMetricPermanently(metric)
                        pendingDeleteMetric = null
                    },
                ) { Text("Delete", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeleteMetric = null }) { Text("Cancel") }
            },
        )
    }
}

@Composable
private fun MetricListItem(
    metric: Metric,
    hasPanel: Boolean,
    onEdit: () -> Unit,
    onToggleArchive: () -> Unit,
    onAddToHome: () -> Unit,
    onDeleteRequest: () -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier          = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text  = metric.label(),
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
        if (metric.isArchived) {
            IconButton(onClick = onDeleteRequest) {
                Icon(
                    imageVector        = Icons.Outlined.Delete,
                    contentDescription = "Delete permanently",
                    tint               = MaterialTheme.colorScheme.error,
                )
            }
        }
    }
}

// Full metric edit screen — shares CreateMetricUiState shape with MetricDetailViewModel
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MetricDetailScreen(
    metricId: Long,
    onBack: () -> Unit,
    onViewLog: (Long) -> Unit = {},
    viewModel: MetricDetailViewModel = hiltViewModel(),
) {
    val state           by viewModel.uiState.collectAsStateWithLifecycle()
    val saveFocus = androidx.compose.ui.platform.LocalFocusManager.current
    val availableTagNames by viewModel.availableTagNames.collectAsStateWithLifecycle()
    val availableSurveys  by viewModel.availableSurveys.collectAsStateWithLifecycle()
    val hasEntries        by viewModel.hasEntries.collectAsStateWithLifecycle()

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
                                    // Commit a typed time first — see the Save button.
                                    saveFocus.clearFocus()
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

        // An alarm's name is optional and sits behind its "More"; a single
        // reminder is named by its own words.
        if (state.inputType != Metric.InputType.ALARM && !state.isSingleReminder) {
            OutlinedTextField(
                value         = state.name,
                onValueChange = { viewModel.update { copy(name = it) } },
                label         = { Text("Name") },
                singleLine    = true,
                modifier      = Modifier.fillMaxWidth(),
                isError       = state.error != null && state.name.isBlank(),
            )
            Spacer(Modifier.height(12.dp))
        }

        // WHERE THE NOTE LIVES, changeable from here without opening it
        // (MetricDetailViewModel: filing). Notes and to-dos only.
        if (state.inputType.isNoteLike) {
            val filedIn by viewModel.filedIn.collectAsStateWithLifecycle()
            val fileDests by viewModel.fileDestinations.collectAsStateWithLifecycle()
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = "Filed in " + (filedIn ?: "\u2026"),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = { viewModel.openFileIn() }) { Text("Change\u2026") }
            }
            fileDests?.let { dests ->
                com.eumeter.ui.cabinet.WindowDestinationDialog(
                    title = "File in\u2026",
                    destinations = dests,
                    blurb = "Now in ${filedIn ?: "Home"}. Its panel moves with it; any windows stay where they are.",
                    newDrawerHint = "name a cabinet to make",
                    onPick = { d -> viewModel.fileAt(d.key) },
                    onPickNewDrawer = { parent, name -> viewModel.fileAt(parent.key, name) },
                    onDismiss = { viewModel.closeFileIn() },
                )
            }
            Spacer(Modifier.height(4.dp))
        }

        // Jump straight to this metric's entries in the log — the quickest
        // route from a home panel's edit view to its data.
        if (hasEntries) {
            TextButton(onClick = { onViewLog(metricId) }) {
                Text("View data →")
            }
            Spacer(Modifier.height(4.dp))
        }

        // Text-family types (Text Entry / Multiple Choice / Standing Note) all
        // store the same data underneath, so they stay switchable even after
        // entries exist — the entries carry over untouched and the switch is
        // recorded in the metric's history. Everything else locks once data
        // is collected (the storage genuinely differs).
        val textFamily = setOf(
            Metric.InputType.STRING,
            Metric.InputType.MULTIPLE_CHOICE,
            Metric.InputType.NOTE,
            Metric.InputType.TODO,
        )
        if (hasEntries && state.inputType in textFamily) {
            var typeSwitchExpanded by remember { mutableStateOf(false) }
            ExposedDropdownMenuBox(
                expanded         = typeSwitchExpanded,
                onExpandedChange = { typeSwitchExpanded = it },
            ) {
                OutlinedTextField(
                    value          = state.inputType.displayName,
                    onValueChange  = {},
                    readOnly       = true,
                    label          = { Text("Type") },
                    supportingText = { Text("Text-based types are interchangeable — your entries carry over, and the switch is recorded in this metric's history.") },
                    trailingIcon   = { ExposedDropdownMenuDefaults.TrailingIcon(typeSwitchExpanded) },
                    modifier       = Modifier.menuAnchor(MenuAnchorType.PrimaryNotEditable).fillMaxWidth(),
                )
                ExposedDropdownMenu(
                    expanded         = typeSwitchExpanded,
                    onDismissRequest = { typeSwitchExpanded = false },
                ) {
                    textFamily.forEach { type ->
                        DropdownMenuItem(
                            text    = { Text(type.displayName) },
                            onClick = {
                                viewModel.update {
                                    if (inputType == type) this
                                    else copy(inputType = type).withTypeDefaults()
                                }
                                typeSwitchExpanded = false
                            },
                        )
                    }
                }
            }
        } else if (hasEntries) {
            OutlinedTextField(
                value          = state.inputType.displayName,
                onValueChange  = {},
                readOnly       = true,
                enabled        = false,
                label          = { Text("Type") },
                supportingText = { Text("This type can't be changed after data is collected — its storage differs from other types") },
                modifier       = Modifier.fillMaxWidth(),
            )
        } else {
            var typeMenuExpanded by remember { mutableStateOf(false) }
            ExposedDropdownMenuBox(
                expanded         = typeMenuExpanded,
                onExpandedChange = { typeMenuExpanded = it },
            ) {
                OutlinedTextField(
                    value         = state.inputType.displayName,
                    onValueChange = {},
                    readOnly      = true,
                    label         = { Text("Type") },
                    trailingIcon  = { ExposedDropdownMenuDefaults.TrailingIcon(typeMenuExpanded) },
                    modifier      = Modifier.menuAnchor(MenuAnchorType.PrimaryNotEditable).fillMaxWidth(),
                )
                ExposedDropdownMenu(
                    expanded         = typeMenuExpanded,
                    onDismissRequest = { typeMenuExpanded = false },
                ) {
                    Metric.InputType.entries
                        .filter { it != Metric.InputType.INTEGER }
                        .forEach { type ->
                            DropdownMenuItem(
                                text    = { Text(type.displayName) },
                                onClick = {
                                    viewModel.update {
                                        if (inputType == type) this
                                        else copy(inputType = type).withTypeDefaults()
                                    }
                                    typeMenuExpanded = false
                                },
                            )
                        }
                }
            }
        }

        Spacer(Modifier.height(12.dp))

        // Delegate type-specific fields to the same composable used by CreateMetricScreen
        // (unit lives inside that composable, scoped to numeric types only)
        MetricTypeFields(
            onCreateTag      = { viewModel.addTag(it) },
            state            = state,
            onUpdate         = viewModel::update,
            roomHex          = viewModel.roomColorHex.collectAsStateWithLifecycle().value,
            availableTags    = availableTagNames,
            availableSurveys = availableSurveys,
        )

        state.error?.let { err ->
            Spacer(Modifier.height(8.dp))
            Text(err, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        }

        Spacer(Modifier.height(24.dp))

        // Rooms have no "current value" — the door is an entrance, not a readout.
        if (state.inputType != Metric.InputType.ROOM) {
        Row(
            modifier             = Modifier.fillMaxWidth().padding(vertical = 4.dp),
            verticalAlignment    = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                if (state.inputType.isNoteLike) "Show note preview" else "Show current value",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Switch(
                checked         = state.showValue,
                onCheckedChange = { viewModel.update { copy(showValue = it) } },
            )
        }
        }

        Spacer(Modifier.height(16.dp))

        FilledTonalButton(
            // A TYPED TIME COUNTS ON SAVE. The quiet time and day fields commit
            // when they lose focus, and a tap on a button does not take focus
            // on a phone: "5pm" then Save stored a reminder with no time,
            // which never fires (Jim, 2026-10-02). Clearing focus first
            // commits whatever is typed, synchronously, before save() reads it.
            onClick  = { saveFocus.clearFocus(); viewModel.save() },
            enabled  = !state.isSaving,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(if (state.isSaving) "Saving…" else "Save Changes")
        }
        Spacer(Modifier.height(96.dp))
    }
}

// SegmentedSelector / TimePickerField / AlarmScheduleFields live in
// :ui-core (ui/time/ScheduleFields.kt) so the reminder manager and the
// desktop editor draw the SAME controls; these names stay for the callers.
@Composable
internal fun <T> SegmentedSelector(
    label   : String?,
    options : List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit,
) = com.eumeter.ui.time.SegmentedSelector(label, options, selected, onSelect)

@Composable
internal fun TimePickerField(
    label   : String?,
    value   : String,          // "HH:mm"
    onChange: (String) -> Unit,
) = com.eumeter.ui.time.TimePickerField(label, value, onChange)

/**
 * Quiet entry point for goal configuration: goals are always available but
 * never demand attention — a small button until the user opts in.
 */
@Composable
internal fun AddGoalButton(onClick: () -> Unit) {
    TextButton(onClick = onClick, contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp)) {
        Text(
            text  = "+ Add goal",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.8f),
        )
    }
}

/**
 * The goal machinery shared by NUMERIC, INTEGER and DURATION metrics.
 * [valueLabel] renames the threshold field for value domains that aren't bare
 * numbers (durations enter minutes; storage converts).
 */
@Composable
internal fun NumericGoalFields(
    state     : CreateMetricUiState,
    onUpdate  : (CreateMetricUiState.() -> CreateMetricUiState) -> Unit,
    valueLabel: String = "Target value",
) {
    if (state.numericGoalType == "none") {
        AddGoalButton { onUpdate { copy(numericGoalType = "threshold") } }
        return
    }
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
            label         = { Text(if (state.numericGoalType == "count") "Target entries" else valueLabel) },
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
}

/**
 * Type-specific fields for timer metrics.
 *
 * Mode selector (stopwatch vs. countdown), countdown duration list, and
 * completion-sound picker.
 */
@Composable
internal fun TimerTypeFields(
    state   : CreateMetricUiState,
    onUpdate: (CreateMetricUiState.() -> CreateMetricUiState) -> Unit,
) {
    val hasStopwatch = state.timerPresets.any { it.type == "stopwatch" }
    val hasCountdown = state.timerPresets.any { it.type == "countdown" }
    val countdownPresets = state.timerPresets.filter { it.type == "countdown" && it.minutes > 0 }

    // ── Capture options: independent toggles — one, both, or neither.
    //    Typing a duration in is always available on the panel. ──
    Text(
        text  = "Capture options",
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Spacer(Modifier.height(4.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(
            selected = hasStopwatch,
            onClick  = {
                onUpdate {
                    copy(timerPresets = if (hasStopwatch)
                        timerPresets.filter { it.type != "stopwatch" }
                    else
                        listOf(TimerEditItem("stopwatch", 0)) + timerPresets)
                }
            },
            label = { Text("Stopwatch") },
        )
        FilterChip(
            selected = hasCountdown,
            onClick  = {
                onUpdate {
                    copy(timerPresets = if (hasCountdown)
                        timerPresets.filter { it.type != "countdown" }
                    else
                        // Marker item (no length): countdown on, no presets —
                        // the panel offers a custom length each time.
                        timerPresets + TimerEditItem("countdown", 0))
                }
            },
            label = { Text("Countdown") },
        )
    }
    Text(
        text  = "Typing a duration in is always available — clocks are optional.",
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
    )

    // ── Countdown presets — optional; none = custom length each time ──
    if (hasCountdown) {
        Spacer(Modifier.height(6.dp))
        if (countdownPresets.isEmpty()) {
            Text(
                text  = "No presets — the panel asks for a length each time. Add presets for one-tap starts.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
            )
            Spacer(Modifier.height(4.dp))
        }
        state.timerPresets.forEachIndexed { index, item ->
            if (item.type != "countdown" || item.minutes <= 0) return@forEachIndexed
            Row(
                modifier          = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedTextField(
                    value         = item.minutes.toString(),
                    onValueChange = { v ->
                        val mins = v.toIntOrNull() ?: item.minutes
                        onUpdate {
                            copy(timerPresets = timerPresets.toMutableList().also {
                                it[index] = item.copy(minutes = mins)
                            })
                        }
                    },
                    label      = { Text("Preset (minutes)") },
                    singleLine = true,
                    modifier   = Modifier.weight(1f),
                )
                IconButton(onClick = {
                    onUpdate {
                        val newList = timerPresets.toMutableList().also { it.removeAt(index) }
                        // Keep the countdown toggle on via a marker when the
                        // last preset goes — removing a preset is not opting
                        // out of countdowns.
                        copy(timerPresets = if (newList.none { p -> p.type == "countdown" })
                            newList + TimerEditItem("countdown", 0) else newList)
                    }
                }) {
                    Icon(Icons.Outlined.Close, contentDescription = "Remove")
                }
            }
            Spacer(Modifier.height(4.dp))
        }
        FilledTonalButton(
            onClick = {
                onUpdate {
                    // Cheap next-length guess: multiples of the first preset
                    // (5 → 10 → 15 …); 5 when starting fresh.
                    val presets = timerPresets.filter { it.type == "countdown" && it.minutes > 0 }
                    val next = if (presets.isEmpty()) 5 else presets.first().minutes * (presets.size + 1)
                    copy(timerPresets = timerPresets + TimerEditItem("countdown", next))
                }
            },
        ) {
            Icon(Icons.Outlined.Add, contentDescription = null)
            Spacer(Modifier.width(4.dp))
            Text("Add preset")
        }
        Spacer(Modifier.height(8.dp))
        SegmentedSelector(
            label    = "Completion sound",
            options  = timerSoundOptions,
            selected = state.timerSound,
            onSelect = { onUpdate { copy(timerSound = it) } },
        )
    }
}

/**
 * Type-specific fields for REMINDER metrics: the managed list, one block
 * per reminder — its text, its arm switch, and the shared schedule editor.
 * No sound picker and no message field: a reminder IS its text, and it
 * makes whatever noise the device's notification rules allow.
 */
@Composable
internal fun ReminderTypeFields(
    state   : CreateMetricUiState,
    onUpdate: (CreateMetricUiState.() -> CreateMetricUiState) -> Unit,
) {
    Spacer(Modifier.height(4.dp))
    Text(
        text  = "Notifications only — never rings. Your device's sound and " +
            "Do-Not-Disturb rules decide how each one arrives.",
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Spacer(Modifier.height(8.dp))
    // BOTH kinds are valid: ONE reminder (the panel is it — a one-off or a
    // cycle, tap to arm) or a MANAGER (a set behind one door, tap to open).
    val single = state.reminderMode != "manager"
    SegmentedSelector(
        label    = "Kind",
        options  = listOf("single" to "Single reminder", "manager" to "Reminder manager"),
        selected = if (single) "single" else "manager",
        // A SINGLE reminder needs its one item (the panel IS it); a manager
        // starts as an empty list — nothing is force-fed (Jim).
        onSelect = { onUpdate { copy(reminderMode = it, reminderItems = if (it == "single") reminderItems.ifEmpty { listOf(com.eumeter.ui.util.ReminderEditItem()) } else reminderItems) } },
    )
    Text(
        text  = if (single) "The panel is this one reminder — tap it to arm or disarm; long-press to edit."
                else "The panel is the door to a set — tap it to open the manager and add, edit or arm each reminder.",
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
    )
    Spacer(Modifier.height(8.dp))
    // SETTINGS ARE NOT THE MANAGER (Jim, 2026-09-23): a manager's set is
    // added, edited and armed in the manager the panel opens — these are
    // the panel's settings, like every other metric's. Only a SINGLE
    // reminder, which has no manager, is edited here.
    val shown = if (single) state.reminderItems.take(1) else emptyList()
    shown.forEachIndexed { index, item ->
        fun updateItem(
            block: com.eumeter.ui.util.ReminderEditItem.() -> com.eumeter.ui.util.ReminderEditItem,
        ) {
            onUpdate {
                // getOrNull: an in-flight IME commit can land after an
                // earlier row was removed — indexing then threw.
                if (reminderItems.getOrNull(index) == null) this
                else copy(reminderItems = reminderItems.toMutableList().also { it[index] = it[index].block() })
            }
        }
        // ONE THING, ONE FIELD (Jim, 2026-10-01: "why need a name and
        // reminder name, it's just one"): the words are the message and the
        // panel's name; left empty, it is called after its time. The
        // switch lives on the panel — a tap arms it — not here.
        OutlinedTextField(
            value         = item.text,
            onValueChange = { v -> updateItem { copy(text = v) } },
            label         = { Text("Reminder") },
            placeholder   = { Text("Optional — the time names it otherwise") },
            singleLine    = true,
            modifier      = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(6.dp))
        // Main time plus any extra times for the same text — the shared editor.
        com.eumeter.ui.reminder.ReminderTimesFields(item = item, verb = "reminds") { block ->
            updateItem { block() }
        }
        // ONCE IT HAS PASSED, THE PANEL GOES — a one-off that has fired,
        // with nothing coming up, takes its panel with it; the firing stays
        // in the record. Always in view (Jim, 2026-10-02: "should be
        // shown automatically, not only if you hit More").
        Spacer(Modifier.height(4.dp))
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Text(
                "Remove the panel once it has passed",
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.weight(1f),
            )
            androidx.compose.material3.Switch(
                checked = state.reminderClearWhenPassed,
                onCheckedChange = { on -> onUpdate { copy(reminderClearWhenPassed = on) } },
            )
        }
        Spacer(Modifier.height(12.dp))
    }
}

@Composable
internal fun AlarmScheduleFields(
    item      : com.eumeter.ui.util.AlarmEditItem,
    verb      : String,
    updateItem: (com.eumeter.ui.util.AlarmEditItem.() -> com.eumeter.ui.util.AlarmEditItem) -> Unit,
) = com.eumeter.ui.time.AlarmScheduleFields(item, verb, updateItem)

/**
 * Type-specific fields for alarm metrics — the QUICK ALARM (Jim,
 * 2026-09-23, 10-02): an optional name, the time with its repeat, and
 * snooze in view; message and ring sound behind the time's "More", each
 * with a ✕ that clears it and puts it back there.
 */
@Composable
internal fun AlarmTypeFields(
    state   : CreateMetricUiState,
    onUpdate: (CreateMetricUiState.() -> CreateMetricUiState) -> Unit,
) {
    // NAME AND SNOOZE ARE IN VIEW (Jim, 2026-10-02: a hidden name read
    // as "names aren't possible", and snooze is not a rarity). The message
    // and the sound come from More, and each carries a ✕ that clears it and
    // puts it back there — nothing More opens is out of reach afterwards.
    var revealed by remember {
        mutableStateOf(buildSet {
            if (state.alarmMessage.isNotBlank()) add("message")
            if (state.alarmSound.isNotBlank()) add("sound")
        })
    }
    val more = listOf("message" to "Message on ring", "sound" to "Ring sound")
        .filter { it.first !in revealed }
        .map { (key, label) -> label to { revealed = revealed + key } }
    // The automatic name is not a name the person gave: the field shows it empty.
    val autoNamed = state.name.isBlank() ||
        com.eumeter.ui.time.isAutoAlarmNameFor(state.name, com.eumeter.ui.util.firstAlarmTime(state.alarmItems))
    Spacer(Modifier.height(4.dp))
    OutlinedTextField(
        value         = if (autoNamed) "" else state.name,
        onValueChange = { v -> onUpdate { copy(name = v) } },
        label         = { Text("Name (optional)") },
        placeholder   = { Text("The time names it otherwise") },
        singleLine    = true,
        modifier      = Modifier.fillMaxWidth(),
    )
    Spacer(Modifier.height(8.dp))
    com.eumeter.ui.time.AlarmTimesFields(
        items  = state.alarmItems,
        update = { items -> onUpdate { copy(alarmItems = items) } },
        extras = more,
    )

    if ("message" in revealed) {
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            OutlinedTextField(
                value         = state.alarmMessage,
                onValueChange = { v -> onUpdate { copy(alarmMessage = v) } },
                label         = { Text("Message on ring") },
                singleLine    = true,
                modifier      = Modifier.weight(1f),
            )
            IconButton(onClick = { revealed = revealed - "message"; onUpdate { copy(alarmMessage = "") } }) {
                Icon(Icons.Outlined.Close, contentDescription = "No message")
            }
        }
    }

    // ── Ring sound: system alarm-sound library + custom file ────────────────
    if ("sound" in revealed) {
    Spacer(Modifier.height(4.dp))
    val soundContext = androidx.compose.ui.platform.LocalContext.current
    val systemSounds = remember { com.eumeter.app.data.time.AlarmSounds.library(soundContext) }
    val customSoundPicker = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            runCatching {
                soundContext.contentResolver.takePersistableUriPermission(
                    uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION,
                )
            }
            onUpdate { copy(alarmSound = uri.toString()) }
        }
    }
    var soundMenuOpen by remember { mutableStateOf(false) }
    val currentSoundName = remember(state.alarmSound) {
        if (state.alarmSound.isBlank()) "Random"
        else if (state.alarmSound == com.eumeter.app.data.time.AlarmSounds.SYSTEM) "Phone's default alarm"
        else systemSounds.firstOrNull { it.second == state.alarmSound }?.first
            ?: runCatching {
                android.media.RingtoneManager.getRingtone(soundContext, android.net.Uri.parse(state.alarmSound))
                    ?.getTitle(soundContext)
            }.getOrNull() ?: "Custom sound"
    }
    Row(
        modifier          = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text  = "Ring sound",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.weight(1f))
        Box {
            TextButton(onClick = { soundMenuOpen = true }) { Text(currentSoundName) }
            DropdownMenu(
                expanded         = soundMenuOpen,
                onDismissRequest = {
                    soundMenuOpen = false
                    com.eumeter.app.data.time.AlarmSoundPlayer.stop()
                },
            ) {
                // RANDOM FIRST — the default: a different alarm sound every
                // ring. The preview plays one of them.
                DropdownMenuItem(
                    text    = { Text("Random") },
                    onClick = {
                        onUpdate { copy(alarmSound = com.eumeter.app.data.time.AlarmSounds.RANDOM) }
                        com.eumeter.app.data.time.AlarmSoundPlayer.play(soundContext, systemSounds.randomOrNull()?.second)
                    },
                )
                DropdownMenuItem(
                    text    = { Text("Phone's default alarm") },
                    onClick = {
                        onUpdate { copy(alarmSound = com.eumeter.app.data.time.AlarmSounds.SYSTEM) }
                        // Preview exactly what the ring will do — alarm stream and all.
                        com.eumeter.app.data.time.AlarmSoundPlayer.play(soundContext, null)
                    },
                )
                systemSounds.forEach { (title, uri) ->
                    DropdownMenuItem(
                        text    = { Text(title) },
                        onClick = {
                            onUpdate { copy(alarmSound = uri) }
                            com.eumeter.app.data.time.AlarmSoundPlayer.play(soundContext, uri)
                        },
                    )
                }
                DropdownMenuItem(
                    text    = { Text("Custom file…") },
                    onClick = {
                        soundMenuOpen = false
                        customSoundPicker.launch(arrayOf("audio/*"))
                    },
                )
            }
        }
        // Back to the default (random), and the sound back into More.
        IconButton(onClick = { revealed = revealed - "sound"; onUpdate { copy(alarmSound = "") } }) {
            Icon(Icons.Outlined.Close, contentDescription = "Back to the default sound")
        }
    }
    }

    // ── Snooze: its own switch; the minutes are typed freely ─────────────
    // The switch used to BE "is the field non-blank", so clearing the
    // default 10 to type your own switched snooze off and hid the field
    // (Jim: "buggy"). The switch is its own state now; the field can be
    // emptied and retyped, and only what is there at save counts.
    run {
        var snoozeOn by remember { mutableStateOf(state.alarmSnooze.isNotBlank()) }
        Spacer(Modifier.height(4.dp))
        Row(
            modifier          = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text  = "Snooze",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.weight(1f))
            Switch(
                checked         = snoozeOn,
                onCheckedChange = { on ->
                    snoozeOn = on
                    onUpdate { copy(alarmSnooze = if (on) alarmSnooze.ifBlank { "10" } else "") }
                },
            )
        }
        if (snoozeOn) {
            OutlinedTextField(
                value         = state.alarmSnooze,
                onValueChange = { v -> onUpdate { copy(alarmSnooze = v) } },
                label         = { Text("Minutes (comma for several)") },
                singleLine    = true,
                modifier      = Modifier.fillMaxWidth(),
            )
        }
        Spacer(Modifier.height(4.dp))
        Text(
            text  = "A ring, its snoozes and the final off (or miss) save as ONE event — snoozes are steps inside it, never separate alarms. Rings sound at alarm volume through silent mode and the lock screen; snoozing never stops the response clock.",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f),
        )
    }
    Spacer(Modifier.height(8.dp))
    Text(
        text  = "Rings the next time the clock reads this. On home: tap to arm or switch off, hold to change the time.",
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
    )
}

/**
 * Shared period/reset controls used by all metric types.
 * [isEvent] = true uses event-centric labels ("Period", "All time") instead of state-centric ones ("Resets", "Never").
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun PeriodResetFields(
    state        : CreateMetricUiState,
    onUpdate     : (CreateMetricUiState.() -> CreateMetricUiState) -> Unit,
    allowRolling : Boolean = true,
    isEvent      : Boolean = false,
    /** Set false when the caller renders its own type-specific caption (standing notes). */
    showHelper   : Boolean = true,
) {
    SegmentedSelector(
        label    = if (isEvent) "Period" else "Resets",
        options  = if (allowRolling) listOf("none" to if (isEvent) "All time" else "Never", "rolling" to "Rolling", "fixed" to "Fixed")
                   else              listOf("none" to if (isEvent) "All time" else "Never", "fixed" to "Fixed"),
        selected = state.resetMode,
        onSelect = { onUpdate { copy(resetMode = it) } },
    )
    if (showHelper) {
        Text(
            text  = when (state.resetMode) {
                "rolling" -> "Rolling: starts fresh a set time after your last entry — a sliding window."
                "fixed"   -> "Fixed: starts fresh on a schedule — daily, weekly or monthly at a time you pick."
                else      -> if (isEvent) "All time: entries simply accumulate — nothing ever resets."
                             else "Never: the value persists until you change it."
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    if (state.resetMode == "rolling") {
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
    } else if (state.resetMode == "fixed") {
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
        val settingsVmReset: SettingsViewModel = hiltViewModel()
        val dayChangeTimeReset by settingsVmReset.dayChangeTime.collectAsStateWithLifecycle()
        Text(
            "Day change time (global): $dayChangeTimeReset — change in Settings",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.7f),
        )
        if (state.fixedPeriodType == "weekly") {
            Spacer(Modifier.height(4.dp))
            val weekDays = listOf(
                "MON" to "Mo", "TUE" to "Tu", "WED" to "We", "THU" to "Th",
                "FRI" to "Fr", "SAT" to "Sa", "SUN" to "Su"
            )
            MultiChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                weekDays.forEachIndexed { i, (value, lbl) ->
                    SegmentedButton(
                        checked         = value in state.fixedPeriodWeekdays,
                        onCheckedChange = {
                            onUpdate {
                                val newDays = if (value in fixedPeriodWeekdays)
                                    (fixedPeriodWeekdays - value).ifEmpty { listOf(value) }
                                else
                                    fixedPeriodWeekdays + value
                                copy(fixedPeriodWeekdays = newDays)
                            }
                        },
                        shape = SegmentedButtonDefaults.itemShape(index = i, count = weekDays.size),
                        icon  = {},
                        label = { Text(lbl) },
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
    // Reset value — power-user option; right-aligned small control, same pattern as slider scale.
    if (state.resetMode != "none") {
        Spacer(Modifier.height(6.dp))
        Row(
            modifier              = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End,
            verticalAlignment     = Alignment.CenterVertically,
        ) {
            Text(
                text  = "Resets to:",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
            )
            Spacer(Modifier.width(4.dp))
            when (state.inputType) {
                Metric.InputType.BOOLEAN -> {
                    var menuOpen by remember { mutableStateOf(false) }
                    Box {
                        TextButton(
                            onClick        = { menuOpen = true },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                        ) {
                            Text(
                                text  = if (state.resetValue == "true") "Yes" else "No",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                            )
                        }
                        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                            DropdownMenuItem(
                                text    = { Text("No (default)") },
                                onClick = { onUpdate { copy(resetValue = "false") }; menuOpen = false },
                            )
                            DropdownMenuItem(
                                text    = { Text("Yes") },
                                onClick = { onUpdate { copy(resetValue = "true") }; menuOpen = false },
                            )
                        }
                    }
                }
                Metric.InputType.NUMERIC, Metric.InputType.INTEGER -> {
                    BasicTextField(
                        value         = state.resetValue.ifBlank { "0" },
                        onValueChange = { onUpdate { copy(resetValue = it) } },
                        singleLine    = true,
                        textStyle     = MaterialTheme.typography.labelSmall.copy(
                            color     = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                            textAlign = androidx.compose.ui.text.style.TextAlign.End,
                        ),
                        modifier      = Modifier.width(56.dp),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    )
                }
                else -> {
                    Text(
                        text  = "blank",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f),
                    )
                }
            }
        }
    }
}

/**
 * The period detail fields from [PeriodResetFields] without the top-level "Resets" selector.
 * Used inside the BOOLEAN options panel where the "Resets" selector is already shown above.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun PeriodResetSubFields(
    state   : CreateMetricUiState,
    onUpdate: (CreateMetricUiState.() -> CreateMetricUiState) -> Unit,
) {
    if (state.resetMode == "rolling") {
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
    } else if (state.resetMode == "fixed") {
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
        val settingsVmSub: SettingsViewModel = hiltViewModel()
        val dayChangeTimeSub by settingsVmSub.dayChangeTime.collectAsStateWithLifecycle()
        Text(
            "Day change time (global): $dayChangeTimeSub — change in Settings",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.7f),
        )
        if (state.fixedPeriodType == "weekly") {
            Spacer(Modifier.height(4.dp))
            val weekDays = listOf(
                "MON" to "Mo", "TUE" to "Tu", "WED" to "We", "THU" to "Th",
                "FRI" to "Fr", "SAT" to "Sa", "SUN" to "Su"
            )
            MultiChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                weekDays.forEachIndexed { i, (value, lbl) ->
                    SegmentedButton(
                        checked         = value in state.fixedPeriodWeekdays,
                        onCheckedChange = {
                            onUpdate {
                                val newDays = if (value in fixedPeriodWeekdays)
                                    (fixedPeriodWeekdays - value).ifEmpty { listOf(value) }
                                else
                                    fixedPeriodWeekdays + value
                                copy(fixedPeriodWeekdays = newDays)
                            }
                        },
                        shape = SegmentedButtonDefaults.itemShape(index = i, count = weekDays.size),
                        icon  = {},
                        label = { Text(lbl) },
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

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun PeriodGoalFields(
    state   : CreateMetricUiState,
    onUpdate: (CreateMetricUiState.() -> CreateMetricUiState) -> Unit,
) {
    SegmentedSelector(
        label    = "Goal window",
        options  = listOf("rolling" to "Rolling", "fixed" to "Fixed"),
        selected = if (state.goalPeriodMode == "fixed") "fixed" else "rolling",
        onSelect = { onUpdate { copy(goalPeriodMode = it) } },
    )
    if (state.goalPeriodMode != "fixed") {
        OutlinedTextField(
            value         = state.goalPeriodValue,
            onValueChange = { onUpdate { copy(goalPeriodValue = it) } },
            label         = { Text("Every") },
            singleLine    = true,
            modifier      = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(6.dp))
        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
            listOf("minutes" to "Min", "hours" to "Hours", "days" to "Days")
                .forEachIndexed { i, (v, lbl) ->
                    SegmentedButton(
                        selected = state.goalPeriodUnit == v,
                        onClick  = { onUpdate { copy(goalPeriodUnit = v) } },
                        shape    = SegmentedButtonDefaults.itemShape(index = i, count = 3),
                        label    = { Text(lbl) },
                    )
                }
        }
    } else {
        Spacer(Modifier.height(4.dp))
        SegmentedSelector(
            label    = "Frequency",
            options  = listOf("daily" to "Daily", "weekly" to "Weekly", "monthly" to "Monthly"),
            selected = state.goalPeriodFixedType,
            onSelect = { onUpdate { copy(goalPeriodFixedType = it) } },
        )
        OutlinedTextField(
            value         = state.goalPeriodFixedTime,
            onValueChange = { onUpdate { copy(goalPeriodFixedTime = it) } },
            label         = { Text("At time (HH:MM)") },
            singleLine    = true,
            modifier      = Modifier.fillMaxWidth(),
        )
        if (state.goalPeriodFixedType == "weekly") {
            Spacer(Modifier.height(4.dp))
            val weekDays = listOf(
                "MON" to "Mo", "TUE" to "Tu", "WED" to "We", "THU" to "Th",
                "FRI" to "Fr", "SAT" to "Sa", "SUN" to "Su"
            )
            MultiChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                weekDays.forEachIndexed { i, (value, lbl) ->
                    SegmentedButton(
                        checked         = value in state.goalPeriodFixedWeekdays,
                        onCheckedChange = {
                            onUpdate {
                                val newDays = if (value in goalPeriodFixedWeekdays)
                                    (goalPeriodFixedWeekdays - value).ifEmpty { listOf(value) }
                                else
                                    goalPeriodFixedWeekdays + value
                                copy(goalPeriodFixedWeekdays = newDays)
                            }
                        },
                        shape = SegmentedButtonDefaults.itemShape(index = i, count = weekDays.size),
                        icon  = {},
                        label = { Text(lbl) },
                    )
                }
            }
        }
        if (state.goalPeriodFixedType == "monthly") {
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
                        selected = day in state.goalPeriodFixedDaysOfMonth,
                        onClick  = {
                            onUpdate {
                                val newDays = if (day in goalPeriodFixedDaysOfMonth)
                                    (goalPeriodFixedDaysOfMonth - day).ifEmpty { listOf(day) }
                                else
                                    goalPeriodFixedDaysOfMonth + day
                                copy(goalPeriodFixedDaysOfMonth = newDays)
                            }
                        },
                        label    = { Text(day.toString()) },
                    )
                }
            }
        }
    }
}

@Composable
internal fun GoalPeriodExpander(
    state   : CreateMetricUiState,
    onUpdate: (CreateMetricUiState.() -> CreateMetricUiState) -> Unit,
    isEvent : Boolean = false,
) {
    val periodWord = if (isEvent) "period" else "reset"
    var showGoalPeriod by remember { mutableStateOf(state.goalPeriodMode != "same") }
    LaunchedEffect(state.goalPeriodMode) {
        if (state.goalPeriodMode != "same") showGoalPeriod = true
    }
    if (!showGoalPeriod) {
        TextButton(onClick = {
            onUpdate { copy(goalPeriodMode = "rolling") }
            showGoalPeriod = true
        }) {
            Text("+ separate goal schedule (currently same as $periodWord)")
        }
    } else {
        Spacer(Modifier.height(4.dp))
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
                    shape = androidx.compose.foundation.shape.RoundedCornerShape(8.dp),
                )
                .padding(horizontal = 12.dp, vertical = 10.dp),
        ) {
            Row(
                modifier              = Modifier.fillMaxWidth(),
                verticalAlignment     = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text  = "Goal schedule",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                TextButton(onClick = {
                    onUpdate { copy(goalPeriodMode = "same") }
                    showGoalPeriod = false
                }) { Text("Same as $periodWord") }
            }
            Spacer(Modifier.height(4.dp))
            Text(
                text  = "The goal can run on its own period, separate from the reset — e.g. reset daily but aim for a weekly total.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(4.dp))
            PeriodGoalFields(state = state, onUpdate = onUpdate)
        }
    }
}

/**
 * Type-specific configuration fields shared between CreateMetricScreen and MetricDetailScreen.
 * Also includes the shared description / colour / editLockMode fields.
 */
@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
internal fun MetricTypeFields(
    state           : CreateMetricUiState,
    onUpdate        : (CreateMetricUiState.() -> CreateMetricUiState) -> Unit,
    /** The colour of the room this metric lives in, if any — offered in every picker. */
    roomHex         : String? = null,
    availableTags   : List<String> = emptyList(),
    availableSurveys: List<com.eumeter.ui.survey.Survey> = emptyList(),
    /** Non-null on the CREATE screen: enables the survey picker + "new survey" path. */
    onCreateSurvey  : (() -> Unit)? = null,
    /** ROOM start-survey creation: must keep this form's draft alive (no
     *  pop, no auto metric/panel) — a survey made for a room is just a survey. */
    onCreateSurveyForRoom: (() -> Unit)? = null,
    onCreateTag     : (String) -> Unit = {},
) {
    // THE ORDER, in every type below: upstream first. A control whose value
    // decides which other controls exist, or what they offer, sits ABOVE them —
    // so "Entry" and the accumulate mode lead, and the period and goal they
    // shape follow. (Jim: "the order of settings should be thought through
    // more carefully in terms of what is more fundamental and/or affects
    // downstream things.") A new control goes where this puts it, not last.
    when (state.inputType) {
        Metric.InputType.NUMERIC, Metric.InputType.INTEGER -> {
            SegmentedSelector(
                label    = "Number mode",
                options  = listOf(false to "New entry", true to "Accumulate"),
                selected = state.accumulate,
                onSelect = { newAccumulate ->
                    onUpdate { copy(
                        accumulate  = newAccumulate,
                        // Events can't have rolling reset — snap to none if currently rolling
                        resetMode   = if (newAccumulate && resetMode == "rolling") "none" else resetMode,
                        // Tap is only offered while accumulating — fall back to free entry
                        entryMethod = if (!newAccumulate && entryMethod == "tap") "free" else entryMethod,
                    ) }
                },
            )
            if (!state.accumulate) {
                Spacer(Modifier.height(4.dp))
                SegmentedSelector(
                    label    = "Entry",
                    options  = listOf("until-changed" to "Until changed", "timestamped" to "Timestamped"),
                    selected = state.entryBehavior,
                    onSelect = { onUpdate { copy(entryBehavior = it) } },
                )
            }
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value         = state.unit,
                onValueChange = { onUpdate { copy(unit = it) } },
                label         = { Text("Unit (optional, e.g. min, km)") },
                singleLine    = true,
                modifier      = Modifier.fillMaxWidth(),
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
            val entryMethodOptions = if (state.accumulate) listOf("tap" to "Tap", "slider" to "Slider", "free" to "Free entry") else listOf("slider" to "Slider", "free" to "Free entry")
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
                // Slider scale: small unobtrusive dropdown — hidden from casual users
                var sliderScaleMenuOpen by remember { mutableStateOf(false) }
                Row(
                    modifier             = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment    = Alignment.CenterVertically,
                ) {
                    Text(
                        text  = "Scale:",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                    )
                    Spacer(Modifier.width(4.dp))
                    Box {
                        TextButton(
                            onClick          = { sliderScaleMenuOpen = true },
                            contentPadding   = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                        ) {
                            Text(
                                text  = if (state.sliderScale == "log") "Log" else "Linear",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                            )
                        }
                        DropdownMenu(
                            expanded         = sliderScaleMenuOpen,
                            onDismissRequest = { sliderScaleMenuOpen = false },
                        ) {
                            DropdownMenuItem(
                                text    = { Text("Linear") },
                                onClick = { onUpdate { copy(sliderScale = "linear") }; sliderScaleMenuOpen = false },
                            )
                            DropdownMenuItem(
                                text    = { Text("Log") },
                                onClick = { onUpdate { copy(sliderScale = "log") }; sliderScaleMenuOpen = false },
                            )
                        }
                    }
                }
            }
            // Reset interval comes before the goal

            PeriodResetFields(state = state, onUpdate = onUpdate, allowRolling = !state.accumulate, isEvent = state.accumulate)
            Spacer(Modifier.height(8.dp))
            NumericGoalFields(state = state, onUpdate = onUpdate)
        }
        Metric.InputType.DURATION -> {
            SegmentedSelector(
                label    = "Duration mode",
                options  = listOf(false to "New entry", true to "Accumulate"),
                selected = state.accumulate,
                onSelect = { newAccumulate ->
                    onUpdate { copy(
                        accumulate = newAccumulate,
                        resetMode  = if (newAccumulate && resetMode == "rolling") "none" else resetMode,
                    ) }
                },
            )
            Spacer(Modifier.height(8.dp))
            PeriodResetFields(state = state, onUpdate = onUpdate, allowRolling = !state.accumulate, isEvent = state.accumulate)
            Spacer(Modifier.height(8.dp))
            TimerTypeFields(state = state, onUpdate = onUpdate)
            Spacer(Modifier.height(8.dp))
            NumericGoalFields(state = state, onUpdate = onUpdate, valueLabel = "Target minutes")
        }

        Metric.InputType.ALARM -> {
            AlarmTypeFields(state = state, onUpdate = onUpdate)
        }

        Metric.InputType.REMINDER -> {
            ReminderTypeFields(state = state, onUpdate = onUpdate)
        }

        Metric.InputType.BOOLEAN -> {
            Spacer(Modifier.height(4.dp))
            SegmentedSelector(
                label    = "Entry",
                options  = listOf("until-changed" to "Until changed", "timestamped" to "Timestamped"),
                selected = state.entryBehavior,
                onSelect = { newBehavior ->
                    onUpdate {
                        copy(
                            entryBehavior = newBehavior,
                            tapMode       = if (newBehavior != "timestamped" && tapMode == "split") "toggle" else tapMode,
                            // Switching away from timestamped: count goal no longer valid
                            // Switching to timestamped: target goal no longer valid (no persistent state)
                            boolGoalType  = when {
                                newBehavior != "timestamped" && boolGoalType == "count"   -> ""
                                newBehavior == "timestamped" && boolGoalType == "target" -> ""
                                else -> boolGoalType
                            },
                            // Events can't have rolling reset
                            resetMode     = if (newBehavior == "timestamped" && resetMode == "rolling") "none" else resetMode,
                        )
                    }
                },
            )
            Spacer(Modifier.height(4.dp))
            val boolIsEvent = state.entryBehavior == "timestamped"
            SegmentedSelector(
                label    = if (boolIsEvent) "Period" else "Resets",
                options  = if (boolIsEvent)
                               listOf("none" to "All time", "fixed" to "Fixed")
                           else
                               listOf("none" to "Never", "rolling" to "Rolling", "fixed" to "Fixed"),
                selected = state.resetMode,
                onSelect = { newMode ->
                    onUpdate {
                        copy(
                            resetMode    = newMode,
                            // Frequency goal requires a state with reset — clear if removing reset.
                            boolGoalType = if (newMode == "none" && boolGoalType == "frequency") "" else boolGoalType,
                        )
                    }
                },
            )
            val showOptionsPanel = state.resetMode != "none" || state.entryBehavior == "timestamped"
            if (showOptionsPanel) {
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
                        text  = "Entry options",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(6.dp))
                    if (state.entryBehavior == "timestamped") {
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
                    if (state.resetMode != "none") {
                        PeriodResetSubFields(state = state, onUpdate = onUpdate)
                    }
                }
            }
            Spacer(Modifier.height(4.dp))
            if (state.boolGoalType.isBlank()) {
                AddGoalButton {
                    onUpdate {
                        val first = if (entryBehavior == "timestamped") "count" else "target"
                        copy(
                            boolGoalType  = first,
                            boolGoalValue = if (first == "target" && boolGoalValue.isBlank()) "true" else boolGoalValue,
                            boolGoalCount = if (first == "count" && boolGoalCount.isBlank()) "1" else boolGoalCount,
                        )
                    }
                }
            } else {
            SegmentedSelector(
                label    = "Goal",
                options  = buildList {
                    add("" to "None")
                    // Target compares against a persistent current value — meaningless for timestamped (event) entries
                    if (state.entryBehavior != "timestamped") add("target" to "Target")
                    if (state.entryBehavior == "timestamped") add("count" to "Count")  // events: count occurrences
                    if (state.entryBehavior != "timestamped" && state.resetMode != "none") add("frequency" to "Frequency")  // states with reset
                },
                selected = state.boolGoalType,
                onSelect = { newType ->
                    onUpdate {
                        copy(
                            boolGoalType            = newType,
                            boolGoalValue           = if (newType == "target" && boolGoalValue.isBlank()) "true" else boolGoalValue,
                            boolGoalCount           = if (newType == "count" && boolGoalCount.isBlank()) "1" else boolGoalCount,
                            boolGoalFrequencyCount  = if (newType == "frequency" && boolGoalFrequencyCount.isBlank()) "1" else boolGoalFrequencyCount,
                            boolGoalFrequencyTarget = if (newType == "frequency" && boolGoalFrequencyTarget.isBlank()) "true" else boolGoalFrequencyTarget,
                        )
                    }
                },
            )
            }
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
            if (state.boolGoalType == "frequency") {
                Spacer(Modifier.height(4.dp))
                OutlinedTextField(
                    value         = state.boolGoalFrequencyCount,
                    onValueChange = { onUpdate { copy(boolGoalFrequencyCount = it) } },
                    label         = { Text("Qualifying periods") },
                    singleLine    = true,
                    modifier      = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(4.dp))
                SegmentedSelector(
                    label    = "Condition",
                    options  = listOf("true" to "Yes", "false" to "No"),
                    selected = state.boolGoalFrequencyTarget.ifBlank { "true" },
                    onSelect = { onUpdate { copy(boolGoalFrequencyTarget = it) } },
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
            SegmentedSelector(
                label    = "Entry",
                options  = listOf("until-changed" to "Until changed", "timestamped" to "Timestamped"),
                selected = state.entryBehavior,
                onSelect = { onUpdate { copy(entryBehavior = it) } },
            )
            Spacer(Modifier.height(4.dp))
            // The period governs both count goals and when the displayed selection
            // resets to absent.
            PeriodResetFields(state = state, onUpdate = onUpdate, isEvent = state.entryBehavior == "timestamped")
            Spacer(Modifier.height(8.dp))
            if (state.satisfactionCount.isBlank()) {
                AddGoalButton { onUpdate { copy(satisfactionCount = "1") } }
            } else {
                SegmentedSelector(
                    label    = "Goal",
                    options  = listOf("" to "None", "count" to "Count"),
                    selected = "count",
                    onSelect = { sel ->
                        onUpdate { copy(satisfactionCount = if (sel == "count") satisfactionCount else "") }
                    },
                )
            }
            if (state.satisfactionCount.isNotBlank()) {
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value         = state.satisfactionCount,
                    onValueChange = { onUpdate { copy(satisfactionCount = it) } },
                    label         = { Text("Goal: entries in period") },
                    singleLine    = true,
                    modifier      = Modifier.fillMaxWidth(),
                )
            }
        }
        Metric.InputType.STRING -> {
            Spacer(Modifier.height(8.dp))
            SegmentedSelector(
                label    = "Entry",
                options  = listOf("until-changed" to "Until changed", "timestamped" to "Timestamped"),
                selected = state.entryBehavior,
                onSelect = { onUpdate { copy(entryBehavior = it) } },
            )
            Spacer(Modifier.height(4.dp))
            // The period governs both count goals and when the displayed value resets
            // to absent.
            PeriodResetFields(state = state, onUpdate = onUpdate, isEvent = state.entryBehavior == "timestamped")
            Spacer(Modifier.height(8.dp))
            if (state.satisfactionCount.isBlank()) {
                AddGoalButton { onUpdate { copy(satisfactionCount = "1") } }
            } else {
                SegmentedSelector(
                    label    = "Goal",
                    options  = listOf("" to "None", "count" to "Count"),
                    selected = "count",
                    onSelect = { sel ->
                        onUpdate { copy(satisfactionCount = if (sel == "count") satisfactionCount else "") }
                    },
                )
            }
            if (state.satisfactionCount.isNotBlank()) {
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value         = state.satisfactionCount,
                    onValueChange = { onUpdate { copy(satisfactionCount = it) } },
                    label         = { Text("Goal: entries in period") },
                    singleLine    = true,
                    modifier      = Modifier.fillMaxWidth(),
                )
            }
        }
        Metric.InputType.SURVEY -> {
            Spacer(Modifier.height(8.dp))
            if (onCreateSurvey != null) {
                // Create mode: pick an existing survey, or jump into the
                // builder (saving there auto-creates the metric + panel).
                var surveyMenuExpanded by remember { mutableStateOf(false) }
                ExposedDropdownMenuBox(
                    expanded         = surveyMenuExpanded,
                    onExpandedChange = { surveyMenuExpanded = it },
                ) {
                    OutlinedTextField(
                        value         = availableSurveys.firstOrNull { it.id == state.surveyId }?.title ?: "",
                        onValueChange = {},
                        readOnly      = true,
                        label         = { Text("Survey") },
                        placeholder   = { Text("Choose a survey") },
                        trailingIcon  = { ExposedDropdownMenuDefaults.TrailingIcon(surveyMenuExpanded) },
                        modifier      = Modifier.menuAnchor(MenuAnchorType.PrimaryNotEditable).fillMaxWidth(),
                    )
                    ExposedDropdownMenu(
                        expanded         = surveyMenuExpanded,
                        onDismissRequest = { surveyMenuExpanded = false },
                    ) {
                        availableSurveys.forEach { survey ->
                            DropdownMenuItem(
                                text    = { Text(survey.title) },
                                onClick = {
                                    onUpdate { copy(surveyId = survey.id, name = name.ifBlank { survey.title }) }
                                    surveyMenuExpanded = false
                                },
                            )
                        }
                    }
                }
                TextButton(onClick = onCreateSurvey) { Text("+ Create new survey") }
            } else {
                // Edit mode: the questionnaire link is fixed at creation and
                // edited in the survey builder, not here.
                OutlinedTextField(
                    value         = availableSurveys.firstOrNull { it.id == state.surveyId }?.title
                        ?: if (state.surveyId > 0) "(deleted survey)" else "",
                    onValueChange = {},
                    readOnly      = true,
                    enabled       = false,
                    label         = { Text("Survey") },
                    modifier      = Modifier.fillMaxWidth(),
                )
            }
            // Completion tracking: each submitted sitting logs a hidden binary
            // "survey entered" entry, so the panel supports the same period
            // expiry and count goals as other metrics.
            Spacer(Modifier.height(8.dp))
            PeriodResetFields(state = state, onUpdate = onUpdate, isEvent = false)
            Spacer(Modifier.height(8.dp))
            SegmentedSelector(
                label    = "Goal",
                options  = listOf("" to "None", "count" to "Completions"),
                selected = if (state.satisfactionCount.isNotBlank()) "count" else "",
                onSelect = { sel ->
                    onUpdate { copy(satisfactionCount = if (sel == "count") (if (satisfactionCount.isBlank()) "1" else satisfactionCount) else "") }
                },
            )
            if (state.satisfactionCount.isNotBlank()) {
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value         = state.satisfactionCount,
                    onValueChange = { onUpdate { copy(satisfactionCount = it) } },
                    label         = { Text("Goal: completions in period") },
                    singleLine    = true,
                    modifier      = Modifier.fillMaxWidth(),
                )
            }
        }
        Metric.InputType.SPACER -> {
            // Spacer colour is handled in the shared colour section below.
        }
        Metric.InputType.NOTE, Metric.InputType.TODO -> {
            // Standing-note reset period: log-and-clear. The note stays
            // editable until the boundary; its final content is already in the
            // entry history, and the editor starts blank for the new period —
            // e.g. a daily diary that saves and clears each morning.
            Text("Panel colour", style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(4.dp))
            // Chips that WRAP — five options never fit one segmented row
            // without the text bulging the buttons.
            androidx.compose.foundation.layout.FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                // A standing note makes NO assumptions about intent — no task
                // options. A to-do list's whole point is task-driven colour.
                val colourOptions =
                    if (state.inputType == Metric.InputType.TODO) listOf(
                        "checkProgress" to "Task progress", "checkDone" to "Lit when all done",
                        "lit" to "Always lit", "unlit" to "Always unlit",
                    ) else listOf(
                        "auto" to "Auto", "length" to "By length",
                        "lit" to "Always lit", "unlit" to "Always unlit",
                    )
                colourOptions.forEach { (key, chipLabel) ->
                    FilterChip(
                        selected = state.noteColourMode == key,
                        onClick  = { onUpdate { copy(noteColourMode = key) } },
                        label    = { Text(chipLabel) },
                    )
                }
            }
            Spacer(Modifier.height(4.dp))
            when (state.noteColourMode) {
                "auto" -> Text(
                    text  = "Auto: unlit while empty, lit once it has content — a goal takes over when set.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                )
                "length" -> Text(
                    text  = "Illumination grows with how much is written this period — dim when empty, fully lit at the length you set below.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                )
                "checkDone" -> Text(
                    text  = "Task lists (\"- [ ]\") drive the colour: the panel goes bright the moment every box is ticked. No tasks in the note — behaves like Auto.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                )
                "checkProgress" -> Text(
                    text  = "Task lists (\"- [ ]\") drive the colour: illumination follows progress — 3 of 4 ticked is 75% lit. No tasks — behaves like Auto.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                )
            }
            if (state.noteColourMode == "length") {
                // Sensitivity slider (log scale): right = more sensitive —
                // the panel reaches full brightness with less text.
                Spacer(Modifier.height(2.dp))
                val chars = state.noteLengthFull.toIntOrNull() ?: 500
                val minC = 50.0
                val maxC = 5000.0
                val pos = (kotlin.math.ln(chars.toDouble().coerceIn(minC, maxC) / minC) /
                    kotlin.math.ln(maxC / minC)).toFloat()
                Text(
                    text  = "Sensitivity · fully lit at ~$chars characters (≈${(chars / 6).coerceAtLeast(1)} words)",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                androidx.compose.material3.Slider(
                    value         = 1f - pos,
                    onValueChange = { v ->
                        val c = (minC * Math.pow(maxC / minC, (1f - v).toDouble())).toInt()
                        onUpdate { copy(noteLengthFull = c.toString()) }
                    },
                    modifier      = Modifier.fillMaxWidth(),
                )
            }
            if (state.noteColourMode in listOf("auto", "checkDone", "checkProgress")) {
                Spacer(Modifier.height(4.dp))
            }
            PeriodResetFields(state = state, onUpdate = onUpdate, allowRolling = true, showHelper = false)
            if (state.resetMode != "none") {
                Spacer(Modifier.height(2.dp))
                Text(
                    // A reset IS a submit that happens on its own — one act,
                    // two ways of asking for it — so the caption says so
                    // rather than describing the same thing in other words.
                    text  = if (state.resetMode == "rolling")
                        "If the note goes unedited for this long it submits itself: its content is logged to history and the note clears — the same as pressing Submit."
                    else
                        "At each boundary the note submits itself: its content is logged to history and the note clears — the same as pressing Submit.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (state.inputType == Metric.InputType.TODO) {
                Spacer(Modifier.height(8.dp))
                Text("Completed tasks clear", style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(4.dp))
                androidx.compose.foundation.layout.FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    listOf(
                        "reset" to "With reset", "daily" to "Daily", "weekly" to "Weekly",
                        "monthly" to "Monthly", "never" to "Never",
                    ).forEach { (key, chipLabel) ->
                        FilterChip(
                            selected = state.todoCleanup == key,
                            onClick  = { onUpdate { copy(todoCleanup = key) } },
                            label    = { Text(chipLabel) },
                        )
                    }
                }
                Spacer(Modifier.height(2.dp))
                Text(
                    text  = when (state.todoCleanup) {
                        "never" -> "Finished tasks stay on the list until you remove them — nothing sweeps them out, resets included."
                        "reset" -> "Finished tasks sweep out when the list's reset period passes (unchecked tasks always carry over)."
                        else    -> "Beyond any reset: finished tasks sweep themselves out on this cadence. Unchecked tasks always stay, and everything remains in history."
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                )
            }
            Spacer(Modifier.height(8.dp))
        }
        else -> {}
    }

    // Room type: banner colour and nothing else — prompts and the rest of a
    // room's behaviour are configured from the room itself (door panel gear).
    if (state.inputType == Metric.InputType.ROOM) {
        // CONTAINMENT, said at the moment it is decided: a room made inside
        // another room lives inside it, so the people in the outer room can
        // reach this one too. Sharing it separately only ADDS people.
        state.parentRoomName?.let { parent ->
            Spacer(Modifier.height(12.dp))
            Text(
                text  = "Inside “$parent”",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text  = "This room lives inside “$parent”, the way a folder does: " +
                    "anyone you have shared “$parent” with can reach this room too. " +
                    "Share this one separately to ADD people who get only it.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.height(12.dp))
        Text("Room colour", style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        ColourPickerRow(
            selectedHex = state.completeColorHex.ifBlank { null },
            onSelectHex = { hex -> onUpdate { copy(completeColorHex = hex ?: "") } },
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text  = "The room's colour everywhere — its room door and its banner.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(12.dp))
        Row(
            modifier          = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text("Use sessions in this room",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface)
                Text(
                    text  = if (state.roomRequireSession)
                                "The room has sessions: a Start button in its banner, recording only while one runs, entries linked to it — sessions export as units."
                            else
                                "No sessions at all — the room is a space you record into freely, with nothing to start or end.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                )
            }
            Switch(
                checked         = state.roomRequireSession,
                onCheckedChange = { onUpdate { copy(roomRequireSession = it) } },
            )
        }
        Spacer(Modifier.height(8.dp))
        if (state.roomRequireSession) Row(
            modifier          = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text("New session starts clean",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface)
                Text(
                    text  = "Starting a session clears every metric in the room — a blank slate. Past data stays.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                )
            }
            Switch(
                checked         = state.roomCleanSlate,
                onCheckedChange = { onUpdate { copy(roomCleanSlate = it) } },
            )
        }
        Spacer(Modifier.height(8.dp))
        // Sectioned off is the DEFAULT and the point of rooms — keeping a
        // room's data in the personal record is a deliberate opt-in, and a
        // shared room can never make it.
        Row(
            modifier          = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text("Store in personal data",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface)
                Text(
                    text  = if (state.roomStoreInPersonal)
                                "This room's data is also woven into your main personal record."
                            else
                                "Sectioned off (default): the room's data lives only in its own folder — sharing the room can never touch your personal record.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                )
            }
            Switch(
                checked         = state.roomStoreInPersonal,
                onCheckedChange = { onUpdate { copy(roomStoreInPersonal = it) } },
            )
        }
        Spacer(Modifier.height(8.dp))
        com.eumeter.app.ui.components.CaptureScopeSelector(
            scopes   = state.roomCaptureScopes,
            onChange = { kind, scope ->
                onUpdate { copy(roomCaptureScopes = roomCaptureScopes + (kind to scope)) }
            },
        )
        Spacer(Modifier.height(12.dp))
        // ── Start survey: asked when a session begins — preliminary data
        // about that sitting. A real survey: each question's type decides
        // forced choice vs free text (build them in Manage → Surveys).
        //
        // ONLY WHEN SESSIONS ARE ON — it fires when a session begins, so
        // without sessions it has nothing to hang off. And BEHIND A BUTTON
        // until asked for: a new room's form is long enough without a
        // survey row and a tag row nobody has decided they want (Jim).
        var showSurvey by remember { mutableStateOf(false) }
        var showTags by remember { mutableStateOf(false) }
        if (state.roomRequireSession && !showSurvey && state.surveyId <= 0L) {
            TextButton(onClick = { showSurvey = true }) { Text("Add a start survey…") }
        }
        if (state.roomRequireSession && (showSurvey || state.surveyId > 0L)) {
        Text(
            text  = "Start survey (optional)",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.horizontalScroll(rememberScrollState()),
        ) {
            FilterChip(
                selected = state.surveyId <= 0L,
                onClick  = { onUpdate { copy(surveyId = -1L) } },
                label    = { Text("None") },
            )
            availableSurveys.forEach { sv ->
                FilterChip(
                    selected = state.surveyId == sv.id,
                    onClick  = { onUpdate { copy(surveyId = sv.id) } },
                    label    = { Text(sv.title) },
                )
            }
            // Rooms shouldn't require a detour through the surveys hub —
            // build the start survey right from here. This path keeps the
            // room draft on the backstack and never mints a survey panel.
            val roomSurveyPath = onCreateSurveyForRoom ?: onCreateSurvey
            if (roomSurveyPath != null) {
                FilterChip(
                    selected = false,
                    onClick  = roomSurveyPath,
                    label    = { Text("+ New survey") },
                )
            }
        }
        Text(
            text  = "Asked when a session starts; answers save as normal survey responses linked to the session. Build or import surveys in Manage → Surveys — or import a room file below that carries its own.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        }
        Spacer(Modifier.height(12.dp))
        // Tags go anywhere, on anything — rooms included; asked for, not
        // presented.
        if (!showTags && state.tags.isBlank()) {
            TextButton(onClick = { showTags = true }) { Text("Add tags…") }
        } else {
            TagPickerSection(
                onCreateTag   = onCreateTag,
                currentTags   = state.tags.ifBlank { null },
                availableTags = availableTags,
                onTagsChanged = { onUpdate { copy(tags = it ?: "") } },
            )
        }
        Spacer(Modifier.height(12.dp))
        // Import a shared room DEFINITION from a file — name, colour, prompts;
        // never anyone's data. The file wins over the fields above.
        val importedRoom = state.roomImportCode.takeIf { it.isNotBlank() }
            ?.let { com.eumeter.ui.room.RoomCodec.decode(it) }
        val roomFileContext = androidx.compose.ui.platform.LocalContext.current
        val roomFilePicker = androidx.activity.compose.rememberLauncherForActivityResult(
            androidx.activity.result.contract.ActivityResultContracts.OpenDocument()
        ) { uri ->
            if (uri != null) {
                val text = runCatching {
                    roomFileContext.contentResolver.openInputStream(uri)
                        ?.bufferedReader()?.use { it.readText() }
                }.getOrNull()
                if (text != null) onUpdate { copy(roomImportCode = text) }
            }
        }
        if (importedRoom == null) {
            TextButton(onClick = { roomFilePicker.launch(arrayOf("application/json", "text/plain", "application/octet-stream")) }) {
                Text("Import a shared room file…")
            }
            if (state.roomImportCode.isNotBlank()) {
                Text(
                    text  = "That file doesn't look like a room definition.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
        } else {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text     = "Importing \"${importedRoom.name}\"" +
                        (if (importedRoom.startSurveyJson != null) " with its start survey" else "") +
                        " — the file's definition will be used.",
                    style    = MaterialTheme.typography.bodySmall,
                    color    = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = { onUpdate { copy(roomImportCode = "") } }) { Text("Clear") }
            }
        }
        return
    }

    // Spacer type: show only a colour picker and nothing else.
    if (state.inputType == Metric.InputType.SPACER) {
        Spacer(Modifier.height(12.dp))
        Text("Spacer colour", style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        ColourPickerRow(
            selectedHex = state.completeColorHex.ifBlank { null },
            onSelectHex = { hex -> onUpdate { copy(completeColorHex = hex ?: "") } },
            roomHex     = roomHex,
        )
        return
    }
    // A WIDGET holds no data and has ONE colour (Jim, 2026-10-28: "apps
    // etc dont need complete/incomplete colour, just one colour") — what
    // it opens and how it shows live in its panel's settings.
    if (state.inputType == Metric.InputType.WIDGET) {
        Spacer(Modifier.height(12.dp))
        Text("Panel colour", style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        ColourPickerRow(
            selectedHex = state.completeColorHex.ifBlank { null },
            onSelectHex = { hex -> onUpdate { copy(completeColorHex = hex ?: "") } },
            roomHex     = roomHex,
        )
        return
    }

    // ── Goal period expander ─────────────────────────────────────────────────
    // Shown when a goal is configured for any metric type. Lets users dissociate
    // the goal period from the reset period (e.g. reset daily, goal every 2 days).
    val hasGoal = when (state.inputType) {
        Metric.InputType.NUMERIC, Metric.InputType.INTEGER, Metric.InputType.DURATION ->
            state.numericGoalType in setOf("count", "threshold")
        Metric.InputType.BOOLEAN -> state.boolGoalType != ""
        Metric.InputType.STRING, Metric.InputType.MULTIPLE_CHOICE, Metric.InputType.SURVEY ->
            state.satisfactionCount.isNotBlank()
        else -> false
    }
    val isEvent = when (state.inputType) {
        Metric.InputType.NUMERIC, Metric.InputType.INTEGER, Metric.InputType.DURATION -> state.accumulate
        else -> state.entryBehavior == "timestamped"
    }
    if (hasGoal) {
        GoalPeriodExpander(state = state, onUpdate = onUpdate, isEvent = isEvent)
    }

    Spacer(Modifier.height(12.dp))

    // ── Shared fields for all types — collapsed behind one reveal so the
    //    create form leads with what's essential. Anything already customised
    //    opens expanded (editing must never hide existing configuration). ──
    var showMoreOptions by remember {
        mutableStateOf(
            state.displayName.isNotBlank() || state.description.isNotBlank() ||
            state.tags.isNotBlank() || state.incompleteColorHex.isNotBlank() ||
            state.completeColorHex.isNotBlank() || state.exportAsFile,
        )
    }
    Spacer(Modifier.height(4.dp))
    if (!showMoreOptions) {
        TextButton(onClick = { showMoreOptions = true }) {
            Text("More options — label, colours, tags, edit locking…")
        }
    }
    if (showMoreOptions) {
    // Display name (collapsed by default; shown when user taps the button)
    var showDisplayName by remember { mutableStateOf(state.displayName.isNotBlank()) }
    // If the ViewModel loaded asynchronously and displayName arrived after first
    // composition, ensure the field becomes visible without requiring a tap.
    LaunchedEffect(state.displayName) {
        if (state.displayName.isNotBlank()) showDisplayName = true
    }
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

    // Tags (collapsed by default)
    var showTags by remember { mutableStateOf(state.tags.isNotBlank()) }
    if (!showTags) {
        TextButton(onClick = { showTags = true }) { Text("+ Tags") }
    } else {
        TagPickerSection(
            onCreateTag   = onCreateTag,
            currentTags   = state.tags.ifBlank { null },
            availableTags = availableTags,
            onTagsChanged = { onUpdate { copy(tags = it ?: "") } },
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
        roomHex     = roomHex,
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
            roomHex     = roomHex,
        )
        Spacer(Modifier.height(8.dp))
    }
    // Standing notes (NOTE) are always editable — that's the point of a
    // standing note — so the edit-lock choice is meaningless for them and
    // hidden. Saving a NOTE metric forces ALWAYS_EDITABLE.
    if (!state.inputType.isNoteLike) {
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

    // ── Readable file in backup ──────────────────────────────────────────
    // Opt-in per metric: backup writes this metric's history into exports/
    // as a plain .md/.csv projection, regenerated on every backup. Hidden for
    // NOTE (always projected into its cabinet drawer) and SPACER (no data to export).
    if (state.inputType != Metric.InputType.SPACER && !state.inputType.isNoteLike) {
        Spacer(Modifier.height(12.dp))
        Row(
            modifier              = Modifier.fillMaxWidth(),
            verticalAlignment     = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(Modifier.weight(1f)) {
                Text("Readable file in backup", style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface)
                Text(
                    "Writes this metric's history as a plain text file alongside data.json.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(
                checked         = state.exportAsFile,
                onCheckedChange = { onUpdate { copy(exportAsFile = it) } },
            )
        }
    }
    } // end More options
}

// ── Colour picker helpers ─────────────────────────────────────────────────
// Preset list lives in ui/util/ColorUtils.kt (shared with PanelEditSheet).
private val METRIC_COLOUR_PRESETS: List<String?> = com.eumeter.ui.util.COLOUR_PRESETS

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ColourPickerRow(
    selectedHex: String?,
    onSelectHex: (String?) -> Unit,
    /** THE ROOM'S OWN COLOUR, first among the presets whenever the thing
     *  being coloured lives in a room (Jim: always an option there). */
    roomHex: String? = null,
) {
    androidx.compose.foundation.layout.Column(modifier = Modifier.fillMaxWidth()) {
        // ── Presets ────────────────────────────────────────────────────
        androidx.compose.foundation.layout.FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier              = Modifier.fillMaxWidth(),
        ) {
            roomHex?.takeIf { it.isNotBlank() }?.let { hex ->
                val isSelected = hex.equals(selectedHex, ignoreCase = true)
                val bg = com.eumeter.ui.util.parseColorOrDefault(hex, MaterialTheme.colorScheme.surfaceVariant)
                Box(
                    modifier = Modifier
                        .padding(vertical = 4.dp)
                        .size(32.dp)
                        .clip(CircleShape)
                        .background(bg)
                        .border(
                            width = if (isSelected) 2.dp else 1.dp,
                            color = MaterialTheme.colorScheme.onSurface,
                            shape = CircleShape,
                        )
                        .clickable { onSelectHex(hex) },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        if (isSelected) Icons.Outlined.Check else Icons.Outlined.MeetingRoom,
                        contentDescription = "The room's colour",
                        modifier = Modifier.size(16.dp),
                        tint = com.eumeter.ui.util.contrastingContentColor(bg),
                    )
                }
            }
            METRIC_COLOUR_PRESETS.forEach { hex ->
                val isSelected = hex == selectedHex
                val bg = com.eumeter.ui.util.parseColorOrDefault(hex, MaterialTheme.colorScheme.surfaceVariant)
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
