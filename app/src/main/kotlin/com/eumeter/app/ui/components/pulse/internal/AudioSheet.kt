package com.eumeter.app.ui.components.pulse.internal

import androidx.compose.ui.text.style.TextOverflow
import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.Notes
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.scale
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.eumeter.app.data.audio.AudioRecorderController
import com.eumeter.app.ui.components.TagPickerSection
import kotlinx.coroutines.delay
import com.eumeter.ui.util.HoldToDiscard
import com.eumeter.ui.util.HoldToDiscardDialog
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Audio recording bottom sheet — a VIEW over [AudioRecorderController]'s
 * process-owned session. The recorder does not live here: it survives the
 * sheet being dismissed, the app being backgrounded, and the screen locking
 * (a microphone foreground service keeps capture alive). Dismissing the sheet
 * saves; "Discard" parks the session behind an undo chip.
 *
 * [autoStart] = true  (drag path): recording begins immediately when permission is available.
 * [autoStart] = false (tap path):  mic button shown idle; user taps to start.
 *
 * The big mic/pause button supports two modes of interaction:
 *   - **Tap**: toggles record ↔ pause, like a normal button.
 *   - **Hold**: records while finger is down, pauses automatically on release.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AudioSheet(
    audio: AudioRecorderController,
    autoStart: Boolean = false,
    initialDurationMs: Long = 0L,
    initialNoteText: String = "",
    initialTags: String? = null,
    /** Editing an existing recording: tags closed at first, "+ tag" only (Jim, 2026-11-06). */
    tagsFolded: Boolean = false,
    availableTags: List<String> = emptyList(),
    recoveredAudioPath: String = "",
    recoveredDurationMs: Long = 0L,
    storageFolderUri: String? = null,
    onDiscardPending: ((path: String, durationMs: Long, noteText: String) -> Unit)? = null,
    onSave: (filePath: String, durationMs: Long, noteText: String?, tags: String?) -> Unit,
    onCreateTag: (String) -> Unit = {},
    onDismiss: () -> Unit,
    onDelete: (() -> Unit)? = null,
) {
    val context        = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val sheetState     = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    // ── Permission ────────────────────────────────────────────────────────────
    var permissionGranted by remember { mutableStateOf(false) }
    var permissionDenied  by remember { mutableStateOf(false) }
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        permissionGranted = granted
        permissionDenied  = !granted
    }
    LaunchedEffect(Unit) {
        val result = context.checkSelfPermission(Manifest.permission.RECORD_AUDIO)
        permissionGranted = result == android.content.pm.PackageManager.PERMISSION_GRANTED
        if (!permissionGranted) permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
    }

    // ── Recording state — the controller's session is the truth ───────────────
    val recState by audio.state.collectAsState()
    // When the chip reopens the sheet over a LIVE parked session, the
    // controller's accumulated time already includes the "recovered" span —
    // count it only when the session is gone (interrupted / old file).
    val recoveredBaseMs = remember {
        if (audio.state.value.phase != AudioRecorderController.Phase.IDLE) 0L else recoveredDurationMs
    }
    val isRecording = recState.phase == AudioRecorderController.Phase.RECORDING
    val isPaused    = recState.phase == AudioRecorderController.Phase.PAUSED ||
        (recState.phase == AudioRecorderController.Phase.IDLE && recoveredAudioPath.isNotEmpty())
    val audioPath   = recState.path.ifEmpty { recoveredAudioPath }

    var displayedMs by remember {
        mutableLongStateOf(initialDurationMs + recoveredBaseMs + audio.currentTotalMs())
    }

    // ── Note text (optional, shown once recording has started) ────────────────
    var noteText      by remember { mutableStateOf(TextFieldValue(initialNoteText, TextRange(initialNoteText.length))) }
    var showNoteField by remember { mutableStateOf(initialNoteText.isNotEmpty()) }
    var tags          by remember { mutableStateOf(initialTags) }

    // Timer — ticks while recording; always shows prior duration + session total
    LaunchedEffect(isRecording) {
        while (isActive) {
            displayedMs = initialDurationMs + recoveredBaseMs + audio.currentTotalMs()
            if (!isRecording) break
            delay(100L)
        }
    }

    fun finalizeAndClose(save: Boolean) {
        if (save) {
            val session = audio.stopAndRelease()
            val path    = session?.first ?: recoveredAudioPath
            val newMs   = (session?.second ?: 0L) + recoveredBaseMs
            val text    = noteText.text.trim().ifBlank { null }
            if ((path.isNotEmpty() && newMs > 500L) || text != null) {
                onSave(path, newMs, text, tags)
            }
        } else {
            audio.discardAndDelete()
            if (recoveredBaseMs > 0 && recoveredAudioPath.isNotEmpty()) {
                audio.deleteAudioFile(recoveredAudioPath)
            }
        }
        onDismiss()
    }

    fun startOrResume() {
        if (!permissionGranted) return
        when {
            recState.phase == AudioRecorderController.Phase.IDLE -> audio.start(storageFolderUri)
            recState.phase == AudioRecorderController.Phase.PAUSED ->
                // A live paused session resumes; an interrupted one (recorder
                // dead, file already finalized) starts a fresh file.
                if (!audio.resume()) audio.start(storageFolderUri)
            else -> Unit
        }
    }

    // Auto-start on drag path
    LaunchedEffect(permissionGranted) {
        if (autoStart && permissionGranted &&
            recState.phase == AudioRecorderController.Phase.IDLE && recoveredAudioPath.isEmpty()
        ) {
            audio.start(storageFolderUri)
        }
    }

    // ── Pulse animation ───────────────────────────────────────────────────────
    val infiniteTransition = rememberInfiniteTransition(label = "mic_pulse")
    val pulseScale by infiniteTransition.animateFloat(
        initialValue  = 1f,
        targetValue   = 1.22f,
        animationSpec = infiniteRepeatable(tween(700, easing = LinearEasing), RepeatMode.Reverse),
        label         = "mic_scale",
    )
    val pulseAlpha by infiniteTransition.animateFloat(
        initialValue  = 0.35f,
        targetValue   = 0f,
        animationSpec = infiniteRepeatable(tween(700, easing = LinearEasing), RepeatMode.Reverse),
        label         = "mic_alpha",
    )

    fun formatDuration(ms: Long): String {
        val s = ms / 1000
        return "%d:%02d".format(s / 60, s % 60)
    }

    val hasRecordedContent = isRecording || isPaused

    // Discard and Delete are never one tap once there is something to lose
    // (Jim, 2026-11-17: "extra super sure"): each opens the hold dialog,
    // which names the length about to go. Recording carries on underneath
    // until the hold completes, so backing out of the dialog loses nothing.
    var confirmDiscard by remember { mutableStateOf(false) }
    var confirmDelete  by remember { mutableStateOf(false) }

    // ── Tap vs hold gesture on the main button ────────────────────────────────
    // Recording begins the MOMENT the thumb touches down, before we know whether
    // it will be a tap or a hold. That way no audio from the initial contact is lost.
    val HOLD_THRESHOLD_MS = 300L
    var isHolding by remember { mutableStateOf(false) }
    val buttonGestureModifier = Modifier.pointerInput(permissionGranted) {
        awaitEachGesture {
            val down      = awaitFirstDown(requireUnconsumed = false)
            down.consume()
            var holdFired = false

            // Snapshot whether we were already recording before this touch.
            val wasAlreadyRecording =
                audio.state.value.phase == AudioRecorderController.Phase.RECORDING

            if (!wasAlreadyRecording) startOrResume()

            // Arm hold-detection timer; only used to decide tap vs. hold on release.
            val holdJob = coroutineScope.launch {
                delay(HOLD_THRESHOLD_MS)
                holdFired = true
                isHolding = true
            }

            while (true) {
                val event  = awaitPointerEvent()
                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                change.consume()
                if (!change.pressed) {
                    holdJob.cancel()
                    isHolding = false
                    if (!holdFired) {
                        // Short tap: if already recording before this touch, pause.
                        // If we just started on DOWN, keep it running.
                        if (wasAlreadyRecording) audio.pause()
                    } else {
                        // Hold released: pause (walkie-talkie style).
                        audio.pause()
                    }
                    break
                }
            }
            holdJob.cancel()
            isHolding = false
        }
    }

    // In edit mode (initialDurationMs > 0), swiping the sheet away should
    // always save so text edits aren't silently lost.
    val isEditMode = initialDurationMs > 0L
    ModalBottomSheet(
        // Typed words count as content too: a swipe never drops them.
        onDismissRequest = {
            finalizeAndClose(save = hasRecordedContent || isEditMode || noteText.text.isNotBlank())
        },
        sheetState       = sheetState,
    ) {
        Column(
            modifier            = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .imePadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            when {
                permissionDenied -> {
                    Text(
                        text  = "Microphone access denied",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error,
                    )
                }

                !permissionGranted -> {
                    Text(
                        text  = "Requesting microphone…",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                else -> {
                    // Timer
                    Text(
                        text  = formatDuration(displayedMs),
                        style = MaterialTheme.typography.displayMedium,
                        color = when {
                            isRecording -> MaterialTheme.colorScheme.primary
                            isPaused    -> MaterialTheme.colorScheme.onSurfaceVariant
                            else        -> MaterialTheme.colorScheme.onSurface
                        },
                    )

                    // Central action button — tap or hold
                    // Fixed 88 dp so the glow ring never shifts the panel height.
                    Box(modifier = Modifier.size(88.dp), contentAlignment = Alignment.Center) {
                        if (isRecording) {
                            Box(
                                modifier = Modifier
                                    .size(88.dp)
                                    .scale(pulseScale)
                                    .alpha(pulseAlpha)
                                    .background(MaterialTheme.colorScheme.primary, CircleShape),
                            )
                        }
                        FilledIconButton(
                            onClick  = {}, // gesture handled by pointerInput below
                            modifier = Modifier
                                .size(64.dp)
                                .then(buttonGestureModifier),
                        ) {
                            Icon(
                                imageVector = when {
                                    isRecording -> Icons.Filled.Pause
                                    else        -> Icons.Outlined.Mic
                                },
                                contentDescription = when {
                                    isRecording -> "Pause recording"
                                    isPaused    -> "Resume recording"
                                    else        -> "Start recording"
                                },
                                modifier = Modifier.size(32.dp),
                            )
                        }
                    }

                    // Status label — honest about interruptions: captured audio
                    // is safe, and the user knows a resume starts a new take.
                    Text(
                        text  = when {
                            recState.interrupted && isPaused ->
                                "Recording was interrupted — ${formatDuration(recState.accumulatedMs)} is saved. Tap to record more."
                            isRecording && isHolding  -> "Release to pause"
                            isRecording               -> "Tap to pause"
                            isPaused    -> "Tap or hold to resume"
                            else        -> "Tap or hold to record"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = if (recState.interrupted && isPaused) MaterialTheme.colorScheme.error
                                else MaterialTheme.colorScheme.onSurfaceVariant,
                    )

                    // Note attachment — always visible so the record button stays in place
                    if (!showNoteField) {
                        FilledTonalIconButton(
                            onClick  = { showNoteField = true },
                            modifier = Modifier.size(36.dp),
                        ) {
                            Icon(
                                imageVector        = Icons.Outlined.Notes,
                                contentDescription = "Add note",
                                modifier           = Modifier.size(18.dp),
                            )
                        }
                    } else {
                        OutlinedTextField(
                            value         = noteText,
                            onValueChange = { noteText = it },
                            placeholder   = { Text("Add a note…") },
                            singleLine    = false,
                            maxLines      = 4,
                            modifier      = Modifier.fillMaxWidth(),
                        )
                    }

                    // Tags
                    TagPickerSection(
                        currentTags   = tags,
                        availableTags = availableTags,
                        onTagsChanged = { tags = it },
                        onCreateTag   = onCreateTag,
                        startFolded   = tagsFolded,
                        modifier      = Modifier.fillMaxWidth(),
                    )

                    // Done+Discard buttons
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        TextButton(
                            onClick = {
                                if (!hasRecordedContent && !isEditMode && noteText.text.isBlank()) {
                                    finalizeAndClose(save = false)
                                } else {
                                    confirmDiscard = true
                                }
                            },
                            modifier = Modifier.weight(1f),
                        ) {
                            Text(
                                text  = "Discard",
                                color = if (hasRecordedContent || isEditMode)
                                    MaterialTheme.colorScheme.error
                                else MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis,
                            )
                        }
                        // The sheet's main act: tonal (FAMILY_UI §10).
                        androidx.compose.material3.FilledTonalButton(
                            onClick = { finalizeAndClose(save = true) },
                            modifier = Modifier.weight(1f),
                        ) {
                            Text(
                                text  = "Done",
                                maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    // Delete existing note
                    if (onDelete != null) {
                        TextButton(
                            onClick = { confirmDelete = true },
                        ) {
                            Text(
                                text  = "Delete note",
                                color = MaterialTheme.colorScheme.error,
                                maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
    }

    if (confirmDiscard) {
        val words = noteText.text.isNotBlank()
        HoldToDiscardDialog(
            title     = "Throw this recording away?",
            lost      = when {
                hasRecordedContent || isEditMode ->
                    "${HoldToDiscard.length(displayedMs)} recorded" +
                        (if (words) ", and the note written with it," else "") +
                        " will be thrown away."
                else -> "The note written here will be thrown away."
            },
            keepLabel = "Keep recording",
            onKeep    = { confirmDiscard = false },
            onDiscard = {
                confirmDiscard = false
                // Even after the hold, park the session behind the undo chip:
                // pause (recorder stays LIVE in the controller, mic service
                // keeps it warm) so tapping the chip resumes seamlessly.
                audio.pause()
                val st = audio.state.value
                if (onDiscardPending != null) {
                    onDiscardPending(
                        st.path.ifEmpty { recoveredAudioPath },
                        st.accumulatedMs + recoveredBaseMs,
                        noteText.text,
                    )
                    onDismiss()
                } else {
                    finalizeAndClose(save = false)
                }
            },
        )
    }
    if (confirmDelete && onDelete != null) {
        HoldToDiscardDialog(
            title     = "Delete this recording?",
            lost      = "${HoldToDiscard.length(displayedMs)} of audio and its note will be deleted.",
            keepLabel = "Keep it",
            holdLabel = "Hold to delete",
            onKeep    = { confirmDelete = false },
            onDiscard = {
                confirmDelete = false
                val sessionPath = audio.state.value.path
                audio.discardAndDelete()
                if (audioPath.isNotEmpty() && audioPath != sessionPath) {
                    audio.deleteAudioFile(audioPath)
                }
                onDelete()
                onDismiss()
            },
        )
    }
}
