package com.eumeter.eubooks.desktop

import com.eumeter.eubooks.core.BookException
import com.eumeter.eubooks.core.Glyph
import com.eumeter.eubooks.PagePainter
import com.eumeter.eubooks.core.PdfFace
import com.eumeter.eubooks.core.PdfImage
import com.eumeter.eubooks.core.PdfInk
import com.eumeter.eubooks.core.PdfLink
import com.eumeter.eubooks.core.PdfMark
import com.eumeter.eubooks.core.PdfOpener
import com.eumeter.eubooks.core.PdfPage
import com.eumeter.eubooks.core.PdfSource
import com.eumeter.eubooks.core.PdfStroke
import com.eumeter.eubooks.core.filled
import com.eumeter.eubooks.core.saidText
import org.apache.pdfbox.Loader
import org.apache.pdfbox.contentstream.operator.Operator
import org.apache.pdfbox.cos.COSBase
import org.apache.pdfbox.cos.COSDictionary
import org.apache.pdfbox.cos.COSName
import org.apache.pdfbox.cos.COSNumber
import org.apache.pdfbox.pdmodel.PDDocument
import org.apache.pdfbox.pdmodel.PDPage
import org.apache.pdfbox.pdmodel.encryption.InvalidPasswordException
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject
import org.apache.pdfbox.pdmodel.interactive.action.PDActionGoTo
import org.apache.pdfbox.pdmodel.interactive.action.PDActionURI
import org.apache.pdfbox.pdmodel.interactive.annotation.PDAnnotationLink
import org.apache.pdfbox.pdmodel.interactive.documentnavigation.destination.PDDestination
import org.apache.pdfbox.pdmodel.interactive.documentnavigation.destination.PDNamedDestination
import org.apache.pdfbox.pdmodel.interactive.documentnavigation.destination.PDPageDestination
import org.apache.pdfbox.pdmodel.interactive.documentnavigation.destination.PDPageFitWidthDestination
import org.apache.pdfbox.pdmodel.interactive.documentnavigation.destination.PDPageXYZDestination
import org.apache.pdfbox.pdmodel.interactive.documentnavigation.outline.PDOutlineItem
import org.apache.pdfbox.rendering.PDFRenderer
import org.apache.pdfbox.text.PDFTextStripper
import org.apache.pdfbox.text.TextPosition
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.graphics.asSkiaBitmap
import java.awt.Color
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.io.File
import javax.imageio.IIOImage
import javax.imageio.ImageIO
import javax.imageio.ImageWriteParam
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** The computer's PDF library (Apache PDFBox) as the core asks for one. The phone's twin: eubooks/…/PdfPhone.kt. */
val DeskPdf = PdfOpener { file -> DeskPdfSource(file) }

private class At(val dir: Int, val g: Glyph, /** Where it stands in the page's own space, from its corner. */ val x: Float, val y: Float)

private class DeskPdfSource(file: File) : PdfSource, PagePainter {
    private val doc: PDDocument = try { Loader.loadPDF(file) } catch (e: InvalidPasswordException) { throw BookException("This PDF is locked with a password. eubooks opens it once it is saved without one.") }
        catch (e: Exception) { throw BookException("This PDF could not be opened: it may be damaged, or made in a way eubooks doesn't know.") }
    private val renderer by lazy { PDFRenderer(doc).apply { isSubsamplingAllowed = true } }
    override val pageCount: Int = doc.numberOfPages
    /** (Asked for once: the library then draws the fields whose looks the file leaves to the program that shows it.) */
    init { runCatching { doc.documentCatalog.acroForm } }
    override val title get() = doc.documentInformation?.title.orEmpty()
    override val author get() = doc.documentInformation?.author.orEmpty()
    override val language get() = doc.documentCatalog?.language.orEmpty()

    override val outline: List<PdfMark> by lazy {
        val out = ArrayList<PdfMark>()
        fun walk(i: PDOutlineItem, depth: Int) {
            if (out.size > 5000 || depth > 8) return
            runCatching {
                val page = i.findDestinationPage(doc)
                val n = if (page == null) -1 else doc.pages.indexOf(page)
                val d = i.destination ?: (i.action as? PDActionGoTo)?.destination
                val top = when (d) { is PDPageXYZDestination -> d.top; is PDPageFitWidthDestination -> d.top; else -> -1 }
                if (n >= 0) out += PdfMark(i.title.orEmpty(), n, if (top > 0 && page.rotation == 0) page.cropBox.upperRightY - top else null, depth)
            }
            for (c in i.children()) walk(c, depth + 1)
        }
        runCatching { doc.documentCatalog.documentOutline?.children()?.forEach { walk(it, 0) } }
        out
    }

