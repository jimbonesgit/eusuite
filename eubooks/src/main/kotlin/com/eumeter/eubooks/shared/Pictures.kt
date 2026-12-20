package com.eumeter.eubooks

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.eumeter.eubooks.core.Book
import com.eumeter.eubooks.core.Picture
import com.eumeter.eubooks.core.PrintedPages
import com.eumeter.look.EuIconAction
import com.eumeter.look.EuIcons
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** A picture of the book, or a whole page of a scan or comic, seen large: pinch, the wheel, a double tap; Back closes it. */
@Composable
internal fun LargePicture(book: Book, src: String, onClose: () -> Unit) {
    val host = LocalHost.current
    host.Back(true, onClose)
    var missing by remember(src) { mutableStateOf(false) }
    val image by produceState<ImageBitmap?>(null, src) {
        value = withContext(Dispatchers.IO) { (if (book is PrintedPages) book.resource("$src@3200") else book.resource(src))?.let { host.decodeImage(it) } }
        missing = value == null
    }
    LaunchedEffect(missing) { if (missing) onClose() }
    var zoom by remember(src) { mutableStateOf(1f) }
    var shift by remember(src) { mutableStateOf(Offset.Zero) }
    fun zoomTo(z: Float, at: Offset, w: Float, h: Float) {
        val n = z.coerceIn(1f, 12f); val c = Offset(w / 2, h / 2)
        shift = if (n == 1f) Offset.Zero else (at - c) - ((at - c) - shift) * (n / zoom)
        zoom = n
    }
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        val im = image
        if (im == null) CircularProgressIndicator(Modifier.align(Alignment.Center))
        else Canvas(Modifier.fillMaxSize()
            .pointerInput(im) { detectTapGestures(onDoubleTap = { p -> zoomTo(if (zoom > 1.05f) 1f else 2.5f, p, size.width.toFloat(), size.height.toFloat()) }) }
            .pointerInput(im) { detectTransformGestures { at, pan, z, _ -> zoomTo(zoom * z, at, size.width.toFloat(), size.height.toFloat()); if (zoom > 1f) shift += pan } }
            .pointerInput(im) {
                awaitPointerEventScope {
                    while (true) {
                        val e = awaitPointerEvent()
                        if (e.type != PointerEventType.Scroll) continue
                        val c = e.changes.firstOrNull() ?: continue
                        zoomTo(zoom * if (c.scrollDelta.y < 0) 1.2f else 1 / 1.2f, c.position, size.width.toFloat(), size.height.toFloat()); c.consume()
                    }
                }
            }) {
            val s = minOf(size.width / im.width, size.height / im.height) * zoom
            val w = im.width * s; val h = im.height * s
            // the picture never leaves the window
            val mx = maxOf(0f, (w - size.width) / 2); val my = maxOf(0f, (h - size.height) / 2)
            val x = shift.x.coerceIn(-mx, mx); val y = shift.y.coerceIn(-my, my)
            drawImage(im, dstOffset = IntOffset(((size.width - w) / 2 + x).toInt(), ((size.height - h) / 2 + y).toInt()), dstSize = IntSize(w.toInt(), h.toInt()),
                filterQuality = androidx.compose.ui.graphics.FilterQuality.High)
        }
        Box(Modifier.align(Alignment.TopEnd).padding(8.dp)) { EuIconAction(EuIcons.Close, "Close", onClick = onClose) }
    }
}

/** Pages that are pictures, one under the other; each read as it comes near and let go when it is far. */
@Composable
internal fun PictureScroll(ob: OpenBook, start: Int, onTap: () -> Unit, onLarge: (String) -> Unit, onPlace: (Int) -> Unit) {
    val host = LocalHost.current
    val list = rememberLazyListState(start)
    val shapes = remember { mutableStateMapOf<Int, Float>() }
    LaunchedEffect(list) { snapshotFlow { list.firstVisibleItemIndex }.collect { onPlace(it) } }
    LazyColumn(Modifier.fillMaxSize(), state = list) {
        items(ob.book.chapters.size, key = { it }) { i ->
            val src = remember(i) { (ob.book.chapters[i].blocks.firstOrNull() as? Picture)?.src }
            val im by produceState<ImageBitmap?>(null, i) {
                value = withContext(Dispatchers.IO) { src?.let { ob.book.resource(it) }?.let { host.decodeImage(it) } }
                value?.let { shapes[i] = it.width.toFloat() / it.height }
            }
            Box(Modifier.fillMaxWidth().padding(bottom = 6.dp).aspectRatio(shapes[i] ?: shapes.values.firstOrNull() ?: 0.7f)
                .pointerInput(i) { detectTapGestures(onTap = { onTap() }, onLongPress = { src?.let(onLarge) }) }, Alignment.Center) {
                im?.let { Image(it, "Page ${i + 1}", Modifier.fillMaxSize(), contentScale = ContentScale.Fit) } ?: CircularProgressIndicator()
            }
        }
    }
}
