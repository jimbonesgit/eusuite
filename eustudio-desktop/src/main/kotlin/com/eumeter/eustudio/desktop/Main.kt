package com.eumeter.eustudio.desktop

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPlacement
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import com.eumeter.desk.WindowMemory
import com.eumeter.look.EuFamily
import com.eumeter.look.euDark
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import java.io.File

/** The computer's keys as a piano: the home row is the white keys from C, the row above it the black ones. */
private val PIANO = mapOf(
    Key.A to 0, Key.W to 1, Key.S to 2, Key.E to 3, Key.D to 4, Key.F to 5, Key.T to 6, Key.G to 7,
    Key.Y to 8, Key.H to 9, Key.U to 10, Key.J to 11, Key.K to 12, Key.O to 13, Key.L to 14,
)

/** Keys that are down, and the note each one started (the octave may change while it is held). */
private val keysDown = HashMap<Key, Int>()

private fun keys(s: Studio, e: KeyEvent): Boolean {
    if (s.project == null || s.typing) return false
    if (e.isCtrlPressed || e.isMetaPressed) {
        if (e.type == KeyEventType.KeyDown && e.key == Key.Z) { s.undo(); return true }
        return false
    }
    PIANO[e.key]?.let { step ->
        if (e.type == KeyEventType.KeyDown) {
            // a held key repeats: only its first press is a note
            if (e.key !in keysDown) { val pitch = (s.octave + 1) * 12 + step; keysDown[e.key] = pitch; s.noteOn(pitch) }
        } else if (e.type == KeyEventType.KeyUp) keysDown.remove(e.key)?.let { s.noteOff(it) }
        return true
    }
    if (e.type != KeyEventType.KeyDown) return false
    when (e.key) {
        Key.Spacebar -> s.togglePlay()
        Key.Z -> s.octave = maxOf(0, s.octave - 1)
        Key.X -> s.octave = minOf(8, s.octave + 1)
        Key.Delete, Key.Backspace -> s.placed?.let { s.removePlacement(it) } ?: return false
        else -> return false
    }
    return true
}

fun main(args: Array<String>) {
    val studio = Studio(CoroutineScope(SupervisorJob() + Dispatchers.Main))
    // a folder given on the command line is opened (or made, when it holds no project yet)
    val given = args.firstOrNull()?.let(::File)
    application {
        // WM_CLASS "eustudio", so the dock matches the program (the family's fix)
        remember {
            runCatching {
                val tk = java.awt.Toolkit.getDefaultToolkit()
                tk.javaClass.getDeclaredField("awtAppClassName").apply { isAccessible = true }.set(tk, "eustudio")
            }
            if (given != null) studio.create(given, given.absoluteFile.name)
        }
        Window(
            onCloseRequest = { studio.audio.stop(); studio.midi.close(); exitApplication() },
            title = studio.project?.name?.ifEmpty { null }?.let { "$it · eustudio" } ?: "eustudio",
            // the mark, S6 (Jim, 2026-12-04): the family's tile, drawn by scripts/family_icons.py lay eustudio
            icon = androidx.compose.ui.res.painterResource("eustudio-icon.png"),
            // made where it was left, so its first frame is there (eu-desk WindowMemory)
            state = run {
                val o = remember { WindowMemory.opening("eustudio", 1240, 820) }
                rememberWindowState(
                    placement = if (o.maximized) WindowPlacement.Maximized else WindowPlacement.Floating,
                    position = if (o.x != null && o.y != null) WindowPosition((o.x ?: 0).dp, (o.y ?: 0).dp) else WindowPosition.PlatformDefault,
                    size = DpSize(o.width.dp, o.height.dp),
                )
            },
            onPreviewKeyEvent = { e -> keys(studio, e) },
        ) {
            DisposableEffect(window) { val m = WindowMemory.follow(window, "eustudio"); onDispose { m.close() } }
            EuFamily(euDark()) {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) { StudioScreen(studio) }
            }
        }
    }
}