    private val reader = Reader()

    override fun page(i: Int): PdfPage = synchronized(this) { reader.read(doc.getPage(i)) }

    override fun picture(i: Int, width: Int): ByteArray? {
        val box = doc.getPage(i).let { p -> if (p.rotation % 180 == 0) p.cropBox.width else p.cropBox.height }
        return jpeg(renderer.renderImage(i, (width / box).coerceIn(0.1f, 6f)))
    }

    private var drawn: Triple<Int, Float, BufferedImage>? = null
    override fun part(i: Int, x: Float, y: Float, w: Float, h: Float, width: Int): ByteArray? {
        if (reader.turned(doc.getPage(i))) return null
        val s = (width / w).coerceIn(1f, 4f)
        // (a page with several formulas on it is drawn once for all of them)
        val all = drawn?.takeIf { it.first == i && it.second == s }?.third ?: renderer.renderImage(i, s).also { drawn = Triple(i, s, it) }
        val a = (x * s).toInt().coerceIn(0, all.width - 1); val b = (y * s).toInt().coerceIn(0, all.height - 1)
        val cut = all.getSubimage(a, b, min((w * s).toInt(), all.width - a).coerceAtLeast(1), min((h * s).toInt(), all.height - b).coerceAtLeast(1))
        return jpeg(cut)
    }

    override fun close() = synchronized(this) { doc.close() }

    // ── the pages as they are shown (shared PdfReader.kt) ────────────────────

    /** Drawn pages may be kept here between openings (never in the library, which is carried between devices). */
    override val cacheDir: File = File(System.getProperty("eubooks.cache") ?: ((System.getenv("XDG_CACHE_HOME")?.takeIf { it.isNotBlank() } ?: (System.getProperty("user.home") + "/.cache")) + "/eubooks"), "pages")

    private fun quarter(p: PDPage) = ((p.rotation % 360 + 360) % 360) / 90 * 90

    override fun size(i: Int): Pair<Float, Float> = doc.getPage(i).let { p -> p.cropBox.let { b -> if (quarter(p) % 180 == 0) b.width to b.height else b.height to b.width } }

    override val labels: List<String>? by lazy {
        runCatching { doc.documentCatalog.pageLabels?.labelsByPageIndices?.toList() }.getOrNull()
            ?.takeIf { l -> l.size == pageCount && l.withIndex().any { (i, s) -> s != "${i + 1}" } }
    }

    /** A point of the page's own space → as the page is shown: from its top left, turned as the file says. */
    private fun shown(p: PDPage, x: Float, y: Float): Pair<Float, Float> {
        val b = p.cropBox; val ux = x - b.lowerLeftX; val uy = y - b.lowerLeftY
        return when (quarter(p)) { 90 -> uy to ux; 180 -> b.width - ux to uy; 270 -> b.height - uy to b.width - ux; else -> ux to b.height - uy }
    }

    /**
     * PDFBox reads a picture stored as JBIG2 through the library beside it (jbig2-imageio) and has nothing for JPEG 2000
     * (the one reader there is has a licence we do not ship): its renderer then leaves the picture out without a word.
     * So the page's pictures are asked how they are stored, without reading them, and the page says what is missing.
     */
    override fun undrawn(i: Int): String? = synchronized(this) {
        val missing = LinkedHashSet<String>()
        fun look(res: org.apache.pdfbox.cos.COSDictionary?, depth: Int) {
            val xs = res?.getDictionaryObject(COSName.XOBJECT) as? org.apache.pdfbox.cos.COSDictionary ?: return
            for (k in xs.keySet()) {
                val st = xs.getDictionaryObject(k) as? org.apache.pdfbox.cos.COSStream ?: continue
                when (st.getCOSName(COSName.SUBTYPE)) {
                    COSName.IMAGE -> {
                        val f = st.getDictionaryObject(COSName.FILTER)
                        val names = when (f) { is COSName -> listOf(f); is org.apache.pdfbox.cos.COSArray -> f.mapNotNull { (if (it is org.apache.pdfbox.cos.COSObject) it.`object` else it) as? COSName }; else -> emptyList() }
                        if (COSName.JPX_DECODE in names && !reads("JPEG2000")) missing += "JPEG 2000"
                        if (COSName.JBIG2_DECODE in names && !reads("JBIG2")) missing += "JBIG2"
                    }
                    COSName.FORM -> if (depth < 4) look(st.getDictionaryObject(COSName.RESOURCES) as? org.apache.pdfbox.cos.COSDictionary, depth + 1)
                    else -> {}
                }
            }
        }
        runCatching { look(doc.getPage(i).resources?.cosObject, 0) }
        if (missing.isEmpty()) null else "a picture stored as " + missing.joinToString(" and ")
    }

