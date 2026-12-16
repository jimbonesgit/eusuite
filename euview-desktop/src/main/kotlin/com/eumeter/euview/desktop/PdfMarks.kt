package com.eumeter.euview.desktop

import com.eumeter.ui.files.humanSize
import org.apache.pdfbox.Loader
import org.apache.pdfbox.cos.COSArray
import org.apache.pdfbox.cos.COSBase
import org.apache.pdfbox.cos.COSDictionary
import org.apache.pdfbox.cos.COSFloat
import org.apache.pdfbox.cos.COSName
import org.apache.pdfbox.cos.COSObject
import org.apache.pdfbox.pdmodel.PDDocument
import org.apache.pdfbox.pdmodel.PDPage
import org.apache.pdfbox.pdmodel.PDPageContentStream
import org.apache.pdfbox.pdmodel.PDResources
import org.apache.pdfbox.pdmodel.common.PDRectangle
import org.apache.pdfbox.pdmodel.graphics.blend.BlendMode
import org.apache.pdfbox.pdmodel.graphics.form.PDFormXObject
import org.apache.pdfbox.pdmodel.graphics.form.PDTransparencyGroupAttributes
import org.apache.pdfbox.pdmodel.graphics.image.JPEGFactory
import org.apache.pdfbox.pdmodel.graphics.image.LosslessFactory
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject
import org.apache.pdfbox.pdmodel.graphics.state.PDExtendedGraphicsState
import org.apache.pdfbox.pdmodel.interactive.annotation.PDAppearanceDictionary
import org.apache.pdfbox.pdmodel.interactive.annotation.PDAppearanceStream
import org.apache.pdfbox.util.Matrix
import org.json.JSONArray
import org.json.JSONObject
import java.awt.Color
import java.awt.Font
import java.awt.Shape
import java.awt.font.FontRenderContext
import java.awt.font.TextLayout
import java.awt.geom.AffineTransform
import java.awt.geom.Path2D
import java.awt.geom.PathIterator
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.util.Calendar
import java.util.UUID
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

// ── what is put on a page ───────────────────────────────────────────────────
// Everything here is in POINTS FROM THE SHOWN PAGE'S TOP LEFT (turned pages as they are read), the same measure
// poppler gives word boxes in. Only PdfMarkWriter knows the file's own directions.

data class PdfSpot(val x: Float, val y: Float)

data class PdfBox(val x0: Float, val y0: Float, val x1: Float, val y1: Float) {
    val w: Float get() = x1 - x0
    val h: Float get() = y1 - y0
    fun holds(x: Float, y: Float, slack: Float = 0f) = x >= x0 - slack && x <= x1 + slack && y >= y0 - slack && y <= y1 + slack

    companion object {
        fun of(a: PdfSpot, b: PdfSpot) = PdfBox(min(a.x, b.x), min(a.y, b.y), max(a.x, b.x), max(a.y, b.y))
    }
}

/** One annotation not saved yet. [rgb] is 0xRRGGBB. */
sealed class PdfMark {
    abstract val id: String
    abstract val page: Int
    abstract val box: PdfBox

    data class Highlight(override val id: String, override val page: Int, val lines: List<PdfBox>, val rgb: Int) : PdfMark() {
        override val box get() = PdfBox(lines.minOf { it.x0 }, lines.minOf { it.y0 }, lines.maxOf { it.x1 }, lines.maxOf { it.y1 })
    }

    data class Ink(override val id: String, override val page: Int, val points: List<PdfSpot>, val rgb: Int, val width: Float) : PdfMark() {
        override val box get() = (width / 2 + 1).let { e -> PdfBox(points.minOf { it.x } - e, points.minOf { it.y } - e, points.maxOf { it.x } + e, points.maxOf { it.y } + e) }
    }

    data class Text(override val id: String, override val page: Int, val at: PdfSpot, val text: String, val rgb: Int, val size: Float) : PdfMark() {
        override val box get() = PdfWords.measure(text, size).let { (w, h) -> PdfBox(at.x, at.y, at.x + w, at.y + h) }
    }

