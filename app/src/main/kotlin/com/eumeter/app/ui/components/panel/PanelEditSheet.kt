package com.eumeter.app.ui.components.panel

import com.eumeter.look.EuLabel
import androidx.compose.ui.text.style.TextOverflow
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.IconButton
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import com.eumeter.look.EuSwitch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.eumeter.app.ui.toPanelWithContent
import com.eumeter.app.domain.model.Metric
import com.eumeter.app.domain.model.Panel
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.Surface
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.draw.scale
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import com.eumeter.app.ui.components.pulse.internal.HueFieldCanvas
import com.eumeter.app.ui.components.pulse.internal.computeArcAngles
import com.eumeter.app.ui.components.pulse.internal.hueArcColorAt
import com.eumeter.app.ui.components.pulse.internal.hueArcContains
import com.eumeter.app.ui.screens.manage.SegmentedSelector
import com.eumeter.ui.util.COLOUR_PRESETS
import com.eumeter.app.ui.label
import com.eumeter.ui.util.parseColorOrDefault
import com.eumeter.app.domain.model.PanelWithMetrics
import com.eumeter.ui.model.SatRule
import org.json.JSONObject

// Preset swatches shown in the color section — shared with ManageScreen via
// ui/util/ColorUtils.kt. Kept as a private alias so existing references in
// this file (FavouriteColoursRow.presets, hex-in-set checks) keep reading.
private val COLOR_SWATCHES: List<String?> = COLOUR_PRESETS

