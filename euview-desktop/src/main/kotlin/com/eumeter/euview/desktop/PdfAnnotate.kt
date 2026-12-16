package com.eumeter.euview.desktop

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.eumeter.ui.files.FileCommands
import com.eumeter.ui.files.FileSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.awt.geom.PathIterator
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * ANNOTATING A PDF (the phone's Annotate, Jim 2026-11-21, on the desktop
 * 2026-12-16): Highlight, Text, Draw and Picture, put on the pages with the
 * mouse and written INTO the PDF ([PdfMarkWriter]) on Save, or into a copy.
 * Remove takes off what was just put on, and annotations the file already
 * held. Undo and Redo go back over everything since the last save. Unsaved
 * work is parked as it is made and put back the next time the file opens.
 */
@Stable
class PdfAnnotations(private val win: Win, val source: FileSource, private val doc: () -> PopplerDoc?, private val page: () -> Int, private val reopen: () -> Unit) {
    enum class Tool(val label: String, val hint: String) {
        HIGHLIGHT("Highlight", "Drag over words; on a scan or a figure, drag a rectangle"),
        TEXT("Text", "Click where it goes and type. Click words you wrote to change them, drag them to move them"),
        DRAW("Draw", "Draw with the mouse or a pen"),
        PICTURE("Picture", "Put a picture on the page. Drag it to move it, its lower right corner to size it"),
        REMOVE("Remove", "Click an annotation to take it off, also one the file already had"),
    }

    var on by mutableStateOf(false)
        private set
    /** null: the pages move under the mouse, as when reading. */
    var tool by mutableStateOf<Tool?>(null)
        private set

    private val none = PdfChanges()
    var changes by mutableStateOf(none)
        private set
    private var past by mutableStateOf(listOf<PdfChanges>())
    private var future by mutableStateOf(listOf<PdfChanges>())
    /** What a copy was already made of: it isn't lost, so it doesn't ask. */
    private var copied by mutableStateOf<PdfChanges?>(null)
    var saving by mutableStateOf(false)
        private set
    /** Words being typed: on [Typing.page], not yet an annotation. */
    class Typing(val id: String, val page: Int, val at: PdfSpot, text: String, val rgb: Int, val size: Float, val was: PdfMark.Text?) { var text by mutableStateOf(text) }
    var typing by mutableStateOf<Typing?>(null)
        private set
    /** The annotations the file holds, read once Remove is taken up (null: not read). */
    var held by mutableStateOf<List<PdfHeld>?>(null)
        private set

    /** With what is being typed: what counts, at every moment, as done and not saved. */
    val all: PdfChanges get() = typing?.let { t -> typed(t)?.let { changes.copy(marks = changes.marks + it) } } ?: changes
    val unsaved: Boolean get() = all.let { !it.isEmpty && it != copied }
    val canUndo: Boolean get() = past.isNotEmpty() && !saving
    val canRedo: Boolean get() = future.isNotEmpty() && !saving
    val writable: Boolean get() = (source as? PathSource)?.writable == true

    private fun typed(t: Typing): PdfMark.Text? = t.text.trimEnd().takeIf { it.isNotBlank() }?.let { PdfMark.Text(t.id, t.page, t.at, it, t.rgb, t.size) }

    fun toggle() { if (on) stop() else if (doc() != null) { on = true } }
    /** The tools put down; what was done stays, unsaved. */
    fun stop() { commit(); tool = null; on = false }
    fun take(t: Tool) {
        commit()
        if (saving) return
        tool = if (tool == t && t != Tool.PICTURE) null else t
        if (tool == Tool.PICTURE) pickPicture()
        if (tool == Tool.REMOVE) readHeld()
    }