    class Picture(override val id: String, override val page: Int, override val box: PdfBox, val bytes: ByteArray) : PdfMark() {
        fun at(b: PdfBox) = Picture(id, page, b, bytes)
        override fun equals(other: Any?) = other is Picture && other.id == id && other.page == page && other.box == box
        override fun hashCode() = id.hashCode() * 31 + box.hashCode()
    }

    /** Whether a press at ([x], [y]) is on it. */
    fun under(x: Float, y: Float): Boolean = when (this) {
        is Highlight -> lines.any { it.holds(x, y, 1f) }
        is Ink -> {
            val r = width / 2 + 4
            if (points.size == 1) near(points[0], points[0], x, y, r) else points.zipWithNext().any { (a, b) -> near(a, b, x, y, r) }
        }
        is Text -> box.holds(x, y, 3f)
        is Picture -> box.holds(x, y)
    }

    private fun near(a: PdfSpot, b: PdfSpot, x: Float, y: Float, r: Float): Boolean {
        val dx = b.x - a.x; val dy = b.y - a.y
        val len = dx * dx + dy * dy
        val t = if (len == 0f) 0f else (((x - a.x) * dx + (y - a.y) * dy) / len).coerceIn(0f, 1f)
        val ex = a.x + t * dx - x; val ey = a.y + t * dy - y
        return ex * ex + ey * ey <= r * r
    }

    companion object { fun newId(): String = UUID.randomUUID().toString() }
}

/** An annotation the file already holds, of a kind that can be taken off a page ([kind] is the PDF's own word for it). */
data class PdfHeld(val page: Int, val kind: String, val box: PdfBox, internal val rect: List<Float>)

/** All that has been done since the file was last saved. */
data class PdfChanges(val marks: List<PdfMark> = emptyList(), val removed: List<PdfHeld> = emptyList()) {
    val isEmpty: Boolean get() = marks.isEmpty() && removed.isEmpty()
}

// ── which words a drag goes over ────────────────────────────────────────────

object PdfPick {
    /** The word at [p], or null: between lines and in the margins there is none. */
    fun at(words: List<PdfFind.Word>, p: PdfSpot, slack: Float = 2f): Int =
        words.indexOfFirst { p.x >= it.x0 - slack && p.x <= it.x1 + slack && p.y >= it.y0 - slack && p.y <= it.y1 + slack }

    /** The word nearest [p] (a line's worth of height counts for more than a word's worth of width). */
    private fun nearest(words: List<PdfFind.Word>, p: PdfSpot): Int = words.indices.minByOrNull { i ->
        val w = words[i]
        val dx = max(0f, max(w.x0 - p.x, p.x - w.x1)); val dy = max(0f, max(w.y0 - p.y, p.y - w.y1))
        dx * dx + 9 * dy * dy
    } ?: -1

    /**
     * What a drag from [from] to [to] highlights. Begun on a word: every word
     * between the two in the order the page is read, one box a line. Begun
     * elsewhere (a scan, a figure, a margin): the rectangle dragged.
     */
    fun lines(words: List<PdfFind.Word>, from: PdfSpot, to: PdfSpot): List<PdfBox> {
        val a = at(words, from)
        if (a < 0) return PdfBox.of(from, to).takeIf { it.w >= 2f && it.h >= 2f }?.let(::listOf) ?: emptyList()
        val b = nearest(words, to)
        val out = ArrayList<PdfBox>()
        for (i in min(a, b)..max(a, b)) {
            val w = words[i]
            if (w.x1 <= w.x0 || w.y1 <= w.y0) continue
            val last = out.lastOrNull()
            val overlap = if (last == null) 0f else min(last.y1, w.y1) - max(last.y0, w.y0)
            if (last != null && overlap > 0.5f * min(last.h, w.y1 - w.y0) && w.x0 >= last.x0 && w.x0 - last.x1 < 3 * (w.y1 - w.y0))
                out[out.size - 1] = PdfBox(last.x0, min(last.y0, w.y0), max(last.x1, w.x1), max(last.y1, w.y1))
            else out += PdfBox(w.x0, w.y0, w.x1, w.y1)
        }
        return out
    }
}

// ── shapes shared by the screen and the file, so what is seen is what is saved ──

