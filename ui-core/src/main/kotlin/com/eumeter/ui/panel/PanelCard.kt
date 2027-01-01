package com.eumeter.ui.panel

import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowLeft
import androidx.compose.material.icons.outlined.FirstPage
import com.eumeter.look.EuShapes
import com.eumeter.ui.widget.isUnlinkedApp
import androidx.compose.animation.animateColorAsState
import com.eumeter.ui.model.PanelInputType
import com.eumeter.ui.model.RoomDoorInfo
import com.eumeter.ui.time.PendingFire
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import com.eumeter.ui.gesture.LocalPointerDialect
import com.eumeter.ui.gesture.PointerDialect
import kotlinx.coroutines.launch
import androidx.compose.foundation.background
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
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
import androidx.compose.material.icons.automirrored.outlined.ViewList
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.layout.Spacer
import com.eumeter.ui.util.widgetColor
import androidx.compose.ui.unit.dp
import com.eumeter.ui.model.PanelMetric
import com.eumeter.ui.model.PanelEntry
import com.eumeter.ui.model.PanelWithContent
import com.eumeter.ui.gesture.PanelGestureEvent
import com.eumeter.ui.gesture.panelGestures
import com.eumeter.ui.theme.AmberGlow
import com.eumeter.ui.theme.BoolFalseDefault
import com.eumeter.ui.util.completeColor
import com.eumeter.ui.util.contrastingContentColor
import com.eumeter.ui.util.incompleteColor
import com.eumeter.ui.util.label
import com.eumeter.ui.util.parseColorOrDefault
import org.json.JSONObject
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.layout.layout

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun PanelCard(
    panelWithMetrics: PanelWithContent,
    allMetrics: List<PanelMetric>,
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
    alarmRings: Map<Long, PendingFire> = emptyMap(),
    onAlarmRespond: (metricId: Long) -> Unit = {},
    onAlarmDismiss: (metricId: Long) -> Unit = {},
    onAlarmToggle: (metricId: Long) -> Unit = {},
    onAlarmSnooze: (metricId: Long, minutes: Int) -> Unit = { _, _ -> },
    /** The alarm panel's hold: set its time (and arm it). Null = no writer here. */
    onAlarmSetTime: ((metricId: Long, time: String) -> Unit)? = null,
    onLogDuration: (metricId: Long, secs: Long) -> Unit = { _, _ -> },
    onViewMetric: (metricId: Long) -> Unit = {},
    onViewedChildChanged: (label: String?) -> Unit = {},
    onCompoundTap: () -> Unit = {},
    onLongPress: () -> Unit = {},
    onManualEntry: (metricId: Long, isInteger: Boolean, unit: String, current: String) -> Unit = { _, _, _, _ -> },
    /** Desktop only: hoist a string panel's text entry to the host (an
     *  in-tab overlay) instead of the panel's own window-modal dialog. */
    onStringEntry: ((metricId: Long, label: String) -> Unit)? = null,
    onOpenNote: (metricId: Long) -> Unit = {},
    /** A tap on a reminder panel: open its manager (the set behind the door). */
    onOpenReminders: (metricId: Long) -> Unit = {},
    onToggleTodo: (metricId: Long, lineIndex: Int) -> Unit = { _, _ -> },
    onToggleReminder: (metricId: Long, index: Int) -> Unit = { _, _ -> },
    onTakeSurvey: (surveyId: Long) -> Unit = {},
    onOpenRoom: (roomId: Long) -> Unit = {},
    onViewRoomData: (roomId: Long) -> Unit = {},
    /** roomId → (name, bannerColorHex, sessionActive, sessionPaused) for door panels. */
    roomDoorInfo: (Long) -> RoomDoorInfo? = { null },
    /** A drawer door was tapped: enter that drawer's surface. */
    onOpenDrawer: (drawerUid: String) -> Unit = {},
    drawerDoorInfo: (String) -> com.eumeter.ui.model.DrawerDoorInfo? = { null },
    modifier: Modifier = Modifier,
) {
    val metrics = panelWithMetrics.metrics

    // Drawer / cabinet door: no metrics, displayConfig carries the drawer uid.
    val doorDrawerUid = if (metrics.isEmpty()) runCatching {
        JSONObject(panelWithMetrics.panel.displayConfig).optString("drawerDoorFor", "")
    }.getOrDefault("").takeIf { it.isNotBlank() } else null
    if (doorDrawerUid != null) {
        val info = drawerDoorInfo(doorDrawerUid)
        val fallback = runCatching {
            JSONObject(panelWithMetrics.panel.displayConfig).optString("panelName", "")
        }.getOrDefault("").ifBlank { "Drawer" }
        DrawerPanelContent(
            drawerUid    = doorDrawerUid,
            name         = info?.name ?: fallback,
            count        = info?.count,
            isCabinet    = info?.isCabinet == true,
            onOpenDrawer = onOpenDrawer,
            onLongPress  = onLongPress,
            modifier     = modifier,
        )
        return
    }

    // Room door panel: no metrics, displayConfig carries the room id.
    val doorRoomId = if (metrics.isEmpty()) runCatching {
        JSONObject(panelWithMetrics.panel.displayConfig).optLong("roomDoorFor", -1L).takeIf { it > 0 }
    }.getOrNull() else null
    if (doorRoomId != null) {
        val info = roomDoorInfo(doorRoomId)
        RoomPanelContent(
            roomId         = doorRoomId,
            roomName       = info?.name ?: "Room",
            bannerColorHex = info?.bannerColorHex,
            sessionActive  = info?.sessionActive == true,
            sessionPaused  = info?.sessionPaused == true,
            othersRunning  = info?.othersRunning ?: 0,
            onOpenRoom     = onOpenRoom,
            onViewRoomData = onViewRoomData,
            onLongPress    = onLongPress,
            modifier       = modifier,
        )
        return
    }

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

    // A DRAWER stays a drawer while empty or holding one thing (DrawerPanel):
    // its front face, never nothing, never the lone metric's own face.
    val isDrawer = com.eumeter.ui.model.DrawerPanel.isDrawer(panelWithMetrics.panel.displayConfig)
    if (metrics.isEmpty() && isDrawer && panelWithMetrics.childPanels.isEmpty()) {
        androidx.compose.foundation.layout.BoxWithConstraints(modifier) {
            val top = drawerStackTop(maxHeight); val side = drawerStackSide(maxWidth)
            DrawerStack(top, side)
            CompoundFrontFace(
                panelWithMetrics = panelWithMetrics,
                displayConfig    = panelWithMetrics.panel.displayConfig,
                onLongPress      = onLongPress,
                onTap            = onCompoundTap,
                modifier         = Modifier.fillMaxSize().padding(top = top, end = side),
            )
        }
        return
    }
    // A PANEL WITH SOMETHING NESTED IN IT IS A DRAWER, whatever its own
    // metric count (Jim, 2026-11-09: his "documents" drawer was dropped
    // onto the Screen off tile; the result had ONE metric plus a child, took
    // the single-metric branch below, and drew as the Screen off tile — the
    // drawer inside it was invisible, then lost). Children mean compound.
    val hasChildren = panelWithMetrics.childPanels.isNotEmpty()
    if (metrics.isEmpty() && !isDrawer && !hasChildren) return

    // HIDDEN WHILE UNLINKED (LocalHideUnlinked): the cell stays empty.
    val hideUnlinked = com.eumeter.ui.widget.LocalHideUnlinked.current
    val cardHost = com.eumeter.ui.widget.LocalWidgetHost.current
    if (hideUnlinked && metrics.size == 1 && !isDrawer && !hasChildren && metrics[0].inputType == PanelInputType.WIDGET &&
        // asked at each drawing, never remembered: an app installed later shows at once
        cardHost.isUnlinkedApp(metrics[0].config)) return

    if (metrics.size == 1 && !isDrawer && !hasChildren) {
        SingleMetricPanel(
            singleCell     = panelWithMetrics.panel.gridColSpan == 1 && panelWithMetrics.panel.gridRowSpan == 1,
            metric         = metrics[0],
            latestEntry    = panelWithMetrics.latestEntries[metrics[0].id],
            displayConfig  = panelWithMetrics.panel.displayConfig,
            recentlyLogged = metrics[0].id in recentlyLoggedMetricIds,
            periodTotal    = panelWithMetrics.periodTotals[metrics[0].id],
            periodCount    = panelWithMetrics.periodCounts[metrics[0].id] ?: 0,
            goalSatisfied  = panelWithMetrics.metricSatisfied[metrics[0].id],
            goalSaturation = panelWithMetrics.metricSaturation[metrics[0].id],
            goalProgress   = panelWithMetrics.metricProgress[metrics[0].id],
            fill           = panelWithMetrics.metricFill[metrics[0].id],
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
            onStringEntry      = onStringEntry,
            alarmRing      = alarmRings[metrics[0].id],
            onAlarmRespond = { onAlarmRespond(metrics[0].id) },
            onAlarmDismiss = { onAlarmDismiss(metrics[0].id) },
            onAlarmToggle  = { onAlarmToggle(metrics[0].id) },
            onAlarmSnooze  = { mins -> onAlarmSnooze(metrics[0].id, mins) },
            onAlarmSetTime = onAlarmSetTime?.let { f -> { t: String -> f(metrics[0].id, t) } },
            onLogDuration  = onLogDuration,
            onViewData     = { onViewMetric(metrics[0].id) },
            onOpenNote    = onOpenNote,
            onOpenReminders = onOpenReminders,
            onToggleTodo  = onToggleTodo,
            onToggleReminder = onToggleReminder,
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
                onStringEntry           = onStringEntry,
                alarmRings     = alarmRings,
                onAlarmRespond = onAlarmRespond,
                onAlarmDismiss = onAlarmDismiss,
                onAlarmToggle  = onAlarmToggle,
                onAlarmSnooze  = onAlarmSnooze,
                onAlarmSetTime = onAlarmSetTime,
                onLogDuration  = onLogDuration,
                onViewMetric   = onViewMetric,
                onViewedChildChanged = onViewedChildChanged,
                onCompoundTap = onCompoundTap,
                onOpenNote    = onOpenNote,
                onOpenReminders = onOpenReminders,
                onToggleTodo  = onToggleTodo,
                onToggleReminder = onToggleReminder,
                onTakeSurvey  = onTakeSurvey,
                onOpenRoom    = onOpenRoom,
                onViewRoomData = onViewRoomData,
                roomDoorInfo  = roomDoorInfo,
                onOpenDrawer  = onOpenDrawer,
                drawerDoorInfo = drawerDoorInfo,
                modifier                = modifier,
            )
    }
}

