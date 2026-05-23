package com.eumeter.app.ui.components.pulse.internal

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import kotlin.math.sqrt

/**
 * Custom-colour swatch with the same anchored hue-arc picker UX as PanelEditSheet
 * and PulseOverlay (the home-screen hue picker).
 *
 * Behaviour:
 *  - Tap     → opens tap mode (arc stays open; tap arc to preview, tap centre Palette icon to commit, tap X to clear)
 *  - Hold ≥120ms then drag → opens drag mode (arc follows finger; release inside arc commits, release on X clears)
 *  - Re-opening shows the previous preview position so the existing choice stays indicated.
 *  - The custom-swatch circle lights up with the live previewed colour while the picker is active.
 *
 * The overlay is drawn inside a [Popup] so it floats above any scrolling/clipping ancestor.
 */
@Composable
fun HueArcSwatch(
    currentHex: String?,
    onCommit: (String) -> Unit,
    onClear: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val density       = LocalDensity.current
    val configuration = LocalConfiguration.current

    // Swatch centre in window coordinates (used as the arc anchor inside the popup).
    var swatchPosWindow by remember { mutableStateOf(Offset.Zero) }

    // Picker state — same shape as PanelEditSheet.
    var huePanelOpen     by remember { mutableStateOf(false) }
    var isHueDragActive  by remember { mutableStateOf(false) }
    var hueDragOffset    by remember { mutableStateOf(Offset.Zero) }
    var hueTapPreviewPos by remember { mutableStateOf(Offset.Zero) }
    var lastHueTapPos    by remember { mutableStateOf(Offset.Zero) }
    var lastHueArcColor  by remember { mutableStateOf(Color.Gray) }

    val active     = huePanelOpen || isHueDragActive
    val isCustom   = currentHex != null && currentHex.startsWith("#")
    val pickerLive = isHueDragActive || (huePanelOpen && hueTapPreviewPos != Offset.Zero)

    // Arc geometry (in window coords because the popup is fullscreen-aligned to the window).
    val arcMarginPx     = with(density) { 6.dp.toPx() }
    val hueInnerR       = with(density) { 40.dp.toPx() }
    val windowWidthPx   = with(density) { configuration.screenWidthDp.dp.toPx() }
    val minOuterR       = with(density) { 200.dp.toPx() }
    val maxOuterR       = with(density) { 320.dp.toPx() }
    val hueOuterR       = if (swatchPosWindow == Offset.Zero)
        with(density) { 260.dp.toPx() }
    else
        (swatchPosWindow.x - arcMarginPx).coerceIn(minOuterR, maxOuterR)
    val arcAngles       = if (swatchPosWindow == Offset.Zero)
        200f to 140f
    else
        computeArcAngles(swatchPosWindow.x, windowWidthPx, hueOuterR, arcMarginPx)
    val arcStartDeg     = arcAngles.first
    val arcSweepDeg     = arcAngles.second
    val hueThumbScreen  = swatchPosWindow + hueDragOffset
    val hueThumbInsideArc = isHueDragActive &&
        hueArcContains(hueThumbScreen, swatchPosWindow, hueInnerR, hueOuterR, arcStartDeg, arcSweepDeg)
    val hueThumbColor = when {
        hueThumbInsideArc ->
            hueArcColorAt(hueThumbScreen, swatchPosWindow, hueInnerR, hueOuterR, arcStartDeg, arcSweepDeg)
        hueTapPreviewPos != Offset.Zero ->
            hueArcColorAt(hueTapPreviewPos, swatchPosWindow, hueInnerR, hueOuterR, arcStartDeg, arcSweepDeg)
        else -> lastHueArcColor
    }
    SideEffect {
        if (hueThumbInsideArc || hueTapPreviewPos != Offset.Zero) lastHueArcColor = hueThumbColor
    }

    val fadeFullPx        = with(density) { 30.dp.toPx() }
    val hueDist           = sqrt((hueDragOffset.x * hueDragOffset.x + hueDragOffset.y * hueDragOffset.y).toDouble()).toFloat()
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

    // Swatch background — lights up with live previewed colour while the picker is active.
    val customBg = when {
        pickerLive -> hueThumbColor
        isCustom   ->
            try { Color(android.graphics.Color.parseColor(currentHex!!)) }
            catch (_: Exception) { MaterialTheme.colorScheme.surfaceVariant }
        else       -> MaterialTheme.colorScheme.surfaceVariant
    }

    Box(
        modifier = modifier
            .padding(vertical = 4.dp)
            .size(32.dp)
            .clip(CircleShape)
            .background(customBg)
            .border(
                width = if (isCustom || active) 2.dp else 0.dp,
                color = MaterialTheme.colorScheme.onSurface,
                shape = CircleShape,
            )
            .onGloballyPositioned { coords ->
                val b = coords.boundsInWindow()
                swatchPosWindow = Offset((b.left + b.right) / 2f, (b.top + b.bottom) / 2f)
            }
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down         = awaitFirstDown()
                    down.consume()
                    val buttonCenter = Offset(size.width / 2f, size.height / 2f)
                    val downTimeMs   = System.currentTimeMillis()
                    var activatedDrag = false
                    while (true) {
                        val event   = awaitPointerEvent()
                        val change  = event.changes.firstOrNull { it.id == down.id }
                        val elapsed = System.currentTimeMillis() - downTimeMs
                        if (change == null) {
                            if (activatedDrag) {
                                isHueDragActive = false
                                hueDragOffset   = Offset.Zero
                            }
                            break
                        }
                        change.consume()
                        if (!change.pressed) {
                            if (activatedDrag) {
                                val thumb = swatchPosWindow + hueDragOffset
                                if (isOverCancel(thumb, swatchPosWindow)) {
                                    onClear()
                                    lastHueTapPos = Offset.Zero
                                } else if (hueArcContains(thumb, swatchPosWindow, hueInnerR, hueOuterR, arcStartDeg, arcSweepDeg)) {
                                    val picked = hueArcColorAt(thumb, swatchPosWindow, hueInnerR, hueOuterR, arcStartDeg, arcSweepDeg)
                                    onCommit("#%02X%02X%02X".format(
                                        (picked.red   * 255).toInt(),
                                        (picked.green * 255).toInt(),
                                        (picked.blue  * 255).toInt(),
                                    ))
                                    lastHueTapPos = thumb
                                }
                                isHueDragActive  = false
                                hueDragOffset    = Offset.Zero
                            } else {
                                // quick tap — open tap mode (restore last preview position)
                                hueTapPreviewPos = lastHueTapPos
                                huePanelOpen     = true
                            }
                            break
                        }
                        if (event.type == PointerEventType.Move) {
                            if (!activatedDrag && elapsed >= 120L) {
                                activatedDrag    = true
                                isHueDragActive  = true
                                hueDragOffset    = Offset.Zero
                            }
                            if (activatedDrag) {
                                hueDragOffset = change.position - buttonCenter
                            }
                        } else if (!activatedDrag && elapsed >= 120L) {
                            activatedDrag   = true
                            isHueDragActive = true
                            hueDragOffset   = Offset.Zero
                        }
                    }
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        when {
            huePanelOpen -> Icon(Icons.Outlined.Palette, contentDescription = "Commit colour",
                modifier = Modifier.size(18.dp), tint = Color.White)
            isCustom     -> Icon(Icons.Outlined.Check, contentDescription = null,
                modifier = Modifier.size(16.dp), tint = Color.White)
            else         -> Text("…", style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }

    if (active) {
        val windowWidthDp  = configuration.screenWidthDp.dp
        val windowHeightDp = configuration.screenHeightDp.dp
        Popup(
            popupPositionProvider = remember {
                object : PopupPositionProvider {
                    override fun calculatePosition(
                        anchorBounds: IntRect,
                        windowSize: IntSize,
                        layoutDirection: LayoutDirection,
                        popupContentSize: IntSize,
                    ): IntOffset = IntOffset(-anchorBounds.left, -anchorBounds.top)
                }
            },
            onDismissRequest = {
                // Outside-popup tap = dismiss without clearing the committed colour.
                hueTapPreviewPos = Offset.Zero
                huePanelOpen     = false
                isHueDragActive  = false
                hueDragOffset    = Offset.Zero
            },
            properties = PopupProperties(focusable = huePanelOpen && !isHueDragActive),
        ) {
            Box(modifier = Modifier.size(windowWidthDp, windowHeightDp)) {
                HueFieldCanvas(
                    alpha          = hueFieldAlpha,
                    anchorScreen   = swatchPosWindow,
                    innerRadiusPx  = hueInnerR,
                    outerRadiusPx  = hueOuterR,
                    arcStartDeg    = arcStartDeg,
                    arcSweepDeg    = arcSweepDeg,
                    thumbScreenPos = if (isHueDragActive) hueThumbScreen else hueTapPreviewPos,
                    thumbColor     = hueThumbColor,
                    modifier       = Modifier.matchParentSize(),
                )

                // Tap-mode overlay: arc preview, tap centre Palette icon to commit, tap X to clear.
                if (huePanelOpen && !isHueDragActive) {
                    Box(
                        modifier = Modifier
                            .matchParentSize()
                            .pointerInput(swatchPosWindow, hueInnerR, hueOuterR, arcStartDeg, arcSweepDeg) {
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
                                            val insideArc = hueArcContains(lastPos, swatchPosWindow, hueInnerR, hueOuterR, arcStartDeg, arcSweepDeg)
                                            val dx = lastPos.x - swatchPosWindow.x
                                            val dy = lastPos.y - swatchPosWindow.y
                                            val onSwatch = sqrt((dx * dx + dy * dy).toDouble()).toFloat() < 20.dp.toPx()
                                            val onCancel = isOverCancel(lastPos, swatchPosWindow)
                                            if (onCancel) {
                                                onClear()
                                                lastHueTapPos    = Offset.Zero
                                                hueTapPreviewPos = Offset.Zero
                                                huePanelOpen     = false
                                            } else if (onSwatch) {
                                                val pos = if (hueTapPreviewPos != Offset.Zero) hueTapPreviewPos else Offset.Zero
                                                if (pos != Offset.Zero) {
                                                    val picked = hueArcColorAt(pos, swatchPosWindow, hueInnerR, hueOuterR, arcStartDeg, arcSweepDeg)
                                                    onCommit("#%02X%02X%02X".format(
                                                        (picked.red   * 255).toInt(),
                                                        (picked.green * 255).toInt(),
                                                        (picked.blue  * 255).toInt(),
                                                    ))
                                                    lastHueTapPos = pos
                                                }
                                                hueTapPreviewPos = Offset.Zero
                                                huePanelOpen     = false
                                            } else if (insideArc) {
                                                hueTapPreviewPos = lastPos
                                                lastHueTapPos    = lastPos
                                            } else {
                                                // tap outside arc = dismiss without clearing
                                                hueTapPreviewPos = Offset.Zero
                                                huePanelOpen     = false
                                            }
                                            break
                                        } else if (hueArcContains(lastPos, swatchPosWindow, hueInnerR, hueOuterR, arcStartDeg, arcSweepDeg)) {
                                            hueTapPreviewPos = lastPos
                                            lastHueTapPos    = lastPos
                                        }
                                    }
                                }
                            },
                    )
                }

                // Cancel button — clears the custom selection entirely.
                val cancelFingerPos = when {
                    isHueDragActive                 -> hueThumbScreen
                    hueTapPreviewPos != Offset.Zero -> hueTapPreviewPos
                    else                            -> Offset.Zero
                }
                val cancelHovered = isOverCancel(cancelFingerPos, swatchPosWindow)
                val cancelScale by animateFloatAsState(
                    targetValue   = if (cancelHovered) 1.18f else 1f,
                    animationSpec = tween(120),
                    label         = "cancelScale",
                )
                val cancelOffsetX = (swatchPosWindow.x - cancelButtonSizePx / 2f).toInt()
                val cancelOffsetY = (swatchPosWindow.y - hueOuterR - cancelGapPx - cancelButtonSizePx).toInt()
                Surface(
                    onClick = {
                        onClear()
                        lastHueTapPos    = Offset.Zero
                        hueTapPreviewPos = Offset.Zero
                        huePanelOpen     = false
                        isHueDragActive  = false
                        hueDragOffset    = Offset.Zero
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
        }
    }
}