    private fun change(to: PdfChanges) { if (to == changes || saving) return; past = (past + changes).takeLast(200); future = emptyList(); changes = to }
    fun add(m: PdfMark) = change(changes.copy(marks = changes.marks + m))
    fun replace(m: PdfMark) = change(changes.copy(marks = changes.marks.map { if (it.id == m.id) m else it }))
    fun undo() { if (typing != null) { typing = null; return }; if (!canUndo) return; future = future + changes; changes = past.last(); past = past.dropLast(1) }
    fun redo() { if (!canRedo) return; past = past + changes; changes = future.last(); future = future.dropLast(1) }

    // ── words ───────────────────────────────────────────────────────────────

    fun startTyping(page: Int, at: PdfSpot) { commit(); typing = Typing(PdfMark.newId(), page, at, "", ink(Tool.TEXT), size, null) }
    fun retype(m: PdfMark.Text) { commit(); typing = Typing(m.id, m.page, m.at, m.text, m.rgb, m.size, m) }
    /** What is being typed becomes an annotation (nothing typed: nothing; emptied: the one it was goes). */
    fun commit() {
        val t = typing ?: return
        typing = null
        val m = typed(t)
        val rest = changes.marks.filter { it.id != t.id }
        if (m != t.was) change(changes.copy(marks = if (m == null) rest else rest + m))
        m?.let { PdfWords.undrawable(it.text) }?.let { win.chips.say("No font on this computer has “$it”: it will show as an empty box. The words themselves are kept.") }
    }

    // ── pictures ────────────────────────────────────────────────────────────

    private fun pickPicture() {
        val d = doc() ?: return
        Session.ui.launch {
            val r = withContext(Dispatchers.IO) { runCatching { Native.pickFiles((source as? PathSource)?.file?.parentFile).firstOrNull()?.let { it to it.readBytes() } } }
            r.onFailure { win.chips.say("Couldn't read that picture: ${PdfCtl.sentence(it)}.") }
            val (file, bytes) = r.getOrNull() ?: return@launch
            putPicture(d, page(), file.name, bytes)
        }
    }

    /** In the middle of the page, at its own size or as large as half of it. */
    suspend fun putPicture(d: PopplerDoc, onPage: Int, name: String, bytes: ByteArray) {
        val img = withContext(Dispatchers.Default) { runCatching { DeskImages.decode(bytes) }.getOrNull() }
        if (img == null) { win.chips.say("$name isn't a picture euview can read."); return }
        val p = d.info.size(onPage)
        val k = min(0.75f, min(p.w / 2 / img.width, p.h / 2 / img.height))
        val w = img.width * k; val h = img.height * k
        add(PdfMark.Picture(PdfMark.newId(), onPage, PdfBox((p.w - w) / 2, (p.h - h) / 2, (p.w + w) / 2, (p.h + h) / 2), bytes))
    }

    // ── taking off ──────────────────────────────────────────────────────────

    private fun readHeld() {
        val d = doc() ?: return
        if (held != null) return
        Session.ui.launch {
            val r = withContext(Dispatchers.IO) { runCatching { PdfMarkWriter.held(d.file, d.info, d.password) } }
            if (doc() !== d) return@launch
            r.onSuccess { held = it }.onFailure { win.chips.say("The annotations already in this PDF can't be taken off: ${PdfCtl.sentence(it)}.") }
        }
    }

    /** The annotation under ([x], [y]) goes; the topmost first. */
    fun removeAt(page: Int, x: Float, y: Float) {
        changes.marks.lastOrNull { it.page == page && it.under(x, y) }?.let { m -> change(changes.copy(marks = changes.marks - m)); return }
        held?.lastOrNull { it.page == page && it !in changes.removed && it.box.holds(x, y, 2f) }?.let { change(changes.copy(removed = changes.removed + it)) }
    }

    // ── keeping ─────────────────────────────────────────────────────────────

    private suspend fun made(d: PopplerDoc, c: PdfChanges): ByteArray = withContext(Dispatchers.IO) {
        PdfMarkWriter.proven(PdfMarkWriter.write(d.file, d.info, d.password, c), d.info, d.password, Session.pdfTmp)
    }

