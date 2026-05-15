package com.eumeter.app.ui.components.panel

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DragHandle
import androidx.compose.material.icons.outlined.OpenInFull
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp

/**
 * Wraps a panel in edit-mode affordances: drag handle (centre-top), resize corner (bottom-right),
 * remove button (top-right).
 *
 * [onDragStart], [onDrag], [onDragEnd] report drag offset relative to the panel's own origin.
 * [onResizeDrag] reports cumulative drag delta for the resize corner.
 */
@Composable
fun PanelEditOverlay(
    editMode     : Boolean,
    onRemove     : () -> Unit,
    onOpenSettings: () -> Unit,
    onDragStart  : () -> Unit,
    onDrag       : (Offset) -> Unit,
    onDragEnd    : () -> Unit,
    onResizeDrag : (dx: Float, dy: Float) -> Unit,
    onResizeEnd  : () -> Unit,
    modifier     : Modifier = Modifier,
    content      : @Composable () -> Unit,
) {
    Box(modifier = modifier) {
        content()

        AnimatedVisibility(
            visible = editMode,
            enter   = fadeIn(),
            exit    = fadeOut(),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    // While in edit mode, intercept taps on the panel body and route them to
                    // the settings sheet. Without this, the underlying tap-to-log gesture
                    // still fires on every panel — which is what made the home feel "all
                    // taps go nowhere" once edit mode was entered.
                    .pointerInput(Unit) {
                        detectTapGestures(
                            onTap = { onOpenSettings() },
                        )
                    }
                    .border(
                        width = 1.dp,
                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.5f),
                        shape = MaterialTheme.shapes.medium,
                    ),
            ) {
                // ── Drag handle — top-centre ────────────────────────────────
                var dragging by remember { mutableStateOf(false) }
                Icon(
                    imageVector        = Icons.Outlined.DragHandle,
                    contentDescription = "Drag to move",
                    tint               = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
                    modifier           = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = 4.dp)
                        .size(20.dp)
                        .pointerInput(Unit) {
                            detectDragGestures(
                                onDragStart = { _ ->
                                    dragging = true
                                    onDragStart()
                                },
                                onDrag = { _, dragAmount ->
                                    onDrag(Offset(dragAmount.x, dragAmount.y))
                                },
                                onDragEnd = {
                                    dragging = false
                                    onDragEnd()
                                },
                                onDragCancel = {
                                    dragging = false
                                    onDragEnd()
                                },
                            )
                        },
                )

                // ── Top-right cluster: settings gear, then remove ───────────
                androidx.compose.foundation.layout.Row(
                    modifier              = Modifier
                        .align(Alignment.TopEnd)
                        .padding(2.dp),
                    horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(2.dp),
                ) {
                    IconButton(
                        onClick  = onOpenSettings,
                        modifier = Modifier
                            .size(28.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.85f)),
                    ) {
                        Icon(
                            imageVector        = Icons.Outlined.Settings,
                            contentDescription = "Panel settings",
                            tint               = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier           = Modifier.size(16.dp),
                        )
                    }
                    IconButton(
                        onClick  = onRemove,
                        modifier = Modifier
                            .size(28.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.85f)),
                    ) {
                        Icon(
                            imageVector        = Icons.Outlined.Close,
                            contentDescription = "Remove panel",
                            tint               = MaterialTheme.colorScheme.onErrorContainer,
                            modifier           = Modifier.size(16.dp),
                        )
                    }
                }

                // ── Resize handle — bottom-right ────────────────────────────
                Icon(
                    imageVector        = Icons.Outlined.OpenInFull,
                    contentDescription = "Resize panel",
                    tint               = MaterialTheme.colorScheme.primary.copy(alpha = 0.8f),
                    modifier           = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(6.dp)
                        .size(20.dp)
                        .pointerInput(Unit) {
                            detectDragGestures(
                                onDragStart = { _ -> },
                                onDrag      = { _, dragAmount ->
                                    onResizeDrag(dragAmount.x, dragAmount.y)
                                },
                                onDragEnd    = { onResizeEnd() },
                                onDragCancel = { onResizeEnd() },
                            )
                        },
                )
            }
        }
    }
}
