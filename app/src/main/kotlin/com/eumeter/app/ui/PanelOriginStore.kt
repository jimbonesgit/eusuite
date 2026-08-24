package com.eumeter.app.ui

import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.layout.onGloballyPositioned

/**
 * Where the surface being opened "comes from" ON SCREEN — the panel the user
 * just tapped. Editors, entry pop-ups and room surfaces GROW out of that point
 * instead of sliding in from the bottom: the thing lives in its panel, so
 * opening it should read as the panel opening up, not as an external sheet
 * arriving. Best-effort — anything opened without a panel tap grows from the
 * centre.
 */
object PanelOriginStore {
    /** Origin of the last tapped panel as a fraction of the window (for
     *  scale transforms on full-window surfaces). */
    @Volatile var origin: TransformOrigin = TransformOrigin.Center

    /** The same origin in window px (for translate-style pop-outs). */
    @Volatile var originPx: Offset? = null
}

/**
 * Per-panel origin holder: [trackPanelOrigin] keeps it current across layout,
 * and the panel calls [capture] in the same breath as opening a surface so the
 * transition can grow from the right place.
 */
class PanelOrigin {
    private var frac: TransformOrigin = TransformOrigin.Center
    private var px: Offset? = null

    internal fun update(fracOrigin: TransformOrigin, pxCenter: Offset) {
        frac = fracOrigin
        px = pxCenter
    }

    fun capture() {
        PanelOriginStore.origin = frac
        PanelOriginStore.originPx = px
    }
}

fun Modifier.trackPanelOrigin(origin: PanelOrigin): Modifier = onGloballyPositioned { c ->
    val root = c.findRootCoordinates()
    val b = c.boundsInRoot()
    val w = root.size.width.toFloat()
    val h = root.size.height.toFloat()
    if (w > 0f && h > 0f) {
        origin.update(
            TransformOrigin(
                (b.center.x / w).coerceIn(0f, 1f),
                (b.center.y / h).coerceIn(0f, 1f),
            ),
            b.center,
        )
    }
}
