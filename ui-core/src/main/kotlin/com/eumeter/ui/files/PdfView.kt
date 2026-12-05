package com.eumeter.ui.files

import com.eumeter.look.*

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// ── V6: PDF ─────────────────────────────────────────────────────────────────

/**
 * A PDF TO READ (V6), rebuilt 2026-11-18 ("not competitive"): one smooth
 * column of pages, the WHOLE document zoomable — pinch about the fingers,
 * double tap in to 2.5× and back — with pages re-rendered sharp once a zoom
 * settles (and kept in a small cache, so scrolling back is instant). The
 * page pill ("3 / 120") opens "Go to page"; a handle on the right edge drags
 * through a long document; the page you were on is remembered
 * ([FilePlatform.resume]). Where the platform can read a page's words
 * ([PdfDoc.text]: Android 15's renderer), "Text" shows them selectable and
 * Find goes from page to page through them.
 */
@Composable
internal fun PdfBody(source: FileSource) {
    val open = LocalFilePlatform.current.openPdf ?: return InfoBody(source, FileKind.PDF)
    val opened by produceState<Result<PdfDoc?>?>(null, source) {
        val r = withContext(Dispatchers.IO) { runCatching { open(source) } }
        value = r
        awaitDispose { r.getOrNull()?.let { d -> synchronized(d) { runCatching { d.close() } } } }
    }
    val r = opened ?: return Loading()
    val doc = r.getOrNull()?.takeIf { it.pageCount > 0 }
        ?: return InfoBody(source, FileKind.PDF, reason = "This PDF can't be opened here.")
    PdfPages(doc, source)
}

/** Rendered pages by (page, width), up to a byte budget; the least recently shown go first. */
private class PageCache(private val budget: Long) {
    private val map = LinkedHashMap<Long, ImageBitmap>(32, 0.75f, true)
    private var bytes = 0L
    private fun key(page: Int, width: Int) = (page.toLong() shl 20) or width.toLong()
    private fun cost(b: ImageBitmap) = b.width.toLong() * b.height * 4
    @Synchronized fun get(page: Int, width: Int): ImageBitmap? = map[key(page, width)]
    /** Any rendering of [page] at all — shown, a little soft, while a sharper one is made. */
    @Synchronized fun any(page: Int): ImageBitmap? = map.entries.lastOrNull { (it.key shr 20).toInt() == page }?.value
    @Synchronized fun put(page: Int, width: Int, b: ImageBitmap) {
        map.put(key(page, width), b)?.let { bytes -= cost(it) }
        bytes += cost(b)
        val it = map.entries.iterator()
        while (bytes > budget && map.size > 1 && it.hasNext()) {
            val e = it.next()
            if (e.value === b) continue
            bytes -= cost(e.value); it.remove()
        }
    }
}

