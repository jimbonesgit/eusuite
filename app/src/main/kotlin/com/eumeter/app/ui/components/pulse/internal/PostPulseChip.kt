package com.eumeter.app.ui.components.pulse.internal

import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Confirmation chip shown briefly after an entry is logged.
 * Tapping opens the annotation sheet. Auto-dismisses after [autoDismissMs].
 * Swipe horizontally to dismiss early.
 */
@Composable
fun PostPulseChip(
    label: String,
    onTap: () -> Unit,
    onExpire: () -> Unit,
    modifier: Modifier = Modifier,
    autoDismissMs: Long = 8_000L,
) {
    var dragOffsetX by remember { mutableFloatStateOf(0f) }
    var remaining   by remember { mutableLongStateOf(autoDismissMs) }

    LaunchedEffect(autoDismissMs) {
        while (remaining > 0) {
            delay(500L)
            remaining = (remaining - 500L).coerceAtLeast(0)
        }
        onExpire()
    }

    Surface(
        shape          = MaterialTheme.shapes.extraLarge,
        color          = MaterialTheme.colorScheme.surfaceVariant,
        tonalElevation = 4.dp,
        modifier       = modifier
            .offset { IntOffset(dragOffsetX.roundToInt(), 0) }
            .pointerInput(Unit) {
                detectHorizontalDragGestures(
                    onDragEnd    = { if (abs(dragOffsetX) > 80.dp.toPx()) onExpire() else dragOffsetX = 0f },
                    onDragCancel = { dragOffsetX = 0f },
                ) { _, amount -> dragOffsetX += amount }
            }
            .clickable(onClick = onTap)
            .wrapContentWidth(),
    ) {
        Text(
            text     = label,
            style    = MaterialTheme.typography.labelLarge,
            color    = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis,
        )
    }
}
