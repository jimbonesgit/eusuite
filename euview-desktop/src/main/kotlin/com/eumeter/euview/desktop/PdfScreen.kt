package com.eumeter.euview.desktop

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.HorizontalScrollbar
import androidx.compose.foundation.Image
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.VerticalScrollbar
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.rememberScrollbarAdapter
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isCtrlPressed
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.eumeter.look.EuLabel
import com.eumeter.look.EuShapes
import com.eumeter.ui.files.FileCommands
import com.eumeter.ui.files.FileSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.pow

/**
 * THE OPEN PDF'S CONTROLS — held by the window, so its keys (Main.kt) and
 * the bar's worded buttons do the very same thing: where the pages are
 * scrolled to, how large they are shown, what is being looked for. The
 * screen below only draws it.
 */
@Stable
class PdfCtl(private val win: Win, val source: FileSource) {
    var doc by mutableStateOf<PopplerDoc?>(null)
        private set
    val ready: Boolean get() = doc != null
    var list by mutableStateOf(LazyListState())
        private set
    val sideways = ScrollState(0)

    val count: Int get() = doc?.pageCount ?: 0

    fun opened(d: PopplerDoc, startPage: Int) {
        // (after a save the same PDF is opened again: at the very spot it was at)
        val (at, into) = back ?: (startPage to 0); back = null
        list = LazyListState(at.coerceIn(0, (d.pageCount - 1).coerceAtLeast(0)), into); doc = d
    }
    private var back: Pair<Int, Int>? = null

    /** Where the first page begins, in the window (told as it is laid out; the tests' mouse asks). */
    internal var pageTop = 0f

    /** Writing on it (PdfAnnotate.kt). [reread] is the screen's: the file is opened again, as it now is. */
    var reread: () -> Unit = {}
    val annotations = PdfAnnotations(win, source, { doc }, { page }) { back = list.firstVisibleItemIndex to list.firstVisibleItemScrollOffset; reread() }

    fun closed(d: PopplerDoc) { if (doc === d) { scan?.cancel(); reveal?.cancel(); doc = null } }

    /** The page being read: the one lying across the upper third of the window (0-based). */
    val page: Int get() = pageNow.value
    private val pageNow = derivedStateOf {
        val info = list.layoutInfo
        val line = (info.viewportEndOffset - info.viewportStartOffset) / 3
        (info.visibleItemsInfo.lastOrNull { it.offset <= line }?.index ?: list.firstVisibleItemIndex).coerceIn(0, (count - 1).coerceAtLeast(0))
    }

    // ── what the layout knows (told every frame it changes): pixels per point, the room, the row's width ──
    private var scale = 1f; private var density = 1f; private var viewW = 0f; private var viewH = 0f; private var rowW = 0f
    /** "125%": the size shown, whichever way it was chosen. */
    var shownPercent by mutableFloatStateOf(100f)
        private set

    fun measured(scale: Float, density: Float, viewW: Float, viewH: Float, rowW: Float) {
        this.scale = scale; this.density = density; this.viewW = viewW; this.viewH = viewH; this.rowW = rowW
        shownPercent = PdfZoom.percent(scale, density)
    }

    private fun go(run: suspend () -> Unit) { Session.ui.launch { runCatching { run() } } }

    // ── pages ───────────────────────────────────────────────────────────────

    fun toPage(index: Int) { if (ready) go { list.scrollToItem(index.coerceIn(0, count - 1)) } }

    fun next() {
        if (!ready) return
        if (page < count - 1) toPage(page + 1) else win.chips.say("This is the last page.")
    }

    fun previous() {
        if (!ready) return
        if (page > 0) toPage(page - 1)
        else if (list.canScrollBackward) toPage(0)
        else win.chips.say("This is the first page.")
    }

    /**
     * Page Down / Space (and back): reading on by a windowful — which, with
     * one whole page in the window, is exactly the next page; with pages as
     * wide as the window it is the rest of this one (a key that skipped to
     * the next page's top would jump over what hasn't been read).
     */
    fun screen(forward: Boolean) {
        if (!ready) return
        if (mode == PdfZoom.Mode.PAGE) { if (forward) next() else previous(); return }
        if (forward && !list.canScrollForward) { win.chips.say("This is the end of the PDF."); return }
        go { list.scrollBy((if (forward) 1 else -1) * viewH * 0.9f) }
    }

