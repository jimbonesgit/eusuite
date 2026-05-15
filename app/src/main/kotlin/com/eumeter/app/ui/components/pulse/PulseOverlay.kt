package com.eumeter.app.ui.components.pulse

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.eumeter.app.ui.components.pulse.internal.PostPulseChip
import com.eumeter.app.ui.components.pulse.internal.PulseArcCanvas
import com.eumeter.app.ui.components.pulse.internal.PulseButton
import com.eumeter.app.ui.screens.pulse.PulseViewModel
import kotlin.math.atan2

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PulseOverlay(
    modifier: Modifier = Modifier,
    viewModel: PulseViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    var isGestureActive by remember { mutableStateOf(false) }
    var dragValue by remember { mutableIntStateOf(50) }
    var buttonCenterScreen by remember { mutableStateOf(Offset.Zero) }

    // Note sheet state — shared between the side icon tap and the post-pulse chip tap.
    // Reset noteText whenever a new Pulse session is logged (keyed on lastLoggedId).
    var showNoteSheet by remember { mutableStateOf(false) }
    var noteText by remember(uiState.lastLoggedId) { mutableStateOf("") }

    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    Box(modifier = Modifier.fillMaxSize()) {

        // Full-screen arc canvas — only while gesture is active
        AnimatedVisibility(
            visible  = isGestureActive,
            enter    = fadeIn(tween(120)),
            exit     = fadeOut(tween(200)),
            modifier = Modifier.fillMaxSize(),
        ) {
            PulseArcCanvas(value = dragValue, buttonCenter = buttonCenterScreen)
        }

        // Bottom row: [note icon] — [pulse button] — [colour icon]
        Row(
            modifier            = modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = 16.dp)
                .fillMaxWidth()
                .padding(horizontal = 32.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment     = Alignment.CenterVertically,
        ) {
            // Left: note/annotate icon
            IconButton(
                onClick  = { showNoteSheet = true },
                modifier = Modifier.size(48.dp),
            ) {
                Icon(
                    imageVector        = Icons.Outlined.Edit,
                    contentDescription = "Add note",
                    tint               = MaterialTheme.colorScheme.onSurfaceVariant
                        .copy(alpha = if (uiState.lastLoggedId != null) 1f else 0.4f),
                )
            }

            // Centre: Pulse button
            PulseButton(
                isActive           = isGestureActive,
                onButtonPositioned = { offset -> buttonCenterScreen = offset },
                onGestureStart     = { isGestureActive = true; dragValue = 50 },
                onDrag             = { offset ->
                    dragValue = angleToValue(
                        origin = buttonCenterScreen,
                        touch  = buttonCenterScreen + offset,
                    )
                },
                onGestureEnd = { committed ->
                    isGestureActive = false
                    if (committed) viewModel.logPulse(dragValue)
                },
            )

            // Right: colour/palette icon (placeholder — opens note sheet for now,
            // full colour-picker in Track 1B phase 2)
            IconButton(
                onClick  = { /* TODO: colour picker sheet */ },
                modifier = Modifier.size(48.dp),
            ) {
                Icon(
                    imageVector        = Icons.Outlined.Palette,
                    contentDescription = "Tag colour",
                    tint               = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f),
                )
            }
        }

        // Post-pulse confirmation chip
        val loggedId    = uiState.lastLoggedId
        val loggedScore = uiState.lastLoggedScore
        AnimatedVisibility(
            visible  = loggedId != null,
            enter    = fadeIn(tween(300)),
            exit     = fadeOut(tween(500)),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = 96.dp),
        ) {
            if (loggedId != null && loggedScore != null) {
                PostPulseChip(
                    score         = loggedScore,
                    onTap         = { showNoteSheet = true },
                    onExpire      = { viewModel.dismissPostPulseChip() },
                    autoDismissMs = 8_000L,
                )
            }
        }
    }

    // Note bottom sheet — shared by both the side icon and the chip
    if (showNoteSheet) {
        ModalBottomSheet(
            onDismissRequest = { showNoteSheet = false },
            sheetState       = sheetState,
        ) {
            androidx.compose.foundation.layout.Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text("Add note", style = MaterialTheme.typography.titleMedium)
                OutlinedTextField(
                    value         = noteText,
                    onValueChange = { noteText = it },
                    placeholder   = { Text("What's on your mind?") },
                    singleLine    = false,
                    maxLines      = 4,
                    modifier      = Modifier.fillMaxWidth(),
                )
                Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
                    FilledTonalButton(onClick = {
                        val id = uiState.lastLoggedId
                        if (id != null && noteText.isNotBlank()) {
                            viewModel.updateNote(id, noteText.trim())
                        }
                        noteText = ""
                        showNoteSheet = false
                    }) { Text("Save") }
                }
            }
        }
    }
}

/**
 * Maps touch position relative to the arc origin to a 1–100 value.
 */
private fun angleToValue(origin: Offset, touch: Offset): Int {
    val dx = touch.x - origin.x
    val dy = origin.y - touch.y
    val angleDeg = Math.toDegrees(atan2(dy.toDouble(), dx.toDouble())).toFloat()
    val rotated  = ((-135f - angleDeg) + 360f) % 360f
    val clamped  = rotated.coerceIn(0f, 270f)
    return ((clamped / 270f) * 99f + 1f).toInt().coerceIn(1, 100)
}