    override fun links(i: Int): List<PdfLink> = synchronized(this) {
        val p = doc.getPage(i); val out = ArrayList<PdfLink>()
        for (a in runCatching { p.annotations }.getOrNull().orEmpty()) {
            if (a !is PDAnnotationLink || out.size >= 2000) continue
            runCatching {
                val r = a.rectangle ?: return@runCatching
                val (x0, y0) = shown(p, r.lowerLeftX, r.lowerLeftY); val (x1, y1) = shown(p, r.upperRightX, r.upperRightY)
                val x = min(x0, x1); val y = min(y0, y1); val w = abs(x1 - x0); val h = abs(y1 - y0)
                val act = a.action
                if (act is PDActionURI) { act.uri?.takeIf { it.isNotBlank() }?.let { out += PdfLink(x, y, w, h, uri = it) }; return@runCatching }
                var d: PDDestination? = a.destination ?: (act as? PDActionGoTo)?.destination
                if (d is PDNamedDestination) d = doc.documentCatalog.findNamedDestinationPage(d)
                val pd = d as? PDPageDestination ?: return@runCatching
                val n = pd.retrievePageNumber()
                if (n !in 0 until pageCount) return@runCatching
                val top = when (pd) { is PDPageXYZDestination -> pd.top; is PDPageFitWidthDestination -> pd.top; else -> -1 }
                val to = doc.getPage(n)
                out += PdfLink(x, y, w, h, page = n, top = if (top > 0 && quarter(to) == 0) to.cropBox.upperRightY - top else null)
            }
        }
        out
    }

    /**
     * A part of page [i] drawn straight into the picture asked for, so a page looked at closely costs the memory of
     * what is seen and not of the whole page at that size.
     */
    override fun paint(i: Int, x: Float, y: Float, w: Float, h: Float, pxW: Int, pxH: Int): androidx.compose.ui.graphics.ImageBitmap? = synchronized(this) {
        if (pxW < 1 || pxH < 1 || w <= 0f || h <= 0f) return null
        val img = BufferedImage(pxW, pxH, BufferedImage.TYPE_INT_RGB)
        val sx = pxW / w; val sy = pxH / h
        val g = img.createGraphics()
        try {
            // PDFBox clears the page with the picture's background, which is black until it is said
            g.background = Color.WHITE; g.color = Color.WHITE; g.fillRect(0, 0, pxW, pxH)
            g.translate((-x * sx).toDouble(), (-y * sy).toDouble())
            renderer.renderPageToGraphics(i, g, sx, sy)
        } finally { g.dispose() }
        img.toComposeImageBitmap()
    }

    override fun release(image: androidx.compose.ui.graphics.ImageBitmap) { runCatching { image.asSkiaBitmap().close() } }

    override fun encode(image: androidx.compose.ui.graphics.ImageBitmap): ByteArray? =
        // each thing Skia hands out is closed here: left to Java's tidying, 600 pages' worth stood in memory at once
        runCatching { org.jetbrains.skia.Image.makeFromBitmap(image.asSkiaBitmap()).use { im -> im.encodeToData(org.jetbrains.skia.EncodedImageFormat.PNG)?.use { it.bytes } } }.getOrNull()

    override fun decode(bytes: ByteArray): androidx.compose.ui.graphics.ImageBitmap? =
        runCatching { org.jetbrains.skia.Image.makeFromEncoded(bytes).use { it.toComposeImageBitmap() } }.getOrNull()

