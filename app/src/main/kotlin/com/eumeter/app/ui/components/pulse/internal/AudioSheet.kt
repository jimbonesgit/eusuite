package com.eumeter.app.ui.components.pulse.internal

import android.Manifest
import android.media.MediaRecorder
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.Notes
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import java.io.File
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Audio recording bottom sheet.
 *
 * [autoStart] = true  (drag path): recording begins immediately when permission is available.
 * [autoStart] = false (tap path):  mic button shown idle; user taps to start.
 *
 * The big mic/pause button supports two modes of interaction:
 *   - **Tap**: toggles record ↔ pause, like a normal button.
 *   - **Hold**: records while finger is down, pauses automatically on release.
 *
 * A tap shorter than [HOLD_THRESHOLD_MS] is treated as a tap; longer = hold mode.
 *
 * The bottom always shows a fixed-position label:
 *   - "Cancel" before any recording has started (closes without saving).
 *   - "Discard" once recording has begun (deletes file, no save).
 *
 * Swiping/scrimming the sheet away **auto-saves** if anything was recorded (> 500 ms).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AudioSheet(
    autoStart: Boolean = false,
    initialDurationMs: Long = 0L,
    initialNoteText: String = "",
    recoveredAudioPath: String = "",
    recoveredDurationMs: Long = 0L,
    resumeRecorder: MediaRecorder? = null,
    onDiscardPending: ((path: String, durationMs: Long, noteText: String, recorder: MediaRecorder?) -> Unit)? = null,
    onSave: (filePath: String, durationMs: Long, noteText: String?) -> Unit,
    onDismiss: () -> Unit,
    onDelete: (() -> Unit)? = null,
) {
    val context        = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    // Inline bottom sheet — see PanelEditSheet for rationale (avoid the
    // separate Android Window of Material3's ModalBottomSheet so the
    // always-visible root-level pulse buttons remain on top).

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

    // ── Recording state ───────────────────────────────────────────────────────
    var isRecording    by remember { mutableStateOf(false) }
    var isPaused       by remember { mutableStateOf(resumeRecorder != null || recoveredAudioPath.isNotEmpty()) }
    var audioPath      by remember { mutableStateOf(recoveredAudioPath) }
    var recorder       by remember { mutableStateOf<MediaRecorder?>(resumeRecorder) }
    var accumulatedMs  by remember { mutableLongStateOf(recoveredDurationMs) }
    var segmentStartMs by remember { mutableLongStateOf(0L) }
    // Seeded with initialDurationMs + recoveredDurationMs so the timer shows the correct total
    // (prior segments + any recovered audio + new recording) from the moment the sheet opens.
    var displayedMs    by remember { mutableLongStateOf(initialDurationMs + recoveredDurationMs) }

    // ── Note text (optional, shown once recording has started) ────────────────
    var noteText      by remember { mutableStateOf(initialNoteText) }
    var showNoteField by remember { mutableStateOf(initialNoteText.isNotEmpty()) }


    // Timer — ticks while isRecording; always shows prior duration + new recording
    LaunchedEffect(isRecording) {
        if (isRecording) {
            while (isActive) {
                displayedMs = initialDurationMs + accumulatedMs + (System.currentTimeMillis() - segmentStartMs)
                delay(100L)
            }
        }
    }

    fun currentTotalMs(): Long =
        accumulatedMs + if (isRecording) System.currentTimeMillis() - segmentStartMs else 0L

    fun finalizeAndClose(save: Boolean) {
        val newMs = currentTotalMs()  // duration of ONLY the new recording this session
        isRecording = false
        isPaused    = false
        recorder?.let {
            try { it.stop() } catch (_: Exception) {}
            it.release()
        }
        recorder = null
        val hasNewAudio = audioPath.isNotEmpty() && newMs > 500L
        val text        = noteText.trim().ifBlank { null }
        if (save) {
            // Fire onSave when there is new audio OR a text note to persist.
            if (hasNewAudio || text != null) {
                onSave(audioPath, newMs, text)
            }
        } else {
            if (hasNewAudio) File(audioPath).takeIf { it.exists() }?.delete()
        }
        onDismiss()
    }

    fun startRecording() {
        if (!permissionGranted) return
        val file = File(
            context.getExternalFilesDir(null),
            "audio_${System.currentTimeMillis()}.m4a",
        )
        audioPath      = file.absolutePath
        accumulatedMs  = 0L
        segmentStartMs = System.currentTimeMillis()
        val mr = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            MediaRecorder(context)
        } else {
            @Suppress("DEPRECATION")
            MediaRecorder()
        }
        mr.setAudioSource(MediaRecorder.AudioSource.MIC)
        mr.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
        mr.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
        mr.setOutputFile(file.absolutePath)
        try {
            mr.prepare()
            mr.start()
            recorder    = mr
            isRecording = true
            isPaused    = false
        } catch (_: Exception) {
            mr.release()
        }
    }

    fun pauseRecording() {
        recorder?.pause()
        accumulatedMs += System.currentTimeMillis() - segmentStartMs
        displayedMs    = initialDurationMs + accumulatedMs
        isRecording    = false
        isPaused       = true
    }

    fun resumeRecording() {
        segmentStartMs = System.currentTimeMillis()
        recorder?.resume()
        isRecording = true
        isPaused    = false
    }

    // Auto-start on drag path
    LaunchedEffect(permissionGranted) {
        if (autoStart && permissionGranted && !isRecording && !isPaused) {
            startRecording()
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            recorder?.let {
                try { it.stop() } catch (_: Exception) {}
                it.release()
            }
            recorder = null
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

    // ── Tap vs hold gesture on the main button ────────────────────────────────
    // Recording begins the MOMENT the thumb touches down, before we know whether
    // it will be a tap or a hold. That way no audio from the initial contact is lost.
    //
    // Tap  (<300 ms down+up):
    //   - If already recording before touch → pause (toggle).
    //   - If we just started recording on DOWN → keep it running.
    // Hold (≥300 ms held):
    //   - Recording already started on DOWN; release pauses (walkie-talkie style).
    //
    // Key is permissionGranted only — NOT isRecording/isPaused — so the gesture
    // block is never restarted mid-gesture by state changes inside startRecording().
    // requireUnconsumed = false so the DOWN reaches us even if the sheet's
    // AnchoredDraggable layer consumed it first.
    val HOLD_THRESHOLD_MS = 300L
    var isHolding by remember { mutableStateOf(false) }
    val buttonGestureModifier = Modifier.pointerInput(permissionGranted) {
        awaitEachGesture {
            val down      = awaitFirstDown(requireUnconsumed = false)
            down.consume()
            var holdFired = false

            // Snapshot whether we were already recording before this touch.
            val wasAlreadyRecording = isRecording

            // Start (or resume) recording immediately on first contact.
            // Note: when recovering from a discard, isPaused=true but recorder=null
            // (the old MediaRecorder was already stopped and released). Calling
            // resumeRecording() on a null recorder is a no-op that fakes state.
            // Instead, start a fresh recording — the recovered file can still be
            // saved via Done without tapping the mic at all.
            if (!isRecording && !isPaused) {
                startRecording()
            } else if (isPaused) {
                if (recorder != null) resumeRecording() else startRecording()
            }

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
                        if (wasAlreadyRecording) pauseRecording()
                    } else {
                        // Hold released: pause (walkie-talkie style).
                        if (isRecording) pauseRecording()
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
    val dismissNow: () -> Unit = { finalizeAndClose(save = hasRecordedContent || isEditMode) }
    // Outer Box leaves a bottom strip uncovered so the always-visible pulse /
    // note / hue buttons in the parent PulseOverlay (which composes this sheet
    // AFTER the button row, i.e. above it z-order) remain unobstructed.
    Box(
        modifier = Modifier
            .fillMaxSize()
            .navigationBarsPadding()
            .padding(bottom = 104.dp),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.45f))
                .clickable(
                    indication        = null,
                    interactionSource = remember { MutableInteractionSource() },
                ) { dismissNow() },
        )
        Surface(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .statusBarsPadding()
                .fillMaxHeight(0.92f),
            shape          = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
            color          = MaterialTheme.colorScheme.surfaceContainerLow,
            tonalElevation = 4.dp,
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
                        text  = "Requesting microphone\u2026",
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

                    // Status label
                    Text(
                        text  = when {
                            isRecording && isHolding  -> "Release to pause"
                            isRecording               -> "Tap to pause"
                            isPaused    -> "Tap or hold to resume"
                            else        -> "Tap or hold to record"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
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

                    // Done+Discard buttons
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                                TextButton(
                                    onClick = {
                                        if (!hasRecordedContent && !isEditMode) {
                                            finalizeAndClose(save = false)
                                        } else {
                                            val path = audioPath
                                            val note = noteText
                                            // Pause (don't stop) so the file stays intact for recovery.
                                            if (isRecording) {
                                                recorder?.pause()
                                                accumulatedMs += System.currentTimeMillis() - segmentStartMs
                                                isRecording = false
                                            }
                                            val savedMs  = accumulatedMs
                                            val live     = recorder
                                            recorder     = null  // detach so DisposableEffect won't stop it
                                            isPaused     = false
                                            onDiscardPending?.invoke(path, savedMs, note, live)
                                            onDismiss()
                                        }
                                    },
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Text(
                                        text  = "Discard",
                                        color = if (hasRecordedContent || isEditMode)
                                            MaterialTheme.colorScheme.error
                                        else MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                TextButton(
                                    onClick = { finalizeAndClose(save = true) },
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Text(
                                        text  = "Done",
                                        color = MaterialTheme.colorScheme.primary,
                                    )
                                }
                            }
                    // Delete existing note
                    if (onDelete != null) {
                        TextButton(
                            onClick = {
                                isRecording = false
                                isPaused    = false
                                recorder?.let { r ->
                                    try { r.stop() } catch (_: Exception) {}
                                    r.release()
                                }
                                recorder = null
                                if (audioPath.isNotEmpty()) File(audioPath).takeIf { it.exists() }?.delete()
                                onDelete()
                                onDismiss()
                            },
                        ) {
                            Text(
                                text  = "Delete note",
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                    }
                }
            }
        } // end Column
        } // end Surface
    } // end outer Box (scrim + sheet)
}
