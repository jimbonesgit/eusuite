package com.eumeter.euview.desktop

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import com.eumeter.ui.files.FileLimits
import com.eumeter.ui.files.FileSource
import com.eumeter.ui.files.PdfDoc
import com.eumeter.ui.files.ResumeStore
import com.eumeter.ui.files.humanSize
import kotlinx.coroutines.suspendCancellableCoroutine
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/**
 * PDF ON THE DESKTOP, BY THE SYSTEM'S POPPLER TOOLS (the lead's decision,
 * 2026-11-22: nothing bundled, no library added): `pdfinfo` says what the
 * file is, `pdftoppm` draws one page as a PNG at the resolution asked,
 * `pdftotext` reads the words. Each is started with an ARGUMENT LIST (never
 * a shell line), the file as an absolute path, a time limit, and its stderr
 * kept — the tool's own reason is the sentence the person reads when a file
 * won't open.
 *
 * This file is the engine and its pure parts (the command lines, reading
 * `pdfinfo`, the page cache's bound, find's bookkeeping, the zoom ladder,
 * the remembered page); the screen is PdfScreen.kt.
 */
object PopplerCmd {
    const val INFO = "pdfinfo"
    const val RENDER = "pdftoppm"
    const val TEXT = "pdftotext"
    /** The package that carries all three, named to the person when they are missing. */
    const val PACKAGE = "poppler-utils"

    /** `-l` past the last page is brought back to it by pdfinfo: one run tells every page's size. */
    private const val ALL_PAGES = 1_000_000

    private fun unlock(password: String?): List<String> = if (password.isNullOrEmpty()) emptyList() else listOf("-upw", password)

    /** What the file is, and every page's size and turn. */
    fun info(file: File, password: String? = null): List<String> =
        listOf(INFO, "-enc", "UTF-8", "-f", "1", "-l", ALL_PAGES.toString()) + unlock(password) + file.absolutePath

    /**
     * Page [index] (0-based) as a PNG on stdout, [widthPx] wide for a page
     * [pageWidthPts] wide. The crop box, as pdfinfo's sizes are: the picture
     * has the shape the page was laid out with.
     */
    fun render(file: File, index: Int, widthPx: Int, pageWidthPts: Float, password: String? = null): List<String> =
        listOf(RENDER, "-f", "${index + 1}", "-l", "${index + 1}", "-r", dpi(widthPx, pageWidthPts), "-cropbox", "-png") + unlock(password) + file.absolutePath

    /** The words of pages [first]..[last] (0-based, both included) on stdout, laid out as on the page, a form feed after each page. */
    fun text(file: File, first: Int, last: Int, password: String? = null): List<String> =
        listOf(TEXT, "-f", "${first + 1}", "-l", "${last + 1}", "-layout", "-enc", "UTF-8", "-cropbox") + unlock(password) + listOf(file.absolutePath, "-")

    /** Page [index]'s words each with its box (for find's highlight), as XHTML on stdout. */
    fun words(file: File, index: Int, password: String? = null): List<String> =
        listOf(TEXT, "-f", "${index + 1}", "-l", "${index + 1}", "-bbox", "-cropbox") + unlock(password) + listOf(file.absolutePath, "-")

    /** Dots per inch that make a page [pageWidthPts] points wide come out [widthPx] pixels wide (a point is 1/72 inch). */
    fun dpi(widthPx: Int, pageWidthPts: Float): String =
        String.format(java.util.Locale.ROOT, "%.2f", (widthPx * 72.0 / pageWidthPts.coerceAtLeast(1f)).coerceIn(4.0, 2400.0))
}

/** One page's size in points AS SHOWN (a page turned a quarter has its sides swapped already). */
data class PdfPageSize(val w: Float, val h: Float) {
    val aspect: Float get() = if (w > 0f) h / w else 1.414f
}