    private inner class Reader : PDFTextStripper() {
        private val found = ArrayList<At>()
        /** The open parts of the page that say what their letters mean (null: one that says nothing), and the first letter of each. */
        private val spoken = ArrayList<Pair<String?, Int>>()
        /** Each picture where it is drawn; null: one the library cannot read. */
        private val drawn = ArrayList<Triple<FloatArray, PDImageXObject?, COSBase>>()
        /** The letters nobody sees: not drawn, or drawn before a picture as large as the page is laid over them. */
        private var hidden = 0; private var covered = 0; private var whole = false
        private val directions = HashMap<PDPage, Int>()
        private val ink = PdfInk()
        private var field = false
        private val faces = java.util.WeakHashMap<org.apache.pdfbox.pdmodel.font.PDFont, PdfFace>()
        /** A font that comes again on another page under its name is the same font. */
        private val named = HashMap<String, PdfFace>()
        private fun faceOf(f: org.apache.pdfbox.pdmodel.font.PDFont?): PdfFace {
            val name = f?.name.orEmpty(); named[name]?.let { return it }
            val d = runCatching { f?.fontDescriptor }.getOrNull()
            val face = PdfFace(name, d != null && (d.isForceBold || d.fontWeight >= 600), d != null && (d.isItalic || d.italicAngle != 0f), d?.isFixedPitch == true)
            if (name.isNotEmpty()) named[name] = face
            return face
        }
        // A page is read by itself (processPage), and the library reads one only when its own count of pages stands
        // within the pages asked for, which start at 1. The count stands at 0 until the library has walked a file
        // itself; saying "from page 0" made it read, and made it warn "Parameter must be 1-based" at every PDF
        // opened. So it walks one empty page here, once, and its count stands at 1 as it expects.
        init { addOperator(org.apache.pdfbox.contentstream.operator.text.SetTextRenderingMode(this)); PDDocument().use { d -> d.addPage(PDPage()); writeText(d, java.io.StringWriter()) } }

        fun turned(p: PDPage) = (directions[p] ?: p.rotation) != p.rotation

        fun read(p: PDPage): PdfPage {
            found.clear(); spoken.clear(); drawn.clear(); ink.clear(); hidden = 0; covered = 0; whole = false
            if (p.hasContents()) processPage(p)
            // WHAT IS FILLED INTO A FORM, or typed over a page, lies beside its text in the file: it is read where it stands. (The boxes round it are no frames of the text)
            field = true
            for (a in runCatching { p.annotations }.getOrNull().orEmpty()) if (!a.isHidden && !a.isNoView && (a.subtype == "Widget" || a.subtype == "FreeText")) {
                val from = found.size; val ok = runCatching { showAnnotation(a) }.isSuccess; spoken.clear()
                val its = found.subList(from, found.size); val now = its.toList(); its.clear(); val r = a.rectangle; val x = p.cropBox.lowerLeftX
                if (ok) found += if (r == null || now.any { it.dir != 0 }) now else filled(now.map { it.g }, r.lowerLeftX - x, r.upperRightX - x).mapIndexed { n, g -> At(0, g, now[n].x, now[n].y) }
            }
            field = false
            val dir = found.groupingBy { it.dir }.eachCount().maxByOrNull { it.value }?.key ?: ((p.rotation % 360 + 360) % 360)
            directions[p] = dir
            val box = p.cropBox
            val flat = dir % 180 == 0
            val w = if (flat) box.width else box.height; val h = if (flat) box.height else box.width
            /** A point of the page's own space, as the page is held. */
            fun held(px: Float, py: Float): Pair<Float, Float> { val x = px - box.lowerLeftX; val y = py - box.lowerLeftY; return when (dir) { 90 -> y to x; 180 -> box.width - x to y; 270 -> box.height - y to box.width - x; else -> x to box.height - y } }
            val images = drawn.mapNotNull { (m, im, cos) ->
                // the unit square through the matrix, then as the page is held
                val xs = listOf(0f to 0f, 1f to 0f, 0f to 1f, 1f to 1f).map { (u, v) ->
                    held(m[0] * u + m[2] * v + m[4], m[1] * u + m[3] * v + m[5])
                }
                val x0 = max(0f, xs.minOf { it.first }); val x1 = min(w, xs.maxOf { it.first }); val y0 = max(0f, xs.minOf { it.second }); val y1 = min(h, xs.maxOf { it.second })
                if (x1 - x0 < 3 || y1 - y0 < 3) null else PdfImage(x0, y0, x1 - x0, y1 - y0, System.identityHashCode(cos).toString(), im == null || im.suffix == "jpx" && !reads("JPEG2000")) { im?.let { bytesOf(it) } }
            }
            return PdfPage(w, h, found.filter { it.dir == dir }.map { it.g }, images, turned = dir != quarter(p), unseen = whole && max(hidden, covered) * 10 > found.size * 9, ink = ink.boxes.mapNotNull { b ->
                val (x0, y0) = held(b.x0, b.y0); val (x1, y1) = held(b.x1, b.y1); val x = min(x0, x1).coerceIn(0f, w); val y = min(y0, y1).coerceIn(0f, h)
                PdfStroke(x, y, max(x0, x1).coerceIn(0f, w) - x, max(y0, y1).coerceIn(0f, h) - y, b.plain, b.fill).takeIf { max(it.w, it.h) > 2f } } +
                // letters that stand another way than the page's (a graph's upright name) are drawn, not written
                found.filter { it.dir != dir && it.g.text.isNotBlank() }.take(500).map { o -> val (x, y) = held(o.x + box.lowerLeftX, o.y + box.lowerLeftY); val s = o.g.size; PdfStroke(x - s / 2, y - s / 2, s, s, false, true) })
        }

        /** Whether the library passed on the letter just shown: one the file gives no meaning it leaves out without a word. */
        private var came = false
        /** A LETTER WITHOUT A MEANING IS SAID TO BE ONE where something is drawn for it: the core shows its line as it is printed, and no sentence reads as whole that is not. */
        override fun showGlyph(at: org.apache.pdfbox.util.Matrix, font: org.apache.pdfbox.pdmodel.font.PDFont, code: Int, step: org.apache.pdfbox.util.Vector) {
            came = false; super.showGlyph(at, font, code, step)
            if (came || at.scaleX <= 0f || abs(at.shearX) + abs(at.shearY) > at.scaleX * 0.4f) return
            if (font !is org.apache.pdfbox.pdmodel.font.PDType3Font && runCatching { (font as? org.apache.pdfbox.pdmodel.font.PDVectorFont)?.getPath(code)?.bounds2D?.isEmpty }.getOrNull() != false) return
            val box = currentPage.cropBox; val x = at.translateX - box.lowerLeftX; val y = at.translateY - box.lowerLeftY; val face = faces.getOrPut(font) { faceOf(font) }; val size = abs(at.scaleY)
            found += At(0, Glyph("\uFFFD", x, box.height - y, step.x * at.scaleX, size, face.bold, face.italic, false, size * 0.25f, face.math, face), x, y)
        }

        override fun processTextPosition(t: TextPosition) {
            val u = t.unicode ?: if (spoken.any { it.first != null }) "\uFFFD" else return
            val f = t.font
            val face = faces.getOrPut(f) { faceOf(f) }
            // (a control sign is no letter: the library makes one of a glyph called "C27". Its number in the font itself says which letter it is, as in TeX's)
            val said = face.text(u); if (said.isNotEmpty() && said.all { it.isISOControl() } && !(said.length == 1 && com.eumeter.eubooks.core.PdfBook.known(said[0]) && t.characterCodes?.singleOrNull() == said[0].code)) return
            came = true; if (graphicsState.textState.renderingMode == org.apache.pdfbox.pdmodel.graphics.state.RenderingMode.NEITHER) hidden++
            val size = abs(t.yScale).let { if (it < 0.5f) t.fontSizeInPt else it }
            face.saw(u, t.widthDirAdj / size)
            fun body(c: Int) = (f as? org.apache.pdfbox.pdmodel.font.PDVectorFont)?.getPath(c)?.let { p -> val b = p.bounds2D; val s = f.fontMatrix.scaleY; (b.minY.toFloat() * s) to (b.maxY.toFloat() * s) }
            val code = t.characterCodes?.firstOrNull(); val low = code?.let { c -> face.hangs(c) { body(c) } } ?: 0f
            val small = code?.takeIf { said.length == 1 && said[0] in '0'..'9' }?.let { c -> face.small(f, c) { body(c) } }
            found += At(t.dir.toInt(), Glyph(said, t.xDirAdj, t.yDirAdj + (low - (small?.first ?: 0f)) * size, t.widthDirAdj, size * (small?.second ?: 1f), face.bold, face.italic, false, t.widthOfSpace, face.math, face), t.textMatrix.translateX, t.textMatrix.translateY)
        }

        override fun writePage() {}

        // (the library itself passes no operands at all when one operator stands for another: the ' that begins a new line)
        override fun processOperator(operator: Operator, operands: MutableList<COSBase>?) {
            if (operator.name == "Do" && !operands.isNullOrEmpty()) {
                val name = operands[0] as? COSName
                if (name != null && resources?.isImageXObject(name) == true) {
                    val im = runCatching { resources.getXObject(name) }.getOrNull() as? PDImageXObject
                    (im?.cosObject ?: (resources.cosObject.getDictionaryObject(COSName.XOBJECT) as? COSDictionary)?.getDictionaryObject(name))?.let { cos ->
                        val m = graphicsState.currentTransformationMatrix
                        if (drawn.size < 2000) drawn += Triple(floatArrayOf(m.scaleX, m.shearY, m.shearX, m.scaleY, m.translateX, m.translateY), im, cos)
                        if (abs(m.scaleX * m.scaleY - m.shearX * m.shearY) > currentPage.cropBox.let { it.width * it.height } * 0.75f) { whole = true; covered = found.size }
                    }
                    return
                }
            }
            when (operator.name) {
                "BDC", "BMC" -> { val d = operands?.getOrNull(1).let { o -> o as? COSDictionary ?: (o as? COSName)?.let { n -> runCatching { resources?.getProperties(n)?.cosObject }.getOrNull() } }
                    spoken += d?.getString(COSName.getPDFName("ActualText")) to found.size }
                "EMC" -> spoken.removeLastOrNull()?.let { (said, from) -> if (said != null && from < found.size && spoken.none { it.first != null }) { val gs = found.subList(from, found.size); val dir = gs[0].dir
                    val now = saidText(said, gs.map { it.g }).map { At(dir, it, gs[0].x, gs[0].y) }; gs.clear(); found += now } }
            }
            if (operator.name == "Do") { ink.save(); super.processOperator(operator, operands); ink.restore(); return }
            if (!field) ink.op(operator.name, FloatArray(operands?.size ?: 0) { k -> (operands!![k] as? COSNumber)?.floatValue() ?: 0f }) { graphicsState.currentTransformationMatrix.let { floatArrayOf(it.scaleX, it.shearY, it.shearX, it.scaleY, it.translateX, it.translateY) } }
            super.processOperator(operator, operands)
        }
    }

