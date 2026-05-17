package com.eumeter.app.ui.components.pulse

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.eumeter.app.ui.components.pulse.internal.HueButton
import com.eumeter.app.ui.components.pulse.internal.HueFieldCanvas
import com.eumeter.app.ui.components.pulse.internal.NoteButton
import com.eumeter.app.ui.components.pulse.internal.PostPulseChip
import com.eumeter.app.ui.components.pulse.internal.PulseArcCanvas
import com.eumeter.app.ui.components.pulse.internal.PulseButton
import com.eumeter.app.ui.components.pulse.internal.hueFieldColorAt
import com.eumeter.app.ui.screens.pulse.EntryOrigin
import com.eumeter.app.ui.screens.pulse.PendingEntry
import com.eumeter.app.ui.screens.pulse.PulseViewModel
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import kotlin.math.atan2
import kotlin.math.sqrt
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PulseOverlay(
    onNavigateToLog: () -> Unit = {},
    onNavigateToHome: () -> Unit = {},
    onGestureActiveChanged: (Boolean) -> Unit = {},
    onArcAlphaChanged: (Float) -> Unit = {},
    modifier: Modifier = Modifier,
    viewModel: PulseViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    // Activity-root view + its on-screen position; needed to translate sheet-popup
    // coords (which live in a separate window) into root-Box coords (where panelRect lives).
    val activityView = LocalView.current
    var rootOnScreen by remember { mutableStateOf(intArrayOf(0, 0)) }

    // Timestamps of entries the user has saved — pure local UI state, no StateFlow race
    var savedTimestamps by remember { mutableStateOf(emptySet<Long>()) }

    // ── Pulse arc gesture state ───────────────────────────────────────────────
    var isGestureActive    by remember { mutableStateOf(false) }
    var dragValue          by remember { mutableIntStateOf(50) }
    var dragOffset         by remember { mutableStateOf(Offset.Zero) }
    var buttonCenterScreen by remember { mutableStateOf(Offset.Zero) }
    val cancelRadiusPx = with(LocalDensity.current) { 52f.dp.toPx() }
    val dist = sqrt(dragOffset.x * dragOffset.x + dragOffset.y * dragOffset.y)
    val arcAlpha = if (!isGestureActive) 0f
        else ((dist - cancelRadiusPx) / (cancelRadiusPx * 0.8f)).coerceIn(0f, 1f)

    // ── Annotation sheet state ────────────────────────────────────────────────
    var showWordSheet           by remember { mutableStateOf(false) }
    var showNoteSheet           by remember { mutableStateOf(false) }
    var returnToAnnotationSheet by remember { mutableStateOf(false) }
    // The entry currently being annotated (set when annotation sheet opens)
    var annotatingEntry by remember { mutableStateOf<PendingEntry?>(null) }
    // Local field state — seeded from annotatingEntry when sheet opens
    var scoreText   by remember { mutableStateOf("") }
    var noteText    by remember { mutableStateOf("") }
    var pickedColor by remember { mutableStateOf(Color.Transparent) }

    // Track which annotation field was last focused so we can restore the IME
    // focus to the same field when the sheet re-opens (e.g. after hue picker).
    var lastFocusedField by remember { mutableStateOf("note") }
    // Whether to refocus a field (and thus pop the keyboard) when the sheet
    // re-enters composition. True for fresh openings (chip tap); set from the
    // current IME state when leaving the sheet for the hue picker so we can
    // mirror the user's prior keyboard state on return.
    var reopenWithKeyboard by remember { mutableStateOf(true) }
    val scoreFocusReq    = remember { FocusRequester() }
    val noteFocusReq     = remember { FocusRequester() }

    // ── Hue panel / drag state ────────────────────────────────────────────────
    var huePanelOpen          by remember { mutableStateOf(false) }
    var isHueGestureActive    by remember { mutableStateOf(false) }
    var hueDragOffset         by remember { mutableStateOf(Offset.Zero) }
    var hueButtonCenterScreen by remember { mutableStateOf(Offset.Zero) }
    var swatchCenterScreen    by remember { mutableStateOf(Offset.Zero) }
    var screenSize            by remember { mutableStateOf(Size.Zero) }
    // Last observed IME height in px, captured at the moment the user begins
    // a hue gesture from the annotation sheet swatch. Used as a floor for the
    // hue panel's bottom position so the panel stays visible while the IME
    // animates away (otherwise WindowInsets.ime briefly reads 0 and the panel
    // drops back under the still-visible keyboard).
    var hueImeFloorPx         by remember { mutableIntStateOf(0) }

    val density             = LocalDensity.current
    val panelMaxSidePx      = with(density) { 320.dp.toPx() }
    val panelBottomGapPx    = with(density) { 128.dp.toPx() }
    val panelHorizPaddingPx = with(density) { 24.dp.toPx() }
    // Live IME inset (px). When the keyboard is up we lift the hue panel above
    // it; when down we use the normal bottom gap (which clears the button row).
    val imeBottomPx         = WindowInsets.ime.getBottom(density)
    // Effective IME floor used to position the hue panel — takes the larger of
    // the live inset and the snapshot taken at swatch-down, so the panel stays
    // above the keyboard region throughout the IME dismissal animation.
    val effectiveImePx      = maxOf(imeBottomPx, hueImeFloorPx)
    val panelRect = remember(screenSize, effectiveImePx) {
        if (screenSize == Size.Zero) Rect.Zero
        else {
            val side       = minOf(screenSize.width - panelHorizPaddingPx * 2f, panelMaxSidePx)
            val left       = (screenSize.width - side) / 2f
            // If IME is (or was just) visible, sit just above it with a small
            // gap; otherwise use the standard gap above the button row.
            val bottomGap  = if (effectiveImePx > 0) effectiveImePx.toFloat() + with(density) { 16.dp.toPx() }
                             else panelBottomGapPx
            val bottom     = screenSize.height - bottomGap
            Rect(left, bottom - side, left + side, bottom)
        }
    }
    val fadeFullPx    = with(density) { 80.dp.toPx() }
    val hueDist       = sqrt(hueDragOffset.x * hueDragOffset.x + hueDragOffset.y * hueDragOffset.y)
    val hueFieldAlpha = when {
        huePanelOpen       -> 1f
        isHueGestureActive -> (hueDist / fadeFullPx).coerceIn(0f, 1f)
        else               -> 0f
    }
    val hueThumbScreen = hueButtonCenterScreen + hueDragOffset
    val hueThumbColor  = if (panelRect.isEmpty || !panelRect.contains(hueThumbScreen))
        pickedColor else hueFieldColorAt(hueThumbScreen, panelRect)

    // ── Reopen annotation sheet after hue panel closes ────────────────────────
    LaunchedEffect(huePanelOpen) {
        if (!huePanelOpen && returnToAnnotationSheet) {
            returnToAnnotationSheet = false
            showNoteSheet = true
            // Hue interaction done — drop the IME-floor snapshot so the next
            // standalone HueButton pick uses the normal panel anchor.
            hueImeFloorPx = 0
        }
    }

    // ── Helper: open annotation sheet for a specific entry ────────────────────
    fun openAnnotationSheet(entry: PendingEntry) {
        // Re-fetch latest state from VM in case a previous save updated the entry
        val latest = uiState.pendingEntries.find { it.originTimestamp == entry.originTimestamp } ?: entry
        scoreText   = latest.pulseScore?.toString() ?: ""
        noteText    = latest.noteText ?: ""
        pickedColor = latest.hueColorArgb?.let { Color(it) } ?: Color.Transparent
        annotatingEntry = latest
        // Clear "Saved" chip so the timer resets when the sheet closes again
        savedTimestamps = savedTimestamps - latest.originTimestamp
        viewModel.markAnnotated(latest.originTimestamp)
        // Fresh open: default behaviour is to surface the keyboard.
        reopenWithKeyboard = true
        showNoteSheet = true
    }

    Box(
        modifier = modifier
            .onSizeChanged {
                screenSize = Size(it.width.toFloat(), it.height.toFloat())
            }
            .onGloballyPositioned {
                val loc = IntArray(2)
                activityView.getLocationOnScreen(loc)
                rootOnScreen = loc
            },
    ) {
        // Arc canvas
        AnimatedVisibility(
            visible  = isGestureActive,
            enter    = fadeIn(tween(120)),
            exit     = fadeOut(tween(200)),
            modifier = Modifier.fillMaxWidth(),
        ) {
            PulseArcCanvas(value = dragValue, buttonCenter = buttonCenterScreen, gestureAlpha = arcAlpha)
        }

        // Hue 2D field
        HueFieldCanvas(
            alpha          = hueFieldAlpha,
            panelRect      = panelRect,
            thumbScreenPos = if (isHueGestureActive) hueThumbScreen else Offset.Zero,
            thumbColor     = hueThumbColor,
            modifier       = Modifier.matchParentSize(),
        )

        // Tap-to-commit overlay (panel open, not dragging)
        if (huePanelOpen && !isHueGestureActive && !panelRect.isEmpty) {
            val panelLeftDp   = with(density) { panelRect.left.toDp() }
            val panelTopDp    = with(density) { panelRect.top.toDp() }
            val panelWidthDp  = with(density) { panelRect.width.toDp() }
            val panelHeightDp = with(density) { panelRect.height.toDp() }
            Box(
                modifier = Modifier
                    .offset(x = panelLeftDp, y = panelTopDp)
                    .size(panelWidthDp, panelHeightDp)
                    .pointerInput(panelRect) {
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
                                    val rootPos = Offset(panelRect.left + lastPos.x, panelRect.top + lastPos.y)
                                    val picked  = hueFieldColorAt(rootPos, panelRect)
                                    pickedColor = picked
                                    if (!returnToAnnotationSheet) {
                                        // Standalone hue tap — always a new entry
                                        viewModel.logHue(picked.toArgb())
                                    }
                                    // If returnToAnnotationSheet, sheet reopens via LaunchedEffect
                                    huePanelOpen = false
                                    break
                                }
                            }
                        }
                    },
            )
        }

        // Bottom column: chips + nudge + button row
        Column(
            modifier            = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(bottom = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            // One chip per pending entry
            uiState.pendingEntries.forEach { entry ->
                key(entry.originTimestamp) {
                    if (!entry.hasBeenAnnotated) {
                        val label = when (entry.originType) {
                            EntryOrigin.PULSE -> "Pulse ${entry.pulseScore}  ·  tap to annotate"
                            EntryOrigin.NOTE  -> "Word  ·  tap to annotate"
                            EntryOrigin.HUE   -> "Hue  ·  tap to annotate"
                        }
                        PostPulseChip(
                            label         = label,
                            onTap         = { openAnnotationSheet(entry) },
                            onExpire      = { viewModel.dismissEntry(entry.originTimestamp) },
                            autoDismissMs = 8_000L,
                        )
                    }
                    if (savedTimestamps.contains(entry.originTimestamp)) {
                        PostPulseChip(
                            label         = "Saved",
                            onTap         = { openAnnotationSheet(entry) },
                            onExpire      = { viewModel.dismissEntry(entry.originTimestamp) },
                            autoDismissMs = 4_000L,
                        )
                    }
                }
            }

            // Button row
            Row(
                modifier              = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 32.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment     = Alignment.CenterVertically,
            ) {
                // Word button — always creates a new word entry
                NoteButton(
                    hasRecentPulse = false,
                    onOpen         = { showWordSheet = true },
                    onDragProgress = { onArcAlphaChanged(it) },
                )

                // Pulse button
                PulseButton(
                    isActive           = isGestureActive,
                    onButtonPositioned = { offset -> buttonCenterScreen = offset },
                    onGestureStart     = {
                        isGestureActive = true; dragValue = 50; dragOffset = Offset.Zero
                        onGestureActiveChanged(true); onArcAlphaChanged(0f)
                    },
                    onDrag             = { offset ->
                        dragOffset = offset
                        dragValue = angleToValue(
                            origin = buttonCenterScreen,
                            touch  = buttonCenterScreen + offset,
                        )
                        val d = sqrt(offset.x * offset.x + offset.y * offset.y)
                        onArcAlphaChanged((d / (cancelRadiusPx * 2f)).coerceIn(0f, 1f))
                    },
                    onDoubleTap        = onNavigateToLog,
                    onSingleTap        = onNavigateToHome,
                    onGestureEnd       = { committed ->
                        isGestureActive = false
                        onGestureActiveChanged(false); onArcAlphaChanged(0f)
                        if (committed) viewModel.logPulse(dragValue)
                    },
                )

                // Hue button — always creates a new hue entry
                HueButton(
                    isActive           = isHueGestureActive || huePanelOpen,
                    onTap              = { huePanelOpen = !huePanelOpen },
                    onButtonPositioned = { hueButtonCenterScreen = it },
                    onGestureStart     = {
                        isHueGestureActive = true; hueDragOffset = Offset.Zero
                    },
                    onDrag             = { hueDragOffset = it },
                    onGestureEnd       = { committed ->
                        val thumb       = hueButtonCenterScreen + hueDragOffset
                        val insidePanel = !panelRect.isEmpty && panelRect.contains(thumb)
                        if (committed && insidePanel) {
                            val picked = hueFieldColorAt(thumb, panelRect)
                            pickedColor = picked
                            viewModel.logHue(picked.toArgb())
                        }
                        isHueGestureActive = false; hueDragOffset = Offset.Zero
                    },
                )
            }
        }

        // ── In-window annotation sheet (same composition / coord space as hue field) ───
        if (showNoteSheet) {
            val density          = LocalDensity.current
            val coroutineScope   = rememberCoroutineScope()
            // Drag-translate state: 0 = at rest, positive = pushed down off-screen.
            val translateY       = remember { Animatable(0f) }
            var sheetHeightPx    by remember { mutableIntStateOf(0) }
            // Drives both enter slide and pending-exit slide.
            var pendingDismiss   by remember { mutableStateOf(false) }
            // One-shot guard so the enter slide-in only runs once (sheetHeightPx
            // changes again whenever the IME opens/closes — we mustn't re-slide).
            var hasSlidIn        by remember { mutableStateOf(false) }
            // Persist + close. Save happens immediately; sheet then animates out.
            val commitAndClose: () -> Unit = closer@ {
                val entry     = annotatingEntry ?: return@closer
                val score     = scoreText.trim().toIntOrNull()
                val note      = noteText.trim().ifBlank { null }
                val colorArgb = if (pickedColor.alpha > 0f) pickedColor.toArgb() else null
                if (score != null || note != null || colorArgb != null) {
                    viewModel.saveAnnotation(entry.originTimestamp, score, note, colorArgb)
                }
                savedTimestamps = savedTimestamps + entry.originTimestamp
                pendingDismiss = true
            }
            // Run the slide-down → hide → reset flow.
            LaunchedEffect(pendingDismiss, sheetHeightPx) {
                if (pendingDismiss && sheetHeightPx > 0) {
                    translateY.animateTo(
                        targetValue   = sheetHeightPx.toFloat(),
                        animationSpec = tween(durationMillis = 220),
                    )
                    showNoteSheet  = false
                    pendingDismiss = false
                    translateY.snapTo(0f)
                }
            }
            // Slide-in on first appear: poll until we know the height, then run
            // a single uninterruptible enter animation. We deliberately do NOT
            // key on sheetHeightPx — the IME opening changes sheetHeightPx and
            // would otherwise cancel the animation mid-flight, leaving the sheet
            // stranded off-screen behind the keyboard.
            LaunchedEffect(Unit) {
                // Wait for first measurement.
                snapshotFlow { sheetHeightPx }.first { it > 0 }
                if (!hasSlidIn && !pendingDismiss) {
                    hasSlidIn = true
                    translateY.snapTo(sheetHeightPx.toFloat())
                    translateY.animateTo(0f, tween(220))
                }
            }

            // Scrim — dismisses on tap (with save), fades to 0 during hue drag
            // and proportionally as the sheet is dragged down for a natural feel.
            val scrimFade = if (isHueGestureActive) 0f
                else if (sheetHeightPx > 0)
                    (1f - (translateY.value / sheetHeightPx).coerceIn(0f, 1f)) * 0.32f
                else 0.32f
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .background(Color.Black.copy(alpha = scrimFade))
                    .pointerInput(Unit) {
                        awaitEachGesture {
                            val d = awaitFirstDown(); d.consume()
                            while (true) {
                                val ev = awaitPointerEvent()
                                val c  = ev.changes.firstOrNull { it.id == d.id } ?: break
                                c.consume()
                                if (!c.pressed) {
                                    if (!isHueGestureActive) commitAndClose()
                                    break
                                }
                            }
                        }
                    },
            )

            val noteFocus            = noteFocusReq
            val scoreFocus           = scoreFocusReq
            val sheetFocusManager    = LocalFocusManager.current
            val sheetKeyboardCtrl    = LocalSoftwareKeyboardController.current
            // Live IME-open state read at this level (BEFORE the wrapper consumes
            // the inset below). Used by the swatch gesture to remember whether
            // the keyboard should reappear after a hue round-trip.
            val imeBottomPxOuter = WindowInsets.ime.getBottom(density)
            val imeOpenLive      = androidx.compose.runtime.rememberUpdatedState(imeBottomPxOuter > 0)
            // Wrapper Box applies IME padding when the keyboard is up, nav-bar
            // padding when it's down. We pick one or the other (not both stacked)
            // so the Surface sits flush against whichever bottom inset is current.
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .then(
                        if (imeBottomPxOuter > 0) Modifier.imePadding()
                        else Modifier.navigationBarsPadding()
                    ),
            ) {
            Surface(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .offset { IntOffset(0, translateY.value.toInt()) }
                    .onSizeChanged { sheetHeightPx = it.height }
                    .alpha(if (isHueGestureActive) 0f else 1f),
                shape          = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
                color          = MaterialTheme.colorScheme.surface,
                tonalElevation = 1.dp,
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp)
                        .padding(bottom = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    // Drag handle area — wide top strip; swipe down follows finger,
                    // commits + animates closed when past threshold, snaps back otherwise.
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 10.dp)
                            .pointerInput(sheetHeightPx) {
                                detectVerticalDragGestures(
                                    onDragEnd = {
                                        coroutineScope.launch {
                                            val threshold = (sheetHeightPx * 0.25f).coerceAtLeast(80f)
                                            if (translateY.value > threshold) {
                                                commitAndClose()
                                            } else {
                                                translateY.animateTo(0f, tween(180))
                                            }
                                        }
                                    },
                                    onDragCancel = {
                                        coroutineScope.launch {
                                            translateY.animateTo(0f, tween(180))
                                        }
                                    },
                                    onVerticalDrag = { _, dy ->
                                        coroutineScope.launch {
                                            val next = (translateY.value + dy).coerceAtLeast(0f)
                                            translateY.snapTo(next)
                                        }
                                    },
                                )
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(width = 32.dp, height = 4.dp)
                                .clip(RoundedCornerShape(2.dp))
                                .background(
                                    MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)
                                ),
                        )
                    }
                    // Score field (pulse) on top
                    OutlinedTextField(
                        value           = scoreText,
                        onValueChange   = { scoreText = it },
                        placeholder     = { Text("pulse") },
                        singleLine      = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier        = Modifier
                            .fillMaxWidth()
                            .focusRequester(scoreFocus)
                            .onFocusChanged { if (it.isFocused) lastFocusedField = "score" },
                    )
                    // Word + hue swatch side by side. The swatch is the SAME
                    // tap-or-drag affordance as before — tap opens the full
                    // 2D hue field, drag pulls it out continuously — just
                    // moved out of its own row to share the row with the
                    // word field so the sheet is shorter.
                    Row(
                        modifier              = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment     = Alignment.CenterVertically,
                    ) {
                        OutlinedTextField(
                            value         = noteText,
                            onValueChange = { noteText = it },
                            placeholder   = { Text("word") },
                            singleLine    = false,
                            maxLines      = 4,
                            modifier      = Modifier
                                .weight(1f)
                                .focusRequester(noteFocus)
                                .onFocusChanged { if (it.isFocused) lastFocusedField = "note" },
                        )
                        val swatchBg = pickedColor.takeIf { it.alpha > 0f }
                            ?: MaterialTheme.colorScheme.surfaceVariant
                        Box(
                            modifier = Modifier
                                .size(56.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(swatchBg)
                                .border(
                                    width = 1.dp,
                                    color = MaterialTheme.colorScheme.outline,
                                    shape = RoundedCornerShape(10.dp),
                                )
                                .onGloballyPositioned { coords ->
                                    val p = coords.positionInRoot()
                                    val s = coords.size
                                    swatchCenterScreen = Offset(
                                        p.x + s.width  / 2f,
                                        p.y + s.height / 2f,
                                    )
                                }
                                .pointerInput(Unit) {
                                    awaitEachGesture {
                                        val down = awaitFirstDown()
                                        down.consume()
                                        // Snapshot the keyboard state BEFORE we hide it,
                                        // so that if this gesture ends up sending the
                                        // sheet through the hue picker we can restore
                                        // the keyboard to its prior state on return.
                                        reopenWithKeyboard = imeOpenLive.value
                                        // Snapshot the live IME height as a position
                                        // floor for the hue panel; otherwise the panel
                                        // would drop under the still-animating keyboard
                                        // the instant WindowInsets.ime reads 0.
                                        hueImeFloorPx = imeBottomPxOuter
                                        sheetKeyboardCtrl?.hide()
                                        sheetFocusManager.clearFocus(force = true)
                                        var lastPointerPos = down.position
                                        val downTimeMs = System.currentTimeMillis()
                                        var activated = false
                                        while (true) {
                                            val event   = awaitPointerEvent()
                                            val change  = event.changes.firstOrNull { it.id == down.id }
                                            val elapsed = System.currentTimeMillis() - downTimeMs
                                            if (change == null) {
                                                if (activated) {
                                                    isHueGestureActive = false
                                                    hueDragOffset = Offset.Zero
                                                    hueImeFloorPx = 0
                                                    if (reopenWithKeyboard) {
                                                        when (lastFocusedField) {
                                                            "score" -> scoreFocusReq.requestFocus()
                                                            else    -> noteFocusReq.requestFocus()
                                                        }
                                                    }
                                                }
                                                break
                                            }
                                            change.consume()
                                            if (!change.pressed) {
                                                if (activated) {
                                                    val thumb = swatchCenterScreen + hueDragOffset
                                                    if (!panelRect.isEmpty && panelRect.contains(thumb)) {
                                                        pickedColor = hueFieldColorAt(thumb, panelRect)
                                                    }
                                                    isHueGestureActive = false
                                                    hueDragOffset = Offset.Zero
                                                    hueImeFloorPx = 0
                                                    if (reopenWithKeyboard) {
                                                        when (lastFocusedField) {
                                                            "score" -> scoreFocusReq.requestFocus()
                                                            else    -> noteFocusReq.requestFocus()
                                                        }
                                                    }
                                                } else {
                                                    returnToAnnotationSheet = true
                                                    showNoteSheet = false
                                                    huePanelOpen = true
                                                }
                                                break
                                            }
                                            if (event.type == PointerEventType.Move) {
                                                if (!activated && elapsed >= 120L) {
                                                    activated = true
                                                    hueButtonCenterScreen = swatchCenterScreen
                                                    isHueGestureActive = true
                                                    hueDragOffset = Offset.Zero
                                                }
                                                if (activated) {
                                                    hueButtonCenterScreen = swatchCenterScreen
                                                    lastPointerPos = change.position
                                                    val buttonCenter = Offset(size.width / 2f, size.height / 2f)
                                                    hueDragOffset = lastPointerPos - buttonCenter
                                                }
                                            } else if (!activated && elapsed >= 120L) {
                                                activated = true
                                                hueButtonCenterScreen = swatchCenterScreen
                                                isHueGestureActive = true
                                                hueDragOffset = Offset.Zero
                                            }
                                        }
                                    }
                                },
                        )
                    }
                    // Save row
                    Row(
                        horizontalArrangement = Arrangement.End,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        FilledTonalButton(onClick = { commitAndClose() }) { Text("Save") }
                    }
                }
            }
            }
            // Restore focus to whichever field was last focused, but only if the
            // keyboard was up before we left the sheet (e.g. for the hue picker).
            // If the user had the keyboard dismissed, leave it dismissed.
            LaunchedEffect(Unit) {
                if (reopenWithKeyboard) {
                    when (lastFocusedField) {
                        "score" -> scoreFocusReq.requestFocus()
                        else    -> noteFocusReq.requestFocus()
                    }
                }
            }
        }
    }

    // ── Simple word sheet (Word button) ───────────────────────────────────────
    if (showWordSheet) {
        var wordText       by remember { mutableStateOf("") }
        val wordFocus      = remember { FocusRequester() }
        val wordSheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = {
                val trimmed = wordText.trim()
                if (trimmed.isNotBlank()) viewModel.logNote(trimmed)
                showWordSheet = false
            },
            sheetState = wordSheetState,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                OutlinedTextField(
                    value         = wordText,
                    onValueChange = { wordText = it },
                    placeholder   = { Text("word") },
                    singleLine    = false,
                    maxLines      = 4,
                    modifier      = Modifier.fillMaxWidth().focusRequester(wordFocus),
                )
                Row(
                    horizontalArrangement = Arrangement.End,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    FilledTonalButton(onClick = {
                        val trimmed = wordText.trim()
                        if (trimmed.isNotBlank()) viewModel.logNote(trimmed)
                        wordText = ""
                        showWordSheet = false
                    }) { Text("Save") }
                }
            }
        }
        LaunchedEffect(Unit) { wordFocus.requestFocus() }
    }
}

private fun angleToValue(origin: Offset, touch: Offset): Int {
    val dx       = touch.x - origin.x
    val dy       = origin.y - touch.y
    val angleDeg = Math.toDegrees(atan2(dy.toDouble(), dx.toDouble())).toFloat()
    val rotated  = ((-135f - angleDeg) + 360f) % 360f
    val clamped  = rotated.coerceIn(0f, 270f)
    return ((clamped / 270f) * 99f + 1f).toInt().coerceIn(1, 100)
}