    private fun failed(e: Throwable) { win.chips.say("Couldn't save the annotations: ${PdfCtl.sentence(e)}. Nothing was written, and they are still here.") }

    /** Over the file itself; a file that can't be written is kept as a copy instead. */
    fun save() {
        commit()
        val src = source as? PathSource
        if (src == null || !src.writable) { saveCopy(); return }
        val d = doc() ?: return
        val c = changes
        if (c.isEmpty || saving) return
        saving = true
        Session.ui.launch {
            val r = runCatching { val b = made(d, c); withContext(Dispatchers.IO) { src.write(b) } }
            saving = false
            r.onFailure { if (it is CancellationException) throw it; failed(it) }
            r.onSuccess { clear(); win.chips.say("Saved: the annotations are in ${source.name} itself."); reopen() }
        }
    }

    fun saveCopy() {
        commit()
        val d = doc() ?: return
        val c = changes
        if (saving) return
        saving = true
        Session.ui.launch {
            val r = runCatching { made(d, c) }
            saving = false
            r.onFailure { if (it is CancellationException) throw it; failed(it) }
            r.onSuccess { b -> win.saveCopyAs(source.name, b) { done -> if (done) copied = c } }
        }
    }

    /** Nothing is unsaved any more (saved, or thrown away on purpose). */
    fun clear() { typing = null; changes = none; past = emptyList(); future = emptyList(); copied = null; held = null }

    fun putBack(c: PdfChanges) {
        if (c.isEmpty || !changes.isEmpty) return
        changes = c
        win.chips.say("The annotations you hadn't saved are put back, still unsaved.")
    }

    // ── colours and sizes, remembered for each tool while euview runs and after ──

    private var chosen by mutableStateOf(Session.choices)
    fun ink(t: Tool): Int = options(t).let { o -> o.firstOrNull { it.first == chosen["pdf.${t.name}"]?.toIntOrNull() } ?: o.first() }.first
    val width: Float get() = widths.firstOrNull { it.first == chosen["pdf.width"]?.toFloatOrNull() }?.first ?: widths.first().first
    val size: Float get() = sizes.firstOrNull { it.first == chosen["pdf.size"]?.toFloatOrNull() }?.first ?: sizes[1].first
    private fun remember(k: String, v: String) { Session.keepChoice(k, v); chosen = Session.choices }
    fun choose(t: Tool, rgb: Int) { remember("pdf.${t.name}", rgb.toString()); typing?.takeIf { t == Tool.TEXT }?.let { o -> typing = Typing(o.id, o.page, o.at, o.text, rgb, o.size, o.was) } }
    fun chooseWidth(w: Float) = remember("pdf.width", w.toString())
    fun chooseSize(z: Float) { remember("pdf.size", z.toString()); typing?.let { o -> typing = Typing(o.id, o.page, o.at, o.text, o.rgb, z, o.was) } }

    companion object {
        /** The phone's colours (PdfEngine's AnnotateColours). */
        private val HIGHLIGHTS = listOf(0xFFFF98 to "Yellow", 0x53FFBC to "Green", 0x80EBFF to "Blue", 0xFFCBE6 to "Pink", 0xFF4F5F to "Red")
        private val INKS = listOf(0x000000 to "Black", 0xD7301F to "Red", 0x1E5FD0 to "Blue", 0x1A8A47 to "Green", 0xD4860A to "Amber")
        fun options(t: Tool) = if (t == Tool.HIGHLIGHT) HIGHLIGHTS else INKS
        val widths = listOf(1.5f to "Thin", 3.5f to "Medium", 7f to "Thick")
        val sizes = listOf(9f to "Small", 12f to "Medium", 18f to "Large", 28f to "Very large")
    }
}