object PdfInk {
    /** A stroke through [points], its corners rounded off; one point is a dot. */
    fun path(points: List<PdfSpot>): Path2D.Float = Path2D.Float().apply {
        if (points.isEmpty()) return@apply
        moveTo(points[0].x, points[0].y)
        if (points.size < 3) { points.last().let { lineTo(it.x, it.y) }; return@apply }
        for (i in 1 until points.size - 1) {
            val p = points[i]; val n = points[i + 1]
            quadTo(p.x, p.y, (p.x + n.x) / 2, (p.y + n.y) / 2)
        }
        points.last().let { lineTo(it.x, it.y) }
    }
}

/**
 * WORDS WRITTEN ON A PAGE, AS OUTLINES. A PDF's own plain fonts know only
 * Western letters; drawing each letter's shape instead writes every script
 * this computer has a font for, looks the same in every reader, and needs no
 * font put into the file. The words themselves go into the annotation too,
 * so another program still finds and edits them.
 */
object PdfWords {
    private val frc = FontRenderContext(null, true, true)
    private fun font(size: Float) = Font(Font.SANS_SERIF, Font.PLAIN, 1).deriveFont(size)
    private fun lines(text: String) = text.replace("\r\n", "\n").replace("\t", "    ").split('\n')
    private fun lineHeight(size: Float) = size * 1.3f

    fun measure(text: String, size: Float): Pair<Float, Float> {
        val ls = lines(text)
        val w = ls.maxOf { if (it.isEmpty()) 0f else TextLayout(it, font(size), frc).advance }
        return max(w, size / 2) to ls.size * lineHeight(size)
    }

    /** The outline of [text], its top left at 0,0, y downwards. */
    fun outline(text: String, size: Float): Path2D.Float = Path2D.Float(Path2D.WIND_NON_ZERO).apply {
        lines(text).forEachIndexed { i, l ->
            if (l.isNotEmpty()) append(TextLayout(l, font(size), frc).getOutline(AffineTransform.getTranslateInstance(0.0, (i * lineHeight(size) + size).toDouble())), false)
        }
    }

    /** The first character no font here can draw, or null. (Joiners and variation signs draw nothing and are no loss.) */
    fun undrawable(text: String): String? {
        val f = font(12f)
        var i = 0
        while (i < text.length) {
            val c = text.codePointAt(i)
            val silent = Character.getType(c) == Character.FORMAT.toInt() || c in 0xFE00..0xFE0F || Character.isISOControl(c)
            if (!silent && !f.canDisplay(c)) return String(Character.toChars(c))
            i += Character.charCount(c)
        }
        return null
    }
}

// ── parked while unsaved ────────────────────────────────────────────────────

object PdfMarksJson {
    fun write(c: PdfChanges, fileSize: Long): ByteArray = JSONObject().put("v", 1).put("size", fileSize)
        .put("marks", JSONArray().apply { c.marks.forEach { put(one(it)) } })
        .put("removed", JSONArray().apply { c.removed.forEach { put(JSONObject().put("page", it.page).put("kind", it.kind).put("box", box(it.box)).put("rect", JSONArray(it.rect))) } })
        .toString().toByteArray(Charsets.UTF_8)

    private fun box(b: PdfBox) = JSONArray(listOf(b.x0, b.y0, b.x1, b.y1))
    private fun box(a: JSONArray) = PdfBox(a.getFloat(0), a.getFloat(1), a.getFloat(2), a.getFloat(3))

    private fun one(m: PdfMark): JSONObject = JSONObject().put("id", m.id).put("page", m.page).apply {
        when (m) {
            is PdfMark.Highlight -> put("is", "highlight").put("rgb", m.rgb).put("lines", JSONArray().apply { m.lines.forEach { put(box(it)) } })
            is PdfMark.Ink -> put("is", "ink").put("rgb", m.rgb).put("width", m.width).put("points", JSONArray().apply { m.points.forEach { put(it.x); put(it.y) } })
            is PdfMark.Text -> put("is", "text").put("rgb", m.rgb).put("size", m.size).put("x", m.at.x).put("y", m.at.y).put("text", m.text)
            is PdfMark.Picture -> put("is", "picture").put("box", box(m.box)).put("bytes", java.util.Base64.getEncoder().encodeToString(m.bytes))
        }
    }

