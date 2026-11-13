package com.eumeter.eufiles.desktop

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import com.eumeter.ui.filesmanager.EufilesDark
import com.eumeter.ui.filesmanager.EufilesLight
import com.eumeter.ui.filesmanager.FilesManager

/** eufiles on the desktop: the phone's screens (shared), one readable column, over plain folders. */
fun main(args: Array<String>) = application {
    // X11 WM_CLASS pinned to "eufiles" so the dock matches the desktop entry —
    // the family's reflection fix, and like theirs it MUST run inside
    // application{} (early AWT init freezes display-scale detection).
    remember {
        runCatching {
            val toolkit = java.awt.Toolkit.getDefaultToolkit()
            val field = toolkit.javaClass.getDeclaredField("awtAppClassName")
            field.isAccessible = true
            field.set(toolkit, "eufiles")
        }
    }
    Window(
        onCloseRequest = ::exitApplication,
        title = "eufiles",
        icon = painterResource("eufiles-icon.png"),
        state = rememberWindowState(size = DpSize(760.dp, 860.dp)),
    ) {
        val scope = rememberCoroutineScope()
        val host = remember { DesktopLibrary(scope) }
        MaterialTheme(colorScheme = if (isSystemInDarkTheme()) EufilesDark else EufilesLight) {
            Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                    Box(Modifier.widthIn(max = 760.dp).fillMaxHeight()) { FilesManager(host, start = startLoc(args)) }
                }
            }
        }
    }
}

/** "eufiles /some/folder" or a file:// URI (how the desktop opens a folder with its default app). */
private fun startLoc(args: Array<String>): com.eumeter.ui.filesmanager.Loc? {
    val a = args.firstOrNull { !it.startsWith("-") } ?: return null
    val path = if (a.startsWith("file://")) java.net.URI(a).path else a
    val f = java.io.File(path)
    val dir = if (f.isDirectory) f else f.parentFile ?: return null
    return com.eumeter.ui.filesmanager.Loc("fs", dir.absolutePath)
}
