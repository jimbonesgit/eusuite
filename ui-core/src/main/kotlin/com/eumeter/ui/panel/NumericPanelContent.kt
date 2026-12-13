@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
package com.eumeter.ui.panel

import com.eumeter.look.EuLabel
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.ui.draw.scale
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.foundation.BorderStroke
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp as colorLerp
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.layout.positionOnScreen
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.eumeter.ui.model.PanelMetric
import com.eumeter.ui.model.PanelEntry
import com.eumeter.ui.gesture.LocalPointerDialect
import com.eumeter.ui.gesture.PanelGestureEvent
import com.eumeter.ui.gesture.PointerDialect
import com.eumeter.ui.gesture.panelGestures
import com.eumeter.ui.trackPanelOrigin
import com.eumeter.ui.util.activeColor
import com.eumeter.ui.util.completeColor
import com.eumeter.ui.util.contrastingContentColor
import com.eumeter.ui.util.incompleteColor
import com.eumeter.ui.util.label
import org.json.JSONObject
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sqrt

// Gesture thresholds
private const val HOLD_FOR_ICONS_MS   = 250L   // hold this long → show gear + edit icons
private const val HOLD_FOR_EDIT_MS    = 550L   // hold still this long → enter home edit mode
private const val TAP_MAX_MS          = 300L
private const val TAP_MAX_DRIFT_DP    = 16f    // max finger travel to still count as a tap (rejects pager swipes)
private const val MIN_COMMIT_DP       = 24f
private const val SCRUBBER_START_DP   = 12f
private const val STILL_THRESHOLD_DP  = 8f
private const val ICON_HIT_DP         = 44f    // square hit area for each release-target icon

/**
 * Unified panel content for NUMERIC and INTEGER metrics.
 *
 * Gesture vocabulary:
 * - Quick tap (< 300 ms)  → [onTap]
 * - Hold still ≥ 700 ms   → open edit sheet via [onLongPress]
 * - Hold + horizontal drag → [onSliderActivate] (slider overlay pops up)
 *   - During drag: if released over manual-entry icon → [onManualEntry]
 *   - Otherwise on release: [onSliderRelease] with committed value
 */
@Composable
fun NumericPanelContent(
    metric          : PanelMetric,
    latestEntry     : PanelEntry?,
    displayConfig   : String = "{}",
    recentlyLogged  : Boolean = false,
    periodTotal     : Double? = null,
    onTap           : () -> Unit,
    onSliderRelease : (Double) -> Unit,
    onSliderActivate: (value: Float, min: Float, max: Float) -> Unit,
    onLongPress     : () -> Unit,
    onViewData      : () -> Unit = {},
    onManualEntry   : () -> Unit = {},
    goalSatisfied : Boolean? = null,
    goalSaturation: Float? = null,
    activeThisPeriod: Boolean = true,
    modifier      : Modifier = Modifier,
) = NumericOrIntegerContent(
    metric         = metric,
    latestEntry    = latestEntry,
    isInteger      = false,
    goalSatisfied  = goalSatisfied,
    goalSaturation = goalSaturation,
    activeThisPeriod = activeThisPeriod,
    displayConfig  = displayConfig,
    recentlyLogged = recentlyLogged,
    periodTotal    = periodTotal,
    onTap          = onTap,
    onSliderRelease    = onSliderRelease,
    onSliderReleaseInt = { _ -> },
    onSliderActivate   = onSliderActivate,
    onLongPress    = onLongPress,
        onViewData     = onViewData,
    onManualEntry  = onManualEntry,
    modifier       = modifier,
)

@Composable
fun IntegerPanelContent(
    metric             : PanelMetric,
    latestEntry        : PanelEntry?,
    displayConfig      : String = "{}",
    recentlyLogged     : Boolean = false,
    periodTotal        : Double? = null,
    onTap              : () -> Unit,
    onSliderReleaseInt : (Long) -> Unit,
    onSliderActivate   : (value: Float, min: Float, max: Float) -> Unit,
    onLongPress        : () -> Unit,
    onViewData         : () -> Unit = {},
    onManualEntry      : () -> Unit = {},
    goalSatisfied : Boolean? = null,
    goalSaturation: Float? = null,
    activeThisPeriod: Boolean = true,
    modifier      : Modifier = Modifier,
) = NumericOrIntegerContent(
    metric             = metric,
    latestEntry        = latestEntry,
    isInteger          = true,
    goalSatisfied      = goalSatisfied,
    goalSaturation     = goalSaturation,
    activeThisPeriod   = activeThisPeriod,
    displayConfig      = displayConfig,
    recentlyLogged     = recentlyLogged,
    periodTotal        = periodTotal,
    onTap              = onTap,
    onSliderRelease    = { _ -> },
    onSliderReleaseInt = onSliderReleaseInt,
    onSliderActivate   = onSliderActivate,
    onLongPress        = onLongPress,
        onViewData         = onViewData,
    onManualEntry      = onManualEntry,
    modifier           = modifier,
)

