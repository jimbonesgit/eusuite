package com.eumeter.eusync.desktop

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import java.awt.MenuItem
import java.awt.PopupMenu
import java.awt.SystemTray
import java.awt.TrayIcon
import javax.swing.SwingUtilities

/**
 * THE PLAIN TRAY, WHICH CAN NEVER TAKE EUSYNC DOWN.
 *
 * The tray eusync is meant to have is the desktop's own (dorkbox, in Main.kt).
 * This is what stands in when that one cannot start: Java's AWT icon. It is
 * plainer (no transparency on Linux, a Java-looking menu), and until
 * 2026-11-22 it was Compose's `Tray`, which THROWS when the desktop has no
 * legacy tray to stand in, or stops having one while eusync runs: on
 * 2026-11-22 00:06 that exception ended the whole program ("The system tray
 * is not supported on the current platform") and nothing synced for hours.
 * A carrier must not stop carrying because of an icon.
 *
 * So every touch of the AWT tray here is guarded. With no tray to stand in,
 * [onNoTray] is called once (the caller shows the window, so eusync is still
 * reachable), the outcome is written to eusync.log, and syncing goes on.
 */
@Composable
fun PlainTray(
    iconResource: String,
    tooltip: String,
    statusLine: String,
    windowVisible: Boolean,
    onQuickSync: () -> Unit,
    onFullCheck: () -> Unit,
    onToggleWindow: () -> Unit,
    onQuit: () -> Unit,
    onNoTray: () -> Unit,
    /** Nearby is on: "Send clipboard to phone" and "Send a file to phone…" are in the menu. */
    nearby: Boolean = false,
    onSendClipboard: () -> Unit = {},
    onSendFile: () -> Unit = {},
) {
    val sendClip by rememberUpdatedState(onSendClipboard)
    val sendFile by rememberUpdatedState(onSendFile)
    val quick by rememberUpdatedState(onQuickSync)
    val full by rememberUpdatedState(onFullCheck)
    val toggle by rememberUpdatedState(onToggleWindow)
    val quit by rememberUpdatedState(onQuit)
    val noTray by rememberUpdatedState(onNoTray)

    class Parts(val icon: TrayIcon, val status: MenuItem, val window: MenuItem, val menu: PopupMenu, val nearby: List<MenuItem>)

    val parts = remember {
        runCatching {
            if (!SystemTray.isSupported()) error("this desktop has no tray Java can use")
            val status = MenuItem(statusLine).apply { isEnabled = false }
            val window = MenuItem(if (windowVisible) "Hide window" else "Show window")
            fun item(label: String, act: () -> Unit) = MenuItem(label).apply {
                addActionListener { SwingUtilities.invokeLater { runCatching(act) } }
            }
            window.addActionListener { SwingUtilities.invokeLater { runCatching { toggle() } } }
            val menu = PopupMenu().apply {
                add(status)
                add(item("Quick sync") { quick() })
                add(item("Full check") { full() })
                add(window)
                add(item("Quit") { quit() })
            }
            val image = javax.imageio.ImageIO.read(Parts::class.java.getResource("/$iconResource"))
            val icon = TrayIcon(image, tooltip, menu).apply { isImageAutoSize = true }
            SystemTray.getSystemTray().add(icon)
            Forensics.note("tray: the plain (Java) tray icon is in place")
            val nearbyItems = listOf(item("Send clipboard to phone") { sendClip() }, item("Send a file to phone\u2026") { sendFile() })
            Parts(icon, status, window, menu, nearbyItems)
        }.onFailure {
            Forensics.note("tray: no tray icon at all — ${it.javaClass.simpleName}: ${it.message}; the window is shown instead and syncing goes on")
        }.getOrNull()
    }

    LaunchedEffect(parts) { if (parts == null) runCatching { noTray() } }

    if (parts != null) {
        LaunchedEffect(iconResource) {
            runCatching {
                parts.icon.image = javax.imageio.ImageIO.read(Parts::class.java.getResource("/$iconResource"))
            }
        }
        LaunchedEffect(tooltip, statusLine, windowVisible) {
            runCatching {
                parts.icon.toolTip = tooltip
                parts.status.label = statusLine
                parts.window.label = if (windowVisible) "Hide window" else "Show window"
            }
        }
        LaunchedEffect(nearby) {
            runCatching {
                val shown = parts.nearby.first().parent != null
                if (nearby && !shown) parts.nearby.forEachIndexed { i, it -> parts.menu.insert(it, 3 + i) }
                if (!nearby && shown) parts.nearby.forEach { parts.menu.remove(it) }
            }
        }
        DisposableEffect(parts) {
            onDispose { runCatching { SystemTray.getSystemTray().remove(parts.icon) } }
        }
    }
}