/** What the reader does for annotating besides drawing it: keys, Esc, the ask before leaving, and parking what is unsaved. */
@Composable
fun AnnotationsKept(win: Win, a: PdfAnnotations, doc: PopplerDoc?) {
    val own = a.source as? PathSource
    val changed = !a.changes.isEmpty
    DisposableEffect(a, a.on, changed, a.typing != null) {
        val offs = ArrayList<() -> Unit>()
        if (changed || a.typing != null) {
            offs += win.commands.on(FileCommands.SAVE) { a.save() }
            offs += win.commands.on(FileCommands.SAVE_COPY) { a.saveCopy() }
        }
        // (while words are typed Ctrl+Z is theirs)
        if (a.on && a.typing == null) { offs += win.commands.on(FileCommands.UNDO) { a.undo() }; offs += win.commands.on(FileCommands.REDO) { a.redo() } }
        onDispose { offs.forEach { it() } }
    }
    LaunchedEffect(a.unsaved) { win.unsaved = a.unsaved }
    DisposableEffect(a) { onDispose { if (own == null) win.unsaved = false } }
    // a PDF inside another file has nowhere to park: going back to that file asks first
    win.backs.Handler(own == null && a.unsaved) {
        win.discardAsk = Win.DiscardAsk("${a.source.name} has annotations that aren't saved.") { a.clear(); Session.ui.launch { delay(50); win.backs.back() } }
    }
    win.backs.Handler(a.on) { when { a.typing != null -> a.commit(); a.tool != null -> a.take(a.tool!!); else -> a.stop() } }

    if (own == null || doc == null) return
    var looked by remember(a) { mutableStateOf(false) }
    LaunchedEffect(a, doc) {
        if (looked) return@LaunchedEffect
        val c = withContext(Dispatchers.IO) { Session.drafts.load(own, DRAFT)?.let { PdfMarksJson.read(it, own.file.length()) } }
        if (c != null && c.marks.all { it.page < doc.pageCount }) a.putBack(c)
        looked = true
    }
    // (parked as it is made, so even a power cut costs at most the last moment)
    val now = a.all
    LaunchedEffect(now, looked, a.unsaved) {
        if (!looked) return@LaunchedEffect
        delay(400)
        withContext(Dispatchers.IO) { Session.drafts.park(own, DRAFT, if (a.unsaved) PdfMarksJson.write(now, own.file.length()) else null) }
    }
}

private const val DRAFT = "pdfmarks"

/** The annotating row, over the reader's own: the tools, the colours of the one in hand, Undo, Redo, Save. */
@Composable
fun AnnotateBar(a: PdfAnnotations) {
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center,
    ) {
        PdfAnnotations.Tool.entries.forEach { t ->
            val here = a.tool == t
            Box(if (here) Modifier.background(MaterialTheme.colorScheme.secondaryContainer, CircleShape) else Modifier) {
                Tool(t.label, if (here && t != PdfAnnotations.Tool.PICTURE) "Put down, to scroll and read" else t.hint, enabled = !a.saving) { a.take(t) }
            }
        }
        val t = a.tool
        if (t == PdfAnnotations.Tool.HIGHLIGHT || t == PdfAnnotations.Tool.TEXT || t == PdfAnnotations.Tool.DRAW) {
            Box(Modifier.padding(horizontal = 6.dp))
            PdfAnnotations.options(t).forEach { (rgb, name) -> Dot(name, here = a.ink(t) == rgb, Color(0xFF000000 or rgb.toLong()), 16f) { a.choose(t, rgb) } }
            Box(Modifier.padding(horizontal = 4.dp))
            if (t == PdfAnnotations.Tool.DRAW) PdfAnnotations.widths.forEach { (w, name) -> Dot("$name line", here = a.width == w, MaterialTheme.colorScheme.onSurface, 3f + w * 1.6f) { a.chooseWidth(w) } }
            if (t == PdfAnnotations.Tool.TEXT) PdfAnnotations.sizes.forEach { (z, name) -> Tool(if (a.size == z) "• ${z.toInt()}" else "${z.toInt()}", "$name text") { a.chooseSize(z) } }
        }
        Box(Modifier.padding(horizontal = 6.dp))
        Tool("Undo", "Undo (Ctrl+Z)", enabled = a.canUndo || a.typing != null) { a.undo() }
        Tool("Redo", "Redo (Ctrl+Shift+Z)", enabled = a.canRedo) { a.redo() }
        Box(Modifier.padding(horizontal = 6.dp))
        val some = !a.all.isEmpty && !a.saving
        if (a.writable) Tool(if (a.saving) "Saving…" else "Save", "Write the annotations into the PDF itself (Ctrl+S)", enabled = some) { a.save() }
        Tool("Save a copy…", if (a.writable) "Leave the file as it is and make an annotated copy (Ctrl+Shift+S)" else "This file can't be changed here: the annotations are kept in a copy (Ctrl+S)", enabled = some) { a.saveCopy() }
    }
}

