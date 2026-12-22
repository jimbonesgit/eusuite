package com.eumeter.eumessages

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.eumeter.look.EuLabel
import com.eumeter.ui.files.ZoomMath
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * What the picture viewer's two buttons do where it runs. [save] keeps a copy where the person keeps pictures and
 * answers with what happened (null = no Save: the picture is already a file of theirs); [share] passes it on (to
 * any app on the phone; to the program the person's own computer opens pictures with) and answers only when it
 * could not. The words on the buttons are the host's, since the acts differ.
 */
class PictureActs(val save: (() -> String)?, val share: () -> String?, val saveWord: String = "Save", val shareWord: String = "Share")

/**
 * A RECEIVED PICTURE, LOOKED AT (docs/USABILITY_2026-11-21.md U17), the phone's viewer and the computer's: one
 * screen, drawn by both. It can be enlarged and moved, saved and passed on. What an act did is said in the viewer
 * itself: it is a window over the app, so the family's chip (under it) would not be seen.
 *
 * [load] reads the picture (off the thread that draws), [exists] says whether it is still there; [edge] is the
 * host's own inset (the phone's bars).
 */
@Composable
fun PictureView(key: Any, load: () -> ImageBitmap?, exists: () -> Boolean, acts: PictureActs, close: () -> Unit, edge: Modifier = Modifier) {
    val scope = rememberCoroutineScope()
    val file = key
    var said by remember(file) { mutableStateOf("") }
    Dialog(onDismissRequest = close, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        val bmp by produceState<ImageBitmap?>(null, file) { value = withContext(Dispatchers.IO) { load() } }
        var scale by remember(file) { mutableStateOf(1f) }
        var offset by remember(file) { mutableStateOf(Offset.Zero) }
        Column(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.94f)).then(edge)) {
            // ANY SIZE, WHERE THE FINGERS ARE (Jim, 2026-11-23: zoom is continuous, not steps): two fingers
            // enlarge the picture about the point between them, to any size from fitted to ZoomMath.MAX, and move
            // it; one finger (or the mouse held down) moves it once it is larger; the wheel enlarges it about the
            // pointer; an edge never comes away from its side. The arithmetic is the family's (ui-core ZoomMath:
            // euview's pictures, video and PDF pages zoom by the same).
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().clipToBounds(), contentAlignment = Alignment.Center) {
                val b = bmp
                val vw = constraints.maxWidth.toFloat()
                val vh = constraints.maxHeight.toFloat()
                val pad = with(LocalDensity.current) { 16.dp.toPx() }      // the picture's 8 dp margin, both sides
                val (fw, fh) = if (b == null) vw to vh else ZoomMath.fit(b.width.toFloat(), b.height.toFloat(), (vw - pad).coerceAtLeast(1f), (vh - pad).coerceAtLeast(1f))
                fun settle(s: Float, x: Float, y: Float) {
                    scale = s.coerceIn(ZoomMath.MIN, ZoomMath.MAX)
                    offset = if (scale <= 1f) Offset.Zero else Offset(ZoomMath.clamp(x, fw, scale, vw), ZoomMath.clamp(y, fh, scale, vh))
                }
                fun zoomBy(zoom: Float, at: Offset, pan: Offset = Offset.Zero) {
                    val s = (scale * zoom).coerceIn(ZoomMath.MIN, ZoomMath.MAX)
                    val z = s / scale
                    settle(s, ZoomMath.zoomAbout(offset.x, at.x - vw / 2f, z) + pan.x, ZoomMath.zoomAbout(offset.y, at.y - vh / 2f, z) + pan.y)
                }
                Box(
                    Modifier.fillMaxSize()
                        .pointerInput(file, fw, fh, vw, vh) { detectTransformGestures { centroid, pan, zoom, _ -> zoomBy(zoom, centroid, pan) } }
                        .pointerInput(file, fw, fh, vw, vh) {
                            // the wheel: a notch in or out, about where the pointer is
                            awaitPointerEventScope {
                                while (true) {
                                    val e = awaitPointerEvent()
                                    if (e.type != PointerEventType.Scroll) continue
                                    val c = e.changes.firstOrNull() ?: continue
                                    if (c.scrollDelta.y != 0f) { zoomBy(PictureZoom.wheel(c.scrollDelta.y), c.position); c.consume() }
                                }
                            }
                        }
                        .pointerInput(file, fw, fh, vw, vh) {
                            // a double tap still jumps: in where the finger is, or back to the whole picture; it glides there
                            detectTapGestures(onDoubleTap = { p ->
                                val from = scale; val at = offset
                                val to = if (from > 1.01f) 1f else ZoomMath.DOUBLE_TAP
                                val fx = p.x - vw / 2f; val fy = p.y - vh / 2f
                                scope.launch {
                                    androidx.compose.animation.core.animate(0f, 1f, animationSpec = androidx.compose.animation.core.tween(220)) { v, _ ->
                                        val s = from + (to - from) * v
                                        val z = s / from
                                        if (to <= 1f) { scale = s; offset = at * (1f - v) } else settle(s, ZoomMath.zoomAbout(at.x, fx, z), ZoomMath.zoomAbout(at.y, fy, z))
                                    }
                                    if (to <= 1f) settle(1f, 0f, 0f)
                                }
                            })
                        },
                )
                if (b != null) Image(
                    b, "Picture", contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize().padding(8.dp).graphicsLayer { scaleX = scale; scaleY = scale; translationX = offset.x; translationY = offset.y },
                )
                // a file that is gone or can't be read says so, instead of a black screen
                else if (!exists()) Text("This picture is no longer kept here.", color = Color.White, style = MaterialTheme.typography.bodyMedium)
            }
            if (said.isNotEmpty()) SelectionContainer(Modifier.padding(horizontal = 16.dp)) { Text(said, color = Color.White, style = MaterialTheme.typography.bodySmall) }
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                // the family's Close (docs/FAMILY_UI.md §4: the icon, at the start); Save and Share keep their words,
                // ghosted when the picture is gone (the white used to stay bright on a button that did nothing)
                IconButton(onClick = close) { Icon(Icons.Outlined.Close, "Close", tint = Color.White) }
                Box(Modifier.weight(1f))
                val there = exists()
                val ink = if (there) Color.White else Color.White.copy(alpha = 0.38f)
                acts.save?.let { save ->
                    TextButton(enabled = there, onClick = { scope.launch { said = withContext(Dispatchers.IO) { save() } } }) { EuLabel(acts.saveWord, color = ink) }
                }
                TextButton(enabled = there, onClick = { acts.share()?.let { said = it } }) { EuLabel(acts.shareWord, color = ink) }
            }
        }
    }
}

/** The viewer's wheel: one notch is a fifth larger or smaller (plain, so it can be tested). */
object PictureZoom {
    const val NOTCH = 1.2f
    fun wheel(delta: Float): Float = if (delta < 0f) NOTCH else 1f / NOTCH
}

/** The line a file handed to a conversation's own app leaves in the thread: what was handed, by name (the phone's and the computer's). */
object Handing {
    fun line(names: List<String>, text: String): String =
        (if (names.size == 1) "[file: ${names[0]}]" else "[${names.size} files]") + (if (text.isBlank()) "" else "\n$text")

    /** “name”, or "3 files": how a dialog names what is about to be handed over. */
    fun what(names: List<String>): String = if (names.size == 1) "“${names[0]}”" else "${names.size} files"
}
