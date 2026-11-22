package com.eumeter.app.ui.components.pulse

import com.eumeter.look.EuLabel
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.Notes
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.eumeter.app.ui.components.TagPickerSection
import com.eumeter.app.ui.components.pulse.internal.AudioSheet
import com.eumeter.app.ui.components.pulse.internal.HueButton
import com.eumeter.app.ui.components.pulse.internal.HueFieldCanvas
import com.eumeter.app.ui.components.pulse.internal.NoteButton
import com.eumeter.ui.theme.ArcHigh
import com.eumeter.ui.theme.ArcLow
import com.eumeter.ui.theme.ArcMid
import com.eumeter.ui.capture.PostPulseChip
import com.eumeter.app.ui.components.pulse.internal.PulseArcCanvas
import com.eumeter.app.ui.components.pulse.internal.PulseButton
import com.eumeter.app.ui.components.pulse.internal.computeArcAngles
import com.eumeter.app.ui.components.pulse.internal.hueArcColorAt
import com.eumeter.app.ui.components.pulse.internal.hueArcContains
import com.eumeter.app.ui.screens.pulse.EntryOrigin
import com.eumeter.app.ui.screens.pulse.PendingEntry
import com.eumeter.app.ui.screens.pulse.PulseViewModel
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import kotlin.math.atan2
import kotlin.math.sqrt
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.io.File
import android.net.Uri
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PulseOverlay(
    onNavigateToLog: () -> Unit = {},
    onNavigateToHome: () -> Unit = {},
    isOnHome: Boolean = false,
    onGestureActiveChanged: (Boolean) -> Unit = {},
    onArcAlphaChanged: (Float) -> Unit = {},
    modifier: Modifier = Modifier,
    viewModel: PulseViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val activeRoomIdForPulse by viewModel.activeRoomId.collectAsStateWithLifecycle()
    val activeDrawerUidForPulse by viewModel.activeDrawerUid.collectAsStateWithLifecycle()
    val availableTagNames by viewModel.availableTagNames.collectAsStateWithLifecycle()
    val storageFolderUri by viewModel.storageFolderUri.collectAsStateWithLifecycle()

    val context = LocalContext.current

    // Activity-root view + its on-screen position; needed to translate sheet-popup
    // coords (which live in a separate window) into root-Box coords.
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
    // In the ViewModel (PulseViewModel's draft): they outlive a turn of the phone.
    var showWordSheet           by viewModel::showWordSheet
    var showNoteSheet           by viewModel::showNoteSheet
    var returnToAnnotationSheet by viewModel::returnToAnnotationSheet

    // ── Note-button directional-menu state ────────────────────────────────────
    var noteButtonCenterScreen by remember { mutableStateOf(Offset.Zero) }
    var noteMenuExpanded       by remember { mutableStateOf(false) }
    var noteHoveredIndex       by remember { mutableStateOf<Int?>(null) }
    var showFreeNoteSheet      by remember { mutableStateOf(false) }
    var showAudioSheet         by remember { mutableStateOf(false) }
    var audioAutoStart         by remember { mutableStateOf(false) }
    // The entry currently being annotated (set when annotation sheet opens)
    var annotatingEntry by viewModel::annotatingEntry
    // Field state — seeded from annotatingEntry when sheet opens; kept in the
    // ViewModel so typed text survives a rotation.
    var scoreText   by viewModel::annotationScoreText
    var noteText    by viewModel::annotationNoteText
    var pickedColor by viewModel::annotationColor

    // ── Hex-entry dialog state (alternative to picking colour via hue arc) ────────────────────
    var showHexDialog by remember { mutableStateOf(false) }
    var hexInput      by remember { mutableStateOf("") }
    var hexError      by remember { mutableStateOf(false) }

    // ── Type-specific edit sheet state (AUDIO / FREE_NOTE chip taps) ─────────
    var showNoteEditSheet     by viewModel::showNoteEditSheet
    var noteEditText          by viewModel::noteEditText
    // Non-null when the next AudioSheet save should append to an existing entry
    var audioReplaceTimestamp    by remember { mutableStateOf<Long?>(null) }
    // Pre-loaded duration/text when re-opening AudioSheet for an existing entry
    var audioSheetInitialDurationMs by remember { mutableLongStateOf(0L) }
    var audioSheetInitialNoteText   by remember { mutableStateOf("") }
    var audioSheetInitialTags       by remember { mutableStateOf<String?>(null) }
    // Recovered recording from a pending-discard undo
    var audioSheetRecoveredPath     by remember { mutableStateOf("") }
    var audioSheetRecoveredMs       by remember { mutableLongStateOf(0L) }
    // Pending-discard undo chip
    var discardedAudioPath          by remember { mutableStateOf("") }
    var discardedAudioMs            by remember { mutableLongStateOf(0L) }
    var discardedNote               by remember { mutableStateOf("") }
    var discardedReplaceTs          by remember { mutableStateOf<Long?>(null) }
    var discardedInitialMs          by remember { mutableLongStateOf(0L) }
    var showDiscardChip             by remember { mutableStateOf(false) }
    // Shows briefly after the annotator closes with every field cleared.
    var showAnnotationDiscardedChip by remember { mutableStateOf(false) }
    // Free-note discard/undo state.
    var freeNoteDiscardedText       by remember { mutableStateOf("") }
    var showFreeNoteDiscardChip     by remember { mutableStateOf(false) }
    // A live recording session survives in AudioRecorderController — if one
    // exists when the overlay (re)appears (screen was locked, app reopened),
    // bring its sheet back instead of leaving a headless recorder running.
    LaunchedEffect(Unit) {
        if (viewModel.audioRecorder.state.value.phase !=
            com.eumeter.app.data.audio.AudioRecorderController.Phase.IDLE && !showDiscardChip
        ) {
            audioAutoStart = false
            showAudioSheet = true
        }
    }

    // Track which annotation field was last focused so we can restore the IME
    // focus to the same field when the sheet re-opens (e.g. after hue picker).
    var lastFocusedField by viewModel::annotationLastFocusedField
    // Whether to refocus a field (and thus pop the keyboard) when the sheet
    // re-enters composition. True for fresh openings (chip tap); set from the
    // current IME state when leaving the sheet for the hue picker so we can
    // mirror the user's prior keyboard state on return.
    var reopenWithKeyboard by remember { mutableStateOf(true) }
    val noteFocusReq     = remember { FocusRequester() }

    // ── Pulse tap mode state ────────────────────────────────────────────────────
    var pulseTapModeActive by remember { mutableStateOf(false) }
    var tapHasSelection    by remember { mutableStateOf(false) }
    var lastTapValue       by remember { mutableStateOf<Int?>(null) }  // persists across open/close

    // ── Hue panel / drag state ────────────────────────────────────────────────
    var huePanelOpen          by remember { mutableStateOf(false) }
    var hueTapPreviewPos      by remember { mutableStateOf(Offset.Zero) }  // tap-mode preview
    var lastHueTapPos         by remember { mutableStateOf(Offset.Zero) }  // persists across open/close
    var isHueGestureActive    by remember { mutableStateOf(false) }
    var hueDragOffset         by remember { mutableStateOf(Offset.Zero) }
    var hueButtonCenterScreen by remember { mutableStateOf(Offset.Zero) }
    var swatchCenterScreen    by remember { mutableStateOf(Offset.Zero) }
    var screenSize            by remember { mutableStateOf(Size.Zero) }

    val density          = LocalDensity.current
    // Capture sheets on home stop at the greeting bar (HomeHeaderEdge).
    val sheetTopEdgePx = if (isOnHome) com.eumeter.app.ui.screens.home.HomeHeaderEdge.bottomPx.floatValue else 0f
    val hueInnerRadiusPx = with(density) { 40.dp.toPx() }
    val arcMarginPx      = with(density) { 6.dp.toPx() }
    // Outer radius: distance from the hue button to the left screen margin, so the
    // arc's leftmost sweep point lands exactly at the screen edge.
    val hueOuterRadiusPx = if (hueButtonCenterScreen == Offset.Zero || screenSize == Size.Zero)
        with(density) { 260.dp.toPx() }
    else
        (hueButtonCenterScreen.x - arcMarginPx).coerceAtLeast(with(density) { 200.dp.toPx() })

    // Angular range of the arc — computed from where the button actually is on-screen
    // so the arc never bleeds off either edge. Falls back to straight-up when not yet measured.
    val (arcStartDeg, arcSweepDeg) = if (hueButtonCenterScreen == Offset.Zero || screenSize == Size.Zero)
        270f to 0f
    else
        computeArcAngles(hueButtonCenterScreen.x, screenSize.width, hueOuterRadiusPx, arcMarginPx)

    // Cancel button geometry — sits directly above the topmost point of the hue arc.
    val cancelButtonSizeDp  = 64.dp
    val cancelButtonSizePx  = with(density) { cancelButtonSizeDp.toPx() }
    val cancelGapPx         = with(density) { 24.dp.toPx() }
    val cancelHitPaddingPx  = with(density) { 8.dp.toPx() }
    val cancelHitRadiusPx   = cancelButtonSizePx / 2f + cancelHitPaddingPx
    fun cancelCenter(anchor: Offset): Offset = Offset(
        anchor.x,
        anchor.y - hueOuterRadiusPx - cancelGapPx - cancelButtonSizePx / 2f,
    )
    fun isOverCancel(pos: Offset, anchor: Offset): Boolean {
        if (pos == Offset.Zero || anchor == Offset.Zero) return false
        val c  = cancelCenter(anchor)
        val dx = pos.x - c.x
        val dy = pos.y - c.y
        return dx * dx + dy * dy <= cancelHitRadiusPx * cancelHitRadiusPx
    }

    // Hex-entry button — placed at the SAME radial distance from the hue anchor
    // as the cancel ("X") button, but on a 45° upper-left diagonal (roughly
    // bisecting the left half of the arc sweep). Slightly smaller than the X so
    // it doesn't visually compete. Drag/tap onto it opens a free hex colour
    // entry dialog.
    val hexButtonSizeDp = 48.dp
    val hexButtonSizePx = with(density) { hexButtonSizeDp.toPx() }
    val hexHitRadiusPx  = hexButtonSizePx / 2f + cancelHitPaddingPx
    // Distance from anchor to X-button CENTER — reused so hex sits on the same
    // ring around the anchor (i.e., same radial distance from arc centre).
    val hexRingRadiusPx = hueOuterRadiusPx + cancelGapPx + cancelButtonSizePx / 2f
    // 135° in math convention = upper-left diagonal (cos = -√2/2, sin = +√2/2).
    val hexAngleRad = Math.toRadians(135.0)
    fun hexCenter(anchor: Offset): Offset {
        val dx = (hexRingRadiusPx * kotlin.math.cos(hexAngleRad)).toFloat()
        val dy = -(hexRingRadiusPx * kotlin.math.sin(hexAngleRad)).toFloat() // screen y is down
        return Offset(anchor.x + dx, anchor.y + dy)
    }
    fun isOverHex(pos: Offset, anchor: Offset): Boolean {
        if (pos == Offset.Zero || anchor == Offset.Zero) return false
        val c  = hexCenter(anchor)
        val dx = pos.x - c.x
        val dy = pos.y - c.y
        return dx * dx + dy * dy <= hexHitRadiusPx * hexHitRadiusPx
    }

    // Apply a hex string (with or without '#') as the picked colour, using the same
    // commit pathway as the hue arc: log a new hue on Home, or stage it for the
    // annotation sheet. Returns false if the input cannot be parsed.
    fun applyHexColor(raw: String): Boolean {
        val cleaned = raw.trim().removePrefix("#")
        val normalized = when (cleaned.length) {
            3    -> "#" + cleaned.map { "$it$it" }.joinToString("")
            6, 8 -> "#$cleaned"
            else -> return false
        }
        val argb = try { android.graphics.Color.parseColor(normalized) } catch (_: Exception) { return false }
        val opaque = if (cleaned.length == 8) argb else (argb or 0xFF000000.toInt())
        val picked = Color(opaque)
        if (returnToAnnotationSheet) {
            pickedColor = picked
        } else {
            viewModel.logHue(picked.toArgb())
        }
        lastHueTapPos    = Offset.Zero
        hueTapPreviewPos = Offset.Zero
        huePanelOpen     = false
        return true
    }

    val fadeFullPx    = with(density) { 30.dp.toPx() }
    val hueDist       = sqrt(hueDragOffset.x * hueDragOffset.x + hueDragOffset.y * hueDragOffset.y)
    val hueFieldAlpha = when {
        huePanelOpen       -> 1f
        isHueGestureActive -> (hueDist / fadeFullPx).coerceIn(0f, 1f)
        else               -> 0f
    }
    val hueThumbScreen    = hueButtonCenterScreen + hueDragOffset
    var lastHueArcColor   by remember { mutableStateOf(pickedColor) }
    val hueThumbInsideArc = hueArcContains(hueThumbScreen, hueButtonCenterScreen, hueInnerRadiusPx, hueOuterRadiusPx, arcStartDeg, arcSweepDeg)
    val hueThumbColor     = when {
        hueThumbInsideArc ->
            hueArcColorAt(hueThumbScreen, hueButtonCenterScreen, hueInnerRadiusPx, hueOuterRadiusPx, arcStartDeg, arcSweepDeg)
        hueTapPreviewPos != Offset.Zero ->
            hueArcColorAt(hueTapPreviewPos, hueButtonCenterScreen, hueInnerRadiusPx, hueOuterRadiusPx, arcStartDeg, arcSweepDeg)
        else -> lastHueArcColor
    }
    SideEffect { if (hueThumbInsideArc || hueTapPreviewPos != Offset.Zero) lastHueArcColor = hueThumbColor }

    // ── Reopen annotation sheet after hue panel closes ────────────────────────
    LaunchedEffect(huePanelOpen) {
        if (huePanelOpen) {
            // Restore last tap position so the circle is visible on re-open.
            if (lastHueTapPos != Offset.Zero) hueTapPreviewPos = lastHueTapPos
        }
        if (!huePanelOpen && returnToAnnotationSheet) {
            returnToAnnotationSheet = false
            showNoteSheet = true
        }
    }

    // ── Helper: open the appropriate edit/annotation sheet for a specific entry ─
    fun openAnnotationSheet(entry: PendingEntry) {
        // Re-fetch latest state from VM in case a previous save updated the entry
        val latest = uiState.pendingEntries.find { it.originTimestamp == entry.originTimestamp } ?: entry
        annotatingEntry = latest
        // Clear "Saved" chip so the timer resets when the sheet closes again
        savedTimestamps = savedTimestamps - latest.originTimestamp
        viewModel.markAnnotated(latest.originTimestamp)
        when (latest.originType) {
            EntryOrigin.AUDIO -> {
                audioReplaceTimestamp       = latest.originTimestamp
                audioSheetInitialDurationMs = latest.audioDurationMs ?: 0L
                audioSheetInitialNoteText   = latest.noteText ?: ""
                audioAutoStart              = false
                showAudioSheet              = true
            }
            EntryOrigin.FREE_NOTE -> {
                noteEditText = editValue(latest.noteText ?: "")
                showNoteEditSheet = true
            }
            else -> {
                scoreText   = latest.pulseScore?.toString() ?: ""
                noteText    = editValue(latest.noteText ?: "")
                pickedColor = latest.hueColorArgb?.let { Color(it) } ?: Color.Transparent
                reopenWithKeyboard = true
                showNoteSheet = true
            }
        }
    }

    Box(
        modifier = modifier
            .onSizeChanged { screenSize = Size(it.width.toFloat(), it.height.toFloat()) }
            .onGloballyPositioned {
                val loc = IntArray(2)
                activityView.getLocationOnScreen(loc)
                rootOnScreen = loc
            },
    ) {
        // Background hue tint — fills the whole screen with the candidate colour
        if (hueFieldAlpha > 0f) {
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .background(hueThumbColor.copy(alpha = hueFieldAlpha.coerceAtMost(1f))),
            )
        }

        // ── Tap-expanded note-button radial menu ──────────────────────────────
        // Three options fan out from the note button: UP=note, DIAGONAL=word, RIGHT=audio.
        // A full-screen scrim underneath catches taps-outside to collapse the menu.
        if (noteMenuExpanded && noteButtonCenterScreen != Offset.Zero) {
            // Scrim — collapses on tap outside
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .background(Color.Black.copy(alpha = 0.10f))
                    .pointerInput(Unit) {
                        awaitEachGesture {
                            val d = awaitFirstDown(); d.consume()
                            while (true) {
                                val ev = awaitPointerEvent()
                                val c  = ev.changes.firstOrNull { it.id == d.id } ?: break
                                c.consume()
                                if (!c.pressed) { noteMenuExpanded = false; break }
                            }
                        }
                    },
            )
            val optSizeDp  = 40.dp
            val gapPx      = with(density) { 100.dp.toPx() }     // distance from button centre
            val diagPx     = gapPx * 0.707f                     // 45° component
            val halfPx     = with(density) { (optSizeDp / 2).toPx() }
            val cx         = noteButtonCenterScreen.x
            val cy         = noteButtonCenterScreen.y
            // Per-kind room tint: the capture menu shows, before you pick,
            // whether that kind of capture would land IN the room you are
            // standing in (room colour) or in the general record (baseline).
            // Kinds are independent — a room can keep its words and leave
            // its pulses general.
            val notesTintHex by viewModel.captureTintHex("notes")
                .collectAsStateWithLifecycle()
            val audioTintHex by viewModel.captureTintHex("audio")
                .collectAsStateWithLifecycle()
            val notesTint = com.eumeter.ui.util.parseColorOrNull(notesTintHex)
            val audioTint = com.eumeter.ui.util.parseColorOrNull(audioTintHex)
            // Note option — directly UP
            NoteMenuOption(
                icon        = Icons.Outlined.Notes,
                label       = "Quick note",
                description = "Open quick note",
                highlighted = noteHoveredIndex == 0,
                roomTint    = notesTint,
                modifier    = Modifier.offset {
                    IntOffset((cx - halfPx).toInt(), (cy - gapPx - halfPx).toInt())
                },
                onClick = { noteMenuExpanded = false; noteHoveredIndex = null; freeNoteDiscardedText = ""; showFreeNoteSheet = true },
            )
            // Word option — DIAGONAL (NE)
            NoteMenuOption(
                icon        = Icons.Outlined.Edit,
                label       = "Word",
                description = "Open word entry",
                highlighted = noteHoveredIndex == 1,
                roomTint    = notesTint,
                modifier    = Modifier.offset {
                    IntOffset((cx + diagPx - halfPx).toInt(), (cy - diagPx - halfPx).toInt())
                },
                onClick = { noteMenuExpanded = false; noteHoveredIndex = null; showWordSheet = true },
            )
            // Audio option — RIGHT
            NoteMenuOption(
                icon        = Icons.Outlined.Mic,
                label       = "Audio",
                description = "Open audio recorder",
                highlighted = noteHoveredIndex == 2,
                roomTint    = audioTint,
                modifier    = Modifier.offset {
                    IntOffset((cx + gapPx - halfPx).toInt(), (cy - halfPx).toInt())
                },
                onClick = {
                    noteMenuExpanded             = false
                    noteHoveredIndex             = null
                    audioAutoStart               = false
                    audioReplaceTimestamp        = null
                    audioSheetInitialDurationMs  = 0L
                    audioSheetInitialNoteText    = ""
                    audioSheetRecoveredPath      = ""
                    audioSheetRecoveredMs        = 0L
                    showAudioSheet               = true
                },
            )
        }

        // Arc canvas
        AnimatedVisibility(
            visible  = isGestureActive || pulseTapModeActive,
            enter    = fadeIn(tween(120)),
            exit     = fadeOut(tween(200)),
            modifier = Modifier.fillMaxWidth(),
        ) {
            PulseArcCanvas(
                value         = dragValue,
                buttonCenter  = buttonCenterScreen,
                gestureAlpha  = if (pulseTapModeActive && !isGestureActive) 1f else arcAlpha,
                showIndicator = if (pulseTapModeActive && !isGestureActive) tapHasSelection else true,
            )
        }

        // Hue rainbow arc
        HueFieldCanvas(
            alpha          = hueFieldAlpha,
            anchorScreen   = hueButtonCenterScreen,
            innerRadiusPx  = hueInnerRadiusPx,
            outerRadiusPx  = hueOuterRadiusPx,
            arcStartDeg    = arcStartDeg,
            arcSweepDeg    = arcSweepDeg,
            thumbScreenPos = when {
                isHueGestureActive -> hueThumbScreen
                huePanelOpen       -> hueTapPreviewPos
                else               -> Offset.Zero
            },
            thumbColor     = hueThumbColor,
            modifier       = Modifier.matchParentSize(),
        )

        // Tap overlay (panel open, not dragging):
        //   tap inside arc  → move preview circle, no commit
        //   tap outside arc → cancel and close
        //   tap hue button  → commit (handled in HueButton onTap below)
        if (huePanelOpen && !isHueGestureActive) {
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .pointerInput(hueButtonCenterScreen, hueInnerRadiusPx, hueOuterRadiusPx, arcStartDeg, arcSweepDeg) {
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
                                    val insideArc    = hueArcContains(lastPos, hueButtonCenterScreen, hueInnerRadiusPx, hueOuterRadiusPx, arcStartDeg, arcSweepDeg)
                                    val onCancel     = isOverCancel(lastPos, hueButtonCenterScreen)
                                    val onHex        = isOverHex(lastPos, hueButtonCenterScreen)
                                    if (onCancel) {
                                        // Cancel button: clear the selection in both contexts
                                        if (returnToAnnotationSheet) {
                                            pickedColor   = Color.Transparent
                                        }
                                        lastHueTapPos    = Offset.Zero
                                        hueTapPreviewPos = Offset.Zero
                                        huePanelOpen     = false
                                    } else if (onHex) {
                                        // Hex button: close the picker and open a free hex entry dialog
                                        hueTapPreviewPos = Offset.Zero
                                        huePanelOpen     = false
                                        hexInput  = ""
                                        hexError  = false
                                        showHexDialog = true
                                    } else if (insideArc) {
                                        // Preview only — circle moves, nothing committed yet
                                        hueTapPreviewPos = lastPos
                                        lastHueTapPos    = lastPos
                                    } else {
                                        if (returnToAnnotationSheet) {
                                            // Annotator context: save the last previewed color
                                            val posToSave = if (hueTapPreviewPos != Offset.Zero) hueTapPreviewPos else lastHueTapPos
                                            if (posToSave != Offset.Zero) {
                                                pickedColor  = hueArcColorAt(posToSave, hueButtonCenterScreen, hueInnerRadiusPx, hueOuterRadiusPx, arcStartDeg, arcSweepDeg)
                                                lastHueTapPos = posToSave
                                            }
                                        } else {
                                            // Home context: remember circle for re-open, but don't commit
                                            if (hueTapPreviewPos != Offset.Zero) lastHueTapPos = hueTapPreviewPos
                                        }
                                        hueTapPreviewPos = Offset.Zero
                                        huePanelOpen = false
                                    }
                                    break
                                } else if (hueArcContains(lastPos, hueButtonCenterScreen, hueInnerRadiusPx, hueOuterRadiusPx, arcStartDeg, arcSweepDeg)) {
                                    // Dragging inside arc — update preview continuously
                                    hueTapPreviewPos = lastPos
                                }
                            }
                        }
                    },
            )
        }

        // Visible Cancel button — sits directly above the hue arc, anchored to the
        // hue button center so it tracks the arc's position. Shown whenever the hue
        // picker is active (tap-panel open OR drag in progress). Glows when the
        // current finger position is over it and a release would cancel selection.
        if (huePanelOpen || isHueGestureActive) {
            val cancelFingerPos = when {
                isHueGestureActive            -> hueThumbScreen
                hueTapPreviewPos != Offset.Zero -> hueTapPreviewPos
                else                          -> Offset.Zero
            }
            val cancelHovered = isOverCancel(cancelFingerPos, hueButtonCenterScreen)
            val cancelScale by animateFloatAsState(
                targetValue = if (cancelHovered) 1.18f else 1f,
                animationSpec = tween(120),
                label = "cancelScale",
            )
            val cancelOffsetX = (hueButtonCenterScreen.x - cancelButtonSizePx / 2f).toInt()
            val cancelOffsetY = (hueButtonCenterScreen.y - hueOuterRadiusPx - cancelGapPx - cancelButtonSizePx).toInt()
            Surface(
                onClick = {
                    if (returnToAnnotationSheet) pickedColor = Color.Transparent
                    lastHueTapPos    = Offset.Zero
                    hueTapPreviewPos = Offset.Zero
                    huePanelOpen     = false
                },
                shape         = CircleShape,
                color         = if (cancelHovered) Color.White.copy(alpha = 0.92f)
                                else Color.Black.copy(alpha = 0.55f),
                contentColor  = if (cancelHovered) Color.Black else Color.White,
                modifier      = Modifier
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

            // Hex-entry button — sibling of the cancel button. Same operational and
            // visual behaviour (tap or drag-release), but instead of clearing the
            // selection it opens a free hex colour entry dialog.
            val hexHovered = isOverHex(cancelFingerPos, hueButtonCenterScreen)
            val hexScale by animateFloatAsState(
                targetValue   = if (hexHovered) 1.18f else 1f,
                animationSpec = tween(120),
                label         = "hexScale",
            )
            val hexCenterPx = hexCenter(hueButtonCenterScreen)
            val hexOffsetX  = (hexCenterPx.x - hexButtonSizePx / 2f).toInt()
            val hexOffsetY  = (hexCenterPx.y - hexButtonSizePx / 2f).toInt()
            Surface(
                onClick = {
                    hueTapPreviewPos = Offset.Zero
                    huePanelOpen     = false
                    hexInput  = ""
                    hexError  = false
                    showHexDialog = true
                },
                shape         = CircleShape,
                color         = if (hexHovered) Color.White.copy(alpha = 0.92f)
                                else Color.Black.copy(alpha = 0.55f),
                contentColor  = if (hexHovered) Color.Black else Color.White,
                modifier      = Modifier
                    .offset { IntOffset(hexOffsetX, hexOffsetY) }
                    .scale(hexScale)
                    .size(hexButtonSizeDp)
                    .border(
                        width = if (hexHovered) 3.dp else 0.dp,
                        color = if (hexHovered) Color.White else Color.Transparent,
                        shape = CircleShape,
                    ),
            ) {
                Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                    Text(
                        text  = "#",
                        style = MaterialTheme.typography.titleMedium,
                    )
                }
            }
        }

        // Pulse tap-mode overlay: tap/drag inside arc updates value; tap outside cancels.
        if (pulseTapModeActive && !isGestureActive) {
            val arcRadiusPx  = kotlin.math.min(buttonCenterScreen.x, buttonCenterScreen.y) * 0.82f
            val strokeHalfPx = with(density) { 14.dp.toPx() }
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .pointerInput(buttonCenterScreen, arcRadiusPx, strokeHalfPx) {
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            down.consume()
                            while (true) {
                                val event  = awaitPointerEvent()
                                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                change.consume()
                                if (!change.pressed) {
                                    val dx   = change.position.x - buttonCenterScreen.x
                                    val dy   = change.position.y - buttonCenterScreen.y
                                    val dist = sqrt(dx * dx + dy * dy)
                                    val onArc = dist >= arcRadiusPx - strokeHalfPx &&
                                                dist <= arcRadiusPx + strokeHalfPx &&
                                                pulseArcAngleInRange(dx, dy)
                                    if (onArc) {
                                        dragValue = angleToValue(buttonCenterScreen, change.position)
                                        tapHasSelection = true
                                        lastTapValue = dragValue
                                    } else {
                                        // Outside arc — cancel, keep current value
                                        pulseTapModeActive = false
                                        onGestureActiveChanged(false)
                                    }
                                    break
                                } else if (event.type == PointerEventType.Move) {
                                    val dx   = change.position.x - buttonCenterScreen.x
                                    val dy   = change.position.y - buttonCenterScreen.y
                                    val dist = sqrt(dx * dx + dy * dy)
                                    if (dist >= arcRadiusPx - strokeHalfPx &&
                                        dist <= arcRadiusPx + strokeHalfPx &&
                                        pulseArcAngleInRange(dx, dy)) {
                                        dragValue = angleToValue(buttonCenterScreen, change.position)
                                        tapHasSelection = true
                                        lastTapValue = dragValue
                                    }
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
                            EntryOrigin.PULSE     -> "Pulse ${entry.pulseScore}  ·  tap to edit"
                            EntryOrigin.NOTE      -> "Word  ·  tap to edit"
                            EntryOrigin.HUE       -> "Hue  ·  tap to edit"
                            EntryOrigin.FREE_NOTE -> "Quick note  ·  tap to edit"
                            EntryOrigin.AUDIO     -> "Audio  ·  tap to edit"
                        }
                        PostPulseChip(
                            label         = label,
                            onTap         = { openAnnotationSheet(entry) },
                            onExpire      = { viewModel.dismissEntry(entry.originTimestamp) },
                            autoDismissMs = 8_000L,
                        )
                    }
                    if (savedTimestamps.contains(entry.originTimestamp)) {
                        val savedLabel = when (entry.originType) {
                            EntryOrigin.FREE_NOTE, EntryOrigin.AUDIO -> "Saved  ·  tap to edit"
                            else -> "Saved"
                        }
                        PostPulseChip(
                            label         = savedLabel,
                            onTap         = { openAnnotationSheet(entry) },
                            onExpire      = { viewModel.dismissEntry(entry.originTimestamp) },
                            autoDismissMs = 4_000L,
                        )
                    }
                }
            }

            // Brief "Discarded" chip after an annotator close that wiped all fields.
            if (showAnnotationDiscardedChip) {
                PostPulseChip(
                    label         = "Discarded",
                    onTap         = {},
                    onExpire      = { showAnnotationDiscardedChip = false },
                    autoDismissMs = 3_000L,
                )
            }

            // Discard-undo chip — same position/appearance as the other chips above
            if (showDiscardChip) {
                PostPulseChip(
                    label         = "Discarded \u00b7 tap to recover",
                    autoDismissMs = 3100L,
                    onTap         = {
                        showDiscardChip             = false
                        audioReplaceTimestamp       = discardedReplaceTs
                        audioSheetInitialDurationMs = discardedInitialMs
                        audioSheetInitialNoteText   = discardedNote
                        audioAutoStart              = false
                        audioSheetRecoveredPath     = discardedAudioPath
                        audioSheetRecoveredMs       = discardedAudioMs
                        showAudioSheet              = true
                    },
                    onExpire      = {
                        // The parked session (recorder, mic service, file) is
                        // discarded by the controller; a leftover recovered
                        // file from a DEAD session is deleted separately.
                        val sessionPath = viewModel.audioRecorder.state.value.path
                        viewModel.audioRecorder.discardAndDelete()
                        val path = discardedAudioPath
                        if (path.isNotEmpty() && path != sessionPath) {
                            viewModel.audioRecorder.deleteAudioFile(path)
                        }
                        discardedAudioPath      = ""
                        audioSheetRecoveredPath = ""
                        audioSheetRecoveredMs   = 0L
                        showDiscardChip         = false
                    },
                )
            }

            // Free-note discard-undo chip
            if (showFreeNoteDiscardChip) {
                PostPulseChip(
                    label         = "Discarded \u00b7 tap to undo",
                    autoDismissMs = 4_000L,
                    onTap         = {
                        showFreeNoteDiscardChip = false
                        showFreeNoteSheet       = true
                    },
                    onExpire      = {
                        freeNoteDiscardedText   = ""
                        showFreeNoteDiscardChip = false
                    },
                )
            }

            // Button row. The note and hue buttons sit TRULY in the corners
            // (4dp side gutter, bottom-aligned under the taller pulse button):
            // once the grid fills up people reach for them by feel, so the
            // corner itself is the landmark — no inset to overshoot.
            Row(
                modifier              = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment     = Alignment.CenterVertically,
            ) {
                // Note button — drag reveals radial menu, release on option fires it; tap toggles menu
                NoteButton(
                    hasRecentPulse     = false,
                    // A tap while a home drawer is open only puts the drawer away.
                    onTap              = { if (!com.eumeter.app.ui.OpenDrawerGate.closeIfOpen()) noteMenuExpanded = !noteMenuExpanded },
                    onDragMenuReveal   = { noteMenuExpanded = true },
                    onDragUpdate       = { dragPos ->
                        if (noteMenuExpanded && noteButtonCenterScreen != Offset.Zero) {
                            val gapPx    = with(density) { 100.dp.toPx() }
                            val diagPx   = gapPx * 0.707f
                            val cancelPx = with(density) { 70.dp.toPx() }
                            val cx       = noteButtonCenterScreen.x
                            val cy       = noteButtonCenterScreen.y
                            val ddx      = dragPos.x - cx
                            val ddy      = dragPos.y - cy
                            if (ddx * ddx + ddy * ddy < cancelPx * cancelPx) {
                                noteHoveredIndex = null
                            } else {
                                fun dist2(ox: Float, oy: Float): Float {
                                    val dx = dragPos.x - ox; val dy = dragPos.y - oy
                                    return dx * dx + dy * dy
                                }
                                val d0 = dist2(cx,          cy - gapPx)
                                val d1 = dist2(cx + diagPx, cy - diagPx)
                                val d2 = dist2(cx + gapPx,  cy)
                                noteHoveredIndex = when {
                                    d0 <= d1 && d0 <= d2 -> 0
                                    d1 <= d2             -> 1
                                    else                 -> 2
                                }
                            }
                        }
                    },
                    onDragReleaseAt    = { releasePos, _ ->
                        noteMenuExpanded = false
                        noteHoveredIndex = null
                        if (noteButtonCenterScreen != Offset.Zero) {
                            val cx        = noteButtonCenterScreen.x
                            val cy        = noteButtonCenterScreen.y
                            // Cancel if the finger returned close to the button centre
                            val cancelR   = with(density) { 70.dp.toPx() }
                            val rdx       = releasePos.x - cx
                            val rdy       = releasePos.y - cy
                            if (rdx * rdx + rdy * rdy >= cancelR * cancelR) {
                                val gapPx  = with(density) { 100.dp.toPx() }
                                val diagPx = gapPx * 0.707f
                                fun dist2(ox: Float, oy: Float): Float {
                                    val dx = releasePos.x - ox; val dy = releasePos.y - oy
                                    return dx * dx + dy * dy
                                }
                                val d0 = dist2(cx,          cy - gapPx)
                                val d1 = dist2(cx + diagPx, cy - diagPx)
                                val d2 = dist2(cx + gapPx,  cy)
                                when {
                                    d0 <= d1 && d0 <= d2 -> showFreeNoteSheet = true
                                    d1 <= d2             -> showWordSheet = true
                                    else                 -> {
                                        audioAutoStart              = true
                                        audioReplaceTimestamp       = null
                                        audioSheetInitialDurationMs = 0L
                                        audioSheetInitialNoteText   = ""
                                        audioSheetRecoveredPath     = ""
                                        audioSheetRecoveredMs       = 0L
                                        showAudioSheet              = true
                                    }
                                }
                            }
                        }
                    },
                    onButtonPositioned = { noteButtonCenterScreen = it },
                    onDragProgress     = { onArcAlphaChanged(it) },
                    modifier           = Modifier.align(Alignment.Bottom),
                )

                // Pulse button
                PulseButton(
                    isActive           = isGestureActive || pulseTapModeActive,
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
                    onSingleTap        = {
                        if (!isOnHome) {
                            onNavigateToHome()
                        } else if (activeRoomIdForPulse != null || activeDrawerUidForPulse != null) {
                            // Inside a room or a drawer (a cabinet view; its
                            // search box lives under the drawer and closes
                            // with it) the button is the door back to the
                            // REAL top-level home — never a pulse capture.
                            viewModel.exitRoomToHome()
                        } else if (pulseTapModeActive) {
                            // Commit only if user actually selected a value
                            val hadSelection   = tapHasSelection
                            pulseTapModeActive = false
                            tapHasSelection    = false
                            onGestureActiveChanged(false)
                            if (hadSelection) {
                                lastTapValue = dragValue
                                viewModel.logPulse(dragValue)
                            }
                        } else {
                            // Enter tap mode — preselect last tap value if any
                            val seed = lastTapValue
                            if (seed != null) {
                                dragValue       = seed
                                tapHasSelection = true
                            } else {
                                tapHasSelection = false
                            }
                            pulseTapModeActive = true
                            onGestureActiveChanged(true)
                        }
                    },
                    onGestureEnd       = { committed ->
                        isGestureActive = false
                        onGestureActiveChanged(false); onArcAlphaChanged(0f)
                        if (committed) viewModel.logPulse(dragValue)
                    },
                )

                // Hue button — always creates a new hue entry
                HueButton(
                    isActive           = isHueGestureActive || huePanelOpen,
                    onTap              = {
                        // A tap while a home drawer is open only puts the drawer away.
                        if (!huePanelOpen && com.eumeter.app.ui.OpenDrawerGate.closeIfOpen()) return@HueButton
                        if (huePanelOpen) {
                            // Commit: use current preview, or fall back to last remembered position
                            val posToCommit = if (hueTapPreviewPos != Offset.Zero) hueTapPreviewPos else lastHueTapPos
                            if (posToCommit != Offset.Zero) {
                                val picked = hueArcColorAt(posToCommit, hueButtonCenterScreen, hueInnerRadiusPx, hueOuterRadiusPx, arcStartDeg, arcSweepDeg)
                                pickedColor   = picked
                                if (returnToAnnotationSheet) {
                                    // Annotator: remember selection so re-opening shows it.
                                    lastHueTapPos = posToCommit
                                } else {
                                    // Home: register the hue and clear selection so next open is fresh.
                                    viewModel.logHue(picked.toArgb())
                                    lastHueTapPos = Offset.Zero
                                }
                            }
                            hueTapPreviewPos = Offset.Zero
                            huePanelOpen = false
                        } else {
                            huePanelOpen = true
                        }
                    },
                    onButtonPositioned = { hueButtonCenterScreen = it },
                    onGestureStart     = {
                        isHueGestureActive = true; hueDragOffset = Offset.Zero
                    },
                    onDrag             = { hueDragOffset = it },
                    onGestureEnd       = { committed ->
                        val thumb     = hueButtonCenterScreen + hueDragOffset
                        val onCancel  = isOverCancel(thumb, hueButtonCenterScreen)
                        val onHex     = isOverHex(thumb, hueButtonCenterScreen)
                        val insideArc = hueArcContains(thumb, hueButtonCenterScreen, hueInnerRadiusPx, hueOuterRadiusPx, arcStartDeg, arcSweepDeg)
                        if (onCancel) {
                            // Released over the cancel button — discard, don't commit.
                            lastHueTapPos    = Offset.Zero
                            hueTapPreviewPos = Offset.Zero
                        } else if (onHex) {
                            // Released over the hex button — open free hex entry dialog.
                            lastHueTapPos    = Offset.Zero
                            hueTapPreviewPos = Offset.Zero
                            hexInput  = ""
                            hexError  = false
                            showHexDialog = true
                        } else if (committed && insideArc) {
                            val picked = hueArcColorAt(thumb, hueButtonCenterScreen, hueInnerRadiusPx, hueOuterRadiusPx, arcStartDeg, arcSweepDeg)
                            pickedColor = picked
                            viewModel.logHue(picked.toArgb())
                            // Drag-commit on home: ensure no leftover selection state for next open.
                            lastHueTapPos    = Offset.Zero
                            hueTapPreviewPos = Offset.Zero
                        }
                        isHueGestureActive = false; hueDragOffset = Offset.Zero
                    },
                    modifier           = Modifier.align(Alignment.Bottom),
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
                val note      = noteText.text.trim().ifBlank { null }
                val colorArgb = if (pickedColor.alpha > 0f) pickedColor.toArgb() else null
                // If every field is blank the entry is fully empty — discard it
                // entirely rather than showing "Saved". Audio entries never reach
                // this path (they have their own sheet), so only score/note/color count.
                val everythingGone = score == null && note == null && colorArgb == null
                if (everythingGone) {
                    viewModel.discardEntry(entry.originTimestamp)
                    showAnnotationDiscardedChip = true
                    pendingDismiss = true
                    return@closer
                }
                // Partial clear: delete each removed field from the DB.
                if (score == null && entry.pulseScore != null) viewModel.clearScore(entry.originTimestamp)
                if (note == null && entry.noteText != null) viewModel.clearNote(entry.originTimestamp)
                if (colorArgb == null && entry.hueColorArgb != null) viewModel.clearHue(entry.originTimestamp)
                if (score != null || note != null || colorArgb != null) {
                    viewModel.saveAnnotation(entry.originTimestamp, score, note, colorArgb)
                }
                savedTimestamps = savedTimestamps + entry.originTimestamp
                pendingDismiss = true
            }
            BackHandler { commitAndClose() }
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
            val sheetFocusManager    = LocalFocusManager.current
            val sheetKeyboardCtrl    = LocalSoftwareKeyboardController.current
            // Live IME-open state read at this level (BEFORE the wrapper consumes
            // the inset below). Used by the swatch gesture to remember whether
            // the keyboard should reappear after a hue round-trip.
            val imeBottomPxOuter = WindowInsets.ime.getBottom(density)
            val imeOpenLive      = androidx.compose.runtime.rememberUpdatedState(imeBottomPxOuter > 0)
            // KEYBOARD FIX: windowInsetsPadding with ime.union(navigationBars) is the
            // correct approach — it takes max(IME, navBar) at the bottom edge, covering
            // both keyboard-open and keyboard-closed without double-stacking.
            // DO NOT change to imePadding() alone or navigationBarsPadding() alone — either
            // causes the keyboard to cover the annotator sheet in some states.
            // DO NOT stack both modifiers separately — that double-counts when keyboard is open.
            // Any change here MUST be tested: open annotator sheet → tap note field → keyboard
            // should push the sheet up, not hide behind it.
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .windowInsetsPadding(WindowInsets.ime.union(WindowInsets.navigationBars)),
            ) {
            // Capped below home's greeting bar / the status bar, like InlineBottomSheet.
            val annotatorStatusTop = maxOf(
                WindowInsets.statusBars.asPaddingValues().calculateTopPadding(),
                with(density) { sheetTopEdgePx.toDp() },
            )
            Surface(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(top = annotatorStatusTop + 8.dp)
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
                    // Pulse horizontal slider — drag left/right to set 1-100
                    val pulseDisplayValue = scoreText.trim().toIntOrNull()
                    var sliderBarWidthPx by remember { mutableIntStateOf(0) }
                    Row(
                        modifier              = Modifier.fillMaxWidth(),
                        verticalAlignment     = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        // Clear score button
                        Box(
                            modifier = Modifier
                                .size(48.dp, 56.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant)
                                .clickable { scoreText = "" },
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text  = "×",
                                style = MaterialTheme.typography.titleLarge,
                                color = if (pulseDisplayValue != null)
                                    MaterialTheme.colorScheme.onSurface
                                else
                                    MaterialTheme.colorScheme.onSurface.copy(alpha = 0.3f),
                            )
                        }
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(56.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(Brush.horizontalGradient(listOf(ArcLow, ArcMid, ArcHigh)))
                                .onSizeChanged { sliderBarWidthPx = it.width }
                                .pointerInput(Unit) {
                                    awaitEachGesture {
                                        val down = awaitFirstDown()
                                        down.consume()
                                        if (sliderBarWidthPx > 0) {
                                            val t = (down.position.x / sliderBarWidthPx).coerceIn(0f, 1f)
                                            scoreText = ((t * 99f).toInt() + 1).coerceIn(1, 100).toString()
                                        }
                                        while (true) {
                                            val event  = awaitPointerEvent()
                                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                            change.consume()
                                            if (!change.pressed) break
                                            if (event.type == PointerEventType.Move && sliderBarWidthPx > 0) {
                                                val t = (change.position.x / sliderBarWidthPx).coerceIn(0f, 1f)
                                                scoreText = ((t * 99f).toInt() + 1).coerceIn(1, 100).toString()
                                            }
                                        }
                                    }
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            if (pulseDisplayValue != null && sliderBarWidthPx > 0) {
                                Canvas(modifier = Modifier.fillMaxSize()) {
                                    val t = (pulseDisplayValue - 1) / 99f
                                    val x = t * size.width
                                    drawLine(
                                        color       = Color.White.copy(alpha = 0.55f),
                                        start       = Offset(x, 0f),
                                    end         = Offset(x, size.height),
                                    strokeWidth = 3.dp.toPx(),
                                )
                            }
                        }
                        Text(
                            text  = pulseDisplayValue?.toString() ?: "pulse",
                            style = if (pulseDisplayValue != null) MaterialTheme.typography.titleLarge
                                    else MaterialTheme.typography.bodyMedium,
                            color = if (pulseDisplayValue != null) Color.White
                                    else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        }  // closes slider Box
                    }  // closes Row
                    // Word + hue swatch side by side.
                    // Recorded time — the retroactive correction, BEHIND A TAP.
                    //
                    // EntryTimeField is six scrolling wheel columns plus a
                    // header, a zone label and a drift readout, and it sat
                    // open between the score and the word every single time
                    // the patch appeared — dominating a sheet whose job is
                    // "add a word to what you just captured" with a
                    // correction almost nobody is making (Jim). Worse, it
                    // applies on every settled scroll, so a stray brush of a
                    // wheel silently re-dated the whole capture group.
                    //
                    // One quiet line now says when the capture happened, and
                    // opens the wheels only if that is what you came for.
                    annotatingEntry?.let { ae ->
                        var editingTime by remember(ae.originTimestamp) { mutableStateOf(false) }
                        if (editingTime) {
                            com.eumeter.ui.time.EntryTimeField(
                                timestamp   = ae.originTimestamp,
                                tzOffsetMin = null,
                                resetKey    = ae.originTimestamp,
                                onApply     = { newTs ->
                                    viewModel.updateEntryTime(ae.originTimestamp, newTs)
                                    annotatingEntry = ae.copy(originTimestamp = newTs)
                                },
                            )
                        } else {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { editingTime = true }
                                    .padding(vertical = 4.dp),
                            ) {
                                Text(
                                    text  = com.eumeter.look.EuClock.time(java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.getDefault())
                                        .format(java.util.Date(ae.originTimestamp))),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text  = "edit time",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            }
                        }
                    }
                    Row(
                        modifier              = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment     = Alignment.CenterVertically,
                    ) {
                        // IN-ROOM TINT: while a word written here would be kept
                        // in the room you are standing in, the field wears the
                        // ROOM's colour — baseline colour means it goes to the
                        // general record. Same inputs as the capture stamp, so
                        // the colour can never disagree with where it lands.
                        val noteTintHex by viewModel.captureTintHex("notes")
                            .collectAsStateWithLifecycle()
                        val noteTint = com.eumeter.ui.util.parseColorOrNull(noteTintHex)
                        OutlinedTextField(
                            value         = noteText,
                            onValueChange = { noteText = it },
                            placeholder   = {
                                Text(if (noteTint != null) "word · in room" else "word")
                            },
                            singleLine    = false,
                            maxLines      = 4,
                            colors        = if (noteTint != null) {
                                androidx.compose.material3.OutlinedTextFieldDefaults.colors(
                                    focusedBorderColor   = noteTint,
                                    unfocusedBorderColor = noteTint.copy(alpha = 0.7f),
                                    cursorColor          = noteTint,
                                    focusedLabelColor    = noteTint,
                                )
                            } else {
                                androidx.compose.material3.OutlinedTextFieldDefaults.colors()
                            },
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
                                                    if (reopenWithKeyboard) {
                                                        noteFocusReq.requestFocus()
                                                    }
                                                }
                                                break
                                            }
                                            change.consume()
                                            if (!change.pressed) {
                                                if (activated) {
                                                    val thumb        = swatchCenterScreen + hueDragOffset
                                                    val onCancel     = isOverCancel(thumb, swatchCenterScreen)
                                                    val onHex        = isOverHex(thumb, swatchCenterScreen)
                                                    if (onCancel) {
                                                        pickedColor = Color.Transparent
                                                    } else if (onHex) {
                                                        hexInput  = ""
                                                        hexError  = false
                                                        showHexDialog = true
                                                    } else if (hueArcContains(thumb, swatchCenterScreen, hueInnerRadiusPx, hueOuterRadiusPx, arcStartDeg, arcSweepDeg)) {
                                                        pickedColor = hueArcColorAt(thumb, swatchCenterScreen, hueInnerRadiusPx, hueOuterRadiusPx, arcStartDeg, arcSweepDeg)
                                                    }
                                                    isHueGestureActive = false
                                                    hueDragOffset = Offset.Zero
                                                    if (reopenWithKeyboard) {
                                                        noteFocusReq.requestFocus()
                                                    }
                                                } else {
                                                    returnToAnnotationSheet = true
                                                    hueButtonCenterScreen = swatchCenterScreen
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
                        FilledTonalButton(onClick = { commitAndClose() }) { EuLabel("Save") }
                    }
                }
            }
            }
            // Restore focus to note field if keyboard was up when sheet re-opens.
            LaunchedEffect(Unit) {
                if (reopenWithKeyboard) {
                    noteFocusReq.requestFocus()
                }
            }
        }
    }

    // ── Back-press: close whichever overlay is open ───────────────────────────
    BackHandler(enabled = noteMenuExpanded || showWordSheet || showFreeNoteSheet || showAudioSheet || showNoteEditSheet || huePanelOpen || pulseTapModeActive) {
        when {
            noteMenuExpanded   -> noteMenuExpanded = false
            showWordSheet      -> showWordSheet = false
            showFreeNoteSheet  -> showFreeNoteSheet = false
            showAudioSheet     -> showAudioSheet = false
            showNoteEditSheet  -> showNoteEditSheet = false
            huePanelOpen       -> { hueTapPreviewPos = Offset.Zero; huePanelOpen = false }
            pulseTapModeActive -> { pulseTapModeActive = false; onGestureActiveChanged(false) }
        }
    }

    // ── Simple word sheet (drag-diagonal / Word) ──────────────────────────────
    if (showWordSheet) {
        var wordText       by remember { mutableStateOf("") }
        var wordTags       by remember { mutableStateOf<String?>(null) }
        val wordFocus      = remember { FocusRequester() }
        InlineBottomSheet(
            topEdgePx = sheetTopEdgePx,
            onDismiss = {
                val trimmed = wordText.trim()
                if (trimmed.isNotBlank()) viewModel.logNote(trimmed, wordTags)
                showWordSheet = false
            },
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                // The WRITING scrolls; Save stays PINNED below it. A long
                // note or a grown tag list used to push the Save button off
                // the bottom of the sheet — the one control a capture sheet
                // must never lose. weight(fill = false) caps the scrolled
                // region at the leftover space without stretching a short
                // sheet.
                Column(
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .verticalScroll(rememberScrollState()),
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
                TagPickerSection(
                    currentTags   = wordTags,
                    availableTags = availableTagNames,
                    onTagsChanged = { wordTags = it },
                    onCreateTag   = { viewModel.addTag(it) },
                    modifier      = Modifier.fillMaxWidth(),
                )
                }
                Row(
                    horizontalArrangement = Arrangement.End,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    FilledTonalButton(onClick = {
                        val trimmed = wordText.trim()
                        if (trimmed.isNotBlank()) viewModel.logNote(trimmed, wordTags)
                        wordText = ""
                        showWordSheet = false
                    }) { EuLabel("Save") }
                }
            }
        }
        LaunchedEffect(Unit) { delay(100); wordFocus.requestFocus() }
    }

    // ── Free-note sheet (drag-up / Note) ─────────────────────────────────────
    if (showFreeNoteSheet) {
        // Initialise from discarded text when re-opening via undo; blank on fresh open.
        var freeNoteText  by remember { mutableStateOf(editValue(freeNoteDiscardedText)) }
        var freeNoteTags  by remember { mutableStateOf<String?>(null) }
        val freeNoteFocus = remember { FocusRequester() }
        InlineBottomSheet(
            topEdgePx = sheetTopEdgePx,
            onDismiss = {
                val trimmed = freeNoteText.text.trim()
                if (trimmed.isNotBlank()) viewModel.logFreeNote(trimmed, freeNoteTags)
                freeNoteDiscardedText = ""
                showFreeNoteSheet = false
            },
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .padding(top = 16.dp, bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                // Same pinned-Save rule as the word sheet — see there.
                Column(
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                OutlinedTextField(
                    value         = freeNoteText,
                    onValueChange = { freeNoteText = it },
                    placeholder   = { Text("What's on your mind?") },
                    singleLine    = false,
                    minLines      = 5,
                    maxLines      = 12,
                    modifier      = Modifier.fillMaxWidth().focusRequester(freeNoteFocus),
                )
                TagPickerSection(
                    currentTags   = freeNoteTags,
                    availableTags = availableTagNames,
                    onTagsChanged = { freeNoteTags = it },
                    onCreateTag   = { viewModel.addTag(it) },
                    modifier      = Modifier.fillMaxWidth(),
                )
                }
                Row(
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    // A red bin, not a word — the same Discard as the
                    // standing-note editor's; long press names it.
                    com.eumeter.ui.note.LabelTooltip("Discard") {
                        IconButton(onClick = {
                            val trimmed = freeNoteText.text.trim()
                            freeNoteDiscardedText = trimmed
                            if (trimmed.isNotBlank()) showFreeNoteDiscardChip = true
                            freeNoteText = TextFieldValue("")
                            freeNoteTags = null
                            showFreeNoteSheet = false
                        }) {
                            Icon(
                                imageVector        = Icons.Outlined.Delete,
                                contentDescription = "Discard",
                                tint               = MaterialTheme.colorScheme.error,
                            )
                        }
                    }
                    FilledTonalButton(onClick = {
                        val trimmed = freeNoteText.text.trim()
                        if (trimmed.isNotBlank()) viewModel.logFreeNote(trimmed, freeNoteTags)
                        freeNoteDiscardedText = ""
                        freeNoteText = TextFieldValue("")
                        freeNoteTags = null
                        showFreeNoteSheet = false
                    }) { EuLabel("Save") }
                }
            }
        }
        LaunchedEffect(Unit) { delay(100); freeNoteFocus.requestFocus() }
    }

    // ── Audio recording sheet (drag-right / Audio) ────────────────────────────
    if (showAudioSheet) {
        val addToTs = audioReplaceTimestamp
        AudioSheet(
            audio               = viewModel.audioRecorder,
            autoStart           = audioAutoStart,
            initialDurationMs   = audioSheetInitialDurationMs,
            initialNoteText     = audioSheetInitialNoteText,
            initialTags         = audioSheetInitialTags,
            tagsFolded          = audioReplaceTimestamp != null,
            availableTags       = availableTagNames,
            onCreateTag         = { viewModel.addTag(it) },
            recoveredAudioPath  = audioSheetRecoveredPath,
            recoveredDurationMs = audioSheetRecoveredMs,
            storageFolderUri    = storageFolderUri,
            onDiscardPending    = { path, ms, note ->
                discardedAudioPath = path
                discardedAudioMs   = ms
                discardedNote      = note
                discardedReplaceTs = audioReplaceTimestamp
                discardedInitialMs = audioSheetInitialDurationMs
                showDiscardChip    = true
            },
            onSave            = { path, ms, text, tags ->
                if (addToTs != null) {
                    // Edit mode: add new segment if there is one, save text separately.
                    if (path.isNotEmpty() && ms > 500L) {
                        viewModel.addAudioSegment(addToTs, path, ms)
                    }
                    if (!text.isNullOrBlank()) {
                        viewModel.saveAnnotation(addToTs, null, text, null)
                    }
                    savedTimestamps       = savedTimestamps + addToTs
                    audioReplaceTimestamp = null
                } else if (path.isNotEmpty()) {
                    viewModel.logAudio(path, ms, text, tags)
                } else if (!text.isNullOrBlank()) {
                    // Words typed with no audio behind them are still words:
                    // they used to vanish here. Kept as a quick note.
                    viewModel.logFreeNote(text, tags)
                }
            },
            onDismiss = {
                // Reset initial params so the next fresh open starts clean.
                audioSheetInitialDurationMs = 0L
                audioSheetInitialNoteText   = ""
                audioSheetInitialTags       = null
                // Keep recoveredPath/Ms if a discard chip is pending — the chip
                // needs them to reopen the sheet.
                if (!showDiscardChip) {
                    audioSheetRecoveredPath = ""
                    audioSheetRecoveredMs   = 0L
                }
                showAudioSheet = false
            },
        )
    }

    // ── Note edit sheet (chip tap on FREE_NOTE entry) ─────────────────────────
    // Simpler than the full annotator: just free text.
    if (showNoteEditSheet) {
        val noteEditEntry  = annotatingEntry
        val noteEditFocus  = remember { FocusRequester() }
        var noteEditTags by remember(noteEditEntry?.noteId) { mutableStateOf(noteEditEntry?.noteTags) }
        InlineBottomSheet(
            topEdgePx = sheetTopEdgePx,
            onDismiss = {
                val text = noteEditText.text.trim()
                if (noteEditEntry != null) {
                    if (text.isNotBlank()) {
                        viewModel.saveAnnotation(noteEditEntry.originTimestamp, null, text, null)
                        savedTimestamps = savedTimestamps + noteEditEntry.originTimestamp
                    } else if (noteEditEntry.noteText != null) {
                        // Note cleared — entry is now fully empty; discard it.
                        viewModel.discardEntry(noteEditEntry.originTimestamp)
                        showAnnotationDiscardedChip = true
                    }
                }
                showNoteEditSheet = false
            },
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                // Same pinned-Save rule as the word sheet — see there.
                Column(
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                TagPickerSection(
                    currentTags   = noteEditTags,
                    availableTags = availableTagNames,
                    onTagsChanged = { t ->
                        noteEditTags = t
                        noteEditEntry?.noteId?.let { viewModel.updateNoteTags(it, t) }
                    },
                    onCreateTag   = { viewModel.addTag(it) },
                    startFolded   = true,
                    modifier      = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value         = noteEditText,
                    onValueChange = { noteEditText = it },
                    placeholder   = { Text("What's on your mind?") },
                    singleLine    = false,
                    maxLines      = 10,
                    modifier      = Modifier.fillMaxWidth().focusRequester(noteEditFocus),
                )
                }
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    TextButton(onClick = { showNoteEditSheet = false }) { EuLabel("Discard", color = MaterialTheme.colorScheme.error) }
                    FilledTonalButton(onClick = {
                        val text = noteEditText.text.trim()
                        if (noteEditEntry != null) {
                            if (text.isNotBlank()) {
                                viewModel.saveAnnotation(noteEditEntry.originTimestamp, null, text, null)
                                savedTimestamps = savedTimestamps + noteEditEntry.originTimestamp
                            } else if (noteEditEntry.noteText != null) {
                                // Note cleared — entry is now fully empty; discard it.
                                viewModel.discardEntry(noteEditEntry.originTimestamp)
                                showAnnotationDiscardedChip = true
                            }
                        }
                        showNoteEditSheet = false
                    }) { EuLabel("Save") }
                }
            }
        }
        LaunchedEffect(Unit) { delay(100); noteEditFocus.requestFocus() }
    }

    // Free hex-colour entry dialog — opened from the hex button on the hue picker.
    // Accepts 3-, 6-, or 8-digit hex (with or without leading '#'). Commits via the
    // same code path as a successful hue-arc pick.
    if (showHexDialog) {
        AlertDialog(
            onDismissRequest = {
                showHexDialog = false
                hexInput = ""
                hexError = false
            },
            title = { Text("Enter hex colour") },
            text  = {
                Column {
                    OutlinedTextField(
                        value         = hexInput,
                        onValueChange = { v ->
                            hexInput = v.take(9)
                            hexError = false
                        },
                        singleLine    = true,
                        label         = { Text("Hex (e.g. #FF8800)") },
                        isError       = hexError,
                        supportingText = if (hexError) {
                            { Text("Not a valid hex colour") }
                        } else null,
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    if (applyHexColor(hexInput)) {
                        showHexDialog = false
                        hexInput = ""
                        hexError = false
                    } else {
                        hexError = true
                    }
                }) { EuLabel("OK") }
            },
            dismissButton = {
                TextButton(onClick = {
                    showHexDialog = false
                    hexInput = ""
                    hexError = false
                }) { EuLabel("Cancel") }
            },
        )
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

/**
 * Returns true if [dx]/[dy] (relative to button centre) falls within the angular
 * range swept by the pulse arc — 135° clockwise for 270° ending at 45° (canvas coords).
 * The excluded notch is 45° < θ < 135° (upper-right quadrant).
 */
private fun pulseArcAngleInRange(dx: Float, dy: Float): Boolean {
    var deg = Math.toDegrees(atan2(dy.toDouble(), dx.toDouble())).toFloat()
    if (deg < 0f) deg += 360f
    return deg >= 135f || deg <= 45f
}

/**
 * One circular option button for the note-button radial menu.
 * Positioned by [modifier] (typically via [Modifier.offset]).
 */
@Composable
private fun NoteMenuOption(
    icon: ImageVector,
    label: String,
    description: String,
    onClick: () -> Unit,
    highlighted: Boolean = false,
    /** The room's colour when a capture of THIS kind would be kept in the
     *  room you are standing in — the selection itself then shows you the
     *  thing is about to be recorded in-room, not outside it. Null = the
     *  general record, baseline colour. */
    roomTint: Color? = null,
    modifier: Modifier = Modifier,
) {
    val scale by animateFloatAsState(
        targetValue = if (highlighted) 1.35f else 1f,
        animationSpec = tween(120),
        label = "noteOptionScale",
    )
    Column(
        modifier            = modifier.scale(scale),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        FilledTonalIconButton(
            onClick  = onClick,
            colors   = when {
                roomTint != null && highlighted ->
                    androidx.compose.material3.IconButtonDefaults.filledIconButtonColors(
                        containerColor = roomTint,
                        contentColor   = com.eumeter.ui.util.contrastingContentColor(roomTint),
                    )
                roomTint != null ->
                    androidx.compose.material3.IconButtonDefaults.filledTonalIconButtonColors(
                        containerColor = roomTint.copy(alpha = 0.30f),
                    )
                highlighted ->
                    androidx.compose.material3.IconButtonDefaults.filledIconButtonColors()
                else ->
                    androidx.compose.material3.IconButtonDefaults.filledTonalIconButtonColors()
            },
            modifier = Modifier.size(40.dp),
        ) {
            Icon(
                imageVector        = icon,
                contentDescription = description,
            )
        }
        Text(
            text  = label,
            style = MaterialTheme.typography.labelSmall,
            color = if (highlighted)
                MaterialTheme.colorScheme.onSurface
            else
                MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f),
        )
    }
}