    /** What was parked, or null when it can't be read or belongs to a file of another size: marks put on a changed file could land anywhere. */
    fun read(bytes: ByteArray, fileSize: Long): PdfChanges? = runCatching {
        val o = JSONObject(String(bytes, Charsets.UTF_8))
        if (o.getLong("size") != fileSize) return null
        fun <T> JSONArray.all(f: (JSONObject) -> T) = (0 until length()).map { f(getJSONObject(it)) }
        PdfChanges(
            o.getJSONArray("marks").all { m ->
                val id = m.getString("id"); val page = m.getInt("page")
                when (m.getString("is")) {
                    "highlight" -> PdfMark.Highlight(id, page, m.getJSONArray("lines").let { a -> (0 until a.length()).map { box(a.getJSONArray(it)) } }, m.getInt("rgb"))
                    "ink" -> PdfMark.Ink(id, page, m.getJSONArray("points").let { a -> (0 until a.length() / 2).map { PdfSpot(a.getFloat(2 * it), a.getFloat(2 * it + 1)) } }, m.getInt("rgb"), m.getFloat("width"))
                    "text" -> PdfMark.Text(id, page, PdfSpot(m.getFloat("x"), m.getFloat("y")), m.getString("text"), m.getInt("rgb"), m.getFloat("size"))
                    else -> PdfMark.Picture(id, page, box(m.getJSONArray("box")), java.util.Base64.getDecoder().decode(m.getString("bytes")))
                }
            },
            o.getJSONArray("removed").all { r -> PdfHeld(r.getInt("page"), r.getString("kind"), box(r.getJSONArray("box")), r.getJSONArray("rect").let { a -> (0 until a.length()).map { a.getFloat(it) } }) },
        )
    }.getOrNull()
}

// ── into the file ───────────────────────────────────────────────────────────

/**
 * ANNOTATIONS WRITTEN INTO THE PDF ITSELF, as the phone does it: the file as
 * it was, byte for byte, with the changes appended (an incremental update),
 * so a signed PDF keeps its signed part and every other program finds
 * ordinary PDF annotations: Highlight, Ink, FreeText, Stamp.
 */
object PdfMarkWriter {
    /** Kinds that are somebody's annotation; links and form fields are the document's own and stay. */
    private val KINDS = setOf("Highlight", "Underline", "StrikeOut", "Squiggly", "Ink", "FreeText", "Text", "Stamp", "Square", "Circle", "Line", "Polygon", "PolyLine", "Caret")

    private class Look(val page: PDPage, size: PdfPageSize) {
        val crop: PDRectangle = page.cropBox
        val turn: Int = ((page.rotation % 360) + 360) % 360
        // (poppler's point and the file's differ where a page declares its own unit)
        private val k: Float = (if (turn % 180 == 0) crop.width else crop.height) / size.w

        fun toFile(x: Float, y: Float): PdfSpot {
            val a = x * k; val b = y * k
            return when (turn) {
                90 -> PdfSpot(crop.lowerLeftX + b, crop.lowerLeftY + a)
                180 -> PdfSpot(crop.upperRightX - a, crop.lowerLeftY + b)
                270 -> PdfSpot(crop.upperRightX - b, crop.upperRightY - a)
                else -> PdfSpot(crop.lowerLeftX + a, crop.upperRightY - b)
            }
        }

        fun toShown(x: Float, y: Float): PdfSpot = when (turn) {
            90 -> PdfSpot((y - crop.lowerLeftY) / k, (x - crop.lowerLeftX) / k)
            180 -> PdfSpot((crop.upperRightX - x) / k, (y - crop.lowerLeftY) / k)
            270 -> PdfSpot((crop.upperRightY - y) / k, (crop.upperRightX - x) / k)
            else -> PdfSpot((x - crop.lowerLeftX) / k, (crop.upperRightY - y) / k)
        }