/** What `pdfinfo` said: how many pages, each one's size, and the lines worth showing under Info. */
class PdfInfo(val pages: Int, val sizes: List<PdfPageSize>, val fields: Map<String, String>) {
    fun size(index: Int): PdfPageSize = sizes.getOrNull(index) ?: sizes.lastOrNull() ?: A4
    val title: String? get() = fields["Title"]?.takeIf { it.isNotBlank() }
    /** "yes (print:yes copy:no …)" when the file is encrypted (it may still open without a password). */
    val encrypted: Boolean get() = fields["Encrypted"]?.startsWith("yes") == true
    val widest: Float get() = sizes.maxOfOrNull { it.w } ?: A4.w
    val tallest: Float get() = sizes.maxOfOrNull { it.h } ?: A4.h

    companion object {
        val A4 = PdfPageSize(595f, 842f)
        private val SIZE = Regex("""^Page\s+(\d+)\s+size:\s+([\d.]+)\s+x\s+([\d.]+)\s+pts""")
        private val ROT = Regex("""^Page\s+(\d+)\s+rot:\s+(\d+)""")
        private val ONE_SIZE = Regex("""^([\d.]+)\s+x\s+([\d.]+)\s+pts""")

        /** Reads pdfinfo's "Key:   value" lines (with `-f 1 -l N`: a "Page N size" and "Page N rot" line per page). */
        fun parse(out: String): PdfInfo {
            val fields = LinkedHashMap<String, String>()
            val sizes = HashMap<Int, PdfPageSize>()
            val turned = HashSet<Int>()
            for (line in out.lineSequence()) {
                val size = SIZE.find(line)
                val rot = if (size == null) ROT.find(line) else null
                when {
                    size != null -> sizes[size.groupValues[1].toInt()] = PdfPageSize(size.groupValues[2].toFloat(), size.groupValues[3].toFloat())
                    rot != null -> if (rot.groupValues[2].toInt() % 180 != 0) turned += rot.groupValues[1].toInt()
                    else -> {
                        val at = line.indexOf(':')
                        if (at > 0) fields.putIfAbsent(line.substring(0, at).trim(), line.substring(at + 1).trim())
                    }
                }
            }
            val pages = fields["Pages"]?.toIntOrNull() ?: sizes.keys.maxOrNull() ?: 0
            // (without -f/-l pdfinfo gives one size for the whole file: every page takes it)
            val one = fields["Page size"]?.let { ONE_SIZE.find(it) }?.let { PdfPageSize(it.groupValues[1].toFloat(), it.groupValues[2].toFloat()) }
            val oneTurned = (fields["Page rot"]?.toIntOrNull() ?: 0) % 180 != 0
            val list = (1..pages).map { n ->
                val s = sizes[n] ?: one ?: A4
                val swap = if (sizes[n] != null) n in turned else oneTurned
                if (swap) PdfPageSize(s.h, s.w) else s
            }
            return PdfInfo(pages, list, fields)
        }
    }
}

/**
 * WHY A PDF (or one page of it) ISN'T SHOWN — each one a sentence for the
 * person (F1), never a silent blank. The screen picks the acts beside it.
 */
sealed class PdfProblem(message: String) : IOException(message) {
    /** The poppler tools aren't on this computer. */
    class Missing(val tool: String) : PdfProblem("PDF pages are drawn with the system's poppler tools, which aren't installed here ('$tool' wasn't found). Install the package ${PopplerCmd.PACKAGE}, then try again.")
    /** The file wants a password ([wrong]: one was given, and it didn't open it). */
    class Locked(val wrong: Boolean) : PdfProblem(if (wrong) "That password didn't open this PDF." else "This PDF is locked with a password.")
    /** The tool refused the file; [reason] is its own last word on why. */
    class Damaged(val reason: String) : PdfProblem(reason)
    class TimedOut(val seconds: Long) : PdfProblem("it took longer than $seconds seconds and was stopped")
    /** The file itself couldn't be reached (gone, unreadable, too large to copy out of another file). */
    class Unreadable(reason: String) : PdfProblem(reason)
}

/** What a poppler tool wrote on stderr, turned into the one sentence worth showing. */
object PopplerErrors {
    fun needsPassword(stderr: String): Boolean = stderr.contains("Incorrect password", ignoreCase = true)

    private val PREFIX = Regex("""^(Syntax Error|Syntax Warning|Command Line Error|I/O Error|Internal Error|Error)( \(\d+\))?:\s*""")