@Composable
private fun Dot(name: String, here: Boolean, color: Color, size: Float, onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    com.eumeter.look.EuTooltipBox(name, mouse = true) {
        Box(
            Modifier.padding(2.dp).size(28.dp).border(if (here) 2.dp else 0.dp, if (here) c.onSurface else Color.Transparent, CircleShape)
                .clickable(onClick = onClick).semantics { contentDescription = name + if (here) ", chosen" else "" },
            contentAlignment = Alignment.Center,
        ) { Box(Modifier.size(size.dp).background(color, CircleShape).border(1.dp, c.outline, CircleShape)) }
    }
}

/**
 * One page's annotations not saved yet, and the mouse while a tool is in
 * hand. [s]: pixels per point. Everything is drawn from the very shapes the
 * file is given ([PdfInk], [PdfWords]): what is seen is what is saved.
 */
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)          // c.historical
@Composable
fun AnnotationsLayer(a: PdfAnnotations, doc: PopplerDoc, i: Int, s: Float) {
    val marks = a.changes.marks.filter { it.page == i && it.id != a.typing?.id }
    val gone = a.changes.removed.filter { it.page == i }
    var live by remember { mutableStateOf<PdfMark?>(null) }
    val tool = a.tool
    val words by produceState(emptyList<PdfFind.Word>(), doc, i, tool == PdfAnnotations.Tool.HIGHLIGHT) {
        if (tool == PdfAnnotations.Tool.HIGHLIGHT) value = try { doc.words(i) } catch (e: CancellationException) { throw e } catch (e: Exception) { emptyList() }
    }
    val scaleNow by rememberUpdatedState(s)
    val wordsNow by rememberUpdatedState(words)
    val marksNow by rememberUpdatedState(marks)
    val size = doc.info.size(i)

    Box(
        Modifier.fillMaxSize().then(if (tool == null) Modifier else Modifier.pointerHoverIcon(
            when (tool) {
                PdfAnnotations.Tool.HIGHLIGHT, PdfAnnotations.Tool.TEXT -> PointerIcon.Text
                PdfAnnotations.Tool.DRAW -> PointerIcon.Crosshair
                else -> PointerIcon.Hand
            }).pointerInput(a, tool, i) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                down.consume()
                fun spot(o: Offset) = PdfSpot((o.x / scaleNow).coerceIn(0f, size.w), (o.y / scaleNow).coerceIn(0f, size.h))
                val from = spot(down.position)
                a.commit()
                val onText = marksNow.lastOrNull { it is PdfMark.Text && it.under(from.x, from.y) } as? PdfMark.Text
                val onPicture = marksNow.lastOrNull { it is PdfMark.Picture && it.box.holds(from.x, from.y, 6f) } as? PdfMark.Picture
                val sizing = onPicture != null && abs(from.x - onPicture.box.x1) < 14 / scaleNow + 4 && abs(from.y - onPicture.box.y1) < 14 / scaleNow + 4
                val id = PdfMark.newId()
                val points = arrayListOf(from)
                var moved = false
                fun at(to: PdfSpot): PdfMark? = when (tool) {
                    PdfAnnotations.Tool.HIGHLIGHT -> PdfPick.lines(wordsNow, from, to).takeIf { it.isNotEmpty() }?.let { PdfMark.Highlight(id, i, it, a.ink(tool)) }
                    PdfAnnotations.Tool.DRAW -> PdfMark.Ink(id, i, points.toList(), a.ink(tool), a.width)
                    PdfAnnotations.Tool.TEXT -> onText?.takeIf { moved }?.let { it.copy(at = PdfSpot((it.at.x + to.x - from.x).coerceIn(0f, size.w - 4), (it.at.y + to.y - from.y).coerceIn(0f, size.h - 4))) }
                    PdfAnnotations.Tool.PICTURE -> onPicture?.takeIf { moved }?.let { p ->
                        val b = p.box
                        if (sizing) { val w = (to.x - b.x0).coerceIn(8f, size.w - b.x0); p.at(PdfBox(b.x0, b.y0, b.x0 + w, b.y0 + w * b.h / b.w)) }
                        else { val x = (b.x0 + to.x - from.x).coerceIn(4 - b.w, size.w - 4); val y = (b.y0 + to.y - from.y).coerceIn(4 - b.h, size.h - 4); p.at(PdfBox(x, y, x + b.w, y + b.h)) }
                    }
                    else -> null
                }
                live = at(from)
                var to = from
                while (true) {
                    val c = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                    // (every point the mouse passed, not only the last of a frame: a quick stroke stays round)
                    c.historical.forEach { points += spot(it.position) }
                    to = spot(c.position)
                    if (to != points.last()) points += to
                    if ((c.position - down.position).getDistance() > viewConfiguration.touchSlop / 2) moved = true
                    if (c.positionChangeOrUp()) c.consume()
                    live = at(to)
                    if (!c.pressed) break
                }
                val m = at(to)
                live = null
                when (tool) {
                    PdfAnnotations.Tool.HIGHLIGHT, PdfAnnotations.Tool.DRAW -> m?.let { a.add(it) }
                    PdfAnnotations.Tool.TEXT -> if (m != null) a.replace(m) else if (onText != null) a.retype(onText) else a.startTyping(i, PdfSpot(from.x, (from.y - a.size * 0.65f).coerceAtLeast(0f)))
                    PdfAnnotations.Tool.PICTURE -> m?.let { a.replace(it) }
                    PdfAnnotations.Tool.REMOVE -> a.removeAt(i, from.x, from.y)
                    null -> {}
                }
            }
        }),
    ) {
        val shown = live?.let { l -> if (marks.any { it.id == l.id }) marks.map { if (it.id == l.id) l else it } else marks + l } ?: marks
        val pictures = shown.filterIsInstance<PdfMark.Picture>().associate { p -> p.id to remember(p.id, p.bytes) { runCatching { DeskImages.decode(p.bytes) }.getOrNull() } }
        val c = MaterialTheme.colorScheme
        Canvas(Modifier.fillMaxSize()) {
            shown.forEach { draw(it, s, pictures[it.id]) }
            if (tool == PdfAnnotations.Tool.PICTURE) shown.filterIsInstance<PdfMark.Picture>().forEach { p ->
                drawRect(c.primary, Offset(p.box.x0 * s, p.box.y0 * s), Size(p.box.w * s, p.box.h * s), style = Stroke(1.5f))
                drawCircle(c.primary, 5.dp.toPx(), Offset(p.box.x1 * s, p.box.y1 * s))
            }
            // what will go when this is saved is crossed out until then: the page is still the file's own picture
            gone.forEach { g ->
                val a0 = Offset(g.box.x0 * s, g.box.y0 * s); val a1 = Offset(g.box.x1 * s, g.box.y1 * s)
                drawRect(Color.White.copy(alpha = 0.7f), a0, Size(a1.x - a0.x, a1.y - a0.y))
                drawRect(GONE, a0, Size(a1.x - a0.x, a1.y - a0.y), style = Stroke(1.5f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 4f))))
                drawLine(GONE, a0, a1, 1.5f)
            }
            if (tool == PdfAnnotations.Tool.REMOVE) a.held?.filter { it.page == i && it !in gone }?.forEach { g ->
                drawRect(c.primary, Offset(g.box.x0 * s, g.box.y0 * s), Size(g.box.w * s, g.box.h * s), style = Stroke(1f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(4f, 4f))))
            }
        }
        a.typing?.takeIf { it.page == i }?.let { t -> Typed(a, t, s, size) }
    }
}

