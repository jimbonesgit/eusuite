package com.eumeter.eubooks

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.foundation.focusable
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFontFamilyResolver
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.eumeter.eubooks.core.Anchor
import com.eumeter.eubooks.core.Annotation
import com.eumeter.eubooks.core.Epub
import com.eumeter.eubooks.core.Kind
import com.eumeter.eubooks.core.Placement
import com.eumeter.look.EuIconAction
import com.eumeter.look.EuIcons
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.UUID

/** One open book: its pages per chapter (for the current page size and text size), laid out as needed. */
private class OpenBook(val book: Epub, val id: String) {
    val pages = mutableStateMapOf<Int, ChapterPages>()
    var specKey: PageSpec? = null
    val lengths: IntArray by lazy { IntArray(book.chapters.size) { book.chapters[it].text.length } }
    val total: Int by lazy { lengths.sum().coerceAtLeast(1) }
    fun percent(ch: Int, off: Int): Int = ((lengths.take(ch).sum() + off).toLong() * 100 / total).toInt().coerceIn(0, 100)
    /**
     * HOW FAR A PAGE IS (2026-12-08, second pass): where it starts, but THE BOOK'S LAST PAGE IS 100%. A page
     * was only ever counted by its start, so a book read to its last page stood at 97% or so on the shelf and
     * in the reader for good: a figure that said "not finished" of a finished book.
     */
    fun percent(page: Page): Int {
        val lastOfChapter = pages[page.chapter]?.pages?.let { page.index >= it.lastIndex } ?: false
        val nothingAfter = (page.chapter + 1 until lengths.size).all { lengths[it] == 0 }
        return if (lastOfChapter && nothingAfter) 100 else percent(page.chapter, page.start)
    }
    val images = HashMap<String, androidx.compose.ui.graphics.ImageBitmap?>()
}

private data class Pos(val chapter: Int, val page: Int)

@Composable
fun ReaderScreen(shelved: Shelved, store: Store, onClose: () -> Unit) {
    val host = LocalHost.current
    var opened by remember { mutableStateOf<OpenBook?>(null) }
    var failed by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(shelved.file) {
        failed = null
        runCatching { withContext(Dispatchers.IO) { OpenBook(Epub.open(shelved.file), shelved.id) } }
            .onSuccess { opened = it }.onFailure { failed = it.message ?: "This book couldn't be opened." }
    }
    host.Back(true, onClose)
    val ob = opened
    when {
        failed != null -> Box(Modifier.fillMaxSize().padding(24.dp), Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                SelectionContainer { Text(failed!!, color = MaterialTheme.colorScheme.onBackground) }
                Spacer(Modifier.height(12.dp)); FilledTonalButton(onClick = onClose) { Text("Back to the library") }
            }
        }
        ob == null -> Box(Modifier.fillMaxSize(), Alignment.Center) { CircularProgressIndicator() }
        else -> Reading(ob, store, onClose)
    }
}