    fun line(down: Boolean) { if (ready) go { list.scrollBy((if (down) 1 else -1) * 48f * density) } }
    fun first() = toPage(0)
    fun last() = toPage(count - 1)
    fun drag(dx: Float, dy: Float) { list.dispatchRawDelta(-dy); sideways.dispatchRawDelta(-dx) }

    // ── size ────────────────────────────────────────────────────────────────

    var mode by mutableStateOf(PdfZoom.Mode.WIDTH)
        private set
    var percent by mutableFloatStateOf(100f)
        private set

    fun fitWidth() { mode = PdfZoom.Mode.WIDTH }
    fun fitPage() { mode = PdfZoom.Mode.PAGE }
    fun actual() = toPercent(100f)
    fun zoomIn() = toPercent(PdfZoom.step(shownPercent, up = true))
    fun zoomOut() = toPercent(PdfZoom.step(shownPercent, up = false))
    /** The wheel with Ctrl held: smoothly, from the size shown. */
    fun zoomBy(factor: Float) = toPercent(shownPercent * factor)
    private fun toPercent(p: Float) { percent = p.coerceIn(PdfZoom.MIN, PdfZoom.MAX); mode = PdfZoom.Mode.CUSTOM }

    // ── find ────────────────────────────────────────────────────────────────

    var findOpen by mutableStateOf(false)
        private set
    /** Counts up each time Find is asked for: the field takes the caret again (Ctrl+F with the bar already open). */
    var findAsked by mutableIntStateOf(0)
        private set
    var query by mutableStateOf("")
        private set
    var hits by mutableStateOf(PdfFind.Hits())
        private set
    /** Which match is the current one (over the whole document), -1 = none yet. */
    var current by mutableIntStateOf(-1)
        private set
    /** How many pages' words have been read for this search. */
    var scanned by mutableIntStateOf(0)
        private set
    private var anyWords by mutableStateOf(false)
    /** Why the words couldn't be read, when they couldn't: said in the find bar, in place of "Not found". */
    var findError by mutableStateOf<String?>(null)
        private set
    private var scan: Job? = null
    private var reveal: Job? = null

    val findLabel: String get() = findError ?: PdfFind.label(query, hits, current, scanned, count, anyWords)

    fun openFind() { if (ready) { findOpen = true; findAsked++ } }
    fun closeFind() { findOpen = false; find("") }