private fun androidx.compose.ui.input.pointer.PointerInputChange.positionChangeOrUp() = position != previousPosition || !pressed

@Composable
private fun Typed(a: PdfAnnotations, t: PdfAnnotations.Typing, s: Float, page: PdfPageSize) {
    val d = LocalDensity.current
    val focus = remember(t) { FocusRequester() }
    LaunchedEffect(t) { runCatching { focus.requestFocus() } }
    val px = with(d) { (t.size * s).toSp() }
    val ink = Color(0xFF000000 or t.rgb.toLong())
    BasicTextField(
        t.text, { t.text = it }, cursorBrush = SolidColor(ink),
        textStyle = TextStyle(color = ink, fontSize = px, lineHeight = px * 1.3f, fontFamily = FontFamily.SansSerif),
        // (a line is as long as it is typed, as it will be in the file: Enter begins the next)
        modifier = Modifier.offset { IntOffset((t.at.x * s).toInt(), (t.at.y * s).toInt()) }.widthIn(min = with(d) { max(40f, min(160f * s, (page.w - t.at.x) * s)).toDp() })
            .border(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.6f)).focusRequester(focus)
            .pointerInput(t) { awaitEachGesture { awaitFirstDown(requireUnconsumed = false).consume() } },
        decorationBox = { inner -> Box { if (t.text.isEmpty()) Text("Type here", color = ink.copy(alpha = 0.4f), fontSize = px, maxLines = 1, softWrap = false); inner() } },
    )
}