        fun toFile(b: PdfBox): PdfBox = PdfBox.of(toFile(b.x0, b.y0), toFile(b.x1, b.y1))
        fun length(v: Float) = v * k
        /** Shown points to the file's, as one transform. */
        val transform: AffineTransform get() {
            val o = toFile(0f, 0f); val i = toFile(1f, 0f); val j = toFile(0f, 1f)
            return AffineTransform(i.x - o.x, i.y - o.y, j.x - o.x, j.y - o.y, o.x, o.y)
        }
    }

    private fun load(file: File, password: String?): PDDocument =
        try { if (password.isNullOrEmpty()) Loader.loadPDF(file) else Loader.loadPDF(file, password) }
        catch (e: IOException) { throw IOException("it couldn't be read to write into it: ${e.message ?: "no reason given"}", e) }

    /** The annotations [file] holds that can be taken off. */
    fun held(file: File, info: PdfInfo, password: String?): List<PdfHeld> = load(file, password).use { doc ->
        (0 until doc.numberOfPages).flatMap { p ->
            val look = Look(doc.getPage(p), info.size(p))
            annotations(doc.getPage(p)).mapNotNull { a -> held(a, p, look) }
        }
    }

    private fun annotations(page: PDPage): List<COSBase> =
        (page.cosObject.getDictionaryObject(COSName.ANNOTS) as? COSArray)?.let { a -> (0 until a.size()).mapNotNull { a.get(it) } } ?: emptyList()

    private fun dict(b: COSBase): COSDictionary? = (if (b is COSObject) b.`object` else b) as? COSDictionary

    private fun held(b: COSBase, page: Int, look: Look): PdfHeld? {
        val d = dict(b) ?: return null
        val kind = d.getNameAsString(COSName.SUBTYPE) ?: return null
        if (kind !in KINDS) return null
        val r = (d.getDictionaryObject(COSName.RECT) as? COSArray)?.toFloatArray()?.takeIf { it.size == 4 } ?: return null
        return PdfHeld(page, kind, PdfBox.of(look.toShown(r[0], r[1]), look.toShown(r[2], r[3])), r.toList())
    }

    /**
     * [file] with [changes] in it. Blocking. Throws with the middle of a
     * sentence ("…: <reason>") when it can't be done; nothing is written to
     * [file] itself.
     */
    fun write(file: File, info: PdfInfo, password: String?, changes: PdfChanges): ByteArray = load(file, password).use { doc ->
        val pages = (changes.marks.map { it.page } + changes.removed.map { it.page }).toSortedSet()
        if (pages.isNotEmpty() && pages.last() >= doc.numberOfPages) throw IOException("the file has changed since it was opened and no longer has page ${pages.last() + 1}")
        for (p in pages) {
            val page = doc.getPage(p)
            val look = Look(page, info.size(p))
            val gone = changes.removed.filterTo(ArrayList()) { it.page == p }
            val popups = HashSet<COSDictionary>()
            val out = COSArray()
            val kept = ArrayList<COSBase>()
            for (a in annotations(page)) {
                val h = held(a, p, look)
                val match = if (h == null) -1 else gone.indexOfFirst { it.kind == h.kind && it.rect.zip(h.rect).all { (x, y) -> abs(x - y) < 0.01f } }
                if (match < 0) kept += a
                else { gone.removeAt(match); (dict(a)!!.getDictionaryObject(COSName.POPUP) as? COSDictionary)?.let { popups += it } }
            }
            kept.forEach { if (dict(it) !in popups) out.add(it) }
            for (m in changes.marks) if (m.page == p) out.add(annotation(doc, page, look, m))
            page.cosObject.setItem(COSName.ANNOTS, out)
            page.cosObject.isNeedToBeUpdated = true
        }
        ByteArrayOutputStream((file.length() + 64 * 1024).coerceAtMost(Int.MAX_VALUE / 2L).toInt()).also { doc.saveIncremental(it) }.toByteArray()
    }