    /**
     * The tool's own reason: its last "Error" line (the earlier ones lead up
     * to it), without the tool's label; warnings only when there is nothing
     * else. Empty stderr gives [fallback].
     */
    fun reason(stderr: String, fallback: String = "the tool gave no reason"): String {
        val lines = stderr.lines().map { it.trim() }.filter { it.isNotEmpty() }
        val errors = lines.filter { it.contains("Error") }
        val line = errors.lastOrNull() ?: lines.lastOrNull() ?: return fallback
        return PREFIX.replace(line, "").trim().trimEnd('.').ifEmpty { fallback }
    }
}

/**
 * RENDERED PAGES, UP TO A BYTE BOUND: a PDF page at screen size is several
 * megabytes of pixels, so only a few are ever held — the least lately shown
 * go first, and the one just made is never the one dropped. Keyed by page
 * and width: a zoom makes a new picture and the old one waits its turn out.
 */
class PdfPageCache<V : Any>(private val budget: Long, private val cost: (V) -> Long) {
    private val map = LinkedHashMap<Long, V>(16, 0.75f, true)
    var bytes = 0L
        private set
    val size: Int @Synchronized get() = map.size

    private fun key(page: Int, width: Int) = (page.toLong() shl 20) or width.toLong()

    @Synchronized fun get(page: Int, width: Int): V? = map[key(page, width)]

    /** Any picture of [page] at all — shown, a little soft, while a sharper one is made. */
    @Synchronized fun any(page: Int): V? = map.entries.lastOrNull { (it.key shr 20).toInt() == page }?.value

    @Synchronized fun put(page: Int, width: Int, value: V) {
        map.put(key(page, width), value)?.let { bytes -= cost(it) }
        bytes += cost(value)
        val it = map.entries.iterator()
        while (bytes > budget && it.hasNext()) {
            val e = it.next()
            if (e.value === value) continue
            bytes -= cost(e.value); it.remove()
        }
    }

    @Synchronized fun clear() { map.clear(); bytes = 0 }
}

/** How large pages are shown, and at what width they are drawn. */
object PdfZoom {
    enum class Mode { WIDTH, PAGE, CUSTOM }

    const val MIN = 10f
    const val MAX = 800f
    /** Ctrl + and Ctrl − walk these (per cent of the page's real size). */
    val LADDER = listOf(10f, 25f, 33f, 50f, 67f, 75f, 90f, 100f, 110f, 125f, 150f, 175f, 200f, 250f, 300f, 400f, 600f, 800f)

    /** Screen pixels per point at 100%: a point is 1/72 inch, the screen is taken as 96 dots an inch times its [density]. */
    fun actual(density: Float): Float = density * 96f / 72f

    /**
     * Pixels per point: pages as wide as the room ([Mode.WIDTH], by the
     * widest page), one whole page in it ([Mode.PAGE], by the widest and the
     * tallest), or [percent] of real size. [margin]: the room kept clear on
     * each side.
     */
    fun scale(mode: Mode, percent: Float, viewW: Float, viewH: Float, pageW: Float, pageH: Float, density: Float, margin: Float): Float {
        val w = ((viewW - 2 * margin) / pageW.coerceAtLeast(1f))
        val h = ((viewH - 2 * margin) / pageH.coerceAtLeast(1f))
        val s = when (mode) {
            Mode.WIDTH -> w
            Mode.PAGE -> minOf(w, h)
            Mode.CUSTOM -> percent.coerceIn(MIN, MAX) / 100f * actual(density)
        }
        return s.coerceIn(MIN / 100f * actual(density), MAX / 100f * actual(density))
    }

    fun percent(scale: Float, density: Float): Float = scale / actual(density) * 100f

    /** The next step up (or down) the ladder from [percent]; at either end it stays. */
    fun step(percent: Float, up: Boolean): Float =
        if (up) LADDER.firstOrNull { it > percent + 0.5f } ?: MAX else LADDER.lastOrNull { it < percent - 0.5f } ?: MIN