    /**
     * Looks for [text] through the whole document, a stretch of pages at a
     * time (one pdftotext run each, kept once read): the count grows as it
     * goes, and the first match on or after the page being read is shown as
     * soon as it is found — find never waits for the last page.
     */
    fun find(text: String) {
        query = text
        scan?.cancel(); reveal?.cancel()
        hits = PdfFind.Hits(); current = -1; scanned = 0; findError = null; anyWords = false
        val d = doc ?: return
        val pattern = PdfFind.pattern(text) ?: return
        val from = page
        val n = d.pageCount
        scan = Session.ui.launch {
            delay(250)                                                    // (not a search per letter typed)
            try {
                var first = 0
                while (first < n) {
                    val last = minOf(first + FIND_STRETCH - 1, n - 1)
                    val texts = d.texts(first, last)
                    if (texts.any { it.isNotBlank() }) anyWords = true
                    hits = hits.plus(texts.mapIndexed { i, t -> (first + i) to PdfFind.count(t, pattern) })
                    scanned = last + 1
                    if (current < 0) hits.firstFrom(from).takeIf { it >= 0 }?.let { show(it) }
                    first = last + 1
                }
                // nothing from here on: round to the document's first
                if (current < 0 && hits.total > 0) show(0)
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { scanned = n; findError = "This PDF's words couldn't be read: ${sentence(e)}." }
        }
    }

    fun step(forward: Boolean) { hits.step(current, forward).takeIf { it >= 0 }?.let { show(it) } }

    /** Makes match [n] the current one and brings it into view: its page at once, then the very line (and, zoomed in, the column) once its box is known. */
    private fun show(n: Int) {
        current = n
        val place = hits.at(n) ?: return
        val d = doc ?: return
        val q = query
        reveal?.cancel()
        reveal = Session.ui.launch {
            runCatching { list.scrollToItem(place.page) }
            // (a page whose boxes can't be read is still shown, and the bar still says which page: nothing more to say)
            val box = (try { PdfFind.boxes(d.words(place.page), q).getOrNull(place.nth)?.firstOrNull() } catch (e: CancellationException) { throw e } catch (e: Exception) { null }) ?: return@launch
            runCatching {
                list.scrollToItem(place.page, (box.y0 * scale - viewH / 3f).toInt().coerceAtLeast(0))
                if (rowW > viewW) sideways.scrollTo(((rowW - d.info.size(place.page).w * scale) / 2f + box.x0 * scale - viewW / 2f).toInt())
            }
        }
    }

    // ── words, and what the file is ─────────────────────────────────────────

    var goAsk by mutableStateOf(false)
    /** "Show this page's text…": the page whose words are shown, to select and copy from. */
    var textAsk by mutableStateOf<Int?>(null)
    val modal: Boolean get() = goAsk || textAsk != null

    fun copyPageText() {
        val d = doc ?: return
        val p = page
        Session.ui.launch {
            try {
                val t = d.texts(p, p)[0].trim('\n', '\r', ' ')
                if (t.isBlank()) win.chips.say("Page ${p + 1} has no words that can be copied: it may be a scan.")
                else { win.copyText(t); win.chips.say("Copied the words of page ${p + 1} (${"%,d".format(t.length)} characters).") }
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { win.chips.say("Couldn't read the words of page ${p + 1}: ${sentence(e)}.") }
        }
    }

    fun showInfo() {
        val d = doc ?: return
        win.info = source.name to d.infoLines(source.name, (source as? PathSource)?.file?.absoluteFile?.parent)
    }

    companion object {
        /** Pages read per pdftotext run while finding. */
        const val FIND_STRETCH = 40

        /** A failure as the middle of a sentence ("…: <this>."). */
        fun sentence(e: Throwable): String = (e.message?.takeIf { it.isNotBlank() } ?: e.javaClass.simpleName).trimEnd('.')
    }
}

/**
 * A PDF, ON THE DESKTOP: its pages one under another, drawn by the system's
 * poppler tools (Poppler.kt) at the size the window and the zoom ask for —
 * each page off the UI thread, a spinner on it meanwhile, and stopped if it
 * scrolls away first. Under the pages one line of worded buttons, each with
 * its key in a tooltip: previous / next page, Go to page…, the sizes, Find,
 * Copy page text, and Annotate, which opens the writing tools' own row
 * (PdfAnnotate.kt).
 *
 * What can go wrong is said where the pages would be, with the ways on: the
 * tools missing (which package), a password wanted (asked for), a damaged
 * file (the tool's own reason), a page too slow (Try again).
 */
@Composable
fun DeskPdf(win: Win, source: FileSource, modifier: Modifier = Modifier) {
    val ctl = remember(source) { PdfCtl(win, source) }
    // the password typed, in memory only while this file is open
    var password by remember(source) { mutableStateOf<String?>(null) }
    var attempt by remember(source) { mutableIntStateOf(0) }
    val opened by produceState<Result<PopplerDoc>?>(null, source, password, attempt) {
        value = null
        // (not cancellable half way: a working copy made must end up either open or deleted)
        val r = withContext(Dispatchers.IO + NonCancellable) {
            runCatching { PopplerDoc.open(source, password, Session.pdfTmp) }
                .map { it to (Session.resume.load(source, "pdf-page")?.toInt() ?: 0) }
        }
        r.onSuccess { (d, at) -> ctl.opened(d, at) }
        value = r.map { it.first }
        awaitDispose { r.getOrNull()?.first?.let { d -> ctl.closed(d); d.close() } }
    }
    // the window's keys reach whichever PDF is on top (one opened from inside an archive lies over its archive)
    DisposableEffect(ctl) {
        val under = win.pdf
        win.pdf = ctl
        onDispose { if (win.pdf === ctl) win.pdf = under }
    }
    if (ctl.ready) DisposableEffect(ctl) {
        val off = win.commands.on(FileCommands.FIND) { ctl.openFind() }
        onDispose { off() }
    }
    ctl.reread = { attempt++ }
    AnnotationsKept(win, ctl.annotations, ctl.doc)
    win.backs.Handler(ctl.findOpen) { ctl.closeFind() }

    Column(modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        val r = opened
        val doc = r?.getOrNull()
        when {
            r == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            doc == null -> PdfTrouble(win, source, r.exceptionOrNull(), onPassword = { password = it }, onRetry = { PopplerRun.forget(); attempt++ })
            else -> PdfReader(win, ctl, doc)
        }
    }
}

/** Why the PDF isn't shown, in a sentence that can be selected, and what can be done about it. */
@Composable
private fun PdfTrouble(win: Win, source: FileSource, problem: Throwable?, onPassword: (String) -> Unit, onRetry: () -> Unit) {
    val own = source as? PathSource
    Column(Modifier.fillMaxSize().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        val sentence = when (problem) {
            is PdfProblem.Missing -> "PDF pages are drawn with the system's poppler tools, which aren't installed here ('${problem.tool}' wasn't found).\n\n" +
                "Install the package ${PopplerCmd.PACKAGE} (on Ubuntu or Debian: sudo apt install ${PopplerCmd.PACKAGE}), then Try again. Nothing else is needed."
            is PdfProblem.Locked -> problem.message!!
            is PdfProblem.TimedOut -> "Opening ${source.name} took longer than ${problem.seconds} seconds and was stopped. It may be very large, or on a slow disk."
            is PdfProblem.Damaged -> "This PDF can't be opened: ${problem.reason}. It may be damaged, cut short, or not a PDF at all."
            else -> "This PDF can't be opened: ${problem?.let { PdfCtl.sentence(it) } ?: "no reason was given"}."
        }
        SelectionContainer { Text(sentence, style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center, modifier = Modifier.widthIn(max = 560.dp)) }
        if (problem is PdfProblem.Locked) {
            var typed by remember(problem) { mutableStateOf("") }
            var seen by remember { mutableStateOf(false) }
            val focus = remember { FocusRequester() }
            LaunchedEffect(problem) { runCatching { focus.requestFocus() } }
            Row(Modifier.padding(top = 16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                com.eumeter.look.EuOutlinedTextField(
                    value = typed, onValueChange = { typed = it.replace("\n", "") }, singleLine = true,
                    label = { Text("Password") },
                    visualTransformation = if (seen) VisualTransformation.None else PasswordVisualTransformation(),
                    modifier = Modifier.widthIn(max = 320.dp).focusRequester(focus).onPreviewKeyEvent { e ->
                        if (e.type == KeyEventType.KeyDown && (e.key == Key.Enter || e.key == Key.NumPadEnter)) { if (typed.isNotEmpty()) onPassword(typed); true } else false
                    },
                )
                TextButton(onClick = { seen = !seen }) { EuLabel(if (seen) "Hide" else "Show") }
                FilledTonalButton(onClick = { onPassword(typed) }, enabled = typed.isNotEmpty()) { EuLabel("Unlock") }
            }
            // (said, since the question is fair: the password goes nowhere but to the tool that opens the file)
            Text("The password is kept only while this PDF is open; it is never written down.", style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 8.dp))
        }
        Row(Modifier.padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (problem !is PdfProblem.Locked) FilledTonalButton(onClick = onRetry) { EuLabel("Try again") }
            if (own != null) {
                if (problem is PdfProblem.Locked) TextButton(onClick = { win.askOpenWith(own) }) { EuLabel("Open with…") }
                else FilledTonalButton(onClick = { win.askOpenWith(own) }) { EuLabel("Open with…") }
                TextButton(onClick = { win.showInFolder(own) }) { EuLabel("Show in folder") }
            }
        }
        if (own == null) Text("It lies inside another file: its ⋮ › Save a copy… puts it in a folder, to open with another app from there.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 12.dp).widthIn(max = 560.dp))
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun ColumnScope.PdfReader(win: Win, ctl: PdfCtl, doc: PopplerDoc) {
    val cache = remember(doc) { PdfPageCache<ImageBitmap>(CACHE_BYTES) { it.width.toLong() * it.height * 4 } }
    // THE PAGE REACHED is kept a beat after the scrolling stops, for the next time this file opens (the first page is no place to keep)
    LaunchedEffect(doc) {
        snapshotFlow { ctl.page }.collectLatest { p ->
            delay(600)
            withContext(Dispatchers.IO) { Session.resume.save(ctl.source, "pdf-page", if (p > 0) p.toLong() else null) }
        }
    }
    if (ctl.findOpen) { PdfFindBar(ctl); HorizontalDivider() }
    BoxWithConstraints(Modifier.fillMaxWidth().weight(1f).clipToBounds().background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))) {
        val d = LocalDensity.current
        val vw = constraints.maxWidth.toFloat()
        val vh = constraints.maxHeight.toFloat()
        val margin = with(d) { PAGE_GAP.toPx() }
        // pixels per point, now; pages are laid out by it at once (stretched from the picture there is) …
        val s = PdfZoom.scale(ctl.mode, ctl.percent, vw, vh, doc.info.widest, doc.info.tallest, d.density, margin)
        val rowW = maxOf(vw, doc.info.widest * s + 2 * margin)
        SideEffect { ctl.measured(s, d.density, vw, vh, rowW) }
        // … and drawn sharp at it once it has rested a moment (not a new picture for every notch of the wheel)
        var rested by remember { mutableFloatStateOf(s) }
        LaunchedEffect(s) { delay(180); rested = s }
        // a change of size keeps the place: the same page, as far into it
        var was by remember { mutableFloatStateOf(s) }
        LaunchedEffect(s) {
            if (was != s) {
                val k = s / was; was = s
                runCatching { ctl.list.scrollToItem(ctl.list.firstVisibleItemIndex, (ctl.list.firstVisibleItemScrollOffset * k).toInt()) }
            }
        }
        Box(
            Modifier.fillMaxSize()
                // Ctrl and the wheel: the size (seen before the list would scroll by it)
                .onPointerEvent(PointerEventType.Scroll, PointerEventPass.Initial) { e ->
                    if (e.keyboardModifiers.isCtrlPressed) {
                        val dy = e.changes.firstOrNull()?.scrollDelta?.y ?: 0f
                        if (dy != 0f) ctl.zoomBy(WHEEL_ZOOM.pow(-dy))
                        e.changes.forEach { it.consume() }
                    }
                }
                .horizontalScroll(ctl.sideways),
        ) {
            LazyColumn(
                state = ctl.list,
                horizontalAlignment = Alignment.CenterHorizontally,
                contentPadding = PaddingValues(vertical = PAGE_GAP),
                verticalArrangement = Arrangement.spacedBy(PAGE_GAP),
                modifier = Modifier.width(with(d) { rowW.toDp() }).fillMaxHeight()
                    // a drag moves the pages, both ways (the wheel and the scroll bars do too)
                    .pointerInput(ctl) { detectDragGestures { change, drag -> change.consume(); ctl.drag(drag.x, drag.y) } },
            ) {
                items(doc.pageCount, key = { it }) { i ->
                    val size = doc.info.size(i)
                    PdfPage(doc, ctl, cache, i, s, PdfZoom.renderWidth(size.w * rested, size.aspect),
                        Modifier.size(with(d) { (size.w * s).toDp() }, with(d) { (size.h * s).toDp() }))
                }
            }
        }
        VerticalScrollbar(rememberScrollbarAdapter(ctl.list), Modifier.align(Alignment.CenterEnd).fillMaxHeight(), style = com.eumeter.look.desk.euScrollbarStyle())
        if (rowW > vw) HorizontalScrollbar(rememberScrollbarAdapter(ctl.sideways), Modifier.align(Alignment.BottomCenter).fillMaxWidth(), style = com.eumeter.look.desk.euScrollbarStyle())
    }
    // (in full screen the pages are alone, as a picture is: the keys still work, and Esc or F11 brings the bar back)
    if (!win.full) { HorizontalDivider(); if (ctl.annotations.on) AnnotateBar(ctl.annotations); PdfBar(win, ctl) }

    if (ctl.goAsk) GoToPage(ctl.count, ctl.page, onDismiss = { ctl.goAsk = false }) { ctl.goAsk = false; ctl.toPage(it) }
    ctl.textAsk?.let { i -> PageText(win, doc, i, onDismiss = { ctl.textAsk = null }) }
}

/** What a page item shows just now: a picture (perhaps a soft one, while [busy] making the sharp one), or why there is none. */
private class Shot(val bitmap: ImageBitmap?, val busy: Boolean = false, val error: Throwable? = null)

@Composable
private fun PdfPage(doc: PopplerDoc, ctl: PdfCtl, cache: PdfPageCache<ImageBitmap>, i: Int, s: Float, renderW: Int, modifier: Modifier) {
    var attempt by remember { mutableIntStateOf(0) }
    val shot by produceState(Shot(cache.get(i, renderW) ?: cache.any(i), busy = cache.get(i, renderW) == null), doc, i, renderW, attempt) {
        cache.get(i, renderW)?.let { value = Shot(it); return@produceState }
        value = Shot(cache.any(i), busy = true)
        delay(120)                                                        // a fling past a page doesn't draw it
        // (leaving here — scrolled away, another size asked — cancels this, and the tool drawing the page is stopped)
        value = try { doc.page(i, renderW).also { cache.put(i, renderW, it) }.let { Shot(it) } }
            catch (e: CancellationException) { throw e }
            catch (e: Throwable) { Shot(cache.any(i), error = e) }
    }
    // FIND'S MARKS on this page, when it holds the words: every match lit, the current one more
    val query = ctl.query
    val holds = ctl.findOpen && ctl.hits.on(i) > 0
    val marks by produceState(emptyList<List<PdfFind.Word>>(), doc, i, query, holds) {
        value = if (!holds) emptyList() else try { PdfFind.boxes(doc.words(i), query) } catch (e: CancellationException) { throw e } catch (e: Exception) { emptyList() }
    }
    val currentHere = ctl.hits.at(ctl.current)?.takeIf { it.page == i }?.nth
    Box(modifier.onGloballyPositioned { if (i == 0) ctl.pageTop = it.positionInRoot().y }.background(Color.White), contentAlignment = Alignment.Center) {
        shot.bitmap?.let {
            Image(it, contentDescription = "Page ${i + 1}", contentScale = ContentScale.FillBounds, filterQuality = FilterQuality.High, modifier = Modifier.fillMaxSize())
        }
        if (marks.isNotEmpty()) Canvas(Modifier.fillMaxSize()) {
            marks.forEachIndexed { k, words ->
                for (w in words) {
                    val at = Offset(w.x0 * s, w.y0 * s)
                    val box = Size((w.x1 - w.x0) * s, (w.y1 - w.y0) * s)
                    drawRect(MARK, at, box, alpha = if (k == currentHere) 0.45f else 0.22f)
                    if (k == currentHere) drawRect(MARK, at, box, style = Stroke(2f))
                }
            }
        }
        AnnotationsLayer(ctl.annotations, doc, i, s)
        val e = shot.error
        when {
            e != null -> Column(
                Modifier.background(Color.White.copy(alpha = 0.92f), EuShapes.Small).padding(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                SelectionContainer {
                    Text(
                        when (e) {
                            is PdfProblem.TimedOut -> "Page ${i + 1} took longer than ${e.seconds} seconds to draw and was stopped."
                            is PdfProblem.Missing -> e.message!!
                            else -> "Page ${i + 1} couldn't be drawn: ${PdfCtl.sentence(e)}."
                        },
                        color = INK, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center, modifier = Modifier.widthIn(max = 420.dp),
                    )
                }
                FilledTonalButton(onClick = { attempt++ }) { EuLabel("Try again") }
            }
            // nothing to show yet: the page's own spinner (a soft picture, when there is one, stands in instead)
            shot.busy && shot.bitmap == null -> CircularProgressIndicator(Modifier.size(28.dp), strokeWidth = 3.dp)
        }
    }
}

/** The find bar: the field, "3 of 17 · page 5", and Previous / Next / Close in words. Enter is Next, Shift+Enter Previous, Esc closes. */
@Composable
private fun PdfFindBar(ctl: PdfCtl) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(ctl.findAsked) { runCatching { focus.requestFocus() } }
    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f).background(MaterialTheme.colorScheme.surfaceVariant, EuShapes.Small).padding(horizontal = 10.dp, vertical = 8.dp)) {
            if (ctl.query.isEmpty()) Text("Find in this PDF", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            BasicTextField(
                value = ctl.query, onValueChange = { v -> v.replace("\n", "").let { if (it != ctl.query) ctl.find(it) } }, singleLine = true,
                textStyle = MaterialTheme.typography.bodyMedium.copy(color = MaterialTheme.colorScheme.onSurface),
                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                modifier = Modifier.fillMaxWidth().focusRequester(focus).onPreviewKeyEvent { e ->
                    if (e.type == KeyEventType.KeyDown && (e.key == Key.Enter || e.key == Key.NumPadEnter)) { ctl.step(forward = !e.isShiftPressed); true } else false
                },
            )
        }
        SelectionContainer {
            Text(ctl.findLabel, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 8.dp))
        }
        val some = ctl.hits.total > 0
        Tool("Previous", "Previous match (Shift+Enter)", enabled = some) { ctl.step(forward = false) }
        Tool("Next", "Next match (Enter)", enabled = some) { ctl.step(forward = true) }
        Tool("Close", "Close find (Esc)") { ctl.closeFind() }
    }
}

