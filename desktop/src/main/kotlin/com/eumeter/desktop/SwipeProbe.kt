package com.eumeter.desktop

import com.eumeter.ui.files.EuLabel
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.singleWindowApplication
import com.eumeter.desktop.ui.EumeterTheme
import com.eumeter.desktop.ui.pageSwipe
import java.io.File

/**
 * THE SIDESCROLL PROBE. Run it, put the pointer in the box, push sideways.
 *
 * Left: every pointer event the box receives, as Compose delivers it —
 * type, the native AWT button, scroll deltas, wheel rotation, modifiers,
 * timing. Right: the REAL page-flip modifier (the one the home grid uses)
 * counting how many pages it would have turned, push by push.
 *
 * Everything is also appended to ~/.config/eumeter/swipe-probe.log so the
 * run can be pasted back. Built because three "fixes" were made against a
 * guessed input shape (Jim, 2026-09-23: "give me something to use to find
 * out").
 */
fun main() = singleWindowApplication(title = "eumeter sidescroll probe") {
    EumeterTheme {
        Probe()
    }
}

private data class Ev(val at: Long, val line: String)

@androidx.compose.runtime.Composable
private fun Probe() {
    val log = remember { mutableStateListOf<Ev>() }
    var flips by remember { mutableStateOf(0) }
    var lastFlipAt by remember { mutableStateOf(0L) }
    var pushes by remember { mutableStateOf(0) }
    val t0 = remember { System.currentTimeMillis() }
    val file = remember {
        File(System.getProperty("user.home"), ".config/eumeter/swipe-probe.log").also {
            it.parentFile?.mkdirs()
            it.appendText("\n==== probe started ${java.util.Date()} ====\n")
        }
    }
    fun note(line: String) {
        val now = System.currentTimeMillis()
        log.add(0, Ev(now - t0, line))
        if (log.size > 400) log.removeAt(log.lastIndex)
        runCatching { file.appendText("${now - t0} $line\n") }
    }
    val listState = rememberLazyListState()
    Column(Modifier.fillMaxSize().padding(12.dp)) {
        Text("Put the pointer in the box and push sideways on the trackpad. One gentle push, pause, one normal push, pause, one long push.",
            style = MaterialTheme.typography.bodyMedium)
        Spacer(Modifier.height(8.dp))
        Row(Modifier.fillMaxWidth().weight(1f)) {
            // THE BOX: raw events on every pass, plus the real flip modifier.
            Box(
                Modifier.weight(1f).fillMaxSize()
                    .border(1.dp, MaterialTheme.colorScheme.outline)
                    .background(MaterialTheme.colorScheme.surface)
                    .pointerInput(Unit) {
                        awaitPointerEventScope {
                            while (true) {
                                val e = awaitPointerEvent(PointerEventPass.Initial)
                                if (e.type == PointerEventType.Move || e.type == PointerEventType.Enter || e.type == PointerEventType.Exit) continue
                                val n = e.nativeEvent
                                val native = when (n) {
                                    is java.awt.event.MouseWheelEvent -> "wheel rot=${n.wheelRotation} precise=${"%.3f".format(n.preciseWheelRotation)} shift=${n.isShiftDown} type=${n.scrollType}"
                                    is java.awt.event.MouseEvent -> "mouse button=${n.button} mods=${java.awt.event.InputEvent.getModifiersExText(n.modifiersEx)}"
                                    null -> "native=null"
                                    else -> "native=${n::class.java.simpleName}"
                                }
                                val c = e.changes.firstOrNull()
                                val sd = c?.scrollDelta
                                note("${e.type} dx=${sd?.x} dy=${sd?.y} pressed=${c?.pressed} $native")
                            }
                        }
                    }
                    // THE REAL THING: the home grid's modifier, verbatim.
                    .pageSwipe(enabled = true) { step ->
                        val now = System.currentTimeMillis()
                        if (now - lastFlipAt > 600) pushes++
                        lastFlipAt = now
                        flips++
                        note(">>> FLIP $step  (flips so far $flips)")
                    },
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("pages turned: $flips", style = MaterialTheme.typography.headlineMedium, color = MaterialTheme.colorScheme.primary)
                    Text("in about $pushes push${if (pushes == 1) "" else "es"}", style = MaterialTheme.typography.bodyMedium)
                    Spacer(Modifier.height(12.dp))
                    FilledTonalButton(onClick = { flips = 0; pushes = 0; log.clear(); note("---- reset ----") }) { EuLabel("Reset") }
                }
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1.2f).fillMaxSize()) {
                Text("Events (newest first) — also in ~/.config/eumeter/swipe-probe.log", style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                LazyColumn(Modifier.fillMaxSize(), state = listState) {
                    items(log, key = { it.at.toString() + it.line.hashCode() }) { ev ->
                        Text(
                            "${ev.at}ms  ${ev.line}",
                            style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                            color = if (ev.line.startsWith(">>>")) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }
            }
        }
    }
    LaunchedEffect(Unit) { note("window open; pointer box ready") }
}