private fun DrawScope.draw(m: PdfMark, s: Float, picture: ImageBitmap?) = when (m) {
    is PdfMark.Highlight -> m.lines.forEach { drawRect(Color(0xFF000000 or m.rgb.toLong()), Offset(it.x0 * s, it.y0 * s), Size(it.w * s, it.h * s), blendMode = BlendMode.Multiply) }
    is PdfMark.Ink -> scale(s, Offset.Zero) { drawPath(PdfInk.path(m.points).compose(), Color(0xFF000000 or m.rgb.toLong()), style = Stroke(m.width, cap = StrokeCap.Round, join = StrokeJoin.Round)) }
    is PdfMark.Text -> scale(s, Offset.Zero) { translate(m.at.x, m.at.y) { drawPath(PdfWords.outline(m.text, m.size).compose(), Color(0xFF000000 or m.rgb.toLong())) } }
    is PdfMark.Picture -> if (picture != null) drawImage(picture, dstOffset = IntOffset((m.box.x0 * s).toInt(), (m.box.y0 * s).toInt()), dstSize = IntSize((m.box.w * s).toInt().coerceAtLeast(1), (m.box.h * s).toInt().coerceAtLeast(1)), filterQuality = FilterQuality.High) else Unit
}

private fun java.awt.Shape.compose(): Path = Path().also { p ->
    val it = getPathIterator(null); val c = FloatArray(6)
    while (!it.isDone) {
        when (it.currentSegment(c)) {
            PathIterator.SEG_MOVETO -> p.moveTo(c[0], c[1])
            PathIterator.SEG_LINETO -> p.lineTo(c[0], c[1])
            PathIterator.SEG_QUADTO -> p.quadraticTo(c[0], c[1], c[2], c[3])
            PathIterator.SEG_CUBICTO -> p.cubicTo(c[0], c[1], c[2], c[3], c[4], c[5])
            PathIterator.SEG_CLOSE -> p.close()
        }
        it.next()
    }
}

/** What is to go: the error's red, over the page's white. */
private val GONE = Color(0xFFB3261E)
