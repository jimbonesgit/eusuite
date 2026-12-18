package com.eumeter.eumessages.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import com.eumeter.look.drawEuOrb
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.eumeter.look.EuLabel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The window eumessages draws in (for laying a program's window under the strip); null in tests. */
val LocalFrame = staticCompositionLocalOf<java.awt.Frame?> { null }

/** The window's place for the frame's held windows: one per program (AppFrame, AppWindows). */
object Frames { val windows = java.util.concurrent.ConcurrentHashMap<Store, AppWindows>() }

/**
 * THE STRIP OF APPS, EACH AS ITSELF (AppFrame): "Together" (eumessages as always: [together]) and a tile per program
 * with its orb; the chosen program's own window lies under the strip.
 */
@Composable
fun AppFrameView(store: Store, together: @Composable () -> Unit) {
    val v by store.version.collectAsState()
    val c = MaterialTheme.colorScheme
    val frame = LocalFrame.current
    val density = LocalDensity.current.density
    val holder = remember(store) { Frames.windows.getOrPut(store) { AppWindows(store) } }
    val (tiles, order) = remember(v) {
        AppFrame.tiles(store.sources(), store.unreadSources(), store.pref(AppFrame.ORDER).split('\n').filter { it.isNotBlank() }, store.mailAlone, DeskEumail::isMailSource)
    }
    LaunchedEffect(order) { val o = order.joinToString("\n"); if (o != store.pref(AppFrame.ORDER)) store.setPref(AppFrame.ORDER, o) }
    var shown by remember { mutableStateOf(store.pref("frame.shown")) }
    var said by remember { mutableStateOf("") }
    var bringing by remember { mutableStateOf(false) }
    var top by remember { mutableStateOf(0) }
    var heldNow by remember { mutableStateOf(false) }
    fun choose(pkg: String) { shown = pkg; store.setPref("frame.shown", pkg) }
    // the chosen program brought here (found, or started and waited for), off the UI thread
    LaunchedEffect(shown, v.takeIf { shown != AppFrame.TOGETHER && !heldNow }) {
        if (shown == AppFrame.TOGETHER) { said = ""; heldNow = false; return@LaunchedEffect }
        bringing = true; said = ""
        val r = withContext(Dispatchers.IO) { holder.bring(shown) }
        bringing = false
        heldNow = r is AppWindows.Brought.Held
        said = when (r) {
            is AppWindows.Brought.Held -> ""
            is AppWindows.Brought.OwnWindow -> if (r.opened) "${Sources.label(shown)} opened in its own window: this desktop can't hold another program's window here (that takes eushell, the family's GNOME extension)."
                else "${Sources.label(shown)} couldn't be opened from here: eumessages learns how once a message from it has arrived on this computer."
            is AppWindows.Brought.Nothing -> r.why
        }
    }
    // laid under the strip while this window is in view; out of sight on "Together" or with the window away
    val focused = androidx.compose.ui.platform.LocalWindowInfo.current.isWindowFocused
    LaunchedEffect(shown, top, heldNow, focused, frame) {
        val id = frame?.let { com.eumeter.desk.X11.windowId(it) } ?: return@LaunchedEffect
        withContext(Dispatchers.IO) { holder.place(id, top, shown.takeIf { it != AppFrame.TOGETHER }, inView = frame.isVisible) }
    }
    // closing eumessages' window, or the switch going off: every program's window given back as it was
    DisposableEffect(holder) { onDispose { Thread({ holder.giveBack() }, "eumessages-frame-back").apply { isDaemon = true }.start() } }
    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically,
        ) {
            FrameTile("Together", shown == AppFrame.TOGETHER, store.unreadCount()) { choose(AppFrame.TOGETHER) }
            for (t in tiles) FrameTile(t.label, shown == t.pkg, t.unread) { heldNow = false; choose(t.pkg) }
        }
        HorizontalDivider(color = c.outlineVariant, modifier = Modifier.onGloballyPositioned { top = kotlin.math.round((it.positionInWindow().y + it.size.height) / density).toInt() })
        Box(Modifier.fillMaxWidth().weight(1f)) {
            if (shown == AppFrame.TOGETHER) together()
            else Column(Modifier.align(Alignment.Center).widthIn(max = 520.dp).padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                // under the program's window, seen only while it is not there
                SelectionContainer {
                    Text(
                        when { bringing -> "Bringing ${Sources.label(shown)} here…"; said.isNotBlank() -> said; else -> "${Sources.label(shown)} is held here." },
                        style = MaterialTheme.typography.bodyLarge, color = c.onSurfaceVariant,
                    )
                }
                if (!bringing && said.isNotBlank()) { Spacer(Modifier.height(8.dp)); TextButton(onClick = { heldNow = false; store.bump() }) { EuLabel("Try again") } }
            }
        }
    }
}

/** One tile of the strip: the app's name, chosen or not, with the family's orb over its corner when it has unread conversations (and how many). */
@Composable
private fun FrameTile(label: String, on: Boolean, unread: Int, onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    Row(
        Modifier
            // the orb as family tabs wear it: over the top right corner, free to spill past it
            .drawWithContent { drawContent(); if (unread > 0) drawEuOrb(Offset(size.width - 6.dp.toPx(), 6.dp.toPx()), 9.dp.toPx()) }
            .clip(RoundedCornerShape(50)).background(if (on) c.primary.copy(alpha = 0.20f) else c.surfaceVariant).clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = MaterialTheme.typography.labelLarge, color = if (on) c.primary else c.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (unread > 0) Text("  $unread", style = MaterialTheme.typography.labelLarge, color = c.onSurfaceVariant)
    }
}