@Composable
private fun NumericOrIntegerContent(
    metric             : PanelMetric,
    latestEntry        : PanelEntry?,
    isInteger          : Boolean,
    displayConfig      : String = "{}",
    recentlyLogged     : Boolean = false,
    periodTotal        : Double? = null,
    onTap              : () -> Unit,
    onSliderRelease    : (Double) -> Unit,
    onSliderReleaseInt : (Long) -> Unit,
    onSliderActivate   : (value: Float, min: Float, max: Float) -> Unit,
    onLongPress        : () -> Unit,
    onViewData         : () -> Unit = {},
    onManualEntry      : () -> Unit,
    goalSatisfied : Boolean? = null,
    goalSaturation: Float? = null,
    activeThisPeriod: Boolean = true,
    modifier                : Modifier = Modifier,
) {
    val density = LocalDensity.current.density
    val minCommitPx   = MIN_COMMIT_DP    * density
    val scrubStartPx  = SCRUBBER_START_DP * density
    val stillThreshPx = STILL_THRESHOLD_DP * density
    val tapSlopPx     = TAP_MAX_DRIFT_DP * density
    val iconHitPx     = ICON_HIT_DP * density

    val cfg = remember(metric.config) {
        try { JSONObject(metric.config ?: "{}") } catch (_: Exception) { JSONObject() }
    }

    val (minF, maxF) = remember(metric.config, isInteger) {
        if (isInteger) {
            val r = parseIntRange(metric.config)
            r.first.toFloat() to r.second.toFloat()
        } else {
            parseNumericRange(metric.config)
        }
    }

    val unit = metric.unit?.let { " $it" } ?: ""

    val displayNumeric = latestEntry?.valueNumeric
    val displayInt     = latestEntry?.valueInt

    // showValue: read from metric config (default true)
    val showValue = remember(metric.config) {
        try { org.json.JSONObject(metric.config ?: "{}").optBoolean("showValue", true) }
        catch (_: Exception) { true }
    }
    // valueMode: "latest" (default) or "total"
    val valueMode = remember(displayConfig) {
        try { org.json.JSONObject(displayConfig).optString("valueMode", "latest") }
        catch (_: Exception) { "latest" }
    }
    // entryMethod from metric.config: "tap" | "slider" | "free".
    // Back-compat default: INTEGER (accumulating) → "tap"; NUMERIC → "slider".
    val entryMethod = remember(metric.config, isInteger) {
        try {
            JSONObject(metric.config ?: "{}").optString(
                "entryMethod",
                if (isInteger) "tap" else "slider",
            )
        } catch (_: Exception) { if (isInteger) "tap" else "slider" }
    }
    // Slider scale: "linear" (default) or "log". Log requires minF > 0;
    // if the configured range crosses zero we silently fall back to linear.
    val useLogScale = remember(metric.config, minF, maxF) {
        val cfgScale = try {
            JSONObject(metric.config ?: "{}").optString("sliderScale", "linear")
        } catch (_: Exception) { "linear" }
        cfgScale == "log" && minF > 0f && maxF > minF
    }
    val logMin = remember(minF, useLogScale) {
        if (useLogScale) kotlin.math.ln(minF.toDouble()) else 0.0
    }
    val logMax = remember(maxF, useLogScale) {
        if (useLogScale) kotlin.math.ln(maxF.toDouble()) else 0.0
    }
    // allowDecimals: explicit user choice stored in config; falls back to the
    // type flag for backward compat (INTEGER = no decimals, NUMERIC = decimals).
    val allowDecimals = remember(metric.config, isInteger) {
        try { JSONObject(metric.config ?: "{}").optBoolean("allowDecimals", !isInteger) }
        catch (_: Exception) { !isInteger }
    }
    // isAccumulate: whether entries should be summed over the period.
    // Falls back to isInteger for backward compat (old INTEGER metrics = accumulate).
    val isAccumulate = remember(metric.config, isInteger) {
        try { JSONObject(metric.config ?: "{}").optBoolean("accumulate", isInteger) }
        catch (_: Exception) { isInteger }
    }
    // isIntegerRange: driven by the explicit allowDecimals setting (not a min/max heuristic).
    val isIntegerRange = !allowDecimals && !useLogScale
    fun fracToValue(frac: Float): Float {
        val f = frac.coerceIn(0f, 1f)
        return if (useLogScale) {
            kotlin.math.exp(logMin + (logMax - logMin) * f).toFloat()
                .coerceIn(minF, maxF)
        } else {
            (minF + f * (maxF - minF)).coerceIn(minF, maxF)
        }
    }
    fun valueToFrac(v: Float): Float {
        val vv = v.coerceIn(minF, maxF)
        return if (useLogScale) {
            ((kotlin.math.ln(vv.toDouble()) - logMin) / (logMax - logMin)).toFloat()
                .coerceIn(0f, 1f)
        } else {
            ((vv - minF) / (maxF - minF)).coerceIn(0f, 1f)
        }
    }
    // When showValue=false: hide value unless recently logged (illuminate flash)
    val valueAlpha by animateFloatAsState(
        targetValue   = when {
            showValue      -> 1f
            recentlyLogged -> 1f
            else           -> 0f
        },
        animationSpec = tween(
            durationMillis = if (!showValue && !recentlyLogged) 800 else 0,
            delayMillis    = if (!showValue && !recentlyLogged) 1000 else 0,
        ),
        label         = "value_alpha",
    )

    // Track panel size & position in window — size used for icon hit-test;
    // position used to anchor the slider Dialog near the panel and to
    // translate finger-in-panel x into a window-x for slider thumb tracking.
    var panelSize by remember { mutableStateOf(IntSize.Zero) }
    var panelPosWindow by remember { mutableStateOf(Offset.Zero) }

    // Slider widget's window-x range (captured when the Dialog is laid out)
    // so finger-window-x maps 1:1 onto slider thumb position regardless of
    // the Dialog's width vs the panel's width.
    var sliderTrackLeftWindow by remember { mutableStateOf(0f) }
    var sliderTrackWidthPx by remember { mutableStateOf(0f) }

    // Whether to show the gear/edit icons (briefly after hold threshold)
    var showIcons by remember { mutableStateOf(false) }
    var sliderActive by remember { mutableStateOf(false) }
    var liveValue by remember { mutableStateOf(0f) }
    var showTapPopup by remember { mutableStateOf(false) }
    // During hold-drag, the popup's Manual-entry icon can be "released
    // over" to switch to manual entry. Releasing anywhere inside the
    // panel + popup "active zone" commits the dragged value; releasing
    // outside it (finger dragged far away) cancels with no log. Track
    // both regions in SCREEN coordinates so they match the popup's
    // separate Android window.
    var editBtnRect by remember {
        mutableStateOf<androidx.compose.ui.geometry.Rect?>(null)
    }
    var popupSurfaceRect by remember {
        mutableStateOf<androidx.compose.ui.geometry.Rect?>(null)
    }
    var dragHover by remember { mutableStateOf(0) } // 0=slider, 1=cancel, 2=edit
    // For tap-opened popup: track whether the user has actually picked a
    // value yet. Until they touch the slider, the value text is blank and
    // Done is disabled, so no hidden preset can be committed by accident.
    var tapValueTouched by remember { mutableStateOf(false) }
    // When manual entry was opened by a drag-release over the Edit icon,
    // backing out of it should close the popup entirely (not return to the
    // tap-mode slider).
    var manualOpenedViaDrag by remember { mutableStateOf(false) }
    // When true within the slider Dialog, swap content to a manual-entry
    // text field. Cancel returns to the slider view; commit logs and closes.
    var manualEntryMode by remember { mutableStateOf(false) }
    // Popup width in px — kept for any legacy callers; no longer used for
    // slider value mapping (which now uses the slider widget's own bounds).
    var popupWidthPx by remember { mutableStateOf(0f) }

    fun valueUnderFingerX(fingerX: Float): Float {
        // Map finger position to slider thumb 1:1 in window coordinates.
        // finger window-x = panel window-x + finger panel-local-x.
        // frac = (finger_x - sliderLeft) / sliderWidth.
        // This makes thumb track finger closely regardless of Dialog width.
        val sliderW = sliderTrackWidthPx.coerceAtLeast(1f)
        val fingerWindowX = panelPosWindow.x + fingerX
        val frac = ((fingerWindowX - sliderTrackLeftWindow) / sliderW).coerceIn(0f, 1f)
        val v = fracToValue(frac)
        return if (isInteger) v.roundToInt().toFloat().coerceIn(minF, maxF) else v
    }

    fun hoverUnderFinger(fingerLocal: Offset): Int {
        val winPt = Offset(
            panelPosWindow.x + fingerLocal.x,
            panelPosWindow.y + fingerLocal.y,
        )
        // Edit button wins first.
        editBtnRect?.let { if (it.contains(winPt)) return 2 }
        // Only the popup surface is the slider-live zone. The panel
        // itself (where the finger started) and everywhere else are
        // the cancel zone: dragging back onto the panel that spawned
        // the popup cancels, same as dragging off-screen.
        popupSurfaceRect?.let { if (it.contains(winPt)) return 0 }
        return 1
    }

    fun commitValue(value: Float) {
        if (isInteger) onSliderReleaseInt(value.roundToInt().toLong())
        // The slider's figure is a Float; 72.4f widened is 72.4000015. What is stored is the decimal shown
        // (2026-12-08, second pass).
        else onSliderRelease(sliderStored(value))
    }
    // A TYPED figure never passes through Float (2026-12-08, second pass): 72.45 was stored as 72.4499969,
    // and a whole number above 16 777 216 lost its last digits. The store is a Double / a Long; so is this.
    fun commitTyped(text: String): Boolean {
        if (isInteger) {
            val r = parseIntRange(metric.config)
            onSliderReleaseInt(typedWhole(text, r.first, r.second) ?: return false)
        } else {
            val r = parseNumericRangeD(metric.config)
            onSliderRelease(typedDecimal(text, r.first, r.second) ?: return false)
        }
        return true
    }

    // Per docs/design-system/COLOUR.md: incomplete colour at rest, complete
    // Whether the current period has a nonzero value — used for resting-state colour
    // when no goal is configured. Accumulate mode uses the running period total;
    // single-entry mode uses the latest entry's value.
    val hasNonzeroValue = when {
        isAccumulate -> (periodTotal ?: 0.0) > 0.0
        else         -> latestEntry?.let {
            (it.valueNumeric ?: 0.0) != 0.0 || (it.valueInt ?: 0L) != 0L
        } ?: false
    }

    // colour as the just-logged flash or when the goal is satisfied.
    //
    // Resting states when no goal is configured:
    //   showValue + nonzero  → faded completeColor (value visible; panel shows "has data")
    //   hideValue            → incompleteColor     (flash is the only confirmation; returns to neutral)
    //   no entries/zero      → incompleteColor
    val surfaceColor by animateColorAsState(
        targetValue   = when {
            recentlyLogged         -> metric.completeColor()
            // goalSaturation is the pre-baked render value: lerp it directly.
            // DIM_FACTOR (0.85) for "met but not fresh" is already applied by the use case.
            goalSaturation != null -> colorLerp(metric.incompleteColor(), metric.completeColor(), goalSaturation)
            // When show-value is off and no goal, only the log flash illuminates.
            !showValue             -> metric.incompleteColor()
            // No goal, accumulating (event) entries, NEVER resets: stay
            // unlit — "all time" is not an active-period. New-entry (state)
            // metrics stay lit: the latest value stands until changed.
            activeThisPeriod && rememberNeverEvent(metric) -> metric.incompleteColor()
            // No goal: full illumination if ≥1 entries in the period, else incomplete.
            // 0-value entries count — activeThisPeriod is the correct check.
            activeThisPeriod       -> metric.completeColor()
            else                   -> metric.incompleteColor()
        },
        animationSpec = tween(if (recentlyLogged) 0 else 2500),
        label         = "log_flash",
    )

    // When the slider is open, illuminate the panel with a blend of the
    // complete color to show it is active. Use 60% completeColor, 40%
    // normal (incomplete/flash) color for a subtle highlight.
    val illuminatedColor by animateColorAsState(
        targetValue = when {
            dragHover == 1               -> surfaceColor
            sliderActive || showTapPopup -> colorLerp(surfaceColor, metric.completeColor(), 0.6f)
            else                         -> surfaceColor
        },
        animationSpec = tween(220),
        label = "slider_illuminate",
    )
    val contentColor = contrastingContentColor(illuminatedColor)

    // PRESS CUE (Mouse dialect only — see BooleanPanelContent): acknowledge
    // the click on the DOWN, before the tap disambiguation window settles.
    val pressCue = LocalPointerDialect.current == PointerDialect.Mouse
    var pressed by remember { mutableStateOf(false) }

    // Free-entry pop-out grows from this panel — track where it sits.
    val panelOrigin = remember { com.eumeter.ui.PanelOrigin() }
    TileSurface(
        color    = illuminatedColor,
        modifier = modifier
            .fillMaxSize()
            .trackPanelOrigin(panelOrigin)
            .onGloballyPositioned {
                panelSize = it.size
                // Use SCREEN coords (not window coords) for the panel so
                // hover hit-tests work against button rects that live in
                // the Popup's separate Android window.
                panelPosWindow = it.positionOnScreen()
            }
            .panelGestures(key = metric.id) { event ->
                if (pressCue) pressed = event is PanelGestureEvent.Down
                when (event) {
                    is PanelGestureEvent.Down -> Unit  // press cue handled above
                    is PanelGestureEvent.AltOpen -> Unit  // "open aside" means nothing for a value panel
                    is PanelGestureEvent.Tap -> {
                        when (entryMethod) {
                            "tap"  -> onTap()
                            "free" -> { panelOrigin.capture(); onManualEntry() }
                            else   -> {
                                // "slider": open the popup persistently so
                                // the user can drag the thumb. Start at
                                // the midpoint with no number shown — the
                                // user picks a value from a neutral start.
                                liveValue       = fracToValue(0.5f)
                                tapValueTouched = false
                                manualEntryMode = false
                                showTapPopup    = true
                            }
                        }
                    }
                    is PanelGestureEvent.OverlayOpen -> {
                        showIcons = true
                    }
                    is PanelGestureEvent.OverlayDragStart -> {
                        sliderActive = true
                        showIcons = true
                        liveValue = valueUnderFingerX(event.position.x)
                        dragHover = hoverUnderFinger(event.position)
                    }
                    is PanelGestureEvent.DragMove -> {
                        if (sliderActive) {
                            dragHover = hoverUnderFinger(event.position)
                            // Only update slider value when not hovering an
                            // action button — keeps the displayed value
                            // steady while the user decides cancel/edit.
                            if (dragHover == 0) {
                                liveValue = valueUnderFingerX(event.position.x)
                            }
                        }
                    }
                    is PanelGestureEvent.OverlayCommit -> {
                        // Drag release: route based on which action button
                        // (if any) the finger was over at release time.
                        when (dragHover) {
                            1 -> { /* Cancel: dismiss without committing */ }
                            2 -> {
                                // Manual entry: keep popup open, swap to
                                // text-field view. Promote to tap-mode so
                                // the popup becomes focusable for input.
                                // Flag the drag origin so Cancel in the
                                // text view closes everything (rather than
                                // returning to a slider the user never
                                // opened by tap).
                                showTapPopup        = true
                                manualEntryMode     = true
                                manualOpenedViaDrag = true
                            }
                            else -> commitValue(if (isIntegerRange) liveValue.roundToInt().toFloat() else sliderShown(liveValue))
                        }
                        sliderActive = false
                        showIcons    = false
                        dragHover    = 0
                    }
                    is PanelGestureEvent.OverlayCancel -> {
                        sliderActive = false
                        showIcons = false
                        dragHover = 0
                    }
                    is PanelGestureEvent.DoubleTap -> onViewData()
                    is PanelGestureEvent.EditMode -> {
                        // A HOLD that has already opened the slider overlay
                        // stays with the overlay: the machine emits EditMode
                        // a beat after OverlayOpen, and honouring it there
                        // would yank the panel into edit mode (or, inside a
                        // compound's quick-access popup, close the popup)
                        // under a finger that was reaching for the slider.
                        // That is the phone's feel and it is unchanged.
                        //
                        // A DIRECT ask — the desktop's right-click, which
                        // arrives with no overlay open — is the one route a
                        // number panel had to edit mode, and it was
                        // swallowed here along with the hold: right-clicking
                        // a numeric panel did nothing at all (Jim: "how to
                        // access edit mode on desktop?"), while every other
                        // panel type answered. Honour it when nothing is
                        // open.
                        if (!showIcons && !sliderActive && !showTapPopup) onLongPress()
                    }
                    is PanelGestureEvent.Cancel,
                    is PanelGestureEvent.DragOutStart -> {
                        sliderActive = false
                        showIcons = false
                    }
                    is PanelGestureEvent.DragOutRelease -> {
                        sliderActive = false
                        showIcons = false
                    }
                }
            },
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            // Name — always visible at 0.7f. If value overlaps on small panels,
            // the value's own background covers it naturally.
            Box(
                modifier         = Modifier.fillMaxSize().padding(horizontal = 8.dp),
                contentAlignment = Alignment.TopStart,
            ) {
                // The power-user text overrides (PanelTextStyle) — absent by
                // default, so this draws exactly as it always did unless the
                // panel was deliberately restyled.
                val ts = PanelTextStyle.of(displayConfig)
                PanelName(
                    text     = metric.label(),
                    style    = ts.applyTo(
                        MaterialTheme.typography.bodySmall,
                        contentColor.copy(alpha = 0.7f),
                    ),
                    displayConfig = displayConfig,
                    maxLines = 2,
                    // NAME TOP-LEFT, on every kind of panel (Jim, 2026-09-23:
                    // "name top left seems universally achievable, contents
                    // then can vary"). Notes, timers and alarms already did.
                    modifier = Modifier.padding(top = 10.dp),
                )
            }
            // Value — centered, alpha-driven; overlays name on small panels
            val valueText = when {
                (valueMode == "total" || isAccumulate) && periodTotal != null -> formatNumeric(periodTotal) + unit
                isInteger && displayInt != null -> "$displayInt$unit"
                !isInteger && displayNumeric != null -> formatNumeric(displayNumeric) + unit
                else -> null
            }
            if (valueText != null) {
                Box(
                    modifier         = Modifier.fillMaxSize().padding(horizontal = 8.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text     = valueText,
                        style    = MaterialTheme.typography.headlineSmall,
                        color    = contentColor.copy(alpha = valueAlpha),
                        modifier = Modifier
                            .tileBacking(illuminatedColor.copy(alpha = valueAlpha))
                            .padding(horizontal = 4.dp),
                    )
                }
            }

            val cueAlpha by pressCueAlpha(pressed)
            if (cueAlpha > 0f) {
                Box(Modifier.fillMaxSize().background(contentColor.copy(alpha = cueAlpha)))
            }

            // Release-target ghost icons removed - the popup now owns
            // all action-selection UI (X / Edit / Done in tap mode,
            // release-outside-popup in drag mode).

            // ── Value popup ────────────────────────────────────────────────
            // Two modes share most of the inner layout, but they need very
            // different positioning:
            //   • sliderActive (hold-and-drag) → Popup anchored to panel,
            //     pinned to panel width so finger-x ↔ thumb-x line up.
            //   • showTapPopup (tap on panel) → Dialog: full-window modal
            //     overlay with system-managed scrim and outside-tap dismiss.
            //     Uses the whole screen width so Cancel/Enter…/Done fit on
            //     one line and the user has space to drag the slider.
            val popupIsAboveState = remember { mutableStateOf(false) }
            val sliderContent: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit = {
                val display = when {
                    showTapPopup && !tapValueTouched -> " "
                    isIntegerRange -> "${liveValue.roundToInt()}$unit"
                    else           -> formatNumeric(sliderShown(liveValue).toDouble()) + unit
                }
                val valueDim by animateFloatAsState(
                    targetValue   = if (sliderActive && dragHover != 0) 0.15f else 1f,
                    animationSpec = tween(120),
                    label         = "value_dim",
                )
                val minLabel = if (isIntegerRange) "${minF.toInt()}" else formatNumeric(minF.toDouble())
                val maxLabel = if (isIntegerRange) "${maxF.toInt()}" else formatNumeric(maxF.toDouble())

                @Composable
                fun SliderRow() {
                    Row(
                        modifier          = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text     = minLabel,
                            style    = MaterialTheme.typography.labelSmall,
                            color    = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(end = 4.dp),
                        )
                        Slider(
                            value         = if (useLogScale) valueToFrac(liveValue) else liveValue,
                            onValueChange = { v ->
                                tapValueTouched = true
                                liveValue = if (useLogScale) {
                                    val raw = fracToValue(v)
                                    if (isInteger) raw.roundToInt().toFloat().coerceIn(minF, maxF) else raw
                                } else if (isIntegerRange) {
                                    v.roundToInt().toFloat().coerceIn(minF, maxF)
                                } else v
                            },
                            valueRange    = if (useLogScale) 0f..1f else minF..maxF,
                            steps         = if (isIntegerRange)
                                                (maxF - minF).toInt().coerceIn(0, 499)
                                            else 0,
                            enabled       = true,
                            modifier      = Modifier
                                .weight(1f)
                                .onGloballyPositioned { coords ->
                                    sliderTrackLeftWindow = coords.positionInWindow().x
                                    sliderTrackWidthPx    = coords.size.width.toFloat()
                                },
                        )
                        Text(
                            text     = maxLabel,
                            style    = MaterialTheme.typography.labelSmall,
                            color    = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(start = 4.dp),
                        )
                    }
                }
                @Composable
                fun ButtonsRow() {
                    Box(modifier = Modifier.fillMaxWidth()) {
                        Text(
                            text     = display,
                            style    = MaterialTheme.typography.headlineSmall,
                            color    = MaterialTheme.colorScheme.onSurface.copy(alpha = valueDim),
                            modifier = Modifier
                                .align(Alignment.Center)
                                .background(
                                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.9f),
                                    shape = CircleShape,
                                )
                                .padding(horizontal = 14.dp, vertical = 6.dp),
                            maxLines = 1,
                        )
                        if (showTapPopup) {
                            FilledTonalIconButton(
                                onClick  = {
                                    showTapPopup    = false
                                    manualEntryMode = false
                                },
                                modifier = Modifier
                                    .size(40.dp)
                                    .align(Alignment.CenterStart),
                            ) {
                                Icon(
                                    imageVector        = Icons.Outlined.Close,
                                    contentDescription = "Cancel",
                                )
                            }
                        }
                        val editHl = dragHover == 2
                        val editScale by animateFloatAsState(
                            targetValue   = if (editHl) 1.35f else 1f,
                            animationSpec = tween(120),
                            label         = "edit_scale",
                        )
                        val editMod = Modifier
                            .size(40.dp)
                            .scale(editScale)
                            .onGloballyPositioned {
                                val p = it.positionOnScreen()
                                editBtnRect = androidx.compose.ui.geometry.Rect(
                                    p.x, p.y,
                                    p.x + it.size.width,
                                    p.y + it.size.height,
                                )
                            }
                        Row(modifier = Modifier.align(Alignment.CenterEnd)) {
                            if (editHl) {
                                FilledIconButton(
                                    onClick  = { manualEntryMode = true },
                                    modifier = editMod,
                                ) {
                                    Icon(
                                        imageVector        = Icons.Outlined.Edit,
                                        contentDescription = "Manual entry",
                                    )
                                }
                            } else {
                                FilledTonalIconButton(
                                    onClick  = { manualEntryMode = true },
                                    modifier = editMod,
                                ) {
                                    Icon(
                                        imageVector        = Icons.Outlined.Edit,
                                        contentDescription = "Manual entry",
                                    )
                                }
                            }
                            if (showTapPopup) {
                                FilledTonalIconButton(
                                    onClick  = {
                                        showTapPopup = false
                                        commitValue(if (isIntegerRange) liveValue.roundToInt().toFloat() else sliderShown(liveValue))
                                    },
                                    enabled  = tapValueTouched,
                                    modifier = Modifier.size(40.dp),
                                ) {
                                    Icon(
                                        imageVector        = Icons.Outlined.Check,
                                        contentDescription = "Done",
                                    )
                                }
                            }
                        }
                    }
                }
                if (popupIsAboveState.value) {
                    ButtonsRow()
                    SliderRow()
                } else {
                    SliderRow()
                    ButtonsRow()
                }
            }

            // ── Hold-drag & tap mode: Popup anchored to the panel ─────────
            // Popup (not Dialog) so the surface floats right next to the
            // panel (BottomCenter alignment), matching MultipleChoice / Hue.
            //   • sliderActive (hold-drag) → no buttons; commits on release
            //     of the in-flight panel gesture. Popup is non-focusable so
            //     the ongoing pointer stream stays with the panel handler.
            //   • showTapPopup (tap, !manualEntryMode) → Cancel / Edit / Done
            //     icon row inside the popup. Focusable for outside-tap dismiss.
            //   • manualEntryMode → separate Dialog (see below) so text cursor
            //     handles position correctly in the main window coordinate space.
            if (sliderActive || (showTapPopup && !manualEntryMode)) {
                // Position the popup just below the panel (or above if
                // there's no room), with a small gap so it visibly
                // "pops out from" the panel rather than overlapping it.
                val gapPx = with(LocalDensity.current) { 6.dp.roundToPx() }
                val popupPositionProvider = remember(gapPx) {
                    object : PopupPositionProvider {
                        override fun calculatePosition(
                            anchorBounds: IntRect,
                            windowSize: IntSize,
                            layoutDirection: LayoutDirection,
                            popupContentSize: IntSize,
                        ): IntOffset {
                            val rawX = anchorBounds.left +
                                (anchorBounds.width - popupContentSize.width) / 2
                            val x = rawX.coerceIn(
                                0,
                                (windowSize.width - popupContentSize.width)
                                    .coerceAtLeast(0),
                            )
                            val below = anchorBounds.bottom + gapPx
                            val above = anchorBounds.top - popupContentSize.height - gapPx
                            val fitsBelow = below + popupContentSize.height <= windowSize.height
                            popupIsAboveState.value = !fitsBelow
                            val y = if (fitsBelow) below else above.coerceAtLeast(0)
                            return IntOffset(x, y)
                        }
                    }
                }
                Popup(
                    popupPositionProvider = popupPositionProvider,
                    onDismissRequest = {
                        if (showTapPopup) {
                            showTapPopup    = false
                            manualEntryMode = false
                        }
                    },
                    properties = PopupProperties(focusable = showTapPopup),
                ) {
                    Box(
                        modifier = Modifier
                            .widthIn(min = 220.dp)
                            .onSizeChanged { popupWidthPx = it.width.toFloat() }
                            .onGloballyPositioned {
                                val p = it.positionOnScreen()
                                popupSurfaceRect = androidx.compose.ui.geometry.Rect(
                                    p.x, p.y,
                                    p.x + it.size.width,
                                    p.y + it.size.height,
                                )
                            },
                    ) {
                        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                            sliderContent()
                        }
                    }
                }
            }
            // ── Manual entry Dialog ───────────────────────────────────────
            // Shown when user taps Edit inside the tap popup. Uses Dialog
            // (not Popup) so text cursor handles position correctly in the
            // main window coordinate space.
            if (showTapPopup && manualEntryMode) {
                val focusRequester = remember { FocusRequester() }
                var manualText by remember {
                    val prefill = if (!manualOpenedViaDrag && tapValueTouched) {
                        if (isIntegerRange) liveValue.roundToInt().toString()
                        else formatNumeric(sliderShown(liveValue).toDouble())
                    } else ""
                    mutableStateOf(TextFieldValue(prefill, TextRange(prefill.length)))
                }
                LaunchedEffect(Unit) { focusRequester.requestFocus() }
                ModalBottomSheet(
                    onDismissRequest = {
                        if (manualOpenedViaDrag) {
                            showTapPopup        = false
                            manualEntryMode     = false
                            manualOpenedViaDrag = false
                        } else {
                            manualEntryMode = false
                        }
                    },
                    sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 16.dp)
                            // This sheet RAISES the keyboard itself (the
                            // field auto-focuses), and the app's window mode
                            // is adjustNothing — so without imePadding the
                            // keyboard landed exactly on the Cancel/Save
                            // row it had just made necessary.
                            .windowInsetsPadding(
                                WindowInsets.ime.union(WindowInsets.navigationBars),
                            ),
                    ) {
                        Text(
                            text  = metric.label() + if (unit.isNotBlank()) " \u00b7 $unit" else "",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        com.eumeter.look.EuOutlinedTextField(
                            value         = manualText,
                            onValueChange = { manualText = it },
                            singleLine    = true,
                            keyboardOptions = KeyboardOptions(
                                keyboardType = if (isInteger) KeyboardType.Number
                                               else KeyboardType.Decimal,
                                imeAction    = ImeAction.Done,
                            ),
                            keyboardActions = KeyboardActions(
                                onDone = {
                                    if (commitTyped(manualText.text)) {
                                        showTapPopup        = false
                                        manualEntryMode     = false
                                        manualOpenedViaDrag = false
                                    }
                                },
                            ),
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
                            TextButton(onClick = {
                                if (manualOpenedViaDrag) {
                                    showTapPopup        = false
                                    manualEntryMode     = false
                                    manualOpenedViaDrag = false
                                } else {
                                    manualEntryMode = false
                                }
                            }) {
                                EuLabel("Cancel")
                            }
                            TextButton(onClick = {
                                if (commitTyped(manualText.text)) {
                                    showTapPopup        = false
                                    manualEntryMode     = false
                                    manualOpenedViaDrag = false
                                }
                            }) {
                                EuLabel("Save")
                            }
                        }
                    }
                }
            }
        }
    }
}