/**
 * Inline bottom-sheet replacement for [androidx.compose.material3.ModalBottomSheet].
 *
 * Material3's ModalBottomSheet renders inside its own Android `Dialog` window,
 * which sits z-above the activity's content window. That hides the always-
 * visible pulse / note / hue button row owned by [PulseOverlay]. This helper
 * keeps the sheet in the same composition so the parent's later-composed
 * button row stays on top (here it also reserves a bottom strip so the
 * sibling buttons remain visible regardless of compose order).
 */
@Composable
private fun InlineBottomSheet(
    topEdgePx: Float = 0f,
    onDismiss: () -> Unit,
    content: @Composable () -> Unit,
) {
    val imeVisible = WindowInsets.ime.getBottom(LocalDensity.current) > 0
    // The sheet rises no higher than home's greeting bar (HomeHeaderEdge,
    // passed as [topEdgePx] while home is showing), else the status bar.
    // A plain padding whose VALUE varies — never an inserted insets node
    // (see the leave-room freeze note in HomeScreen).
    val statusBarTop = maxOf(
        WindowInsets.statusBars.asPaddingValues().calculateTopPadding(),
        with(LocalDensity.current) { topEdgePx.toDp() },
    )
    Box(
        modifier = Modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.ime.union(WindowInsets.navigationBars))
            .padding(bottom = if (imeVisible) 0.dp else 104.dp),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.45f))
                .clickable(
                    indication        = null,
                    interactionSource = remember { MutableInteractionSource() },
                ) { onDismiss() },
        )
        Surface(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(top = statusBarTop + 8.dp)
                .fillMaxWidth(),
            shape          = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
            color          = MaterialTheme.colorScheme.surfaceContainerLow,
            tonalElevation = 4.dp,
        ) {
            content()
        }
    }
}

/** Prefilled tap-to-edit fields open with the cursor at the END of the text. */
private fun editValue(text: String) = TextFieldValue(text, TextRange(text.length))
