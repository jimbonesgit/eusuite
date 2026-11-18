@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
package com.eumeter.app.ui.screens.home

import com.eumeter.look.EuLabel
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import com.eumeter.ui.cabinet.fileSearchItems
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import com.eumeter.ui.util.widgetColor
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.material.icons.automirrored.outlined.Undo
import androidx.compose.material.icons.outlined.Alarm
import androidx.compose.material.icons.automirrored.outlined.ViewList
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.SortByAlpha
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Search
import androidx.compose.runtime.rememberCoroutineScope
import com.eumeter.ui.cabinet.DrawerListItem
import com.eumeter.ui.cabinet.RowAction
import androidx.compose.material.icons.outlined.EditNote
import androidx.compose.material.icons.outlined.FormatPaint
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.animation.core.LinearEasing
import androidx.compose.ui.draw.rotate
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.foundation.relocation.bringIntoViewRequester
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.layout.layout
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.graphics.asImageBitmap
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.eumeter.app.domain.model.Metric
import com.eumeter.app.domain.model.Panel
import com.eumeter.app.domain.model.PanelWithMetrics
import com.eumeter.ui.grid.PanelGridItem
import com.eumeter.ui.grid.PanelGridLayout
import com.eumeter.ui.panel.PanelCard
import com.eumeter.ui.panel.CompoundFrontFace
import com.eumeter.ui.panel.SingleMetricPanel
import com.eumeter.ui.panel.SliderOverlay
import java.util.Date
import androidx.compose.foundation.layout.BoxWithConstraints
import com.eumeter.ui.grid.GRID_COLUMNS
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
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.ui.graphics.TransformOrigin
import com.eumeter.ui.PanelOriginStore
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.ui.Alignment
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.outlined.Category
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FloatingActionButtonDefaults
import androidx.compose.ui.text.style.TextAlign

import androidx.compose.ui.zIndex
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.runtime.derivedStateOf
import androidx.compose.ui.unit.IntOffset
import androidx.compose.foundation.background
import com.eumeter.ui.gesture.GestureSpec
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.border
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.animation.core.Animatable
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import com.eumeter.app.data.local.entity.RoomEntity
import com.eumeter.app.data.local.entity.RoomSessionEntity
import com.eumeter.app.ui.toPanelWithContent
import com.eumeter.app.ui.toPanelMetrics
import com.eumeter.app.ui.toPanelMetric
import com.eumeter.app.ui.toPanelEntry
import com.eumeter.app.ui.toPanelBox
import com.eumeter.app.ui.toShared
import com.eumeter.app.ui.toPanelInputType
import com.eumeter.ui.model.RoomDoorInfo
import com.eumeter.ui.util.parseColorOrNull
import androidx.compose.foundation.layout.imePadding
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.OpenInFull
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.flow.first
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
import androidx.compose.foundation.layout.PaddingValues
import com.eumeter.ui.widget.inDrawer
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
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import kotlin.math.abs
import com.eumeter.app.ui.label