    private fun annotation(doc: PDDocument, page: PDPage, look: Look, m: PdfMark): COSDictionary {
        val d = COSDictionary()
        d.setItem(COSName.TYPE, COSName.ANNOT)
        d.setItem(COSName.P, page)
        d.setInt(COSName.F, 4)                                            // printed with the page
        d.setString(COSName.NM, m.id)
        d.setDate(COSName.CREATION_DATE, Calendar.getInstance()); d.setDate(COSName.M, Calendar.getInstance())
        val rect = look.toFile(m.box).let { PDRectangle(it.x0, it.y0, it.w, it.h) }
        d.setItem(COSName.RECT, rect)
        val form = PDAppearanceStream(doc).apply { resources = PDResources() }
        when (m) {
            is PdfMark.Highlight -> {
                d.setItem(COSName.SUBTYPE, COSName.getPDFName("Highlight"))
                d.setItem(COSName.C, colour(m.rgb))
                // each line's corners in the order other programs expect: top left, top right, bottom left, bottom right, AS READ
                d.setItem(COSName.getPDFName("QuadPoints"), COSArray().apply {
                    m.lines.forEach { l -> listOf(l.x0 to l.y0, l.x1 to l.y0, l.x0 to l.y1, l.x1 to l.y1).forEach { (x, y) -> look.toFile(x, y).let { add(COSFloat(it.x)); add(COSFloat(it.y)) } } }
                })
                form.bBox = rect
                form.setGroup()
                draw(doc, form) { cs ->
                    cs.setGraphicsStateParameters(PDExtendedGraphicsState().apply { blendMode = BlendMode.MULTIPLY })
                    cs.setNonStrokingColor(Color(m.rgb))
                    m.lines.forEach { l -> look.toFile(l).let { cs.addRect(it.x0, it.y0, it.w, it.h) } }
                    cs.fill()
                }
            }
            is PdfMark.Ink -> {
                d.setItem(COSName.SUBTYPE, COSName.getPDFName("Ink"))
                d.setItem(COSName.C, colour(m.rgb))
                d.setItem(COSName.getPDFName("InkList"), COSArray().apply { add(COSArray().apply { m.points.forEach { p -> look.toFile(p.x, p.y).let { add(COSFloat(it.x)); add(COSFloat(it.y)) } } }) })
                d.setItem(COSName.BS, COSDictionary().apply { setFloat(COSName.W, look.length(m.width)); setItem(COSName.S, COSName.S) })
                form.bBox = rect
                draw(doc, form) { cs ->
                    cs.setStrokingColor(Color(m.rgb)); cs.setLineWidth(look.length(m.width)); cs.setLineCapStyle(1); cs.setLineJoinStyle(1)
                    trace(cs, look.transform.createTransformedShape(PdfInk.path(m.points))); cs.stroke()
                }
            }
            is PdfMark.Text -> {
                d.setItem(COSName.SUBTYPE, COSName.getPDFName("FreeText"))
                d.setString(COSName.CONTENTS, m.text.replace("\r\n", "\n").replace('\n', '\r'))
                val c = Color(m.rgb)
                d.setString(COSName.DA, "/Helv ${num(look.length(m.size))} Tf ${num(c.red / 255f)} ${num(c.green / 255f)} ${num(c.blue / 255f)} rg")
                d.setItem(COSName.BS, COSDictionary().apply { setInt(COSName.W, 0) })
                d.setInt(COSName.Q, 0)
                upright(d, form, look, m.box) { cs, w, h ->
                    cs.setNonStrokingColor(c)
                    val k = look.length(1f).toDouble()
                    trace(cs, AffineTransform(k, 0.0, 0.0, -k, 0.0, h.toDouble()).createTransformedShape(PdfWords.outline(m.text, m.size))); cs.fill()
                }.also { draw(doc, form, it) }
            }
            is PdfMark.Picture -> {
                d.setItem(COSName.SUBTYPE, COSName.getPDFName("Stamp"))
                val img = image(doc, m.bytes)
                upright(d, form, look, m.box) { cs, w, h -> cs.drawImage(img, 0f, 0f, w, h) }.also { draw(doc, form, it) }
            }
        }
        d.setItem(COSName.AP, PDAppearanceDictionary().apply { setNormalAppearance(form) })
        return d
    }

