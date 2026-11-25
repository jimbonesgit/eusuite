package com.eumeter.look.desk

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.isPrimaryPressed
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import com.eumeter.desk.X11
import java.awt.Cursor
import java.awt.Frame

/**
 * A WINDOW WHOSE TABS ARE ITS TITLE BAR (docs/SHARED_TABS.md §7): an
 * undecorated window asks the window manager for what its frame would have
 * done. The look is euoffice's (euoffice/branding/branding.css, `.eu-win`).
 */
object EuWindowBar {
    /** The bar's empty place: drag moves the window (it snaps and tiles as the desktop does), double click fills the screen or back, right click is the desktop's window menu. */
    fun mover(window: Frame): Modifier = Modifier.pointerInput(window) {
        awaitPointerEventScope {
            var last = 0L
            var lastAt = Offset.Zero
            while (true) {
                val e = awaitPointerEvent()
                val p = e.changes.firstOrNull() ?: continue
                if (e.type != PointerEventType.Press || p.isConsumed) continue
                if (e.buttons.isSecondaryPressed) { X11.windowMenu(window); continue }
                if (!e.buttons.isPrimaryPressed) continue
                val now = System.currentTimeMillis()
                val second = now - last < 400 && (p.position - lastAt).getDistance() < 12f
                last = if (second) 0 else now; lastAt = p.position
                while (true) {
                    val m = awaitPointerEvent()
                    if (m.type == PointerEventType.Release || !m.buttons.isPrimaryPressed) {
                        // as the button comes up: a window that grows away under a held button never hears it come up
                        if (second) toggleMax(window)
                        break
                    }
                    if (m.type == PointerEventType.Move && ((m.changes.firstOrNull()?.position ?: p.position) - p.position).getDistance() > 8f) { last = 0; X11.moveResize(window, X11.MOVE); break }
                }
            }
        }
    }

    fun toggleMax(window: Frame) { window.extendedState = window.extendedState xor Frame.MAXIMIZED_BOTH }
    fun isMax(window: Frame): Boolean = window.extendedState and Frame.MAXIMIZED_BOTH == Frame.MAXIMIZED_BOTH
}

/** Minimise, maximise, close. */
@Composable
fun EuWindowButtons(window: Frame, onClose: () -> Unit, modifier: Modifier = Modifier) {
    var max by remember(window) { mutableStateOf(EuWindowBar.isMax(window)) }
    DisposableEffect(window) {
        val l = java.awt.event.WindowStateListener { max = EuWindowBar.isMax(window) }
        window.addWindowStateListener(l)
        onDispose { window.removeWindowStateListener(l) }
    }
    Row(modifier.padding(start = 12.dp, end = 6.dp, bottom = 4.dp), horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.CenterVertically) {
        Button("Minimise", "min") { window.extendedState = window.extendedState or Frame.ICONIFIED }
        Button(if (max) "Restore" else "Maximise", if (max) "restore" else "max") { EuWindowBar.toggleMax(window) }
        Button("Close", "close", Color(0xFFC0392B), onClose)
    }
}

@Composable
private fun Button(says: String, what: String, hover: Color? = null, act: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val over by source.collectIsHoveredAsState()
    val ink = if (over && hover != null) Color.White else MaterialTheme.colorScheme.onSurface
    val ground = if (over) hover ?: MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f) else Color.Transparent
    Box(Modifier.size(30.dp, 26.dp).clip(RoundedCornerShape(8.dp)).background(ground).hoverable(source)
        .clickable(source, indication = null, onClickLabel = says, onClick = act), contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(16.dp)) {
            val u = size.width / 16f
            val s = Stroke(1.3f * u, cap = StrokeCap.Round)
            fun line(a: Float, b: Float, c: Float, d: Float) = drawLine(ink, Offset(a * u, b * u), Offset(c * u, d * u), s.width, StrokeCap.Round)
            fun box(x: Float, y: Float, w: Float) = drawRoundRect(ink, Offset(x * u, y * u), Size(w * u, w * u), CornerRadius(1f * u), style = s)
            when (what) {
                "min" -> line(4f, 8.5f, 12f, 8.5f)
                "max" -> box(4f, 4f, 8f)
                "restore" -> { box(3.5f, 5.5f, 7f); line(6f, 3.5f, 12.5f, 3.5f); line(12.5f, 3.5f, 12.5f, 10f) }
                else -> { line(4.5f, 4.5f, 11.5f, 11.5f); line(11.5f, 4.5f, 4.5f, 11.5f) }
            }
        }
    }
}

/** The edges an undecorated window is resized by; none while it fills the screen. */
@Composable
fun BoxScope.EuWindowEdges(window: Frame) {
    var max by remember(window) { mutableStateOf(EuWindowBar.isMax(window)) }
    DisposableEffect(window) {
        val l = java.awt.event.WindowStateListener { max = EuWindowBar.isMax(window) }
        window.addWindowStateListener(l)
        onDispose { window.removeWindowStateListener(l) }
    }
    if (max) return
    @Composable fun edge(at: Alignment, m: Modifier, cursor: Int, direction: Int) = Box(m.align(at)
        .pointerHoverIcon(PointerIcon(Cursor.getPredefinedCursor(cursor)), overrideDescendants = true)
        .pointerInput(window) {
            awaitPointerEventScope {
                while (true) {
                    val e = awaitPointerEvent()
                    if (e.type == PointerEventType.Press && e.buttons.isPrimaryPressed) { e.changes.forEach { it.consume() }; X11.moveResize(window, direction) }
                }
            }
        })
    val e = 5.dp
    val c = 12.dp
    edge(Alignment.TopCenter, Modifier.fillMaxWidth().height(3.dp), Cursor.N_RESIZE_CURSOR, X11.TOP)
    edge(Alignment.BottomCenter, Modifier.fillMaxWidth().height(e), Cursor.S_RESIZE_CURSOR, X11.BOTTOM)
    edge(Alignment.CenterStart, Modifier.fillMaxHeight().width(e), Cursor.W_RESIZE_CURSOR, X11.LEFT)
    edge(Alignment.CenterEnd, Modifier.fillMaxHeight().width(e), Cursor.E_RESIZE_CURSOR, X11.RIGHT)
    edge(Alignment.TopStart, Modifier.size(c, e), Cursor.NW_RESIZE_CURSOR, X11.TOP_LEFT)
    edge(Alignment.TopEnd, Modifier.size(e, e), Cursor.NE_RESIZE_CURSOR, X11.TOP_RIGHT)
    edge(Alignment.BottomStart, Modifier.size(c), Cursor.SW_RESIZE_CURSOR, X11.BOTTOM_LEFT)
    edge(Alignment.BottomEnd, Modifier.size(c), Cursor.SE_RESIZE_CURSOR, X11.BOTTOM_RIGHT)
}