// The value itself, not a rounding of it ("%.1f" showed 0.04 as "0.0" and 72.45 as "72.5": 2026-12-08).
private fun formatNumeric(value: Double): String = com.eumeter.ui.data.shownNumber(value)

/**
 * What a decimal slider shows while it is dragged, and so what it logs: to one
 * decimal. It showed one decimal and logged the pointer's exact place (3.4568
 * under a "3.5"), which the tile, now printing the value itself, would show.
 * What is logged is what was seen.
 */
private fun sliderShown(value: Float): Float = (Math.round(value * 10.0) / 10.0).toFloat()
// (A slider with decimals off shows whole numbers and logged the pointer's exact place the same way; it logs the whole number shown.)

/** What a slider release stores: the one decimal (or whole number) it showed, as the decimal itself. */
internal fun sliderStored(value: Float): Double = Math.round(value * 10.0) / 10.0

/** A typed decimal, kept as typed (a comma is read as the decimal point), held to the metric's range. Null: not a number. */
internal fun typedDecimal(text: String, min: Double, max: Double): Double? {
    val v = text.trim().replace(',', '.').toDoubleOrNull()?.takeIf { it.isFinite() } ?: return null
    return if (min <= max) v.coerceIn(min, max) else v
}

/** A typed whole number, held to the metric's range. Null: not a whole number. */
internal fun typedWhole(text: String, min: Long, max: Long): Long? {
    val v = text.trim().toLongOrNull() ?: return null
    return if (min <= max) v.coerceIn(min, max) else v
}

private fun parseNumericRangeD(config: String?): Pair<Double, Double> =
    try {
        val obj = JSONObject(config ?: "{}")
        obj.optDouble("min", 0.0) to obj.optDouble("max", 100.0)
    } catch (_: Exception) { 0.0 to 100.0 }

private fun parseNumericRange(config: String?): Pair<Float, Float> =
    try {
        val obj = JSONObject(config ?: "{}")
        obj.optDouble("min", 0.0).toFloat() to obj.optDouble("max", 100.0).toFloat()
    } catch (_: Exception) { 0f to 100f }

private fun parseIntRange(config: String?): Pair<Long, Long> =
    try {
        val obj = JSONObject(config ?: "{}")
        obj.optLong("min", 0L) to obj.optLong("max", 100L)
    } catch (_: Exception) { 0L to 100L }

/** See [com.eumeter.ui.model.eventNeverResets]: timestamped + never-reset
 *  stays unlit — nothing is standing "active". */
@androidx.compose.runtime.Composable
private fun rememberNeverEvent(metric: com.eumeter.ui.model.PanelMetric): Boolean =
    androidx.compose.runtime.remember(metric.config) {
        com.eumeter.ui.model.eventNeverResets(metric.config, metric.inputType)
    }