@Composable
private fun PdfPages(doc: PdfDoc, source: FileSource) {
    val platform = LocalFilePlatform.current
    val resume = platform.resume
    val count = doc.pageCount
    val start = remember(source) { resume?.load(source, "pdf-page")?.toInt()?.coerceIn(0, count - 1) ?: 0 }
    val list = rememberLazyListState(initialFirstVisibleItemIndex = start)
    val cache = remember(doc) { PageCache(120L * 1024 * 1024) }
    val scope = rememberCoroutineScope()
    var scale by remember { mutableFloatStateOf(1f) }
    var ox by remember { mutableFloatStateOf(0f) }
    var settled by remember { mutableFloatStateOf(1f) }
    var jumpAsk by remember { mutableStateOf(false) }
    var showText by remember { mutableStateOf<Int?>(null) }
    val find = remember { FindState() }
    var scrolling by remember { mutableStateOf(false) }

    // The page reached is kept a beat after scrolling stops (the first page is no place to keep).
    LaunchedEffect(list) {
        snapshotFlow { list.firstVisibleItemIndex }.collectLatest { p ->
            delay(600)
            resume?.save(source, "pdf-page", if (p > 0) p.toLong() else null)
        }
    }
    LaunchedEffect(scale) { delay(220); settled = scale }
    LaunchedEffect(list.isScrollInProgress) {
        if (list.isScrollInProgress) scrolling = true else { delay(1500); scrolling = false }
    }
    val back = platform.backHandler
    if (back != null) {
        back(find.open) { find.close() }
        back(scale > 1f && !find.open) { scale = 1f; ox = 0f }
    }

    // FIND through the pages' words (only where the platform reads them).
    // each page's words, read once (off the main thread) and kept while the document is open
    val texts = remember(doc) { java.util.concurrent.ConcurrentHashMap<Int, String>() }
    fun textOf(i: Int): String? = texts[i] ?: synchronized(doc) { runCatching { doc.text(i) }.getOrNull() }?.also { texts[i] = it }
    val canText by produceState(false, doc) { value = withContext(Dispatchers.IO) { textOf(0) != null } }
    val hits by produceState(emptyList<Int>(), doc, find.query) {
        val q = find.query.trim()
        if (q.isEmpty()) { value = emptyList(); return@produceState }
        delay(250)
        value = withContext(Dispatchers.IO) { (0 until count).filter { i -> textOf(i)?.contains(q, ignoreCase = true) == true } }
    }
    LaunchedEffect(hits, find.current) { hits.getOrNull(find.current)?.let { list.animateScrollToItem(it) } }

    val page = list.firstVisibleItemIndex.coerceIn(0, count - 1)
    Column(Modifier.fillMaxSize()) {
        if (canText) {
            Row(Modifier.padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                ToolIcon(EuIcons.Search, "Find", on = find.open) { if (find.open) find.close() else find.open = true }
                TextButton(onClick = { showText = page }) { EuLabel("Text of page ${page + 1}") }
            }
            if (find.open) FindBar(find, hits.size)
            if (find.open && find.query.isNotBlank() && hits.isNotEmpty()) Text(
                "On " + counted(hits.size, "page") + " — now page ${(hits.getOrNull(find.current) ?: 0) + 1}",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp),
            )
        }
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().clipToBounds().background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))) {
            val vw = constraints.maxWidth.toFloat()
            val vh = constraints.maxHeight.toFloat()
            val base = constraints.maxWidth.coerceIn(1, 1600)
            val renderW = ZoomMath.renderWidth(base, settled)
            // Zoom grows the pages down from the top edge; the extra room at the end lets the last
            // page's foot still be scrolled into view while zoomed.
            val density = LocalDensity.current
            val extra = with(density) { (vh * (1f - 1f / scale)).toDp() }
            LazyColumn(
                state = list,
                contentPadding = PaddingValues(top = 8.dp, bottom = 8.dp + extra),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxSize()
                    .graphicsLayer { scaleX = scale; scaleY = scale; translationX = ox; transformOrigin = TransformOrigin(0.5f, 0f) }
                    // PINCH, before the list sees it: two fingers zoom the whole document about themselves;
                    // zoomed in, one finger also pans sideways (the list itself scrolls up and down).
                    .pointerInput(vw, vh) {
                        awaitEachGesture {
                            awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                            do {
                                val ev = awaitPointerEvent(PointerEventPass.Initial)
                                val fingers = ev.changes.count { it.pressed }
                                if (fingers >= 2) {
                                    val zoom = ev.calculateZoom()
                                    val pan = ev.calculatePan()
                                    // these positions are inside the scaled layer: back to the viewport's
                                    val c = ev.calculateCentroid(useCurrent = true)
                                    val cx = (c.x - vw / 2f) * scale + vw / 2f + ox
                                    val cy = c.y * scale
                                    val s = (scale * zoom).coerceIn(ZoomMath.MIN, 5f)
                                    val z = s / scale
                                    // sideways: the point under the fingers stays put
                                    val nx = ZoomMath.zoomAbout(ox, cx - vw / 2f, z) + pan.x * scale
                                    // up and down: the list scrolls so the same line stays under them
                                    list.dispatchRawDelta(cy / scale - cy / s - pan.y)
                                    scale = s
                                    ox = if (s <= 1f) 0f else ZoomMath.clamp(nx, vw, s, vw)
                                    ev.changes.forEach { it.consume() }
                                } else if (scale > 1f && fingers == 1) {
                                    val pan = ev.calculatePan()
                                    ox = ZoomMath.clamp(ox + pan.x * scale, vw, scale, vw)
                                }
                            } while (ev.changes.any { it.pressed })
                        }
                    }
                    .pointerInput(vw, vh) {
                        detectTapGestures(onDoubleTap = { p ->
                            if (scale > 1f) { scale = 1f; ox = 0f }
                            else {
                                val z = ZoomMath.DOUBLE_TAP
                                list.dispatchRawDelta(p.y - p.y / z)
                                ox = ZoomMath.clamp(ZoomMath.zoomAbout(0f, p.x - vw / 2f, z), vw, z, vw)
                                scale = z
                            }
                        })
                    },
            ) {
                items(count) { i -> PdfPageItem(doc, i, renderW, cache) }
            }
            // THE PAGE PILL: where you are; a tap asks which page to go to.
            Text(
                "${page + 1} / $count",
                style = MaterialTheme.typography.labelLarge,
                modifier = Modifier.align(Alignment.BottomCenter).padding(12.dp)
                    .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.92f), RoundedCornerShape(50))
                    .clickable { jumpAsk = true }
                    .padding(horizontal = 14.dp, vertical = 6.dp),
            )
            // THE HANDLE: on a long document, drag it to travel through the pages.
            if (count > 4) {
                val handleH = 44.dp
                val track = vh - with(density) { handleH.toPx() }
                val frac = if (count <= 1) 0f else page.toFloat() / (count - 1)
                var dragFrac by remember { mutableStateOf<Float?>(null) }
                val shown = dragFrac ?: frac
                val visible = scrolling || dragFrac != null
                Box(
                    Modifier.align(Alignment.TopEnd).fillMaxHeight().width(28.dp)
                        .pointerInput(count, track) {
                            detectVerticalDragGestures(
                                onDragStart = { o -> dragFrac = (o.y / track).coerceIn(0f, 1f) },
                                onDragEnd = { dragFrac = null },
                                onDragCancel = { dragFrac = null },
                            ) { ch, dy ->
                                ch.consume()
                                val f = ((dragFrac ?: frac) + dy / track).coerceIn(0f, 1f)
                                dragFrac = f
                                scope.launch { list.scrollToItem(((count - 1) * f).toInt()) }
                            }
                        },
                ) {
                    if (visible) Box(
                        Modifier.offset { IntOffset(0, (track * shown).toInt()) }
                            .align(Alignment.TopEnd).padding(end = 4.dp)
                            .size(6.dp, handleH)
                            .background(MaterialTheme.colorScheme.primary, RoundedCornerShape(3.dp)),
                    )
                }
                if (dragFrac != null) Text(
                    "Page ${((count - 1) * shown).toInt() + 1}",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.align(Alignment.Center)
                        .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.92f), RoundedCornerShape(8.dp))
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                )
            }
        }
    }

    if (jumpAsk) GoToPage(count, page, onDismiss = { jumpAsk = false }) { target ->
        jumpAsk = false
        scope.launch { list.scrollToItem(target) }
    }
    showText?.let { i -> PageText(doc, i, onDismiss = { showText = null }) }
}