    private fun reads(format: String) = runCatching { javax.imageio.ImageIO.getImageReadersByFormatName(format).hasNext() }.getOrDefault(false)

    private fun bytesOf(im: PDImageXObject): ByteArray? {
        // a photograph as it lies in the file, when nothing is laid over it and its colours are ordinary
        if (im.suffix == "jpg" && im.mask == null && im.softMask == null && im.colorSpace?.numberOfComponents.let { it == 1 || it == 3 } && im.width <= 3000)
            runCatching { im.stream.createInputStream(listOf(COSName.DCT_DECODE.name)).use { it.readBytes() } }.getOrNull()?.takeIf { it.size > 100 && it[0] == 0xFF.toByte() }?.let { return it }
        val img = im.image ?: return null
        val s = min(1f, 2000f / max(img.width, img.height))
        val out = BufferedImage((img.width * s).toInt().coerceAtLeast(1), (img.height * s).toInt().coerceAtLeast(1), BufferedImage.TYPE_INT_RGB)
        out.createGraphics().run { color = Color.WHITE; fillRect(0, 0, out.width, out.height); setRenderingHint(java.awt.RenderingHints.KEY_INTERPOLATION, java.awt.RenderingHints.VALUE_INTERPOLATION_BILINEAR); drawImage(img, 0, 0, out.width, out.height, null); dispose() }
        return if (im.bitsPerComponent <= 2 || im.suffix == "png" && out.width * out.height < 400_000) ByteArrayOutputStream().also { ImageIO.write(out, "png", it) }.toByteArray() else jpeg(out)
    }

    private fun jpeg(i: BufferedImage): ByteArray {
        val rgb = if (i.type == BufferedImage.TYPE_INT_RGB) i else BufferedImage(i.width, i.height, BufferedImage.TYPE_INT_RGB).also { o -> o.createGraphics().run { color = Color.WHITE; fillRect(0, 0, o.width, o.height); drawImage(i, 0, 0, null); dispose() } }
        val w = ImageIO.getImageWritersByFormatName("jpg").next(); val out = ByteArrayOutputStream()
        try { ImageIO.createImageOutputStream(out).use { o -> w.output = o; w.write(null, IIOImage(rgb, null, null), w.defaultWriteParam.apply { compressionMode = ImageWriteParam.MODE_EXPLICIT; compressionQuality = 0.88f }) } } finally { w.dispose() }
        return out.toByteArray()
    }

}
