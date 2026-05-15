package com.eumeter.app.ui.components.panel

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DragHandle
import androidx.compose.material.icons.outlined.OpenInFull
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

                // ── Remove button — top-right ───────────────────────────────
                IconButton(
                    onClick  = onRemove,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(2.dp)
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
