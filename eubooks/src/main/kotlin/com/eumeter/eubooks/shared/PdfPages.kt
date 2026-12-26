package com.eumeter.eubooks

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import com.eumeter.common.SafeFile
import com.eumeter.eubooks.core.PageText
import com.eumeter.eubooks.core.PdfBox
import com.eumeter.eubooks.core.PdfLink
import com.eumeter.eubooks.core.PdfMargins
import com.eumeter.eubooks.core.PdfMark
import com.eumeter.eubooks.core.PdfSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Properties
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * A PDF IS ITS PAGES (docs/EUBOOKS.md, "A PDF is its pages"; Jim, 2026-12-23: "pdfs that looks lovely, book views,
 * got butchered to be unreadable disgusting messes of text broken up on lines in weird ways"). A PDF is shown as the
 * pages its author made, drawn from the file. This file holds what is behind the screen: how a platform draws a
 * page, the person's choices, and the open PDF with what it keeps ready. The screen is PdfView.kt and PdfReader.kt.
 */

/** How a PDF's pages lie in the window. */
enum class PdfLayout(val key: String, val label: String) {
    PAGE("page", "One page"), SCROLL("scroll", "Continuous"), SPREAD("spread", "Two pages");
    companion object { fun of(k: String?) = entries.firstOrNull { it.key == k } ?: PAGE }
}

/**
 * What the page itself looks like. AS PRINTED is the default: the page is the author's, white where they left it
 * white, on the app's dark ground. Dark turns light to dark and keeps each colour's hue, as far as a rule can (a
 * photograph comes out wrong; a chart keeps its reds red). Sepia lays a warm tint over it.
 */
enum class PdfPaper(val key: String, val label: String) {
    ASIS("asis", "As printed"), DARK("dark", "Dark"), SEPIA("sepia", "Sepia");
    companion object { fun of(k: String?) = entries.firstOrNull { it.key == k } ?: ASIS }
}

/** The white round the page's content, cut away so the page fills a small screen: found for each page, or once for the whole book so nothing jumps. */
enum class PdfCrop(val key: String, val label: String) {
    OFF("off", "Off"), PAGE("page", "Each page"), BOOK("book", "Whole book");
    companion object { fun of(k: String?) = entries.firstOrNull { it.key == k } ?: OFF }
}

/**
 * The person's choices for PDFs (`<data>/pdf.properties`, this device's own): how pages lie, the paper, the margins
 * for all; for one PDF, how it is turned, whether its first page stands alone in a spread, and whether it is read as
 * flowing text instead of its pages (off unless asked for).
 */
class PdfPrefs private constructor(dataDir: File, private val keeper: com.eumeter.eubooks.core.Keeper) {
    private val file = File(dataDir, "pdf.properties")
    private val p: Properties = SafeFile.readProperties(file)
    var layout by mutableStateOf(PdfLayout.of(p.getProperty("layout"))); private set
    var paper by mutableStateOf(PdfPaper.of(p.getProperty("paper"))); private set
    var crop by mutableStateOf(PdfCrop.of(p.getProperty("crop"))); private set
    private val flows = mutableStateMapOf<String, Boolean>()
    private val turns = mutableStateMapOf<String, Int>()
    private val covers = mutableStateMapOf<String, Boolean>()

    fun chooseLayout(l: PdfLayout) { layout = l; set("layout", l.key) }
    fun choosePaper(l: PdfPaper) { paper = l; set("paper", l.key) }
    fun chooseCrop(l: PdfCrop) { crop = l; set("crop", l.key) }

    /** Read as flowing text (a rough setting of its words) instead of its pages. Never by itself. */
    fun flow(book: String): Boolean = flows[book] ?: (p.getProperty("flow.$book") == "true")
    fun chooseFlow(book: String, on: Boolean) { flows[book] = on; set("flow.$book", on.toString()) }

    /** Quarter turns to the right, 0..3. */
    fun turn(book: String): Int = turns[book] ?: (p.getProperty("turn.$book")?.toIntOrNull() ?: 0).mod(4)
    fun chooseTurn(book: String, q: Int) { turns[book] = q.mod(4); set("turn.$book", q.mod(4).toString()) }

    /** Two pages side by side: the first page stands alone, as a cover does, so the pages that face each other in the book do here. */
    fun coverAlone(book: String): Boolean = covers[book] ?: (p.getProperty("cover.$book") != "false")
    fun chooseCoverAlone(book: String, on: Boolean) { covers[book] = on; set("cover.$book", on.toString()) }

    /** How a fitted page turns: the choice made for PDFs, else the books' own (their continuous reading is the pages' "Continuous", so a slide here). */
    private var turnStyle by mutableStateOf(p.getProperty("pageTurn")?.let { TurnStyle.of(it) })
    fun pageTurn(store: Store): TurnStyle = turnStyle ?: store.turn.takeIf { it != TurnStyle.SCROLL } ?: TurnStyle.SLIDE
    fun choosePageTurn(t: TurnStyle) { turnStyle = t; set("pageTurn", t.key) }

    private fun set(k: String, v: String) { p.setProperty(k, v); keeper.properties(file, p, "eubooks: how PDFs are shown") }

    companion object {
        private val all = HashMap<String, PdfPrefs>()
        fun of(dataDir: File, keeper: com.eumeter.eubooks.core.Keeper = com.eumeter.eubooks.core.Keeper()): PdfPrefs = synchronized(all) { all.getOrPut(dataDir.absolutePath) { PdfPrefs(dataDir, keeper) } }
    }
}

/** A drawn part of a page: [box] is the part, in points; [perPoint] how many pixels a point got. */
internal class Drawn(val image: ImageBitmap, val box: PdfBox, val perPoint: Float) {
    val bytes = image.width.toLong() * image.height * 4
    /** Being written to the cache: not given back until that is done. */
    @Volatile var keeping = false
    /** When it left the pictures held (System.nanoTime), 0 while it is held. */
    var left = 0L
}

/**
 * AN OPEN PDF and what it keeps ready. Everything that reads the file runs off the main thread, in lanes of one
 * thread each (a PDF library is not for two threads at once): one draws, one reads words, one writes drawn pages
 * to the cache. Memory is bounded
 * whatever the PDF: drawn pages are held up to [budget] bytes and the least lately shown go first; a page looked
 * at closely is drawn only where it is seen ([sharp]); words are kept for the pages near the open one.
 */
internal class PdfDoc(val src: PdfSource, val id: String, private val host: BooksHost) : AutoCloseable {
    val painter = src as? PagePainter
    val count = src.pageCount
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    /**
     * A lane is ONE THREAD OF ITS OWN, the same one from the first page to the last, and not one-at-a-time turns on
     * the shared pool's threads. Measured on the computer (2026-12-24, 600 pages under -Xmx160m): on the pool the
     * drawing moved between three or four threads, the C library gave each its own store of memory, and each store
     * kept the page pictures given back to it for itself: the program stood anywhere from 550 to 1000 MB and grew
     * as the pages went by, with Java's own memory and the pictures held both flat (asked to give the spare back,
     * the C library returned 350 to 440 MB at once). With a thread of its own a lane's next picture takes the room
     * its last one left: 540 to 590 MB, every run. The thread ends by itself half a minute after its last work.
     */
    private fun lane(name: String) = java.util.concurrent.ThreadPoolExecutor(1, 1, 30, java.util.concurrent.TimeUnit.SECONDS, java.util.concurrent.LinkedBlockingQueue()) { r -> Thread(r, "eubooks pdf $name").apply { isDaemon = true } }
        .apply { allowCoreThreadTimeOut(true) }.asCoroutineDispatcher()
    private val drawLane = lane("draw")
    private val wordLane = lane("words")
    private val keepLane = lane("keep")
    @Volatile private var closed = false

    /** Raised whenever something drawn or measured arrives: what is on screen reads it and draws again. */
    var arrived by mutableStateOf(0); private set
    private val told = java.util.concurrent.atomic.AtomicInteger()
    private fun tell() { arrived = told.incrementAndGet() }

    // ── sizes ───────────────────────────────────────────────────────────────

    private val sizes = arrayOfNulls<Pair<Float, Float>>(count)
    private var first = 595f to 842f
    /** Page [i]'s width and height in points, as shown; the first page's until its own is known. */
    fun size(i: Int): Pair<Float, Float> = sizes.getOrNull(i) ?: first

    /** Reads what is needed before the first page can be laid: its size. The others follow behind. */
    suspend fun begin() {
        withContext(drawLane) { first = runCatching { src.size(0) }.getOrDefault(first).let { (w, h) -> w.coerceAtLeast(1f) to h.coerceAtLeast(1f) }; if (count > 0) sizes[0] = first }
        scope.launch(wordLane) {
            for (i in 1 until count) { if (closed) return@launch; sizes[i] = runCatching { src.size(i) }.getOrNull()?.let { (w, h) -> w.coerceAtLeast(1f) to h.coerceAtLeast(1f) }; if (i % 200 == 0) tell() }
            tell()
        }
        scope.launch(keepLane) { trimKept() }
    }

    // ── words ───────────────────────────────────────────────────────────────

    private val layers = object : LinkedHashMap<Int, PageText>(32, 0.75f, true) { override fun removeEldestEntry(e: MutableMap.MutableEntry<Int, PageText>?) = size > 24 }
    private val texts = arrayOfNulls<String>(count)
    private var textChars = 0L

    private fun read(i: Int): PageText {
        synchronized(layers) { layers[i] }?.let { return it }
        if (closed) return size(i).let { (w, h) -> PageText.none(w, h) }
        val t = runCatching { val p = src.page(i); if (p.turned && p.glyphs.isNotEmpty()) sideways = true; PageText.of(p) }.getOrElse { size(i).let { (w, h) -> PageText.none(w, h) } }
        synchronized(layers) { layers[i] = t; if (texts[i] == null && textChars < 12_000_000) { texts[i] = t.text; textChars += t.text.length } }
        return t
    }

    /** The words of page [i] where they stand. */
    suspend fun text(i: Int): PageText = synchronized(layers) { layers[i] } ?: withContext(wordLane) { read(i) }
    fun textIfRead(i: Int): PageText? = synchronized(layers) { layers[i] }
    /** Page [i]'s words alone, read now on the calling thread (a search runs through every page off the main thread). */
    fun wordsNow(i: Int): String = texts[i] ?: read(i).text

    private val linkCache = object : LinkedHashMap<Int, List<PdfLink>>(32, 0.75f, true) { override fun removeEldestEntry(e: MutableMap.MutableEntry<Int, List<PdfLink>>?) = size > 24 }
    suspend fun links(i: Int): List<PdfLink> = synchronized(linkCache) { linkCache[i] } ?: withContext(wordLane) { (if (closed) emptyList() else runCatching { src.links(i) }.getOrDefault(emptyList())).also { synchronized(linkCache) { linkCache[i] = it } } }
    fun linksIfRead(i: Int): List<PdfLink>? = synchronized(linkCache) { linkCache[i] }
    /** What of page [i] cannot be drawn here ([PdfSource.undrawn]); "" when all of it can. Asked once a page, with its words. */
    private val undrawnCache = java.util.concurrent.ConcurrentHashMap<Int, String>()
    suspend fun undrawn(i: Int): String = undrawnCache[i] ?: withContext(wordLane) { (if (closed) "" else runCatching { src.undrawn(i) }.getOrNull().orEmpty()).also { undrawnCache[i] = it } }
    fun undrawnIfRead(i: Int): String? = undrawnCache[i]

    /** The PDF's own bookmarks, and the pages' own numbers ("iv", "12"); read once. */
    @Volatile var outline: List<PdfMark>? = null; private set
    @Volatile var labels: List<String>? = null; private set
    /** No page asked so far has any word: a scan. Null until enough pages were read to say. */
    var scan by mutableStateOf<Boolean?>(null); private set
    /** A page was read whose words stand another way than the page is shown: no scan, though none of them can be chosen on it. */
    var sideways by mutableStateOf(false); private set

    suspend fun about() = withContext(wordLane) {
        outline = runCatching { src.outline }.getOrDefault(emptyList())
        labels = runCatching { src.labels }.getOrNull()
        // a scan is known by a dozen pages through the book with no word on any
        val probe = (0 until count).let { all -> if (count <= 12) all.toList() else (0 until 12).map { it * (count - 1) / 11 } }
        scan = probe.all { if (closed) return@withContext; read(it).empty }
        tell()
    }

    /** The number page [i] goes by: the PDF's own label where it has them, else its count. */
    fun label(i: Int): String = labels?.getOrNull(i)?.takeIf { it.isNotBlank() } ?: "${i + 1}"
    /** The page a person means by [said]: a label of the PDF's ("xii"), else a count ("14"). */
    fun pageNamed(said: String): Int? {
        val s = said.trim()
        labels?.indexOfFirst { it.equals(s, ignoreCase = true) }?.takeIf { it >= 0 }?.let { return it }
        return s.toIntOrNull()?.minus(1)?.takeIf { it in 0 until count }
    }

    // ── the white round the content ─────────────────────────────────────────

    private val contents = arrayOfNulls<PdfBox>(count)      // shares of the page, 0..1
    @Volatile private var bookContent: PdfBox? = null

    /** The part of page [i] that is shown, in points: all of it, or its content without the white round it. Whole until that is found. */
    fun shown(i: Int, crop: PdfCrop): PdfBox {
        val (w, h) = size(i)
        val c = when (crop) { PdfCrop.OFF -> null; PdfCrop.PAGE -> contents.getOrNull(i); PdfCrop.BOOK -> bookContent } ?: return PdfBox(0f, 0f, w, h)
        return PdfBox(c.x * w, c.y * h, c.w * w, c.h * h)
    }

    private fun measure(i: Int): PdfBox {
        contents[i]?.let { return it }
        val (w, h) = size(i)
        val pw = 220; val ph = (pw * h / w).roundToInt().coerceIn(40, 900)
        val box = runCatching {
            val im = painter?.paint(i, 0f, 0f, w, h, pw, ph) ?: return@runCatching null
            val px = IntArray(pw * ph); im.readPixels(px, 0, 0, pw, ph)
            PdfMargins.of(px, pw, ph)
        }.getOrNull() ?: PdfBox(0f, 0f, 1f, 1f)
        contents[i] = box
        return box
    }

    /** Finds what [crop] needs for these pages; what is on screen is told when it changes. */
    suspend fun findContent(pages: List<Int>, crop: PdfCrop) {
        if (crop == PdfCrop.OFF || painter == null) return
        withContext(drawLane) {
            if (crop == PdfCrop.BOOK) {
                if (bookContent == null) {
                    val some = if (count <= 14) (0 until count).toList() else (0 until 14).map { 1 + it * (count - 2) / 13 }
                    bookContent = PdfMargins.together(some.map { if (closed) return@withContext; measure(it) }); tell()
                }
            } else for (i in pages) if (i in 0 until count && contents[i] == null) { if (closed) return@withContext; measure(i); tell() }
        }
    }

    // ── drawn pages ─────────────────────────────────────────────────────────

    /** Bytes of drawn pages held at once: some six pages of a large window on the computer, of a phone's screen on the phone. */
    private val budget = if (host.pointer) 160L * 1024 * 1024 else 72L * 1024 * 1024
    private val bases = LinkedHashMap<Int, Drawn>(16, 0.75f, true)
    private var held = 0L
    private val sharps = LinkedHashMap<Int, Drawn>(4, 0.75f, true)

    /**
     * Pictures that left the ones held, until they are given back ([PagePainter.release]). Not at once: the window may
     * be drawing one this very moment. One is given back two seconds after it left, or sooner when [GONE_MOST] bytes
     * of newer ones wait behind it (pages turned fast: by then it left many pictures ago). Called under [bases]' lock.
     */
    private val keeps = java.util.concurrent.atomic.AtomicInteger()
    private val gone = ArrayDeque<Drawn>()
    private val GONE_MOST = if (host.pointer) 64L * 1024 * 1024 else 0L
    private var goneBytes = 0L
    private fun leave(d: Drawn) { d.left = System.nanoTime(); gone.addLast(d); goneBytes += d.bytes; giveBack() }
    private fun giveBack(all: Boolean = false) {
        val now = System.nanoTime(); val it = gone.iterator()
        while (it.hasNext()) {
            val d = it.next()
            if (d.keeping && !all) continue
            if (!all && goneBytes <= GONE_MOST && now - d.left < 2_000_000_000L) break
            it.remove(); goneBytes -= d.bytes; painter?.release(d.image)
        }
    }
    /** Bytes of pictures held and of those waiting to be given back (for the tests that watch memory). */
    fun allBytes(): Long = synchronized(bases) { held + sharps.values.sumOf { it.bytes } + goneBytes }

    /** Page [i] as it was last drawn, at whatever size: shown at once, drawn again when that size is not the window's. */
    fun base(i: Int): Drawn? = synchronized(bases) { bases[i] }
    /** The part of page [i] drawn for looking closely, when there is one. */
    fun sharp(i: Int): Drawn? = synchronized(bases) { sharps[i] }
    /** How many bytes of drawn pages are held (for the tests that watch memory). */
    fun heldBytes(): Long = synchronized(bases) { held + sharps.values.sumOf { it.bytes } }

    private fun same(d: Drawn, box: PdfBox, pxW: Int) = abs(d.box.x - box.x) < 0.5f && abs(d.box.y - box.y) < 0.5f && abs(d.box.w - box.w) < 0.5f && abs(d.box.h - box.h) < 0.5f && abs(d.image.width - pxW) <= 1

    /**
     * Page [i]'s part [box] drawn [pxW] pixels wide and held as the page's picture. [keep]: this is the size the page
     * is read at (fitted, not zoomed), so the picture is also kept on disk for the next opening.
     */
    suspend fun draw(i: Int, box: PdfBox, pxW: Int, keep: Boolean): Drawn? {
        if (i !in 0 until count || painter == null || pxW < 8 || box.w <= 0f || box.h <= 0f) return null
        base(i)?.takeIf { same(it, box, pxW) }?.let { return it }
        return withContext(drawLane) {
            if (closed) return@withContext null
            base(i)?.takeIf { same(it, box, pxW) }?.let { return@withContext it }
            val pxH = (pxW * box.h / box.w).roundToInt().coerceAtLeast(1)
            val kept = if (keep) keptFile(i, box, pxW) else null
            var fresh = false
            val image = kept?.takeIf { it.isFile }?.let { f -> runCatching { painter.decode(f.readBytes())?.takeIf { it.width == pxW }?.also { f.setLastModified(System.currentTimeMillis()) } }.getOrNull() }
                ?: runCatching { painter.paint(i, box.x, box.y, box.w, box.h, pxW, pxH) }.getOrNull()?.also { fresh = true }
                ?: return@withContext null
            val d = Drawn(image, box, pxW / box.w)
            // written to the cache behind the drawing; when pages are turned faster than they can be written, the ones
            // over three waiting are simply not kept this time (each waits with its picture, which must stay bounded)
            if (fresh && kept != null && !kept.isFile && keeps.get() < 3) {
                d.keeping = true; keeps.incrementAndGet()
                val job = scope.launch(keepLane) { keepNow(kept, image) }
                job.invokeOnCompletion { d.keeping = false; keeps.decrementAndGet() }
            }
            synchronized(bases) {
                bases.put(i, d)?.let { held -= it.bytes; leave(it) }; held += d.bytes
                val it = bases.entries.iterator()
                while (held > budget && bases.size > 2 && it.hasNext()) { val e = it.next(); if (e.key == i) continue; held -= e.value.bytes; it.remove(); leave(e.value) }
                giveBack()
            }
            tell(); d
        }
    }

    /** A part of page [i] drawn for looking closely: [box] at [perPoint] pixels a point. Two are held, no more. */
    suspend fun drawSharp(i: Int, box: PdfBox, perPoint: Float): Drawn? {
        if (i !in 0 until count || painter == null || box.w <= 1f || box.h <= 1f) return null
        return withContext(drawLane) {
            if (closed) return@withContext null
            val pxW = (box.w * perPoint).roundToInt().coerceAtLeast(1); val pxH = (box.h * perPoint).roundToInt().coerceAtLeast(1)
            val image = runCatching { painter.paint(i, box.x, box.y, box.w, box.h, pxW, pxH) }.getOrNull() ?: return@withContext null
            val d = Drawn(image, box, perPoint)
            synchronized(bases) { sharps.put(i, d)?.let(::leave); val it = sharps.entries.iterator(); while (sharps.size > 2 && it.hasNext()) { val e = it.next(); if (e.key != i) { it.remove(); leave(e.value) } }; giveBack() }
            tell(); d
        }
    }

    fun dropSharp() { synchronized(bases) { if (sharps.isNotEmpty()) { sharps.values.forEach(::leave); sharps.clear(); tell() } } }

    // ── drawn pages kept on disk, in the app's cache ────────────────────────

    private fun keptFile(i: Int, box: PdfBox, pxW: Int): File? = painter?.cacheDir?.let { File(File(it, id), "$i-$pxW-${box.x.roundToInt()}-${box.y.roundToInt()}-${box.w.roundToInt()}-${box.h.roundToInt()}.png") }

    private fun keepNow(f: File, im: ImageBitmap) {
        if (closed) return
        runCatching {
            val bytes = painter?.encode(im) ?: return
            f.parentFile.mkdirs()
            val tmp = File(f.parentFile, f.name + ".part"); tmp.writeBytes(bytes)
            if (!tmp.renameTo(f)) tmp.delete()
        }
    }

    /** The cache stays under its cap: the pictures least lately shown go, of every book. */
    private fun trimKept() {
        val dir = painter?.cacheDir ?: return
        runCatching {
            val cap = if (host.pointer) 300L * 1024 * 1024 else 100L * 1024 * 1024
            val files = dir.walkTopDown().maxDepth(2).filter { it.isFile }.toList()
            var total = files.sumOf { it.length() }
            if (total <= cap) return
            for (f in files.sortedBy { it.lastModified() }) { if (total <= cap * 0.7) break; total -= f.length(); f.delete() }
            dir.listFiles()?.forEach { d -> if (d.isDirectory && d.list().isNullOrEmpty()) d.delete() }
        }
    }

    override fun close() {
        closed = true
        scope.cancel()
        // behind whatever is still being drawn or read: the file is let go when both lanes are free
        CoroutineScope(drawLane).launch { withContext(wordLane) { runCatching { src.close() } } }
        // the pictures are given back when the window has surely drawn its last of them, behind any still being written
        CoroutineScope(keepLane).launch {
            kotlinx.coroutines.delay(2000)
            synchronized(bases) { bases.values.forEach(::leave); bases.clear(); held = 0; sharps.values.forEach(::leave); sharps.clear(); giveBack(all = true) }
        }
    }
}