    /**
     * The width a page is DRAWN at to be shown [shownPx] wide: rounded up to
     * a step of [STEP] (so a slow drag of the zoom doesn't draw a new picture
     * at every pixel), never more pixels than [maxPixels] (a page at 800% on
     * a large screen would otherwise be hundreds of megabytes — past that it
     * is drawn smaller and stretched).
     */
    fun renderWidth(shownPx: Float, aspect: Float, maxPixels: Long = MAX_PIXELS): Int {
        val w = (Math.ceil(shownPx.coerceAtLeast(1f) / STEP.toDouble()) * STEP).toInt().coerceAtLeast(STEP)
        val cap = Math.sqrt(maxPixels / aspect.coerceIn(0.05f, 20f).toDouble()).toInt().coerceAtLeast(STEP)
        return minOf(w, cap, 1 shl 14)
    }

    const val STEP = 64
    /** The most pixels one page's picture has (4 bytes each: 80 MB). */
    const val MAX_PIXELS = 20_000_000L
}

/**
 * FIND ACROSS THE DOCUMENT, as bookkeeping: how many times each page holds
 * the words, which match is the current one ("3 of 17, page 5"), and where
 * Next and Previous lead. The pages' words arrive a stretch at a time (find
 * never waits for the whole file), always in page order — so a match's
 * number never changes once given.
 */
object PdfFind {
    /** The words to find, any case, whatever white space lies between them (a line's end on the page is a space to the reader); null = nothing to find. */
    fun pattern(query: String): Regex? {
        val words = query.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (words.isEmpty()) return null
        return Regex(words.joinToString("\\s+") { Regex.escape(it) }, setOf(RegexOption.IGNORE_CASE))
    }

    fun count(text: String, pattern: Regex): Int = pattern.findAll(text).count()

    /** pdftotext's output for [pages] pages: a form feed ends each; a page with no words is an empty string. */
    fun splitPages(out: String, pages: Int): List<String> {
        val parts = out.split('\u000C')
        return (0 until pages).map { parts.getOrNull(it).orEmpty() }
    }

    /** A match's place: its page (0-based) and which of that page's matches it is. */
    data class Place(val page: Int, val nth: Int)

    /** Pages that hold the words, in page order, each with how many times. */
    class Hits(val perPage: List<Pair<Int, Int>> = emptyList()) {
        val total: Int = perPage.sumOf { it.second }
        val pages: Int get() = perPage.size
        fun on(page: Int): Int = perPage.firstOrNull { it.first == page }?.second ?: 0

        /** More pages read: [counts] for pages after every one already here. */
        fun plus(counts: List<Pair<Int, Int>>): Hits = Hits(perPage + counts.filter { it.second > 0 })

        /** Where match [n] (0-based, over the whole document) is. */
        fun at(n: Int): Place? {
            if (n < 0) return null
            var left = n
            for ((page, c) in perPage) { if (left < c) return Place(page, left); left -= c }
            return null
        }

        /** The first match on [page] or after it — where find starts, so it leads on from what is being read; -1 when there is none yet. */
        fun firstFrom(page: Int): Int {
            var n = 0
            for ((p, c) in perPage) { if (p >= page) return n; n += c }
            return -1
        }

        /** Next / previous match from [current], round the ends. */
        fun step(current: Int, forward: Boolean): Int = when {
            total == 0 -> -1
            current < 0 -> if (forward) 0 else total - 1
            forward -> (current + 1) % total
            else -> (current - 1 + total) % total
        }
    }

    /**
     * The find bar's line. [scanned] of [pages] pages read so far; [anyWords]:
     * whether any page read had words at all (a scan has none, and saying
     * "not found" there would blame the search).
     */
    fun label(query: String, hits: Hits, current: Int, scanned: Int, pages: Int, anyWords: Boolean): String {
        if (query.isBlank()) return ""
        val searching = scanned < pages
        val place = hits.at(current)
        return when {
            hits.total == 0 && searching -> "Searching… page $scanned of $pages"
            hits.total == 0 && !anyWords -> "This PDF has no words to search: its pages may be scans"
            hits.total == 0 -> "Not found"
            else -> (if (place != null) "${current + 1} of ${hits.total} · page ${place.page + 1}" else "${hits.total} found") +
                (if (searching) " (still searching: page $scanned of $pages)" else "")
        }
    }

    /** One word on a page with its box, in points from the page's top left. */
    data class Word(val text: String, val x0: Float, val y0: Float, val x1: Float, val y1: Float)