/**
 * Bottom sheet shown when the user long-presses a panel.
 * Covers: size (colSpan × rowSpan), compound metrics, display options.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun PanelEditSheet(
    panelWithMetrics: PanelWithMetrics,
    allMetrics: List<Metric>,       // all non-archived metrics for compound picker
    onDismiss: () -> Unit,
    onSizeChange: (colSpan: Int, rowSpan: Int) -> Unit,
    onMetricsChange: (List<Long>) -> Unit,
    onDisplayConfigChange: (String) -> Unit,
    onDelete: () -> Unit,
    onDuplicate: (() -> Unit)? = null,
    onEditMetric: (Long) -> Unit,
) {
    val panel = panelWithMetrics.panel

    // Parse existing displayConfig
    val cfg = remember(panel.displayConfig) {
        try { JSONObject(panel.displayConfig) } catch (_: Exception) { JSONObject() }
    }

    val isSpacerPanel = panelWithMetrics.metrics.isEmpty() && cfg.optBoolean("spacer", false)
    // A WIDGET has no goal and no data; its settings are what it opens and
    // how it shows, plus the panel's colour.
    val widgetMetric = panelWithMetrics.metrics.singleOrNull()
        ?.takeIf { it.inputType == com.eumeter.app.domain.model.Metric.InputType.WIDGET }
    val isWidgetPanel = widgetMetric != null

    var colSpan by remember { mutableStateOf(panel.gridColSpan) }
    var rowSpan by remember { mutableStateOf(panel.gridRowSpan) }
    // Ordered list — preserves compound panel display order.
    var selectedMetricIds by remember {
        mutableStateOf(panelWithMetrics.metrics.map { it.id })
    }
    var colorHex       by remember { mutableStateOf<String?>(
        if (isSpacerPanel) cfg.optString("spacerColor").ifBlank { null }
        else cfg.optString("colorHex").ifBlank { null }
    ) }
    var valueMode      by remember { mutableStateOf(cfg.optString("valueMode", "latest")) }

    // Full period config — matches metric creation screen format
    // Read new resetMode key first; fall back to legacy periodMode for old panel data.
    // Support both old chip labels ("daily"/"weekly") and canonical "fixed"/"rolling"/"none".
    val cfgPeriodModeRaw = cfg.optString("resetMode", "").ifEmpty { cfg.optString("periodMode", "fixed") }
    val initPeriodMode2 = when (cfgPeriodModeRaw) {
        "fixed", "daily", "weekly" -> "fixed"
        "never", "none"           -> "none"
        else                       -> "rolling"
    }
    val cfgPeriodHoursD = cfg.optDouble("periodHours", 24.0)
    val initPeriodValue = when {
        cfgPeriodHoursD > 0 && cfgPeriodHoursD < 1.0 -> "${(cfgPeriodHoursD * 60.0 + 0.5).toInt().coerceAtLeast(1)}"
        cfgPeriodHoursD >= 24.0 && cfgPeriodHoursD % 24.0 < 0.01 -> "${(cfgPeriodHoursD / 24.0).toInt()}"
        else -> "${cfgPeriodHoursD.toInt().coerceAtLeast(1)}"
    }
    val initPeriodUnit = when {
        cfgPeriodHoursD > 0 && cfgPeriodHoursD < 1.0 -> "minutes"
        cfgPeriodHoursD >= 24.0 && cfgPeriodHoursD % 24.0 < 0.01 -> "days"
        else -> "hours"
    }
    // Parse anchor → fixedPeriodType + fixedPeriodTime + weekdays / days-of-month
    val cfgAnchorRaw = when (cfgPeriodModeRaw) {
        "daily"  -> cfg.optString("periodResetAnchor", "04:00").ifBlank { "04:00" }
        "weekly" -> cfg.optString("periodResetAnchor", "MON 04:00").ifBlank { "MON 04:00" }
        else     -> cfg.optString("periodResetAnchor", "04:00")
    }
    val anchorParts = cfgAnchorRaw.trim().split(" ")
    val initFixedType: String; val initFixedTime: String
    val initFixedWeekdays: List<String>; val initFixedDaysOfMonth: List<Int>
    if (anchorParts.size >= 2) {
        val dp = anchorParts[0]; initFixedTime = anchorParts[1]
        if (dp.any { it.isLetter() }) {
            initFixedType = "weekly"
            initFixedWeekdays = dp.split(",").map { it.trim().uppercase() }.filter { it.isNotBlank() }
            initFixedDaysOfMonth = listOf(1)
        } else {
            initFixedType = "monthly"
            initFixedWeekdays = listOf("MON")
            initFixedDaysOfMonth = dp.split(",").mapNotNull { it.trim().toIntOrNull() }.ifEmpty { listOf(1) }
        }
    } else {
        initFixedType = when (cfgPeriodModeRaw) { "weekly" -> "weekly"; else -> "daily" }
        initFixedTime = cfgAnchorRaw.ifBlank { "04:00" }
        initFixedWeekdays = listOf("MON"); initFixedDaysOfMonth = listOf(1)
    }
    var periodMode2          by remember { mutableStateOf(initPeriodMode2) }
    var periodValue2         by remember { mutableStateOf(initPeriodValue) }
    var periodUnit2          by remember { mutableStateOf(initPeriodUnit) }
    var fixedPeriodType2     by remember { mutableStateOf(initFixedType) }
    var fixedPeriodTime2     by remember { mutableStateOf(initFixedTime) }
    var fixedPeriodWeekdays2    by remember { mutableStateOf(initFixedWeekdays) }
    var fixedPeriodDaysOfMonth2 by remember { mutableStateOf(initFixedDaysOfMonth) }

    val isCompound by remember { derivedStateOf { selectedMetricIds.size > 1 } }
    var panelName        by remember { mutableStateOf(cfg.optString("panelName", "")) }
    var showFrontPage    by remember { mutableStateOf(cfg.optBoolean("showFrontPage", true)) }
    var satisfactionMode by remember { mutableStateOf(cfg.optString("satisfactionMode", "all")) }
    var satisfactionRule by remember {
        mutableStateOf(
            if (cfg.has("satisfactionRule"))
                SatRule.fromJson(cfg.getJSONObject("satisfactionRule"))
                    ?.let { it as? SatRule.Group }
                    ?: SatRule.defaultFor(selectedMetricIds)
            else
                SatRule.defaultFor(selectedMetricIds)
        )
    }
    var frontNumericMode by remember { mutableStateOf(cfg.optString("frontNumericMode", "none")) }
    var frontStyle       by remember { mutableStateOf(cfg.optString(com.eumeter.ui.panel.FRONT_STYLE_KEY, com.eumeter.ui.panel.FRONT_STYLE_LIST)) }
    var partialIllumination by remember { mutableStateOf(cfg.optBoolean("partialIllumination", true)) }
    // THE PANEL'S ICON (PanelIcon): a glyph beside or instead of the name.
    var icon by remember { mutableStateOf(com.eumeter.ui.panel.PanelIcon.of(cfg)) }

    val hasNumericOrInteger = panelWithMetrics.metrics.any {
        it.inputType == Metric.InputType.NUMERIC || it.inputType == Metric.InputType.INTEGER
    }
    val hasBoolean = panelWithMetrics.metrics.any { it.inputType == Metric.InputType.BOOLEAN }

    // Hue arc state — tap mode (huePanelOpen) + drag mode (isHueDragActive), matching PulseOverlay
    val density          = LocalDensity.current
    var hueActiveFor     by remember { mutableStateOf<String?>(null) }   // "panel" | "false"
    var huePanelOpen     by remember { mutableStateOf(false) }           // tap mode: arc stays open
    var isHueDragActive  by remember { mutableStateOf(false) }           // drag mode: arc follows finger
    var hueAnchor        by remember { mutableStateOf(Offset.Zero) }     // swatch centre, box-local
    var hueDragOffset    by remember { mutableStateOf(Offset.Zero) }     // drag-mode offset from anchor
    var hueTapPreviewPos by remember { mutableStateOf(Offset.Zero) }     // tap-mode preview position
    // Persisted preview position per swatch — restored on re-open so the existing
    // choice is indicated. Same pattern as PulseOverlay.lastHueTapPos.
    var lastPanelHueTapPos by remember { mutableStateOf(Offset.Zero) }
    var colorSwatchPos   by remember { mutableStateOf(Offset.Zero) }
    var containerRootPos by remember { mutableStateOf(Offset.Zero) }
    var containerWidthPx by remember { mutableStateOf(0f) }
    val hueInnerR        = with(density) { 40.dp.toPx() }
    val arcMarginPx      = with(density) { 6.dp.toPx() }
    val hueOuterR        = if (hueAnchor == Offset.Zero || containerWidthPx == 0f)
        with(density) { 260.dp.toPx() }
    else
        (hueAnchor.x - arcMarginPx).coerceAtLeast(with(density) { 200.dp.toPx() })
    val arcAngles        = if (hueAnchor == Offset.Zero || containerWidthPx == 0f)
        200f to 140f
    else
        computeArcAngles(hueAnchor.x, containerWidthPx, hueOuterR, arcMarginPx)
    val arcStartDeg      = arcAngles.first
    val arcSweepDeg      = arcAngles.second
    val hueThumbScreen   = hueAnchor + hueDragOffset
    val hueThumbInsideArc = isHueDragActive &&
        hueArcContains(hueThumbScreen, hueAnchor, hueInnerR, hueOuterR, arcStartDeg, arcSweepDeg)
    var lastHueArcColor  by remember { mutableStateOf(Color.Gray) }
    val hueThumbColor    = when {
        hueThumbInsideArc              ->
            hueArcColorAt(hueThumbScreen, hueAnchor, hueInnerR, hueOuterR, arcStartDeg, arcSweepDeg)
        hueTapPreviewPos != Offset.Zero ->
            hueArcColorAt(hueTapPreviewPos, hueAnchor, hueInnerR, hueOuterR, arcStartDeg, arcSweepDeg)
        else                           -> lastHueArcColor
    }
    SideEffect { if (hueThumbInsideArc || hueTapPreviewPos != Offset.Zero) lastHueArcColor = hueThumbColor }

    // Background tint + cancel button geometry (matching PulseOverlay)
    val fadeFullPx        = with(density) { 30.dp.toPx() }
    val hueDist           = kotlin.math.sqrt((hueDragOffset.x * hueDragOffset.x + hueDragOffset.y * hueDragOffset.y).toDouble()).toFloat()
    val hueFieldAlpha     = when {
        huePanelOpen    -> 1f
        isHueDragActive -> (hueDist / fadeFullPx).coerceIn(0f, 1f)
        else            -> 0f
    }
    val cancelButtonSizeDp = 64.dp
    val cancelButtonSizePx = with(density) { cancelButtonSizeDp.toPx() }
    val cancelGapPx        = with(density) { 24.dp.toPx() }
    val cancelHitPaddingPx = with(density) { 8.dp.toPx() }
    val cancelHitRadiusPx  = cancelButtonSizePx / 2f + cancelHitPaddingPx
    fun cancelCenter(anchor: Offset): Offset = Offset(
        anchor.x,
        anchor.y - hueOuterR - cancelGapPx - cancelButtonSizePx / 2f,
    )
    fun isOverCancel(pos: Offset, anchor: Offset): Boolean {
        if (pos == Offset.Zero || anchor == Offset.Zero) return false
        val c  = cancelCenter(anchor)
        val dx = pos.x - c.x
        val dy = pos.y - c.y
        return dx * dx + dy * dy <= cancelHitRadiusPx * cancelHitRadiusPx
    }

    // Live commit helpers: push every change immediately so the user sees the panel
    // update behind the sheet and changes can't be lost via unexpected dismissal.
    fun pushDisplayConfig() {
        if (isSpacerPanel) {
            val out = JSONObject()
            out.put("spacer", true)
            colorHex?.let { out.put("spacerColor", it) }
            onDisplayConfigChange(out.toString())
            return
        }
        // ONLY THIS SHEET'S OWN KEYS are rewritten; everything else the
        // panel carries rides through (2026-10-31: "the number of columns i
        // keep setting … keeps getting reset" — a fresh JSONObject here threw
        // away the drawer's inner grid, its drawer flag, door targets, every
        // key another screen owns). The desktop dialog already worked so.
        val out = runCatching { JSONObject(cfg.toString()) }.getOrDefault(JSONObject())
        listOf(
            "colorHex", "valueMode", "resetMode", "periodHours", "periodResetAnchor", "periodMode",
            "satisfactionMode", "satisfactionRule", "panelName", "showFrontPage",
            "frontNumericMode", com.eumeter.ui.panel.FRONT_STYLE_KEY, "partialIllumination", "textStyle", "icon",
        ).forEach { out.remove(it) }
        colorHex?.let { out.put("colorHex", it) }
        out.put("valueMode", valueMode)
        // Period — new schema (resetMode = "rolling"/"fixed"/"none")
        out.put("resetMode", periodMode2)
        when (periodMode2) {
            "rolling" -> {
                periodValue2.toDoubleOrNull()?.let { v ->
                    val h = when (periodUnit2) {
                        "minutes" -> v / 60.0
                        "days"    -> v * 24.0
                        else      -> v
                    }
                    out.put("periodHours", h)
                }
            }
            "fixed" -> {
                val anchor = when (fixedPeriodType2) {
                    "weekly"  -> "${fixedPeriodWeekdays2.sorted().joinToString(",")} $fixedPeriodTime2"
                    "monthly" -> "${fixedPeriodDaysOfMonth2.sorted().joinToString(",")} $fixedPeriodTime2"
                    else      -> fixedPeriodTime2
                }
                out.put("periodResetAnchor", anchor)
            }
            // "none" → no window; cumulative total at read.
        }
        if (satisfactionMode != "all") out.put("satisfactionMode", satisfactionMode)
        if (isCompound) {
            if (panelName.isNotBlank()) out.put("panelName", panelName.trim())
            if (satisfactionMode == "custom") out.put("satisfactionRule", satisfactionRule.toJson())
            out.put("showFrontPage", showFrontPage)
            if (frontNumericMode != "none") out.put("frontNumericMode", frontNumericMode)
            if (frontStyle == com.eumeter.ui.panel.FRONT_STYLE_ICONS) out.put(com.eumeter.ui.panel.FRONT_STYLE_KEY, frontStyle)
            else out.remove(com.eumeter.ui.panel.FRONT_STYLE_KEY)
            if (!partialIllumination) out.put("partialIllumination", false)
        }
        // Keys set elsewhere ride through untouched: the desktop's text
        // styling (this sheet does not model it), and the panel's icon.
        cfg.optJSONObject("textStyle")?.let { out.put("textStyle", it) }
        if (!icon.isDefault) out.put("icon", icon.toJson())
        onDisplayConfigChange(out.toString())
    }
    fun pushSize() {
        onSizeChange(colSpan, rowSpan)
    }
    fun pushMetrics() {
        onMetricsChange(selectedMetricIds)
    }

    // Inline bottom-aligned sheet (NOT a Material3 ModalBottomSheet, which
    // would render in its own Android Window and obstruct the always-visible
    // pulse/note/hue buttons living in the root-level PulseOverlay). Scrim
    // dismisses on tap; the sheet itself sits at the bottom with rounded top
    // corners and a tonal background. Pulse buttons (z-above this Box in the
    // root composition) remain tappable on top of the sheet.
    BackHandler(enabled = true) { onDismiss() }

    // ── Swipe-down-to-dismiss ────────────────────────────────────────────────
    // A NestedScrollConnection sees scroll deltas from the inner scrolling
    // Column. When the Column is at its top and the user keeps dragging down,
    // the leftover delta becomes "sheet drag" — we translate the whole sheet
    // down by that amount. Dragging back up first cancels the sheet drag
    // before the inner Column scrolls again. Releasing past the threshold
    // dismisses; under the threshold snaps back to 0.
    var pulledDown by remember { mutableStateOf(0f) }
    val dismissThresholdPx = with(density) { 80.dp.toPx() }
    val nestedScrollConn = remember {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (source == NestedScrollSource.UserInput && available.y < 0f && pulledDown > 0f) {
                    val consume = kotlin.math.max(available.y, -pulledDown)
                    pulledDown += consume
                    return Offset(0f, consume)
                }
                return Offset.Zero
            }
            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (source == NestedScrollSource.UserInput && available.y > 0f) {
                    pulledDown += available.y
                    return Offset(0f, available.y)
                }
                return Offset.Zero
            }
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.45f))
                .clickable(
                    indication         = null,
                    interactionSource  = remember { MutableInteractionSource() },
                ) { onDismiss() },
        )
        Surface(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .statusBarsPadding()
                .fillMaxHeight(0.92f)
                .graphicsLayer { translationY = pulledDown }
                .nestedScroll(nestedScrollConn)
                .pointerInput(Unit) {
                    // Observer-only: watches pointer events without consuming
                    // them. When all pointers lift and the sheet has been
                    // pulled down, either dismiss (past threshold) or snap
                    // back. Doesn't interfere with scroll/drag handling.
                    awaitPointerEventScope {
                        while (true) {
                            val ev = awaitPointerEvent(PointerEventPass.Final)
                            val allUp = ev.changes.all { !it.pressed }
                            if (allUp && pulledDown > 0f) {
                                if (pulledDown > dismissThresholdPx) onDismiss()
                                else pulledDown = 0f
                            }
                        }
                    }
                },
            shape          = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
            color          = MaterialTheme.colorScheme.surfaceContainerLow,
            tonalElevation = 4.dp,
        ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .onGloballyPositioned { coords ->
                    containerRootPos = coords.positionInRoot()
                    containerWidthPx = coords.size.width.toFloat()
                },
        ) {
        // Visual drag handle. Swipe-down-to-dismiss is now driven by the
        // NestedScrollConnection on the Surface — a drag anywhere on the
        // sheet works as long as the inner scroll is at its top. The handle
        // is kept purely as an affordance hint.
        Box(
            modifier         = Modifier
                .align(Alignment.TopCenter)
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
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                // Bottom padding clears the root-level PulseOverlay button row
                // (~56 dp button + 16 dp spacing + ~24 dp buffer for the chip
                // stack that floats above the buttons). Without this, the Done
                // button is buried under the always-visible pulse controls.
                .padding(top = 28.dp, bottom = 120.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text("Tile settings", style = MaterialTheme.typography.titleMedium)
            HorizontalDivider()

            // Compound panels are intentionally minimal: size is set by drag
            // in the home grid, per-metric config (timers, reset period, value
            // mode, colour, show-value, …) lives in MetricDetailScreen. Only
            // folder-level decisions live in this sheet.

            // ── Compound front page ───────────────────────────────────────────
            if (isCompound) {
                SheetSection(title = "Shared front page") {
                    OutlinedTextField(
                        value         = panelName,
                        onValueChange = { panelName = it; pushDisplayConfig() },
                        label         = { Text("Drawer name (optional)") },
                        singleLine    = true,
                        modifier      = Modifier.fillMaxWidth(),
                    )
                    SwitchRow(
                        label           = "Show front summary page",
                        checked         = showFrontPage,
                        onCheckedChange = { showFrontPage = it; pushDisplayConfig() },
                    )
                    // What the front page shows (Jim, 2026-10-30): the names, or
                    // tiny versions of what is inside.
                    if (showFrontPage) com.eumeter.look.EuViewRow(
                        listView = frontStyle != com.eumeter.ui.panel.FRONT_STYLE_ICONS,
                        onChange = { frontStyle = if (it) com.eumeter.ui.panel.FRONT_STYLE_LIST else com.eumeter.ui.panel.FRONT_STYLE_ICONS; pushDisplayConfig() },
                        label    = "Front page",
                    )
                    if (showFrontPage && hasNumericOrInteger) {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text  = "Numeric summary:",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf("none" to "None", "sum" to "Sum", "average" to "Average")
                                .forEach { (key, label) ->
                                    FilterChip(
                                        selected = frontNumericMode == key,
                                        onClick  = { frontNumericMode = key; pushDisplayConfig() },
                                        label    = { EuLabel(label) },
                                    )
                                }
                        }
                    }
                }
                HorizontalDivider()
                SheetSection(title = "Goal state") {
                    // A BUILT GOAL (docs/GOAL_LOGIC_SPEC.md Part 10.8): with one the
                    // tile follows it, and the rule chips step aside until "Use the
                    // rule instead". It is one key of the stored config, written at
                    // once like every other choice here.
                    val builtGoal = com.eumeter.ui.goal.storedGoalJson(panel.displayConfig, com.eumeter.ui.goal.PANEL_GOAL_KEY)
                    val sharedTile = remember(panelWithMetrics) { panelWithMetrics.toPanelWithContent() }
                    if (builtGoal == null) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(
                            "any"          to "Any",
                            "all"          to "All",
                            "custom"       to "Custom",
                            "always-true"  to "Always met",
                            "always-false" to "Always unmet",
                        ).forEach { (key, label) ->
                            FilterChip(
                                selected = satisfactionMode == key,
                                onClick  = {
                                    satisfactionMode = key
                                    if (key == "custom" && satisfactionRule.children.isEmpty()) {
                                        satisfactionRule = SatRule.defaultFor(selectedMetricIds)
                                    }
                                    pushDisplayConfig()
                                },
                                label    = { EuLabel(label) },
                            )
                        }
                    }
                    if (satisfactionMode == "custom") {
                        Spacer(Modifier.height(8.dp))
                        RuleGroupEditor(
                            group     = satisfactionRule,
                            metrics   = allMetrics.filter { it.id in selectedMetricIds },
                            onUpdate  = { satisfactionRule = it; pushDisplayConfig() },
                            onRemove  = null,
                        )
                    }
                    } // no built goal
                    com.eumeter.ui.goal.GoalField(
                        goalJson   = builtGoal,
                        onChange   = { e ->
                            onDisplayConfigChange(com.eumeter.ui.goal.withStoredGoal(panel.displayConfig, e, com.eumeter.ui.goal.PANEL_GOAL_KEY))
                        },
                        owner      = remember(sharedTile) { com.eumeter.ui.goal.goalOwnerOf(sharedTile) },
                        seed       = { com.eumeter.ui.goal.TileRule.asExpr(sharedTile) },
                        // The tile as it stands was judged by the engine already; a goal still being edited is not judged here.
                        result     = { e -> if (com.eumeter.ui.goal.readableGoal(builtGoal) == e) com.eumeter.ui.goal.GoalNow.read(sharedTile) else null },
                        simpleWord = "Use the rule instead",
                    )
                    Spacer(Modifier.height(4.dp))
                    SwitchRow(
                        label           = "Partial illumination",
                        checked         = partialIllumination,
                        onCheckedChange = { partialIllumination = it; pushDisplayConfig() },
                    )
                    Text(
                        text  = "When off, the tile only glows if active this period (ignores goal history)",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    // The tile's own colour and bar (docs/TILE_COLOUR_CHANNELS.md): the editor every tile has.
                    // Written on its own, as the built goal is; untouched, nothing is stored and the face is as ever.
                    Spacer(Modifier.height(8.dp))
                    com.eumeter.ui.panel.CompoundTileLookEditor(
                        displayConfig = panel.displayConfig,
                        panelId = panel.id,
                        onDisplayConfigChange = onDisplayConfigChange,
                    )
                }
                HorizontalDivider()
            }

            // ── Icon ──────────────────────────────────────────────────────────
            // Any panel can wear a glyph — one of eumeter's, or a tiny picture
            // — beside its name or instead of it. A widget keeps its own
            // "Show" choice (below), so only the glyph is offered there.
            if (!isSpacerPanel) {
                val ctx = LocalContext.current
                val iconScope = rememberCoroutineScope()
                val pickIconImage = rememberLauncherForActivityResult(
                    ActivityResultContracts.PickVisualMedia(),
                ) { uri ->
                    if (uri != null) iconScope.launch {
                        val b64 = withContext(Dispatchers.IO) { encodeTinyIcon(ctx, uri) }
                        if (b64 != null) {
                            icon = icon.copy(
                                image = b64, name = null,
                                show = if (icon.show == com.eumeter.ui.panel.PanelIcon.Show.NAME && !isWidgetPanel)
                                    com.eumeter.ui.panel.PanelIcon.Show.BOTH else icon.show,
                            )
                            pushDisplayConfig()
                        }
                    }
                }
                SheetSection(title = "Icon") {
                    com.eumeter.ui.panel.PanelIconSection(
                        icon = icon,
                        showChoice = !isWidgetPanel,
                        onChange = { icon = it; pushDisplayConfig() },
                        onPickImage = {
                            pickIconImage.launch(
                                androidx.activity.result.PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                            )
                        },
                    )
                }
                HorizontalDivider()
            }

            // ── Goal state (single-metric panels only) ────────────────────────
            // Compound panels have their own Goal state section above.
            if (widgetMetric != null) {
                SheetSection(title = "Widget") {
                    com.eumeter.app.ui.widgets.PhoneWidgetSettings(widgetMetric.id, widgetMetric.config)
                }
                HorizontalDivider()
            }
            if (!isSpacerPanel && !isCompound && !isWidgetPanel) SheetSection(title = "Goal state") {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(
                        "all"          to "Natural",
                        "always-true"  to "Always met",
                        "always-false" to "Always unmet",
                    ).forEach { (key, label) ->
                        FilterChip(
                            selected = if (key == "all")
                                satisfactionMode !in setOf("always-true", "always-false")
                            else
                                satisfactionMode == key,
                            onClick  = {
                                satisfactionMode = if (key == "all") "all" else key
                                pushDisplayConfig()
                            },
                            label    = { EuLabel(label) },
                        )
                    }
                }
            }
            if (!isSpacerPanel && !isCompound && !isWidgetPanel) HorizontalDivider()

            // ── Display / Colour options ──────────────────────────────────────
            // For spacers: always show the colour picker (spacerColor key).
            // For compound panels: only when the shared front page is enabled.
            // Spacers have very little content above the colour swatch, so add
            // extra space to push it down enough for the hue arc to open fully.
            if (isSpacerPanel) Spacer(Modifier.height(120.dp))
            if (isSpacerPanel || showFrontPage || isWidgetPanel) {
            SheetSection(title = if (isSpacerPanel || isWidgetPanel) "Colour" else "Display") {
                if (!isSpacerPanel) {
                Text("Tile colour", style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 8.dp))
                if (!isWidgetPanel) Text("Tints the shared front summary page",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    COLOR_SWATCHES.forEach { hex ->
                        val isSelected = hex == colorHex
                        val bg = parseColorOrDefault(hex, MaterialTheme.colorScheme.surfaceVariant)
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
                                .clickable { colorHex = hex; pushDisplayConfig() },
                            contentAlignment = Alignment.Center,
                        ) {
                            if (hex == null) androidx.compose.material3.Icon(androidx.compose.material.icons.Icons.Outlined.Close, contentDescription = "No colour",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(14.dp))
                            if (isSelected && hex != null) Icon(
                                Icons.Outlined.Check, contentDescription = null,
                                modifier = Modifier.size(16.dp), tint = Color.White)
                        }
                    }
                }
                // Large custom-colour swatch + favourites pane. The arc-picker
                // swatch is rendered as the leading content of the favourites
                // row so it pairs visually with the save-star button, with a
                // vertical divider separating the picker-pair from the saved
                // favourites flowing on the right.
                val isCustomPanel    = colorHex != null && colorHex !in COLOR_SWATCHES
                val panelPickerLive  = hueActiveFor == "panel" &&
                    (isHueDragActive || (huePanelOpen && hueTapPreviewPos != Offset.Zero))
                // While the picker is live the whole screen behind it is
                // flooded with the candidate colour — use a neutral fill for
                // the swatch itself so the "select" button stays visible.
                val customPanelBg = when {
                    panelPickerLive -> MaterialTheme.colorScheme.surface
                    isCustomPanel   -> parseColorOrDefault(colorHex, MaterialTheme.colorScheme.surfaceVariant)
                    else            -> MaterialTheme.colorScheme.surfaceVariant
                }
                val panelSwatchIconTint =
                    if (panelPickerLive) MaterialTheme.colorScheme.onSurface else Color.White
                com.eumeter.app.ui.components.colour.FavouriteColoursRow(
                    selectedHex = colorHex,
                    presets     = COLOR_SWATCHES,
                    onSelectHex = { hex -> colorHex = hex; pushDisplayConfig() },
                    alwaysShow  = true,
                    paneLayout  = true,
                    leadingContent = {
                        Box(
                            modifier = Modifier
                                .padding(vertical = 4.dp)
                                .size(64.dp)
                                .clip(CircleShape)
                                .background(customPanelBg)
                                .border(
                                    width = if (isCustomPanel || hueActiveFor == "panel") 2.dp else 0.dp,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    shape = CircleShape,
                                )
                                .onGloballyPositioned { coords ->
                                    val center = coords.positionInRoot() +
                                        Offset(coords.size.width / 2f, coords.size.height / 2f)
                                    colorSwatchPos = center - containerRootPos
                                }
                                .pointerInput(Unit) {
                                    awaitEachGesture {
                                        val down         = awaitFirstDown()
                                        down.consume()
                                        val anchor       = colorSwatchPos
                                        val buttonCenter = Offset(size.width / 2f, size.height / 2f)
                                        val downTimeMs   = System.currentTimeMillis()
                                        var activated    = false
                                        while (true) {
                                            val event   = awaitPointerEvent()
                                            val change  = event.changes.firstOrNull { it.id == down.id }
                                            val elapsed = System.currentTimeMillis() - downTimeMs
                                            if (change == null) {
                                                if (activated) {
                                                    isHueDragActive = false
                                                    hueDragOffset   = Offset.Zero
                                                }
                                                break
                                            }
                                            change.consume()
                                            if (!change.pressed) {
                                                if (activated) {
                                                    val thumb = anchor + hueDragOffset
                                                    if (isOverCancel(thumb, anchor)) {
                                                        // released over cancel — clear the custom selection
                                                        colorHex            = null
                                                        lastPanelHueTapPos  = Offset.Zero
                                                        pushDisplayConfig()
                                                    } else if (hueArcContains(thumb, anchor, hueInnerR, hueOuterR, arcStartDeg, arcSweepDeg)) {
                                                        val picked = hueArcColorAt(thumb, anchor, hueInnerR, hueOuterR, arcStartDeg, arcSweepDeg)
                                                        colorHex = "#%02X%02X%02X".format(
                                                            (picked.red   * 255).toInt(),
                                                            (picked.green * 255).toInt(),
                                                            (picked.blue  * 255).toInt(),
                                                        )
                                                        lastPanelHueTapPos = thumb
                                                        pushDisplayConfig()
                                                    }
                                                    isHueDragActive  = false
                                                    hueDragOffset    = Offset.Zero
                                                    hueActiveFor     = null
                                                } else {
                                                    // quick tap — open tap mode (arc stays open for subsequent arc taps)
                                                    hueAnchor        = anchor
                                                    hueActiveFor     = "panel"
                                                    hueTapPreviewPos = lastPanelHueTapPos
                                                    huePanelOpen     = true
                                                }
                                                break
                                            }
                                            if (event.type == PointerEventType.Move) {
                                                if (!activated && elapsed >= 120L) {
                                                    activated       = true
                                                    hueAnchor       = anchor
                                                    hueActiveFor    = "panel"
                                                    isHueDragActive = true
                                                    hueDragOffset   = Offset.Zero
                                                }
                                                if (activated) {
                                                    hueDragOffset = change.position - buttonCenter
                                                }
                                            } else if (!activated && elapsed >= 120L) {
                                                activated       = true
                                                hueAnchor       = anchor
                                                hueActiveFor    = "panel"
                                                isHueDragActive = true
                                                hueDragOffset   = Offset.Zero
                                            }
                                        }
                                    }
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            val panelPickerOpen = hueActiveFor == "panel" && huePanelOpen
                            when {
                                panelPickerOpen   -> Icon(Icons.Outlined.Palette, contentDescription = "Commit colour",
                                    modifier = Modifier.size(32.dp), tint = panelSwatchIconTint)
                                isCustomPanel     -> Icon(Icons.Outlined.Check, contentDescription = null,
                                    modifier = Modifier.size(28.dp), tint = panelSwatchIconTint)
                                else              -> Text("…", style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    },
                )
            }
            HorizontalDivider()
            } // end if (isSpacerPanel || showFrontPage) — Display / Colour section

            // ── Delete ────────────────────────────────────────────────────────
            // Another app's LIVE widget is one binding in euhome, drawn on one surface: a second
            // panel of it left one of the two black. A second one is added from "New widget".
            val liveWidget = widgetMetric?.let { com.eumeter.ui.widget.WidgetSpec.parse(it.config)?.kind } == com.eumeter.ui.widget.WidgetKind.HOSTED
            // A ROUTINE'S TILE: its gear leads to the routine itself (docs/ROUTINES.md).
            val routineUid = widgetMetric?.let { com.eumeter.ui.widget.WidgetSpec.parse(it.config) }
                ?.takeIf { it.kind == com.eumeter.ui.widget.WidgetKind.ROUTINE }?.routineUid
            if (!routineUid.isNullOrBlank() && com.eumeter.ui.routine.RoutineTiles.runs(routineUid)) {
                TextButton(onClick = { onDismiss(); com.eumeter.ui.routine.RoutineTiles.edit?.invoke(routineUid) }) {
                    EuLabel("Edit the routine")
                }
            }
            if (onDuplicate != null && !liveWidget) {
                TextButton(onClick = { onDuplicate(); onDismiss() }) {
                    EuLabel("Duplicate tile")
                }
            }
            TextButton(
                onClick  = { onDelete(); onDismiss() },
                modifier = Modifier.align(Alignment.End),
            ) {
                Icon(Icons.Outlined.Delete, contentDescription = null,
                    tint = MaterialTheme.colorScheme.error)
                Spacer(Modifier.width(4.dp))
                // SAY WHICH THING IS GOING — the desktop's wording, for the
                // same reason: in a drawer a panel looks like a file, and
                // "Remove panel" reads as "delete the note".
                Text(
                    if (panel.drawerUid != null) "Take off this shelf — the note stays filed"
                    else "Remove tile",
                    color = MaterialTheme.colorScheme.error,
                    maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis,
                )
            }

            // Done — primary confirmation action
            androidx.compose.material3.FilledTonalButton(
                onClick  = onDismiss,
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
            ) { EuLabel("Done") }
            // The orb floats over this sheet's foot: room to bring Done up clear of it
            // (it sat exactly under the orb, its word covered: 2026-11-17, emulator).
            Spacer(Modifier.height(88.dp))
        }

        // ── Hue arc overlay — same HueFieldCanvas as PulseOverlay ─────────────────
        // Background hue tint — fills the container with the candidate colour
        if (hueFieldAlpha > 0f) {
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .background(hueThumbColor.copy(alpha = hueFieldAlpha.coerceAtMost(1f))),
            )
        }
        if (huePanelOpen || isHueDragActive) {
            HueFieldCanvas(
                alpha          = 1f,
                anchorScreen   = hueAnchor,
                innerRadiusPx  = hueInnerR,
                outerRadiusPx  = hueOuterR,
                arcStartDeg    = arcStartDeg,
                arcSweepDeg    = arcSweepDeg,
                thumbScreenPos = if (isHueDragActive) hueThumbScreen else hueTapPreviewPos,
                thumbColor     = hueThumbColor,
                modifier       = Modifier.matchParentSize(),
            )
            // Always-visible "select" indicator at the swatch position so the
            // commit target is unambiguous during the picker session (the host
            // swatch is otherwise covered by the arc / tinted background).
            val pickerSwatchSizeDp = 64.dp
            val indicatorSizePx    = with(density) { pickerSwatchSizeDp.toPx() }
            val indicatorOffsetX   = (hueAnchor.x - indicatorSizePx / 2f).toInt()
            val indicatorOffsetY   = (hueAnchor.y - indicatorSizePx / 2f).toInt()
            Box(
                modifier = Modifier
                    .offset { IntOffset(indicatorOffsetX, indicatorOffsetY) }
                    .size(pickerSwatchSizeDp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surface)
                    .border(2.dp, MaterialTheme.colorScheme.onSurface, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector        = Icons.Outlined.Palette,
                    contentDescription = "Commit colour",
                    tint               = MaterialTheme.colorScheme.onSurface,
                    modifier           = Modifier.size(32.dp),
                )
            }
            // Tap-mode overlay: taps in arc preview; tap on swatch commits; outside closes
            if (huePanelOpen && !isHueDragActive) {
                Box(
                    modifier = Modifier
                        .matchParentSize()
                        .pointerInput(hueAnchor, hueInnerR, hueOuterR, arcStartDeg, arcSweepDeg) {
                            awaitEachGesture {
                                val down = awaitFirstDown(requireUnconsumed = false)
                                var lastPos = down.position
                                down.consume()
                                while (true) {
                                    val event  = awaitPointerEvent()
                                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                    lastPos = change.position
                                    change.consume()
                                    if (!change.pressed) {
                                        val insideArc = hueArcContains(lastPos, hueAnchor, hueInnerR, hueOuterR, arcStartDeg, arcSweepDeg)
                                        val dx = lastPos.x - hueAnchor.x
                                        val dy = lastPos.y - hueAnchor.y
                                        val onSwatch = kotlin.math.sqrt((dx * dx + dy * dy).toDouble()).toFloat() < 20.dp.toPx()
                                        val onCancel = isOverCancel(lastPos, hueAnchor)
                                        if (onCancel) {
                                            // tap on cancel button = clear the custom selection
                                            colorHex           = null
                                            lastPanelHueTapPos = Offset.Zero
                                            pushDisplayConfig()
                                            hueTapPreviewPos = Offset.Zero
                                            huePanelOpen     = false
                                            hueActiveFor     = null
                                        } else if (onSwatch) {
                                            // tap on swatch = commit whatever is previewed
                                            val pos = if (hueTapPreviewPos != Offset.Zero) hueTapPreviewPos else Offset.Zero
                                            if (pos != Offset.Zero) {
                                                val picked = hueArcColorAt(pos, hueAnchor, hueInnerR, hueOuterR, arcStartDeg, arcSweepDeg)
                                                colorHex = "#%02X%02X%02X".format(
                                                    (picked.red   * 255).toInt(),
                                                    (picked.green * 255).toInt(),
                                                    (picked.blue  * 255).toInt(),
                                                )
                                                lastPanelHueTapPos = pos
                                                pushDisplayConfig()
                                            }
                                            hueTapPreviewPos = Offset.Zero
                                            huePanelOpen     = false
                                            hueActiveFor     = null
                                        } else if (insideArc) {
                                            // tap inside arc = update preview (not commit)
                                            hueTapPreviewPos = lastPos
                                            lastPanelHueTapPos = lastPos
                                        } else {
                                            // tap outside arc = dismiss without clearing
                                            hueTapPreviewPos = Offset.Zero
                                            huePanelOpen     = false
                                            hueActiveFor     = null
                                        }
                                        break
                                    } else if (hueArcContains(lastPos, hueAnchor, hueInnerR, hueOuterR, arcStartDeg, arcSweepDeg)) {
                                        hueTapPreviewPos = lastPos
                                        lastPanelHueTapPos = lastPos
                                    }
                                }
                            }
                        },
                )
            }
            // Cancel button — sits above the arc, glows when the finger hovers over it
            val cancelFingerPos = when {
                isHueDragActive             -> hueThumbScreen
                hueTapPreviewPos != Offset.Zero -> hueTapPreviewPos
                else                        -> Offset.Zero
            }
            val cancelHovered = isOverCancel(cancelFingerPos, hueAnchor)
            val cancelScale by animateFloatAsState(
                targetValue   = if (cancelHovered) 1.18f else 1f,
                animationSpec = tween(120),
                label         = "cancelScale",
            )
            val cancelOffsetX = (hueAnchor.x - cancelButtonSizePx / 2f).toInt()
            val cancelOffsetY = (hueAnchor.y - hueOuterR - cancelGapPx - cancelButtonSizePx).toInt()
            Surface(
                onClick = {
                    // Surface cancel button = clear the custom selection
                    colorHex           = null
                    lastPanelHueTapPos = Offset.Zero
                    pushDisplayConfig()
                    hueTapPreviewPos = Offset.Zero
                    huePanelOpen     = false
                    isHueDragActive  = false
                    hueDragOffset    = Offset.Zero
                    hueActiveFor     = null
                },
                shape        = CircleShape,
                color        = if (cancelHovered) Color.White.copy(alpha = 0.92f)
                               else Color.Black.copy(alpha = 0.55f),
                contentColor = if (cancelHovered) Color.Black else Color.White,
                modifier     = Modifier
                    .offset { IntOffset(cancelOffsetX, cancelOffsetY) }
                    .scale(cancelScale)
                    .size(cancelButtonSizeDp)
                    .border(
                        width = if (cancelHovered) 3.dp else 0.dp,
                        color = if (cancelHovered) Color.White else Color.Transparent,
                        shape = CircleShape,
                    ),
            ) {
                Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                    Icon(
                        imageVector        = Icons.Outlined.Close,
                        contentDescription = "Cancel hue selection",
                        modifier           = Modifier.size(32.dp),
                    )
                }
            }
        }
        } // end inner Box (hue-overlay container)
        } // end Surface (bottom sheet body)
    } // end outer Box (scrim + sheet)
}

// ── Shared helpers ────────────────────────────────────────────────────────────

@Composable
private fun SheetSection(title: String, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(title, style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurface)
        content()
    }
}

@Composable
private fun SwitchRow(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(
        modifier          = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.weight(1f))
        EuSwitch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun StepperRow(
    value: Int,
    min: Int,
    max: Int,
    step: Int = 1,
    onValueChange: (Int) -> Unit,
) {
    Row(verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        TextButton(
            onClick  = { if (value - step >= min) onValueChange(value - step) },
            enabled  = value > min,
        ) { EuLabel("−") }
        Text(value.toString(), style = MaterialTheme.typography.titleMedium)
        TextButton(
            onClick  = { if (value + step <= max) onValueChange(value + step) },
            enabled  = value < max,
        ) { EuLabel("+") }
    }
}

/**
 * Recursive editor for a [SatRule.Group] node.
 *
 * Renders an AND/OR toggle, the list of children (leaves as metric rows,
 * sub-groups as nested editors), and buttons to add a metric or a new sub-group.
 * [onRemove] is null for the root node (cannot be removed).
 */