    /** Lays [form] out as the page is READ (width across, height up), and turns it to lie so on a turned page. */
    private fun upright(d: COSDictionary, form: PDAppearanceStream, look: Look, b: PdfBox, paint: (PDPageContentStream, Float, Float) -> Unit): (PDPageContentStream) -> Unit {
        val w = look.length(b.w); val h = look.length(b.h)
        form.bBox = PDRectangle(w, h)
        if (look.turn != 0) {
            form.setMatrix(AffineTransform.getQuadrantRotateInstance(look.turn / 90))
            d.setInt(COSName.ROTATE, look.turn)
        }
        return { cs -> paint(cs, w, h) }
    }

    private fun PDFormXObject.setGroup() {
        cosObject.setItem(COSName.GROUP, PDTransparencyGroupAttributes().cosObject.apply { setItem(COSName.TYPE, COSName.GROUP) })
    }

    private fun draw(doc: PDDocument, form: PDAppearanceStream, paint: (PDPageContentStream) -> Unit) = PDPageContentStream(doc, form).use(paint)

    private fun trace(cs: PDPageContentStream, s: Shape) {
        val it = s.getPathIterator(null)
        val c = FloatArray(6)
        var x = 0f; var y = 0f
        while (!it.isDone) {
            when (it.currentSegment(c)) {
                PathIterator.SEG_MOVETO -> { cs.moveTo(c[0], c[1]); x = c[0]; y = c[1] }
                PathIterator.SEG_LINETO -> { cs.lineTo(c[0], c[1]); x = c[0]; y = c[1] }
                PathIterator.SEG_QUADTO -> {
                    cs.curveTo(x + (c[0] - x) * 2 / 3, y + (c[1] - y) * 2 / 3, c[2] + (c[0] - c[2]) * 2 / 3, c[3] + (c[1] - c[3]) * 2 / 3, c[2], c[3])
                    x = c[2]; y = c[3]
                }
                PathIterator.SEG_CUBICTO -> { cs.curveTo(c[0], c[1], c[2], c[3], c[4], c[5]); x = c[4]; y = c[5] }
                PathIterator.SEG_CLOSE -> cs.closePath()
            }
            it.next()
        }
    }

    /** A photo goes in as the camera made it; a turned one, or any other kind, as its pixels. */
    private fun image(doc: PDDocument, bytes: ByteArray): PDImageXObject {
        val jpeg = bytes.size > 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xD8.toByte()
        if (jpeg && Exif.read(bytes).orientation == 1) runCatching { return JPEGFactory.createFromByteArray(doc, bytes) }
        val b = DeskImages.decode(bytes) ?: throw IOException("the picture put on a page can no longer be read")
        return LosslessFactory.createFromImage(doc, b.toAwt())
    }

    private fun androidx.compose.ui.graphics.ImageBitmap.toAwt(): java.awt.image.BufferedImage {
        val px = IntArray(width * height); readPixels(px)
        return java.awt.image.BufferedImage(width, height, java.awt.image.BufferedImage.TYPE_INT_ARGB).also { it.setRGB(0, 0, width, height, px, 0, width) }
    }

    private fun colour(rgb: Int) = COSArray().apply { val c = Color(rgb); add(COSFloat(c.red / 255f)); add(COSFloat(c.green / 255f)); add(COSFloat(c.blue / 255f)) }
    private fun num(v: Float) = String.format(java.util.Locale.ROOT, "%.3f", v)

    /**
     * The bytes [write] made, OPENED ONCE by the tool that draws pages before
     * they may take the file's place: the same number of pages, or it throws
     * and the file stays as it was.
     */
    fun proven(bytes: ByteArray, info: PdfInfo, password: String?, tmpDir: File): ByteArray {
        tmpDir.mkdirs()
        val f = File.createTempFile("inner-", ".pdf", tmpDir)
        try {
            f.writeBytes(bytes)
            val o = PopplerRun.exec(PopplerCmd.info(f, password), PopplerRun.INFO_MS)
            if (o.code != 0) throw IOException("the PDF it made (${humanSize(bytes.size.toLong())}) doesn't open: ${PopplerErrors.reason(o.err)}")
            val n = PdfInfo.parse(String(o.out, Charsets.UTF_8)).pages
            if (n != info.pages) throw IOException("the PDF it made has $n pages and this one ${info.pages}")
            return bytes
        } finally { f.delete() }
    }
}