@Composable
fun HomeScreen(
    onNavigateToManage: () -> Unit,
    /** Open the create form. Null = the plain "New metric" form; an
     *  InputType name (ROOM / NOTE / ALARM / SPACER) opens it already being
     *  that thing — the add menu's own doors. */
    onCreatePanel: (String?) -> Unit,
    onCreateMetricInPanel: (panelId: Long) -> Unit,
    onNavigateToLog: () -> Unit,
    onNavigateToSettings: () -> Unit,
    onEditMetric: (Long) -> Unit,
    /** Opens the survey builder — reachable from room settings' "+ New survey". */
    onCreateSurvey: () -> Unit = {},
    /** Opens the survey builder on an existing survey (room settings' edit). */
    onEditSurvey: (Long) -> Unit = {},
    /** Double-tap on a room door: the room's data space in the log. */
    onOpenRoomData: (Long) -> Unit = {},
    /** Jump to the Log screen pre-filtered to this metric's entries. */
    onViewMetricLog: (Long) -> Unit = {},
    onOpenNote: (Long) -> Unit = {},
    /** A tap on a reminder panel opens the manager for its whole set. */
    onOpenReminders: (Long) -> Unit = {},
    onTakeSurvey: (surveyId: Long) -> Unit = {},
    onNavigateToSurveys: () -> Unit = {},
    onNavigateToTags: () -> Unit = {},
    viewModel: HomeViewModel = hiltViewModel(),
) {
    val uiState     by viewModel.uiState.collectAsStateWithLifecycle()
    val allMetrics  by viewModel.allMetrics.collectAsStateWithLifecycle()
    val sliderState by viewModel.sliderState.collectAsStateWithLifecycle()
    val editModeActive         by viewModel.editModeActive.collectAsStateWithLifecycle()
    val currentPage            by viewModel.currentPage.collectAsStateWithLifecycle()
    val activeRoomId           by viewModel.activeRoomId.collectAsStateWithLifecycle()
    val activeDrawerUid        by viewModel.activeDrawerUid.collectAsStateWithLifecycle()
    val drawers                by viewModel.drawers.collectAsStateWithLifecycle()
    // Off main: it reads every metric's config, on every metric change — a
    // cold home's first frames sampled it (freeze.log, 2026-10-30). The last
    // answer stays up while the next is worked out.
    val drawerInfo             by androidx.compose.runtime.produceState(initialValue = emptyMap<String, com.eumeter.ui.model.DrawerDoorInfo>(), drawers, allMetrics) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { HomeViewModel.drawerDoorInfos(drawers, allMetrics) }
    }
    val rooms                  by viewModel.rooms.collectAsStateWithLifecycle()
    val activeSessions         by viewModel.activeSessions.collectAsStateWithLifecycle()
    val roomParamsRequest      by viewModel.roomParamsRequest.collectAsStateWithLifecycle()
    val alarmRings             by viewModel.alarmRings.collectAsStateWithLifecycle()
    // Close app when back is pressed on the home screen (root destination).
    val activity = androidx.compose.ui.platform.LocalContext.current as? android.app.Activity
    val context  = androidx.compose.ui.platform.LocalContext.current

    // Hoisted so it survives the toggle between scrollable/non-scrollable modes.
    val scrollState = rememberScrollState()
    var compoundManageId by remember { mutableStateOf<Long?>(null) }
    var folderNavStack   by remember { mutableStateOf<List<Long>>(emptyList()) }
    // Opened from edit mode: the drawer opens in ITS edit mode too (Jim,
    // 2026-10-31: "a way to enter the drawer and still be in drawers edit mode").
    var folderStartEditing by remember { mutableStateOf(false) }
    // EDIT-MODE PICKING (Jim, 2026-10-29): the panels picked for the bar
    // at the bottom — their settings, removal, size, page, or a new drawer.
    var editPicked       by remember { mutableStateOf<Set<Long>>(emptySet()) }
    // ── MOTION (Settings › Motion; Motion.kt) ──
    val expressiveMotion = com.eumeter.app.ui.motion.LocalExpressiveMotion.current
    var doorAnim by remember { mutableStateOf<DoorAnim?>(null) }
    /** Where the next surface grows from (the opening a door left); read by
     *  the surface switch's transition, cleared once it has run. */
    var surfaceBounds by remember { mutableStateOf<androidx.compose.ui.geometry.Rect?>(null) }
    /** The way back: the door last gone through, from where to where — so
     *  returning to exactly where it came from plays it backwards. */
    var doorTrip by remember { mutableStateOf<DoorTrip?>(null) }
    var lastSurface by remember { mutableStateOf<Pair<Long?, String?>?>(null) }
    /** The next surface change happens under the door's full cover: no
     *  crossfade, nothing half-old half-new on screen. */
    var swapUnderCover by remember { mutableStateOf(false) }
    /** Through a room's door, or a cabinet's — ONE THING AT A TIME (Jim,
     *  2026-10-30: entering at once had "even more things competing and
     *  conflicting on screen"): the door opens, the dark behind it fills the
     *  screen, the place is entered under that cover and given a moment to
     *  load, then the cover lifts. Classic, or no fresh press: the crossfade. */
    fun throughDoor(cabinet: Boolean, arrive: () -> Unit) {
        val a = if (expressiveMotion && doorAnim == null) com.eumeter.app.ui.motion.MotionAnchor.take() else null
        if (a == null) { arrive(); return }
        val (r, c) = a
        val from = activeRoomId to activeDrawerUid
        doorTrip = DoorTrip(cabinet, r, c, from)
        doorAnim = DoorAnim(cabinet, r, c, reverse = false, onCovered = { swapUnderCover = true; arrive() },
            ready = {
                // The place is entered and its panels are in: the cover may
                // lift. uiState holds EVERY surface's panels, so the switch
                // itself is the signal. Until 2026-11-06 this looked at the
                // record's FIRST panel (a home panel, nearly always), so every
                // door waited out the whole 600 ms timeout — the "lil bit"
                // before a cabinet or room showed anything (Jim).
                val st = uiState as? HomeUiState.Success
                st != null && (activeRoomId to activeDrawerUid) != from
            })
    }
    // Where the surface went, to know a return trip when it comes.
    LaunchedEffect(activeRoomId, activeDrawerUid) {
        val now = activeRoomId to activeDrawerUid
        val trip = doorTrip
        if (trip != null) when {
            trip.to == null && now != trip.from -> trip.to = now
            trip.to != null && lastSurface == trip.to && now == trip.from -> {
                if (expressiveMotion) doorAnim = DoorAnim(trip.cabinet, trip.rect, trip.color, reverse = true, onCovered = {})
                doorTrip = null
            }
            trip.to != null && now != trip.to -> doorTrip = null
        }
        lastSurface = now
    }
    LaunchedEffect(editModeActive) { if (!editModeActive) editPicked = emptySet() }
    // A tap on the home corners while a drawer is open closes it (OpenDrawerGate).
    // An open drawer closes ITS way (shrinking into its panel, Motion.kt) —
    // asked through folderCloseRequest, not cut off.
    var folderCloseRequest by remember { mutableIntStateOf(0) }
    com.eumeter.app.ui.OpenDrawerGate.Register(compoundManageId != null || folderNavStack.isNotEmpty()) {
        compoundManageId = null
        if (folderNavStack.isNotEmpty()) folderCloseRequest++
    }
    // settingsPanelId drives the gear-icon PanelEditSheet. Lifted up here so the
    // sheet renders at the screen root (otherwise it nests inside HomePanelGrid
    // → verticalScroll Column and Box.fillMaxSize collapses to wrap-content).
    // SAVEABLE: "Edit metric" from the sheet navigates away, which disposes
    // this screen; on the way back the sheet must be there again to keep
    // editing (Jim, 2026-09-23: "currently it's gone after you hit save").
    var settingsPanelId  by rememberSaveable { mutableStateOf<Long?>(null) }
    // ORGANISE (OrganiseSheet): open, and the drawer it is focused on (null = the whole layer).
    var organiseOpen     by remember { mutableStateOf(false) }
    var organiseFocus    by remember { mutableStateOf<Long?>(null) }
    // Add chooser: dead-space taps and the + button offer "new metric" vs
    // "new panel from an existing metric" (the duplicates path) — once at
    // least one metric exists. In a room the panel path also chooses in-room
    // vs SUPER-ROOM.
    var addChooserOpen by remember { mutableStateOf(false) }
    var addPickMetric  by remember { mutableStateOf(false) }
    val noPanelHere by viewModel.noPanelHere.collectAsStateWithLifecycle()
    var noPanelOpen by remember { mutableStateOf(false) }
    val removedPanels by viewModel.removedPanels.collectAsStateWithLifecycle()
    var removedOpen by remember { mutableStateOf(false) }
    var addSuperRoom   by remember { mutableStateOf(false) }
    // Inside a cabinet the picker has two meanings (§17.5): PUT something
    // in this cabinet (the housing row moves) or JUST A WINDOW here.
    var addHouseHere   by remember { mutableStateOf(false) }
    var newDrawerDialog by remember { mutableStateOf(false) }
    /** "New widget": the kind chooser. */
    var newWidgetDialog by remember { mutableStateOf(false) }
    if (newWidgetDialog) com.eumeter.app.ui.widgets.NewWidgetDialog(
        onCreate = { name, spec -> viewModel.createWidget(name, spec); newWidgetDialog = false },
        onCreateMany = { items -> viewModel.createWidgets(items); newWidgetDialog = false },
        onDismiss = { newWidgetDialog = false },
    )
    // Another app's widget bound a moment ago (its own "Add to the home
    // screen", or the picker) lands on the page being looked at.
    val pinnedWidgets by com.eumeter.app.widget.PinInbox.pending.collectAsStateWithLifecycle()
    LaunchedEffect(pinnedWidgets) {
        if (pinnedWidgets.isNotEmpty()) com.eumeter.app.widget.PinInbox.take().forEach { viewModel.createWidget(it.name, it.spec, it.span) }
    }
    // The app drawer's long-press "Put on home" lands on the surface you
    // are looking at, through the same path as "New widget".
    val androidWidgetHost = com.eumeter.ui.widget.LocalWidgetHost.current as? com.eumeter.app.ui.widgets.AndroidWidgetHost
    androidx.compose.runtime.DisposableEffect(androidWidgetHost) {
        androidWidgetHost?.putOnHome = { items -> viewModel.createWidgets(items) }
        androidWidgetHost?.organise = { organiseFocus = null; organiseOpen = true }
        onDispose { androidWidgetHost?.putOnHome = null; androidWidgetHost?.organise = null }
    }
    /** "New drawer": the name prompt for an empty compound panel (DrawerPanel). */
    var newCompoundDialog by remember { mutableStateOf(false) }
    // The one-time vault import lives in Settings now (it is a record-level
    // move, not a panel); a finished import still refreshes this drawer's files.
    val importProgress by viewModel.importer.progress.collectAsStateWithLifecycle()
    // "Import a folder of notes here" — offered INSIDE a cabinet or drawer,
    // where the smoothest path is: make the cabinet, enter it, import into
    // it. Settings keeps the record-level entry for a fresh cabinet or room.
    var importUri by remember { mutableStateOf<android.net.Uri?>(null) }
    val importLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.OpenDocumentTree(),
    ) { uri -> if (uri != null) importUri = uri }
    // The classic view and its sort are device preferences: the last view
    // you chose is the one every drawer opens in until you switch again.
    val listView by viewModel.cabinetListView.collectAsStateWithLifecycle()
    val ingestBusy by viewModel.ingestBusy.collectAsStateWithLifecycle()
    val cabinetSort by viewModel.cabinetSort.collectAsStateWithLifecycle()
    val cabinetOpened by viewModel.cabinetOpened.collectAsStateWithLifecycle()
    val cabinetUses by viewModel.cabinetUses.collectAsStateWithLifecycle()
    var drawerFiles by remember { mutableStateOf<List<HomeViewModel.CabinetFile>>(emptyList()) }
    var folderPickerOpen by remember { mutableStateOf(false) }
    var filePickOpen by remember { mutableStateOf(false) }
    var folderPanelOpen by remember { mutableStateOf(false) }
    // every device's folder lists (eufiles), for a cabinet that shows a folder; re-read on entering a cabinet
    var fileCatalog by remember { mutableStateOf(com.eumeter.ui.files.core.Catalog(emptyList())) }
    LaunchedEffect(activeDrawerUid, importProgress?.finished) {
        // The last listing at once (the SAF walk takes a visible beat on
        // entry — Jim, 2026-11-06: "a lil bit before it shows more"), then
        // the fresh one when it lands.
        drawerFiles = activeDrawerUid?.let { viewModel.cachedDrawerFiles(it) } ?: emptyList()
        drawerFiles = activeDrawerUid?.let { viewModel.listDrawerFiles(it) } ?: emptyList()
    }
    // SEARCH WITHIN THIS CABINET (Jim). The breadcrumb's magnifier opens a
    // field under it and the surface becomes the results — names first,
    // then the notes whose text matches — for everything under the drawer
    // you stand in. Nothing typed yet shows the notes opened lately, which
    // is where "now where was that note" gets answered. Leaving the drawer
    // closes it; so does Back.
    // HOME AS A CABINET (§17.6): the same search from the home header's
    // magnifier covers the whole record — home is the top of the tree.
    var cabinetSearch by rememberSaveable(activeDrawerUid) { mutableStateOf(false) }
    // Another screen's search button (Log, a metric's history): open it here.
    // Not in the work task: its home only passes through on the way out,
    // and the real home must be the one that opens the search.
    val searchAsked by HomeNudge.openSearch.collectAsStateWithLifecycle()
    val inWorkTask = androidx.compose.ui.platform.LocalContext.current is com.eumeter.app.WorkTaskActivity
    LaunchedEffect(searchAsked) {
        if (searchAsked > 0L && !inWorkTask) { cabinetSearch = true; HomeNudge.openSearch.value = 0L }
    }
    // every device's folder lists: for a cabinet's linked folder, and for files in search
    LaunchedEffect(activeDrawerUid, folderPickerOpen, cabinetSearch, filePickOpen) {
        if (activeDrawerUid != null || cabinetSearch || filePickOpen) fileCatalog = viewModel.fileCatalog()
    }
    if (filePickOpen) com.eumeter.ui.filesmanager.FilePickerFlow(fileCatalog,
        onPick = { inv, e -> filePickOpen = false; viewModel.createWidget(e.name, com.eumeter.ui.widget.fileWidgetSpec(inv, e)) },
        onDismiss = { filePickOpen = false })
    // THE QUERY IS A STATE OBJECT read only by the field and the results
    // (rememberCabinetSearch): a letter typed recomposes those two, not this
    // whole screen. Reading it here, and running the search on every
    // keystroke on the main thread, was the lag from tap to letter (Jim,
    // 2026-10-25: "search is slow on mobile").
    val cabinetQueryState = rememberSaveable(activeDrawerUid) { mutableStateOf("") }
    BackHandler(enabled = cabinetSearch) { cabinetSearch = false; cabinetQueryState.value = "" }
    var searchEntries by remember { mutableStateOf<List<com.eumeter.ui.cabinet.SearchEntry>>(emptyList()) }
    LaunchedEffect(cabinetSearch, activeDrawerUid, allMetrics, drawers, drawerFiles) {
        val cur = activeDrawerUid
        searchEntries = when {
            !cabinetSearch -> emptyList()
            cur != null -> viewModel.searchEntries(cur, drawerFiles)
            else -> viewModel.searchHomeEntries()
        }
    }
    val homeListView by viewModel.homeListView.collectAsStateWithLifecycle()
    val recentNotes = remember(cabinetOpened, allMetrics, drawers) { viewModel.recentNotes() }
    // THE ROW MENU — long-press a row in the list or a search hit: Open,
    // Rename, Move to…, Delete. The door's gear already had rename and
    // delete; this is the same set reached the way a file manager reaches
    // it, and the one place a file can be removed (Jim: an emptied
    // drawer needs an easy way to go).
    val cabinetScope = rememberCoroutineScope()
    var renameItem by remember { mutableStateOf<DrawerListItem?>(null) }
    var moveItem by remember { mutableStateOf<DrawerListItem?>(null) }
    var moveDests by remember { mutableStateOf<List<com.eumeter.ui.cabinet.WindowDestination>>(emptyList()) }
    var deleteItem by remember { mutableStateOf<DrawerListItem?>(null) }
    fun openListItem(item: DrawerListItem) {
        when (item.kind) {
            DrawerListItem.Kind.CABINET,
            DrawerListItem.Kind.DRAWER -> viewModel.enterDrawerView(item.key.removePrefix("drawer:"))
            DrawerListItem.Kind.NOTE ->
                item.key.removePrefix("note:").toLongOrNull()?.let {
                    if (viewModel.sessionGateOk()) { viewModel.markCabinetOpened(item.key); onOpenNote(it) }
                }
            DrawerListItem.Kind.PANEL -> when {
                item.key.startsWith("room:") ->
                    item.key.removePrefix("room:").toLongOrNull()?.let { viewModel.enterRoomView(it) }
                // A housed metric (search) or a metric panel (list): its data view.
                item.key.startsWith("metric:") ->
                    item.key.removePrefix("metric:").toLongOrNull()?.let { viewModel.markCabinetOpened(item.key); onViewMetricLog(it) }
                item.key.startsWith("panel:") ->
                    item.key.removePrefix("panel:").toLongOrNull()?.let { pid ->
                        (uiState as? HomeUiState.Success)?.panels?.firstOrNull { it.panel.id == pid }
                            ?.metrics?.singleOrNull()?.let { onViewMetricLog(it.id) }
                    }
            }
            DrawerListItem.Kind.FILE -> com.eumeter.ui.filesmanager.EFileKey.parse(item.key)?.let { (dev, uid, path) ->
                openInEufiles(context, dev, uid, path)
            } ?: drawerFiles.firstOrNull { "file:" + it.uri == item.key }?.let {
                    viewModel.markCabinetOpened(item.key); openCabinetFile(context, it)
                }
        }
    }
    /** The metric behind a row — a note, a housed metric hit, or a single-metric panel. */
    fun rowMetricId(item: DrawerListItem): Long? = when {
        item.key.startsWith("note:") -> item.key.removePrefix("note:").toLongOrNull()
        item.key.startsWith("metric:") -> item.key.removePrefix("metric:").toLongOrNull()
        item.key.startsWith("panel:") -> item.key.removePrefix("panel:").toLongOrNull()?.let { pid ->
            (uiState as? HomeUiState.Success)?.panels?.firstOrNull { it.panel.id == pid }
                ?.takeIf { it.childPanels.isEmpty() }?.metrics?.singleOrNull()?.id
        }
        else -> null
    }
    fun cabinetActions(item: DrawerListItem): List<RowAction> = buildList {
        add(RowAction("Open") { openListItem(item) })
        when (item.kind) {
            DrawerListItem.Kind.CABINET, DrawerListItem.Kind.DRAWER -> {
                val uid = item.key.removePrefix("drawer:")
                val row = drawers[uid]
                add(RowAction("Rename\u2026") { renameItem = item })
                if (item.kind == DrawerListItem.Kind.DRAWER) {
                    add(RowAction("Move to\u2026") { moveDests = viewModel.drawerDestinations(uid); moveItem = item })
                }
                val system = row != null && com.eumeter.app.domain.sync.SyncStamp.isUnsortedUid(uid, row.roomUid)
                if (!system) {
                    add(RowAction("Delete", destructive = true) {
                        // Empty: gone at once. Anything inside: asked first.
                        if (viewModel.drawerContents(uid) == 0) viewModel.deleteDrawer(uid) else deleteItem = item
                    })
                }
            }
            DrawerListItem.Kind.NOTE -> {
                val id = item.key.removePrefix("note:").toLongOrNull() ?: return@buildList
                add(RowAction("Rename\u2026") { renameItem = item })
                add(RowAction("Move to\u2026") {
                    cabinetScope.launch { moveDests = viewModel.noteDestinations(id); moveItem = item }
                })
                // Delete = archive, asked first (Jim, 2026-10-26).
                add(RowAction("Delete", destructive = true) { deleteItem = item })
            }
            DrawerListItem.Kind.FILE -> add(RowAction("Delete", destructive = true) { deleteItem = item })
            // A metric row (§17): housed things move like notes do.
            DrawerListItem.Kind.PANEL -> rowMetricId(item)?.let { id ->
                add(RowAction("Rename\u2026") { renameItem = item })
                add(RowAction("Move to\u2026") {
                    cabinetScope.launch { moveDests = viewModel.noteDestinations(id); moveItem = item }
                })
            }
        }
    }
    val requestAddPanel: () -> Unit = {
        if (allMetrics.isEmpty()) onCreatePanel(null)
        else { addPickMetric = false; addSuperRoom = false; addHouseHere = false; addChooserOpen = true }
    }
    // Surface switches close every panel-scoped overlay. These states are
    // hoisted ABOVE key(activeRoomId): a folder, compound manager or edit
    // sheet opened INSIDE a room would survive the exit and sit over the main
    // home eating input — an invisible blocker that reads as a frozen screen.
    // Only on a REAL surface switch: this effect also runs on the first
    // composition after returning from the metric editor, where it wiped
    // the restored settingsPanelId and the sheet never came back.
    var seenRoomId by rememberSaveable { mutableStateOf(activeRoomId) }
    LaunchedEffect(activeRoomId) {
        if (seenRoomId == activeRoomId) return@LaunchedEffect
        seenRoomId       = activeRoomId
        folderNavStack   = emptyList()
        compoundManageId = null
        settingsPanelId  = null
        addChooserOpen   = false
    }
    val recentlyLoggedMetricIds by viewModel.recentlyLoggedMetricIds.collectAsStateWithLifecycle()
    val manualEntryState by viewModel.manualEntryState.collectAsStateWithLifecycle()

    // The capture overlay scopes to a room ONLY while its surface is truly
    // on screen — leaving this screen (log, settings, editors) must never
    // leave captures silently room-stamped.
    androidx.compose.runtime.DisposableEffect(Unit) {
        viewModel.setHomeVisible(true)
        onDispose { viewModel.setHomeVisible(false) }
    }

    // Back: close folder-access overlay, then compound manage, then exit
    // edit-mode, then leave the room the way it was ENTERED (the eumeter home
    // button is the jump-straight-home path), then exit app.
    // BACK ON THE BARE HOME, AS THE LAUNCHER: nothing. finish() here had
    // Android relaunch the home activity at once — the system's close/open
    // transition, a black window, the grid rebuilt — "plays an animation to
    // get back to the same point" (Jim, 2026-11-06). As an ordinary app,
    // Back still leaves.
    val launcherModeHere = rememberLauncherMode()
    BackHandler(enabled = true) {
        when {
            // The search's own handler above is registered EARLIER than this
            // one, and the dispatcher asks the latest first — so Back while
            // searching fell through to here and left the drawer, or closed
            // the app. Closing the search is this handler's first answer.
            cabinetSearch            -> { cabinetSearch = false; cabinetQueryState.value = "" }
            folderNavStack.isNotEmpty() -> folderNavStack = folderNavStack.dropLast(1)
            compoundManageId != null -> compoundManageId = null
            editModeActive           -> viewModel.exitEditMode()
            activeDrawerUid != null  -> viewModel.backRoomView()
            activeRoomId != null     -> viewModel.backRoomView()
            launcherModeHere         -> Unit
            else                     -> activity?.finish()
        }
    }

    // HOME BACKGROUND IMAGE (Jim, 2026-10-25): a picture of your own behind
    // the home grid — chosen in Settings, device-local (the file is this
    // device's). Rooms keep their own colour; the picture is home's.
    val backdropSettingsVm: com.eumeter.app.ui.screens.settings.SettingsViewModel = hiltViewModel()
    // THE PLACE'S PICTURE (Jim, 2026-11-06): the main record's or the
    // room's, synced with its folder; a cabinet shows its room's.
    val homeBackgroundPath by viewModel.backgroundPath.collectAsStateWithLifecycle()
    val backdropLifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current
    androidx.compose.runtime.DisposableEffect(backdropLifecycle) {
        val obs = androidx.lifecycle.LifecycleEventObserver { _, e ->
            if (e == androidx.lifecycle.Lifecycle.Event.ON_RESUME) viewModel.refreshBackground()
        }
        backdropLifecycle.lifecycle.addObserver(obs)
        onDispose { backdropLifecycle.lifecycle.removeObserver(obs) }
    }
    // SWIPE DOWN AT THE TOP OPENS NOTIFICATIONS (Settings switch; through
    // euhome). Decided BEFORE the page gets the drag: at the top, a
    // downward drag is the shade's — it is consumed, the page stays put,
    // and past a thumb's travel the shade is asked for once per gesture.
    // Anywhere else, or dragging up, is scrolling and nothing here
    // touches it. (The first version listened AFTER the page, where the
    // stretch effect had already eaten the pull — the exact reverse of
    // the intention, Jim, 2026-10-28.)
    val swipeDownNotifications by backdropSettingsVm.homeSwipeDownNotifications.collectAsStateWithLifecycle()
    val shadeCtx = androidx.compose.ui.platform.LocalContext.current
    val shadePullPx = with(androidx.compose.ui.platform.LocalDensity.current) { SHADE_PULL_DP.dp.toPx() }
    val shadePull = remember(scrollState, shadePullPx) {
        object : androidx.compose.ui.input.nestedscroll.NestedScrollConnection {
            var pulled = 0f
            var fired = false
            /** A finger went down or came up: whatever was pulled belonged to that press. */
            fun pressBoundary() { pulled = 0f; fired = false }
            /** Open past the full pull, close again once taken back below half of it. */
            fun follow() {
                if (!fired && pulled > shadePullPx) { fired = true; com.eumeter.app.data.launcher.Euhome.notifications(shadeCtx) }
                else if (fired && pulled < shadePullPx * 0.5f) { fired = false; com.eumeter.app.data.launcher.Euhome.closeShade(shadeCtx) }
            }
            // ONCE IT IS THE SHADE'S, THE PRESS IS THE SHADE'S (Jim,
            // 2026-10-31: "once it's shade it's no longer scroll"; "if scroll
            // back up again in same hold the notification shade goes back up
            // again too, never scrolling anything on the home meanwhile"):
            // from the first bit of pull to the finger lifting, every scroll
            // is the shade's — down opens it, back up closes it again.
            override fun onPreScroll(
                available: androidx.compose.ui.geometry.Offset,
                source: androidx.compose.ui.input.nestedscroll.NestedScrollSource,
            ): androidx.compose.ui.geometry.Offset {
                if (source != androidx.compose.ui.input.nestedscroll.NestedScrollSource.UserInput || pulled <= 0f) return androidx.compose.ui.geometry.Offset.Zero
                pulled = (pulled + available.y).coerceAtLeast(0.5f)
                follow()
                return androidx.compose.ui.geometry.Offset(0f, available.y)
            }
            // Begun AFTER the children have scrolled (Jim, 2026-10-29:
            // "when scrolling up within a panel can't do when otherwise at
            // top, gesture takes it"): a panel that can still scroll
            // consumes its own pull first; only what nothing wanted — the
            // home column at its top — starts the shade. Consumed here so
            // the column's overscroll never stretches under it.
            override fun onPostScroll(
                consumed: androidx.compose.ui.geometry.Offset,
                available: androidx.compose.ui.geometry.Offset,
                source: androidx.compose.ui.input.nestedscroll.NestedScrollSource,
            ): androidx.compose.ui.geometry.Offset {
                if (source != androidx.compose.ui.input.nestedscroll.NestedScrollSource.UserInput) return androidx.compose.ui.geometry.Offset.Zero
                if (available.y > 0f && consumed.y == 0f && scrollState.value == 0) {
                    pulled += available.y
                    follow()
                    return androidx.compose.ui.geometry.Offset(0f, available.y)
                }
                return androidx.compose.ui.geometry.Offset.Zero
            }
            // A pull ends where the finger lifts — slow or fast, no fling of
            // it ever reaches the page.
            override suspend fun onPreFling(available: androidx.compose.ui.unit.Velocity): androidx.compose.ui.unit.Velocity =
                if (pulled > 0f) available else androidx.compose.ui.unit.Velocity.Zero
        }
    }
    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
    // THE PICTURE IS FOR THE GRID. Search results and the list views (a
    // cabinet's, or home as a list) are text on the theme background: over a
    // light picture their white words vanished (Jim, 2026-11-06), and the
    // 45 % wash can't fix a photo it never saw. Rooms keep their own colour.
    val backdropShown = homeBackgroundPath != null && !cabinetSearch &&
        !(listView && activeDrawerUid != null) && !(homeListView && activeDrawerUid == null)
    // Composed whenever there is a picture, drawn only when shown: leaving
    // it in composition keeps the decoded bitmap, so closing a search or a
    // list view does not re-decode the photo and pop it in late.
    homeBackgroundPath?.let { HomeBackdrop(it, shown = backdropShown) }
    // Pages get at least the full viewport height so horizontal page swipes
    // work anywhere on screen — including low, panel-free dead space.
    val pagerMinHeight = maxHeight
    val inRoomChrome = activeRoomId != null
    // Scroll resets on surface change; the state cleanup itself lives in the
    // ViewModel (transition-only) so screen re-entry never resets anything.
    // Reset AFTER the outgoing surface has fully faded (80ms) — resetting at
    // t=0 visibly yanked the still-showing old surface to the top.
    // EACH SURFACE KEEPS ITS PLACE (Jim, 2026-10-31: "going back from
    // cabinet the scroll resets and then the back into the cabinet animation
    // isn't lined up with where the cabinet actually is"): the scroll a
    // surface had is remembered when it is left and given back on return,
    // so the door is where the return animation goes. A new place: the top.
    val surfaceScroll = remember { HashMap<Pair<Long?, String?>, Int>() }
    var scrollSurface by remember { mutableStateOf<Pair<Long?, String?>?>(null) }
    LaunchedEffect(activeRoomId, activeDrawerUid) {
        val now = activeRoomId to activeDrawerUid
        scrollSurface?.takeIf { it != now }?.let { surfaceScroll[it] = scrollState.value }
        scrollSurface = now
        delay(80)
        val back = surfaceScroll[now] ?: 0
        if (back > 0) {
            // Once the surface is tall enough to hold it (it may still be loading).
            kotlinx.coroutines.withTimeoutOrNull(600) {
                snapshotFlow { scrollState.maxValue }.first { it >= back }
            }
            scrollState.scrollTo(back)
        } else scrollState.scrollTo(0)
    }
    // THE FREEZE ON LEAVING A ROOM — the first time it was ever recorded
    // (freeze.log, 2026-09-16 23:34, a stall the process died in). The main
    // thread was live-locked inside Compose's window-insets modifier: each
    // snapshot apply re-ran InsetsPaddingModifier.onModifierLocalsUpdated,
    // which wrote its consumed-insets state, which triggered the next apply,
    // with the UnionInsets chain one level deeper every pass (sixteen nested
    // equals calls in the last sample; 471 MB RSS at the kill). What set it
    // off: this chain used to INSERT a statusBarsPadding() node in front of
    // navigationBarsPadding() the moment a room was left. Editing an insets
    // chain in place is what loops; the status-bar inset is therefore applied
    // as a plain top padding whose VALUE changes, so the modifier chain keeps
    // the same shape on every surface.
    val statusBarTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    Column(
        modifier = Modifier
            .padding(top = if (inRoomChrome) 0.dp else statusBarTop)
            .navigationBarsPadding()
            // Scroll is always enabled. In edit mode the gesture surface inside HomePanelGrid
            // consumes all events that land on panels, so there is no conflict with drag/resize.
            // Dead-space drags (touching between panels) propagate unconsumed to this scroll,
            // letting the user reach panels below the fold.
            .let {
                if (swipeDownNotifications && !inRoomChrome) it
                    // Each press starts and ends clean: a pull is measured from
                    // its own finger-down, however slowly it moves (the old
                    // 300 ms idea of "a new press" lost every slow pull).
                    .pointerInput(shadePull) {
                        awaitEachGesture {
                            // Cleared at the DOWN only: the lift is followed by the
                            // page's fling, which must still see the pull to be held.
                            awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                            shadePull.pressBoundary()
                        }
                    }
                    .nestedScroll(shadePull)
                else it
            }
            .let {
                if (editModeActive) it.fillMaxWidth().verticalScroll(scrollState)
                // No global clickable here — taps on panels must NEVER fire onCreatePanel.
                // Add-panel-on-empty-tap is handled inside HomePanelGrid via a hit-tested
                // pointerInput that only fires when the tap lands outside every panel,
                // plus the dedicated "+ add a panel" zone below the grid.
                else it.fillMaxSize().verticalScroll(scrollState)
            }
            .let { if (inRoomChrome) it else it.padding(horizontal = 16.dp) },
    ) {
        // ── Room mode: a room is its own sub-app. Full-bleed banner in the
        // room's colour owns the very top of the screen; the gear here is the
        // ROOM's gear; the normal home header disappears entirely.
        // One-shot nudge for the legacy direct-to-cloud setup: offered
        // once with a safe default and full reassurance (beta data-loss
        // scars — users panic when storage questions appear). "Later"
        // parks it in Settings; it never nags again.
        if (viewModel.cloudMigrationPrompt.collectAsStateWithLifecycle().value) {
            AlertDialog(
                onDismissRequest = { viewModel.dismissCloudMigrationPrompt() },
                title = { Text("eumeter records. eusync carries.") },
                text = {
                    Text(
                        "Your record currently writes straight into your cloud " +
                            "folder \u2014 the old way. The new way: eumeter keeps " +
                            "your record on this phone, and the eusync companion " +
                            "carries it onward in the " +
                            "background.\n\nOne guided minute sets it up. Nothing " +
                            "is deleted or moved in your cloud \u2014 everything " +
                            "you have stays where it is, and your other devices " +
                            "keep working unchanged. If now isn't the time, this " +
                            "waits in Settings \u2192 Backups & sync.",
                    )
                },
                confirmButton = {
                    Button(onClick = {
                        viewModel.dismissCloudMigrationPrompt()
                        // Straight into the action: the picker opens NOW, on
                        // this screen — no detour through Settings.
                        com.eumeter.app.ui.screens.settings.MoveNudge.request.value = true
                    }) { EuLabel("Set it up (recommended)") }
                },
                dismissButton = {
                    TextButton(onClick = { viewModel.dismissCloudMigrationPrompt() }) {
                        EuLabel("Later")
                    }
                },
            )
        }
        val chromeRoom = activeRoomId?.let { rooms[it] }
        var roomSettingsOpen by remember { mutableStateOf(false) }
        if (chromeRoom != null) {
            // The room's own Unsorted (§17.8), reachable as home's is from the
            // gear — only when it exists, never made by looking for it.
            val roomUnsorted = drawers.values.firstOrNull { d ->
                d.roomUid == chromeRoom.uid && com.eumeter.app.domain.sync.SyncStamp.isUnsortedUid(d.uid, d.roomUid)
            }
            RoomModeHeader(
                room      = chromeRoom,
                session   = activeSessions[chromeRoom.id],
                onExit    = { viewModel.exitRoomView() },
                onGear    = { roomSettingsOpen = true },
                onUnsorted = roomUnsorted?.let { u -> { viewModel.enterDrawerView(u.uid) } },
                onNoPanel  = if (noPanelHere.isNotEmpty()) ({ noPanelOpen = true }) else null,
                onRemovedPanels = if (removedPanels.isNotEmpty()) ({ removedOpen = true }) else null,
                onStart   = { viewModel.requestStartSession(chromeRoom.id) },
                onPause   = { viewModel.pauseSession(chromeRoom.id) },
                onResume  = { viewModel.resumeSession(chromeRoom.id) },
                onEnd     = { viewModel.endSession(chromeRoom.id) },
                onDiscard = { viewModel.discardSession(chromeRoom.id) },
            )
            // Removing a SHARED room's door asks what was meant: leave, or tidy.

            viewModel.doorLeavePrompt.collectAsStateWithLifecycle().value?.let { prompt ->
                AlertDialog(
                    onDismissRequest = { viewModel.dismissDoorPrompt() },
                    title = { Text("\u201C${prompt.roomName}\u201D is a shared room") },
                    text = {
                        Text(
                            "Remove just the room door from your home screen (the room keeps " +
                                "syncing, and eusync can bring the door back), or leave " +
                                "the room entirely \u2014 what you recorded stays yours, " +
                                "nothing new arrives, and the room lives on for the others.",
                        )
                    },
                    confirmButton = {
                        TextButton(onClick = { viewModel.removeDoorOnly(prompt) }) {
                            EuLabel("Remove room door only")
                        }
                    },
                    dismissButton = {
                        Row {
                            TextButton(onClick = { viewModel.dismissDoorPrompt() }) {
                                EuLabel("Cancel")
                            }
                            TextButton(onClick = { viewModel.leaveRoomFromPrompt(prompt) }) {
                                Text("Leave room", color = MaterialTheme.colorScheme.error, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    },
                )
            }
            if (roomSettingsOpen) {
                val linkedUids by viewModel.linkedRoomUids.collectAsStateWithLifecycle()
                RoomSettingsDialog(
                    onCreateTag     = { viewModel.addTag(it) },
                    room          = chromeRoom,
                    // Shared = linked here, marked live, OR CARRIED BY EUSYNC —
                    // the last is what a room shared in place looks like,
                    // and without it the dialog offered "Store in personal
                    // data" for a room that cannot be (Jim).
                    isShared      = chromeRoom.uid in linkedUids || runCatching {
                        org.json.JSONObject(chromeRoom.config).optBoolean("sharedLive")
                    }.getOrDefault(false) ||
                        com.eumeter.app.ui.EusyncRooms.carryOf(context, chromeRoom.name) != null,
                    onSave        = { updated -> viewModel.updateRoom(updated); roomSettingsOpen = false },
                    onDismiss     = { roomSettingsOpen = false },
                    roomBackground = viewModel.roomHasBackground(chromeRoom.id),
                    onSetBackground = { viewModel.setBackground(chromeRoom.id, it) },
                    onCreateSurvey = onCreateSurvey,
                    onEditSurvey   = onEditSurvey,
                    onRepaint      = { hex -> viewModel.repaintRoomContents(chromeRoom.id, hex) },
                    layoutOffers   = viewModel.layoutOffers.collectAsStateWithLifecycle().value,
                    onLoadLayouts  = { viewModel.loadLayoutOffers(chromeRoom.id) },
                    onAdoptLayout  = { viewModel.adoptRoomLayout(chromeRoom.id, it) },
                    buildShareText = { cb -> viewModel.exportRoomText(chromeRoom, cb) },
                    availableTags = viewModel.availableTagNames.collectAsStateWithLifecycle().value,
                    availableSurveys = viewModel.activeSurveys.collectAsStateWithLifecycle().value,
                    onArchive     = { viewModel.archiveRoom(chromeRoom.id) },
                    onDelete      = { viewModel.deleteRoom(chromeRoom.id) },
                )
            }
        }
        // A drop on a cabinet door, on ANY surface — home and cabinets most
        // of all (the window case): move in, or make a drawer of the two.
        viewModel.drawerDropAsk.collectAsStateWithLifecycle().value?.let { ask ->
            AlertDialog(
                onDismissRequest = { viewModel.dismissDrawerDrop() },
                title = { Text("Into \u201C${ask.cabinetName}\u201D?") },
                text = {
                    Text(
                        if (ask.doorInsideDrawer)
                            "Move ${ask.thingName} into the cabinet \u2014 it will show there, not here \u2014 " +
                                "or put it in this drawer beside the cabinet door, where it stays."
                        else
                            "Move ${ask.thingName} into the cabinet \u2014 it will show there, not here \u2014 " +
                                "or make a drawer here holding the cabinet door and ${ask.thingName}, so both stay in view.",
                    )
                },
                confirmButton = {
                    TextButton(onClick = { viewModel.drawerDropMoveIn(ask) }) { EuLabel("Move in") }
                },
                dismissButton = {
                    Row {
                        TextButton(onClick = { viewModel.dismissDrawerDrop() }) { EuLabel("Cancel") }
                        TextButton(onClick = { viewModel.drawerDropMakeDrawer(ask) }) {
                            EuLabel(if (ask.doorInsideDrawer) "Into the drawer" else "Make a drawer")
                        }
                    }
                },
            )
        }
        Column(Modifier.let { if (inRoomChrome) it.padding(horizontal = 16.dp) else it }) {
        if (chromeRoom == null) {
        HomeHeader(
            onCreateClick = requestAddPanel,
            onBackdrop    = backdropShown,
            onNoPanel     = if (noPanelHere.isNotEmpty()) ({ noPanelOpen = true }) else null,
            onRemovedPanels = if (removedPanels.isNotEmpty()) ({ removedOpen = true }) else null,
            onNewNote     = { viewModel.createLooseNote { id -> onOpenNote(id) } },
            onOpenNote    = onOpenNote,
            onSearch      = { cabinetSearch = true },
            homeListView  = homeListView,
            onToggleHomeList = { viewModel.setHomeListView(!homeListView) },
            onArrange     = { viewModel.enterEditMode() },
            editMode      = editModeActive,
            onDone        = { viewModel.exitEditMode() },
            onOrganise    = { organiseFocus = null; organiseOpen = true },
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
        EusyncClosedNudge()
        // A BIG CHANGE IS LANDING — say so on the surface people look at.
        // The panels below are about to be replaced wholesale; drawing them
        // as if they were current, and taking taps into them, is what made
        // the app feel bricked with no explanation (2026-09-10).
        if (ingestBusy) {
            Surface(
                shape = MaterialTheme.shapes.small,
                color = MaterialTheme.colorScheme.secondaryContainer,
                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                ) {
                    androidx.compose.material3.CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                    )
                    Spacer(Modifier.width(10.dp))
                    Text(
                        "Applying a large sync — recording is paused until it lands.",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                    )
                }
            }
        }
        } // end !inRoom header gate
        // The dots sit close under the header (Jim, 2026-09-23: "the
        // space between the top bar and the 3 dots is dead space").
        Spacer(Modifier.height(4.dp))
        if (cabinetSearch && activeDrawerUid == null && chromeRoom == null) {
            // Searching home: the whole record, under the header.
            com.eumeter.ui.cabinet.CabinetSearchField(
                query = cabinetQueryState,
                onClose = { cabinetSearch = false; cabinetQueryState.value = "" },
                placeholder = "Search everything",
                modifier = Modifier.padding(bottom = 6.dp),
            )
        }

        activeDrawerUid?.let { cur ->
            val chain = drawerChain(drawers, cur)
            DrawerBreadcrumb(
                chain        = chain,
                onBack       = { viewModel.backRoomView() },
                onBackdrop   = backdropShown,
                listView     = listView,
                onToggleView = { viewModel.setCabinetListView(!listView) },
                onSearch     = { cabinetSearch = true },
                onTidy       = { viewModel.tidyDrawerSurface(cur) },
                onFolder     = { folderPickerOpen = true },
                hasFolder    = chain.lastOrNull()?.folderLink != null,
            )
            // A FOLDER SHOWN IN THIS CABINET (folderLink): its files, listed from
            // eufiles' folder lists; a tap hands the file to eufiles.
            val link = com.eumeter.ui.files.core.FolderLink.parse(chain.lastOrNull()?.folderLink)
            if (link != null) com.eumeter.ui.filesmanager.LinkedFolderStrip(fileCatalog, link, onClick = { folderPanelOpen = true },
                modifier = Modifier.padding(top = 6.dp))
            if (folderPickerOpen) com.eumeter.ui.filesmanager.FolderLinkPicker(fileCatalog, link,
                onPick = { l -> folderPickerOpen = false; viewModel.setCabinetFolderLink(cur, l) }, onDismiss = { folderPickerOpen = false })
            if (folderPanelOpen && link != null) com.eumeter.ui.filesmanager.LinkedFolderPanel(fileCatalog, link,
                onOpenFile = { inv, e -> openInEufiles(context, inv.source.deviceId, inv.source.uid, e.path) }, onDismiss = { folderPanelOpen = false })
            if (cabinetSearch) {
                com.eumeter.ui.cabinet.CabinetSearchField(
                    query = cabinetQueryState,
                    onClose = { cabinetSearch = false; cabinetQueryState.value = "" },
                    placeholder = "Search " + (chain.lastOrNull()?.name ?: "this cabinet"),
                    modifier = Modifier.padding(top = 6.dp),
                )
            } else if (drawerFiles.isNotEmpty() && !listView) {
                DrawerFilesStrip(files = drawerFiles, onOpen = { openCabinetFile(context, it) })
            }
            Spacer(Modifier.height(6.dp))
        }
        // The row menu's dialogs.
        renameItem?.let { item ->
            DrawerNameDialog(
                title = "Rename", initial = item.name,
                onConfirm = { n ->
                    when (item.kind) {
                        DrawerListItem.Kind.NOTE, DrawerListItem.Kind.PANEL -> rowMetricId(item)?.let { viewModel.renameNote(it, n) }
                        else -> viewModel.renameDrawer(item.key.removePrefix("drawer:"), n)
                    }
                    renameItem = null
                },
                onDismiss = { renameItem = null },
            )
        }
        moveItem?.let { item ->
            val isNote = item.kind == DrawerListItem.Kind.NOTE || item.kind == DrawerListItem.Kind.PANEL
            com.eumeter.ui.cabinet.WindowDestinationDialog(
                title = "Move \u201C${item.name}\u201D to\u2026",
                destinations = moveDests,
                blurb = if (isNote) "Its tile moves with it; any windows stay where they are."
                        else "The cabinet and everything in it move; its cabinet door follows onto the new parent's surface.",
                onPick = { d ->
                    if (isNote) {
                        rowMetricId(item)?.let { id ->
                            viewModel.fileNoteAt(id, d.key) { where ->
                                if (where != null) android.widget.Toast.makeText(context, "Now in $where", android.widget.Toast.LENGTH_SHORT).show()
                            }
                        }
                    } else {
                        com.eumeter.ui.cabinet.FilingKeys.drawerUidOf(d.key)?.let { viewModel.moveDrawer(item.key.removePrefix("drawer:"), it) }
                    }
                    moveItem = null
                },
                onDismiss = { moveItem = null },
            )
        }
        // THE ASK before removing a DRAWER with things in it (HomeViewModel.DrawerRemoveAsk).
        val drawerRemoveAsk by viewModel.drawerRemoveAsk.collectAsStateWithLifecycle()
        drawerRemoveAsk?.let { ask ->
            AlertDialog(
                onDismissRequest = { viewModel.dismissDrawerRemoveAsk() },
                title = { Text("Remove \u201C${ask.name}\u201D?") },
                text = {
                    Text(
                        "It holds ${ask.count} thing${if (ask.count == 1) "" else "s"}. Keep them and they go where the drawer was; " +
                            "remove them too and you decide, one by one, about anything that is on no other tile.",
                    )
                },
                confirmButton = {
                    TextButton(onClick = { viewModel.answerDrawerRemoveAsk(ask, keep = true) }) { EuLabel("Keep contents") }
                },
                dismissButton = {
                    Row {
                        TextButton(onClick = { viewModel.dismissDrawerRemoveAsk() }) { EuLabel("Cancel") }
                        TextButton(onClick = { viewModel.answerDrawerRemoveAsk(ask, keep = false) }) {
                            Text("Remove all", color = MaterialTheme.colorScheme.error, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                        }
                    }
                },
            )
        }
        // NO PANEL HERE (Jim, 2026-11-07): what is housed on this surface
        // with nothing on the grid for it. A tap opens it; the + puts a
        // panel or door back here; the archive box is the explicit act the
        // removal no longer performs; the bin deletes, after its ask.
        if (noPanelOpen) {
            LaunchedEffect(noPanelHere.isEmpty()) { if (noPanelHere.isEmpty()) noPanelOpen = false }
            AlertDialog(
                onDismissRequest = { noPanelOpen = false },
                title = { Text("No tile here") },
                text = {
                    val byKey = remember(noPanelHere) { noPanelHere.associateBy { it.key } }
                    com.eumeter.ui.cabinet.NoPanelList(
                        items = noPanelHere.map {
                            com.eumeter.ui.cabinet.PickItem(
                                key = it.key, name = it.name, kind = it.kind, isNote = it.isNote,
                                isCabinet = it.drawerUid != null, isRoom = it.roomId != null,
                            )
                        },
                        onOpen = { p ->
                            val item = byKey[p.key] ?: return@NoPanelList
                            val id = item.metricId
                            when {
                                id != null && item.isNote -> { noPanelOpen = false; onOpenNote(id) }
                                id != null -> { noPanelOpen = false; onViewMetricLog(id) }
                                else -> viewModel.putHere(item)
                            }
                        },
                        onPut = { p -> byKey[p.key]?.let { viewModel.putHere(it) } },
                        onArchive = { p -> byKey[p.key]?.metricId?.let { viewModel.archiveFromNoPanel(it) } },
                        onDelete = { p -> byKey[p.key]?.let { viewModel.deleteFromNoPanel(it) } },
                    )
                },
                confirmButton = { TextButton(onClick = { noPanelOpen = false }) { EuLabel("Done") } },
            )
        }
        // REMOVED PANELS (Jim, 2026-11-09): the record's synced shelf of what left
        // any device's grid with content; Restore puts one back as it was.
        if (removedOpen) {
            LaunchedEffect(removedPanels.isEmpty()) { if (removedPanels.isEmpty()) removedOpen = false }
            AlertDialog(
                onDismissRequest = { removedOpen = false },
                title = { Text("Removed tiles") },
                text = {
                    com.eumeter.ui.cabinet.RemovedPanelsList(
                        items = removedPanels,
                        onRestore = { viewModel.restoreRemovedPanel(it.id) },
                    )
                },
                confirmButton = { TextButton(onClick = { removedOpen = false }) { EuLabel("Done") } },
            )
        }
        // THE ASK before the last door of an EMPTY cabinet goes (Jim,
        // 2026-11-07: "any time something is deleted or archived it should
        // confirm … ambiguous if the user wants to remove the door or the
        // cabinet itself"): the door alone, or the cabinet with it.
        val cabinetDoorAsk by viewModel.cabinetDoorAsk.collectAsStateWithLifecycle()
        cabinetDoorAsk?.let { ask ->
            AlertDialog(
                onDismissRequest = { viewModel.dismissCabinetDoorAsk() },
                title = { Text("Remove the cabinet door to \u201C${ask.name}\u201D?") },
                text = {
                    Text(
                        "The cabinet is empty and this is its only door. Remove just the cabinet door and the cabinet stays " +
                            "\u2014 out of view until you put a door or window to it out again. Delete the cabinet too and it " +
                            "leaves every list. Undo brings back what went.",
                    )
                },
                confirmButton = {
                    TextButton(onClick = { viewModel.answerCabinetDoorAsk(ask, deleteCabinet = false) }) { EuLabel("Remove cabinet door") }
                },
                dismissButton = {
                    Row {
                        TextButton(onClick = { viewModel.dismissCabinetDoorAsk() }) { EuLabel("Cancel") }
                        TextButton(onClick = { viewModel.answerCabinetDoorAsk(ask, deleteCabinet = true) }) {
                            Text("Delete cabinet", color = MaterialTheme.colorScheme.error, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                        }
                    }
                },
            )
        }
        // THE ASK before a removal leaves anything on no panel (HomeViewModel.RemovalReview):
        // each thing decided on its own — a note to Unsorted or the archive,
        // a tracker kept or archived. Nothing changes until answered.
        val removalReview by viewModel.removalReview.collectAsStateWithLifecycle()
        removalReview?.let { review ->
            fun keepLabel(i: HomeViewModel.RemovalItem) = when {
                i.isNote && i.inUnsorted -> "Keep in Unsorted"
                i.isNote -> "Move to Unsorted"
                else -> "Keep"
            }
            if (review.items.size == 1) {
                val i = review.items[0]
                AlertDialog(
                    onDismissRequest = { viewModel.dismissRemovalReview() },
                    title = { Text("\u201C${i.name}\u201D is on no other tile") },
                    text = {
                        Text(
                            if (i.isNote) "Move it to Unsorted, or archive it \u2014 every word is kept, and Manage \u203A Archived brings it back."
                            else "Keep it (${review.keepMeans}), or archive it \u2014 every entry is kept, and Manage \u203A Archived brings it back.",
                        )
                    },
                    confirmButton = {
                        TextButton(onClick = { viewModel.answerRemovalReview(review, mapOf(i.metricId to false)) }) { EuLabel(keepLabel(i)) }
                    },
                    dismissButton = {
                        Row {
                            TextButton(onClick = { viewModel.dismissRemovalReview() }) { EuLabel("Cancel") }
                            TextButton(onClick = { viewModel.answerRemovalReview(review, mapOf(i.metricId to true)) }) {
                                Text("Archive", color = MaterialTheme.colorScheme.error, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    },
                )
            } else {
                var archive by remember(review) { mutableStateOf(review.items.associate { it.metricId to false }) }
                AlertDialog(
                    onDismissRequest = { viewModel.dismissRemovalReview() },
                    title = { Text("${review.items.size} things are on no other tile") },
                    text = {
                        Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                            Text(
                                "Decide each one. Archived things keep all their data and come back from Manage \u203A Archived. " +
                                    "A kept tracker: ${review.keepMeans}.",
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.padding(bottom = 8.dp),
                            )
                            review.items.forEach { i ->
                                Text(i.name, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(bottom = 6.dp)) {
                                    FilterChip(
                                        selected = archive[i.metricId] != true,
                                        onClick = { archive = archive + (i.metricId to false) },
                                        label = { Text(keepLabel(i), maxLines = 1) },
                                    )
                                    FilterChip(
                                        selected = archive[i.metricId] == true,
                                        onClick = { archive = archive + (i.metricId to true) },
                                        label = { Text("Archive", maxLines = 1) },
                                    )
                                }
                            }
                        }
                    },
                    confirmButton = { TextButton(onClick = { viewModel.answerRemovalReview(review, archive) }) { EuLabel("Done") } },
                    dismissButton = { TextButton(onClick = { viewModel.dismissRemovalReview() }) { EuLabel("Cancel") } },
                )
            }
        }
        deleteItem?.let { item ->
            val isFile = item.kind == DrawerListItem.Kind.FILE
            val isNote = item.kind == DrawerListItem.Kind.NOTE
            val inside = if (isFile || isNote) 0 else viewModel.drawerContents(item.key.removePrefix("drawer:"))
            AlertDialog(
                onDismissRequest = { deleteItem = null },
                title = { Text("Delete \u201C${item.name}\u201D?") },
                text = {
                    Text(
                        when {
                            isFile -> "The file is removed from the record folder. This cannot be undone."
                            isNote -> "It goes to the archive: every word and every version is kept, and Manage \u203A Archived brings it back to where it was."
                            else -> "Everything inside \u2014 $inside thing${if (inside == 1) "" else "s"} (notes, metrics, cabinets) \u2014 is archived (history kept); the cabinet and its cabinet doors are removed."
                        },
                    )
                },
                confirmButton = {
                    TextButton(onClick = {
                        if (isNote) {
                            item.key.removePrefix("note:").toLongOrNull()?.let { viewModel.archiveNote(it) }
                        } else if (isFile) {
                            viewModel.deleteCabinetFile(item.key.removePrefix("file:")) { ok ->
                                if (!ok) android.widget.Toast.makeText(context, "Could not delete ${item.name}", android.widget.Toast.LENGTH_SHORT).show()
                                cabinetScope.launch { drawerFiles = activeDrawerUid?.let { viewModel.listDrawerFiles(it) } ?: emptyList() }
                            }
                        } else viewModel.deleteDrawer(item.key.removePrefix("drawer:"))
                        deleteItem = null
                    }) { Text("Delete", color = MaterialTheme.colorScheme.error, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis) }
                },
                dismissButton = { TextButton(onClick = { deleteItem = null }) { EuLabel("Cancel") } },
            )
        }
        if (activeRoomId == null && activeSessions.isNotEmpty()) {
            // Sessions keep running while you're back on the main home — a slim
            // tinted strip per active session so none is ever forgotten.
            activeSessions.values.forEach { session ->
                val room = rooms[session.roomId] ?: return@forEach
                val accent = parseColorOrNull(HomeViewModel.roomBannerColor(room))
                    ?: MaterialTheme.colorScheme.primary
                Surface(
                    shape    = MaterialTheme.shapes.small,
                    color    = accent.copy(alpha = 0.15f),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 2.dp)
                        .clickable { viewModel.enterRoomView(session.roomId) },
                ) {
                    Text(
                        text     = room.name +
                            if (session.pauseStartedAt != null) "  ·  session paused — tap to return"
                            else "  ·  session active — tap to return",
                        style    = MaterialTheme.typography.labelMedium,
                        color    = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    )
                }
            }
            Spacer(Modifier.height(6.dp))
        }
        Spacer(Modifier.height(2.dp))

        // Surface switch = a clean SEQUENCED fade-through: the old surface
        // fades fully out (80ms) FIRST, then the new one fades in with a
        // slight grow — from the tapped door when entering a room. Never two
        // live grids on screen at once: the old overlapped crossfade plus the
        // shared scroll/pager state was exactly the artifact factory.
        AnimatedContent(
            targetState = activeRoomId to activeDrawerUid,
            modifier = Modifier.onGloballyPositioned { surfaceBounds = it.boundsInRoot() },
            // As simple as possible (Jim): a plain quick crossfade — no
            // scale, no sequenced delay (the 80ms gap flashed the background
            // and the grow-pop read as a glitch). The exit surface staying
            // DEAF to shared page/scroll state (below) is what makes even an
            // overlapped crossfade artifact-free.
            // EXPRESSIVE (Settings › Motion): through a door, the new surface
            // grows out of the opening the door left (DoorOverlay) while the
            // old one gives way — the crossfade stays for everything else.
            transitionSpec = {
                val c = surfaceBounds
                val trip = doorTrip
                fun originOf(r: androidx.compose.ui.geometry.Rect) = androidx.compose.ui.graphics.TransformOrigin(
                    ((r.center.x - c!!.left) / c.width).coerceIn(0f, 1f),
                    ((r.center.y - c.top) / c.height).coerceIn(0f, 1f),
                )
                val ease = androidx.compose.animation.core.FastOutSlowInEasing
                when {
                    // IN THROUGH A DOOR: swapped under the door's full cover.
                    swapUnderCover ->
                        androidx.compose.animation.EnterTransition.None togetherWith androidx.compose.animation.ExitTransition.None
                    c == null || c.width <= 0f || c.height <= 0f ->
                        fadeIn(tween(150)).togetherWith(fadeOut(tween(150)))
                    // BACK THROUGH THE SAME DOOR: the place shrinks into the
                    // opening it came out of, ABOVE the home it returns to;
                    // the door then closes over it (DoorOverlay, reverse).
                    expressiveMotion && trip?.to != null && initialState == trip.to && targetState == trip.from -> {
                        val r = doorOpening(trip.cabinet, trip.rect)
                        (fadeIn(tween(1)) togetherWith (
                            androidx.compose.animation.scaleOut(tween(SHRINK_MS, easing = ease), targetScale = (r.width / c.width).coerceIn(0.05f, 1f), transformOrigin = originOf(r)) +
                                fadeOut(tween(90, delayMillis = SHRINK_MS - 90))
                        )).apply { targetContentZIndex = -1f }
                    }
                    else -> fadeIn(tween(150)).togetherWith(fadeOut(tween(150)))
                }
            },
            label = "home-surface",
        ) { (surfaceRoomId, surfaceDrawerUid) ->
            // ONE UNDER ANOTHER (2026-10-31): AnimatedContent lays its content
            // in a Box, so the page dots, the gap under them and the pages were
            // all drawn from the same top — the gap never did anything and the
            // top row's folder tabs covered the dots. A Column puts them in order.
            Column(Modifier.fillMaxWidth()) {
        // A surface animating OUT must go DEAF to the shared page/scroll
        // state — reacting mid-exit is what looked like "snapping back to
        // home": the dying pager animated to the new surface's page.
        val isActiveSurface by rememberUpdatedState(surfaceRoomId == activeRoomId && surfaceDrawerUid == activeDrawerUid)
        when (val state = uiState) {
            is HomeUiState.Loading -> { /* Empty — grid appears as data loads */ }

            is HomeUiState.Success -> {
                // ── Surface filter: the main home and each room are separate
                // panel spaces sharing this one screen.
                val surfacePanels = state.panels.filter { it.panel.roomId == surfaceRoomId && it.panel.drawerUid == surfaceDrawerUid }
                // Freeze forensics: the moment a surface's first frame has
                // been applied, and how much it carried. Read next to the
                // room-enter/exit moments, this says whether the stall came
                // before or after the new surface was on screen.
                LaunchedEffect(surfaceRoomId, surfaceDrawerUid) {
                    com.eumeter.app.FreezeWatch.note(
                        "surface composed room=$surfaceRoomId drawer=$surfaceDrawerUid " +
                            "panels=${surfacePanels.size} metrics=${surfacePanels.sumOf { it.metrics.size }}",
                    )
                }
                // ── Home pages: filter to the current page; keep currentPage valid
                // when a page empties out (its last panel moved/deleted).
                val pages = viewModel.pagesOf(surfacePanels)
                LaunchedEffect(pages, currentPage) {
                    if (!isActiveSurface) return@LaunchedEffect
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

                // THE HOME KEY, when eumeter is the home screen (Jim,
                // 2026-10-28): back to the MAIN page — grid page 0, the one
                // the app opens on; pages to its left are negative, so
                // "first" was the wrong word — out of any room or cabinet,
                // scrolled to the top.
                // Only a NEW press counts: this effect lives inside the
                // surface switch, so every room or drawer entry composes it
                // afresh with the LAST press's stamp — and bounced straight
                // back out (Jim, 2026-10-29: "doors have completely
                // broken, cannot enter any rooms, same for cabinets").
                val homeNudge by HomeNudge.goHome.collectAsStateWithLifecycle()
                val seenNudge = remember { mutableLongStateOf(homeNudge) }
                LaunchedEffect(homeNudge) {
                    if (homeNudge == seenNudge.longValue || !isActiveSurface) return@LaunchedEffect
                    seenNudge.longValue = homeNudge
                    folderNavStack = emptyList()
                    compoundManageId = null
                    // a running session's room is home while it runs: its main page, never out of it
                    if (viewModel.homeToSessionRoom()) { scrollState.animateScrollTo(0); return@LaunchedEffect }
                    if (activeRoomId != null || activeDrawerUid != null) viewModel.exitRoomView()
                    viewModel.setCurrentPage(if (0 in pages) 0 else pages.minByOrNull { abs(it) } ?: 0)
                    scrollState.animateScrollTo(0)
                }
                // Programmatic page changes (dots, edge-dwell flips,
                // emptied-page correction) animate the pager.
                LaunchedEffect(currentPage, pages) {
                    if (!isActiveSurface) return@LaunchedEffect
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
                        if (isActiveSurface) {
                            pagesLatest.getOrNull(idx)?.let { viewModel.setCurrentPage(it) }
                        }
                    }
                }

                // Page dots belong to the SPATIAL view only — a list has no
                // pages, and the strip above it read as a reorder handle.
                val homeAsList = homeListView && surfaceDrawerUid == null && surfaceRoomId == null
                val showDots = pages.size > 1 && !(listView && surfaceDrawerUid != null) && !homeAsList && !cabinetSearch
                if (showDots) {
                    PageIndicatorDots(
                        pages       = pages,
                        // Driven by the pager, not settled state, so the dots
                        // hand over mid-swipe like a launcher's.
                        currentPage = pages.getOrNull(pagerState.currentPage) ?: currentPage,
                        onSelect    = { viewModel.setCurrentPage(it) },
                        // ABOVE THE GRID in draw order too: a lifted or
                        // wobbling top panel overdraws its cell, and the dots
                        // must stay visible over it (Jim, 2026-10-26).
                        // Their own band, a little taller than the dots, so the
                        // top row's folder tabs never tuck them under (Jim,
                        // 2026-10-31: "containing the dots").
                        modifier    = Modifier.zIndex(2f).padding(top = 2.dp, bottom = 5.dp),
                    )
                    // Tall panels' tops (elevation/edit-wobble overdraw) were
                    // grazing the dots — keep a clear lane between them (Jim,
                    // 2026-10-31: panels start below the dots, never on them).
                    // Only real since the Column above; sized for that.
                    Spacer(Modifier.height(3.dp))
                } else {
                    // No dots: a little air under the header.
                    Spacer(Modifier.height(8.dp))
                }

                if (surfaceRoomId == null && surfaceDrawerUid == null && state.panels.isEmpty()) {
                    HomeEmptyState(onCreatePanel = requestAddPanel)
                } else if (cabinetSearch && (surfaceDrawerUid != null || surfaceRoomId == null)) {
                    // SEARCHING: the results stand in for the surface.
                    com.eumeter.ui.cabinet.CabinetSearchResults(
                        query = cabinetQueryState,
                        entries = searchEntries,
                        recent = recentNotes,
                        uses = cabinetUses,
                        onOpen = ::openListItem,
                        actionsFor = ::cabinetActions,
                        // Searching home: the record's cabinets are the places
                        // to go before anything is typed — Unsorted included,
                        // which has no door on the grid unless you put one there.
                        places = if (surfaceDrawerUid == null) homeCabinetItems(drawers, drawerInfo, cabinetOpened) else emptyList(),
                        // FILES BY NAME: every device's, from home; inside a cabinet, only the folder it shows
                        files = { q ->
                            if (surfaceDrawerUid == null) fileCatalog.fileSearchItems(q)
                            else com.eumeter.ui.files.core.FolderLink.parse(drawers[surfaceDrawerUid]?.folderLink)?.let { fileCatalog.fileSearchItems(q, it) } ?: emptyList()
                        },
                    )
                } else if ((listView && surfaceDrawerUid != null) || homeAsList) {
                    // THE CLASSIC VIEW: the same surface as a list — a cabinet's, or home's (§17.6).
                    com.eumeter.ui.cabinet.DrawerListView(
                        // HOME AS A LIST is the file explorer of the record: every
                        // cabinet is a row here, door on the grid or not (Jim,
                        // 2026-10-25: "where the f*** the unfiled folder at on mobile").
                        items = drawerListItems(surfacePanels, drawerInfo, drawers, rooms, drawerFiles, cabinetOpened).let { base ->
                            if (homeAsList) base + homeCabinetItems(drawers, drawerInfo, cabinetOpened).filter { c -> base.none { it.key == c.key } }
                            else base
                        },
                        sort = cabinetSort.first,
                        ascending = cabinetSort.second,
                        onSortChange = { col, asc -> viewModel.setCabinetSort(col, asc) },
                        onOpen = ::openListItem,
                        actionsFor = ::cabinetActions,
                    )
                } else {
                    // ONE PAGE FIRST, NEIGHBOURS A MOMENT LATER. Pre-composing
                    // the pages either side keeps swipes instant — but on a
                    // surface switch it tripled the work of the one frame that
                    // already composes the whole personal record over the
                    // room's grid (the freeze on leaving a room). The current
                    // page composes alone in that frame; the neighbours follow
                    // once the switch has settled, in a frame of their own.
                    var neighboursReady by remember(surfaceRoomId, surfaceDrawerUid) { mutableStateOf(false) }
                    LaunchedEffect(surfaceRoomId, surfaceDrawerUid) {
                        delay(450)
                        neighboursReady = true
                    }
                    HorizontalPager(
                        state                   = pagerState,
                        // Swiping between pages works in edit mode too: panel
                        // manipulations consume their events, so only dead-space
                        // horizontal drags reach the pager.
                        userScrollEnabled       = true,
                        beyondViewportPageCount = if (neighboursReady) 1 else 0,
                        verticalAlignment       = Alignment.Top,
                        // THE PAGES OWN THE GUTTERS (Jim, 2026-10-28): the
                        // pager spills past the column's side padding and each
                        // page carries that padding itself, so the gutters
                        // slide with the page and the space between two pages
                        // is the backdrop — nothing slides behind a fixed bar.
                        modifier                = Modifier.heightIn(min = pagerMinHeight)
                            .let { if (inRoomChrome) it else it.bleedHorizontal(16.dp) },
                    ) { pageIdx ->
                        val pageValue  = pages.getOrNull(pageIdx) ?: return@HorizontalPager
                        val pagePanels = surfacePanels.filter { it.panel.gridPage == pageValue }
                        Box(Modifier.padding(horizontal = if (inRoomChrome) 0.dp else 16.dp)) {
                        HomePanelGrid(
                            panels                  = pagePanels,
                            minSurfaceHeight        = pagerMinHeight,
                            editPicked              = editPicked,
                            onTogglePick            = { id -> editPicked = if (id in editPicked) editPicked - id else editPicked + id },
                            // (Jim, 2026-10-30: "tapping away in dead space when edit menu of
                            // small panel up should return to unselected edit mode, not leave").
                            onEditDeadSpace         = { if (editPicked.isNotEmpty()) editPicked = emptySet() else viewModel.exitEditMode() },
                            onPutPickedInto         = { target -> viewModel.mergePanelsInto(editPicked.toList(), target); editPicked = emptySet() },
                            allMetrics              = allMetrics,
                            alarmRings              = alarmRings,
                            editModeActive          = editModeActive,
                            recentlyLoggedMetricIds = recentlyLoggedMetricIds,
                            viewModel               = viewModel,
                            onCreatePanel           = requestAddPanel,
                            onCompoundTap           = { panelId -> compoundManageId = panelId },
                            onFolderOpen            = { panelId -> folderStartEditing = editModeActive; folderNavStack = listOf(panelId) },
                            onEditMetric            = onEditMetric,
                            onViewMetricLog         = onViewMetricLog,
                            // Settings take the screen: the pick menu and any open drawer
                            // close first, never left floating over the sheet (2026-10-31).
                            onOpenSettings          = { panelId -> editPicked = emptySet(); settingsPanelId = panelId },
                            scrollInProgress        = { scrollState.isScrollInProgress || pagerState.isScrollInProgress },
                            onAddMetricToPanel      = { panelId -> onCreateMetricInPanel(panelId) },
                            // Standing-note edits and survey sittings are data
                            // too — the session gate covers them like any tap.
                            onOpenNote              = { id -> if (viewModel.sessionGateOk()) { viewModel.markCabinetOpened("note:$id"); onOpenNote(id) } },
                            onOpenReminders         = { id -> if (viewModel.sessionGateOk()) onOpenReminders(id) },
                            onTakeSurvey            = { id -> if (viewModel.sessionGateOk()) onTakeSurvey(id) },
                            onOpenRoom              = { roomId -> throughDoor(cabinet = false) { viewModel.enterRoomView(roomId) } },
                            onViewRoomData          = onOpenRoomData,
                            onOpenDrawer            = { uid -> throughDoor(cabinet = true) { viewModel.enterDrawerView(uid) } },
                            drawerDoorInfo          = { uid -> drawerInfo[uid] },
                            roomDoorInfo            = { roomId ->
                                rooms[roomId]?.let { room ->
                                    RoomDoorInfo(
                                        name           = room.name,
                                        bannerColorHex = HomeViewModel.roomBannerColor(room),
                                        sessionActive  = activeSessions.containsKey(roomId),
                                        sessionPaused  = activeSessions[roomId]?.pauseStartedAt != null,
                                    )
                                }
                            },
                        )
                        }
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
        } // end Column (dots, gap, pages stacked in order)
        } // end AnimatedContent(activeRoomId)
        Spacer(Modifier.height(96.dp))
        } // end inner padded Column
    } // end Column

    // ── A DOOR OPENING (room: swings open; cabinet: pulls open) ──
    doorAnim?.let { anim ->
        androidx.compose.runtime.key(anim) {
            DoorOverlay(anim = anim, onDone = { swapUnderCover = false; if (doorAnim === anim) doorAnim = null })
        }
    }

    // ── EDIT-MODE PICK BAR: what the picked panels can have done to them ──
    val pickedPanels = (uiState as? HomeUiState.Success)?.panels?.filter { it.panel.id in editPicked } ?: emptyList()
    val layoutUndo by viewModel.layoutUndo.collectAsStateWithLifecycle()
    if (editModeActive && pickedPanels.isNotEmpty()) EditPickBar(
        picked      = pickedPanels,
        onCancel    = { editPicked = emptySet() },
        onSettings  = { editPicked = emptySet(); settingsPanelId = it },
        onRemove    = { viewModel.removePanel(it); editPicked = emptySet() },
        onSize      = { cs, rs -> viewModel.resizePanelsTo(editPicked.toList(), cs, rs) },
        onNewDrawer = { viewModel.newDrawerWith(editPicked.toList()); editPicked = emptySet() },
        undoLabel   = layoutUndo?.label,
        onUndo      = viewModel::undoLayout,
        modifier    = Modifier.align(Alignment.BottomCenter),
    )
    // Picks put down with a layout change still fresh: its undo stays at hand.
    else if (editModeActive) layoutUndo?.let { undo ->
        Box(
            Modifier.align(Alignment.BottomCenter).navigationBarsPadding()
                .padding(bottom = 96.dp).zIndex(50f),
        ) { UndoChip(undo.label, onClick = viewModel::undoLayout, onDismiss = viewModel::dismissLayoutUndo) }
    }

    // ── ORGANISE: the layer seen whole ──
    if (organiseOpen) {
        val ctx = androidx.compose.ui.platform.LocalContext.current
        val layerPanels = (uiState as? HomeUiState.Success)?.panels ?: emptyList()
        val apps by androidx.compose.runtime.produceState(initialValue = emptyList<com.eumeter.app.ui.widgets.LaunchableApp>()) {
            value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { com.eumeter.app.ui.widgets.launchableApps(ctx) }
        }
        val elsewhere by androidx.compose.runtime.produceState(initialValue = emptyMap<String, OrgAway>(), layerPanels) {
            value = viewModel.organiseElsewhere()
        }
        val surfaceName = when {
            activeDrawerUid != null -> drawerInfo[activeDrawerUid]?.name ?: "this cabinet"
            activeRoomId != null -> rooms[activeRoomId]?.name ?: "this room"
            else -> "Home"
        }
        val orgItems = remember(layerPanels, apps, elsewhere, rooms, drawerInfo) {
            buildOrgItems(layerPanels, apps, elsewhere) { door ->
                val o = runCatching { org.json.JSONObject(door.panel.displayConfig) }.getOrNull()
                o?.optLong("roomDoorFor", -1L)?.takeIf { it > 0 }?.let { rooms[it]?.name ?: "Room door" }
                    ?: o?.optString("drawerDoorFor", "")?.takeIf { it.isNotBlank() }?.let { drawerInfo[it]?.name ?: "Cabinet door" }
                    ?: "Door"
            }
        }
        OrganiseSheet(
            items         = orgItems,
            drawers       = remember(layerPanels) { orgDrawers(layerPanels) },
            surfaceName   = surfaceName,
            focusDrawerId = organiseFocus,
            onPut         = { list, target, move -> viewModel.organisePut(list, target, move) },
            onRemove      = { list -> viewModel.organiseRemove(list) },
            onApply       = { d, ins, outs -> viewModel.organiseApply(d, ins, outs) },
            onDismiss     = { organiseOpen = false },
        )
    }

    // ── Gentle nudge: tried to record in a room with no session running ──
    val sessionNudgeRoomId by viewModel.sessionNudgeRoomId.collectAsStateWithLifecycle()
    sessionNudgeRoomId?.let { nudgeRoomId ->
        val nudgeRoom = rooms[nudgeRoomId]
        LaunchedEffect(nudgeRoomId) {
            delay(4_000L)
            viewModel.dismissSessionNudge()
        }
        val accent = parseColorOrNull(nudgeRoom?.let { HomeViewModel.roomBannerColor(it) })
            ?: MaterialTheme.colorScheme.primary
        Surface(
            shape          = MaterialTheme.shapes.large,
            color          = accent.copy(alpha = 0.92f),
            tonalElevation = 4.dp,
            modifier       = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = 96.dp, start = 24.dp, end = 24.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier          = Modifier.padding(start = 16.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
            ) {
                Text(
                    text  = "No session running — start one to record here",
                    style = MaterialTheme.typography.labelMedium,
                    color = Color.White,
                )
                Spacer(Modifier.width(8.dp))
                TextButton(onClick = {
                    viewModel.dismissSessionNudge()
                    viewModel.requestStartSession(nudgeRoomId)
                }) { Text("Start", color = Color.White, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis) }
            }
        }
    }

    // ── Add chooser dialog ───────────────────────────────────────────────
    if (addChooserOpen) {
        val inRoom = activeRoomId != null
        AlertDialog(
            onDismissRequest = { addChooserOpen = false },
            title            = { Text(if (addPickMetric && addHouseHere) "Refile here — pick what" else if (addPickMetric) "Something you have — pick what" else "Add") },
            text             = {
                // ONE scroll for the whole dialog body (AlertDialog's text
                // slot never scrolls itself, and six options plus the
                // metric list outgrow small screens). The metric list must
                // NOT keep its own nested scroll inside this one — that
                // nesting is the visible-but-untouchable-rows bug.
                val chooserScroll = rememberScrollState()
                Column(
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier
                        .heightIn(max = 480.dp)
                        // The shared picker scrolls itself; the option list
                        // keeps the outer scroll.
                        .then(if (addPickMetric) Modifier else Modifier.verticalScroll(chooserScroll)),
                ) {
                    // HOUSED HERE, NO PANEL YET (HomeViewModel.noPanelHere): a
                    // cabinet without its door, a room without one, a metric
                    // or note whose panel was taken off. The picker puts them
                    // first; the rest is "another window".
                    val noPanelItems by viewModel.noPanelHere.collectAsStateWithLifecycle()
                    if (!addPickMetric) {
                        // Each kind gets its OWN DOOR (Jim): the create
                        // form then opens already being that thing, and the
                        // "New metric" form only ever shows measurement
                        // types. One reusable row keeps the six of them
                        // scannable.
                        @Composable
                        fun addOption(label: String, hint: String, keepOpen: Boolean = false, onPick: () -> Unit) {
                            TextButton(
                                onClick  = { if (!keepOpen) addChooserOpen = false; onPick() },
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Column(Modifier.fillMaxWidth()) {
                                    Text(label, style = MaterialTheme.typography.bodyLarge)
                                    Text(
                                        text  = hint,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                        // THE ORDER IS JIM'S (2026-09-23): the things you
                        // make, then the places, then the windows and gaps,
                        // then what only a cabinet offers.
                        addOption(
                            "New metric",
                            "Define something new to measure" +
                                (if (activeDrawerUid != null) " — housed in this cabinet" else if (inRoom) " — it belongs to this room" else ""),
                        ) { onCreatePanel(null) }
                        addOption(
                            "New standing note",
                            "A living document you keep editing, full history kept" +
                                (if (activeDrawerUid != null) " — housed in this cabinet" else " — Unsorted until you put it in a cabinet"),
                        ) { onCreatePanel("NOTE") }
                        addOption(
                            "New to-do list",
                            "A standing note of tasks — tick them off, finished ones sweep out" +
                                (if (activeDrawerUid != null) " — housed in this cabinet" else " — Unsorted until you put it in a cabinet"),
                        ) { onCreatePanel("TODO") }
                        addOption(
                            "New reminder",
                            "A nudge as a plain notification — one-off or on a cycle — or a manager for a whole set",
                        ) { onCreatePanel("REMINDER") }
                        addOption(
                            "New alarm",
                            "Rings on your schedule and records what happened",
                        ) { onCreatePanel("ALARM") }
                        addOption(
                            "New timer",
                            "A countdown or a stopwatch — tap to start, rings when it finishes, every run recorded",
                        ) { onCreatePanel("TIMER") }
                        addOption(
                            "New drawer",
                            "An empty compound tile that slides open — drop tiles on it to fill it",
                        ) { newCompoundDialog = true }
                        addOption(
                            "New cabinet",
                            if (activeDrawerUid != null) "A cabinet inside this one — notes, metrics and cabinets all the way down"
                            else "A cabinet for notes and metrics — a fresh one, or where an imported vault lands",
                        ) { newDrawerDialog = true }
                        addOption(
                            "New room",
                            // NOT "each visit a timed session" — that was wrong
                            // twice over (Jim). Entering a room never starts
                            // a session: recording only NUDGES you to start
                            // one, and only while "Require a session to
                            // record" is on, which is a default you can turn
                            // off per room. A subtitle that promises automatic
                            // timing describes an app this is not.
                            "A separate homescreen you enter — with its own tiles, " +
                                "and optional sessions you start yourself",
                        ) { onCreatePanel("ROOM") }
                        // A window onto a CABINET is its door — the same act
                        // as a window onto a metric, so the picker offers
                        // cabinets too and there is no separate "door" entry.
                        // ONE PLACE FOR WHAT EXISTS (Jim, 2026-11-07): a door
                        // or window to a cabinet, room, metric or note you
                        // already have. What is housed here with no panel yet
                        // comes first — a door you took off, a cabinet made
                        // without one — and everything else below, as another
                        // window. It stays housed where it is.
                        addOption(
                            "Something you have",
                            "A cabinet door, room door or window to a metric or note you already have" +
                                (if (noPanelItems.isNotEmpty()) " — ${noPanelItems.size} here with no tile yet come first" else "") +
                                ". It stays housed where it is.",
                            keepOpen = true,
                        ) { addHouseHere = false; addPickMetric = true }
                        addOption(
                            "New widget",
                            "Flashlight, camera, another app, a website or an app drawer — a tile that does something",
                        ) { newWidgetDialog = true }
                        addOption(
                            "A file",
                            "Any file on any of your devices — tapping it opens it through eufiles",
                        ) { filePickOpen = true }
                        addOption(
                            "New spacer",
                            "A blank tile for visual spacing — holds no data",
                        ) { onCreatePanel("SPACER") }
                        // ON EVERY SURFACE (Jim): a cabinet, a room's
                        // home, home. The housing row moves (§17.5) — plain,
                        // because the stakes are low.
                        val here = when {
                            activeDrawerUid != null -> "into this cabinet"
                            inRoom -> "to this room's home"
                            else -> "to home"
                        }
                        addOption(
                            "Refile items here",
                            "Move something you already have $here: it becomes where it lives. Its tile comes along; any windows stay.",
                            keepOpen = true,
                        ) { addHouseHere = true; addPickMetric = true }
                        addOption(
                            "Import a folder of notes here",
                            (if (activeDrawerUid != null) "Copy a vault or folder of markdown into this cabinet — "
                             else "Copy a vault or folder of markdown into a new cabinet here — ") +
                                "every note housed where its folder was. One-time; the source is never touched.",
                        ) { importLauncher.launch(null) }
                    } else {
                        if (inRoom) {
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                androidx.compose.material3.FilterChip(
                                    selected = !addSuperRoom,
                                    onClick  = { addSuperRoom = false },
                                    label    = { EuLabel("In this room") },
                                )
                                androidx.compose.material3.FilterChip(
                                    selected = addSuperRoom,
                                    onClick  = { addSuperRoom = true },
                                    label    = { EuLabel("Personal record") },
                                )
                            }
                            Text(
                                text  = if (addSuperRoom)
                                    "PERSONAL RECORD — not room data. The metric stays in your personal record; " +
                                        "this tile is only a window to it from inside the room. Everything " +
                                        "recorded through it goes to your general log and backup, never into " +
                                        "this room's record. Sessions ignore it: no gate, no clean-slate " +
                                        "reset, no session link. It looks visibly different so it never " +
                                        "passes for room data."
                                else
                                    "In this room: the metric becomes part of this room — its data belongs " +
                                        "to the room's record, in the app and in the backup.",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (addSuperRoom) MaterialTheme.colorScheme.error
                                        else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        // Metrics, then notes — a WINDOW onto a note filed in a
                        // cabinet is the same act as a panel for a metric, so
                        // both are offered here, notes with where they are filed.
                        val noPanelKeys = noPanelItems.map { it.key }.toSet()
                        val candidates = allMetrics.filter {
                            it.inputType != com.eumeter.app.domain.model.Metric.InputType.SPACER && it.inputType != com.eumeter.app.domain.model.Metric.InputType.WIDGET &&
                                it.inputType != com.eumeter.app.domain.model.Metric.InputType.ROOM
                        }
                        val byKey = candidates.associateBy { it.id.toString() }
                        val pickItems = candidates.map { m ->
                            val isNote = m.inputType.isNoteLike
                            com.eumeter.ui.cabinet.PickItem(
                                key = m.id.toString(),
                                name = m.label(),
                                kind = if (isNote) (if (m.inputType == com.eumeter.app.domain.model.Metric.InputType.TODO) "to-do" else "note")
                                       else m.inputType.displayName,
                                where = if (isNote) com.eumeter.app.domain.model.Filing.drawerUidOf(m.config)
                                    ?.let { du -> drawerChain(drawers, du).joinToString(" \u203a ") { it.name } }
                                    .orEmpty() else "",
                                isNote = isNote,
                                noPanelHere = !addHouseHere && ("metric:" + m.id) in noPanelKeys,
                            )
                        }
                        // Cabinets of this record, for a WINDOW (a door):
                        // never as something to refile, never the one
                        // you are standing in.
                        val drawerList = drawers.values.toList()
                        val recordRoomUid = activeRoomId?.let { rooms[it]?.uid }
                        val cabinetItems = if (addHouseHere || (inRoom && addSuperRoom)) emptyList() else drawerList
                            .filter { it.uid != activeDrawerUid }
                            .filter { com.eumeter.app.domain.usecase.RoomSyncSupport.cabinetOf(it.uid, drawerList)?.roomUid == recordRoomUid }
                            .map { d ->
                                com.eumeter.ui.cabinet.PickItem(
                                    key = "cabinet:" + d.uid,
                                    name = d.name,
                                    kind = "cabinet",
                                    where = drawerChain(drawers, d.uid).dropLast(1).joinToString(" \u203a ") { it.name },
                                    isCabinet = true,
                                    noPanelHere = ("cabinet:" + d.uid) in noPanelKeys,
                                )
                            }
                        // Rooms whose door is not on this surface (a room's door
                        // lives on a home, never in a cabinet).
                        val roomItems = if (addHouseHere || (inRoom && addSuperRoom)) emptyList() else noPanelItems
                            .filter { it.isRoom }
                            .map { r -> com.eumeter.ui.cabinet.PickItem(key = r.key, name = r.name, kind = "room", isRoom = true, noPanelHere = true) }
                        com.eumeter.ui.cabinet.ExistingItemPicker(
                            choices = cabinetItems + roomItems + pickItems,
                            onPick = { item ->
                                if (item.isCabinet) {
                                    viewModel.addDoor(item.key.removePrefix("cabinet:"))
                                    addChooserOpen = false
                                    return@ExistingItemPicker
                                }
                                if (item.isRoom) {
                                    item.key.removePrefix("room:").toLongOrNull()?.let { viewModel.addRoomDoor(it) }
                                    addChooserOpen = false
                                    return@ExistingItemPicker
                                }
                                val m = byKey[item.key] ?: return@ExistingItemPicker
                                if (addHouseHere) viewModel.refileHere(m.id)
                                else viewModel.createPanelForMetric(m.id, superRoom = inRoom && addSuperRoom)
                                addChooserOpen = false
                            },
                            maxHeight = 400.dp,
                            // Seen here something you meant to be rid of: archive it, after the ask.
                            onArchive = { item -> byKey[item.key]?.let { viewModel.archiveMetric(it.id) } },
                        )
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { addChooserOpen = false }) { EuLabel("Cancel") }
            },
        )
    }

    // ── Session start prompts (opening a room that defines them) ─────────
    roomParamsRequest?.let { room ->
        RoomParamsDialog(
            room      = room,
            onConfirm = { paramsJson -> viewModel.startSession(room.id, paramsJson) },
            onDismiss = { viewModel.dismissRoomParams() },
        )
    }
    val startSurveyRequest by viewModel.startSurveyRequest.collectAsStateWithLifecycle()
    startSurveyRequest?.let { req ->
        RoomStartSurveySheet(
            room      = req.room,
            survey    = req.survey,
            onConfirm = { answers -> viewModel.startSessionWithSurvey(req.room.id, req.survey, answers) },
            onDismiss = { viewModel.dismissStartSurvey() },
        )
    }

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
            state    = activeSlider.toShared(),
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
        if (target != null) androidx.compose.runtime.CompositionLocalProvider(
            com.eumeter.ui.widget.LocalWidgetDefaults provides com.eumeter.ui.widget.LocalWidgetDefaults.current.inDrawer(),
        ) {
            CompoundFolderAccessOverlay(
                panelWithMetrics        = target,
                startEditing            = folderStartEditing,
                onRename                = { name -> viewModel.renamePanel(target.panel.id, name) },
                closeRequest            = folderCloseRequest,
                onReorder               = { m, c -> viewModel.updateFolderOrder(target.panel.id, m, c) },
                onTakeOutMetric         = { metricId -> viewModel.takeOutOfDrawer(target.panel.id, metricId = metricId) },
                onTakeOutChild          = { childId -> viewModel.takeOutOfDrawer(target.panel.id, childId = childId) },
                onRemoveMetric          = { metricId -> viewModel.removeFromDrawer(target.panel.id, metricId) },
                onRemoveChild           = { childId -> viewModel.removePanel(childId) },
                onDisplayConfig         = { cfg -> viewModel.updatePanelDisplayConfig(target.panel.id, cfg) },
                onAddThings             = { organiseFocus = target.panel.id; organiseOpen = true },
                onChildDisplayConfig    = { childId, cfg -> viewModel.updatePanelDisplayConfig(childId, cfg) },
                onMetricSettings        = { metricId -> folderNavStack = emptyList(); onEditMetric(metricId) },
                onChildSettings         = { childId -> folderNavStack = emptyList(); settingsPanelId = childId },
                alarmRings              = alarmRings,
                onAlarmRespond          = { metricId -> viewModel.respondToAlarm(metricId) },
                onAlarmDismiss          = { metricId -> viewModel.dismissAlarmAsMissed(metricId) },
                onAlarmToggle           = { metricId -> viewModel.toggleAlarmArmed(metricId) },
                onAlarmSnooze           = { metricId, mins -> viewModel.snoozeAlarm(metricId, mins) },
                onAlarmSetTime          = { metricId, t -> viewModel.setAlarmTime(metricId, t) },
                onToggleReminder        = { metricId, index -> viewModel.toggleReminderItem(metricId, index) },
                onLogDuration           = { metricId, secs -> viewModel.logIntValue(metricId, secs) },
                onViewMetric            = { metricId -> folderNavStack = emptyList(); onViewMetricLog(metricId) },
                recentlyLoggedMetricIds = recentlyLoggedMetricIds,
                showBack                = folderNavStack.size > 1,
                onBack                  = { folderNavStack = folderNavStack.dropLast(1) },
                onClose                 = { folderNavStack = emptyList() },
                onPushChildPanel        = { childId -> folderNavStack = folderNavStack + childId },
                onOpenDrawer            = { uid -> folderNavStack = emptyList(); viewModel.enterDrawerView(uid) },
                drawerDoorInfo          = { uid -> drawerInfo[uid] },
                roomDoorInfo            = { roomId ->
                    rooms[roomId]?.let { room ->
                        RoomDoorInfo(
                            name           = room.name,
                            bannerColorHex = HomeViewModel.roomBannerColor(room),
                            sessionActive  = activeSessions.containsKey(roomId),
                            sessionPaused  = activeSessions[roomId]?.pauseStartedAt != null,
                        )
                    }
                },
                onOpenRoom              = { roomId ->
                    folderNavStack = emptyList()
                    viewModel.enterRoomView(roomId)
                },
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
                onOpenNote    = { id -> if (viewModel.sessionGateOk()) { viewModel.markCabinetOpened("note:$id"); onOpenNote(id) } },
                onOpenReminders = { id -> if (viewModel.sessionGateOk()) onOpenReminders(id) },
                onTakeSurvey  = { id -> if (viewModel.sessionGateOk()) onTakeSurvey(id) },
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

        // Done button when edit mode is active — floating only inside a
        // room's chrome; on home and in drawers the header holds it, in the
        // button pack's place, so it never lies over the dots or a panel.
        AnimatedVisibility(
            visible = editModeActive && activeRoomId != null,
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
                // tonal's colours, as the home bar's Done (FAMILY_UI §10)
                containerColor = MaterialTheme.colorScheme.secondaryContainer,
                contentColor   = MaterialTheme.colorScheme.onSecondaryContainer,
            )
        }
        // AFTER AN ALARM IS ARMED from its panel, "Rings at 07:30 · in 7 h
        // 32 min" appears in the chip stack every logged metric uses
        // (EntryUndoStore.notice, drawn in EumeterRoot) — not here.
        // Panel edit sheet — rendered at screen-root level so its fillMaxSize
        // actually fills the screen. settingsPanelId is set by the gear tap in
        // EditPanelGrid (via HomePanelGrid.onOpenSettings).
        importUri?.let { uri ->
            com.eumeter.app.ui.screens.settings.VaultImportDialog(
                uri           = uri,
                plan          = { viewModel.importer.plan(uri) },
                inDrawer      = activeDrawerUid,
                inRoom        = activeRoomId,
                roomParentUid = activeRoomId?.let { rooms[it]?.uid },
                onStart       = { dest -> viewModel.importer.start(uri, dest); importUri = null },
                onDismiss     = { importUri = null },
            )
        }
        importProgress?.let { prog ->
            com.eumeter.app.ui.screens.settings.VaultImportProgressDialog(
                prog = prog, onClear = { viewModel.importer.clear() },
            )
        }
        if (newDrawerDialog) {
            DrawerNameDialog(
                title     = "New cabinet",
                initial   = "",
                onConfirm = { viewModel.createDrawer(it); newDrawerDialog = false },
                onDismiss = { newDrawerDialog = false },
            )
        }
        if (newCompoundDialog) {
            DrawerNameDialog(
                title     = "New drawer",
                initial   = "",
                onConfirm = { viewModel.createDrawerPanel(it); newCompoundDialog = false },
                onDismiss = { newCompoundDialog = false },
            )
        }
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
            val doorRoomId = targetPwm?.takeIf { it.metrics.isEmpty() }?.let {
                runCatching {
                    org.json.JSONObject(it.panel.displayConfig).optLong("roomDoorFor", -1L).takeIf { id -> id > 0 }
                }.getOrNull()
            }
            val doorDrawerUid = targetPwm?.takeIf { it.metrics.isEmpty() }?.let {
                runCatching {
                    org.json.JSONObject(it.panel.displayConfig).optString("drawerDoorFor", "")
                }.getOrDefault("").takeIf { u -> u.isNotBlank() }
            }
            if (targetPwm == null) {
                settingsPanelId = null
            } else if (doorDrawerUid != null) {
                DrawerSettingsDialog(
                    drawer    = drawers[doorDrawerUid],
                    isDefault = com.eumeter.app.domain.sync.SyncStamp.isUnsortedUid(doorDrawerUid, drawers[doorDrawerUid]?.roomUid),
                    drawersInside = run {
                        val byParent = drawers.values.groupBy { it.parentUid }
                        var n = 0
                        val queue = ArrayDeque(listOf(doorDrawerUid))
                        while (queue.isNotEmpty()) {
                            val u = queue.removeFirst()
                            byParent[u].orEmpty().forEach { n++; queue.addLast(it.uid) }
                        }
                        n
                    },
                    onRename  = { viewModel.renameDrawer(doorDrawerUid, it); settingsPanelId = null },
                    onDelete  = { viewModel.deleteDrawer(doorDrawerUid); settingsPanelId = null },
                    onRemoveDoor = { viewModel.removePanel(settingsId, skipDoorPrompt = true); settingsPanelId = null },
                    onDismiss = { settingsPanelId = null },
                )
            } else if (doorRoomId != null) {
                val room = rooms[doorRoomId]
                if (room == null) {
                    settingsPanelId = null
                } else {
                    val linkedUids by viewModel.linkedRoomUids.collectAsStateWithLifecycle()
                    RoomSettingsDialog(
                    onCreateTag     = { viewModel.addTag(it) },
                        room          = room,
                        isShared      = room.uid in linkedUids || runCatching {
                            org.json.JSONObject(room.config).optBoolean("sharedLive")
                        }.getOrDefault(false) ||
                            com.eumeter.app.ui.EusyncRooms.carryOf(context, room.name) != null,
                        onSave        = { updated -> viewModel.updateRoom(updated); settingsPanelId = null },
                        onDismiss     = { settingsPanelId = null },
                        roomBackground = viewModel.roomHasBackground(room.id),
                        onSetBackground = { viewModel.setBackground(room.id, it) },
                        onCreateSurvey = onCreateSurvey,
                        onEditSurvey   = onEditSurvey,
                        onRepaint      = { hex -> viewModel.repaintRoomContents(room.id, hex) },
                        layoutOffers   = viewModel.layoutOffers.collectAsStateWithLifecycle().value,
                        onLoadLayouts  = { viewModel.loadLayoutOffers(room.id) },
                        onAdoptLayout  = { viewModel.adoptRoomLayout(room.id, it) },
                        buildShareText = { cb -> viewModel.exportRoomText(room, cb) },
                        availableTags = viewModel.availableTagNames.collectAsStateWithLifecycle().value,
                        availableSurveys = viewModel.activeSurveys.collectAsStateWithLifecycle().value,
                        onArchive     = { viewModel.archiveRoom(room.id) },
                        onDelete      = { viewModel.deleteRoom(room.id) },
                    )
                }
            } else if (targetPwm.metrics.size == 1 && !com.eumeter.ui.model.DrawerPanel.isDrawer(targetPwm.panel.displayConfig) &&
                // A WIDGET's settings (what it opens, how it shows, a live
                // widget's own set-up) live in the panel sheet below, which
                // this route used to bypass: they could not be reached at all
                // from a widget's gear (2026-11-17, emulator).
                targetPwm.metrics[0].inputType != com.eumeter.app.domain.model.Metric.InputType.WIDGET
            ) {
                // Single-metric panel — editing IS metric editing. Route to the
                // full metric editor; size is adjustable via drag, no extra sheet needed.
                val onlyMetricId = targetPwm.metrics[0].id
                LaunchedEffect(settingsId, onlyMetricId) {
                    settingsPanelId = null
                    onEditMetric(onlyMetricId)
                }
            } else {
                PanelEditSheet(
                    // The copy lands under everything else. This sheet is reached from edit mode, whose grid
                    // does not move for a new panel — so the copy was made out of sight and nothing showed it
                    // (2026-11-17, emulator). Leaving edit mode first lets home bring it into view.
                    onDuplicate = { viewModel.exitEditMode(); viewModel.duplicatePanel(targetPwm.panel.id) },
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

    // ── Add-to-room: a panel was dropped on a door ──────────────────────
    // Rendered at screen root like the other dialogs; the request carries
    // everything already resolved, so nothing is looked up here.
    val addToRoomReq by viewModel.addToRoomRequest.collectAsStateWithLifecycle()
    addToRoomReq?.let { req ->
        com.eumeter.app.ui.components.AddToRoomDialog(
            panelLabel = req.panelLabel,
            metricCount = req.metricIds.size,
            canMove = req.singleMetricId != null,
            roomName = req.roomName,
            shared = req.shared,
            onWindow = { viewModel.addRoomWindowPanels(req) },
            onMove = { viewModel.moveMetricPanelToRoom(req) },
            onCompound = { viewModel.compoundWithDoor(req) },
            onDismiss = { viewModel.clearAddToRoom() },
        )
    }

    // Android 12+ exact-alarm access: asked exactly when the user arms
    // something that wants it, never before. Declining is a fine answer —
    // everything still rings, within a minute.
    // ALARMS TAKE THE SCREEN (Android 14+ makes that its own permission).
    // Shown when an armed alarm could not — once per app open, and at the
    // moment an alarm is armed. Exact timing is asked first when both are
    // missing; this follows once that dialog is answered.
    LaunchedEffect(Unit) { viewModel.checkAlarmFullScreen() }
    val fullScreenAsk by viewModel.fullScreenAsk.collectAsStateWithLifecycle()
    val exactAskNow by viewModel.exactAlarmAsk.collectAsStateWithLifecycle()
    if (fullScreenAsk && !exactAskNow) {
        val ctx = androidx.compose.ui.platform.LocalContext.current
        AlertDialog(
            onDismissRequest = { viewModel.dismissFullScreenAsk() },
            title = { Text("Let alarms fill the screen?") },
            text = {
                Text(
                    "So a ringing alarm shows over the lock screen and on top " +
                        "of whatever you are doing, like an alarm clock. " +
                        "Without it, alarms still ring, but only as a notification.",
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.dismissFullScreenAsk()
                    if (android.os.Build.VERSION.SDK_INT >= 34) {
                        runCatching {
                            ctx.startActivity(
                                android.content.Intent(
                                    android.provider.Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT,
                                    android.net.Uri.parse("package:" + ctx.packageName),
                                ),
                            )
                        }
                    }
                }) { EuLabel("Allow") }
            },
            dismissButton = {
                TextButton(onClick = { viewModel.dismissFullScreenAsk() }) { EuLabel("Not now") }
            },
        )
    }
    val exactAsk by viewModel.exactAlarmAsk.collectAsStateWithLifecycle()
    if (exactAsk) {
        val ctx = androidx.compose.ui.platform.LocalContext.current
        AlertDialog(
            onDismissRequest = { viewModel.dismissExactAlarmAsk() },
            title = { Text("Ring exactly on time?") },
            text = {
                Text(
                    "Android treats to-the-second alarms as a special " +
                        "permission. Without it, alarms still " +
                        "ring — within about a minute. Grant it and they " +
                        "ring exactly when set.",
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.dismissExactAlarmAsk()
                    if (android.os.Build.VERSION.SDK_INT >= 31) {
                        runCatching {
                            ctx.startActivity(
                                android.content.Intent(
                                    android.provider.Settings
                                        .ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
                                    android.net.Uri.parse("package:" + ctx.packageName),
                                ),
                            )
                        }
                    }
                }) { EuLabel("Allow exact alarms") }
            },
            dismissButton = {
                TextButton(onClick = { viewModel.dismissExactAlarmAsk() }) {
                    EuLabel("Within a minute is fine")
                }
            },
        )
    }
}

@Composable
private fun HomeHeader(
    onCreateClick: () -> Unit,
    onNavigate: (String) -> Unit,
    /** THE COMPOSE BUTTON: a loose standing note, one tap to typing (§16). */
    onNewNote: () -> Unit = {},
    /** "Recent notes" behind the gear opens one of them. */
    onOpenNote: (Long) -> Unit = {},
    /** HOME AS A CABINET (§17.6): the magnifier searches the whole record. */
    onSearch: () -> Unit = {},
    /** "View home as a list" behind the gear — never a home button. */
    homeListView: Boolean = false,
    onToggleHomeList: () -> Unit = {},
    /** EDIT MODE: the button pack gives its place to Done (Jim, 2026-10-26:
     *  the floating Done "goes onto the grid a bit covering panels"). */
    editMode: Boolean = false,
    onDone: () -> Unit = {},
    onOrganise: () -> Unit = {},
    /** A background picture is under the header: the buttons sit on a
     *  quiet well so they read against any picture (Jim, 2026-10-29:
     *  "top buttons aren't so visible against some background colours"). */
    onBackdrop: Boolean = false,
    /** Open the "No panel here" list; null when nothing here is without a panel. */
    onNoPanel: (() -> Unit)? = null,
    /** Open the "Removed panels" shelf; null while it is empty. */
    onRemovedPanels: (() -> Unit)? = null,
    /** "Arrange panels" behind the gear: edit mode by name, as on the desktop (a hold is not a door). */
    onArrange: () -> Unit = {},
) {
    var menuExpanded by remember { mutableStateOf(false) }
    // RECENT NOTES, buried on purpose (Jim: not in your face, but
    // somewhere to look for the note you just had open). The gear's menu
    // is that somewhere; the cabinet's search box is the other.
    var recentOpen by remember { mutableStateOf(false) }
    BackHandler(enabled = recentOpen) { recentOpen = false }
    // Close dropdown on back instead of exiting the app.
    BackHandler(enabled = menuExpanded) { menuExpanded = false }
    // The greeting follows the app's LOGICAL day (Jim): before the global
    // day-change time it is still last night — never "Good morning" at 2am.
    val settingsVm: com.eumeter.app.ui.screens.settings.SettingsViewModel = hiltViewModel()
    val dayChangeTime by settingsVm.dayChangeTime.collectAsStateWithLifecycle()
    // Capture sheets stop at this bar's bottom edge (HomeHeaderEdge).
    androidx.compose.runtime.DisposableEffect(Unit) {
        onDispose { HomeHeaderEdge.bottomPx.floatValue = 0f }
    }
    Row(
        modifier          = Modifier
            .fillMaxWidth()
            .onGloballyPositioned { HomeHeaderEdge.bottomPx.floatValue = it.boundsInRoot().bottom },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // ONE LINE EACH, always: the header has a designated height, and
        // the greeting or the date wrapping onto a second line made the
        // whole bar taller (Jim, 2026-09-23). The buttons on the right
        // are packed tighter (34dp) so the words have the room they need.
        // Should a narrow screen still not fit them, each steps down once
        // — the greeting to a smaller size, the date to "Wed 23 Sep" —
        // rather than ever wrapping or losing its end to an ellipsis.
        // THE GREETING OPENS THE CALENDAR (Jim, 2026-09-30: a tap on it
        // "does nothing now, might as well bring up a cute elegant calendar").
        // The words are the target; the card hangs below them and a tap
        // anywhere else — or Back — puts it away.
        var calendarOpen by remember { mutableStateOf(false) }
        val weekStart by settingsVm.weekStartDay.collectAsStateWithLifecycle()
        Box(modifier = Modifier.weight(1f)) {
        if (calendarOpen) com.eumeter.ui.time.CalendarGlancePopup(
            onDismiss = { calendarOpen = false },
            weekStartsOn = when (weekStart) {
                "TUE" -> java.util.Calendar.TUESDAY
                "WED" -> java.util.Calendar.WEDNESDAY
                "THU" -> java.util.Calendar.THURSDAY
                "FRI" -> java.util.Calendar.FRIDAY
                "SAT" -> java.util.Calendar.SATURDAY
                "SUN" -> java.util.Calendar.SUNDAY
                else  -> java.util.Calendar.MONDAY
            },
        )
        Column(
            modifier = Modifier
                .clip(androidx.compose.foundation.shape.RoundedCornerShape(8.dp))
                .clickable { calendarOpen = !calendarOpen },
        ) {
            var greetingFits by remember { mutableStateOf(true) }
            Text(
                text     = timeAwareGreeting(dayChangeTime),
                style    = if (greetingFits) MaterialTheme.typography.titleLarge
                           else MaterialTheme.typography.titleMedium,
                color    = MaterialTheme.colorScheme.onBackground,
                maxLines = 1,
                softWrap = false,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                onTextLayout = { if (it.hasVisualOverflow && greetingFits) greetingFits = false },
            )
            var dateFits by remember { mutableStateOf(true) }
            Text(
                text     = if (dateFits) todayDateString() else todayDateStringShort(),
                style    = MaterialTheme.typography.bodyMedium,
                color    = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                softWrap = false,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                onTextLayout = { if (it.hasVisualOverflow && dateFits) dateFits = false },
            )
        }
        }
        // + FURTHEST LEFT (Jim), then the note, then sync, then the gear.
        //
        // RIGHT-JUSTIFIED AND CLOSE. The four sat in stock 48dp buttons —
        // 24dp of air between 24dp glyphs, and the gear's glyph a button's
        // worth in from the edge, so the row read as loosely scattered
        // rather than a group at the right (Jim). Same buttons, 34dp
        // touch targets (five of them must leave "Good afternoon" and the
        // date their single lines), and the group is nudged the 8dp so the
        // gear's glyph lands on the content edge. Same order as the desktop.
        // ORGANISE beside Done: the whole layer at once (OrganiseSheet).
        if (editMode) IconButton(onClick = onOrganise, modifier = Modifier.size(38.dp)) {
            Icon(Icons.Outlined.Category, contentDescription = "Organise")
        }
        // TONAL, in tonal's own colours (FAMILY_UI §10): leaving edit mode is
        // the mode's main act, not a weighty commit. It wore the accent's
        // container, which read as a filled button.
        if (editMode) androidx.compose.material3.FilledTonalButton(
            onClick = onDone,
            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp, vertical = 0.dp),
            modifier = Modifier.height(38.dp),
        ) {
            Icon(Icons.Outlined.Check, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            EuLabel("Done")
        }
        else androidx.compose.runtime.CompositionLocalProvider(
            androidx.compose.material3.LocalMinimumInteractiveComponentSize provides 34.dp,
        ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.offset(x = 8.dp).let {
                if (onBackdrop) it.clip(CircleShape).background(MaterialTheme.colorScheme.surface.copy(alpha = 0.78f)).padding(horizontal = 2.dp)
                else it
            },
        ) {
        IconButton(onClick = onCreateClick, modifier = Modifier.size(34.dp)) {
            Icon(
                imageVector        = Icons.Outlined.Add,
                contentDescription = "Add tile",
                tint               = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        // NEW NOTE: the daily act. No form — the note is made, filed where
        // loose notes go (Unsorted unless you chose otherwise, or the cabinet
        // you stand in), and the editor opens.
        IconButton(onClick = onNewNote, modifier = Modifier.size(34.dp)) {
            Icon(
                imageVector        = Icons.Outlined.EditNote,
                contentDescription = "New note",
                tint               = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        // SEARCH: home as a cabinet (§17.6) — the one cabinet control that
        // earns a place on the header; the list view stays behind the gear.
        IconButton(onClick = onSearch, modifier = Modifier.size(34.dp)) {
            Icon(
                imageVector        = Icons.Outlined.Search,
                contentDescription = "Search everything",
                tint               = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        // THE BELL: eumessages' tray, when it keeps one (room holds, or the tray as baseline); absent otherwise
        com.eumeter.app.family.TrayBell(size = 34.dp)
        // SYNC, between the + and the gear — the same place, and the same
        // circular arrows, the desktop puts it. It is the one control eumeter
        // needs for the carrying: eusync owns the schedule, this is "do it
        // now". Quick by default (Settings can make it a full check), because
        // "get what I just wrote across" is the daily intention and it lands
        // in seconds.
        val backupVm: com.eumeter.app.ui.screens.settings.BackupViewModel = hiltViewModel()
        val syncMode by settingsVm.syncMode.collectAsStateWithLifecycle()
        // A spin while it works, so the press visibly did something — a
        // silent icon reads as a dead button.
        val syncing by backupVm.state.collectAsStateWithLifecycle()
        // THE ARROW IS SYNC STATUS (Jim): people read it as "is my
        // change across yet". So it spins through the whole exchange —
        // eumeter's own write, the handoff, and eusync's carry — and stops
        // when the carry does. eusync pings its status every ~2s while
        // carrying, so "running and freshly heard from" is the live truth;
        // a short grace after the press covers the broadcast-to-worker gap
        // without letting a dead eusync pin the arrow forever (the Home
        // nudge owns that story).
        val context = androidx.compose.ui.platform.LocalContext.current
        var pressedAt by remember { mutableStateOf(0L) }
        val carryStatus by androidx.compose.runtime.produceState(0L to false) {
            while (true) {
                val p = context.getSharedPreferences(
                    "eusync_status", android.content.Context.MODE_PRIVATE,
                )
                value = p.getLong("at", 0L) to p.getBoolean("running", false)
                kotlinx.coroutines.delay(1_000)
            }
        }
        val (carryAt, carryRunning) = carryStatus
        val now = System.currentTimeMillis()
        val carrying = carryRunning && now - carryAt < 10_000
        val handoffGrace = now - pressedAt < 12_000 && carryAt < pressedAt
        val spinning =
            syncing is com.eumeter.app.ui.screens.settings.BackupState.InProgress ||
                carrying || handoffGrace
        val spin = rememberInfiniteTransition(label = "sync-spin")
        val angle by spin.animateFloat(
            initialValue  = 0f,
            targetValue   = 360f,
            animationSpec = infiniteRepeatable(
                animation = tween(1100, easing = LinearEasing),
            ),
            label = "sync-angle",
        )
        IconButton(
            onClick = {
                pressedAt = System.currentTimeMillis()
                if (syncMode == "full") backupVm.startBackup() else backupVm.requestQuickSync()
            },
            modifier = Modifier.size(34.dp),
        ) {
            Icon(
                imageVector        = Icons.Outlined.Sync,
                contentDescription = if (syncMode == "full") "Full check" else "Quick sync",
                tint               = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier           = if (spinning) Modifier.rotate(angle) else Modifier,
            )
        }
        // ANOTHER DEVICE'S ARRANGEMENT of this same home grid, reached
        // through the gear rather than a button of its own.
        //
        // It had a ⋮ beside the gear, which gave a rarely-used action the
        // same weight as the four daily ones and pushed the gear off the end
        // of the row. Importing a layout is a settings-shaped act — you do
        // it once, when a device is new — so it belongs behind the gear with
        // the other manage-and-configure entries.
        //
        // The phone has written its own layout row into the record on every
        // backup since layouts existed, and could never read anybody else's:
        // a new phone started on an empty grid with the arrangement it
        // wanted already sitting in the folder. This is that missing half.
        //
        // Offered, never imposed, and a ONE-TIME COPY — from here the grids
        // drift freely, which is a legitimate way to use two devices.
        val homeVm: HomeViewModel = hiltViewModel()
        val layoutOffers by homeVm.homeLayoutOffers.collectAsStateWithLifecycle()
        var layoutSheet by remember { mutableStateOf(false) }
        var confirmAdopt by remember {
            mutableStateOf<com.eumeter.app.domain.usecase.RoomLayoutUseCase.Offer?>(null)
        }
        BackHandler(enabled = layoutSheet) { layoutSheet = false }
        // THE GEAR IS LAST. It is the row's escape hatch — everything that
        // isn't a daily action lives behind it — and the far right is where
        // a hand reaches for that on both platforms.
        Box {
            IconButton(onClick = { menuExpanded = true }, modifier = Modifier.size(34.dp)) {
                Icon(
                    imageVector        = Icons.Outlined.Settings,
                    contentDescription = "Quick settings",
                    tint               = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            DropdownMenu(
                expanded         = menuExpanded,
                onDismissRequest = { menuExpanded = false },
            ) {
                // THE FAMILY'S GEAR (docs/FAMILY_UI.md §6, Jim 2026-11-17:
                // "gear in top right from home, tapping it opens drop-down of
                // useful quick settings, bottom of which is open settings").
                // The quick settings lead; the ways in that already lived
                // behind this gear follow, unchanged; "Open settings" is last.
                val menuContext = androidx.compose.ui.platform.LocalContext.current
                // eusync is named only for someone who HAS it (never a prompt).
                val eusyncLaunch = remember(menuExpanded) {
                    runCatching {
                        menuContext.packageManager.getLaunchIntentForPackage("com.eumeter.eusync")
                    }.getOrNull()
                }
                com.eumeter.look.EuGearMenuItems(
                    close          = { menuExpanded = false },
                    onOpenSettings = { onNavigate("settings") },
                    style          = MaterialTheme.typography.labelLarge,
                ) {
                val darkTheme by settingsVm.isDarkTheme.collectAsStateWithLifecycle()
                Switch("Dark theme", darkTheme) { settingsVm.setIsDarkTheme(it) }
                // What the sync arrow beside this gear asks for (Settings › Sync).
                if (eusyncLaunch != null) Choice(
                    "Sync button", listOf("Quick sync", "Full check"), if (syncMode == "full") 1 else 0,
                ) { settingsVm.setSyncMode(if (it == 1) "full" else "quick") }
                // EDIT MODE BY NAME, as the desktop's gear has it: a hold
                // nobody told you about is not a door.
                if (!homeListView) Action("Arrange tiles") { onArrange() }
                Divider()
                DropdownMenuItem(
                    text    = { EuLabel("Manage metrics") },
                    onClick = { menuExpanded = false; onNavigate("manage") },
                )
                DropdownMenuItem(
                    text    = { EuLabel("Manage surveys") },
                    onClick = { menuExpanded = false; onNavigate("surveys") },
                )
                DropdownMenuItem(
                    text    = { EuLabel("Manage tags") },
                    onClick = { menuExpanded = false; onNavigate("tags") },
                )
                DropdownMenuItem(
                    text    = { EuLabel("View log") },
                    onClick = { menuExpanded = false; onNavigate("log") },
                )
                DropdownMenuItem(
                    text    = { EuLabel("Recent notes") },
                    onClick = { menuExpanded = false; recentOpen = true },
                )
                // Unsorted has no door unasked (§17.8); as the home screen
                // there is no other app to find it in (Jim, 2026-11-06).
                // A WAY IN, never a way to make it: the entry shows only
                // when the record's Unsorted cabinet exists — it is created
                // by filing a loose note, not by looking for one.
                val unsortedUid by homeVm.unsortedUid.collectAsStateWithLifecycle()
                unsortedUid?.let { u ->
                    DropdownMenuItem(
                        text    = { EuLabel("Unsorted notes") },
                        onClick = { menuExpanded = false; homeVm.enterDrawerView(u) },
                    )
                }
                // WHAT IS HERE WITH NO PANEL (Jim, 2026-11-07): removing a
                // panel leaves the thing in the record; this is where it is
                // found again — put back, archived, or opened. Only while
                // there is something to list.
                if (onNoPanel != null) DropdownMenuItem(
                    text    = { EuLabel("No tile here") },
                    onClick = { menuExpanded = false; onNoPanel() },
                )
                // WHAT LEFT A GRID WITH CONTENT, on any device, comes back from
                // here, whole (Jim, 2026-11-09). Only while there is something.
                if (onRemovedPanels != null) DropdownMenuItem(
                    text    = { EuLabel("Removed tiles") },
                    onClick = { menuExpanded = false; onRemovedPanels() },
                )
                DropdownMenuItem(
                    text    = { EuLabel(if (homeListView) "View home as a grid" else "View home as a list") },
                    onClick = { menuExpanded = false; onToggleHomeList() },
                )
                HorizontalDivider()
                DropdownMenuItem(
                    text    = { EuLabel("Import a layout\u2026") },
                    onClick = {
                        menuExpanded = false
                        layoutSheet = true
                        homeVm.loadHomeLayoutOffers()
                    },
                )
                // EUSYNC, ONE TAP AWAY (Jim, 2026-09-30: "should have open
                // eusync there right away accessible, not just through
                // settings"). Only for someone who HAS eusync — a person
                // keeping everything local is never shown it here; the
                // Settings section stays the one place that mentions it.
                if (eusyncLaunch != null) {
                    HorizontalDivider()
                    DropdownMenuItem(
                        text    = { EuLabel("Open eusync") },
                        onClick = {
                            menuExpanded = false
                            runCatching { menuContext.startActivity(eusyncLaunch) }
                        },
                    )
                }
                // "Open settings", last and under its divider: EuGearMenuItems adds it.
                }
            }
        }
        if (recentOpen) {
            val recent = remember(recentOpen) { homeVm.recentNotes() }
            AlertDialog(
                onDismissRequest = { recentOpen = false },
                title = { Text("Recent notes") },
                text = {
                    Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                        com.eumeter.ui.cabinet.CabinetSearchResults(
                            result = com.eumeter.ui.cabinet.CabinetSearchResult.NONE,
                            recent = recent,
                            onOpen = { item ->
                                recentOpen = false
                                item.key.removePrefix("note:").toLongOrNull()?.let { homeVm.markCabinetOpened(item.key); onOpenNote(it) }
                            },
                        )
                    }
                },
                confirmButton = { TextButton(onClick = { recentOpen = false }) { EuLabel("Close") } },
            )
        }
        // The offers, as their own step. A submenu would have hidden the
        // whole feature behind a hover on a device with no hover, and an
        // empty one would have read as a broken menu item.
        if (layoutSheet) {
            AlertDialog(
                onDismissRequest = { layoutSheet = false },
                title = { Text("Import a layout") },
                text  = {
                    Column(
                        Modifier
                            .heightIn(max = 360.dp)
                            .verticalScroll(rememberScrollState()),
                    ) {
                        Text(
                            text  = "Take another device's arrangement of this " +
                                "home grid as a starting point. A one-time copy " +
                                "\u2014 the grids stay independent afterwards.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(8.dp))
                        if (layoutOffers.isEmpty()) {
                            Text(
                                text  = "No other device has arranged this grid " +
                                    "yet. Once one does and its backup reaches " +
                                    "here, it appears in this list.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        layoutOffers.forEach { offer ->
                            TextButton(onClick = {
                                layoutSheet = false
                                confirmAdopt = offer
                            }) {
                                Text(
                                    "${offer.by ?: "Another device"} \u00b7 " +
                                        "${offer.panelCount} tile" +
                                        (if (offer.panelCount == 1) "" else "s"),
                                        maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = { layoutSheet = false }) { EuLabel("Close") }
                },
            )
        }
        confirmAdopt?.let { offer ->
            AlertDialog(
                onDismissRequest = { confirmAdopt = null },
                title = { Text("Import layout from ${offer.by ?: "that device"}?") },
                text  = {
                    Text(
                        "Replaces this device's current arrangement with that " +
                            "device's. A one-time copy — the grids stay " +
                            "independent afterwards. Nothing recorded changes, " +
                            "and rooms are left alone.",
                    )
                },
                confirmButton = {
                    Button(onClick = {
                        homeVm.adoptHomeLayout(offer); confirmAdopt = null
                    }) { EuLabel("Import") }
                },
                dismissButton = {
                    TextButton(onClick = { confirmAdopt = null }) { EuLabel("Cancel") }
                },
            )
        }
        }  // Row (the four buttons)
        }  // CompositionLocalProvider
    }
}

/** True when this panel is a SUPER-ROOM window: rendered inside a room but
 *  deliberately NOT of the room — its metric and data stay general. */
private fun isSuperRoomConfig(displayConfig: String): Boolean =
    runCatching { org.json.JSONObject(displayConfig).optBoolean("superRoom") }.getOrDefault(false)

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
            Spacer(Modifier.height(4.dp))
            Text(
                text      = "know thyself",
                style     = MaterialTheme.typography.titleSmall,
                color     = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(12.dp))
            Text(
                text      = "Create your first tile to start tracking.\nOr use the Pulse button below to log how you feel.",
                style     = MaterialTheme.typography.bodyLarge,
                color     = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(24.dp))
            androidx.compose.material3.FilledTonalButton(onClick = onCreatePanel) {
                EuLabel("Add a tile")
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
    modifier: Modifier = Modifier,
) {
    Row(
        horizontalArrangement = Arrangement.Center,
        verticalAlignment     = Alignment.CenterVertically,
        modifier              = modifier.fillMaxWidth(),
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

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun HomePanelGrid(
    panels                  : List<PanelWithMetrics>,
    allMetrics              : List<Metric>,
    alarmRings              : Map<Long, com.eumeter.app.data.time.AlarmEngine.PendingFire>,
    editModeActive          : Boolean,
    recentlyLoggedMetricIds : Set<Long>,
    viewModel               : HomeViewModel,
    onCreatePanel           : () -> Unit,
    onCompoundTap           : (Long) -> Unit,
    onFolderOpen            : (Long) -> Unit,
    onEditMetric            : (Long) -> Unit,
    onViewMetricLog         : (Long) -> Unit = {},
    onOpenSettings          : (panelId: Long) -> Unit,
    /** Is the surface (vertical scroll or pager) being dragged right now?
     *  A hold that began a scroll is a scroll, never a long press. */
    scrollInProgress        : () -> Boolean = { false },
    onAddMetricToPanel      : (panelId: Long) -> Unit = {},
    onOpenNote              : (metricId: Long) -> Unit = {},
    onOpenReminders         : (metricId: Long) -> Unit = {},
    onTakeSurvey            : (surveyId: Long) -> Unit = {},
    onOpenRoom              : (roomId: Long) -> Unit = {},
    onViewRoomData          : (roomId: Long) -> Unit = {},
    roomDoorInfo            : (Long) -> RoomDoorInfo? = { null },
    onOpenDrawer            : (drawerUid: String) -> Unit = {},
    drawerDoorInfo          : (String) -> com.eumeter.ui.model.DrawerDoorInfo? = { null },
    minSurfaceHeight        : androidx.compose.ui.unit.Dp = 0.dp,
    /** EDIT-MODE PICKING (Jim, 2026-10-29): panels picked for the bar. */
    editPicked              : Set<Long> = emptySet(),
    onTogglePick            : (Long) -> Unit = {},
    /** A tap on nothing in edit mode: puts down what is picked first, and
     *  only leaves edit mode when nothing was. */
    onEditDeadSpace         : () -> Unit = {},
    onPutPickedInto         : (drawerPanelId: Long) -> Unit = {},
) {
    // THE PANEL'S OWN FACE IN EDIT MODE (Jim, 2026-10-30: "taking
    // standing view as it looks already and highlighting boundary for
    // edit mode"): the same card the home shows, inert — the edit
    // grid's gesture surface lies over it and takes every touch.
    val editMetrics = remember(allMetrics) { allMetrics.toPanelMetrics() }
    val editRings   = remember(alarmRings) { alarmRings.mapValues { it.value.toShared() } }
    val editFace: @Composable (PanelWithMetrics) -> Unit = { pwm ->
        PanelCard(
            panelWithMetrics      = remember(pwm) { pwm.toPanelWithContent() },
            allMetrics            = editMetrics,
            alarmRings            = editRings,
            onTapBoolean          = { _, _ -> },
            onTapIncrement        = { _, _, _ -> },
            onTapIncrementInt     = { _, _, _ -> },
            onLogString           = { _, _ -> },
            onLogChoice           = { _, _ -> },
            onSliderRelease       = { _, _ -> },
            onSliderReleaseInt    = { _, _ -> },
            onSliderActivate      = { _, _, _, _, _, _ -> },
            onSizeChange          = { _, _ -> },
            onMetricsChange       = {},
            onDisplayConfigChange = {},
            onDelete              = {},
            roomDoorInfo          = roomDoorInfo,
            drawerDoorInfo        = drawerDoorInfo,
        )
    }
    val density       = androidx.compose.ui.platform.LocalDensity.current
    // Launcher mode: double-tap on dead space (gaps and the space under the
    // grid alike) locks the phone through euhome. Re-read on each resume,
    // so flipping the Settings switch takes effect without a restart.
    val lockCtx = androidx.compose.ui.platform.LocalContext.current
    val launcherMode = rememberLauncherMode()
    val haptics       = LocalHapticFeedback.current
    val gapPx         = with(density) { 8.dp.toPx() }
    val cellHeightPx  = with(density) { 36.dp.toPx() }
    // Page-edge drop zone width (edit-mode drags).
    val pageEdgePx    = with(density) { com.eumeter.ui.gesture.GestureSpec.PAGE_FLIP_EDGE_DP.toPx() }
    val edgeStillPx   = with(density) { com.eumeter.ui.gesture.GestureSpec.TAP_MAX_DRIFT_DP.toPx() }

    // settingsId lifted to HomeScreen so PanelEditSheet renders at screen root and
    // its fillMaxSize() actually reaches the full screen (otherwise this composable
    // sits inside a verticalScroll Column and the sheet collapses to wrap-content).
    var undoPanelId         by remember { mutableStateOf<Long?>(null) }
    var editFolderNavStack   by remember { mutableStateOf<List<Long>>(emptyList()) }
    com.eumeter.app.ui.OpenDrawerGate.Register(editFolderNavStack.isNotEmpty()) { editFolderNavStack = emptyList() }
    val lastRemovedPanel by viewModel.lastRemovedPanel.collectAsStateWithLifecycle()
    val lastDrawerDrop by viewModel.lastDrawerDrop.collectAsStateWithLifecycle()
    LaunchedEffect(lastDrawerDrop) {
        if (lastDrawerDrop != null) {
            delay(8_000L)
            viewModel.clearDrawerDropUndo()
        }
    }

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
    // The bump this drag's DISPLACE drop just made, held on screen until
    // the database brings the tile's new cell — see BUMP_SETTLE_MS.
    var tSettlingBump by remember { mutableStateOf<List<com.eumeter.ui.grid.GridBump>>(emptyList()) }
    LaunchedEffect(tSettlingBump) {
        if (tSettlingBump.isNotEmpty()) {
            delay(com.eumeter.ui.grid.BUMP_SETTLE_MS)
            tSettlingBump = emptyList()
        }
    }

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

    // Where the hold-to-drag in hand would land, and as what — worked out
    // once per finger move, for the bump preview and the overlay's ghost.
    val tGhost = tDragId?.let { tid ->
        val gc = ((tFingerX - tDragGrabX) / colStride).roundToInt().coerceIn(0, GRID_COLUMNS - tDragColSpan)
        val gr = ((tFingerY - tDragGrabY) / rowStride).roundToInt().coerceAtLeast(0)
        // The drop reads where the TILE is, not where the finger holds it.
        val (px, py) = com.eumeter.ui.grid.GridEdit.tileCentre(tFingerX, tFingerY, tDragGrabX, tDragGrabY, tDragColSpan, tDragRowSpan, cellWidthPx, cellHeightPx, gapPx)
        Triple(gc, gr, panelGhostStateFor(tid, gc, gr, tDragColSpan, tDragRowSpan, panelsLatest, px, py, colStride, rowStride, cellWidthPx, cellHeightPx, gapPx))
    }
    // THE BUMP PREVIEW for the drag that began as a hold in normal mode: its
    // release resolves DISPLACE exactly as an edit-mode drag's does, so it
    // shows the same thing beforehand. EditPanelGrid draws the tiles under
    // this drag, so the bump is handed to it. Keyed on the landing: asked
    // again when the cell or its state changes, not per pixel.
    val tBump = remember(tGhost, tDragId, panels) {
        val id = tDragId
        if (tGhost == null || id == null || tGhost.third != PanelGhostState.DISPLACE) emptyList()
        else panelBumpFor(id, tGhost.first, tGhost.second, tDragColSpan, tDragRowSpan, panels)
    }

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
            // ONCE PER GRID, NOT ONCE PER TILE. These conversions were
            // rebuilt inside every tile on every composition — the whole
            // metric list copied N times, two maps copied N times — so a
            // record with many metrics paid O(panels x metrics) of
            // allocation on the main thread per frame. Leaving a room
            // composes the entire personal record (three pager pages,
            // crossfaded over the room's grid) in that one frame: the
            // freeze on the way out (Jim, repeatedly).
            val sharedMetrics = remember(allMetrics) { allMetrics.toPanelMetrics() }
            val sharedRings = remember(alarmRings) { alarmRings.mapValues { it.value.toShared() } }
            val tileRects = remember { HashMap<Long, androidx.compose.ui.geometry.Rect>() }
            // A PANEL JUST MADE IS SHOWN (2026-11-16): it lands in the first
            // free slot, which on a full page is far below the fold, and home
            // came back at its top as if nothing had been made. The page
            // scrolls to it — after the return's own scroll reset (80 ms in
            // HomeScreen) and the form's slide away, so the move is seen.
            val revealId by viewModel.revealPanelId.collectAsStateWithLifecycle()
            val revealReq = remember { androidx.compose.foundation.relocation.BringIntoViewRequester() }
            val revealHere = revealId != null && panels.any { it.panel.id == revealId }
            LaunchedEffect(revealId, revealHere) {
                val id = revealId ?: return@LaunchedEffect
                if (!viewModel.revealIsFresh()) {
                    // Asked a while ago, while another grid was showing
                    // (edit mode): too late to move the page for it.
                    viewModel.panelRevealed(id)
                    return@LaunchedEffect
                }
                if (!revealHere) {
                    // Not on this grid (another page or surface shows it, or
                    // nothing does): the ask must not linger and fire later.
                    delay(3_000)
                    viewModel.panelRevealed(id)
                    return@LaunchedEffect
                }
                delay(320)
                // With room to spare above and below: bars float over the page's ends.
                val pad = with(density) { 96.dp.toPx() }
                runCatching {
                    revealReq.bringIntoView(
                        tileRects[id]?.let { androidx.compose.ui.geometry.Rect(0f, -pad, it.width, it.height + pad) },
                    )
                }
                viewModel.panelRevealed(id)
            }
            val items = panels.map { pwm ->
                PanelGridItem(
                    panel   = pwm.panel.toPanelBox(),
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
                                // Where the tile is, for an animation out of it (Motion.kt).
                                .onGloballyPositioned { tileRects[pwm.panel.id] = it.boundsInRoot() }
                                .then(if (pwm.panel.id == revealId) Modifier.bringIntoViewRequester(revealReq) else Modifier)
                                // Every panel's hold is edit mode — the alarm
                                // included (Jim, 2026-09-23: the alarm's
                                // hold-for-the-dial "is stupid"; its time is
                                // now a tap on the chip).
                                .then(Modifier.pointerInput(pwm.panel.id) {
                                    awaitEachGesture {
                                        val down = awaitFirstDown(
                                            requireUnconsumed = false,
                                            pass              = PointerEventPass.Initial,
                                        )
                                        val startPos     = down.position // tile-local
                                        tileRects[pwm.panel.id]?.let { com.eumeter.app.ui.motion.MotionAnchor.set(it, panelTint(pwm, roomDoorInfo)) }
                                        val longPressMs  = com.eumeter.ui.gesture.GestureSpec.HOLD_EDIT_MS
                                        val slopPx       = with(density) {
                                            com.eumeter.ui.gesture.GestureSpec.TAP_MAX_DRIFT_DP.toPx()
                                        }

                                        // Wait for long-press to fire WITHOUT consuming, so
                                        // a quick tap or a clear scroll-drag still works.
                                        // SCROLL MEANS NOT A LONG PRESS (Jim, 2026-09-23).
                                        // Drift alone could not tell: while the page scrolls
                                        // under a still finger the tile moves WITH it, so the
                                        // tile-local position never drifts and the hold fired
                                        // mid-scroll. The surface's own scroll state is asked.
                                        var triggered = false
                                        val deadline  = System.currentTimeMillis() + longPressMs
                                        while (true) {
                                            if (scrollInProgress()) break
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
                                        if (!triggered || scrollInProgress()) return@awaitEachGesture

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
                                        var edgeAnchorX = 0f
                                        var edgeAnchorY = 0f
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
                                            // A flip needs a STILL finger at the edge: any
                                            // movement there starts the dwell over.
                                            val stirred = dir != 0 && dir == edgeDir &&
                                                kotlin.math.hypot(tFingerX - edgeAnchorX, tFingerY - edgeAnchorY) > edgeStillPx
                                            if (dir != edgeDir || stirred) {
                                                edgeDir    = dir
                                                edgeAnchorX = tFingerX; edgeAnchorY = tFingerY
                                                edgeFlipAt = if (dir != 0)
                                                    System.currentTimeMillis() + com.eumeter.ui.gesture.GestureSpec.PAGE_FLIP_DWELL_MS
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
                                                val (px, py) = com.eumeter.ui.grid.GridEdit.tileCentre(tFingerX, tFingerY, tDragGrabX, tDragGrabY, pcs, prs, cellWidthPx, cellHeightPx, gapPx)
                                                val gs = panelGhostStateFor(
                                                    pid, landCol, landRow, pcs, prs,
                                                    panelsLatest, px, py,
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
                                                        // The bumped tiles stay where the
                                                        // preview slid them while the write
                                                        // comes round.
                                                        tSettlingBump = panelBumpFor(
                                                            pid, landCol, landRow, pcs, prs, panelsLatest,
                                                        )
                                                        viewModel.movePanelWithDisplacement(
                                                            pid, landCol, landRow, pcs, prs,
                                                        )
                                                    }
                                                    PanelGhostState.COMPOUND -> {
                                                        val tgt = panelDropTargetFor(
                                                            pid, landCol, landRow, pcs, prs, panelsLatest,
                                                            px, py, colStride, rowStride, cellWidthPx, cellHeightPx, gapPx,
                                                        )
                                                        if (tgt != null) {
                                                            viewModel.mergePanelInto(pid, tgt)
                                                            undoPanelId          = tgt
                                                            editFolderNavStack   = emptyList()
                                                        }
                                                    }
                                                    // Dropped ON A DOOR: the add-to-room
                                                    // gesture. Nothing moves yet — the
                                                    // informed flow decides (and can
                                                    // decline). The panel snaps back
                                                    // meanwhile.
                                                    PanelGhostState.ROOM_DROP -> {
                                                        val tgt = panelDropTargetFor(
                                                            pid, landCol, landRow, pcs, prs, panelsLatest,
                                                            px, py, colStride, rowStride, cellWidthPx, cellHeightPx, gapPx,
                                                        )
                                                        val rid = tgt?.let { doorRoomIdOf(panelsLatest, it) }
                                                        if (rid != null && tgt != null) {
                                                            viewModel.requestAddToRoom(pid, rid, tgt)
                                                        } else if (tgt != null) {
                                                            // A drawer door: file the note (or re-parent the drawer).
                                                            doorDrawerUidOf(panelsLatest, tgt)?.let { viewModel.askDrawerDrop(pid, it, tgt) }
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
                                }),
                        ) {
                        PanelCard(
                            panelWithMetrics        = remember(pwm) { pwm.toPanelWithContent() },
                            allMetrics              = sharedMetrics,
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
                            alarmRings     = sharedRings,
                            onAlarmRespond = { metricId -> viewModel.respondToAlarm(metricId) },
                            onAlarmDismiss = { metricId -> viewModel.dismissAlarmAsMissed(metricId) },
                            onAlarmToggle  = { metricId -> viewModel.toggleAlarmArmed(metricId) },
                            onAlarmSnooze  = { metricId, mins -> viewModel.snoozeAlarm(metricId, mins) },
                            onAlarmSetTime = { metricId, t -> viewModel.setAlarmTime(metricId, t) },
                            onToggleReminder = { metricId, index -> viewModel.toggleReminderItem(metricId, index) },
                            onLogDuration  = { metricId, secs -> viewModel.logIntValue(metricId, secs) },
                            onViewMetric   = onViewMetricLog,
                            onViewedChildChanged = { label -> viewModel.setCompoundViewedChild(pwm.panel.id, label) },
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
                                if (!scrollInProgress()) viewModel.enterEditMode()
                            },
                            onManualEntry = { metricId, isInteger, unit, current ->
                                viewModel.activateManualEntry(metricId, isInteger, unit, current)
                            },
                            onOpenNote    = onOpenNote,
                            onOpenReminders = onOpenReminders,
                            onToggleTodo  = { metricId, line -> viewModel.toggleTodoTask(metricId, line) },
                            onTakeSurvey  = onTakeSurvey,
                            onOpenRoom    = onOpenRoom,
                            onViewRoomData = onViewRoomData,
                            roomDoorInfo  = roomDoorInfo,
                            onOpenDrawer  = onOpenDrawer,
                            drawerDoorInfo = drawerDoorInfo,
                        )
                        if (isSuperRoomConfig(pwm.panel.displayConfig)) {
                            // SUPER-ROOM window: visibly NOT of the room —
                            // hard-cut corners against everything else's
                            // rounded ones.
                            Box(
                                Modifier
                                    .matchParentSize()
                                    .border(
                                        2.dp,
                                        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                                        androidx.compose.foundation.shape.CutCornerShape(14.dp),
                                    ),
                            )
                        }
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
                        // THE GUTTER IS DEAD (Jim, 2026-11-06): with a page
                        // mostly full, the 8 dp seams between tiles were the
                        // only "dead space" left, and nobody taps a seam to add
                        // a panel. An EMPTY CELL adds; a seam does nothing —
                        // except, as the launcher, still take the double tap
                        // that locks the screen.
                        val inGutter = colStride > 0f && rowStride > 0f && (
                            dx.mod(colStride) > cellWidthPx || dy.mod(rowStride) > cellHeightPx
                        )
                        val tapMaxDriftPx = with(density) { com.eumeter.ui.gesture.GestureSpec.TAP_MAX_DRIFT_DP.toPx() }
                        val deadline = System.currentTimeMillis() + com.eumeter.ui.gesture.GestureSpec.TAP_MAX_MS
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
                        if (!isTap) return@awaitEachGesture
                        // DOUBLE-TAP TO LOCK lives in the gaps too (Jim,
                        // 2026-10-29: "almost impossible to lock with a
                        // double tap") — before this only the dead space
                        // under the grid listened, and a first tap in a gap
                        // opened the add chooser under the second one. The
                        // window is the phone's own double-tap timeout, the
                        // loosest in the app; a lone tap still adds a panel,
                        // just that much later.
                        if (!launcherMode) { if (!inGutter) onCreatePanel(); return@awaitEachGesture }
                        val second = try {
                            withTimeout(viewConfiguration.doubleTapTimeoutMillis) {
                                awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Final)
                            }
                        } catch (_: androidx.compose.ui.input.pointer.PointerEventTimeoutCancellationException) { null }
                        if (second == null) { if (!inGutter) onCreatePanel(); return@awaitEachGesture }
                        val secondDeadline = System.currentTimeMillis() + com.eumeter.ui.gesture.GestureSpec.TAP_MAX_MS
                        var secondTap = true
                        while (true) {
                            val remaining = secondDeadline - System.currentTimeMillis()
                            if (remaining <= 0L) { secondTap = false; break }
                            val ev = try {
                                withTimeout(remaining) { awaitPointerEvent(PointerEventPass.Final) }
                            } catch (_: androidx.compose.ui.input.pointer.PointerEventTimeoutCancellationException) {
                                secondTap = false; null
                            }
                            if (!secondTap) break
                            val ch = ev?.changes?.firstOrNull { it.id == second.id } ?: break
                            if ((ch.position - second.position).getDistance() > tapMaxDriftPx) secondTap = false
                            if (!ch.pressed) break
                        }
                        if (secondTap) com.eumeter.app.data.launcher.Euhome.lock(lockCtx) else if (!inGutter) onCreatePanel()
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
        // Edit mode shows unlinked apps even when Settings hides them (LocalHideUnlinked).
        if (editModeActive) CompositionLocalProvider(LocalEditFace provides editFace, com.eumeter.ui.widget.LocalHideUnlinked provides false) {
            EditPanelGrid(
                panels            = panels,
                compoundViewedChild = viewModel.compoundViewedChild.collectAsStateWithLifecycle().value,
                externalDragId    = tDragId,
                externalBump      = tBump.ifEmpty { tSettlingBump },
                picked            = editPicked,
                onTogglePick      = onTogglePick,
                onPutPickedInto   = onPutPickedInto,
                onMove            = { id, c, r, cs, rs ->
                    viewModel.updatePanelGrid(id, c, r, cs, rs)
                },
                onDisplace        = { movId, newCol, newRow, newColSpan, newRowSpan ->
                    viewModel.movePanelWithDisplacement(movId, newCol, newRow, newColSpan, newRowSpan)
                },
                onCompound        = { movId, tgtId ->
                    viewModel.mergePanelInto(movId, tgtId)
                    undoPanelId          = tgtId
                    editFolderNavStack   = emptyList()
                },
                onRemove          = { id -> viewModel.removePanel(id) },
                onOpenSettings    = { id -> editFolderNavStack = emptyList(); onOpenSettings(id) },
                onResizeWithPush  = { panelId, pcol, prow, finCs, finRs, pushes ->
                    viewModel.resizePanelWithPush(panelId, pcol, prow, finCs, finRs, pushes)
                },
                onMoveToPage      = { id, dir -> viewModel.movePanelToAdjacentPage(id, dir) },
                onDropOnDoor      = { pid, doorId ->
                    val rid = doorRoomIdOf(panels, doorId)
                    if (rid != null) viewModel.requestAddToRoom(pid, rid, doorId)
                    else doorDrawerUidOf(panels, doorId)?.let { viewModel.askDrawerDrop(pid, it, doorId) }
                },
                onEdgeHover       = { viewModel.setDragEdgeDir(it) },
                onDeadSpaceTap    = onEditDeadSpace,
                openFolderPanelId = editFolderNavStack.lastOrNull(),
                onEnterDrawer     = { id -> editFolderNavStack = emptyList(); onFolderOpen(id) },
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
                onEditChildPanel  = { childId -> editFolderNavStack = emptyList(); onOpenSettings(childId) },
                onDetachChildPanel = { childId -> viewModel.detachChildPanel(childId); editFolderNavStack = emptyList() },
                onAddMetricToPanel = { panelId -> editFolderNavStack = emptyList(); onAddMetricToPanel(panelId) },
                undoPanelId       = undoPanelId,
                onUndoMerge       = { viewModel.undoLastMerge(); undoPanelId = null },
                onDismissUndo     = { undoPanelId = null },
                undoRemovedPanel  = lastRemovedPanel?.panel,
                onUndoRemove      = { viewModel.undoLastRemove() },
                onDismissRemoveUndo = { viewModel.clearRemoveUndo() },
                undoDrawerDrop    = lastDrawerDrop?.anchor,
                onUndoDrawerDrop  = { viewModel.undoDrawerDrop() },
                onDismissDrawerDropUndo = { viewModel.clearDrawerDropUndo() },
            )
        }
        } // end shared Box (normal-grid + EditPanelGrid overlay)

        // Everything below the grid, down to (at least) the bottom of the
        // viewport, is the tap-to-add zone — a tap on a sparse page's lower
        // half must never land on nothing. Height = whatever the page's min
        // height leaves after the grid, floored at the old 160dp.
        val deadZoneHeight = with(density) {
            val rows = panels.maxOfOrNull { it.panel.gridRow + it.panel.gridRowSpan } ?: 0
            val gridHeightPx = if (rows > 0) rows * rowStride - gapPx else 0f
            maxOf(160.dp.toPx(), minSurfaceHeight.toPx() - gridHeightPx).toDp()
        }
        // DOUBLE-TAP TO LOCK when eumeter is the phone's home screen (Jim,
        // 2026-10-27), as launchers do — through euhome, the separate app
        // that holds that access (eumeter never will: Euhome.kt). Only
        // then: elsewhere a tap stays the instant single tap it was.
        Box(
            modifier         = Modifier
                .fillMaxWidth()
                .height(deadZoneHeight)
                // Tap-to-add works, but stays lowkey: no ripple — the zone must
                // never read as its own illuminated rectangle in the layout.
                .let {
                    if (launcherMode) it.pointerInput(editModeActive) {
                        detectTapGestures(
                            onTap = { if (editModeActive) onEditDeadSpace() else onCreatePanel() },
                            onDoubleTap = { com.eumeter.app.data.launcher.Euhome.lock(lockCtx) },
                        )
                    }
                    else if (!editModeActive) it.clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication        = null,
                    ) { onCreatePanel() }
                    // In edit mode the same dead space is the exit: tapping
                    // nothing means "done editing" — once nothing is picked.
                    else it.clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication        = null,
                    ) { onEditDeadSpace() }
                },
            // Top-anchored: the zone may now be viewport-tall, and the hint
            // belongs just under the grid, not floating mid-screen.
            contentAlignment = Alignment.TopCenter,
        ) {
            if (!editModeActive && panels.size < 4) {
                Text(
                    modifier = Modifier.padding(top = 72.dp),
                    text  = "+ add a tile",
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
        if (pwm != null && tGhost != null) {
            val (gc0, gr0, gs) = tGhost
            // A join outlines the panel it joins, not the tile's landing cell.
            val joinTgt = if (gs == PanelGhostState.COMPOUND || gs == PanelGhostState.ROOM_DROP)
                com.eumeter.ui.grid.GridEdit.tileCentre(tFingerX, tFingerY, tDragGrabX, tDragGrabY, tDragColSpan, tDragRowSpan, cellWidthPx, cellHeightPx, gapPx).let { (px, py) ->
                    panelDropTargetFor(
                        tid, gc0, gr0, tDragColSpan, tDragRowSpan, panelsLatest,
                        px, py, colStride, rowStride, cellWidthPx, cellHeightPx, gapPx,
                    )
                }?.let { t -> panelsLatest.firstOrNull { it.panel.id == t }?.panel }
            else null
            val gc = joinTgt?.gridCol ?: gc0
            val gr = joinTgt?.gridRow ?: gr0
            val ghostColor = when (gs) {
                PanelGhostState.VALID     -> MaterialTheme.colorScheme.primary
                PanelGhostState.DISPLACE  -> MaterialTheme.colorScheme.secondary
                PanelGhostState.COMPOUND  -> MaterialTheme.colorScheme.tertiary
                // A door under the drag: "release to put this into the room".
                PanelGhostState.ROOM_DROP -> MaterialTheme.colorScheme.tertiary
                PanelGhostState.INVALID   -> MaterialTheme.colorScheme.error
            }
            val tileW = tDragColSpan * cellWidthPx + (tDragColSpan - 1) * gapPx
            val tileH = tDragRowSpan * cellHeightPx + (tDragRowSpan - 1) * gapPx
            val outW = joinTgt?.let { it.gridColSpan * cellWidthPx + (it.gridColSpan - 1) * gapPx } ?: tileW
            val outH = joinTgt?.let { it.gridRowSpan * cellHeightPx + (it.gridRowSpan - 1) * gapPx } ?: tileH
            Box(
                modifier = Modifier
                    .offset { IntOffset((gc * colStride).roundToInt(), (gr * rowStride).roundToInt()) }
                    .width(with(density) { outW.toDp() })
                    .height(with(density) { outH.toDp() })
                    .zIndex(15f)
                    .border(width = 2.dp, color = ghostColor, shape = MaterialTheme.shapes.medium)
                    .clip(MaterialTheme.shapes.medium)
                    .background(ghostColor.copy(alpha = 0.15f)),
            )
            CompositionLocalProvider(LocalEditFace provides editFace) { EditPanelTile(
                pwm                 = pwm,
                widthPx             = tileW,
                heightPx            = tileH,
                isOriginPlaceholder = false,
                isFloating          = true,
                modifier            = Modifier
                    .offset { IntOffset((tFingerX - tDragGrabX).roundToInt(), (tFingerY - tDragGrabY).roundToInt()) }
                    .zIndex(20f)
                    .shadow(elevation = 16.dp, shape = MaterialTheme.shapes.medium),
            ) }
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
                // A tap on the card's dead space must not fall through to the
                // scrim and close the folder — but the old fix (consuming
                // every first-down in a pointerInput) STARVED the children:
                // buttons, the list's scroll, and the drag handles all saw
                // already-consumed downs and went dead. A no-op clickable
                // catches only what no child claimed, which is the actual
                // intent.
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                ) {}
                .onSizeChanged { folderWidthPx = it.width.toFloat() },
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    // Tall folders must never trap content below the screen —
                    // cap the card and let its inside scroll while open.
                    .heightIn(max = 560.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp)
                    .padding(top = 20.dp, bottom = 16.dp),
            ) {
                val overlayPanelName = remember(panelWithMetrics.panel.displayConfig) {
                    try { org.json.JSONObject(panelWithMetrics.panel.displayConfig).optString("panelName", "") }
                    catch (_: Exception) { "" }
                }.takeIf { it.isNotBlank() } ?: "Drawer"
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

                // ONE scroll axis, owned by the outer column. This used to be
                // its own heightIn(320)+verticalScroll nested inside the outer
                // scroll — under the outer scroll's infinite measure the rows
                // past ~5 were laid out OUTSIDE the inner container's reported
                // 320dp hit-rect: drawn on screen, untouchable (the same
                // visible-but-dead failure as the out-of-bounds popup
                // incident). The outer heightIn(560)+scroll already keeps tall
                // folders reachable.
                Column(
                    modifier = Modifier.fillMaxWidth(),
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
                        EuLabel("New metric")
                    }
                    Row {
                        TextButton(onClick = onClose) { EuLabel("Cancel") }
                        Spacer(Modifier.width(8.dp))
                        FilledTonalButton(onClick = { onReorder(order) }) { EuLabel("Done") }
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
    alarmRings              : Map<Long, com.eumeter.app.data.time.AlarmEngine.PendingFire> = emptyMap(),
    onAlarmRespond          : (metricId: Long) -> Unit = {},
    onAlarmDismiss          : (metricId: Long) -> Unit = {},
    onAlarmToggle           : (metricId: Long) -> Unit = {},
    onAlarmSnooze           : (metricId: Long, minutes: Int) -> Unit = { _, _ -> },
    onAlarmSetTime          : ((metricId: Long, time: String) -> Unit)? = null,
    onToggleReminder        : (metricId: Long, index: Int) -> Unit = { _, _ -> },
    onLogDuration           : (metricId: Long, secs: Long) -> Unit = { _, _ -> },
    onViewMetric            : (metricId: Long) -> Unit = {},
    recentlyLoggedMetricIds : Set<Long>,
    showBack         : Boolean = false,
    onBack           : () -> Unit = {},
    onClose          : () -> Unit,
    onPushChildPanel : (panelId: Long) -> Unit = {},
    roomDoorInfo     : (Long) -> RoomDoorInfo? = { null },
    onOpenRoom       : (roomId: Long) -> Unit = {},
    onOpenDrawer     : (drawerUid: String) -> Unit = {},
    drawerDoorInfo   : (String) -> com.eumeter.ui.model.DrawerDoorInfo? = { null },
    onTapBoolean     : (metricId: Long, current: Boolean?) -> Unit,
    onTapIncrement   : (metricId: Long, current: Double?, increment: Double) -> Unit,
    onTapIncrementInt: (metricId: Long, current: Long?, increment: Long) -> Unit,
    onLogString      : (metricId: Long, text: String) -> Unit,
    onLogChoice      : (metricId: Long, selected: String) -> Unit,
    onSliderActivate : (metricId: Long, value: Float, min: Float, max: Float, isInteger: Boolean, unit: String) -> Unit,
    onManualEntry    : (metricId: Long, isInteger: Boolean, unit: String, current: String) -> Unit,
    onOpenNote       : (metricId: Long) -> Unit = {},
    onOpenReminders  : (metricId: Long) -> Unit = {},
    onTakeSurvey     : (surveyId: Long) -> Unit = {},
    /** The drawer's name, typed over its title. */
    onRename         : (String) -> Unit = {},
    /** EDITING INSIDE THE DRAWER (Jim, 2026-10-30: "long press while drawer
     *  is open should allow to rearrange drawer contents"): the new order,
     *  what is taken out, whose settings open. */
    onReorder        : (metricPositions: List<Pair<Long, Int>>, childPositions: List<Pair<Long, Int>>) -> Unit = { _, _ -> },
    onTakeOutMetric  : (metricId: Long) -> Unit = {},
    onTakeOutChild   : (childId: Long) -> Unit = {},
    /** The X: remove it, as the X does on any panel (a window goes; the only place → Unsorted). */
    onRemoveMetric   : (metricId: Long) -> Unit = {},
    onRemoveChild    : (childId: Long) -> Unit = {},
    onMetricSettings : (metricId: Long) -> Unit = {},
    onChildSettings  : (childId: Long) -> Unit = {},
    /** Bumped from outside (the home corners) to close this drawer its own way. */
    closeRequest     : Int = 0,
    /** "Add": things into this drawer (Organise, focused on it). */
    onAddThings      : (() -> Unit)? = null,
    /** The drawer's displayConfig rewritten (its inner grid: columns, sizes). */
    onDisplayConfig  : (String) -> Unit = {},
    /** A drawer inside it, its displayConfig rewritten (its size in here). */
    onChildDisplayConfig: (childId: Long, String) -> Unit = { _, _ -> },
    /** Opened from home's edit mode: start in the drawer's edit mode. */
    startEditing: Boolean = false,
) {
    var editing  by remember(panelWithMetrics.panel.id) { mutableStateOf(startEditing) }
    var renaming by remember(panelWithMetrics.panel.id) { mutableStateOf(false) }
    // GROWS FROM ITS PANEL (Settings › Motion, expressive): the card opens
    // out of the drawer's own panel and shrinks back into it on close.
    val expressive = com.eumeter.app.ui.motion.LocalExpressiveMotion.current
    val growFrom = remember { if (expressive) com.eumeter.app.ui.motion.MotionAnchor.take()?.first else null }
    val grow = remember { androidx.compose.animation.core.Animatable(if (growFrom == null) 1f else 0f) }
    var cardRect by remember { mutableStateOf<androidx.compose.ui.geometry.Rect?>(null) }
    val growScope = rememberCoroutineScope()
    LaunchedEffect(cardRect != null) {
        if (cardRect != null && growFrom != null) grow.animateTo(1f, tween(260, easing = androidx.compose.animation.core.FastOutSlowInEasing))
    }
    fun closeAnimated() {
        if (growFrom == null || cardRect == null) { onClose(); return }
        growScope.launch { grow.animateTo(0f, tween(200, easing = androidx.compose.animation.core.FastOutSlowInEasing)); onClose() }
    }
    BackHandler {
        when {
            renaming -> renaming = false
            editing  -> editing = false
            else     -> closeAnimated()
        }
    }
    val openedAtRequest = remember { closeRequest }
    LaunchedEffect(closeRequest) { if (closeRequest != openedAtRequest) closeAnimated() }
    // Full-screen scrim — tap outside to close
    Box(
        modifier         = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.6f * grow.value))
            .clickable { closeAnimated() },
        contentAlignment = Alignment.Center,
    ) {
        val folderShape = MaterialTheme.shapes.large
        Box(
            modifier = Modifier
                .widthIn(max = 380.dp)
                .padding(horizontal = 24.dp)
                .onGloballyPositioned { cardRect = it.boundsInRoot() }   // kept current: a drop outside reads it too
                .graphicsLayer {
                    val from = growFrom
                    val to = cardRect
                    if (from != null) {
                        if (to == null) { alpha = 0f; return@graphicsLayer }
                        val v = grow.value
                        transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0f, 0f)
                        scaleX = androidx.compose.ui.util.lerp(from.width / to.width, 1f, v)
                        scaleY = androidx.compose.ui.util.lerp(from.height / to.height, 1f, v)
                        translationX = androidx.compose.ui.util.lerp(from.left - to.left, 0f, v)
                        translationY = androidx.compose.ui.util.lerp(from.top - to.top, 0f, v)
                    }
                }
                .shadow(elevation = 4.dp, shape = folderShape, clip = false)
                .background(MaterialTheme.colorScheme.surfaceContainerHigh, shape = folderShape)
                // Keep card taps off the scrim WITHOUT starving children —
                // same fix as CompoundFolderOverlay above: a consuming
                // pointerInput here is the pattern that killed that
                // overlay's buttons.
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                ) {},
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    // Tall folders must never trap content below the screen —
                    // cap the card and scroll inside (scroll-everywhere rule;
                    // this overlay simply lacked it).
                    .heightIn(max = 560.dp)
                    .graphicsLayer { if (growFrom != null) alpha = com.eumeter.app.ui.motion.ramp(grow.value, 0.35f, 1f) }
                    .verticalScroll(rememberScrollState())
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
                    val panelName = com.eumeter.ui.model.ConfigCache
                        .parse(panelWithMetrics.panel.displayConfig).optString("panelName", "")
                    // TAP THE NAME TO RENAME (Jim, 2026-10-30).
                    if (renaming) {
                        var draft by remember { mutableStateOf(androidx.compose.ui.text.input.TextFieldValue(panelName, androidx.compose.ui.text.TextRange(panelName.length))) }
                        val focus = remember { androidx.compose.ui.focus.FocusRequester() }
                        LaunchedEffect(Unit) { focus.requestFocus() }
                        fun commit() { if (draft.text.trim() != panelName) onRename(draft.text); renaming = false }
                        OutlinedTextField(
                            value           = draft,
                            onValueChange   = { draft = it },
                            singleLine      = true,
                            placeholder     = { Text("Drawer name") },
                            textStyle       = MaterialTheme.typography.titleMedium,
                            keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Done),
                            keyboardActions = androidx.compose.foundation.text.KeyboardActions(onDone = { commit() }),
                            modifier        = Modifier.weight(1f).focusRequester(focus),
                        )
                        TextButton(onClick = { commit() }) { EuLabel("Save") }
                    } else Text(
                        text     = panelName.ifBlank {
                            com.eumeter.ui.util.groupLabel(panelWithMetrics.metrics.map { it.toPanelMetric() }) ?: "Drawer"
                        },
                        style    = MaterialTheme.typography.titleMedium,
                        color    = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f).clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication        = null,
                        ) { renaming = true },
                    )
                    // ICONS, NOT WORDS (Jim, 2026-10-31): + adds, ✓ finishes.
                    if (!renaming && onAddThings != null) IconButton(onClick = onAddThings) {
                        Icon(Icons.Outlined.Add, contentDescription = "Add to this drawer", tint = MaterialTheme.colorScheme.onSurface)
                    }
                    if (editing && !renaming) IconButton(onClick = { editing = false }) {
                        Icon(Icons.Outlined.Check, contentDescription = "Done", tint = MaterialTheme.colorScheme.primary)
                    }
                    if (!renaming) IconButton(onClick = { closeAnimated() }) {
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
                // The order shown; dragged in edit mode, kept until the record
                // catches up with what was committed.
                var order by remember(overlayItems) { mutableStateOf(overlayItems.map { it.second }) }
                var dragIndex by remember { mutableStateOf<Int?>(null) }
                var dragOffset by remember { mutableStateOf(androidx.compose.ui.geometry.Offset.Zero) }
                // A RESIZE IN HAND (the size pill dragged, as on home): which
                // tile, and how far the pill has moved.
                var resizeIndex by remember { mutableStateOf<Int?>(null) }
                var resizeDelta by remember { mutableStateOf(androidx.compose.ui.geometry.Offset.Zero) }
                var tileSize by remember { mutableStateOf(androidx.compose.ui.unit.IntSize.Zero) }
                // Where the grid sits on screen, to tell a drop outside the card.
                var gridOrigin by remember { mutableStateOf<androidx.compose.ui.geometry.Offset?>(null) }
                val stepGapPx = with(LocalDensity.current) { 8.dp.toPx() }
                fun commitOrder(list: List<Any>) {
                    val m = mutableListOf<Pair<Long, Int>>(); val c = mutableListOf<Pair<Long, Int>>()
                    list.forEachIndexed { i, it ->
                        when (it) { is Metric -> m += it.id to i; is PanelWithMetrics -> c += it.panel.id to i }
                    }
                    onReorder(m, c)
                }
                if (editing) Text(
                    "Drag to rearrange · drag out or the pop-out icon to take out",
                    style    = MaterialTheme.typography.labelSmall,
                    color    = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 4.dp),
                )
                // A REAL MINI GRID (Jim, 2026-10-31): the drawer's own columns
                // and each thing's own size (DrawerGrid), packed in order — the
                // same layout its Icons front draws in small.
                val cfg = panelWithMetrics.panel.displayConfig
                val gcols = com.eumeter.ui.model.DrawerGrid.cols(cfg)
                fun spanOf(item: Any): Pair<Int, Int> = when (item) {
                    is Metric -> com.eumeter.ui.model.DrawerGrid.metricSpan(cfg, item.id)
                    is PanelWithMetrics -> com.eumeter.ui.model.DrawerGrid.childSpan(item.panel.displayConfig)
                    else -> 1 to 1
                }
                if (editing) Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp),
                ) {
                    Text("Columns", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    com.eumeter.ui.model.DrawerGrid.COLUMN_CHOICES.forEach { n ->
                        FilterChip(
                            selected = gcols == n,
                            onClick  = { onDisplayConfig(com.eumeter.ui.model.DrawerGrid.withCols(cfg, n)) },
                            label    = { EuLabel("$n") },
                        )
                    }
                    Spacer(Modifier.weight(1f))
                    // A–Z, ASKED FOR (Jim, 2026-10-31: "arrange by alphabetical
                    // when in edit mode"): a one-time rearrangement, never a rule.
                    IconButton(onClick = {
                        val sorted = order.sortedBy { item ->
                            when (item) { is Metric -> item.name; is PanelWithMetrics -> drawerNameOf(item); else -> "" }.lowercase()
                        }
                        order = sorted
                        commitOrder(sorted)
                    }) { Icon(Icons.Outlined.SortByAlpha, contentDescription = "Arrange A–Z") }
                }
                val cells = com.eumeter.ui.model.DrawerGrid.pack(order.map { spanOf(it) }, gcols)
                val gridRows = com.eumeter.ui.model.DrawerGrid.rows(cells).coerceAtLeast(1)
                val unitH = 88.dp
                val gridGap = 8.dp
                androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                  val unitW = (maxWidth - gridGap * (gcols - 1)) / gcols
                  val unitWPx = with(LocalDensity.current) { (unitW + gridGap).toPx() }
                  val unitHPx = with(LocalDensity.current) { (unitH + gridGap).toPx() }
                  Box(Modifier.fillMaxWidth().height(unitH * gridRows + gridGap * (gridRows - 1))
                      .onGloballyPositioned { gridOrigin = it.positionInRoot() }) {
                      order.withIndex().forEach { (index, item) ->
                        val dragging = dragIndex == index
                        val cell = cells[index]
                        val growing = resizeIndex == index
                        val density = LocalDensity.current
                        val growW = if (growing) with(density) { resizeDelta.x.toDp() } else 0.dp
                        val growH = if (growing) with(density) { resizeDelta.y.toDp() } else 0.dp
                        Box(
                            modifier = Modifier
                                .offset((unitW + gridGap) * cell.col, (unitH + gridGap) * cell.row)
                                .zIndex(if (growing) 2f else 0f)
                                .size(
                                    (unitW * cell.colSpan + gridGap * (cell.colSpan - 1) + growW).coerceIn(unitW, unitW * gcols + gridGap * (gcols - 1)),
                                    (unitH * cell.rowSpan + gridGap * (cell.rowSpan - 1) + growH).coerceIn(unitH, unitH * 4 + gridGap * 3),
                                )
                                .onSizeChanged { tileSize = it }
                                .zIndex(if (dragging) 1f else 0f)
                                .graphicsLayer {
                                    if (dragging) {
                                        translationX = dragOffset.x; translationY = dragOffset.y
                                        scaleX = 1.04f; scaleY = 1.04f
                                    }
                                },
                        ) {
                        CompositionLocalProvider(com.eumeter.ui.widget.LocalPanelInert provides editing) {
                        // Spread out of the drawer: each thing a folder, its tab on top.
                        com.eumeter.ui.panel.FolderTabbed(Modifier.fillMaxSize()) {
                        when (item) {
                            is Metric -> SingleMetricPanel(
                                metric            = item.toPanelMetric(),
                                latestEntry       = panelWithMetrics.latestEntries[item.id]?.toPanelEntry(),
                                // The drawer's own icon stays on the drawer.
                                displayConfig     = com.eumeter.ui.panel.PanelIcon.forContents(panelWithMetrics.panel.displayConfig),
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
                                onLongPress       = { editing = true },
                                onManualEntry     = onManualEntry,
                                alarmRing      = alarmRings[item.id]?.toShared(),
                                onAlarmRespond = { onAlarmRespond(item.id) },
                                onAlarmDismiss = { onAlarmDismiss(item.id) },
                                onAlarmToggle  = { onAlarmToggle(item.id) },
                                onAlarmSnooze  = { mins -> onAlarmSnooze(item.id, mins) },
                                onAlarmSetTime = onAlarmSetTime?.let { f -> { t: String -> f(item.id, t) } },
                                onToggleReminder = onToggleReminder,
                                onLogDuration  = onLogDuration,
                                onViewData     = { onViewMetric(item.id) },
                                onOpenNote    = onOpenNote,
                                onOpenReminders = onOpenReminders,
                                onTakeSurvey  = onTakeSurvey,
                                modifier      = Modifier.fillMaxSize(),
                            )
                            is PanelWithMetrics -> {
                                // Per item per recomposition: parsed once and
                                // shared (ConfigCache), not parsed twice per draw.
                                val itemCfg = if (item.metrics.isEmpty())
                                    com.eumeter.ui.model.ConfigCache.parse(item.panel.displayConfig) else null
                                val doorRoomId = itemCfg?.optLong("roomDoorFor", -1L)?.takeIf { it > 0 }
                                val doorDrawerUid = itemCfg?.optString("drawerDoorFor", "")?.takeIf { it.isNotBlank() }
                                if (doorDrawerUid != null) {
                                    val info = drawerDoorInfo(doorDrawerUid)
                                    com.eumeter.ui.panel.DrawerPanelContent(
                                        drawerUid    = doorDrawerUid,
                                        name         = info?.name ?: "Cabinet",
                                        count        = info?.count,
                                        isCabinet    = info?.isCabinet == true,
                                        onOpenDrawer = { uid -> onClose(); onOpenDrawer(uid) },
                                        onLongPress  = { editing = true },
                                        modifier     = Modifier.fillMaxSize(),
                                    )
                                } else if (doorRoomId != null) {
                                    // A door nested in this compound: render it
                                    // as the door it is — tappable, opens the
                                    // room — never as an empty compound face.
                                    val info = roomDoorInfo(doorRoomId)
                                    com.eumeter.ui.panel.RoomPanelContent(
                                        roomId         = doorRoomId,
                                        roomName       = info?.name ?: "Room",
                                        bannerColorHex = info?.bannerColorHex,
                                        sessionActive  = info?.sessionActive == true,
                                        sessionPaused  = info?.sessionPaused == true,
                                        onOpenRoom     = { rid -> onClose(); onOpenRoom(rid) },
                                        onViewRoomData = {},
                                        onLongPress    = { editing = true },
                                        modifier       = Modifier.fillMaxSize(),
                                    )
                                } else CompoundFrontFace(
                                    panelWithMetrics = item.toPanelWithContent(),
                                    displayConfig    = item.panel.displayConfig,
                                    onLongPress      = { editing = true },
                                    onTap            = { onPushChildPanel(item.panel.id) },
                                    modifier         = Modifier.fillMaxSize(),
                                )
                            }
                        }
                        }
                        }
                        // EDITING: the face stays, outlined; a drag moves it, the
                        // pills take it out or open its settings. The layer over
                        // the face takes every touch, so nothing logs by accident.
                        if (editing) {
                            Box(
                                Modifier
                                    .matchParentSize()
                                    .border(2.dp, MaterialTheme.colorScheme.primary, MaterialTheme.shapes.medium)
                                    .pointerInput(item, order, cells, gcols) {
                                        detectDragGestures(
                                            onDragStart = { dragIndex = index; dragOffset = androidx.compose.ui.geometry.Offset.Zero },
                                            onDrag      = { change, d -> change.consume(); dragOffset += d },
                                            onDragCancel = { dragIndex = null; dragOffset = androidx.compose.ui.geometry.Offset.Zero },
                                            onDragEnd   = {
                                                // DROPPED OUTSIDE THE DRAWER: out, one level up.
                                                val card = cardRect
                                                val home = gridOrigin
                                                if (card != null && home != null) {
                                                    val dc = cells[index]
                                                    val cx = home.x + dc.col * unitWPx + dc.colSpan * unitWPx / 2f + dragOffset.x
                                                    val cy = home.y + dc.row * unitHPx + dc.rowSpan * unitHPx / 2f + dragOffset.y
                                                    if (!card.contains(androidx.compose.ui.geometry.Offset(cx, cy))) {
                                                        when (item) { is Metric -> onTakeOutMetric(item.id); is PanelWithMetrics -> onTakeOutChild(item.panel.id) }
                                                        dragIndex = null; dragOffset = androidx.compose.ui.geometry.Offset.Zero
                                                        return@detectDragGestures
                                                    }
                                                }
                                                // WHERE IT WAS DROPPED, as a cell: it takes the
                                                // place of whatever stands there (or the first
                                                // thing after it), and the rest pack around it.
                                                val my = cells[index]
                                                val tc = ((my.col * unitWPx + (my.colSpan * unitWPx) / 2f + dragOffset.x) / unitWPx).toInt().coerceIn(0, gcols - 1)
                                                val tr = ((my.row * unitHPx + (my.rowSpan * unitHPx) / 2f + dragOffset.y) / unitHPx).toInt().coerceAtLeast(0)
                                                val under = cells.indexOfFirst { c -> tc in c.col until c.col + c.colSpan && tr in c.row until c.row + c.rowSpan }
                                                val to = (if (under >= 0) under
                                                    else cells.indexOfFirst { c -> c.row > tr || (c.row == tr && c.col > tc) }.let { if (it < 0) order.lastIndex else it })
                                                    .coerceIn(0, order.lastIndex)
                                                if (to != index) {
                                                    val next = order.toMutableList().apply { add(to, removeAt(index)) }
                                                    order = next
                                                    commitOrder(next)
                                                }
                                                dragIndex = null; dragOffset = androidx.compose.ui.geometry.Offset.Zero
                                            },
                                        )
                                    },
                            )
                            EditPillVisual(
                                modifier       = Modifier.align(Alignment.TopStart).padding(4.dp).clickable {
                                    when (item) { is Metric -> onMetricSettings(item.id); is PanelWithMetrics -> onChildSettings(item.panel.id) }
                                },
                                containerColor = MaterialTheme.colorScheme.secondaryContainer,
                                iconTint       = MaterialTheme.colorScheme.onSecondaryContainer,
                                icon           = Icons.Outlined.Settings,
                                contentDesc    = "Settings",
                            )
                            // X = REMOVE, as on every panel; taking it out of the
                            // drawer is its own pop-out icon (Jim, 2026-10-31).
                            EditPillVisual(
                                modifier       = Modifier.align(Alignment.TopEnd).padding(4.dp).clickable {
                                    when (item) { is Metric -> onRemoveMetric(item.id); is PanelWithMetrics -> onRemoveChild(item.panel.id) }
                                },
                                containerColor = MaterialTheme.colorScheme.errorContainer,
                                iconTint       = MaterialTheme.colorScheme.onErrorContainer,
                                icon           = Icons.Outlined.Close,
                                contentDesc    = "Remove",
                            )
                            EditPillVisual(
                                modifier       = Modifier.align(Alignment.BottomStart).padding(4.dp).clickable {
                                    when (item) { is Metric -> onTakeOutMetric(item.id); is PanelWithMetrics -> onTakeOutChild(item.panel.id) }
                                },
                                containerColor = MaterialTheme.colorScheme.secondaryContainer,
                                iconTint       = MaterialTheme.colorScheme.onSecondaryContainer,
                                icon           = Icons.AutoMirrored.Outlined.OpenInNew,
                                contentDesc    = "Take out of the drawer",
                            )
                            // ITS SIZE in the drawer's grid.
                            var sizing by remember(item) { mutableStateOf(false) }
                            Box(Modifier.align(Alignment.BottomEnd).padding(4.dp)) {
                                EditPillVisual(
                                    // DRAG TO RESIZE, tap for the sizes (Jim, 2026-10-31:
                                    // the arrows "don't work" — a drag went to the drawer's
                                    // scroll). The drag is consumed here, so it never scrolls.
                                    modifier       = Modifier
                                        .pointerInput(item, gcols, cells, cfg) {
                                            detectDragGestures(
                                                onDragStart = { resizeIndex = index; resizeDelta = androidx.compose.ui.geometry.Offset.Zero },
                                                onDrag = { change, d -> change.consume(); resizeDelta += d },
                                                onDragCancel = { resizeIndex = null; resizeDelta = androidx.compose.ui.geometry.Offset.Zero },
                                                onDragEnd = {
                                                    val c = cells[index]
                                                    val cs = ((c.colSpan * unitWPx + resizeDelta.x) / unitWPx).roundToInt().coerceIn(1, gcols)
                                                    val rs = ((c.rowSpan * unitHPx + resizeDelta.y) / unitHPx).roundToInt().coerceIn(1, 4)
                                                    resizeIndex = null; resizeDelta = androidx.compose.ui.geometry.Offset.Zero
                                                    if (cs != c.colSpan || rs != c.rowSpan) when (item) {
                                                        is Metric -> onDisplayConfig(com.eumeter.ui.model.DrawerGrid.withMetricSpan(cfg, item.id, cs, rs))
                                                        is PanelWithMetrics -> onChildDisplayConfig(item.panel.id, com.eumeter.ui.model.DrawerGrid.withChildSpan(item.panel.displayConfig, cs, rs))
                                                    }
                                                },
                                            )
                                        }
                                        .clickable { sizing = true },
                                    containerColor = MaterialTheme.colorScheme.primary,
                                    iconTint       = MaterialTheme.colorScheme.onPrimary,
                                    icon           = Icons.Outlined.OpenInFull,
                                    contentDesc    = "Size",
                                )
                                DropdownMenu(expanded = sizing, onDismissRequest = { sizing = false }) {
                                    val now = spanOf(item)
                                    com.eumeter.ui.model.DrawerGrid.SPAN_CHOICES.filter { it.first <= gcols }.forEach { (cs, rs) ->
                                        DropdownMenuItem(
                                            text = { EuLabel(if (now == cs to rs) "$cs × $rs  ✓" else "$cs × $rs") },
                                            onClick = {
                                                sizing = false
                                                when (item) {
                                                    is Metric -> onDisplayConfig(com.eumeter.ui.model.DrawerGrid.withMetricSpan(cfg, item.id, cs, rs))
                                                    is PanelWithMetrics -> onChildDisplayConfig(item.panel.id, com.eumeter.ui.model.DrawerGrid.withChildSpan(item.panel.displayConfig, cs, rs))
                                                }
                                            },
                                        )
                                    }
                                }
                            }
                        }
                        }
                      }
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
    compoundViewedChild: Map<Long, String> = emptyMap(),
    onMove           : (id: Long, col: Int, row: Int, colSpan: Int, rowSpan: Int) -> Unit,
    onDisplace       : (movingId: Long, newCol: Int, newRow: Int, newColSpan: Int, newRowSpan: Int) -> Unit,
    onCompound       : (movingId: Long, targetId: Long) -> Unit,
    onRemove         : (id: Long) -> Unit,
    onOpenSettings   : (id: Long) -> Unit,
    onResizeWithPush  : (panelId: Long, pcol: Int, prow: Int, finCs: Int, finRs: Int, pushes: List<Triple<Long, Int, Int>>) -> Unit = { _, _, _, _, _, _ -> },
    onMoveToPage      : (id: Long, direction: Int) -> Unit = { _, _ -> },
    /** A panel was dropped on a room door — open the informed flow. */
    onDropOnDoor      : (panelId: Long, doorPanelId: Long) -> Unit = { _, _ -> },
    onEdgeHover       : (Int?) -> Unit = {},
    externalDragId    : Long? = null,
    /** The bump preview of the drag [externalDragId] names (or the bump its
     *  drop just made, while that settles) — this grid draws the tiles. */
    externalBump      : List<com.eumeter.ui.grid.GridBump> = emptyList(),
    picked            : Set<Long> = emptySet(),
    onTogglePick      : (Long) -> Unit = {},
    onPutPickedInto   : (drawerPanelId: Long) -> Unit = {},
    onDeadSpaceTap    : () -> Unit = {},
    openFolderPanelId : Long? = null,
    /** A tap on a drawer: open the drawer itself, in its edit mode. */
    onEnterDrawer     : (Long) -> Unit = {},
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
    /** "Make a drawer" / "Into the drawer" just happened: the chip sits on that drawer. */
    undoDrawerDrop    : Panel? = null,
    onUndoDrawerDrop  : () -> Unit = {},
    onDismissDrawerDropUndo: () -> Unit = {},
) {
    val density      = androidx.compose.ui.platform.LocalDensity.current
    val haptics      = LocalHapticFeedback.current
    val gapPx        = with(density) { 8.dp.toPx() }
    val cellHeightPx = with(density) { 36.dp.toPx() }
    // Page-edge drop zone width — drops here move the panel to the adjacent page.
    val pageEdgePx   = with(density) { com.eumeter.ui.gesture.GestureSpec.PAGE_FLIP_EDGE_DP.toPx() }
    // 28dp pill + 4dp padding from corner edge (with a little slack)
    val pillZonePx   = with(density) { 36.dp.toPx() }
    // Drift thresholds — pulled from GestureSpec so they scale with density
    // and stay consistent with the rest of the gesture system (see §3 invariants).
    val tapSlopPx    = with(density) { com.eumeter.ui.gesture.GestureSpec.TAP_MAX_DRIFT_DP.toPx() }
    val dragSlopPx   = with(density) { com.eumeter.ui.gesture.GestureSpec.DRAG_ACTIVATE_DP.toPx() }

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
    // The bump a DISPLACE drop just made, held on screen until the database
    // brings the tile's new cell — see BUMP_SETTLE_MS.
    var settlingBump by remember { mutableStateOf<List<com.eumeter.ui.grid.GridBump>>(emptyList()) }
    LaunchedEffect(settlingBump) {
        if (settlingBump.isNotEmpty()) {
            delay(com.eumeter.ui.grid.BUMP_SETTLE_MS)
            settlingBump = emptyList()
        }
    }
    val pickedLatest by rememberUpdatedState(newValue = picked)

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
        // ROOM FOR THE FOLDER POPUP. The popup anchors BELOW its panel as a
        // child of this canvas Box — and Compose never hit-tests a child
        // outside its parent's bounds. A compound on the grid's bottom rows
        // hung its popup past the canvas edge: fully drawn, completely
        // untouchable — reorder, gear, detach all dead (Jim). The grid
        // growing downward is what turned this on: every new panel pushed
        // the compounds nearer the edge. While a folder is open the canvas
        // extends far enough that the popup always lies inside it (the
        // extra space is just scrollable emptiness below the grid).
        val canvasHeightDp = with(density) { (canvasRows * rowStride).toDp() } +
            (if (openFolderPanelId != null) 640.dp else 0.dp)

        // Ghost (landing target) cell — recomputes only when finger crosses a cell boundary.
        val ghost by remember(colStride, rowStride) {
            derivedStateOf {
                val id = dragId ?: return@derivedStateOf null
                val wx = fingerX - dragGrabX
                val wy = fingerY - dragGrabY
                val gc = (wx / colStride).roundToInt().coerceIn(0, GRID_COLUMNS - dragColSpan)
                val gr = (wy / rowStride).roundToInt().coerceAtLeast(0)
                val (px, py) = com.eumeter.ui.grid.GridEdit.tileCentre(fingerX, fingerY, dragGrabX, dragGrabY, dragColSpan, dragRowSpan, cellWidthPx, cellHeightPx, gapPx)
                Triple(gc, gr, panelGhostStateFor(id, gc, gr, dragColSpan, dragRowSpan, panelsLatest, px, py, colStride, rowStride, cellWidthPx, cellHeightPx, gapPx))
            }
        }

        // Compound target — the panel the drag would merge into on release.
        val compoundTargetId by remember {
            derivedStateOf {
                val g = ghost ?: return@derivedStateOf null
                val (gc, gr, gs) = g
                if (gs != PanelGhostState.COMPOUND) return@derivedStateOf null
                val (px, py) = com.eumeter.ui.grid.GridEdit.tileCentre(fingerX, fingerY, dragGrabX, dragGrabY, dragColSpan, dragRowSpan, cellWidthPx, cellHeightPx, gapPx)
                panelDropTargetFor(
                    dragId ?: return@derivedStateOf null, gc, gr, dragColSpan, dragRowSpan, panelsLatest,
                    px, py, colStride, rowStride, cellWidthPx, cellHeightPx, gapPx,
                )
            }
        }

        // THE BUMP PREVIEW (Jim, 2026-09-30: "live movement options before
        // dropping to show where things go like android home screen"): the
        // neighbour a DISPLACE drop would bump, and the cell it would land
        // in, shown while the drag is still in hand. Keyed on the ghost, so
        // it is asked again only when the landing cell or its state changes
        // — not per pixel.
        // After a beat (DISPLACE_DWELL_MS): the covered panels stay put
        // while the finger is still deciding between a join and a bump.
        var liveBump by remember { mutableStateOf<List<com.eumeter.ui.grid.GridBump>>(emptyList()) }
        LaunchedEffect(ghost, panels) {
            val g  = ghost
            val id = dragId
            if (g == null || id == null || g.third != PanelGhostState.DISPLACE) { liveBump = emptyList(); return@LaunchedEffect }
            if (liveBump.isEmpty()) kotlinx.coroutines.delay(GestureSpec.DISPLACE_DWELL_MS)
            liveBump = panelBumpFor(id, g.first, g.second, dragColSpan, dragRowSpan, panels)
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
                // Drawing only: the bumped tile slides to its previewed cell
                // and back; its stored cell is not touched until release.
                val bumpSlide = com.eumeter.ui.grid.rememberBumpSlide(
                    pwm.panel.id,
                    liveBump.firstOrNull { it.id == pwm.panel.id }
                        ?: externalBump.firstOrNull { it.id == pwm.panel.id }
                        ?: settlingBump.firstOrNull { it.id == pwm.panel.id },
                    effective.gridCol, effective.gridRow, colStride, rowStride,
                )

                Box(
                    modifier = Modifier.offset {
                        IntOffset(
                            (effective.gridCol * colStride).roundToInt(),
                            (effective.gridRow * rowStride).roundToInt(),
                        ) + bumpSlide()
                    },
                ) {
                    EditPanelTile(
                        pwm                 = pwm,
                        widthPx             = tileW,
                        heightPx            = tileH,
                        isOriginPlaceholder = isDragging,
                        viewedChild         = compoundViewedChild[pwm.panel.id],
                        isCompoundTarget    = (!isDragging && compoundTargetId == pwm.panel.id),
                        compoundGlowAlpha   = if (!isDragging && compoundTargetId == pwm.panel.id) compoundGlowAlpha else 0f,
                        pills               = pillsFor(effective.gridColSpan, effective.gridRowSpan),
                        picked              = pwm.panel.id in picked,
                    )
                    if (isSuperRoomConfig(pwm.panel.displayConfig)) {
                        Box(
                            Modifier
                                .matchParentSize()
                                .border(
                                    2.dp,
                                    MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                                    androidx.compose.foundation.shape.CutCornerShape(14.dp),
                                ),
                        )
                    }
                }
            }

            // ── 2. Landing ghost outline (only during drag) ───────────────────
            val g = ghost
            if (g != null) {
                val (gc0, gr0, gs) = g
                // A JOIN OUTLINES WHAT IT JOINS (Jim, 2026-10-31: "add to
                // drawer seems centered on bottom right of panel … weirdly
                // uncentered"): the moving tile's landing cell sat in one
                // corner of a bigger drawer; the drawer itself is the target.
                val joinTgt = if (gs == PanelGhostState.COMPOUND || gs == PanelGhostState.ROOM_DROP)
                    com.eumeter.ui.grid.GridEdit.tileCentre(fingerX, fingerY, dragGrabX, dragGrabY, dragColSpan, dragRowSpan, cellWidthPx, cellHeightPx, gapPx).let { (px, py) ->
                        panelDropTargetFor(
                            dragId ?: -1L, gc0, gr0, dragColSpan, dragRowSpan, panelsLatest,
                            px, py, colStride, rowStride, cellWidthPx, cellHeightPx, gapPx,
                        )
                    }?.let { t -> panelsLatest.firstOrNull { it.panel.id == t }?.panel }
                else null
                val gc = joinTgt?.gridCol ?: gc0
                val gr = joinTgt?.gridRow ?: gr0
                val gcs = joinTgt?.gridColSpan ?: dragColSpan
                val grs = joinTgt?.gridRowSpan ?: dragRowSpan
                val ghostW = gcs * cellWidthPx + (gcs - 1) * gapPx
                val ghostH = grs * cellHeightPx + (grs - 1) * gapPx
                val ghostColor = when (gs) {
                    PanelGhostState.VALID     -> MaterialTheme.colorScheme.primary
                    PanelGhostState.DISPLACE  -> MaterialTheme.colorScheme.secondary
                    PanelGhostState.COMPOUND  -> MaterialTheme.colorScheme.tertiary
                    // A door under the drag: release = into the room.
                    PanelGhostState.ROOM_DROP -> MaterialTheme.colorScheme.tertiary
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
                        viewedChild         = compoundViewedChild[floatPwm.panel.id],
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
                            // A ONE-ROW or ONE-COLUMN tile wears no pills — three
                            // 28 dp pills never fit a 36 dp cell (Jim, 2026-10-29:
                            // "tiny ones don't see the gear and X and arrows").
                            // Its controls are the pick bar: tap it, act below.
                            // A 2×1 (or 1×2) has room for two: gear and resize at the
                            // ends of its long side; X stays in the pick bar (Jim,
                            // 2026-10-30: "they can fit the drag arrows and gears, just
                            // then tap for delete").
                            val pillMode = pillsFor(hit.panel.gridColSpan, hit.panel.gridRowSpan)
                            val inSettings = when (pillMode) {
                                EditPills.CORNERS -> localX < pillW && localY < pillH
                                EditPills.ROW     -> localX < pillW
                                EditPills.COLUMN  -> localY < pillH
                                EditPills.NONE    -> false
                            }
                            val inRemove   = pillMode == EditPills.CORNERS && localX > tileW - pillW && localY < pillH
                            val inResize   = when (pillMode) {
                                EditPills.CORNERS -> localX > tileW - pillW && localY > tileH - pillH
                                EditPills.ROW     -> localX > tileW - pillW
                                EditPills.COLUMN  -> localY > tileH - pillH
                                EditPills.NONE    -> false
                            }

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
                                    val isCompoundPanel = hit.metrics.size > 1 || hit.childPanels.isNotEmpty() ||
                                        com.eumeter.ui.model.DrawerPanel.isDrawer(hit.panel.displayConfig)
                                    // A ONE-ROW OR ONE-COLUMN DRAWER carries no corner
                                    // pills, so a tap PICKS it like every other small
                                    // tile — its size and remove are on the pick bar
                                    // (Jim, 2026-10-31: "tiny drawers don't have the
                                    // same resize and delete options other do"); a
                                    // second tap opens it.
                                    val tinyDrawer = isCompoundPanel &&
                                        (hit.panel.gridColSpan == 1 || hit.panel.gridRowSpan == 1)
                                    var startDrag = false
                                    var lastX = dx
                                    var lastY = dy
                                    val downAt = System.currentTimeMillis()
                                    while (true) {
                                        val ev = awaitPointerEvent()
                                        val ch = ev.changes.firstOrNull { it.id == down.id } ?: return@awaitEachGesture
                                        ch.consume()
                                        lastX = ch.position.x
                                        lastY = ch.position.y
                                        val drift = (ch.position - down.position).getDistance()
                                        if (!ch.pressed) {
                                            if (drift < dragSlopPx) {
                                                // PICKING (Jim, 2026-10-29: "take a whole
                                                // bunch of tiny icons and arrange them into
                                                // drawers … in one sitting"): a tap picks a
                                                // panel; a HOLD picks any panel, a drawer
                                                // too; a tap on a drawer while picking puts
                                                // the picked in; with nothing picked it
                                                // opens the drawer as it always did.
                                                val id = hit.panel.id
                                                val held = System.currentTimeMillis() - downAt >= PICK_HOLD_MS
                                                val picking = pickedLatest.isNotEmpty()
                                                when {
                                                    held -> onTogglePick(id)
                                                    isCompoundPanel && picking && id !in pickedLatest -> onPutPickedInto(id)
                                                    tinyDrawer && pickedLatest == setOf(id) -> { onTogglePick(id); onOpenFolder(id) }
                                                    tinyDrawer && !picking -> onTogglePick(id)
                                                    // The small menu first, as always; its "Open drawer"
                                                    // goes in, still editing (Jim, 2026-10-31: "first
                                                    // bring up that menu … not automatically jump right in").
                                                    isCompoundPanel && !picking ->
                                                        if (openFolderLatest == id) onCloseFolder() else onOpenFolder(id)
                                                    else -> onTogglePick(id)
                                                }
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
                                    settlingBump = emptyList()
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
                                    var edgeAnchorX = 0f
                                    var edgeAnchorY = 0f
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
                                        // A flip needs a STILL finger at the edge.
                                        val stirred = dir != 0 && dir == edgeDir &&
                                            kotlin.math.hypot(fingerX - edgeAnchorX, fingerY - edgeAnchorY) > tapSlopPx
                                        if (dir != edgeDir || stirred) {
                                            edgeDir    = dir
                                            edgeAnchorX = fingerX; edgeAnchorY = fingerY
                                            edgeFlipAt = if (dir != 0)
                                                System.currentTimeMillis() +
                                                    com.eumeter.ui.gesture.GestureSpec.PAGE_FLIP_DWELL_MS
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
                                            val (px, py) = com.eumeter.ui.grid.GridEdit.tileCentre(fingerX, fingerY, dragGrabX, dragGrabY, pcs, prs, cellWidthPx, cellHeightPx, gapPx)
                                            val gs = panelGhostStateFor(pid, landCol, landRow, pcs, prs, panelsLatest, px, py, colStride, rowStride, cellWidthPx, cellHeightPx, gapPx)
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
                                                    // The bumped tiles stay where the preview
                                                    // slid them while the write comes round.
                                                    settlingBump = panelBumpFor(pid, landCol, landRow, pcs, prs, panelsLatest)
                                                    onDisplace(pid, landCol, landRow, pcs, prs)
                                                }
                                                PanelGhostState.COMPOUND -> {
                                                    val tgt = panelDropTargetFor(pid, landCol, landRow, pcs, prs, panelsLatest, px, py, colStride, rowStride, cellWidthPx, cellHeightPx, gapPx)
                                                    if (tgt != null) onCompound(pid, tgt)
                                                }
                                                // Dropped on a DOOR: hand up — the
                                                // informed add-to-room flow owns it.
                                                PanelGhostState.ROOM_DROP -> {
                                                    val tgt = panelDropTargetFor(pid, landCol, landRow, pcs, prs, panelsLatest, px, py, colStride, rowStride, cellWidthPx, cellHeightPx, gapPx)
                                                    if (tgt != null) onDropOnDoor(pid, tgt)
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

            // ── 5. Undo merge — just below the panel that was merged into ─────────
            // ── 5b. Undo remove — where the deleted panel stood ──────────────────
            // NEVER SQUEEZED (Jim, 2026-10-30: "undo button too small, invisible
            // text when icon is tiny"): the chip keeps its own size whatever it
            // is anchored to — a 1×1 is narrower than the word "Undo" — centred
            // on its anchor and nudged inward so it never leaves the grid.
            val undoTargetPwm = if (undoPanelId != null)
                panelsLatest.firstOrNull { it.panel.id == undoPanelId } else null
            if (undoTargetPwm != null) {
                val p = undoTargetPwm.panel
                val uw = p.gridColSpan * cellWidthPx + (p.gridColSpan - 1) * gapPx
                val uh = p.gridRowSpan * cellHeightPx + (p.gridRowSpan - 1) * gapPx
                Box(
                    Modifier.zIndex(40f).anchoredUndo(
                        p.gridCol * colStride, p.gridRow * rowStride + uh + gapPx, uw, 0f, widthPx,
                    ),
                ) { UndoChip("Undo merge", onClick = onUndoMerge, onDismiss = onDismissUndo) }
            }
            val removedPanel = undoRemovedPanel
            if (removedPanel != null) {
                val rw = removedPanel.gridColSpan * cellWidthPx + (removedPanel.gridColSpan - 1) * gapPx
                val rh = removedPanel.gridRowSpan * cellHeightPx + (removedPanel.gridRowSpan - 1) * gapPx
                Box(
                    Modifier.zIndex(40f).anchoredUndo(
                        removedPanel.gridCol * colStride, removedPanel.gridRow * rowStride, rw, rh, widthPx,
                    ),
                ) { UndoChip("Undo remove", onClick = onUndoRemove, onDismiss = onDismissRemoveUndo) }
            }
            val dropPanel = undoDrawerDrop?.let { a -> panelsLatest.firstOrNull { it.panel.id == a.id }?.panel ?: a }
            if (dropPanel != null) {
                val dw = dropPanel.gridColSpan * cellWidthPx + (dropPanel.gridColSpan - 1) * gapPx
                val dh = dropPanel.gridRowSpan * cellHeightPx + (dropPanel.gridRowSpan - 1) * gapPx
                Box(
                    Modifier.zIndex(40f).anchoredUndo(
                        dropPanel.gridCol * colStride, dropPanel.gridRow * rowStride + dh + gapPx, dw, 0f, widthPx,
                    ),
                ) { UndoChip("Undo drawer", onClick = onUndoDrawerDrop, onDismiss = onDismissDrawerDropUndo) }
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
                    onEnter          = { onEnterDrawer(folderTargetPwm.panel.id) },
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

/** The panel's own face, drawn inert inside its edit tile (see HomePanelGrid). */
private val LocalEditFace = androidx.compose.runtime.compositionLocalOf<(@Composable (PanelWithMetrics) -> Unit)?> { null }

// Visual-only tile used in edit mode. NO pointerInputs — gesture surface above handles input.
@Composable
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
private fun EditPanelTile(
    pwm                 : PanelWithMetrics,
    widthPx             : Float,
    heightPx            : Float,
    isOriginPlaceholder : Boolean,
    isFloating          : Boolean = false,
    isCompoundTarget    : Boolean = false,
    compoundGlowAlpha   : Float   = 0f,
    viewedChild         : String? = null,
    /** Which pills the tile wears — see [pillsFor]. */
    pills               : EditPills = EditPills.CORNERS,
    /** Picked for the edit-mode bar. */
    picked              : Boolean = false,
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

    // The panel's display config, parsed once and shared (ConfigCache): this
    // composable read it three times per panel per recomposition.
    val panelCfg = com.eumeter.ui.model.ConfigCache.parse(pwm.panel.displayConfig)
    val isCompound = pwm.metrics.size > 1 || panelCfg.optBoolean(com.eumeter.ui.model.DrawerPanel.KEY, false)
    val isSpacerPanel = pwm.metrics.isEmpty() && panelCfg.optBoolean("spacer", false)
    val spacerBg: Color? = if (isSpacerPanel) runCatching {
        val hex = panelCfg.optString("spacerColor", "")
        if (hex.isBlank()) null else Color(android.graphics.Color.parseColor(hex))
    }.getOrNull() else null
    // The face the home shows, when there is one to show: no generic label,
    // no badge — the outline alone says "edit mode".
    val face = if (isSpacerPanel) null else LocalEditFace.current

    Box(
        modifier = modifier
            .width(widthDp)
            .height(heightDp)
            .clip(MaterialTheme.shapes.medium)
            .background(
                when {
                    spacerBg != null -> spacerBg
                    face != null     -> Color.Transparent
                    isFloating       -> MaterialTheme.colorScheme.surfaceContainerHighest
                    else             -> MaterialTheme.colorScheme.surfaceContainerHigh
                }
            ),
    ) {
        if (face != null) Box(Modifier.matchParentSize()) {
            CompositionLocalProvider(com.eumeter.ui.widget.LocalPanelInert provides true) { face(pwm) }
        }
        if (picked) Box(Modifier.matchParentSize().background(MaterialTheme.colorScheme.tertiary.copy(alpha = 0.16f)))
        // THE BOUNDARY, over the face.
        Box(
            Modifier.matchParentSize().border(
                width = if (picked) 3.dp else 2.dp,
                color = when {
                    picked     -> MaterialTheme.colorScheme.tertiary
                    isCompound -> MaterialTheme.colorScheme.secondary
                    else       -> MaterialTheme.colorScheme.primary
                },
                shape = MaterialTheme.shapes.medium,
            ),
        )
        if (face == null) Column(
            modifier            = Modifier
                .fillMaxSize()
                .padding(horizontal = 12.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            val panelName = panelCfg.optString("panelName", "")
            // Entering edit from a child page keeps that child identifiable —
            // the tile leads with the child you were on.
            val label = when {
                isSpacerPanel          -> "Spacer"
                isCompound && viewedChild != null ->
                    viewedChild + (if (panelName.isNotBlank()) "\u000A· " + panelName + " ·" else "")
                panelName.isNotBlank() -> panelName
                else -> pwm.metrics.joinToString(separator = " · ") { it.label() }
                            .ifBlank { "Tile" }
            }
            // A tiny tile cannot fit its name: once PICKED (a tap) it scrolls
            // by; every tiny name scrolling at once was "too visually noisy"
            // (Jim, 2026-10-29).
            if (pills == EditPills.CORNERS) Text(
                text      = label,
                style     = MaterialTheme.typography.bodyMedium,
                color     = MaterialTheme.colorScheme.onSurface,
                maxLines  = 3,
                textAlign = TextAlign.Center,
            ) else Text(
                text      = label,
                style     = MaterialTheme.typography.labelSmall,
                color     = MaterialTheme.colorScheme.onSurface,
                maxLines  = 1,
                softWrap  = false,
                overflow  = TextOverflow.Ellipsis,
                modifier  = Modifier
                    .padding(
                        horizontal = if (pills == EditPills.ROW) 20.dp else 0.dp,
                        vertical   = if (pills == EditPills.COLUMN) 26.dp else 0.dp,
                    )
                    .then(if (picked) Modifier.basicMarquee(iterations = Int.MAX_VALUE) else Modifier),
            )
        }

        if (pills == EditPills.ROW || pills == EditPills.COLUMN) {
        EditPillVisual(
            modifier       = Modifier.align(if (pills == EditPills.ROW) Alignment.CenterStart else Alignment.TopCenter).padding(4.dp),
            containerColor = MaterialTheme.colorScheme.secondaryContainer,
            iconTint       = MaterialTheme.colorScheme.onSecondaryContainer,
            icon           = Icons.Outlined.Settings,
            contentDesc    = "Tile settings",
        )
        EditPillVisual(
            modifier       = Modifier.align(if (pills == EditPills.ROW) Alignment.CenterEnd else Alignment.BottomCenter).padding(4.dp),
            containerColor = MaterialTheme.colorScheme.primary,
            iconTint       = MaterialTheme.colorScheme.onPrimary,
            icon           = Icons.Outlined.OpenInFull,
            contentDesc    = "Resize tile",
        )
        }

        if (pills == EditPills.CORNERS) {
        EditPillVisual(
            modifier       = Modifier.align(Alignment.TopStart).padding(4.dp),
            containerColor = MaterialTheme.colorScheme.secondaryContainer,
            iconTint       = MaterialTheme.colorScheme.onSecondaryContainer,
            icon           = Icons.Outlined.Settings,
            contentDesc    = "Tile settings",
        )
        EditPillVisual(
            modifier       = Modifier.align(Alignment.TopEnd).padding(4.dp),
            containerColor = MaterialTheme.colorScheme.errorContainer,
            iconTint       = MaterialTheme.colorScheme.onErrorContainer,
            icon           = Icons.Outlined.Close,
            contentDesc    = "Remove tile",
        )
        EditPillVisual(
            modifier       = Modifier.align(Alignment.BottomEnd).padding(4.dp),
            containerColor = MaterialTheme.colorScheme.primary,
            iconTint       = MaterialTheme.colorScheme.onPrimary,
            icon           = Icons.Outlined.OpenInFull,
            contentDesc    = "Resize tile",
        )
        }

        // Drawer badge — folder icon + metric count at bottom-start
        if (face == null && isCompound && pills == EditPills.CORNERS) {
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

/** Edit-mode pills by tile shape: CORNERS = gear, X, resize; ROW/COLUMN = a
 *  two-cell strip with gear and resize at its ends (delete via the pick bar);
 *  NONE = a single cell, all controls in the pick bar. */
internal enum class EditPills { CORNERS, ROW, COLUMN, NONE }

internal fun pillsFor(colSpan: Int, rowSpan: Int): EditPills = when {
    colSpan > 1 && rowSpan > 1 -> EditPills.CORNERS
    colSpan > 1                -> EditPills.ROW
    rowSpan > 1                -> EditPills.COLUMN
    else                       -> EditPills.NONE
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

// ── Manual numeric entry pop-out ─────────────────────────────────────────────

@Composable
private fun ManualEntryDialog(
    state   : HomeViewModel.ManualEntryState,
    onCommit: (String) -> Unit,
    onCancel: () -> Unit,
) {
    var text by remember(state.metricId) { mutableStateOf("") }
    val focusRequester = remember { androidx.compose.ui.focus.FocusRequester() }
    LaunchedEffect(state.metricId) { focusRequester.requestFocus() }
    // The value LIVES in its panel: the entry card pops OUT of the tapped
    // panel (scale + travel from its on-screen spot) instead of arriving as
    // an external sheet from the bottom of the screen.
    val progress = remember(state.metricId) { Animatable(0f) }
    LaunchedEffect(state.metricId) { progress.animateTo(1f, tween(200)) }
    BackHandler { onCancel() }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.4f * progress.value))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication        = null,
            ) { onCancel() }
            .imePadding(),
        contentAlignment = Alignment.Center,
    ) {
        var cardCenter by remember { mutableStateOf<Offset?>(null) }
        Surface(
            shape          = MaterialTheme.shapes.large,
            color          = MaterialTheme.colorScheme.surfaceContainerHigh,
            tonalElevation = 6.dp,
            modifier = Modifier
                .fillMaxWidth(0.92f)
                .onGloballyPositioned { cardCenter = it.boundsInRoot().center }
                .graphicsLayer {
                    val p    = progress.value
                    val from = PanelOriginStore.originPx
                    val to   = cardCenter
                    if (from != null && to != null) {
                        translationX = (from.x - to.x) * (1f - p)
                        translationY = (from.y - to.y) * (1f - p)
                    }
                    scaleX = 0.3f + 0.7f * p
                    scaleY = 0.3f + 0.7f * p
                    alpha  = (p * 2.5f).coerceAtMost(1f)
                }
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication        = null,
                ) { /* consume — tapping the card must not dismiss */ },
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
                TextButton(onClick = onCancel) { EuLabel("Cancel") }
                TextButton(onClick = { onCommit(text) }) { EuLabel("Save") }
            }
        }
        }
    }
}

/** Greets by the LOGICAL day, not the wall clock: until the global
 *  day-change time (Settings, default 04:00) the day hasn't rolled over —
 *  it is still last night, and the greeting stays "Good night". */
private fun timeAwareGreeting(dayChangeTime: String): String {
    val cal = java.util.Calendar.getInstance()
    val nowMin = cal.get(java.util.Calendar.HOUR_OF_DAY) * 60 + cal.get(java.util.Calendar.MINUTE)
    val resetMin = dayChangeTime.split(":").let {
        (it.getOrNull(0)?.trim()?.toIntOrNull() ?: 4) * 60 +
            (it.getOrNull(1)?.trim()?.toIntOrNull() ?: 0)
    }
    val hour = nowMin / 60
    return when {
        nowMin < resetMin -> "Good night"
        hour < 12 -> "Good morning"
        hour < 17 -> "Good afternoon"
        hour < 21 -> "Good evening"
        else      -> "Good night"
    }
}

private fun todayDateString(): String =
    com.eumeter.app.ui.util.DateFormatting.dayFormat().format(Date())

/** "Wed 23 Sep" — the header's fallback when the long form will not fit one line. */
private fun todayDateStringShort(): String =
    java.text.SimpleDateFormat("EEE d MMM", java.util.Locale.getDefault()).format(Date())

// ── Panel grid drag helpers ───────────────────────────────────────────────────

/** Indicates the outcome of dropping a dragged panel at a given grid position. */
/** The room behind a door panel, or null when the panel is not a door. */
private fun doorRoomIdOf(
    panels: List<com.eumeter.app.domain.model.PanelWithMetrics>,
    panelId: Long,
): Long? = panels.firstOrNull { it.panel.id == panelId }?.let { doorRoomIdIn(it) }

/** Every cabinet with a door in [pwm] — its own, or any nested at any depth. */
private fun doorDrawerUidsOf(pwm: com.eumeter.app.domain.model.PanelWithMetrics): List<String> {
    val own = runCatching { org.json.JSONObject(pwm.panel.displayConfig).optString("drawerDoorFor", "") }
        .getOrDefault("").takeIf { it.isNotBlank() }
    return listOfNotNull(own) + pwm.childPanels.flatMap { doorDrawerUidsOf(it) }
}

/** The drawer behind a door panel, or null when the panel is not a drawer door. */
private fun doorDrawerUidOf(
    panels: List<com.eumeter.app.domain.model.PanelWithMetrics>,
    panelId: Long,
): String? = panels.firstOrNull { it.panel.id == panelId }?.let { pwm ->
    // The panel's own door, else the first cabinet door inside it (a drawer
    // holding a door reads as ROOM_DROP, and until 2026-11-06 this looked
    // only at the top so the drop did nothing — the panel just snapped back).
    fun own(p: com.eumeter.app.domain.model.PanelWithMetrics): String? = runCatching {
        org.json.JSONObject(p.panel.displayConfig).optString("drawerDoorFor", "")
    }.getOrDefault("").takeIf { it.isNotBlank() }
    fun inside(p: com.eumeter.app.domain.model.PanelWithMetrics): String? =
        p.childPanels.firstNotNullOfOrNull { c -> own(c) ?: inside(c) }
    own(pwm) ?: inside(pwm)
}

/** Cabinet → … → this drawer, for the breadcrumb. */
private fun drawerChain(
    drawers: Map<String, com.eumeter.app.data.local.entity.DrawerEntity>,
    uid: String,
): List<com.eumeter.app.data.local.entity.DrawerEntity> {
    val out = ArrayDeque<com.eumeter.app.data.local.entity.DrawerEntity>()
    var cur = drawers[uid]
    var hops = 0
    while (cur != null && hops++ < 32) {
        out.addFirst(cur)
        cur = cur.parentUid?.let { drawers[it] }
    }
    return out.toList()
}

/** The grid's items as list rows — doors, notes, other panels, then the folder's files. */
private fun drawerListItems(
    surfacePanels: List<PanelWithMetrics>,
    drawerInfo: Map<String, com.eumeter.ui.model.DrawerDoorInfo>,
    drawers: Map<String, com.eumeter.app.data.local.entity.DrawerEntity>,
    rooms: Map<Long, RoomEntity>,
    files: List<HomeViewModel.CabinetFile>,
    opened: Map<String, Long> = emptyMap(),
): List<com.eumeter.ui.cabinet.DrawerListItem> {
    val out = mutableListOf<com.eumeter.ui.cabinet.DrawerListItem>()
    surfacePanels.forEach { pwm ->
        val cfg = com.eumeter.ui.model.ConfigCache.parse(pwm.panel.displayConfig)
        val drawerUid = cfg.optString("drawerDoorFor", "").takeIf { it.isNotBlank() }
        val roomId = cfg.optLong("roomDoorFor", -1L).takeIf { it > 0 }
        val single = pwm.metrics.singleOrNull()?.takeIf { pwm.childPanels.isEmpty() }
        when {
            drawerUid != null && pwm.metrics.isEmpty() -> {
                val info = drawerInfo[drawerUid]
                out += com.eumeter.ui.cabinet.DrawerListItem(
                    key = "drawer:$drawerUid",
                    kind = if (info?.isCabinet == true) com.eumeter.ui.cabinet.DrawerListItem.Kind.CABINET
                    else com.eumeter.ui.cabinet.DrawerListItem.Kind.DRAWER,
                    name = info?.name ?: cfg.optString("panelName", "Cabinet"),
                    detail = "cabinet",
                    modifiedAt = drawers[drawerUid]?.updatedAt?.takeIf { it > 0L },
                    openedAt = opened["drawer:$drawerUid"],
                    count = info?.count,
                )
            }
            roomId != null && pwm.metrics.isEmpty() -> out += com.eumeter.ui.cabinet.DrawerListItem(
                key = "room:$roomId", kind = com.eumeter.ui.cabinet.DrawerListItem.Kind.PANEL,
                name = rooms[roomId]?.name ?: "Room", detail = "room",
                openedAt = opened["room:$roomId"],
            )
            single != null && single.inputType.isNoteLike -> {
                // A note's "modified" is its latest version; its size, that
                // version's text (a reset is an empty page, not a version).
                val latest = pwm.latestEntries[single.id]?.takeIf { !it.isReset }
                out += com.eumeter.ui.cabinet.DrawerListItem(
                    key = "note:${single.id}", kind = com.eumeter.ui.cabinet.DrawerListItem.Kind.NOTE,
                    name = single.label(), detail = if (single.inputType == Metric.InputType.TODO) "to-do" else "note",
                    modifiedAt = latest?.timestamp ?: single.createdAt.takeIf { it > 0L },
                    openedAt = opened["note:${single.id}"],
                    sizeBytes = latest?.valueText?.toByteArray(Charsets.UTF_8)?.size?.toLong() ?: 0L,
                )
            }
            cfg.optBoolean("spacer", false) -> Unit
            else -> out += com.eumeter.ui.cabinet.DrawerListItem(
                key = "panel:${pwm.panel.id}", kind = com.eumeter.ui.cabinet.DrawerListItem.Kind.PANEL,
                // THE DRAWER'S OWN NAME, whenever the panel is a drawer (Jim,
                // 2026-11-09: "home list views don't show drawer names that
                // have been set"): a drawer born by dropping one panel on
                // another carries no "drawer" flag, and its name was skipped.
                name = cfg.optString("panelName", "").takeIf {
                    it.isNotBlank() && (cfg.optBoolean(com.eumeter.ui.model.DrawerPanel.KEY, false) || pwm.childPanels.isNotEmpty() || pwm.metrics.size > 1)
                }
                    ?: (if (pwm.metrics.size > 1) com.eumeter.ui.util.groupLabel(pwm.metrics.map { it.toPanelMetric() }) else null)
                    ?: pwm.metrics.firstOrNull()?.label() ?: cfg.optString("panelName", "Tile"),
                detail = when {
                    cfg.optBoolean(com.eumeter.ui.model.DrawerPanel.KEY, false) ->
                        "drawer" + (if (pwm.metrics.isNotEmpty()) " · ${pwm.metrics.size} metrics" else "")
                    pwm.metrics.size > 1 -> "${pwm.metrics.size} metrics"
                    else -> "metric"
                },
                modifiedAt = pwm.metrics.mapNotNull { pwm.latestEntries[it.id]?.timestamp }.maxOrNull(),
            )
        }
    }
    files.forEach { f ->
        out += com.eumeter.ui.cabinet.DrawerListItem(
            key = "file:${f.uri}", kind = com.eumeter.ui.cabinet.DrawerListItem.Kind.FILE,
            name = f.name, detail = f.name.substringAfterLast('.', "").lowercase().ifBlank { "file" },
            modifiedAt = f.modifiedAt, openedAt = opened["file:${f.uri}"], sizeBytes = f.size,
        )
    }
    return out
}

private fun humanSize(bytes: Long): String = when {
    bytes < 1024 -> "$bytes B"
    bytes < 1024 * 1024 -> "${bytes / 1024} KB"
    else -> String.format(java.util.Locale.ROOT, "%.1f MB", bytes / (1024.0 * 1024.0))
}

/** Open a cabinet file in whatever app handles it — the SAF document uri with a read grant, no FileProvider. */
/**
 * A file in a cabinet's linked folder: eumeter only lists, so the file goes
 * to eufiles, which opens it when it's on this phone, offers the backup copy,
 * or says which device has it.
 */
private fun openInEufiles(context: android.content.Context, deviceId: String, folderUid: String, path: String) {
    val i = android.content.Intent("com.eumeter.eufiles.action.OPEN_PLACE").setPackage("com.eumeter.eufiles")
        .putExtra("deviceId", deviceId).putExtra("folderUid", folderUid).putExtra("path", path)
        .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
    runCatching { context.startActivity(i) }.onFailure {
        android.widget.Toast.makeText(context, "Install eufiles to open files", android.widget.Toast.LENGTH_SHORT).show()
    }
}

private fun openCabinetFile(context: android.content.Context, f: HomeViewModel.CabinetFile) {
    runCatching {
        val intent = android.content.Intent(android.content.Intent.ACTION_VIEW)
            .setDataAndType(android.net.Uri.parse(f.uri), f.mime)
            .addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
        context.startActivity(android.content.Intent.createChooser(intent, "Open ${f.name}"))
    }.onFailure {
        android.widget.Toast.makeText(context, "No app can open ${f.name}", android.widget.Toast.LENGTH_SHORT).show()
    }
}

@Composable
private fun DrawerFilesStrip(
    files: List<HomeViewModel.CabinetFile>,
    onOpen: (HomeViewModel.CabinetFile) -> Unit,
) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 4.dp)
            .horizontalScroll(rememberScrollState()),
    ) {
        files.forEach { f ->
            androidx.compose.material3.AssistChip(
                onClick = { onOpen(f) },
                label = { Text(f.name, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis) },
            )
        }
    }
}

@Composable
private fun DrawerBreadcrumb(
    chain : List<com.eumeter.app.data.local.entity.DrawerEntity>,
    @Suppress("UNUSED_PARAMETER") onBack: () -> Unit,
    listView: Boolean = false,
    onToggleView: () -> Unit = {},
    onSearch: () -> Unit = {},
    /** "Tidy up": doors first, then the rest, no gaps (HomeViewModel.tidyDrawerSurface). */
    onTidy: (() -> Unit)? = null,
    /** A picture under the bar: the icons take the header's quiet well. */
    onBackdrop: Boolean = false,
    /** "Show a folder's files here…" (the cabinet's folderLink). */
    onFolder: (() -> Unit)? = null,
    hasFolder: Boolean = false,
) {
    // THE CABINET'S OWN ROW, in the style of the icons that stand over the
    // whole record (gear, sync: 34 dp, onSurfaceVariant, and over a picture
    // the same translucent pill the header's icons sit on). It holds
    // only what is cabinet-level: the name chain, search here, grid ⇄ list,
    // and the rest behind "⋮". No Back, no Home (Jim, 2026-11-06: "we
    // don't need those navigation buttons within the cabinet"): Back is
    // Android's and always there; home is one Back per level away, or the
    // Home key as the home screen.
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(
            text = chain.joinToString("  ›  ") { it.name },
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            // The full name, wrapped (Jim, 2026-10-25: a long cabinet
            // name "literally never shows the full name anywhere").
            maxLines = 3,
            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        androidx.compose.runtime.CompositionLocalProvider(
            androidx.compose.material3.LocalMinimumInteractiveComponentSize provides 34.dp,
        ) {
          // The header's own group modifier, to the dp: the same 8 dp nudge
          // so the last glyph lands on the content edge under the gear, and
          // the same pill over a picture.
          Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.offset(x = 8.dp).let {
                if (onBackdrop) it.clip(CircleShape).background(MaterialTheme.colorScheme.surface.copy(alpha = 0.78f)).padding(horizontal = 2.dp)
                else it
            },
          ) {
            val tint = MaterialTheme.colorScheme.onSurfaceVariant
            // Search within this drawer and everything under it.
            IconButton(onClick = onSearch, modifier = Modifier.size(34.dp)) {
                Icon(Icons.Outlined.Search, contentDescription = "Search this cabinet", tint = tint)
            }
            // Spatial ⇄ classic: the same surface, as a grid or as a list.
            com.eumeter.ui.note.LabelTooltip(if (listView) "View as a grid" else "View as a list") {
                IconButton(onClick = onToggleView, modifier = Modifier.size(34.dp)) {
                    Icon(
                        if (listView) Icons.Outlined.GridView else Icons.AutoMirrored.Outlined.ViewList,
                        contentDescription = if (listView) "View as a grid" else "View as a list",
                        tint = tint,
                    )
                }
            }
            // The rest, behind one "⋮" (sleek until asked). Always there, so
            // the row's end never jumps between grid and list; Tidy is
            // ghosted in the list, where there is no grid to tidy.
            if (onTidy != null) {
                var more by remember { mutableStateOf(false) }
                Box {
                    IconButton(onClick = { more = true }, modifier = Modifier.size(34.dp)) {
                        Icon(Icons.Outlined.MoreVert, contentDescription = "More", tint = tint)
                    }
                    DropdownMenu(expanded = more, onDismissRequest = { more = false }) {
                        DropdownMenuItem(
                            text = { EuLabel("Tidy up \u2014 cabinets first, no gaps") },
                            enabled = !listView,
                            onClick = { more = false; onTidy() },
                        )
                        if (onFolder != null) DropdownMenuItem(
                            text = { EuLabel(if (hasFolder) "Change the folder shown here\u2026" else "Show a folder\u2019s files here\u2026") },
                            onClick = { more = false; onFolder() },
                        )
                    }
                }
            }
          }
        }
    }
}

@Composable
private fun DrawerNameDialog(
    title    : String,
    initial  : String,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var name by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = name, onValueChange = { name = it },
                label = { Text("Name") }, singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(name) }, enabled = name.isNotBlank()) { EuLabel("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { EuLabel("Cancel") } },
    )
}

/** The gear on a drawer door: rename, remove the door, or delete the drawer. */
@Composable
private fun DrawerSettingsDialog(
    drawer      : com.eumeter.app.data.local.entity.DrawerEntity?,
    onRename    : (String) -> Unit,
    onDelete    : () -> Unit,
    onRemoveDoor: () -> Unit,
    onDismiss   : () -> Unit,
    /** The record's (or a room's) default cabinet: every note is filed
     *  somewhere, and this is the somewhere — so it cannot be deleted, only
     *  its door taken off. */
    isDefault   : Boolean = false,
    /** How many drawers sit inside, for the warning to be honest. */
    drawersInside: Int = 0,
) {
    var name by remember(drawer?.uid) { mutableStateOf(drawer?.name ?: "") }
    var confirmDelete by remember { mutableStateOf(false) }
    val kind = "cabinet"
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (drawer == null) "Cabinet door" else "This $kind") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (drawer == null) {
                    Text("This $kind door leads to a $kind that is no longer in the cabinet.")
                } else {
                    OutlinedTextField(
                        value = name, onValueChange = { name = it },
                        label = { Text("Name") }, singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    if (isDefault) {
                        Text(
                            "This is where a new note waits until you put it in a cabinet. " +
                                "It can't be deleted — but its $kind door " +
                                "can come off this screen, and go back on from Add.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (confirmDelete) {
                        Text(
                            "DELETE THIS ${kind.uppercase()} — not just its $kind door. " +
                                (if (drawersInside > 0) "The $drawersInside cabinet${if (drawersInside == 1) "" else "s"} inside it go too. " else "") +
                                "Everything housed in it is archived (its history is kept) " +
                                "and can be brought back one at a time from Manage. " +
                                "This reaches your other devices.",
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
                TextButton(onClick = onRemoveDoor) { EuLabel("Remove this $kind door only") }
            }
        },
        confirmButton = {
            if (drawer == null) TextButton(onClick = onRemoveDoor) { EuLabel("Remove $kind door") }
            else if (confirmDelete) TextButton(onClick = onDelete) { EuLabel("Delete $kind and its contents", color = MaterialTheme.colorScheme.error) }
            else TextButton(onClick = { onRename(name) }, enabled = name.isNotBlank()) { EuLabel("Save") }
        },
        dismissButton = {
            Row {
                if (drawer != null && !confirmDelete && !isDefault) {
                    TextButton(onClick = { confirmDelete = true }) {
                        Text("Delete…", color = MaterialTheme.colorScheme.error, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                    }
                }
                TextButton(onClick = onDismiss) { EuLabel("Cancel") }
            }
        },
    )
}

/** Pick a cabinet or drawer that already exists and put a door to it here. */
/** The room behind a panel: its own door config, or a nested door child's. */
private fun doorRoomIdIn(pwm: com.eumeter.app.domain.model.PanelWithMetrics): Long? {
    com.eumeter.ui.model.ConfigCache.parse(pwm.panel.displayConfig)
        .optLong("roomDoorFor", -1L).takeIf { it > 0 }?.let { return it }
    pwm.childPanels.forEach { c -> doorRoomIdIn(c)?.let { return it } }
    return null
}

// THE PLACEMENT RULES LIVE IN :ui-core (GridEdit) — one implementation,
// shared with the desktop's edit mode, so a drop resolves identically on
// every device. These wrappers only translate the app's PanelWithMetrics
// into GridEdit's plain boxes.
private typealias PanelGhostState = com.eumeter.ui.grid.GridEdit.GhostState

private fun List<com.eumeter.app.domain.model.PanelWithMetrics>.toGridBoxes():
    List<com.eumeter.ui.grid.GridEdit.Box> = map { pwm ->
    val cfg = runCatching { org.json.JSONObject(pwm.panel.displayConfig) }
        .getOrDefault(org.json.JSONObject())
    com.eumeter.ui.grid.GridEdit.Box(
        id = pwm.panel.id,
        col = pwm.panel.gridCol,
        row = pwm.panel.gridRow,
        colSpan = pwm.panel.gridColSpan,
        rowSpan = pwm.panel.gridRowSpan,
        isSpacer = pwm.metrics.isEmpty() && cfg.optBoolean("spacer", false),
        isDoor = pwm.metrics.isEmpty() &&
            (cfg.optLong("roomDoorFor", -1L) > 0 || cfg.optString("drawerDoorFor", "").isNotBlank()),
        doorInside = hasDoorInside(pwm),
    )
}

/** Does this panel hold a nested door child (at any depth)? */
private fun hasDoorInside(pwm: com.eumeter.app.domain.model.PanelWithMetrics): Boolean =
    pwm.childPanels.any { c ->
        (c.metrics.isEmpty() && runCatching {
            org.json.JSONObject(c.panel.displayConfig)
                .let { it.optLong("roomDoorFor", -1L) > 0 || it.optString("drawerDoorFor", "").isNotBlank() }
        }.getOrDefault(false)) || hasDoorInside(c)
    }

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
): PanelGhostState = com.eumeter.ui.grid.GridEdit.ghostStateFor(
    movingId, col, row, colSpan, rowSpan, panels.toGridBoxes(),
    fingerX, fingerY, colStride, rowStride, cellWidthPx, cellHeightPx, gapPx,
)

/** The panel a COMPOUND / ROOM_DROP drop means: the one under the dragged tile's centre. */
private fun panelDropTargetFor(
    movingId : Long,
    col      : Int, row     : Int,
    colSpan  : Int, rowSpan : Int,
    panels   : List<com.eumeter.app.domain.model.PanelWithMetrics>,
    fingerX  : Float = -1f, fingerY : Float = -1f,
    colStride: Float = 0f, rowStride: Float = 0f,
    cellWidthPx: Float = 0f, cellHeightPx: Float = 0f, gapPx: Float = 0f,
): Long? = com.eumeter.ui.grid.GridEdit.dropTargetFor(
    movingId, col, row, colSpan, rowSpan, panels.toGridBoxes(),
    fingerX, fingerY, colStride, rowStride, cellWidthPx, cellHeightPx, gapPx,
)

/**
 * The live bump preview's question: which panels a drop at (col,row) would
 * bump aside, and the cells they would land in. It is the release's own
 * call — the GridEdit.displacementsFor that
 * HomeViewModel.movePanelWithDisplacement makes — over the same panels:
 * [panels] is one surface's one page of top-level panels, the very set the
 * view model filters the database down to. So what slides aside during the
 * drag is what the drop does. EVERY covered panel moves (Jim, 2026-10-29:
 * "only one thing will move displace but if it's over other they won't
 * each displace").
 */
private fun panelBumpFor(
    movingId : Long,
    col      : Int, row     : Int,
    colSpan  : Int, rowSpan : Int,
    panels   : List<com.eumeter.app.domain.model.PanelWithMetrics>,
): List<com.eumeter.ui.grid.GridBump> = com.eumeter.ui.grid.GridEdit.displacementsFor(
    movingId, col, row, colSpan, rowSpan, panels.toGridBoxes(),
).map { (id, c, r) -> com.eumeter.ui.grid.GridBump(id, c, r) }

private fun panelResizePushFor(
    resizePanelId : Long,
    pcol          : Int, prow  : Int,
    finCs         : Int, finRs : Int,
    panels        : List<com.eumeter.app.domain.model.PanelWithMetrics>,
): List<Triple<Long, Int, Int>> = com.eumeter.ui.grid.GridEdit.resizePushesFor(
    resizePanelId, pcol, prow, finCs, finRs, panels.toGridBoxes(),
)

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
    /** Into the drawer itself, in its edit mode (the full grid, sizes, A–Z). */
    onEnter          : () -> Unit = {},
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
            }.getOrDefault("").ifBlank {
                com.eumeter.ui.util.groupLabel(c.metrics.map { it.toPanelMetric() }) ?: if (runCatching {
                        org.json.JSONObject(c.panel.displayConfig)
                            .optLong("roomDoorFor", -1L) > 0
                    }.getOrDefault(false)
                ) "Room" else "Tile"
            }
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
                        text  = panelName.ifBlank { "Nested tile" },
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Text(
                    text     = "Tile contents",
                    style    = MaterialTheme.typography.labelMedium,
                    color    = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f).padding(bottom = 2.dp),
                )
                FilledTonalButton(
                    onClick = onEnter,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                    modifier = Modifier.height(32.dp),
                ) {
                    Icon(Icons.AutoMirrored.Outlined.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Open drawer", maxLines = 1, style = MaterialTheme.typography.labelMedium)
                }
            }
            Text(
                text  = "Drag to reorder  ·  drag sideways or tap ↗ to detach",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f),
                modifier = Modifier.padding(bottom = 8.dp),
            )
            Column(
                Modifier.then(
                    if (order.size > 8) {
                        Modifier
                            .heightIn(max = 420.dp)
                            .verticalScroll(rememberScrollState())
                    } else Modifier,
                ),
            ) {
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
                            contentDescription = if (entry.isChild) "Tile settings" else "Edit metric",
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
                                imageVector        = Icons.AutoMirrored.Outlined.OpenInNew,
                                contentDescription = "Detach to own tile",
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
            }
            HorizontalDivider(modifier = Modifier.padding(top = 8.dp, bottom = 4.dp))
            Row(
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment     = Alignment.CenterVertically,
                modifier              = Modifier.fillMaxWidth(),
            ) {
                TextButton(onClick = onAddMetric) { EuLabel("+ Add metric") }
                TextButton(onClick = onClose) { EuLabel("Close") }
            }
        }
    }
}

// ── Rooms ─────────────────────────────────────────────────────────────────────

/**
 * Room mode chrome: a room is a sub-app, and this header makes that
 * unmistakable — a full-bleed banner in the room's colour that owns the very
 * top of the screen. Back arrow leaves the room (session untouched); the gear
 * is the ROOM's settings. Sessions are explicit: nothing records until Start.
 */
@Composable
private fun RoomModeHeader(
    room     : RoomEntity,
    session  : RoomSessionEntity?,
    onExit   : () -> Unit,
    onGear   : () -> Unit,
    onStart  : () -> Unit,
    onPause  : () -> Unit,
    onResume : () -> Unit,
    onEnd    : () -> Unit,
    onDiscard: () -> Unit,
    /** Open this room's Unsorted cabinet; null when the room has none. */
    onUnsorted: (() -> Unit)? = null,
    /** Open the "No panel here" list; null when nothing here is without a panel. */
    onNoPanel: (() -> Unit)? = null,
    /** Open the "Removed panels" shelf; null while it is empty. */
    onRemovedPanels: (() -> Unit)? = null,
) {
    val accent = parseColorOrNull(HomeViewModel.roomBannerColor(room))
        ?: MaterialTheme.colorScheme.primary
    // No sessions = no session row, no "no session running" — nothing
    // session-shaped at all (the desktop's rule, ported). A session still
    // running from before the switch was turned off keeps its controls
    // until it ends.
    val usesSessions = remember(room.config) { HomeViewModel.roomUsesSessions(room) }
    val paused = session?.pauseStartedAt != null
    var confirmDiscard by remember(session?.id) { mutableStateOf(false) }

    var nowMs by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(session?.id, paused) {
        if (session == null) return@LaunchedEffect
        while (true) { nowMs = System.currentTimeMillis(); delay(1_000L) }
    }
    val elapsedMs = session?.let { sess ->
        val pausedTotal = sess.pausedAccumMs + (sess.pauseStartedAt?.let { nowMs - it } ?: 0L)
        (nowMs - sess.startedAt - pausedTotal).coerceAtLeast(0L)
    } ?: 0L
    val h = elapsedMs / 3_600_000
    val mm = (elapsedMs / 60_000) % 60
    val sec = (elapsedMs / 1_000) % 60
    val clock = if (h > 0) "%d:%02d:%02d".format(h, mm, sec) else "%02d:%02d".format(mm, sec)

    Column(
        Modifier
            .fillMaxWidth()
            .background(accent.copy(alpha = 0.28f))
            .statusBarsPadding()
            // Breathing room: the banner owns the top edge but its content
            // shouldn't press against the status bar.
            .padding(horizontal = 8.dp)
            .padding(top = 10.dp, bottom = 14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onExit) {
                Icon(
                    Icons.AutoMirrored.Outlined.ArrowBack,
                    contentDescription = "Leave room (session keeps its state)",
                    tint = MaterialTheme.colorScheme.onSurface,
                )
            }
            Column(Modifier.weight(1f)) {
                Text(
                    text     = room.name,
                    style    = MaterialTheme.typography.titleLarge,
                    color    = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text  = when {
                        session == null && !usesSessions -> "room"
                        session == null -> "room · no session running"
                        paused          -> "session paused · $clock"
                        else            -> "session active · $clock"
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            // SYNC THIS ROOM — the same circular arrows the home header has,
            // in the same place, but for this room only: eusync carries the
            // room ahead of anything else it has queued, and leaves the
            // personal record alone. Shown only when eusync carries the room.
            val syncContext = androidx.compose.ui.platform.LocalContext.current
            val carried = remember(room.name) {
                com.eumeter.app.ui.EusyncRooms.carryOf(syncContext, room.name) != null
            }
            if (carried) {
                var pressedAt by remember { mutableStateOf(0L) }
                val carryStatus by androidx.compose.runtime.produceState(0L to false) {
                    while (true) {
                        val p = syncContext.getSharedPreferences(
                            "eusync_status", android.content.Context.MODE_PRIVATE,
                        )
                        value = p.getLong("at", 0L) to p.getBoolean("running", false)
                        kotlinx.coroutines.delay(1_000)
                    }
                }
                val (carryAt, carryRunning) = carryStatus
                val nowT = System.currentTimeMillis()
                val spinning = (carryRunning && nowT - carryAt < 10_000) ||
                    (nowT - pressedAt < 12_000 && carryAt < pressedAt)
                val spin = rememberInfiniteTransition(label = "room-sync-spin")
                val angle by spin.animateFloat(
                    initialValue  = 0f,
                    targetValue   = 360f,
                    animationSpec = infiniteRepeatable(animation = tween(1100, easing = LinearEasing)),
                    label = "room-sync-angle",
                )
                IconButton(onClick = {
                    pressedAt = System.currentTimeMillis()
                    runCatching {
                        syncContext.sendBroadcast(
                            android.content.Intent("com.eumeter.eusync.action.SYNC_NOW")
                                .setPackage("com.eumeter.eusync")
                                .addFlags(android.content.Intent.FLAG_INCLUDE_STOPPED_PACKAGES)
                                .putExtra("room_name", room.name)
                                .putExtra("quick", true),
                        )
                    }
                }) {
                    Icon(
                        imageVector        = Icons.Outlined.Sync,
                        contentDescription = "Sync this room",
                        tint               = MaterialTheme.colorScheme.onSurface,
                        modifier           = if (spinning) Modifier.rotate(angle) else Modifier,
                    )
                }
            }
            // THE BELL (2026-11-18): what eumessages is holding for this session, on a tap — never pushed
            com.eumeter.app.family.TrayBell(tint = MaterialTheme.colorScheme.onSurface)
            IconButton(onClick = onGear) {
                Icon(
                    Icons.Outlined.Settings,
                    contentDescription = "Room settings",
                    tint = MaterialTheme.colorScheme.onSurface,
                )
            }
            if (onUnsorted != null || onNoPanel != null || onRemovedPanels != null) {
                var more by remember { mutableStateOf(false) }
                Box {
                    IconButton(onClick = { more = true }) {
                        Icon(Icons.Outlined.MoreVert, contentDescription = "More", tint = MaterialTheme.colorScheme.onSurface)
                    }
                    DropdownMenu(expanded = more, onDismissRequest = { more = false }) {
                        if (onUnsorted != null) DropdownMenuItem(text = { EuLabel("Unsorted notes") }, onClick = { more = false; onUnsorted() })
                        if (onNoPanel != null) DropdownMenuItem(text = { EuLabel("No tile here") }, onClick = { more = false; onNoPanel() })
                        if (onRemovedPanels != null) DropdownMenuItem(text = { EuLabel("Removed tiles") }, onClick = { more = false; onRemovedPanels() })
                    }
                }
            }
        }
        if (usesSessions || session != null) Row(
            verticalAlignment     = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            modifier              = Modifier.fillMaxWidth().padding(start = 8.dp),
        ) {
            if (session == null) {
                FilledTonalButton(onClick = onStart) { Text("Start session", maxLines = 1) }
                Spacer(Modifier.width(10.dp))
                Text(
                    text  = "Nothing records until you start.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                TextButton(onClick = if (paused) onResume else onPause) {
                    Text(if (paused) "Resume" else "Pause", maxLines = 1)
                }
                // The banner's main act is tonal (FAMILY_UI §10: one sitting,
                // put right by deleting it); pausing is the lesser act beside it
                // and Discard the destructive word that opens the hold.
                FilledTonalButton(onClick = onEnd) { Text("Save & end", maxLines = 1) }
                TextButton(onClick = { confirmDiscard = true }) {
                    Text("Discard", color = MaterialTheme.colorScheme.error, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        // Throwing a sitting away is a HOLD in its own dialog, never a second
        // tap beside the first (Jim, 2026-11-17: "extra super sure").
        if (confirmDiscard && session != null) {
            com.eumeter.ui.util.HoldToDiscardDialog(
                title     = "Throw this session away?",
                lost      = "This session has run for " +
                    com.eumeter.ui.util.HoldToDiscard.length(elapsedMs) +
                    ". Discarding ends it and throws the whole sitting away: it is not a data " +
                    "point and never shows in the log, the files or the counts. " +
                    "There is no undo.",
                keepLabel = "Keep session",
                onKeep    = { confirmDiscard = false },
                onDiscard = { confirmDiscard = false; onDiscard() },
            )
        }
    }
}

/**
 * The room's START SURVEY, asked inline when a session begins — preliminary
 * data about the new sitting (condition, subject, context…). Each question's
 * own type decides its input: Likert and multiple choice are forced choices,
 * free response is text, numeric is a number. Answers save as a REAL survey
 * response so they analyze with every other sitting of that survey.
 */
@Composable
private fun RoomStartSurveySheet(
    room     : RoomEntity,
    survey   : com.eumeter.ui.survey.Survey,
    onConfirm: (List<com.eumeter.ui.survey.SurveyAnswer>) -> Unit,
    onDismiss: () -> Unit,
) {
    val numeric = remember(survey.id) { mutableStateMapOf<Long, Double>() }
    val texts   = remember(survey.id) { mutableStateMapOf<Long, String>() }
    val requiredMet = survey.questions.filter { it.isRequired }.all { q ->
        numeric.containsKey(q.id) || !texts[q.id].isNullOrBlank()
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title            = { Text("${room.name} — ${survey.title}") },
        text             = {
            Column(
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier            = Modifier.verticalScroll(rememberScrollState()),
            ) {
                survey.questions.forEach { q ->
                    Column {
                        Text(
                            text  = q.prompt + if (q.isRequired) " *" else "",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(4.dp))
                        when (q.type) {
                            com.eumeter.ui.survey.SurveyQuestion.Type.LIKERT -> {
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                                ) {
                                    (q.scaleMin..q.scaleMax).forEach { v ->
                                        FilterChip(
                                            selected = numeric[q.id] == v.toDouble(),
                                            onClick  = { numeric[q.id] = v.toDouble() },
                                            label    = { EuLabel(v.toString()) },
                                        )
                                    }
                                }
                                numeric[q.id]?.let { sel ->
                                    q.pointLabels.getOrNull(sel.toInt() - q.scaleMin)?.let {
                                        Text(it, style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                }
                            }
                            com.eumeter.ui.survey.SurveyQuestion.Type.MULTIPLE_CHOICE -> {
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                                ) {
                                    q.options.forEach { opt ->
                                        val selected = texts[q.id]?.split("|")?.contains(opt) == true
                                        FilterChip(
                                            selected = selected,
                                            onClick  = {
                                                texts[q.id] = if (q.allowMultiple) {
                                                    val cur = texts[q.id]?.split("|")?.filter { it.isNotBlank() }.orEmpty()
                                                    (if (selected) cur - opt else cur + opt).joinToString("|")
                                                } else opt
                                            },
                                            label    = { EuLabel(opt) },
                                        )
                                    }
                                }
                            }
                            com.eumeter.ui.survey.SurveyQuestion.Type.NUMERIC -> {
                                OutlinedTextField(
                                    value         = texts[q.id] ?: "",
                                    onValueChange = { t ->
                                        texts[q.id] = t
                                        t.toDoubleOrNull()?.let { numeric[q.id] = it } ?: numeric.remove(q.id)
                                    },
                                    singleLine = true,
                                    modifier   = Modifier.fillMaxWidth(),
                                )
                            }
                            else -> { // FREE_RESPONSE, DATE, TIME — free text
                                OutlinedTextField(
                                    value         = texts[q.id] ?: "",
                                    onValueChange = { texts[q.id] = it },
                                    minLines      = 1,
                                    maxLines      = 4,
                                    modifier      = Modifier.fillMaxWidth(),
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            FilledTonalButton(
                enabled = requiredMet,
                onClick = {
                    val answers = survey.questions.mapNotNull { q ->
                        val num = if (q.type == com.eumeter.ui.survey.SurveyQuestion.Type.LIKERT ||
                                      q.type == com.eumeter.ui.survey.SurveyQuestion.Type.NUMERIC)
                            numeric[q.id] else null
                        val txt = if (num == null) texts[q.id]?.takeIf { it.isNotBlank() } else null
                        if (num == null && txt == null) null
                        else com.eumeter.ui.survey.SurveyAnswer(
                            questionId = q.id, valueNumeric = num, valueText = txt,
                        )
                    }
                    onConfirm(answers)
                },
            ) { EuLabel("Start session") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { EuLabel("Cancel") } },
    )
}

/**
 * LEGACY start prompts ("label: a|b|c" lines) — superseded by start surveys;
 * kept so rooms configured before the change keep working.
 */
@Composable
private fun RoomParamsDialog(
    room     : RoomEntity,
    onConfirm: (paramsJson: String) -> Unit,
    onDismiss: () -> Unit,
) {
    val prompts = remember(room.config) { HomeViewModel.roomPrompts(room) }
    val answers = remember(room.config) { mutableStateMapOf<String, String>() }
    AlertDialog(
        onDismissRequest = onDismiss,
        title            = { Text("${room.name} — new session") },
        text             = {
            // MUST SCROLL — same defect, same fix, as the room-settings
            // dialog below: one block per prompt, unbounded, and everything
            // past the dialog's cap was unreachable while the confirm
            // button stayed live. Starting a session could silently skip
            // the prompts the user never saw.
            Column(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.verticalScroll(rememberScrollState()),
            ) {
                prompts.forEach { prompt ->
                    val label   = prompt.substringBefore(":").trim()
                    val options = prompt.substringAfter(":", "").split("|")
                        .map { it.trim() }.filter { it.isNotEmpty() }
                    if (options.size >= 2) {
                        Column {
                            Text(label, style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                options.forEach { opt ->
                                    FilterChip(
                                        selected = answers[prompt] == opt,
                                        onClick  = { answers[prompt] = opt },
                                        label    = { EuLabel(opt) },
                                    )
                                }
                            }
                        }
                    } else {
                        OutlinedTextField(
                            value         = answers[prompt] ?: "",
                            onValueChange = { answers[prompt] = it },
                            label         = { Text(prompt) },
                            singleLine    = true,
                            modifier      = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }
        },
        confirmButton = {
            FilledTonalButton(onClick = {
                val json = org.json.JSONObject()
                prompts.forEach { p -> answers[p]?.takeIf { it.isNotBlank() }?.let { json.put(p, it) } }
                onConfirm(json.toString())
            }) { EuLabel("Start session") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { EuLabel("Cancel") } },
    )
}

/** Room settings via the door panel's gear: name, banner colour, start prompts. */
@Composable
private fun RoomSettingsDialog(
    room            : RoomEntity,
    onSave          : (RoomEntity) -> Unit,
    onDismiss       : () -> Unit,
    onCreateSurvey  : (() -> Unit)? = null,
    onEditSurvey    : ((Long) -> Unit)? = null,
    onRepaint       : ((String) -> Unit)? = null,
    buildShareText  : ((String) -> Unit) -> Unit = { it("") },
    availableTags   : List<String> = emptyList(),
    availableSurveys: List<com.eumeter.ui.survey.Survey> = emptyList(),
    onArchive       : (() -> Unit)? = null,
    onDelete        : (() -> Unit)? = null,
    onCreateTag     : (String) -> Unit = {},
    /** Other participants' arrangements of THIS room, newest first. Many
     *  people can share a room, so there is no single layout to adopt —
     *  each is named and chosen explicitly, or ignored entirely. */
    layoutOffers    : List<com.eumeter.app.domain.usecase.RoomLayoutUseCase.Offer> = emptyList(),
    onLoadLayouts   : (() -> Unit)? = null,
    onAdoptLayout   : ((com.eumeter.app.domain.usecase.RoomLayoutUseCase.Offer) -> Unit)? = null,
    /** True for shared/joined rooms: the personal-record opt-in is never
     *  offered there — a shared room cannot sit in your personal record. */
    isShared        : Boolean = false,
    /** The room's background picture: whether it has one, and choose/remove. */
    roomBackground  : kotlinx.coroutines.flow.Flow<Boolean>? = null,
    onSetBackground : ((android.net.Uri?) -> Unit)? = null,
) {
    val clipboard = androidx.compose.ui.platform.LocalClipboardManager.current
    var showDeleteConfirm by remember(room.id) { mutableStateOf(false) }
    var name by remember(room.id) { mutableStateOf(room.name) }
    var colorHex by remember(room.id) { mutableStateOf(HomeViewModel.roomBannerColor(room) ?: "") }
    // (colour edited below with the app's ONE standard picker — the banner is
    // simply the room's colour, not a separate decision)
    var roomTags by remember(room.id) { mutableStateOf(HomeViewModel.roomTags(room)) }
    var captureScopes by remember(room.id) {
        mutableStateOf(
            com.eumeter.app.ui.components.CAPTURE_KINDS.associate { (kind, _) ->
                kind to com.eumeter.app.domain.roomCaptureScope(room.config, kind)
            },
        )
    }
    // Appearance follows across devices unless this room says otherwise (absent = on).
    var followLayout by remember(room.id) {
        mutableStateOf(runCatching { org.json.JSONObject(room.config).optBoolean("followLayout", true) }.getOrDefault(true))
    }
    var requireSession by remember(room.id) {
        mutableStateOf(
            runCatching { org.json.JSONObject(room.config).optBoolean("requireSession", true) }
                .getOrDefault(true),
        )
    }
    var startSurveyId by remember(room.id) {
        mutableStateOf(
            runCatching {
                org.json.JSONObject(room.config).optLong("startSurveyId", -1L).takeIf { it > 0 }
            }.getOrNull()
        )
    }
    var sessionCleanSlate by remember(room.id) {
        mutableStateOf(
            runCatching { org.json.JSONObject(room.config).optBoolean("sessionCleanSlate", true) }
                .getOrDefault(true),
        )
    }
    var storeInPersonal by remember(room.id) {
        mutableStateOf(
            runCatching { org.json.JSONObject(room.config).optBoolean("personalRecord", false) }
                .getOrDefault(false),
        )
    }
    // HOUSE RULES (docs/INTEGRATION.md §3.5): what the family's apps do while you're here.
    var houseRules by remember(room.id) { mutableStateOf(com.eumeter.common.HouseRules.of(room.config)) }
    // One builder for the saved room so EVERY path out of this dialog (Save,
    // "+ New survey", "Edit survey") carries the draft — navigating away must
    // never silently discard what was being built.
    fun builtRoom(): RoomEntity {
        val cfg = runCatching { org.json.JSONObject(room.config) }.getOrDefault(org.json.JSONObject())
        if (colorHex.isBlank()) cfg.remove("bannerColorHex") else cfg.put("bannerColorHex", colorHex.trim())
        startSurveyId?.let { cfg.put("startSurveyId", it) } ?: cfg.remove("startSurveyId")
        roomTags?.takeIf { it.isNotBlank() }?.let { cfg.put("tags", it) } ?: cfg.remove("tags")
        // Always explicit: absent still means required (rooms made before
        // the default flipped), so a saved "on" must be written as such.
        cfg.put("requireSession", requireSession)
        if (followLayout) cfg.remove("followLayout") else cfg.put("followLayout", false)
        cfg.remove("roomCaptures")   // legacy single switch — superseded per kind
        if (captureScopes.values.all { it == "general" }) cfg.remove("captureScope")
        else cfg.put("captureScope", org.json.JSONObject().apply {
            captureScopes.forEach { (k, v) -> if (v != "general") put(k, v) }
        })
        if (sessionCleanSlate) cfg.remove("sessionCleanSlate") else cfg.put("sessionCleanSlate", false)
        // Personal-record opt-in (unshared rooms only): a shared room can
        // never sit in the personal record, so shared always clears it.
        if (storeInPersonal && !isShared) cfg.put("personalRecord", true)
        else cfg.remove("personalRecord")
        return room.copy(name = name.trim().ifBlank { room.name },
            config = com.eumeter.common.HouseRules.into(cfg.toString(), houseRules))
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title            = { Text("Room settings") },
        text             = {
            // THIS COLUMN MUST SCROLL. It holds the name, the colour, tags,
            // the start survey, sharing, capture scope, the session rules and
            // archive/delete — far taller than a dialog on a phone. Without a
            // scroll it is not merely awkward, it is CLIPPED: everything from
            // roughly the survey block downwards simply could not be reached,
            // which is how the per-kind capture-scope choice (super-room / in
            // room / both) came to look like it had been removed from the app.
            // It was there the whole time, below the fold, with no way to get
            // to it.
            Column(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.verticalScroll(rememberScrollState()),
            ) {
                OutlinedTextField(
                    value         = name,
                    onValueChange = { name = it },
                    label         = { Text("Name") },
                    singleLine    = true,
                    modifier      = Modifier.fillMaxWidth(),
                )
                Text(
                    text  = "Room colour",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                com.eumeter.app.ui.screens.manage.ColourPickerRow(
                    selectedHex = colorHex.ifBlank { null },
                    onSelectHex = { hex -> colorHex = hex ?: "" },
                )
                // THE ROOM'S BACKGROUND PICTURE (Jim, 2026-11-06): its own,
                // synced with the room's folder; its cabinets show it too.
                if (onSetBackground != null) {
                    val hasPicture by (roomBackground ?: kotlinx.coroutines.flow.flowOf(false)).collectAsStateWithLifecycle(false)
                    val pickPicture = androidx.activity.compose.rememberLauncherForActivityResult(
                        androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia(),
                    ) { uri -> if (uri != null) onSetBackground(uri) }
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.weight(1f)) {
                            Text("Background image", style = MaterialTheme.typography.bodyMedium)
                            Text(
                                if (hasPicture) "Behind this room and its cabinets, on every device." else "None \u2014 the room's colour.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        if (hasPicture) TextButton(onClick = { onSetBackground(null) }) { EuLabel("Remove") }
                        TextButton(onClick = {
                            pickPicture.launch(
                                androidx.activity.result.PickVisualMediaRequest(
                                    androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia.ImageOnly,
                                ),
                            )
                        }) { EuLabel(if (hasPicture) "Change\u2026" else "Choose\u2026") }
                    }
                }
                // HOW THIS ROOM IS ARRANGED. With the room's follow switch
                // ON (the default, below) nothing is asked of anyone: the
                // newest arrangement from ANY participant is carried to
                // every device automatically, in both directions
                // (RoomLayoutUseCase.followNewest) — so this section only
                // SAYS so, and names the newest one when it is known. OFF,
                // arrangements are personal copies: a shared room can have
                // MANY people in it, so there is no "the" layout — each is
                // named by whoever made it and taken only on request, a
                // one-time copy after which they drift apart freely.
                // Strings identical to the desktop's RoomSettingsDialog.
                if (isShared && onAdoptLayout != null) {
                    LaunchedEffect(room.id) { onLoadLayouts?.invoke() }
                    Text(
                        text  = "How this room is arranged",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (followLayout) {
                        val newest = layoutOffers.firstOrNull()
                        Text(
                            text  = "This room's arrangement and colours follow the newest " +
                                "change from anyone in it." +
                                (newest?.let { o ->
                                    "\nNewest arrangement: ${o.by ?: "another participant"} · " +
                                        java.text.SimpleDateFormat("MMM d, HH:mm", java.util.Locale.getDefault())
                                            .format(java.util.Date(o.updatedAt))
                                } ?: ""),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else if (layoutOffers.isEmpty()) {
                        Text(
                            text  = "Only your own arrangement so far. When another " +
                                "participant syncs theirs, you can take a copy " +
                                "of it from here.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else {
                        Text(
                            text  = "Take a copy of another participant's arrangement of this " +
                                "room. Yours is replaced; nothing recorded changes, and " +
                                "arrangements drift apart from then on.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        layoutOffers.forEach { offer ->
                            var confirm by remember(offer.writerId) { mutableStateOf(false) }
                            TextButton(onClick = {
                                if (confirm) {
                                    onAdoptLayout(offer)
                                    confirm = false
                                } else confirm = true
                            }) {
                                Text(
                                    if (confirm) {
                                        "Tap again — replaces your arrangement of this room"
                                    } else if (offer.isOwnDevice) {
                                        (offer.by?.let { "Match your $it" } ?: "Match the newest arrangement") +
                                            " (${offer.panelCount} tiles)"
                                    } else {
                                        "Use ${offer.by ?: "another participant"}'s arrangement " +
                                            "(${offer.panelCount} tiles)"
                                    },
                                    style = MaterialTheme.typography.labelMedium,
                                    maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
                // Lowkey bulk action: recolour the room's existing metrics to
                // match. Overwrites their custom colours, so confirm first.
                if (onRepaint != null && colorHex.isNotBlank()) {
                    var confirmRepaint by remember(room.id) { mutableStateOf(false) }
                    // The first tap ARMS; the second does it. The armed state
                    // must be seen, not read (Jim): the quiet text button
                    // becomes a filled one in the room's own colour, and
                    // disarms by itself if the second tap never comes.
                    LaunchedEffect(confirmRepaint) {
                        if (confirmRepaint) { kotlinx.coroutines.delay(5_000); confirmRepaint = false }
                    }
                    val armedColour = com.eumeter.ui.util.parseColorOrDefault(colorHex, MaterialTheme.colorScheme.primary)
                    if (confirmRepaint) {
                        androidx.compose.material3.Button(
                            onClick = { onRepaint(colorHex); confirmRepaint = false },
                            colors = androidx.compose.material3.ButtonDefaults.buttonColors(
                                containerColor = armedColour,
                                contentColor = com.eumeter.ui.util.contrastingContentColor(armedColour),
                            ),
                        ) {
                            Icon(Icons.Outlined.FormatPaint, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Repaint now — every metric in this room", style = MaterialTheme.typography.labelMedium, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                        }
                    } else {
                        TextButton(onClick = { confirmRepaint = true }) {
                            Text("Repaint room contents to match", style = MaterialTheme.typography.labelMedium, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
                // KEEP IN STEP ACROSS DEVICES — on by default (Jim): this
                // room looks the same on every one of your devices, whichever
                // made the change. Off, each device keeps its own arrangement.
                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Keep this room's appearance in step across devices and people",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface)
                        Text(
                            text  = if (followLayout)
                                        "Layout and colours follow the newest change from anyone in this room, on any device — the room looks the same wherever the change came from."
                                    else
                                        "Each device keeps its own arrangement of this room; take a copy by hand from “How this room is arranged” above.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                        )
                    }
                    com.eumeter.look.EuSwitch(
                        checked         = followLayout,
                        onCheckedChange = { followLayout = it },
                    )
                }
                Spacer(Modifier.height(8.dp))
                val shareContext = androidx.compose.ui.platform.LocalContext.current
                com.eumeter.app.ui.components.CaptureScopeSelector(
                    scopes   = captureScopes,
                    onChange = { kind, scope -> captureScopes = captureScopes + (kind to scope) },
                )
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier          = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("Use sessions in this room",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface)
                        Text(
                            text  = if (requireSession)
                                        "The room has sessions: a Start button in its banner, recording only while one runs, entries linked to it — sessions export as units."
                                    else
                                        "No sessions at all — the room is a space you record into freely, with nothing to start or end. A session running now ends when you save.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                        )
                    }
                    com.eumeter.look.EuSwitch(
                        checked         = requireSession,
                        onCheckedChange = { checked -> requireSession = checked },
                    )
                }
                // WHAT THE ROW ACTUALLY HOLDS, and who wrote it last. The
                // switch shows the draft; this shows the record — so a
                // banner that disagrees with the switch can be read
                // against the row instead of argued about (2026-09-15).
                Text(
                    text = run {
                        val stored = runCatching {
                            org.json.JSONObject(room.config).let { c ->
                                if (c.has("requireSession")) "sessions ${if (c.optBoolean("requireSession")) "on" else "off"}"
                                else "sessions on (not set — absent means on)"
                            }
                        }.getOrDefault("unreadable config")
                        val at = room.updatedAt.takeIf { it > 0L }?.let {
                            java.text.SimpleDateFormat("EEE HH:mm", java.util.Locale.getDefault()).format(java.util.Date(it))
                        } ?: "unknown time"
                        val by = room.writerId.takeIf { it.isNotBlank() }?.take(8) ?: "unknown writer"
                        "Stored: $stored · written $at by $by" +
                            if (room.writerId == com.eumeter.app.domain.sync.SyncStamp.writerId) " (this phone)" else ""
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                )
                Spacer(Modifier.height(8.dp))
                // HOUSE RULES (Jim, 2026-11-18): all off in a new room — a
                // room is first a separate place; each rule is chosen.
                com.eumeter.ui.room.HouseRulesEditor(
                    rules       = houseRules,
                    usesSessions = requireSession,
                    onChange    = { houseRules = it },
                )
                Spacer(Modifier.height(8.dp))
                if (requireSession) Row(
                    modifier          = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("New session starts clean",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface)
                        Text(
                            text  = if (sessionCleanSlate)
                                        "Starting a session clears every metric in the room — a blank slate, even for never-resetting metrics. Past data stays."
                                    else
                                        "Metrics carry their state from one session into the next.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                        )
                    }
                    com.eumeter.look.EuSwitch(
                        checked         = sessionCleanSlate,
                        onCheckedChange = { c -> sessionCleanSlate = c },
                    )
                }
                // ── Start survey — BELOW the sessions switch, because it is a
                // consequence of sessions: it is asked when one begins, so
                // without sessions there is nothing for it to hang off and
                // it is not shown at all (the create form's rule).
                if (requireSession) {
                Text(
                    text  = "Start survey — asked when a session begins",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                ) {
                    androidx.compose.material3.FilterChip(
                        selected = startSurveyId == null,
                        onClick  = { startSurveyId = null },
                        label    = { EuLabel("None") },
                    )
                    availableSurveys.forEach { sv ->
                        androidx.compose.material3.FilterChip(
                            selected = startSurveyId == sv.id,
                            onClick  = { startSurveyId = sv.id },
                            label    = { EuLabel(sv.title) },
                        )
                    }
                    if (onCreateSurvey != null) {
                        androidx.compose.material3.FilterChip(
                            selected = false,
                            // Save the draft FIRST — building a survey must
                            // never discard the room being configured.
                            onClick  = { onSave(builtRoom()); onCreateSurvey() },
                            label    = { EuLabel("+ New survey") },
                        )
                    }
                }
                run {
                    val sid = startSurveyId
                    if (sid != null && onEditSurvey != null) {
                        TextButton(onClick = { onSave(builtRoom()); onEditSurvey(sid) }) {
                            Text("Edit selected survey", style = MaterialTheme.typography.labelMedium, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
                Text(
                    text  = "Build or import surveys in Manage → Surveys. Answers save as normal survey responses, linked to the session.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                }
                Spacer(Modifier.height(8.dp))
                // ── Personal-record opt-in — SECTIONED OFF IS THE DEFAULT.
                // Rooms exist so shareable data and personal data can never
                // entangle; keeping a room's data in the personal record is
                // a deliberate, explicit choice — and never possible for a
                // shared room.
                if (!isShared) {
                    Row(
                        modifier          = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text("Store in personal data",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface)
                            Text(
                                text  = if (storeInPersonal)
                                            "This room's data is also woven into your main personal record."
                                        else
                                            "Sectioned off (default): this room's data lives only in the room's own folder.",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                            )
                        }
                        com.eumeter.look.EuSwitch(
                            checked         = storeInPersonal,
                            onCheckedChange = { c -> storeInPersonal = c },
                        )
                    }
                } else {
                    Text(
                        text  = "Shared room — kept fully apart from your personal record.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                    )
                }
                Spacer(Modifier.height(8.dp))
                com.eumeter.app.ui.components.TagPickerSection(
                    onCreateTag   = onCreateTag,
                    currentTags   = roomTags,
                    availableTags = availableTags,
                    onTagsChanged = { roomTags = it },
                )
                // SHARING GOES THROUGH EUSYNC, and eumeter says what eusync
                // knows. "Share file" saved a definition file here, which is
                // not sharing at all (Jim); the file export lives in
                // Manage → Rooms with the other folder options. What eusync
                // carries arrives with every status report (EusyncStatusReceiver),
                // so this line can say shared / not, through what, and when.
                run {
                    val carried = remember(room.name) {
                        com.eumeter.app.ui.EusyncRooms.carryOf(shareContext, room.name)
                    }
                    val installed = remember {
                        runCatching { shareContext.packageManager.getPackageInfo("com.eumeter.eusync", 0) }.isSuccess
                    }
                    Text(
                        text  = when {
                            carried != null -> com.eumeter.app.ui.EusyncRooms.describe(carried)
                            !installed -> "Not shared. Sharing a room needs eusync — see Settings."
                            else -> "Not shared. Share it through eusync to let others in — nothing else of yours goes with it."
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = {
                        runCatching {
                            val i = shareContext.packageManager.getLaunchIntentForPackage("com.eumeter.eusync")
                                ?: return@runCatching
                            i.putExtra("eusync_share_room_name", room.name)
                            shareContext.startActivity(i)
                        }
                    }) {
                        Text(
                            if (com.eumeter.app.ui.EusyncRooms.carryOf(shareContext, room.name) != null) "Open in eusync"
                            else "Share with eusync…",
                            maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Spacer(Modifier.weight(1f))
                    if (onArchive != null) TextButton(onClick = { onArchive(); onDismiss() }) { EuLabel("Archive") }
                    if (onDelete != null) TextButton(onClick = { showDeleteConfirm = true }) {
                        Text("Delete", color = MaterialTheme.colorScheme.error, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                    }
                }
                if (showDeleteConfirm) {
                    Text(
                        text  = "Delete this room? What you recorded in it stays in your data; the room, its room door and its layout are removed. Tap Delete again to confirm.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                    TextButton(onClick = { onDelete?.invoke(); onDismiss() }) {
                        Text("Delete room permanently", color = MaterialTheme.colorScheme.error, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        },
        confirmButton = {
            FilledTonalButton(onClick = { onSave(builtRoom()) }) { EuLabel("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { EuLabel("Cancel") } },
    )
}

/**
 * A GENTLE NUDGE at the top of Home when nothing is carrying the record.
 *
 * eusync on Android runs no service of its own — its process being dead
 * between WorkManager runs is HEALTHY, so "closed" cannot mean "no
 * process". The honest phone signals are: never set up (installed but no
 * carry ever reported), or gone quiet for a long time (its own quick pass
 * runs every 15 minutes, so a day of silence means stopped or restricted —
 * the force-stop / battery-manager cases). Both get one small line and the
 * one-tap fix; neither wears the error colour, because nothing recorded is
 * ever at risk — it just isn't travelling yet.
 */
@Composable
private fun EusyncClosedNudge() {
    val context = androidx.compose.ui.platform.LocalContext.current
    val installed = remember {
        runCatching {
            context.packageManager.getPackageInfo("com.eumeter.eusync", 0)
        }.isSuccess
    }
    if (!installed) return // Settings owns the not-installed story.
    val lastCarry by androidx.compose.runtime.produceState(Long.MAX_VALUE) {
        while (true) {
            value = context
                .getSharedPreferences("eusync_status", android.content.Context.MODE_PRIVATE)
                .getLong("at", 0L)
            kotlinx.coroutines.delay(5_000)
        }
    }
    val neverCarried = lastCarry == 0L
    val staleDay = lastCarry in 1 until System.currentTimeMillis() - 24 * 60 * 60_000L
    if (!neverCarried && !staleDay) return
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
    ) {
        Text(
            text = if (neverCarried) {
                "eusync isn't carrying yet — your record stays on this phone."
            } else {
                "eusync hasn't carried in over a day — it may have been stopped."
            },
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        // An inline link, not a TextButton — the button's minimum height
        // made one sentence wear a whole band of chrome.
        Text(
            "Open eusync",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier
                .clickable {
                    context.packageManager
                        .getLaunchIntentForPackage("com.eumeter.eusync")
                        ?.let { context.startActivity(it) }
                }
                .padding(start = 8.dp, top = 4.dp, bottom = 4.dp),
        )
    }
}

/**
 * The record's home cabinets as list rows — door or no door. The grid shows
 * only what has a door (FILING_CABINET_SPEC.md §16: none is forced); the
 * list and the search are the file explorer, where every cabinet belongs.
 */
private fun homeCabinetItems(
    drawers: Map<String, com.eumeter.app.data.local.entity.DrawerEntity>,
    drawerInfo: Map<String, com.eumeter.ui.model.DrawerDoorInfo>,
    opened: Map<String, Long>,
): List<com.eumeter.ui.cabinet.DrawerListItem> =
    drawers.values
        .filter { it.parentUid == null && it.roomUid == null }
        .sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.name })
        .map { d ->
            val info = drawerInfo[d.uid]
            com.eumeter.ui.cabinet.DrawerListItem(
                key = "drawer:${d.uid}",
                kind = com.eumeter.ui.cabinet.DrawerListItem.Kind.CABINET,
                name = d.name,
                detail = "cabinet",
                modifiedAt = d.updatedAt.takeIf { it > 0L },
                openedAt = opened["drawer:${d.uid}"],
                count = info?.count,
            )
        }

/**
 * The home background picture: decoded off the main thread at roughly
 * screen resolution (a camera photo is many times that), drawn to cover,
 * under a wash of the theme's own background so panels and text stay
 * legible over any picture.
 */
@Composable
private fun HomeBackdrop(path: String, shown: Boolean = true) {
    val bitmap by androidx.compose.runtime.produceState<android.graphics.Bitmap?>(null, path) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            runCatching {
                val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
                android.graphics.BitmapFactory.decodeFile(path, bounds)
                var sample = 1
                while (bounds.outWidth / sample > 2_400 || bounds.outHeight / sample > 2_400) sample *= 2
                android.graphics.BitmapFactory.decodeFile(
                    path, android.graphics.BitmapFactory.Options().apply { inSampleSize = sample },
                )
            }.getOrNull()
        }
    }
    if (!shown) return
    bitmap?.let { bmp ->
        androidx.compose.foundation.Image(
            bitmap = bmp.asImageBitmap(),
            contentDescription = null,
            contentScale = androidx.compose.ui.layout.ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
        )
        Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background.copy(alpha = 0.45f)))
    }
}

/** Is eumeter the phone's home screen right now? Re-checked on every resume. */
@Composable
private fun rememberLauncherMode(): Boolean {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val owner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    fun now() = com.eumeter.app.data.launcher.Euhome.launcherMode(ctx) && com.eumeter.app.data.launcher.Euhome.isDefaultHome(ctx)
    var on by remember { mutableStateOf(now()) }
    androidx.compose.runtime.DisposableEffect(owner) {
        val obs = androidx.lifecycle.LifecycleEventObserver { _, e ->
            if (e == androidx.lifecycle.Lifecycle.Event.ON_RESUME) on = now()
        }
        owner.lifecycle.addObserver(obs)
        onDispose { owner.lifecycle.removeObserver(obs) }
    }
    return on
}

/** The Home key pressed while eumeter is the home screen: a stamp, so each
 *  press is its own event (MainActivity → EumeterRoot → HomeScreen). */
object HomeNudge {
    /** The Home key pressed while eumeter's home was already in front. */
    val goHome = kotlinx.coroutines.flow.MutableStateFlow(0L)
    /** The Home key brought eumeter back from another app or screen (HomeViewModel acts on it, composed or not). */
    val cameBack = kotlinx.coroutines.flow.MutableSharedFlow<Long>(extraBufferCapacity = 4)
    /** Another screen's search button: home opens its search when next shown (then sets this back to 0). */
    val openSearch = kotlinx.coroutines.flow.MutableStateFlow(0L)
}

/** A press this long (no drag) picks any panel in edit mode — a drawer too. */
private const val PICK_HOLD_MS = 450L

/**
 * An undo, at its own size (never the size of what it undoes): a compact
 * tonal pill with the undo arrow and its words. Swiped sideways, it goes.
 */
@Composable
private fun UndoChip(label: String, onClick: () -> Unit, onDismiss: () -> Unit) {
    val density = LocalDensity.current
    var swipeX by remember(label) { mutableStateOf(0f) }
    val dismissPx = with(density) { 80.dp.toPx() }
    Surface(
        onClick         = onClick,
        shape           = CircleShape,
        color           = MaterialTheme.colorScheme.secondaryContainer,
        contentColor    = MaterialTheme.colorScheme.onSecondaryContainer,
        shadowElevation = 4.dp,
        modifier        = Modifier
            .graphicsLayer { translationX = swipeX }
            .pointerInput(label) {
                detectHorizontalDragGestures(
                    onDragEnd        = { if (abs(swipeX) > dismissPx) onDismiss() else swipeX = 0f },
                    onDragCancel     = { swipeX = 0f },
                    onHorizontalDrag = { change, d -> change.consume(); swipeX += d },
                )
            },
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier          = Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
        ) {
            Icon(Icons.AutoMirrored.Outlined.Undo, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text(label, style = MaterialTheme.typography.labelLarge, maxLines = 1, softWrap = false)
        }
    }
}

/** Places its content at its OWN measured size, centred on the anchor box
 *  ([x],[y],[w],[h] in px) and kept inside 0‥[gridW] horizontally. */
private fun Modifier.anchoredUndo(x: Float, y: Float, w: Float, h: Float, gridW: Float): Modifier =
    layout { measurable, _ ->
        val pl = measurable.measure(androidx.compose.ui.unit.Constraints())
        layout(0, 0) {
            val px = (x + w / 2f - pl.width / 2f).coerceIn(0f, (gridW - pl.width).coerceAtLeast(0f))
            val py = if (h > 0f) y + h / 2f - pl.height / 2f else y
            pl.place(px.roundToInt(), py.roundToInt())
        }
    }

/**
 * THE PICK BAR (Jim, 2026-10-29: arranging "a whole bunch of tiny icons
 * … into drawers and arrangements of different sizes and shapes in one
 * sitting"). Picked panels get their controls here — the gear and X a
 * one-row tile cannot carry, a size, a new drawer holding them all;
 * (page arrows dropped 2026-10-30: "confusing, not symmetric, not even
 * really needed" — a drag to the edge turns the page); a tap on a drawer on the grid puts them in.
 */
@Composable
private fun EditPickBar(
    picked     : List<PanelWithMetrics>,
    onCancel   : () -> Unit,
    onSettings : (Long) -> Unit,
    onRemove   : (Long) -> Unit,
    onSize     : (colSpan: Int, rowSpan: Int) -> Unit,
    onNewDrawer: () -> Unit,
    undoLabel  : String? = null,
    onUndo     : () -> Unit = {},
    modifier   : Modifier = Modifier,
) {
    val one = picked.singleOrNull()
    Surface(
        shape           = MaterialTheme.shapes.large,
        tonalElevation  = 6.dp,
        shadowElevation = 6.dp,
        modifier        = modifier
            .navigationBarsPadding()
            .padding(bottom = 96.dp, start = 16.dp, end = 16.dp)
            .zIndex(50f),
    ) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    if (one != null) "1 picked" else "${picked.size} picked",
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 1,
                    modifier = Modifier.weight(1f),
                )
                // The same pills the bigger tiles wear in their corners.
                if (one != null) {
                    EditPillVisual(
                        modifier       = Modifier.padding(horizontal = 6.dp).clickable { onSettings(one.panel.id) },
                        containerColor = MaterialTheme.colorScheme.secondaryContainer,
                        iconTint       = MaterialTheme.colorScheme.onSecondaryContainer,
                        icon           = Icons.Outlined.Settings,
                        contentDesc    = "Tile settings",
                    )
                    EditPillVisual(
                        modifier       = Modifier.padding(horizontal = 6.dp).clickable { onRemove(one.panel.id) },
                        containerColor = MaterialTheme.colorScheme.errorContainer,
                        iconTint       = MaterialTheme.colorScheme.onErrorContainer,
                        icon           = Icons.Outlined.Close,
                        contentDesc    = "Remove tile",
                    )
                }
                if (undoLabel != null) IconButton(onClick = onUndo) {
                    Icon(Icons.AutoMirrored.Outlined.Undo, contentDescription = "Undo")
                }
                IconButton(onClick = onCancel) { Icon(Icons.Outlined.Close, contentDescription = "Put down") }
            }
            // ONE SIZE FOR ALL PICKED (Jim, 2026-10-30: "make all 2x2").
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment     = Alignment.CenterVertically,
                modifier = Modifier.horizontalScroll(rememberScrollState()),
            ) {
                EditPillVisual(
                    modifier       = Modifier.padding(end = 2.dp),
                    containerColor = MaterialTheme.colorScheme.primary,
                    iconTint       = MaterialTheme.colorScheme.onPrimary,
                    icon           = Icons.Outlined.OpenInFull,
                    contentDesc    = "Size",
                )
                listOf(1 to 1, 2 to 1, 1 to 2, 2 to 2, 4 to 1, 4 to 2, 4 to 4).forEach { (cs, rs) ->
                    FilterChip(
                        selected = picked.all { it.panel.gridColSpan == cs && it.panel.gridRowSpan == rs },
                        onClick  = { onSize(cs, rs) },
                        label    = { EuLabel("$cs\u00d7$rs") },
                    )
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "Tap a drawer to put them in. Hold a tile to pick it too.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = onNewDrawer) { EuLabel("New drawer") }
            }
        }
    }
}

/** How far a pull past the top must travel before the shade is asked for. */
/** How far a pull at the top travels before the shade is asked for —
 *  short: at the top, a pull down means nothing else (Jim, 2026-10-28). */
private const val SHADE_PULL_DP = 32

/**
 * Lets a composable spill [amount] past each side of its parent's padding
 * while reporting its unpadded width, so the parent lays out as before.
 * The home pager uses it to own the page gutters.
 */
private fun Modifier.bleedHorizontal(amount: Dp): Modifier = layout { measurable, constraints ->
    val extra = (amount * 2).roundToPx()
    val wide = constraints.copy(
        maxWidth = if (constraints.hasBoundedWidth) constraints.maxWidth + extra else constraints.maxWidth,
        minWidth = (constraints.minWidth + extra).coerceAtMost(
            if (constraints.hasBoundedWidth) constraints.maxWidth + extra else Int.MAX_VALUE,
        ),
    )
    val placeable = measurable.measure(wide)
    layout(placeable.width - extra, placeable.height) { placeable.placeRelative(-extra / 2, 0) }
}


/** A door being gone through (or back through, [reverse]): which kind, the panel, its colour. */
private class DoorAnim(
    val cabinet: Boolean,
    val rect: androidx.compose.ui.geometry.Rect,
    val color: Color,
    val reverse: Boolean,
    /** IN: the screen is fully covered — the moment to enter the place. */
    val onCovered: () -> Unit,
    /** IN: the place has loaded under the cover — only then does it lift. */
    val ready: () -> Boolean = { true },
)

/** The door last gone through: from which surface, to which (once arrived). */
private class DoorTrip(
    val cabinet: Boolean,
    val rect: androidx.compose.ui.geometry.Rect,
    val color: Color,
    val from: Pair<Long?, String?>,
    var to: Pair<Long?, String?>? = null,
)

private const val SWING_MS = 170   // the door swings / the drawer pulls
private const val PULL_MS = 160
private const val FILL_MS = 200    // IN: the dark behind it fills the screen
private const val SETTLE_MS = 60L  // IN: under cover, the place composes and loads
private const val LIFT_MS = 140    // IN: the cover lifts
private const val SHRINK_MS = 240  // BACK: the place shrinks into its door

/** Where a place grows out of: a door's whole outline, or a filing drawer's open inside. */
private fun doorOpening(cabinet: Boolean, r: androidx.compose.ui.geometry.Rect) =
    if (cabinet) androidx.compose.ui.geometry.Rect(r.left + r.width * 0.04f, r.top, r.right - r.width * 0.04f, r.top + r.height * 0.7f)
    else r

/**
 * The door. IN: it opens — a room's swings on its hinge over a dark
 * opening, a cabinet's pulls out like a filing drawer — while the place
 * loads behind; the opening fades only once the place, grown out of it,
 * covers it. BACK: the place shrinks into the opening, which darkens, and
 * the door closes over it. Touches nothing.
 */
@Composable
private fun DoorOverlay(anim: DoorAnim, onDone: () -> Unit) {
    val door = if (anim.cabinet) PULL_MS else SWING_MS
    val t = remember { androidx.compose.animation.core.Animatable(if (anim.reverse) 1f else 0f) }
    val fade = remember { androidx.compose.animation.core.Animatable(if (anim.reverse) 1f else 0f) }
    // IN only: the dark behind the door growing to the whole screen, and its cover.
    val fill = remember { androidx.compose.animation.core.Animatable(0f) }
    val cover = remember { androidx.compose.animation.core.Animatable(1f) }
    LaunchedEffect(Unit) {
        val ease = androidx.compose.animation.core.FastOutSlowInEasing
        if (!anim.reverse) {
            // 1. the door opens  2. the dark fills the screen  3. the place is
            // entered under it, and loads  4. the dark lifts.
            t.animateTo(1f, tween(door, easing = ease))
            fill.animateTo(1f, tween(FILL_MS, easing = ease))
            anim.onCovered()
            // THE COVER LIFTS ON THE LOADED PLACE, never on an empty one
            // (Jim, 2026-10-31: "a brief flash of black between animation
            // and screen being loaded"): it waits for the place's panels — at
            // most a little, for an empty or slow place — then a frame more.
            kotlinx.coroutines.withTimeoutOrNull(600) { snapshotFlow { anim.ready() }.first { it } }
            kotlinx.coroutines.delay(SETTLE_MS)
            cover.animateTo(0f, tween(LIFT_MS))
        } else {
            kotlinx.coroutines.delay((SHRINK_MS - 100).toLong())
            fade.animateTo(0f, tween(100))            // the opening darkens as the place goes into it
            t.animateTo(0f, tween(door, easing = ease))   // and the door closes
        }
        onDone()
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        if (fill.value < 1f) {
            if (anim.cabinet) com.eumeter.app.ui.motion.DrawerPull(anim.rect, anim.color, t.value, fade.value)
            else com.eumeter.app.ui.motion.DoorSwing(anim.rect, anim.color, t.value, fade.value)
        }
        val f = fill.value
        if (f > 0f) {
            val density = androidx.compose.ui.platform.LocalDensity.current
            val full = androidx.compose.ui.geometry.Rect(0f, 0f, with(density) { maxWidth.toPx() }, with(density) { maxHeight.toPx() })
            // The dark warms to the background as it fills, so the lift
            // reveals the place on the colour it sits on.
            com.eumeter.app.ui.motion.MotionBlock(
                com.eumeter.app.ui.motion.lerpRect(doorOpening(anim.cabinet, anim.rect), full, f),
                androidx.compose.ui.graphics.lerp(Color(0xFF070504), MaterialTheme.colorScheme.background, f),
                cornerDp = androidx.compose.ui.util.lerp(12f, 0f, f),
                alpha = cover.value,
            )
        }
    }
}

/** A panel's colour as it shows on home, near enough for an animation out of it. */
private fun panelTint(pwm: PanelWithMetrics, roomDoorInfo: (Long) -> RoomDoorInfo?): Color {
    val cfg = com.eumeter.ui.model.ConfigCache.parse(pwm.panel.displayConfig)
    com.eumeter.ui.util.parseColorOrNull(cfg.optString("colorHex", ""))?.let { return it }
    cfg.optLong("roomDoorFor", -1L).takeIf { it > 0 }?.let { rid ->
        roomDoorInfo(rid)?.bannerColorHex?.let { com.eumeter.ui.util.parseColorOrNull(it) }?.let { return it }
    }
    val m = pwm.metrics.singleOrNull()?.toPanelMetric()
    if (m != null && m.inputType == com.eumeter.ui.model.PanelInputType.WIDGET) {
        val spec = com.eumeter.ui.widget.WidgetSpec.parse(m.config)
        return m.widgetColor(glow = spec?.glow == true)
    }
    return com.eumeter.ui.theme.TileGround.unlit
}