@Composable
private fun PdfBar(win: Win, ctl: PdfCtl) {
    val page = ctl.page
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center,
    ) {
        // (inert at either end: ghosted, never hidden)
        Tool("Previous", "Previous page (Left arrow)", enabled = page > 0) { ctl.previous() }
        Text("Page ${page + 1} of ${ctl.count}", style = MaterialTheme.typography.labelMedium, color = muted, textAlign = TextAlign.Center, modifier = Modifier.padding(horizontal = 8.dp))
        Tool("Next", "Next page (Right arrow). Page Down or Space reads on by a windowful.", enabled = page < ctl.count - 1) { ctl.next() }
        Tool("Go to page…", "Type the page to go to (Ctrl+G)", enabled = ctl.count > 1) { ctl.goAsk = true }
        Box(Modifier.padding(horizontal = 8.dp))
        Tool("Fit width", "Pages as wide as the window (Ctrl+0)", enabled = ctl.mode != PdfZoom.Mode.WIDTH) { ctl.fitWidth() }
        Tool("Whole page", "One whole page in the window (Ctrl+2)", enabled = ctl.mode != PdfZoom.Mode.PAGE) { ctl.fitPage() }
        Tool("100%", "The page's real size (Ctrl+1)", enabled = Math.round(ctl.shownPercent) != 100) { ctl.actual() }
        Tool("Smaller", "Zoom out (Ctrl+−, or Ctrl and the wheel)", enabled = ctl.shownPercent > PdfZoom.MIN + 0.5f) { ctl.zoomOut() }
        Text("${Math.round(ctl.shownPercent)}%", style = MaterialTheme.typography.labelMedium, color = muted, textAlign = TextAlign.Center, modifier = Modifier.widthIn(min = 52.dp))
        Tool("Larger", "Zoom in (Ctrl++, or Ctrl and the wheel)", enabled = ctl.shownPercent < PdfZoom.MAX - 0.5f) { ctl.zoomIn() }
        Box(Modifier.padding(horizontal = 8.dp))
        val writing = ctl.annotations
        Tool(if (writing.on) "Stop annotating" else "Annotate", if (writing.on) "Put the tools away; what isn't saved stays (Esc)" else "Highlight, write, draw and put pictures on the pages, saved in the PDF itself", enabled = !writing.saving) { writing.toggle() }
        Tool("Find", "Find words in this PDF (Ctrl+F)") { ctl.openFind() }
        Tool("Copy page text", "Copy the words of page ${page + 1} (Ctrl+Shift+C). To pick out some of them: ⋮ › Show this page's text…") { ctl.copyPageText() }
        // eubrowser's reader, offered only where eubrowser is on this computer (BrowserReader): never forced, never shown without it
        val own = win.source
        val reader = remember(own) { own?.let { BrowserReader.offeredFor(it, win.eubrowser()) } }
        if (own != null && reader != null) {
            Box(Modifier.padding(horizontal = 8.dp))
            Tool("Open in eubrowser's reader", "This PDF in eubrowser's reader too, which also fills in forms and signs. It stays open here.") {
                win.openInBrowserReader(own, unsavedHere = !writing.changes.isEmpty)
            }
        }
    }
}