    private val WORD = Regex("""<word xMin="([-\d.]+)" yMin="([-\d.]+)" xMax="([-\d.]+)" yMax="([-\d.]+)">(.*?)</word>""")

    /** The words of `pdftotext -bbox`'s page, in reading order. */
    fun words(xhtml: String): List<Word> = WORD.findAll(xhtml).map { m ->
        val g = m.groupValues
        Word(unescape(g[5]), g[1].toFloat(), g[2].toFloat(), g[3].toFloat(), g[4].toFloat())
    }.toList()

    private fun unescape(s: String): String =
        if ('&' !in s) s else s.replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&apos;", "'").replace("&#39;", "'").replace("&amp;", "&")

    /**
     * Where [query] lies among a page's [words]: for each match, the words it
     * covers (their boxes are what is lit). One word matches inside any word
     * that holds it; several match a run of words — the first ending with the
     * query's first word, the last beginning with its last, those between the
     * same (any case).
     */
    fun boxes(words: List<Word>, query: String): List<List<Word>> {
        val q = query.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (q.isEmpty()) return emptyList()
        if (q.size == 1) return words.filter { it.text.contains(q[0], ignoreCase = true) }.map { listOf(it) }
        val out = ArrayList<List<Word>>()
        var i = 0
        while (i + q.size <= words.size) {
            val run = words.subList(i, i + q.size)
            val hit = run.first().text.endsWith(q.first(), ignoreCase = true) && run.last().text.startsWith(q.last(), ignoreCase = true) &&
                (1 until q.size - 1).all { run[it].text.equals(q[it], ignoreCase = true) }
            if (hit) { out += run.toList(); i += q.size } else i++
        }
        return out
    }
}

/**
 * STARTING A TOOL AND WAITING FOR IT. [exec] blocks (tests, the shared
 * viewer's PdfDoc); [run] is the same for a coroutine, on a small pool of
 * its own — and a run whose asker has gone (the page scrolled away, the
 * zoom changed) is STOPPED: the process is killed, not left drawing a
 * picture nobody will see. Pages are drawn two at a time at most, and words
 * are read on another lane, so a long find never holds up a page.
 */
object PopplerRun {
    class Out(val code: Int, val out: ByteArray, val err: String)

    private fun pool(name: String, threads: Int) = Executors.newFixedThreadPool(threads) { r -> Thread(r, name).apply { isDaemon = true } }
    val pages = pool("euview-pdf-page", 2)
    val words = pool("euview-pdf-words", 2)
    private val watch = Executors.newSingleThreadScheduledExecutor { r -> Thread(r, "euview-pdf-watch").apply { isDaemon = true } }

    /** Whether [tool] can be started here at all (asked once per run of euview and kept, until [forget]). */
    fun has(tool: String): Boolean = found.computeIfAbsent(tool) {
        runCatching { exec(listOf(tool, "-v"), 5_000) }.isSuccess
    }
    /** "Try again" after installing the tools looks afresh. */
    fun forget() = found.clear()
    private val found = ConcurrentHashMap<String, Boolean>()

    /**
     * Runs [args] to its end, at most [timeoutMs]. Throws [PdfProblem.Missing]
     * when the tool isn't installed, [PdfProblem.TimedOut] when it was
     * stopped for taking too long. [started] is handed the process (to stop
     * it from elsewhere).
     */
    fun exec(args: List<String>, timeoutMs: Long, started: (Process) -> Unit = {}): Out {
        val p = try { ProcessBuilder(args).start() }
            catch (e: IOException) {
                // "error=2, No such file or directory": the tool itself is what wasn't found (the PDF is only an argument)
                if (e.message?.contains("error=2") == true) throw PdfProblem.Missing(args.first())
                throw PdfProblem.Unreadable("'${args.first()}' couldn't be started: ${e.message ?: "this computer refused"}")
            }
        started(p)
        runCatching { p.outputStream.close() }
        val timedOut = AtomicBoolean(false)
        val stop = watch.schedule({ timedOut.set(true); p.destroyForcibly() }, timeoutMs, TimeUnit.MILLISECONDS)
        val err = java.io.ByteArrayOutputStream()
        val errReader = Thread({
            runCatching {
                val buf = ByteArray(4096)
                while (true) { val n = p.errorStream.read(buf); if (n < 0) break; if (err.size() < 64 * 1024) synchronized(err) { err.write(buf, 0, n) } }
            }
        }, "euview-pdf-err").apply { isDaemon = true; start() }
        try {
            val out = runCatching { p.inputStream.readBytes() }.getOrDefault(ByteArray(0))
            val code = p.waitFor()
            errReader.join(1_000)
            if (timedOut.get()) throw PdfProblem.TimedOut(timeoutMs / 1000)
            return Out(code, out, synchronized(err) { err.toString(Charsets.UTF_8) })
        } finally {
            stop.cancel(false)
            if (p.isAlive) p.destroyForcibly()
        }
    }