@Composable
private fun PdfPageItem(doc: PdfDoc, i: Int, renderW: Int, cache: PageCache) {
    val aspect = remember(doc, i) { synchronized(doc) { runCatching { doc.aspect(i) }.getOrDefault(1.414f) } }
    val bmp by produceState(cache.get(i, renderW) ?: cache.any(i), doc, i, renderW) {
        if (cache.get(i, renderW) != null) return@produceState
        delay(16) // a fling past a page doesn't render it
        val made = withContext(Dispatchers.IO) { synchronized(doc) { runCatching { doc.render(i, renderW) }.getOrNull() } }
        if (made != null) { cache.put(i, renderW, made); value = made }
    }
    Box(
        Modifier.fillMaxWidth().padding(horizontal = 8.dp)
            .aspectRatio(1f / aspect.coerceIn(0.1f, 10f))
            .background(Color.White),
    ) {
        bmp?.let {
            Image(it, contentDescription = "Page ${i + 1}", contentScale = ContentScale.FillBounds,
                filterQuality = FilterQuality.High, modifier = Modifier.fillMaxSize())
        }
    }
}

@Composable
private fun GoToPage(count: Int, current: Int, onDismiss: () -> Unit, go: (Int) -> Unit) {
    var text by remember { mutableStateOf("${current + 1}") }
    val n = text.trim().toIntOrNull()
    val ok = n != null && n in 1..count
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Go to page") },
        text = {
            com.eumeter.look.EuOutlinedTextField(
                value = text, onValueChange = { text = it.filter(Char::isDigit).take(6) },
                singleLine = true, label = { Text("1 – $count") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            )
        },
        confirmButton = { TextButton(onClick = { if (ok) go(n!! - 1) }, enabled = ok) { EuLabel("Go") } },
        dismissButton = { TextButton(onClick = onDismiss) { EuLabel("Cancel") } },
    )
}

/** A page's words, selectable and copyable (family rule: everything shown can be copied). */
@Composable
private fun PageText(doc: PdfDoc, i: Int, onDismiss: () -> Unit) {
    val text by produceState<String?>(null, doc, i) {
        value = withContext(Dispatchers.IO) { synchronized(doc) { runCatching { doc.text(i) }.getOrNull() } } ?: ""
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Page ${i + 1}") },
        text = {
            Box(Modifier.heightIn(max = 480.dp).verticalScroll(rememberScrollState())) {
                val t = text
                when {
                    t == null -> Text("Reading…")
                    t.isBlank() -> Text("No words on this page that can be copied — it may be a scan.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    else -> SelectionContainer { Text(t, style = MaterialTheme.typography.bodyMedium) }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { EuLabel("Close") } },
    )
}