@Composable
internal fun GoToPage(count: Int, current: Int, onDismiss: () -> Unit, go: (Int) -> Unit) {
    var text by remember { mutableStateOf("") }
    val n = text.trim().toIntOrNull()
    val ok = n != null && n in 1..count
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    com.eumeter.look.EuFieldBox(
        onDismissRequest = onDismiss,
        title = "Go to page",
        content = { _ ->
            Column {
                com.eumeter.look.EuOutlinedTextField(
                    value = text, onValueChange = { text = it.filter(Char::isDigit).take(7) }, singleLine = true,
                    label = { Text("1 to $count") },
                    // (a number that isn't a page is said at once, not on Go)
                    isError = text.isNotEmpty() && !ok,
                    supportingText = { Text(if (text.isNotEmpty() && !ok) "This PDF has ${"%,d".format(count)} pages." else "You are on page ${current + 1}.") },
                    modifier = Modifier.focusRequester(focus).onPreviewKeyEvent { e ->
                        if (e.type == KeyEventType.KeyDown && (e.key == Key.Enter || e.key == Key.NumPadEnter)) { if (ok) go(n!! - 1); true } else false
                    },
                )
            }
        },
        confirmButton = { TextButton(onClick = { if (ok) go(n!! - 1) }, enabled = ok) { EuLabel("Go") } },
        dismissButton = { TextButton(onClick = onDismiss) { EuLabel("Cancel") } },
    )
}