    /** [exec] for a coroutine, [then] made of its output on the pool's thread (a PNG decoded there, never on the UI thread). Cancelling kills the process. */
    suspend fun <T> run(lane: java.util.concurrent.ExecutorService, args: List<String>, timeoutMs: Long, then: (Out) -> T): T =
        suspendCancellableCoroutine { cont ->
            val proc = AtomicReference<Process?>()
            val task = lane.submit {
                if (!cont.isActive) return@submit          // asked for and already given up (a fling past the page): never started
                val r = runCatching { then(exec(args, timeoutMs) { p -> proc.set(p); if (!cont.isActive) p.destroyForcibly() }) }
                if (cont.isActive) cont.resumeWith(r)
            }
            cont.invokeOnCancellation { task.cancel(false); proc.get()?.destroyForcibly() }
        }

    const val INFO_MS = 20_000L
    const val PAGE_MS = 30_000L
    const val TEXT_MS = 30_000L
}

/**
 * AN OPEN PDF: the file poppler reads (the person's own, or a copy euview
 * made of one lying inside an archive or a mail), what pdfinfo said of it,
 * and the password that opened it — kept in memory only, never written.
 * It is ui-core's [PdfDoc] (so the shared PdfView can page it), and for the
 * desktop's own screen the same calls as coroutines that can be cancelled.
 */
class PopplerDoc(val file: File, val info: PdfInfo, internal val password: String?, private val ownCopy: Boolean) : PdfDoc {
    override val pageCount: Int get() = info.pages
    override fun aspect(index: Int): Float = info.size(index).aspect

    private val texts = ConcurrentHashMap<Int, String>()
    private val boxes = ConcurrentHashMap<Int, List<PdfFind.Word>>()

    private fun renderArgs(index: Int, widthPx: Int) = PopplerCmd.render(file, index, widthPx, info.size(index).w, password)

    private fun picture(o: PopplerRun.Out): ImageBitmap {
        check(o, "this page couldn't be drawn")
        if (o.out.isEmpty()) throw PdfProblem.Damaged("the tool drew nothing for this page")
        return try { org.jetbrains.skia.Image.makeFromEncoded(o.out).toComposeImageBitmap() }
            catch (e: Throwable) { throw PdfProblem.Damaged("the page's picture couldn't be read (${e.message ?: e.javaClass.simpleName})") }
    }

    private fun check(o: PopplerRun.Out, fallback: String) {
        if (o.code == 0) return
        if (PopplerErrors.needsPassword(o.err)) throw PdfProblem.Locked(wrong = password != null)
        throw PdfProblem.Damaged(PopplerErrors.reason(o.err, fallback))
    }

    /** Page [index] drawn [widthPx] wide. Throws a [PdfProblem] with the reason; cancelled, the tool is stopped. */
    suspend fun page(index: Int, widthPx: Int): ImageBitmap = PopplerRun.run(PopplerRun.pages, renderArgs(index, widthPx), PopplerRun.PAGE_MS, ::picture)

    /** The words of pages [first]..[last], one string a page (read once, then kept while the file is open). */
    suspend fun texts(first: Int, last: Int): List<String> {
        if ((first..last).all { texts.containsKey(it) }) return (first..last).map { texts[it].orEmpty() }
        return PopplerRun.run(PopplerRun.words, PopplerCmd.text(file, first, last, password), PopplerRun.TEXT_MS) { o ->
            check(o, "its words couldn't be read")
            PdfFind.splitPages(String(o.out, Charsets.UTF_8), last - first + 1).also { list -> list.forEachIndexed { i, t -> texts[first + i] = t } }
        }
    }