@OptIn(ExperimentalFoundationApi::class)
// Pages used by CompoundSlidingPanel: optional front page, direct metrics, child panels.
private sealed class PanelPage {
    object FrontFace : PanelPage()
    data class MetricPage(val metric: PanelMetric) : PanelPage()
    data class ChildPage(val child: PanelWithContent) : PanelPage()
}

@Composable
private fun CompoundSlidingPanel(
    panelWithMetrics        : PanelWithContent,
    metrics                 : List<PanelMetric>,
    displayConfig           : String,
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
    onStringEntry     : ((metricId: Long, label: String) -> Unit)? = null,
    alarmRings    : Map<Long, PendingFire> = emptyMap(),
    onAlarmRespond: (metricId: Long) -> Unit = {},
    onAlarmDismiss: (metricId: Long) -> Unit = {},
    onAlarmToggle : (metricId: Long) -> Unit = {},
    onAlarmSnooze : (metricId: Long, minutes: Int) -> Unit = { _, _ -> },
    onAlarmSetTime: ((metricId: Long, time: String) -> Unit)? = null,
    onLogDuration : (metricId: Long, secs: Long) -> Unit = { _, _ -> },
    onViewMetric  : (metricId: Long) -> Unit = {},
    onViewedChildChanged: (label: String?) -> Unit = {},
    onCompoundTap : () -> Unit,
    onOpenNote    : (metricId: Long) -> Unit = {},
    onOpenReminders: (metricId: Long) -> Unit = {},
    onToggleTodo  : (metricId: Long, lineIndex: Int) -> Unit = { _, _ -> },
    onToggleReminder: (metricId: Long, index: Int) -> Unit = { _, _ -> },
    onTakeSurvey  : (surveyId: Long) -> Unit = {},
    onOpenRoom    : (roomId: Long) -> Unit = {},
    onViewRoomData: (roomId: Long) -> Unit = {},
    roomDoorInfo  : (Long) -> RoomDoorInfo? = { null },
    onOpenDrawer  : (drawerUid: String) -> Unit = {},
    drawerDoorInfo: (String) -> com.eumeter.ui.model.DrawerDoorInfo? = { null },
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
    // The tile's own look (docs/TILE_COLOUR_CHANNELS.md): null on every
    // compound tile whose person never set one, which is drawn as always.
    val ownLook = panelWithMetrics.tileLook
    val ownFill = ownLook?.fill?.let { TileFillLook(it, com.eumeter.ui.theme.TileGround.unlit) }
    val bgColor by animateColorAsState(
        targetValue   = compoundTileColor(ownLook, own = satisfiedColor, unlit = com.eumeter.ui.theme.TileGround.unlit, plain = compoundPlainColor(
            partialIllumination, panelWithMetrics.compoundSatisfied, panelWithMetrics.compoundActiveThisPeriod,
            unlit = com.eumeter.ui.theme.TileGround.unlit, own = satisfiedColor,
        )),
        animationSpec = tween(300),
        label         = "compound_bg",
    )
    val showFrontPage = remember(displayConfig) {
        // ON BY DEFAULT (Jim, 2026-10-29: "drawers should have summary
        // page on by default"); a drawer that turned it off stores false.
        try { JSONObject(displayConfig).optBoolean("showFrontPage", true) }
        catch (_: Exception) { true }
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
    // The drawer's own icon stays on the drawer (PanelIcon.forContents).
    val contentsConfig = remember(displayConfig) { PanelIcon.forContents(displayConfig) }
    val totalItems = pageItems.size
    // Wrap-around carousel: large virtual count starting in the middle.
    val pagerState = rememberPagerState(initialPage = totalItems * 1000) { totalItems * 2000 }
    // Recenter ONLY when the page structure actually changes (child added or
    // removed shifts the modulo mapping). Recentering on every composition
    // entry reset the carousel to its first page whenever the user came back
    // from a child's data view or editor — the viewed page must survive that
    // round trip (the pager itself restores via rememberSaveable).
    var recenteredFor by androidx.compose.runtime.saveable.rememberSaveable(panelWithMetrics.panel.id) {
        mutableStateOf(totalItems)
    }
    LaunchedEffect(totalItems) {
        if (recenteredFor != totalItems) {
            recenteredFor = totalItems
            pagerState.scrollToPage(totalItems * 1000)
        }
    }
    // DESKTOP NAVIGATION for the pager (Mouse dialect only — a finger's
    // swipe stays exactly as it is): hovering shows \u2039 \u203a page arrows,
    // and a SIDEWAYS wheel/trackpad scroll flips pages. Vertical scroll is
    // left alone — it belongs to the grid underneath.
    val mouseDialect = LocalPointerDialect.current == PointerDialect.Mouse
    var pagerHovered by remember { mutableStateOf(false) }
    val pagerScope = rememberCoroutineScope()
    androidx.compose.foundation.layout.BoxWithConstraints(
        modifier = modifier.then(
            if (mouseDialect) {
                Modifier.pointerInput(totalItems) {
                    awaitPointerEventScope {
                        while (true) {
                            val ev = awaitPointerEvent()
                            when (ev.type) {
                                PointerEventType.Enter -> pagerHovered = true
                                PointerEventType.Exit -> pagerHovered = false
                                PointerEventType.Scroll -> {
                                    // (taken already where the home turns its page by it)
                                    val d = ev.changes.firstOrNull()?.takeIf { !it.isConsumed }?.scrollDelta
                                    if (d != null && totalItems > 1 &&
                                        kotlin.math.abs(d.x) > kotlin.math.abs(d.y)
                                    ) {
                                        ev.changes.forEach { it.consume() }
                                        val dir = if (d.x > 0f) 1 else -1
                                        pagerScope.launch {
                                            pagerState.animateScrollToPage(
                                                pagerState.currentPage + dir,
                                                animationSpec = tween(200),
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            } else Modifier,
        ),
    ) {
        // The folders filed in it, standing out above and beside (DrawerStack).
        val stackTop = drawerStackTop(maxHeight); val stackSide = drawerStackSide(maxWidth)
        DrawerStack(stackTop, stackSide)
        val folderSlide = LocalDrawerFolderSlide.current
        // BACK TO THE FRONT (DrawerFront): the summary page, else the first
        // entry. A tile one column wide or one row high takes it as its
        // double tap; 2×2 and up keeps each page's own double tap and wears
        // an icon while away. The span is the home grid's, the unit of the
        // resize handle.
        val faceW = (maxWidth - stackSide).value
        val faceH = (maxHeight - stackTop).value
        val spanC = panelWithMetrics.panel.gridColSpan
        val spanR = panelWithMetrics.panel.gridRowSpan
        val inert = com.eumeter.ui.widget.LocalPanelInert.current
        val atFront by remember(totalItems) {
            androidx.compose.runtime.derivedStateOf { totalItems <= 0 || pagerState.currentPage % totalItems == 0 }
        }
        val toFront: () -> Unit = {
            pagerScope.launch {
                val front = DrawerFront.frontPage(pagerState.currentPage, totalItems)
                // The pager's own slide for a finger; the arrows' quick one for a mouse.
                if (mouseDialect) pagerState.animateScrollToPage(front, animationSpec = tween(200))
                else pagerState.animateScrollToPage(front)
            }
        }
        val nothing: () -> Unit = remember { {} }
        CompoundTileSurface(
            color    = bgColor,
            fill     = ownFill,
            modifier = Modifier.fillMaxSize().padding(top = stackTop, end = stackSide)
                .panelGestures(key = panelWithMetrics.panel.id) { event ->
                // Compound sliding panel: only edit-mode is meaningful at the
                // outer surface. Horizontal drift is consumed by the inner
                // HorizontalPager, which the state machine sees as Cancel.
                if (event is PanelGestureEvent.EditMode) onLongPress()
            },
        ) {
            androidx.compose.runtime.LaunchedEffect(pagerState.settledPage) {
                val item = pageItems.getOrNull(pagerState.settledPage % totalItems)
                onViewedChildChanged((item as? PanelPage.MetricPage)?.metric?.label())
            }
            HorizontalPager(
                state = pagerState,
                // Wide compounds hold many pages — let a hard fling skip
                // several instead of crawling one page per swipe.
                flingBehavior = androidx.compose.foundation.pager.PagerDefaults.flingBehavior(
                    state = pagerState,
                    pagerSnapDistance = androidx.compose.foundation.pager.PagerSnapDistance.atMost(4),
                ),
                modifier = Modifier.fillMaxSize(),
            ) { page ->
                Box(Modifier.drawerStackSlide(page, pagerState, stackTop, stackSide, bgColor, folderSlide)) {
                val item = pageItems[page % totalItems]
                // What a double tap on THIS page does (DrawerFront.doubleTap):
                // null leaves the page its own double tap.
                val pageKind = when (item) {
                    is PanelPage.FrontFace  -> DrawerFront.Page.FRONT
                    is PanelPage.MetricPage ->
                        if (item.metric.inputType == PanelInputType.WIDGET) DrawerFront.Page.APP else DrawerFront.Page.METRIC
                    is PanelPage.ChildPage  -> {
                        val cfg = if (item.child.metrics.isEmpty()) com.eumeter.ui.model.ConfigCache.parse(item.child.panel.displayConfig) else null
                        when {
                            cfg?.optString("drawerDoorFor", "").orEmpty().isNotBlank() -> DrawerFront.Page.DRAWER_DOOR
                            (cfg?.optLong("roomDoorFor", -1L) ?: -1L) > 0             -> DrawerFront.Page.ROOM_DOOR
                            else                                                      -> DrawerFront.Page.CHILD_DRAWER
                        }
                    }
                }
                val doubleTapInstead: (() -> Unit)? = when (
                    DrawerFront.doubleTap(spanC, spanR, faceW, faceH, pageKind, atFront = page % totalItems == 0)
                ) {
                    DrawerFront.DoubleTap.TO_FRONT -> toFront
                    DrawerFront.DoubleTap.NOTHING  -> nothing
                    DrawerFront.DoubleTap.PAGE_OWN -> null
                }
                androidx.compose.runtime.CompositionLocalProvider(LocalDrawerToFront provides doubleTapInstead) {
                when (item) {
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
                            displayConfig     = contentsConfig,
                            recentlyLogged    = item.metric.id in recentlyLoggedMetricIds,
                            periodTotal       = panelWithMetrics.periodTotals[item.metric.id],
                            periodCount       = panelWithMetrics.periodCounts[item.metric.id] ?: 0,
                            goalSatisfied     = panelWithMetrics.metricSatisfied[item.metric.id],
                            goalSaturation    = panelWithMetrics.metricSaturation[item.metric.id],
                            goalProgress      = panelWithMetrics.metricProgress[item.metric.id],
                            fill              = panelWithMetrics.metricFill[item.metric.id],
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
                            onStringEntry      = onStringEntry,
                            alarmRing      = alarmRings[item.metric.id],
                            onAlarmRespond = { onAlarmRespond(item.metric.id) },
                            onAlarmDismiss = { onAlarmDismiss(item.metric.id) },
                            onAlarmToggle  = { onAlarmToggle(item.metric.id) },
                            onAlarmSnooze  = { mins -> onAlarmSnooze(item.metric.id, mins) },
                            onAlarmSetTime = onAlarmSetTime?.let { f -> { t: String -> f(item.metric.id, t) } },
                            onLogDuration  = onLogDuration,
                            onViewData     = { doubleTapInstead?.invoke() ?: onViewMetric(item.metric.id) },
                            onOpenNote    = onOpenNote,
                            onOpenReminders = onOpenReminders,
                            onToggleTodo  = onToggleTodo,
                            onToggleReminder = onToggleReminder,
                            onTakeSurvey  = onTakeSurvey,
                        )
                    }
                    is PanelPage.ChildPage -> {
                        // Child panel page. A nested DOOR child renders as the
                        // room door it is — tappable, opens the room — never as
                        // an empty compound face. A 2dp top border signals
                        // nesting either way.
                        val childDoorRoomId = if (item.child.metrics.isEmpty()) runCatching {
                            JSONObject(item.child.panel.displayConfig)
                                .optLong("roomDoorFor", -1L).takeIf { it > 0 }
                        }.getOrNull() else null
                        val childDoorDrawerUid = if (item.child.metrics.isEmpty()) runCatching {
                            JSONObject(item.child.panel.displayConfig).optString("drawerDoorFor", "")
                        }.getOrDefault("").takeIf { it.isNotBlank() } else null
                        Box(modifier = Modifier.fillMaxSize()) {
                            if (childDoorDrawerUid != null) {
                                val info = drawerDoorInfo(childDoorDrawerUid)
                                DrawerPanelContent(
                                    drawerUid    = childDoorDrawerUid,
                                    name         = info?.name ?: "Drawer",
                                    count        = info?.count,
                                    isCabinet    = info?.isCabinet == true,
                                    onOpenDrawer = onOpenDrawer,
                                    onLongPress  = onLongPress,
                                )
                            } else if (childDoorRoomId != null) {
                                val info = roomDoorInfo(childDoorRoomId)
                                RoomPanelContent(
                                    roomId         = childDoorRoomId,
                                    roomName       = info?.name ?: "Room",
                                    bannerColorHex = info?.bannerColorHex,
                                    sessionActive  = info?.sessionActive == true,
                                    sessionPaused  = info?.sessionPaused == true,
                                    othersRunning  = info?.othersRunning ?: 0,
                                    onOpenRoom     = onOpenRoom,
                                    onViewRoomData = { rid -> doubleTapInstead?.invoke() ?: onViewRoomData(rid) },
                                    onLongPress    = onLongPress,
                                )
                            } else CompoundFrontFace(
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
        // THE WAY BACK on a larger face, only while away from the front and
        // never in edit mode. Drawn small and muted in the bottom corner (the
        // one corner no face keeps a control in); a finger gets a full 48 dp
        // target, a mouse the mark itself. Under the hover arrows, so those
        // keep their clicks.
        if (DrawerFront.showsIcon(spanC, spanR, faceW, faceH, atFront, inert, totalItems)) {
            Box(
                Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = stackSide)
                    .size(if (mouseDialect) 26.dp else DrawerFront.ICON_TARGET_DP.dp)
                    .clickable(
                        interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                        indication        = null,
                        role              = androidx.compose.ui.semantics.Role.Button,
                        onClick           = toFront,
                    ),
                contentAlignment = Alignment.BottomEnd,
            ) {
                Box(
                    Modifier
                        .padding(4.dp)
                        .size(18.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.6f)),
                    contentAlignment = Alignment.Center,
                ) {
                    androidx.compose.material3.Icon(
                        androidx.compose.material.icons.Icons.Outlined.FirstPage,
                        contentDescription = "Back to the front",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(14.dp),
                    )
                }
            }
        }
        if (mouseDialect && pagerHovered && totalItems > 1) {
            // ‹ › — the mouse's swipe. Small, translucent, hover-only.
            // Flips use a QUICK tween, not the default spring — an arrow
            // click must answer NOW; the lazy wind-up read as latency.
            fun flip(dir: Int) {
                pagerScope.launch {
                    pagerState.animateScrollToPage(
                        pagerState.currentPage + dir,
                        animationSpec = tween(200),
                    )
                }
            }
            // Hovering an ARROW (just the arrow, never the whole panel)
            // makes the plain vertical wheel page between the panel's
            // elements — and it cannot collide with the grid's scroll,
            // because the pointer is on the arrow (Jim).
            val arrowScroll = Modifier.pointerInput(totalItems) {
                awaitPointerEventScope {
                    while (true) {
                        val e = awaitPointerEvent()
                        if (e.type != PointerEventType.Scroll) continue
                        val d = e.changes.firstOrNull()?.takeIf { !it.isConsumed }?.scrollDelta ?: continue
                        val dir = when {
                            d.y > 0f || d.x > 0f -> 1
                            d.y < 0f || d.x < 0f -> -1
                            else -> 0
                        }
                        if (dir != 0) {
                            e.changes.forEach { it.consume() }
                            flip(dir)
                        }
                    }
                }
            }
            Box(
                Modifier
                    .align(Alignment.CenterStart)
                    .padding(start = 2.dp)
                    .size(18.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.6f))
                    .then(arrowScroll)
                    .clickable { flip(-1) },
                contentAlignment = Alignment.Center,
            ) {
                androidx.compose.material3.Icon(
                    androidx.compose.material.icons.Icons.AutoMirrored.Outlined.KeyboardArrowLeft,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.size(14.dp),
                )
            }
            Box(
                Modifier
                    .align(Alignment.CenterEnd)
                    .padding(end = 2.dp)
                    .size(18.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.6f))
                    .then(arrowScroll)
                    .clickable { flip(1) },
                contentAlignment = Alignment.Center,
            ) {
                androidx.compose.material3.Icon(
                    androidx.compose.material.icons.Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.size(14.dp),
                )
            }
        }
    }
}

/**
 * A grid of TINY VERSIONS of what the drawer holds (Jim, 2026-10-30:
 * "small drawer front screen should use tiny version of actual contents,
 * not just generic … tiny grey boxes"): an app wears its icon, a metric
 * its colour and initial, a drawer inside its own colour — each lit as
 * its item is. [maxCell] caps a mark's size (a tiny drawer fills itself;
 * a big drawer's Icons page keeps them tile-sized).
 */
@Composable
internal fun MiniContentsGrid(
    panelWithMetrics: PanelWithContent,
    contentColor: Color,
    modifier: Modifier = Modifier,
    maxCell: Dp = 30.dp,
) {
    val host = com.eumeter.ui.widget.LocalWidgetHost.current
    data class Mini(val metric: PanelMetric?, val child: PanelWithContent?, val lit: Boolean)
    val hideUnlinked = com.eumeter.ui.widget.LocalHideUnlinked.current
    val items: List<Mini> = panelWithMetrics.metrics.filter { m ->
        !hideUnlinked || m.inputType != PanelInputType.WIDGET || !host.isUnlinkedApp(m.config)
    }.map { m ->
        val lit = if (m.inputType == PanelInputType.WIDGET)
            com.eumeter.ui.widget.WidgetSpec.parse(m.config)?.let { it.dot && host?.hasNotification(it) == true } == true
        else panelWithMetrics.metricSatisfied[m.id] == true || (panelWithMetrics.metricSaturation[m.id] ?: 0f) >= 0.99f
        Mini(m, null, lit)
    } + panelWithMetrics.childPanels.map { Mini(null, it, it.compoundSatisfied) }
    val n = items.size
    // AN ARRANGED DRAWER (DrawerGrid): its own columns and sizes, in its own
    // order — the front is the inside, in small.
    val cfg = panelWithMetrics.panel.displayConfig
    if (com.eumeter.ui.model.DrawerGrid.arranged(cfg) && n > 0) {
        val ordered = items.sortedBy { m ->
            m.metric?.let { panelWithMetrics.metricPositions[it.id] ?: Int.MAX_VALUE } ?: m.child!!.panel.positionInParent
        }
        val gcols = com.eumeter.ui.model.DrawerGrid.cols(cfg)
        val cells = com.eumeter.ui.model.DrawerGrid.pack(ordered.map { m ->
            m.metric?.let { com.eumeter.ui.model.DrawerGrid.metricSpan(cfg, it.id) }
                ?: com.eumeter.ui.model.DrawerGrid.childSpan(m.child!!.panel.displayConfig)
        }, gcols)
        val grows = com.eumeter.ui.model.DrawerGrid.rows(cells)
        androidx.compose.foundation.layout.BoxWithConstraints(modifier, contentAlignment = Alignment.Center) {
            val gap = if (maxCell > 16.dp) 4.dp else 2.dp
            // MORE THAN FITS: the rows that fit at a readable size, never a
            // front shrunk to nothing (2026-10-31: "added new things to a
            // drawer and now its icon went full grey").
            val fitRows = (((maxHeight + gap) / (miniMinCell(maxCell) + gap)).toInt()).coerceAtLeast(1)
            val shownRows = minOf(grows, fitRows)
            val cell = minOf((maxWidth - gap * (gcols - 1)) / gcols, (maxHeight - gap * (shownRows - 1)) / shownRows, maxCell)
            if (cell < 2.dp) return@BoxWithConstraints
            Box(Modifier.size(cell * gcols + gap * (gcols - 1), cell * shownRows + gap * (shownRows - 1))) {
                ordered.forEachIndexed { i, m ->
                    val c = cells[i]
                    if (c.row + c.rowSpan > shownRows) return@forEachIndexed
                    val w = cell * c.colSpan + gap * (c.colSpan - 1)
                    val h = cell * c.rowSpan + gap * (c.rowSpan - 1)
                    Box(Modifier.offset((cell + gap) * c.col, (cell + gap) * c.row)) {
                        MiniContentTile(m.metric, m.child, m.lit, minOf(w, h), contentColor, w, h)
                    }
                }
            }
        }
        return
    }
    androidx.compose.foundation.layout.BoxWithConstraints(modifier, contentAlignment = Alignment.Center) {
        if (n == 0) return@BoxWithConstraints
        // As square a grid as the room allows: a wide 2×1 drawer lays its
        // marks in one row, a 1×1 in a block.
        val gap = if (maxCell > 16.dp) 4.dp else 2.dp
        // MORE THAN FITS: as many as fit at a readable size, the rest left
        // for the open drawer — never every mark shrunk to nothing.
        val minCell = miniMinCell(maxCell)
        val capacity = (((maxWidth + gap) / (minCell + gap)).toInt().coerceAtLeast(1)) *
            (((maxHeight + gap) / (minCell + gap)).toInt().coerceAtLeast(1))
        val n = minOf(n, capacity)
        val ratio = (maxWidth / maxHeight).coerceAtLeast(0.1f)
        val cols = kotlin.math.ceil(kotlin.math.sqrt(n * ratio)).toInt().coerceIn(1, n)
        val rows = (n + cols - 1) / cols
        val cell = minOf(
            (maxWidth - gap * (cols - 1)) / cols,
            (maxHeight - gap * (rows - 1)) / rows,
            maxCell,
        )
        // SQUEEZED BELOW ITS MARKS (a shrink draws a frame or two at the new
        // size before the span catches up; a 0-high Icons page): the cell
        // went negative and a negative corner threw — the 2026-10-31 crash
        // on shrinking an Icons drawer to 1×1. Too small to draw: nothing.
        if (cell < 2.dp) return@BoxWithConstraints
        Column(verticalArrangement = Arrangement.spacedBy(gap), horizontalAlignment = Alignment.CenterHorizontally) {
            for (r in 0 until rows) Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
                for (c in 0 until cols) {
                    val i = r * cols + c
                    if (i < n) MiniContentTile(items[i].metric, items[i].child, items[i].lit, cell, contentColor)
                }
            }
        }
    }
}

@Composable
private fun MiniContentTile(metric: PanelMetric?, child: PanelWithContent?, lit: Boolean, size: Dp, ink: Color, width: Dp = size, height: Dp = size) {
    val host = com.eumeter.ui.widget.LocalWidgetHost.current
    val spec = metric?.takeIf { it.inputType == PanelInputType.WIDGET }?.let { com.eumeter.ui.widget.WidgetSpec.parse(it.config) }
    val shape = androidx.compose.foundation.shape.RoundedCornerShape(size * 0.22f)
    // What is in memory shows at once; anything else loads off the main
    // thread (an app that lives only in a drawer was never loaded).
    val bg: Color = when {
        spec != null -> metric.widgetColor(glow = spec.glow)
        metric != null -> if (lit) metric.completeColor() else metric.incompleteColor()
        else -> child?.metrics?.firstOrNull()?.let { if (lit) it.completeColor() else it.incompleteColor() }
            ?: ink.copy(alpha = if (lit) 0.95f else 0.28f)
    }
    // THE PANEL'S ICON STYLE, in small (Jim, 2026-10-31: "eumeter tone
    // applied to icon style folder front screen too"): the same styling an
    // app's own panel wears, against this tile's colour.
    val iconMode = spec?.iconMode ?: com.eumeter.ui.widget.LocalWidgetDefaults.current.look.iconMode
    val tileInk = contrastingContentColor(bg)
    val euFam = spec?.euFamily == true
    val masked = host?.iconsMasked == true
    val make = LocalArgbImage.current
    val appsRev = host?.appsRev ?: 0
    val cached = remember(spec, iconMode, bg, appsRev) {
        spec?.takeIf { !it.keepsOwnFace }?.let { host?.cachedIconFor(it) }?.let { styledIconCached(it, iconMode, bg, tileInk, euFam, masked) }
    }
    // Keyed to the item: produceState would carry the previous item's icon
    // into this slot when the drawer's contents shift.
    val iconState = remember(spec, iconMode, bg, appsRev) { mutableStateOf(cached) }
    androidx.compose.runtime.LaunchedEffect(spec, iconMode, bg, appsRev) {
        if (iconState.value == null && spec != null && host != null && !spec.keepsOwnFace)
            iconState.value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                runCatching { host.iconFor(spec)?.let { styledIconCaching(it, iconMode, bg, tileInk, euFam, make, masked) } }.getOrNull()
            }
    }
    val icon = iconState.value
    // A faint lift of the drawer's own ink, so a tile the drawer's colour
    // (an unlit metric, a default-coloured app) still reads as a tile.
    Box(
        Modifier.size(width, height).clip(shape).background(bg).background(ink.copy(alpha = 0.10f)),
        contentAlignment = Alignment.Center,
    ) {
        when {
            icon != null -> androidx.compose.foundation.Image(
                icon!!, contentDescription = metric?.label(),
                // (a family app that is not on this device: its mark, faded as on its own tile)
                modifier = Modifier.fillMaxSize().alpha(if (spec != null && host != null && host.familyApp(spec) != null && !host.available(spec)) UNLINKED_ALPHA else 1f),
                contentScale = androidx.compose.ui.layout.ContentScale.Crop,
            )
            // NO ICON HERE (an app linked only on the other device): the
            // kind's glyph with the app's name under it, tiny — a drawer of
            // identical "App" marks told nothing (Jim, 2026-10-31).
            spec != null && spec.kind != com.eumeter.ui.widget.WidgetKind.APP && spec.kind != com.eumeter.ui.widget.WidgetKind.HOSTED -> androidx.compose.material3.Icon(
                widgetKindIcon(spec.kind), contentDescription = metric?.label(),
                tint = glyphModeInk(iconMode, tileInk), modifier = Modifier.size(size * 0.62f),
            )
            spec != null -> Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                // The type fits the name across the tile, as small as it must.
                val name = com.eumeter.ui.panel.unlinkedAppName(metric.label(), spec)
                val fs = minOf(size.value * 0.22f, size.value * 0.92f / (name.length.coerceAtLeast(3) * 0.74f)).coerceAtLeast(2.5f)
                androidx.compose.material3.Icon(
                    widgetKindIcon(spec.kind), contentDescription = metric?.label(),
                    tint = contrastingContentColor(bg), modifier = Modifier.size(size * 0.46f),
                )
                Text(
                    name,
                    color = contrastingContentColor(bg), fontSize = fs.sp, lineHeight = fs.sp,
                    maxLines = 1, softWrap = false, overflow = androidx.compose.ui.text.style.TextOverflow.Clip,
                )
            }
            size >= 12.dp -> {
                val name = metric?.label() ?: child?.let { c ->
                    runCatching { JSONObject(c.panel.displayConfig).optString("panelName", "") }.getOrDefault("")
                        .ifBlank { c.metrics.firstOrNull()?.label() ?: "" }
                } ?: ""
                Text(
                    name.trim().take(1).uppercase(),
                    color = contrastingContentColor(bg),
                    fontSize = (size.value * 0.5f).sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                )
            }
        }
        // An app with a notification: its orb, in small.
        if (spec != null && lit) NotificationDot(Modifier.align(Alignment.TopEnd), size = size * 0.5f)
    }
}

/** The smallest a drawer front's mark is drawn; below it, fewer marks. */
private fun miniMinCell(maxCell: Dp): Dp = if (maxCell >= 40.dp) 12.dp else 5.dp   // Icons page / tiny face

/**
 * SLIDING THROUGH A DRAWER LOOKS LIKE GOING THROUGH ITS FOLDERS (Jim,
 * 2026-11-13: "more in theme with folders in a drawer — panels being
 * stacked behind each other"). Visuals only: the pager's gesture, fling and
 * snap are untouched; this only transforms each page by where it is.
 *
 *  - The page being slid away leaves like a folder lifted off the front of
 *    the stack: it travels with the finger, tips a few degrees and dims out.
 *  - The page coming next is already standing BEHIND it — held in place
 *    (not sliding in), a little smaller, set back up-and-right where the
 *    drawn folders of [DrawerStack] stand, shaded — and comes forward to
 *    the front as the one ahead clears.
 * Going back is the same, reversed: the earlier folder comes back over the
 * front. Each page is opaque in the drawer's colour so the one behind
 * never shows through. [enabled] = false (Settings › Classic motion) leaves
 * the plain slide.
 */
val LocalDrawerFolderSlide = androidx.compose.runtime.compositionLocalOf { true }

@OptIn(ExperimentalFoundationApi::class)
private fun Modifier.drawerStackSlide(
    page: Int,
    state: androidx.compose.foundation.pager.PagerState,
    stackTop: Dp,
    stackSide: Dp,
    bg: Color,
    enabled: Boolean,
): Modifier {
    if (!enabled) return this
    // p > 0: to the right / behind (next); p < 0: to the left (being slid off, or earlier).
    fun p(): Float = (page - state.currentPage - state.currentPageOffsetFraction)
    return this
        // Front over back: an earlier page (p < 0) always draws above a later one.
        .then(Modifier.zIndexBy { -p() })
        .graphicsLayer {
            val o = p().coerceIn(-1f, 1f)
            if (o > 0f) {
                // Waiting behind: cancel the pager's slide so it stays put,
                // then sit back into the stack.
                translationX = -o * size.width + o * stackSide.toPx()
                translationY = -o * stackTop.toPx()
                val s = 1f - 0.07f * o
                scaleX = s; scaleY = s
                transformOrigin = androidx.compose.ui.graphics.TransformOrigin(1f, 0f)
                alpha = 1f
                rotationZ = 0f
            } else {
                // Lifted off the front: rides the finger, tips, fades late.
                val a = -o
                translationY = -a * stackTop.toPx() * 0.6f
                rotationZ = -3f * a
                transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0.5f, 1f)
                scaleX = 1f; scaleY = 1f
                alpha = 1f - 0.35f * a * a
            }
            shape = EuShapes.Card
            clip = true
        }
        .drawWithContent {
            drawRect(bg)
            drawContent()
            val o = p().coerceIn(-1f, 1f)
            // The folder behind is in the drawer's shade until it comes forward.
            if (o > 0f) drawRect(Color.Black.copy(alpha = 0.32f * o))
        }
}

/** Modifier.zIndex with a value read at placement (no recomposition per frame). */
private fun Modifier.zIndexBy(z: () -> Float): Modifier =
    this.then(Modifier.layout { measurable, constraints ->
        val placeable = measurable.measure(constraints)
        layout(placeable.width, placeable.height) { placeable.place(0, 0, zIndex = z()) }
    })

/** How far the folders behind a drawer stand out above and beside it —
 *  less on a small drawer, so a 1×1 keeps room for what it shows. */
internal fun drawerStackTop(h: Dp): Dp = minOf(7.dp, h * 0.11f)
internal fun drawerStackSide(w: Dp): Dp = minOf(5.dp, w * 0.08f)

/**
 * THE DRAWER AS A DRAWER (Jim, 2026-10-31: "like the tabs of a real file
 * folder sticking out the sides and tops, indicating like a stack of things
 * inside … make the drawer analogy really visually stick the way cabinets
 * and rooms already do"). Behind the drawer's body — inset by
 * [DRAWER_STACK_TOP] / [DRAWER_STACK_SIDE] — two file folders stand a
 * little higher and further right, each with its tab on its top edge at a
 * different place: a stack of folders, filed. Drawn in the furniture tones
 * of the cabinet door, so it reads the same lit or unlit, at any size.
 */
@Composable
internal fun DrawerStack(top: Dp, side: Dp, modifier: Modifier = Modifier) {
    val base = MaterialTheme.colorScheme.surfaceVariant
    val ink = MaterialTheme.colorScheme.onSurface
    val topDp = top; val sideDp = side
    androidx.compose.foundation.Canvas(modifier.fillMaxSize()) {
        val top = topDp.toPx(); val side = sideDp.toPx()
        val r = 10.dp.toPx()
        val tabH = minOf(top * 0.6f, 5.dp.toPx())
        // A WELL-KEPT STACK (Jim, 2026-10-31: "folder tabs are multiple,
        // not one tab per drawer, as a well organized stack would"): four
        // folders, their tabs stepping across the top like index tabs.
        val n = 4
        val tabW = minOf(size.width * 0.19f, 26.dp.toPx())
        val span = (size.width - side - tabW - r).coerceAtLeast(0f)
        // Back to front: each folder a little lower and further left.
        for (i in 0 until n) {
            val lift = 1f - i / n.toFloat()                 // 1, .75, .5, .25
            val dy = top * lift; val dx = side * lift
            val folder = androidx.compose.ui.graphics.lerp(base, ink, 0.32f - 0.05f * i)
            drawRoundRect(
                color = folder,
                topLeft = androidx.compose.ui.geometry.Offset(dx + side * 0.2f, top - dy + tabH * 0.4f),
                size = androidx.compose.ui.geometry.Size(size.width - side - dx * 0.2f, size.height - top),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(r, r),
            )
            // Index-tab order: the back folder's tab furthest right.
            val tabX = r * 0.6f + span * (n - 1 - i) / (n - 1).toFloat()
            drawRoundRect(
                color = folder,
                // Never above the panel's own top: the page dots live there.
                topLeft = androidx.compose.ui.geometry.Offset(tabX, (top - dy - tabH * 0.6f).coerceAtLeast(0f)),
                size = androidx.compose.ui.geometry.Size(tabW, tabH + r),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(tabH * 0.7f, tabH * 0.7f),
            )
        }
    }
}

/**
 * A THING TAKEN OUT OF A DRAWER is a folder (Jim, 2026-10-31: "panels in
 * that grid should be like folder shaped with a little tab, for visual
 * language of things within a drawer spread out in front of you"): a small
 * tab on its top edge, the tile beneath it.
 */
@Composable
fun FolderTabbed(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val tab = androidx.compose.ui.graphics.lerp(MaterialTheme.colorScheme.surfaceVariant, MaterialTheme.colorScheme.onSurface, 0.22f)
    Box(modifier) {
        androidx.compose.foundation.Canvas(Modifier.fillMaxWidth().height(10.dp)) {
            val w = minOf(size.width * 0.34f, 44.dp.toPx())
            drawRoundRect(
                color = tab,
                topLeft = androidx.compose.ui.geometry.Offset(10.dp.toPx(), 0f),
                size = androidx.compose.ui.geometry.Size(w, size.height),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(4.dp.toPx(), 4.dp.toPx()),
            )
        }
        Box(Modifier.fillMaxSize().padding(top = 5.dp)) { content() }
    }
}

/** A drawer's front page: its contents by name (List, the original) or as
 *  tiny tiles (Icons). Stored in the panel's displayConfig. */
const val FRONT_STYLE_KEY = "frontStyle"
const val FRONT_STYLE_LIST = "list"
const val FRONT_STYLE_ICONS = "icons"

@Composable
internal fun CompoundFrontFace(
    panelWithMetrics: PanelWithContent,
    displayConfig   : String,
    onLongPress     : () -> Unit,
    onTap           : () -> Unit = {},
    modifier        : Modifier = Modifier,
) {
    val frontNumericMode = remember(displayConfig) {
        try { JSONObject(displayConfig).optString("frontNumericMode", "none") }
        catch (_: Exception) { "none" }
    }
    val frontStyle = remember(displayConfig) {
        try { JSONObject(displayConfig).optString(FRONT_STYLE_KEY, FRONT_STYLE_LIST) }
        catch (_: Exception) { FRONT_STYLE_LIST }
    }
    val metrics       = panelWithMetrics.metrics
    val satisfiedCount = panelWithMetrics.metricSatisfied.values.count { it }
    val total         = metrics.size

    val numericMetrics = metrics.filter {
        it.inputType == PanelInputType.NUMERIC || it.inputType == PanelInputType.INTEGER
    }
    val allIntegerMetrics = numericMetrics.isNotEmpty() && numericMetrics.all { it.inputType == PanelInputType.INTEGER }
    // ONE VALUE PER MEMBER, the one its own tile shows, for both modes (audit, 2026-12-07). A member that adds up
    // gives its period total (0 when nothing happened); a member whose value HOLDS gives that value, or nothing
    // when it has none. Sum used to add up every entry of a holding member (two weigh-ins of 72 made 144) while
    // average took its latest, and average counted a member with no value as 0 (6, 8 and nothing read 4.7).
    val memberValues: List<Double> = numericMetrics.mapNotNull { m ->
        val mAccum = try { JSONObject(m.config ?: "{}").optBoolean("accumulate", m.inputType == PanelInputType.INTEGER) } catch (_: Exception) { m.inputType == PanelInputType.INTEGER }
        if (mAccum) panelWithMetrics.periodTotals[m.id] ?: 0.0
        else panelWithMetrics.latestEntries[m.id]?.let { it.valueNumeric ?: it.valueInt?.toDouble() }
    }
    val numericAggregate: Double? = when {
        numericMetrics.isEmpty() -> null
        frontNumericMode == "sum" -> memberValues.sum()
        frontNumericMode == "average" -> memberValues.takeIf { it.isNotEmpty() }?.average()
        else -> null
    }

    val satisfiedColor = remember(displayConfig) {
        try { parseColorOrDefault(JSONObject(displayConfig).optString("colorHex", ""), AmberGlow) }
        catch (_: Exception) { AmberGlow }
    }
    val partialIllumination = remember(displayConfig) {
        try { JSONObject(displayConfig).optBoolean("partialIllumination", true) }
        catch (_: Exception) { true }
    }
    // The tile's own look (docs/TILE_COLOUR_CHANNELS.md): null on every
    // compound tile whose person never set one, which is drawn as always.
    val ownLook = panelWithMetrics.tileLook
    val ownFill = ownLook?.fill?.let { TileFillLook(it, com.eumeter.ui.theme.TileGround.unlit) }
    val bgColor by animateColorAsState(
        targetValue   = compoundTileColor(ownLook, own = satisfiedColor, unlit = com.eumeter.ui.theme.TileGround.unlit, plain = compoundPlainColor(
            partialIllumination, panelWithMetrics.compoundSatisfied, panelWithMetrics.compoundActiveThisPeriod,
            unlit = com.eumeter.ui.theme.TileGround.unlit, own = satisfiedColor,
        )),
        animationSpec = tween(300),
        label         = "compound_front_bg",
    )
    val contentColor = contrastingContentColor(bgColor)

    // PRESS CUE (Mouse dialect only — see BooleanPanelContent): the folder
    // overlay can only open after the double-click window settles, so the
    // click acknowledges itself on the DOWN instead of leaving a still panel.
    val frontPressCue = LocalPointerDialect.current == PointerDialect.Mouse
    var frontPressed by remember { mutableStateOf(false) }
    val frontHost = com.eumeter.ui.widget.LocalWidgetHost.current
    val drawerToFront = LocalDrawerToFront.current

    CompoundTileSurface(
        color    = bgColor,
        fill     = ownFill,
        modifier = modifier.fillMaxSize()
            .panelGestures(key = panelWithMetrics.panel.id to "front") { event ->
                if (frontPressCue) frontPressed = event is PanelGestureEvent.Down
                when (event) {
                    is PanelGestureEvent.Tap      -> onTap()
                    // Inside a closed drawer: back to its front (DrawerFront).
                    is PanelGestureEvent.DoubleTap -> drawerToFront?.invoke()
                    is PanelGestureEvent.EditMode -> onLongPress()
                    else                          -> Unit
                }
            },
    ) {
        // THE TINY FACE (Jim, 2026-10-29: "tiny drawers like 1x1 shouldn't
        // just get 3 dots … a grid of tiny tiny elements of what's inside"):
        // a one-row or one-column drawer has no room for a name, so it shows
        // what it holds — one small mark per item, lit as that item is.
        // THE DRAWER'S OWN ICON, when one is picked, is its front (Jim,
        // 2026-10-31: the front panel showing the picked icon is the intent).
        val frontIcon = remember(displayConfig) { PanelIcon.of(displayConfig) }
        // ONLY REALLY SMALL IN BOTH DIRECTIONS (Jim, 2026-11-08: a drawer
        // "set to names … still wide, even if one tall, can show its name
        // and scrollable like normal"): a List drawer keeps its name and
        // rows down to 1×1, where nothing fits and it shows a list mark
        // instead of the mini grid. An Icons drawer still drops its name on
        // any one-row or one-column face — the tiny tiles are its point.
        val span1 = panelWithMetrics.panel.gridColSpan == 1 && panelWithMetrics.panel.gridRowSpan == 1
        val oneLine = panelWithMetrics.panel.gridColSpan == 1 || panelWithMetrics.panel.gridRowSpan == 1
        if (span1 || (oneLine && frontStyle == FRONT_STYLE_ICONS)) {
            androidx.compose.foundation.layout.BoxWithConstraints(
                Modifier.fillMaxSize().padding(4.dp), contentAlignment = Alignment.Center,
            ) {
                when {
                    frontIcon.hasGlyph -> PanelGlyph(frontIcon, size = minOf(maxWidth, maxHeight) * 0.7f, tint = contentColor)
                    frontStyle == FRONT_STYLE_LIST -> androidx.compose.material3.Icon(
                        androidx.compose.material.icons.Icons.AutoMirrored.Outlined.ViewList,
                        contentDescription = null, tint = contentColor,
                        modifier = Modifier.size(minOf(maxWidth, maxHeight) * 0.6f),
                    )
                    else -> MiniContentsGrid(panelWithMetrics, contentColor, Modifier.fillMaxSize())
                }
            }
            return@CompoundTileSurface
        }
        // THE ICONS PAGE (Jim, 2026-10-30: the front page as a "name list
        // (current behaviour) or mini icon grid"): the drawer's name over
        // tiny versions of what it holds.
        if (frontStyle == FRONT_STYLE_ICONS) {
            Column(Modifier.fillMaxSize().padding(horizontal = 10.dp, vertical = 8.dp)) {
                val name = remember(panelWithMetrics.panel.displayConfig) {
                    runCatching { JSONObject(panelWithMetrics.panel.displayConfig).optString("panelName", "") }.getOrDefault("")
                }.ifBlank { "Drawer" }
                PanelName(
                    text = name, style = MaterialTheme.typography.titleSmall, color = contentColor,
                    displayConfig = displayConfig, maxLines = 1,
                )
                Spacer(Modifier.height(6.dp))
                MiniContentsGrid(panelWithMetrics, contentColor, Modifier.fillMaxWidth().weight(1f), maxCell = 44.dp)
            }
            return@CompoundTileSurface
        }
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
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                // 4dp row rhythm — the compact spacing the summary face had
                // originally; the restyle briefly loosened it and it read worse.
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                val panelName = try {
                    JSONObject(panelWithMetrics.panel.displayConfig).optString("panelName", "")
                } catch (_: Exception) { "" }
                // No name, but an icon: the icon on its own.
                if (panelName.isBlank() && frontIcon.hasGlyph) {
                    PanelGlyph(frontIcon, size = 22.dp, tint = contentColor, modifier = Modifier.padding(bottom = 2.dp))
                }
                if (panelName.isNotBlank()) {
                    // The power-user overrides, when a panel has any — see
                    // PanelTextStyle. Absent by default, so an untouched
                    // panel draws exactly as it always did.
                    val ts = PanelTextStyle.of(panelWithMetrics.panel.displayConfig)
                    PanelName(
                        text = panelName,
                        style = ts.applyTo(
                            MaterialTheme.typography.labelMedium
                                .copy(fontWeight = FontWeight.SemiBold),
                            contentColor,
                        ),
                        displayConfig = panelWithMetrics.panel.displayConfig,
                        maxLines = 2,
                        modifier = Modifier.padding(bottom = 2.dp)
                    )
                }
                if (numericAggregate != null) {
                    // Headline number, quiet unit-style label — the panel leads
                    // with its data, not with the word "Sum".
                    Row(verticalAlignment = Alignment.Bottom) {
                        Text(
                            text       = if (allIntegerMetrics && frontNumericMode != "average") Math.round(numericAggregate).toString() else formatCompoundValue(numericAggregate, if (frontNumericMode == "average") 2 else 4),
                            style      = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color      = contentColor,
                        )
                        Text(
                            text     = if (frontNumericMode == "average") " avg" else " total",
                            style    = MaterialTheme.typography.labelSmall,
                            color    = contentColor.copy(alpha = 0.6f),
                            modifier = Modifier.padding(bottom = 2.dp),
                        )
                    }
                }
                metrics.forEach { metric ->
                    val entry    = panelWithMetrics.latestEntries[metric.id]
                    val isAccum  = try { JSONObject(metric.config ?: "{}").optBoolean("accumulate", metric.inputType == PanelInputType.INTEGER) } catch (_: Exception) { metric.inputType == PanelInputType.INTEGER }
                    val isBool    = metric.inputType == PanelInputType.BOOLEAN
                    val boolEntry = if (isBool) entry?.valueBool else null
                    val valueStr: String? = if (isAccum) {
                        val total = panelWithMetrics.periodTotals[metric.id]
                        if (total != null) {
                            if (metric.inputType == PanelInputType.INTEGER) Math.round(total).toString()
                            else formatCompoundValue(total)
                        } else null
                    } else {
                        compoundFrontValueStr(entry, metric.inputType, panelWithMetrics.periodTotals[metric.id])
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
                            color    = contentColor.copy(alpha = 0.65f),
                            // Compound-panel rows must be equal height: exactly
                            // one line per metric/child panel, always. (Wrapping
                            // applies only to a metric's own full panel.)
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f).padding(end = 6.dp),
                        )
                        // An app's row carries its notification dot, as the
                        // panel does (Jim, 2026-10-29).
                        val widgetNotif = metric.inputType == PanelInputType.WIDGET &&
                            com.eumeter.ui.widget.WidgetSpec.parse(metric.config)?.let { it.dot && frontHost?.hasNotification(it) == true } == true
                        if (widgetNotif) RowNotificationOrb()
                        else if (showValue) {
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
                                        .size(8.dp)
                                        .clip(androidx.compose.foundation.shape.CircleShape)
                                        .background(dotColor),
                                )
                            } else if (!isBool && valueStr != null) {
                                Text(
                                    text       = valueStr,
                                    style      = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Medium,
                                    color      = contentColor,
                                    maxLines   = 1,
                                    overflow   = TextOverflow.Ellipsis,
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
                    }.ifBlank {
                        com.eumeter.ui.util.groupLabel(childPwm.metrics) ?: if (runCatching {
                                JSONObject(childPwm.panel.displayConfig)
                                    .optLong("roomDoorFor", -1L) > 0
                            }.getOrDefault(false)
                        ) "Room" else if (runCatching {
                                JSONObject(childPwm.panel.displayConfig)
                                    .optString("drawerDoorFor", "").isNotBlank()
                            }.getOrDefault(false)
                        ) "Drawer" else "Drawer"
                    }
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
                            val childIsAccum = try { JSONObject(childMetric.config ?: "{}").optBoolean("accumulate", childMetric.inputType == PanelInputType.INTEGER) } catch (_: Exception) { childMetric.inputType == PanelInputType.INTEGER }
                            val childIsBool  = childMetric.inputType == PanelInputType.BOOLEAN
                            val childBool    = if (childIsBool) childEntry?.valueBool else null
                            val childValue: String? = if (childIsAccum) {
                                val t = childPwm.periodTotals[childMetric.id]
                                if (t != null) {
                                    if (childMetric.inputType == PanelInputType.INTEGER) Math.round(t).toString()
                                    else formatCompoundValue(t)
                                } else null
                            } else {
                                compoundFrontValueStr(childEntry, childMetric.inputType, childPwm.periodTotals[childMetric.id])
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
                                val childWidgetNotif = childMetric.inputType == PanelInputType.WIDGET &&
                                    com.eumeter.ui.widget.WidgetSpec.parse(childMetric.config)?.let { it.dot && frontHost?.hasNotification(it) == true } == true
                                if (childWidgetNotif) RowNotificationOrb()
                                else if (childShowValue) {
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
                            }.ifBlank { com.eumeter.ui.util.groupLabel(grandPwm.metrics) ?: "Drawer" }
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
            // Overflow fade — hints that more rows exist below. (Not over a
            // bar: the body under it is then two colours, and one fade would smear them.)
            if (ownFill == null && scrollState.value < scrollState.maxValue) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth()
                        .height(36.dp)
                        .background(Brush.verticalGradient(listOf(Color.Transparent, bgColor))),
                )
            }
            val cueAlpha by pressCueAlpha(frontPressed)
            if (cueAlpha > 0f) {
                Box(Modifier.fillMaxSize().background(contentColor.copy(alpha = cueAlpha)))
            }
        }
    }
}

@Composable
internal fun SingleMetricPanel(
    metric: PanelMetric,
    latestEntry: PanelEntry?,
    displayConfig: String,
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
    onStringEntry: ((metricId: Long, label: String) -> Unit)? = null,
    alarmRing     : PendingFire? = null,
    onAlarmRespond: () -> Unit = {},
    onAlarmDismiss: () -> Unit = {},
    onAlarmToggle : () -> Unit = {},
    onAlarmSnooze : (minutes: Int) -> Unit = {},
    onAlarmSetTime: ((time: String) -> Unit)? = null,
    onLogDuration : (metricId: Long, secs: Long) -> Unit = { _, _ -> },
    onViewData    : () -> Unit = {},
    goalSatisfied    : Boolean? = null,
    activeThisPeriod : Boolean = true,
    /** Rendered goal saturation [0,1] with DIM_FACTOR already applied. Non-null iff a goal is
     *  configured. Threaded down to each panel content composable for continuous colour lerp. */
    goalSaturation   : Float? = null,
    /** The goal's progress without the dim, where the colour is dimmed: for a face that prints the level (2026-12-08). */
    goalProgress     : Float? = null,
    /** The tile's fill, when its person turned one on (docs/TILE_COLOUR_CHANNELS.md). */
    fill             : com.eumeter.ui.model.TileFill? = null,
    onOpenNote: (metricId: Long) -> Unit = {},
    /** A tap on a reminder panel: open its manager (the set behind the door). */
    onOpenReminders: (metricId: Long) -> Unit = {},
    onToggleTodo: (metricId: Long, lineIndex: Int) -> Unit = { _, _ -> },
    onToggleReminder: (metricId: Long, index: Int) -> Unit = { _, _ -> },
    onTakeSurvey: (surveyId: Long) -> Unit = {},
    /** The panel is one cell of the grid (a widget's one-cell face is all icon). */
    singleCell: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val fillLook = fill?.let { TileFillLook(it, metric.incompleteColor()) }
    androidx.compose.runtime.CompositionLocalProvider(LocalTileFill provides fillLook) {
    BoxWithConstraints(modifier = modifier) {
    when (metric.inputType) {
        PanelInputType.BOOLEAN ->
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
                onViewData       = onViewData,
                modifier         = modifier,
            )

        PanelInputType.NUMERIC -> {
            NumericPanelContent(
                    metric           = metric,
                    latestEntry      = latestEntry,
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
                    onViewData    = onViewData,
                    modifier      = modifier,
                )
        }

        // Duration: how long something took, typed in.
        PanelInputType.DURATION ->
            DurationPanelContent(
                metric         = metric,
                displayConfig  = displayConfig,
                recentlyLogged = recentlyLogged,
                latestEntry    = latestEntry,
                periodTotal    = periodTotal,
                onLongPress    = onLongPress,
                onLogDuration  = { secs -> onLogDuration(metric.id, secs) },
                onViewData     = onViewData,
                modifier       = modifier,
            )

        // Timer: a countdown or a stopwatch; each run is a row. Its runs and
        // controls come from LocalTimerHost, not through these parameters.
        PanelInputType.TIMER ->
            TimerPanelContent(
                metric         = metric,
                displayConfig  = displayConfig,
                recentlyLogged = recentlyLogged,
                latestEntry    = latestEntry,
                onLongPress    = onLongPress,
                onViewData     = onViewData,
                modifier       = modifier,
            )

        // Alarm: rings on schedule; the rings, offs, snoozes and misses ARE the data.
        PanelInputType.ALARM ->
            AlarmPanelContent(
                metric          = metric,
                alarmRing       = alarmRing,
                displayConfig   = displayConfig,
                recentlyLogged  = recentlyLogged,
                latestEntry     = latestEntry,
                onRespond       = onAlarmRespond,
                onDismissMissed = onAlarmDismiss,
                onToggle        = onAlarmToggle,
                onSnooze        = onAlarmSnooze,
                onSetTime       = onAlarmSetTime,
                onViewData      = onViewData,
                onLongPress     = onLongPress,
                modifier        = modifier,
            )

        PanelInputType.REMINDER ->
            ReminderPanelContent(
                metric         = metric,
                displayConfig  = displayConfig,
                recentlyLogged = recentlyLogged,
                onToggleItem   = { index -> onToggleReminder(metric.id, index) },
                onOpenManager  = { onOpenReminders(metric.id) },
                onViewData     = onViewData,
                onLongPress    = onLongPress,
                modifier       = modifier,
            )

        PanelInputType.INTEGER -> {
            IntegerPanelContent(
                    metric             = metric,
                    latestEntry        = latestEntry,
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
                    onViewData    = onViewData,
                    modifier      = modifier,
                )
        }

        PanelInputType.STRING ->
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
                onViewData     = onViewData,
                onRequestInput = onStringEntry?.let { host -> { host(metric.id, metric.label()) } },
                modifier       = modifier,
            )

        PanelInputType.MULTIPLE_CHOICE ->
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
                onViewData     = onViewData,
                modifier       = modifier,
            )

        PanelInputType.SURVEY ->
            SurveyPanelContent(
                metric           = metric,
                displayConfig    = displayConfig,
                recentlyLogged   = recentlyLogged,
                goalSaturation   = goalSaturation,
                activeThisPeriod = activeThisPeriod,
                onOpenSurvey     = { metric.surveyId?.let(onTakeSurvey) },
                onLongPress      = onLongPress,
                onViewData       = onViewData,
                modifier         = modifier,
            )

        PanelInputType.SPACER -> {}
        PanelInputType.WIDGET ->
            // A tile that only shows (WidgetKind.INFO) has a face of its own: no icon, no tap.
            if (isInfoTile(metric.config)) InfoTileContent(
                metric = metric, displayConfig = displayConfig, goalSaturation = goalSaturation,
                onLongPress = onLongPress, modifier = modifier, goalProgress = goalProgress,
            ) else WidgetPanelContent(
                metric = metric, displayConfig = displayConfig, onLongPress = onLongPress, modifier = modifier,
                single = singleCell, periodTotal = periodTotal,
            )
        // ROOM metrics never exist — door panels are metric-less (see top of PanelCard).
        PanelInputType.ROOM   -> {}

        PanelInputType.NOTE ->
            NotePanelContent(
                metric      = metric,
                latestEntry = latestEntry,
                displayConfig = displayConfig,
                goalSaturation = goalSaturation,
                onOpenNote  = { onOpenNote(metric.id) },
                onLongPress = onLongPress,
                onViewData  = onViewData,
                modifier    = modifier,
            )

        PanelInputType.TODO ->
            TodoPanelContent(
                metric         = metric,
                latestEntry    = latestEntry,
                goalSaturation = goalSaturation,
                onToggleTask   = onToggleTodo,
                onOpenTodo     = { onOpenNote(metric.id) },
                onLongPress    = onLongPress,
                onViewData     = onViewData,
                modifier       = modifier,
            )
    }
    }
    }
}

// The value itself ("%.1f" showed 0.04 as "0.0": 2026-12-08). [decimals] is fewer for a figure that was
// worked out and never entered (an average), whose decimals run on.
private fun formatCompoundValue(v: Double, decimals: Int = 4): String = com.eumeter.ui.data.shownNumber(v, decimals)

// A LENGTH OF TIME IS WRITTEN AS ONE (2026-12-08, second pass). A duration's row on a compound face printed its
// seconds as a bare number ("3725" beside a tile of its own reading 1:02:05), and only the last one logged where
// its tile leads with the period's total; a timer's row printed the seconds of its last run the same way.
internal fun compoundFrontValueStr(entry: PanelEntry?, type: PanelInputType? = null, periodTotal: Double? = null): String? = when {
    // what the duration's own tile leads with (DurationPanelContent): the period's total when there is one, else the last
    type == PanelInputType.DURATION ->
        (periodTotal?.toLong()?.takeIf { it > 0L } ?: entry?.let { it.valueInt ?: it.valueNumeric?.toLong() })
            ?.let { com.eumeter.ui.time.formatDurationSecs(it) }
    // a timer's row is its last run, as a length
    type == PanelInputType.TIMER && entry?.valueInt != null -> com.eumeter.ui.time.formatTimerClock(entry.valueInt)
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



/**
 * An app's notification orb in a drawer's list row: it takes the room of
 * the row's ordinary 8 dp dot and no more — the orb is PAINTED past that
 * slot, glowing onto its neighbours, so a row with a notification is
 * exactly as tall as one without (Jim, 2026-10-30).
 */
@Composable
private fun RowNotificationOrb() {
    Box(
        Modifier
            .size(8.dp)
            .drawBehind { drawNotificationOrb(center, 11.dp.toPx()) },
    )
}