/** A page's words, to select and copy from (the pages themselves are pictures: this is where part of a page is picked out). */
@Composable
private fun PageText(win: Win, doc: PopplerDoc, i: Int, onDismiss: () -> Unit) {
    val text by produceState<Result<String>?>(null, doc, i) {
        value = try { Result.success(doc.texts(i, i)[0].trim('\n', '\r')) } catch (e: CancellationException) { throw e } catch (e: Exception) { Result.failure(e) }
    }
    val words = text?.getOrNull()?.takeIf { it.isNotBlank() }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Text of page ${i + 1}") },
        text = {
            Box(Modifier.widthIn(min = 420.dp).heightIn(max = 480.dp).verticalScroll(rememberScrollState())) {
                val t = text
                val muted = MaterialTheme.colorScheme.onSurfaceVariant
                when {
                    t == null -> Text("Reading…", color = muted)
                    t.isFailure -> SelectionContainer { Text("Couldn't read this page's words: ${PdfCtl.sentence(t.exceptionOrNull()!!)}.", color = muted) }
                    words == null -> Text("No words on this page that can be copied: it may be a scan.", color = muted)
                    else -> SelectionContainer { Text(words, style = MaterialTheme.typography.bodyMedium) }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { EuLabel("Close") } },
        dismissButton = if (words != null) ({
            TextButton(onClick = { win.copyText(words); win.chips.say("Copied the words of page ${i + 1} (${"%,d".format(words.length)} characters).") }) { EuLabel("Copy all") }
        }) else null,
    )
}

/** The room between pages, and around them. */
private val PAGE_GAP = 12.dp
/** The pictures of pages held at once, in bytes (4 a pixel): a few screen-sized pages, or two at the largest zoom. */
private const val CACHE_BYTES = 96L * 1024 * 1024
/** One notch of the wheel with Ctrl held. */
private const val WHEEL_ZOOM = 1.1f
/** Find's mark: the family's amber. */
private val MARK = Color(0xFFD4860A)
/** Words written on a page (always white paper, whatever the theme). */
private val INK = Color(0xFF2A241F)