    /** Page [index]'s words with their boxes (kept for the pages lately asked). */
    suspend fun words(index: Int): List<PdfFind.Word> = boxes[index] ?: PopplerRun.run(PopplerRun.words, PopplerCmd.words(file, index, password), PopplerRun.TEXT_MS) { o ->
        check(o, "its words couldn't be read")
        PdfFind.words(String(o.out, Charsets.UTF_8)).also { if (boxes.size > 64) boxes.clear(); boxes[index] = it }
    }

    // ── ui-core's PdfDoc: the same, blocking (the shared viewer calls these off the UI thread) ──
    override fun render(index: Int, widthPx: Int): ImageBitmap? = picture(PopplerRun.exec(renderArgs(index, widthPx), PopplerRun.PAGE_MS))
    override fun text(index: Int): String? = texts[index] ?: runCatching {
        val o = PopplerRun.exec(PopplerCmd.text(file, index, index, password), PopplerRun.TEXT_MS)
        check(o, ""); PdfFind.splitPages(String(o.out, Charsets.UTF_8), 1)[0].also { texts[index] = it }
    }.getOrNull()

    /** The lines for Info: what the file says of itself, and what this computer knows of it. Only what is known. */
    fun infoLines(name: String, folder: String?): List<Pair<String, String>> = buildList {
        val f = info.fields
        info.title?.let { add("Title" to it) }
        add("Name" to name)
        f["Author"]?.takeIf { it.isNotBlank() }?.let { add("Author" to it) }
        f["Subject"]?.takeIf { it.isNotBlank() }?.let { add("Subject" to it) }
        add("Pages" to "%,d".format(info.pages))
        val first = info.size(0)
        // (in millimetres too: "595 × 842 points" says A4 to few)
        add("Page size" to String.format(java.util.Locale.ROOT, "%.0f × %.0f mm (%.0f × %.0f points)", first.w * 25.4 / 72, first.h * 25.4 / 72, first.w, first.h) +
            if (info.sizes.any { it != first }) "; not every page is this size" else "")
        add("Size" to humanSize(file.length()))
        folder?.let { add("Folder" to it) }
        f["CreationDate"]?.takeIf { it.isNotBlank() }?.let { add("Created" to it) }
        f["ModDate"]?.takeIf { it.isNotBlank() }?.let { add("Changed" to it) }
        f["Creator"]?.takeIf { it.isNotBlank() }?.let { add("Made with" to it) }
        f["Producer"]?.takeIf { it.isNotBlank() }?.let { add("Written by" to it) }
        f["PDF version"]?.let { add("PDF version" to it) }
        if (info.encrypted) add("Locked" to "Yes: " + (f["Encrypted"]?.removePrefix("yes")?.trim()?.trim('(', ')')?.ifBlank { null } ?: "encrypted"))
    }

    override fun close() { if (ownCopy) runCatching { file.delete() } }