@Composable
private fun Reading(ob: OpenBook, store: Store, onClose: () -> Unit) {
    val host = LocalHost.current
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val fonts = LocalFontFamilyResolver.current
    val dir = LocalLayoutDirection.current
    // the book is laid out off the main thread with a measurer of its own; the foot's few words use a cached one
    val measurer = remember(fonts, density, dir) { TextMeasurer(fonts, density, dir, cacheSize = 0) }
    val footMeasurer = androidx.compose.ui.text.rememberTextMeasurer()
    val colors = MaterialTheme.colorScheme
    val look = PageLook(colors.background, colors.onBackground, colors.onSurfaceVariant)
    val dark = colors.background.luminance() < 0.4f

    // where we are: this device's own place, never another's unasked
    val start = remember { store.myPlace(ob.id) }
    var pos by remember { mutableStateOf<Pos?>(null) }
    var pendingOffset by remember { mutableStateOf<Pair<Int, Int>?>(start?.let { it.chapter.coerceIn(0, ob.book.chapters.size - 1) to it.offset } ?: (0 to 0)) }
    var chrome by remember { mutableStateOf(false) }
    var other by remember { mutableStateOf(store.otherPlace(ob.id)) }
    var notes by remember { mutableStateOf(store.notes(ob.id)) }
    LaunchedEffect(store.notesVersion) { notes = withContext(Dispatchers.IO) { store.notes(ob.id) } }
    var selection by remember { mutableStateOf<IntRange?>(null) }
    var selAnchor by remember { mutableStateOf<IntRange?>(null) }
    var selChapter by remember { mutableStateOf(-1) }
    var active by remember { mutableStateOf<Annotation?>(null) }
    var noteFor by remember { mutableStateOf<Annotation?>(null) }
    var sheet by remember { mutableStateOf<String?>(null) }   // "contents" | "notes" | "look"
    val turn = remember { TurnState() }
    val focus = remember { FocusRequester() }

    BoxWithConstraints(Modifier.fillMaxSize().background(colors.background)) {
        val wPx = constraints.maxWidth; val hPx = constraints.maxHeight
        val scroll = store.turn == TurnStyle.SCROLL
        val spec = PageSpec(wPx, hPx, store.textSize, look.ink, look.muted, colors.primary, density.density, flow = scroll)

        // a new page size, text size or way of reading lays the book out again, keeping the place
        LaunchedEffect(spec) {
            if (ob.specKey == spec) return@LaunchedEffect
            val keepAt = pos?.let { p -> ob.pages[p.chapter]?.pages?.getOrNull(p.page)?.let { p.chapter to it.start } }
            ob.specKey = spec; ob.pages.clear()
            if (keepAt != null) pendingOffset = keepAt
            pos = null
        }

        suspend fun ensure(ch: Int): ChapterPages? {
            if (ch < 0 || ch >= ob.book.chapters.size) return null
            ob.pages[ch]?.let { return it }
            val laid = withContext(Dispatchers.Default) {
                Paginator.layout(ob.book.chapters[ch], ch, spec, measurer) { src ->
                    synchronized(ob.images) { ob.images.getOrPut(src) { ob.book.resource(src)?.let { host.decodeImage(it) } } }
                }
            }
            if (ob.specKey == spec) ob.pages[ch] = laid
            return laid
        }

        // the place asked for becomes a page once its chapter is laid out
        LaunchedEffect(pendingOffset, spec) {
            val (ch, off) = pendingOffset ?: return@LaunchedEffect
            val cp = ensure(ch) ?: return@LaunchedEffect
            pos = Pos(ch, cp.pageOf(off)); pendingOffset = null
        }
        // neighbours ready before they're needed: the first frame of a turn already has both pages
        LaunchedEffect(pos?.chapter, spec) { pos?.let { p -> ensure(p.chapter + 1); ensure(p.chapter - 1) } }
        // the place is kept as the person reads
        LaunchedEffect(pos) {
            val p = pos ?: return@LaunchedEffect
            val page = ob.pages[p.chapter]?.pages?.getOrNull(p.page) ?: return@LaunchedEffect
            withContext(Dispatchers.IO) { store.savePlace(ob.id, p.chapter, page.start, ob.percent(page)) }
        }
        LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }

        fun pageAt(rel: Int): Page? {
            val p = pos ?: return null
            val cur = ob.pages[p.chapter] ?: return null
            return when {
                rel == 0 -> cur.pages.getOrNull(p.page)
                rel > 0 && p.page + 1 < cur.pages.size -> cur.pages[p.page + 1]
                rel > 0 -> ob.pages[p.chapter + 1]?.pages?.firstOrNull()
                p.page > 0 -> cur.pages[p.page - 1]
                else -> ob.pages[p.chapter - 1]?.pages?.lastOrNull()
            }
        }
        fun step(d: Dir) {
            val p = pos ?: return
            val cur = ob.pages[p.chapter] ?: return
            pos = when (d) {
                Dir.NEXT -> if (p.page + 1 < cur.pages.size) p.copy(page = p.page + 1) else if (ob.pages[p.chapter + 1] != null) Pos(p.chapter + 1, 0) else p
                Dir.PREV -> if (p.page > 0) p.copy(page = p.page - 1) else ob.pages[p.chapter - 1]?.let { Pos(p.chapter - 1, it.pages.size - 1) } ?: p
            }
            selection = null; active = null
        }
        fun jump(ch: Int, off: Int) { turn.finishNow(); pendingOffset = ch to off; pos = null; selection = null; active = null; sheet = null }

        fun marksIn(ch: Int): List<Marked> = notes.filter { it.kind == Kind.HIGHLIGHT && it.placement != Placement.UNPLACED && it.anchor?.chapter == ch }
            .map { Marked(it.anchor!!.start, it.anchor!!.end, Color(Mark.of(it.colour).argb).copy(alpha = if (dark) 0.36f else 0.42f)) }

        val footStyle = TextStyle(color = look.muted, fontSize = 11.sp)
        fun foot(page: Page?): androidx.compose.ui.text.TextLayoutResult? = page?.let {
            footMeasurer.measure(AnnotatedString("${ob.percent(it)}%"), footStyle)
        }

        fun highlightAt(page: Page, p: Offset): Annotation? {
            val o = page.offsetAt(p) ?: return null
            return notes.lastOrNull { it.kind == Kind.HIGHLIGHT && it.anchor?.chapter == page.chapter && o >= it.anchor!!.start && o < it.anchor!!.end }
        }
        fun tapOn(page: Page?, p: Offset, width: Float, paged: Boolean) {
            if (selection != null || active != null) { selection = null; active = null; return }
            if (page != null) {
                page.linkAt(p)?.let { href ->
                    if (href.startsWith("http://") || href.startsWith("https://") || href.startsWith("mailto:")) host.openOutside(href)
                    else ob.book.locate(href)?.let { (c, o) -> jump(c, o) }
                    return
                }
                highlightAt(page, p)?.let { active = it; return }
            }
            when {
                paged && p.x < width * 0.25f -> turn.launchTurn(scope, Dir.PREV, store.turn)
                paged && p.x > width * 0.75f -> turn.launchTurn(scope, Dir.NEXT, store.turn)
                else -> chrome = !chrome
            }
        }
        fun pressStart(page: Page?, p: Offset) {
            page ?: return
            val o = page.offsetAt(p) ?: return
            val w = page.wordAt(o) ?: (o..o)
            selAnchor = w; selection = w; selChapter = page.chapter; active = null
        }
        fun pressMove(page: Page?, p: Offset) {
            page ?: return; val a = selAnchor ?: return
            if (page.chapter != selChapter) return
            val o = page.offsetAt(p, nearest = true) ?: return
            val w = page.wordAt(o) ?: (o..o)
            selection = minOf(a.first, w.first)..maxOf(a.last, w.last)
        }
        // highlighted on release, in the last colour used (docs/EUBOOKS.md §4); the bar then offers the others
        fun pressEnd(chapter: Int) {
            val sel = selection ?: return
            selAnchor = null
            val text = ob.book.chapters[chapter].text
            val s = sel.first.coerceIn(0, text.length); val e = (sel.last + 1).coerceIn(s, text.length)
            if (e - s < 1 || text.substring(s, e).isBlank()) { selection = null; return }
            val a = Annotation(uid = UUID.randomUUID().toString(), book = ob.id, kind = Kind.HIGHLIGHT,
                anchor = Anchor.of(chapter, text, s, e), placement = Placement.PLACED, quote = text.substring(s, e),
                colour = store.lastMark.key, source = "eubooks")
            store.write(a)
            notes = notes + a
            selection = null; active = a
        }

        Box(Modifier.fillMaxSize().focusRequester(focus).focusable().onPreviewKeyEvent { e ->
            if (e.type != KeyEventType.KeyDown || scroll || sheet != null || noteFor != null) return@onPreviewKeyEvent false
            when (e.key) {
                Key.DirectionRight, Key.PageDown, Key.Spacebar -> { turn.launchTurn(scope, Dir.NEXT, store.turn); true }
                Key.DirectionLeft, Key.PageUp -> { turn.launchTurn(scope, Dir.PREV, store.turn); true }
                else -> false
            }
        }) {
            if (pos == null) Box(Modifier.fillMaxSize(), Alignment.Center) { CircularProgressIndicator() }
            else if (scroll) {
                ScrollReading(ob, pos!!, ::marksIn, look, selection, selChapter, colors.primary.copy(alpha = 0.3f),
                    ensure = { ensure(it) },
                    onTap = { page, p, w -> tapOn(page, p, w, false) },
                    onPress = { page, p -> pressStart(page, p) }, onMove = { page, p -> pressMove(page, p) },
                    onEnd = { page -> pressEnd(page.chapter) },
                    onPlace = { c, pg -> if (pos != Pos(c, pg)) pos = Pos(c, pg) })
            } else {
                val cur = pageAt(0)
                PageTurner(
                    state = turn, style = store.turn,
                    canNext = pageAt(1) != null, canPrev = pageAt(-1) != null, look = look,
                    drawPage = { rel ->
                        val pg = pageAt(rel)
                        drawPage(pg, look, pg?.let { marksIn(it.chapter) } ?: emptyList(), if (rel == 0 && pg?.chapter == selChapter) selection else null,
                            colors.primary.copy(alpha = 0.3f), foot(pg))
                    },
                    onTurned = { step(it) },
                    onTap = { p -> tapOn(cur, p, wPx.toFloat(), true) },
                    onPress = { p -> pressStart(cur, p) }, onPressMove = { p -> pressMove(cur, p) },
                    onPressEnd = { cur?.let { pressEnd(it.chapter) } },
                    modifier = Modifier.fillMaxSize().pointerInput(Unit) {
                        // the mouse wheel turns pages, one per notch-burst
                        awaitPointerEventScope {
                            var last = 0L
                            while (true) {
                                val e = awaitPointerEvent()
                                if (e.type != PointerEventType.Scroll) continue
                                val dy = e.changes.firstOrNull()?.scrollDelta?.y ?: 0f
                                val now = e.changes.firstOrNull()?.uptimeMillis ?: 0L
                                if (dy != 0f && now - last > 180) {
                                    last = now
                                    turn.launchTurn(scope, if (dy > 0) Dir.NEXT else Dir.PREV, store.turn)
                                }
                                e.changes.forEach { it.consume() }
                            }
                        }
                    },
                )
            }

            // another device's place, shown plainly; the person chooses (docs/EUBOOKS.md §5½)
            other?.let { o ->
                Surface(Modifier.align(Alignment.TopCenter).padding(12.dp), shape = MaterialTheme.shapes.medium, tonalElevation = 3.dp) {
                    Row(Modifier.padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("${o.deviceName.ifBlank { "Another device" }}: ${o.percent}%", color = colors.onSurface)
                        Spacer(Modifier.width(12.dp))
                        TextButton(onClick = { other = null; jump(o.chapter.coerceIn(0, ob.book.chapters.size - 1), o.offset) }) { Text("Go there") }
                        TextButton(onClick = { other = null }) { Text("Stay") }
                    }
                }
            }

            if (chrome) ReaderBars(ob, pos, store, onClose = onClose, onSheet = { sheet = it; chrome = false },
                onPercent = { pct ->
                    var acc = 0L; val target = ob.total.toLong() * pct / 100
                    var ch = 0
                    while (ch < ob.lengths.size - 1 && acc + ob.lengths[ch] < target) { acc += ob.lengths[ch]; ch++ }
                    jump(ch, (target - acc).toInt())
                })

            active?.let { a ->
                HighlightBar(a, Modifier.align(Alignment.BottomCenter),
                    onColour = { m -> val n = a.copy(colour = m.key); store.write(n); store.chooseMark(m); active = n },
                    onNote = { noteFor = a },
                    onCopy = { host.copy(a.anchor?.exact ?: a.quote) },
                    onRemove = { store.write(a.copy(deleted = true)); notes = notes.filter { it.uid != a.uid }; active = null })
            }
        }

        noteFor?.let { a ->
            var text by remember(a.uid) { mutableStateOf(a.note) }
            AlertDialog(onDismissRequest = { noteFor = null },
                title = { Text("Note") },
                text = { OutlinedTextField(text, { text = it }, Modifier.fillMaxWidth(), minLines = 3) },
                confirmButton = { FilledTonalButton(onClick = {
                    val n = a.copy(note = text.trim()); store.write(n); active = n; noteFor = null
                }) { Text("Keep") } },
                dismissButton = { TextButton(onClick = { noteFor = null }) { Text("Cancel") } })
        }

        when (sheet) {
            "contents" -> ListSheet("Contents", onClose = { sheet = null }) {
                items(ob.book.toc) { t ->
                    Text(t.title, Modifier.fillMaxWidth().clickable { jump(t.chapter, t.offset) }
                        .padding(start = (16 + 18 * t.depth).dp, end = 16.dp, top = 12.dp, bottom = 12.dp),
                        color = colors.onSurface, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                if (ob.book.toc.isEmpty()) item { Text("This book has no list of contents.", Modifier.padding(16.dp), color = colors.onSurfaceVariant) }
            }
            "notes" -> ListSheet("Highlights and notes", onClose = { sheet = null }) {
                val list = notes.sortedWith(compareBy({ it.anchor?.chapter ?: Int.MAX_VALUE }, { it.anchor?.start ?: 0 }))
                if (list.isEmpty()) item { Text("Press and drag over words to highlight them.", Modifier.padding(16.dp), color = colors.onSurfaceVariant) }
                items(list, key = { it.uid }) { a ->
                    Row(Modifier.fillMaxWidth().clickable(enabled = a.anchor != null) { a.anchor?.let { jump(it.chapter, it.start) } }
                        .padding(horizontal = 16.dp, vertical = 10.dp)) {
                        Box(Modifier.padding(top = 6.dp).size(10.dp).background(Color(Mark.of(a.colour).argb), CircleShape))
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(a.anchor?.exact?.ifBlank { null } ?: a.quote, color = colors.onSurface, maxLines = 4, overflow = TextOverflow.Ellipsis)
                            if (a.note.isNotBlank()) Text(a.note, color = colors.primary, style = MaterialTheme.typography.bodyMedium)
                            when {
                                a.placement == Placement.UNPLACED -> Text("Not found in this copy of the book", color = colors.error, style = MaterialTheme.typography.labelSmall)
                                a.placement == Placement.CHECK -> Text("Placed, to check", color = colors.onSurfaceVariant, style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                }
            }
            "look" -> ListSheet("Reading", onClose = { sheet = null }) {
                item {
                    Column(Modifier.padding(16.dp)) {
                        Text("Text size", color = colors.onSurface)
                        Slider(store.textSize, { store.chooseTextSize(it) }, valueRange = 12f..40f)
                        Spacer(Modifier.height(8.dp))
                        Text("Page turn", color = colors.onSurface)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            for (t in TurnStyle.entries) {
                                if (t == store.turn) FilledTonalButton(onClick = {}) { Text(t.label) }
                                else TextButton(onClick = { turn.finishNow(); store.chooseTurn(t) }) { Text(t.label) }
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                        com.eumeter.look.EuThemeRow(device = host.device)
                    }
                }
            }
        }
    }
}

private fun Color.luminance(): Float = 0.299f * red + 0.587f * green + 0.114f * blue

/** The colours first (change it right there), then note, copy, remove. */
@Composable
private fun HighlightBar(a: Annotation, modifier: Modifier, onColour: (Mark) -> Unit, onNote: () -> Unit, onCopy: () -> Unit, onRemove: () -> Unit) {
    Surface(modifier.padding(16.dp), shape = MaterialTheme.shapes.large, tonalElevation = 6.dp, shadowElevation = 6.dp) {
        Row(Modifier.padding(horizontal = 10.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            for (m in Mark.entries) {
                val chosen = Mark.of(a.colour) == m
                Box(Modifier.padding(4.dp).size(if (chosen) 30.dp else 26.dp).background(Color(m.argb), CircleShape).clickable { onColour(m) })
            }
            Spacer(Modifier.width(6.dp))
            TextButton(onClick = onNote) { Text(if (a.note.isBlank()) "Note" else "Edit note") }
            TextButton(onClick = onCopy) { Text("Copy") }
            TextButton(onClick = onRemove) { Text("Remove") }
        }
    }
}

@Composable
private fun ReaderBars(ob: OpenBook, pos: Pos?, store: Store, onClose: () -> Unit, onSheet: (String) -> Unit, onPercent: (Int) -> Unit) {
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxSize()) {
        Surface(color = colors.surface, tonalElevation = 2.dp) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                EuIconAction(EuIcons.Back, "Library", onClick = onClose)
                Text(ob.book.title, Modifier.weight(1f).padding(horizontal = 8.dp), color = colors.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                TextButton(onClick = { onSheet("contents") }) { Text("Contents") }
                TextButton(onClick = { onSheet("notes") }) { Text("Highlights") }
                TextButton(onClick = { onSheet("look") }) { Text("Aa") }
            }
        }
        Spacer(Modifier.weight(1f))
        Surface(color = colors.surface, tonalElevation = 2.dp) {
            val page = pos?.let { ob.pages[it.chapter]?.pages?.getOrNull(it.page) }
            var pct by remember(page) { mutableStateOf(page?.let { ob.percent(it) }?.toFloat() ?: 0f) }
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Slider(pct, { pct = it }, Modifier.weight(1f), valueRange = 0f..100f, onValueChangeFinished = { onPercent(pct.toInt()) })
                Spacer(Modifier.width(12.dp))
                Text("${pct.toInt()}%", color = colors.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun ListSheet(title: String, onClose: () -> Unit, content: androidx.compose.foundation.lazy.LazyListScope.() -> Unit) {
    LocalHost.current.Back(true, onClose)
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column {
            Row(Modifier.fillMaxWidth().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
                EuIconAction(EuIcons.Back, "Back", onClick = onClose)
                Text(title, style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onBackground)
            }
            HorizontalDivider()
            LazyColumn(Modifier.fillMaxSize(), content = content)
        }
    }
}

/**
 * CONTINUOUS READING: the same laid-out lines, one long column (pages laid out
 * with no margins at top or foot, so the text runs on). Highlights, links and
 * selecting work as on pages.
 */
@Composable
private fun ScrollReading(
    ob: OpenBook, at: Pos, marksIn: (Int) -> List<Marked>, look: PageLook, selection: IntRange?, selChapter: Int, selColor: Color,
    ensure: suspend (Int) -> ChapterPages?,
    onTap: (Page, Offset, Float) -> Unit, onPress: (Page, Offset) -> Unit, onMove: (Page, Offset) -> Unit, onEnd: (Page) -> Unit,
    onPlace: (Int, Int) -> Unit,
) {
    // every chapter is laid out as it comes into reach
    LaunchedEffect(Unit) { for (c in ob.book.chapters.indices) ensure(c) }
    val all = ob.book.chapters.indices.flatMap { c -> ob.pages[c]?.pages.orEmpty() }
    val first = remember { all.indexOfFirst { it.chapter == at.chapter && it.index == at.page }.coerceAtLeast(0) }
    val list = rememberLazyListState(first)
    LaunchedEffect(list.firstVisibleItemIndex, all.size) { all.getOrNull(list.firstVisibleItemIndex)?.let { onPlace(it.chapter, it.index) } }
    LazyColumn(Modifier.fillMaxSize(), state = list) {
        items(all, key = { "${it.chapter}:${it.index}" }) { page ->
            // the page is as tall as its words: the next one's carry straight on
            val h = page.pieces.maxOfOrNull { p -> when (p) { is TextPiece -> p.y + p.height; is PicturePiece -> p.y + p.h; is RulePiece -> p.y + 4 } } ?: 1f
            val hDp = with(LocalDensity.current) { h.toDp() }
            Canvas(Modifier.fillMaxWidth().height(hDp).pointerInput(page) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val long = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                        var r: Boolean? = null
                        while (r == null) {
                            val c = awaitPointerEvent().changes.firstOrNull { it.id == down.id }
                            r = when { c == null || !c.pressed -> true; (c.position - down.position).getDistance() > viewConfiguration.touchSlop -> false; else -> null }
                        }
                        r
                    }
                    when (long) {
                        true -> onTap(page, down.position, size.width.toFloat())
                        null -> {
                            onPress(page, down.position)
                            while (true) {
                                val c = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                                if (!c.pressed) break
                                onMove(page, c.position); c.consume()
                            }
                            onEnd(page)
                        }
                        false -> {}   // a scroll: the list's
                    }
                }
            }) { drawPage(page, look, marksIn(page.chapter), if (page.chapter == selChapter) selection else null, selColor, null) }
        }
    }
}