@Composable
private fun RuleGroupEditor(
    group: SatRule.Group,
    metrics: List<Metric>,
    onUpdate: (SatRule.Group) -> Unit,
    onRemove: (() -> Unit)?,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.small)
            .padding(8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        // AND / OR toggle + optional remove-group button
        Row(verticalAlignment = Alignment.CenterVertically) {
            SingleChoiceSegmentedButtonRow(modifier = Modifier.weight(1f)) {
                SegmentedButton(
                    shape    = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
                    selected = group.isAnd,
                    onClick  = { onUpdate(group.copy(isAnd = true)) },
                    label    = { EuLabel("AND") },
                )
                SegmentedButton(
                    shape    = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
                    selected = !group.isAnd,
                    onClick  = { onUpdate(group.copy(isAnd = false)) },
                    label    = { EuLabel("OR") },
                )
            }
            if (onRemove != null) {
                IconButton(onClick = onRemove) {
                    Icon(Icons.Outlined.Delete, contentDescription = "Remove group", tint = MaterialTheme.colorScheme.error)
                }
            }
        }

        // Children
        group.children.forEachIndexed { idx, child ->
            when (child) {
                is SatRule.Leaf -> {
                    val metric = metrics.find { it.id == child.metricId }
                    Row(
                        verticalAlignment     = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier              = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text     = metric?.label() ?: "Unknown",
                            style    = MaterialTheme.typography.bodyMedium,
                            color    = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.weight(1f),
                        )
                        IconButton(onClick = {
                            onUpdate(group.copy(children = group.children.toMutableList().also { it.removeAt(idx) }))
                        }) {
                            Icon(Icons.Outlined.Delete, contentDescription = "Remove metric", tint = MaterialTheme.colorScheme.error)
                        }
                    }
                }
                is SatRule.Group -> {
                    RuleGroupEditor(
                        group    = child,
                        metrics  = metrics,
                        onUpdate = { updated ->
                            val newChildren = group.children.toMutableList()
                            newChildren[idx] = updated
                            onUpdate(group.copy(children = newChildren))
                        },
                        onRemove = {
                            onUpdate(group.copy(children = group.children.toMutableList().also { it.removeAt(idx) }))
                        },
                    )
                }
            }
        }

        // Add-metric and add-group buttons
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Box {
                var showPicker by remember { mutableStateOf(false) }
                TextButton(onClick = { showPicker = true }) { EuLabel("+ Metric") }
                DropdownMenu(
                    expanded         = showPicker,
                    onDismissRequest = { showPicker = false },
                ) {
                    metrics.forEach { m ->
                        DropdownMenuItem(
                            text    = {
                                Text(
                                    text  = m.label(),
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis,
                                )
                            },
                            onClick = {
                                showPicker = false
                                onUpdate(group.copy(children = group.children + SatRule.Leaf(m.id)))
                            },
                        )
                    }
                }
            }
            TextButton(onClick = {
                val newGroup = SatRule.Group(isAnd = true, children = emptyList())
                onUpdate(group.copy(children = group.children + newGroup))
            }) { EuLabel("+ Group") }
        }
    }
}