    companion object {
        /**
         * Opens [source] with [password] (null: none tried yet). Blocking.
         * Throws the [PdfProblem] that says why not: the tools missing, a
         * password wanted (or wrong), the file damaged (in pdfinfo's words),
         * or too slow.
         */
        fun open(source: FileSource, password: String?, tmpDir: File): PopplerDoc {
            if (!PopplerRun.has(PopplerCmd.INFO)) throw PdfProblem.Missing(PopplerCmd.INFO)
            if (!PopplerRun.has(PopplerCmd.RENDER)) throw PdfProblem.Missing(PopplerCmd.RENDER)
            val own = source !is PathSource
            val file = if (source is PathSource) source.file else copyOut(source, tmpDir)
            try {
                val o = PopplerRun.exec(PopplerCmd.info(file, password), PopplerRun.INFO_MS)
                if (o.code != 0) {
                    if (PopplerErrors.needsPassword(o.err)) throw PdfProblem.Locked(wrong = password != null)
                    throw PdfProblem.Damaged(PopplerErrors.reason(o.err, "pdfinfo gave no reason"))
                }
                val info = PdfInfo.parse(String(o.out, Charsets.UTF_8))
                if (info.pages <= 0) throw PdfProblem.Damaged("it has no pages")
                return PopplerDoc(file, info, password, own)
            } catch (e: Throwable) {
                if (own) runCatching { file.delete() }
                throw e
            }
        }

        /** A PDF lying inside another file has no path for poppler to read: its bytes are copied into euview's own folder, and removed when it closes. */
        private fun copyOut(source: FileSource, tmpDir: File): File {
            val bytes = try { source.read(FileLimits.DOC_BYTES + 1) } catch (e: Exception) { throw PdfProblem.Unreadable("it couldn't be read out of the file it lies in: ${e.message ?: "no reason given"}") }
            if (bytes.size > FileLimits.DOC_BYTES) throw PdfProblem.Unreadable("it is too large to open from inside another file (over ${humanSize(FileLimits.DOC_BYTES.toLong())}). Its ⋮ › Save a copy… puts it in a folder, to open from there")
            return try {
                tmpDir.mkdirs()
                File.createTempFile("inner-", ".pdf", tmpDir).also { it.writeBytes(bytes) }
            } catch (e: IOException) { throw PdfProblem.Unreadable("euview couldn't write its working copy in ${tmpDir.path}: ${e.message ?: "the folder can't be written"}") }
        }

        /** Working copies left by a run that was killed: cleared as euview starts (a day's grace, in case a second copy of euview runs). */
        fun prune(tmpDir: File, now: Long = System.currentTimeMillis()) {
            tmpDir.listFiles()?.forEach { f -> if (f.isFile && now - f.lastModified() > 24 * 3600_000L) runCatching { f.delete() } }
        }
    }
}

/**
 * WHERE THE PERSON GOT TO IN A FILE (a PDF's page), kept on this computer
 * between runs — the phone's resume. One small JSON file; the files least
 * lately read fall off past [cap]. Only while "Remember the files I open"
 * is on ([enabled]): a remembered page is a record of a file opened.
 */
class DeskResume(private val file: File, private val cap: Int = 400, private val enabled: () -> Boolean = { true }, private val clock: () -> Long = System::currentTimeMillis) : ResumeStore {
    private class At(val value: Long, val at: Long)
    private var map: HashMap<String, At>? = null

    private fun key(source: FileSource, what: String): String? = (source as? PathSource)?.let { what + "\t" + it.path }

    @Synchronized private fun loaded(): HashMap<String, At> = map ?: HashMap<String, At>().also { m ->
        runCatching {
            val a = JSONArray(file.takeIf { it.isFile }?.readText() ?: return@runCatching)
            for (i in 0 until a.length()) { val o = a.optJSONObject(i) ?: continue; val k = o.optString("key"); if (k.isNotEmpty()) m[k] = At(o.optLong("value"), o.optLong("at")) }
        }
        map = m
    }

    @Synchronized override fun load(source: FileSource, what: String): Long? = if (!enabled()) null else key(source, what)?.let { loaded()[it]?.value }

    /** Blocking (a small file written whole): called off the UI thread. A folder that can't be written only means the page isn't remembered. */
    @Synchronized override fun save(source: FileSource, what: String, value: Long?) {
        if (!enabled()) return
        val k = key(source, what) ?: return
        val m = loaded()
        if (value == null) { if (m.remove(k) == null) return } else { if (m[k]?.value == value) return; m[k] = At(value, clock()) }
        if (m.size > cap) m.entries.sortedBy { it.value.at }.take(m.size - cap).forEach { m.remove(it.key) }
        write(m)
    }

    /** A file taken off Recent takes its remembered place with it. */
    @Synchronized fun forget(path: String) {
        val m = loaded()
        if (m.keys.removeAll { it.substringAfter('\t') == path }) write(m)
    }

    @Synchronized fun clear() { map = HashMap(); runCatching { file.delete() } }

    private fun write(m: Map<String, At>) {
        runCatching {
            file.absoluteFile.parentFile?.mkdirs()
            com.eumeter.common.SafeFile.writeText(file, JSONArray().apply { m.forEach { (k, v) -> put(JSONObject().put("key", k).put("value", v.value).put("at", v.at)) } }.toString())
        }
    }
}
