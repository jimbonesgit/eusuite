package com.eumeter.eubooks

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.eumeter.eubooks.core.BookException
import com.eumeter.eubooks.core.Glyph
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
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.contentstream.operator.Operator
import com.tom_roush.pdfbox.cos.COSBase
import com.tom_roush.pdfbox.cos.COSDictionary
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.cos.COSNumber
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.encryption.InvalidPasswordException
import com.tom_roush.pdfbox.pdmodel.graphics.image.PDImageXObject
import com.tom_roush.pdfbox.pdmodel.interactive.action.PDActionGoTo
import com.tom_roush.pdfbox.pdmodel.interactive.action.PDActionURI
import com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotationLink
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.destination.PDDestination
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.destination.PDNamedDestination
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.destination.PDPageDestination
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.destination.PDPageFitWidthDestination
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.destination.PDPageXYZDestination
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.outline.PDOutlineItem
import com.tom_roush.pdfbox.text.PDFTextStripper
import com.tom_roush.pdfbox.text.TextPosition
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * The phone's PDF library as the core asks for one: the letters and pictures through PDFBox's Android port, the pages drawn
 * by Android's own renderer, which needs no fonts of its own. The computer's twin: eubooks-desktop PdfDesk.kt.
 */
class PdfPhone(ctx: Context) : PdfOpener {
    private val ctx = ctx.applicationContext
    override fun open(file: File): PdfSource { if (!PDFBoxResourceLoader.isReady()) PDFBoxResourceLoader.init(ctx); return Source(file, ctx.cacheDir) }

    private class At(val dir: Int, val g: Glyph, /** Where it stands in the page's own space, from its corner. */ val x: Float, val y: Float)

    private class Source(private val file: File, cache: File) : PdfSource, PagePainter {
        // the parts of a long PDF stand in a file and not in the phone's memory
        private val docBox = lazy {
            try { PDDocument.load(file, MemoryUsageSetting.setupTempFileOnly().setTempDir(cache)) }
            catch (e: InvalidPasswordException) { throw BookException(LOCKED) }
            catch (e: Exception) { throw BookException("This PDF could not be opened: it may be damaged, or made in a way eubooks doesn't know.") }
        }
        private val doc by docBox
        private val fd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
        /** Null when Android can't draw this PDF: its words may still be read. */
        private val renderer = runCatching { PdfRenderer(fd) }.getOrNull()

        override val pageCount: Int = renderer?.pageCount ?: doc.numberOfPages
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

        private val reader by lazy { Reader() }
        override fun page(i: Int): PdfPage = synchronized(this) { reader.read(doc.getPage(i)) }

        private fun drawn(i: Int, width: Int): Bitmap? = synchronized(fd) { drawnNow(i, width) }
        private fun drawnNow(i: Int, width: Int): Bitmap? = renderer?.openPage(i)?.use { p ->
            val w = width.coerceAtLeast(1); val h = (w.toLong() * p.height / p.width.coerceAtLeast(1)).toInt().coerceIn(1, 8000)
            Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { it.eraseColor(Color.WHITE); p.render(it, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY) }
        }

        override fun picture(i: Int, width: Int): ByteArray? = drawn(i, width)?.let { b -> jpeg(b).also { _ -> b.recycle() } }

        override fun part(i: Int, x: Float, y: Float, w: Float, h: Float, width: Int): ByteArray? {
            if (reader.turned(doc.getPage(i))) return null
            return synchronized(fd) { partNow(i, x, y, w, h, width) }
        }

        private fun partNow(i: Int, x: Float, y: Float, w: Float, h: Float, width: Int): ByteArray? {
            return renderer?.openPage(i)?.use { p ->
                val s = (width / w).coerceIn(1f, 4f)
                val b = Bitmap.createBitmap((min(w, p.width - x) * s).toInt().coerceAtLeast(1), (min(h, p.height - y) * s).toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
                b.eraseColor(Color.WHITE)
                p.render(b, null, Matrix().apply { setScale(s, s); postTranslate(-x * s, -y * s) }, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                jpeg(b).also { _ -> b.recycle() }
            }
        }

        override fun close() { synchronized(fd) { runCatching { renderer?.close() }; runCatching { fd.close() } }; synchronized(this) { if (docBox.isInitialized()) doc.close() } }

        // ── the pages as they are shown (shared PdfReader.kt) ────────────────

        /** Drawn pages may be kept here between openings: the phone's own cache, which Android may empty and nothing carries. */
        override val cacheDir: File = File(cache, "pages")

        private fun quarter(p: PDPage) = ((p.rotation % 360 + 360) % 360) / 90 * 90

        /** Android's own measure where it can draw the PDF (what it draws is what is shown); the file's otherwise. */
        override fun size(i: Int): Pair<Float, Float> {
            synchronized(fd) { runCatching { renderer?.openPage(i)?.use { p -> p.width.toFloat() to p.height.toFloat() } }.getOrNull() }?.let { return it }
            return synchronized(this) { doc.getPage(i).let { p -> p.cropBox.let { b -> if (quarter(p) % 180 == 0) b.width to b.height else b.height to b.width } } }
        }

        override val labels: List<String>? by lazy {
            synchronized(this) { runCatching { doc.documentCatalog.pageLabels?.labelsByPageIndices?.toList() }.getOrNull() }
                ?.takeIf { l -> l.size == pageCount && l.withIndex().any { (i, s) -> s != "${i + 1}" } }
        }

        private fun shown(p: PDPage, x: Float, y: Float): Pair<Float, Float> {
            val b = p.cropBox; val ux = x - b.lowerLeftX; val uy = y - b.lowerLeftY
            return when (quarter(p)) { 90 -> uy to ux; 180 -> b.width - ux to uy; 270 -> b.height - uy to b.width - ux; else -> ux to b.height - uy }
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

        override fun encode(image: androidx.compose.ui.graphics.ImageBitmap): ByteArray? =
            runCatching { ByteArrayOutputStream().also { image.asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray() }.getOrNull()

        override fun decode(bytes: ByteArray): androidx.compose.ui.graphics.ImageBitmap? =
            runCatching { android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap() }.getOrNull()

        /** A part of page [i] drawn straight into the picture asked for, by Android's own renderer: only what is seen is held. */
        override fun paint(i: Int, x: Float, y: Float, w: Float, h: Float, pxW: Int, pxH: Int): androidx.compose.ui.graphics.ImageBitmap? = synchronized(fd) {
            if (pxW < 1 || pxH < 1 || w <= 0f || h <= 0f) return null
            renderer?.openPage(i)?.use { p ->
                val sx = pxW / w; val sy = pxH / h
                val b = Bitmap.createBitmap(pxW, pxH, Bitmap.Config.ARGB_8888)
                b.eraseColor(Color.WHITE)
                p.render(b, null, Matrix().apply { setScale(sx, sy); postTranslate(-x * sx, -y * sy) }, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                b.asImageBitmap()
            }
        }

        private inner class Reader : PDFTextStripper() {
            private val found = ArrayList<At>()
            /** The open parts of the page that say what their letters mean (null: one that says nothing), and the first letter of each. */
            private val spoken = ArrayList<Pair<String?, Int>>()
            /** Each picture where it is drawn; null: one the library cannot read. */
            private val shown = ArrayList<Triple<FloatArray, PDImageXObject?, COSBase>>()
            /** The letters nobody sees: not drawn, or drawn before a picture as large as the page is laid over them. */
            private var hidden = 0; private var covered = 0; private var whole = false
            private val directions = HashMap<PDPage, Int>()
            private val ink = PdfInk()
            private var field = false
            private val faces = java.util.WeakHashMap<com.tom_roush.pdfbox.pdmodel.font.PDFont, PdfFace>()
            /** A font that comes again on another page under its name is the same font. */
            private val named = HashMap<String, PdfFace>()
            private fun faceOf(f: com.tom_roush.pdfbox.pdmodel.font.PDFont?): PdfFace {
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
            init { addOperator(com.tom_roush.pdfbox.contentstream.operator.text.SetTextRenderingMode()); PDDocument().use { d -> d.addPage(PDPage()); writeText(d, java.io.StringWriter()) } }

            fun turned(p: PDPage) = (directions[p] ?: p.rotation) != p.rotation

            fun read(p: PDPage): PdfPage {
                found.clear(); spoken.clear(); shown.clear(); ink.clear(); hidden = 0; covered = 0; whole = false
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
                val images = shown.mapNotNull { (m, im, cos) ->
                    val xs = listOf(0f to 0f, 1f to 0f, 0f to 1f, 1f to 1f).map { (u, v) ->
                        held(m[0] * u + m[2] * v + m[4], m[1] * u + m[3] * v + m[5])
                    }
                    val x0 = max(0f, xs.minOf { it.first }); val x1 = min(w, xs.maxOf { it.first }); val y0 = max(0f, xs.minOf { it.second }); val y1 = min(h, xs.maxOf { it.second })
                    if (x1 - x0 < 3 || y1 - y0 < 3) null else PdfImage(x0, y0, x1 - x0, y1 - y0, System.identityHashCode(cos).toString()) { im?.let { runCatching { bytesOf(it) }.getOrNull() } ?: part(doc.pages.indexOf(p), x0, y0, x1 - x0, y1 - y0, 1400) }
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
            override fun showGlyph(at: com.tom_roush.pdfbox.util.Matrix, font: com.tom_roush.pdfbox.pdmodel.font.PDFont, code: Int, step: com.tom_roush.pdfbox.util.Vector) {
                came = false; super.showGlyph(at, font, code, step)
                if (came || at.scaleX <= 0f || abs(at.shearX) + abs(at.shearY) > at.scaleX * 0.4f) return
                if (font !is com.tom_roush.pdfbox.pdmodel.font.PDType3Font && runCatching { (font as? com.tom_roush.pdfbox.pdmodel.font.PDVectorFont)?.getPath(code)?.isEmpty }.getOrNull() != false) return
                val box = currentPage.cropBox; val x = at.translateX - box.lowerLeftX; val y = at.translateY - box.lowerLeftY; val face = faces.getOrPut(font) { faceOf(font) }; val size = abs(at.scaleY)
                found += At(0, Glyph("\uFFFD", x, box.height - y, step.x * at.scaleX, size, face.bold, face.italic, false, size * 0.25f, face.math, face), x, y)
            }

            override fun processTextPosition(t: TextPosition) {
                val u = t.unicode ?: if (spoken.any { it.first != null }) "\uFFFD" else return
                val f = t.font
                val face = faces.getOrPut(f) { faceOf(f) }
                // (a control sign is no letter: the library makes one of a glyph called "C27". Its number in the font itself says which letter it is, as in TeX's)
                val said = face.text(u); if (said.isNotEmpty() && said.all { it.isISOControl() } && !(said.length == 1 && com.eumeter.eubooks.core.PdfBook.known(said[0]) && t.characterCodes?.singleOrNull() == said[0].code)) return
                came = true; if (graphicsState.textState.renderingMode == com.tom_roush.pdfbox.pdmodel.graphics.state.RenderingMode.NEITHER) hidden++
                val size = abs(t.yScale).let { if (it < 0.5f) t.fontSizeInPt else it }
                face.saw(u, t.widthDirAdj / size)
                fun body(c: Int) = (f as? com.tom_roush.pdfbox.pdmodel.font.PDVectorFont)?.getPath(c)?.let { p -> val b = android.graphics.RectF().also { p.computeBounds(it, true) }; val s = f.fontMatrix.scaleY; (b.top * s) to (b.bottom * s) }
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
                            if (shown.size < 2000) shown += Triple(floatArrayOf(m.scaleX, m.shearY, m.shearX, m.scaleY, m.translateX, m.translateY), im, cos)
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

        private fun bytesOf(im: PDImageXObject): ByteArray? {
            if (im.suffix == "jpg" && im.mask == null && im.softMask == null && im.colorSpace?.numberOfComponents.let { it == 1 || it == 3 } && im.width <= 3000)
                runCatching { im.stream.createInputStream(listOf(COSName.DCT_DECODE.name)).use { it.readBytes() } }.getOrNull()?.takeIf { it.size > 100 && it[0] == 0xFF.toByte() }?.let { return it }
            if (im.width.toLong() * im.height > 30_000_000) return null
            val img = im.image ?: return null
            val s = min(1f, 2000f / max(img.width, img.height))
            val out = Bitmap.createBitmap((img.width * s).toInt().coerceAtLeast(1), (img.height * s).toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
            android.graphics.Canvas(out).run { drawColor(Color.WHITE); drawBitmap(img, null, android.graphics.Rect(0, 0, out.width, out.height), android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG)) }
            img.recycle()
            val bytes = if (im.bitsPerComponent <= 2 || im.suffix == "png" && out.width * out.height < 400_000) ByteArrayOutputStream().also { out.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray() else jpeg(out)
            out.recycle()
            return bytes
        }

        private fun jpeg(b: Bitmap): ByteArray = ByteArrayOutputStream().also { b.compress(Bitmap.CompressFormat.JPEG, 88, it) }.toByteArray()
    }

    private companion object {
        const val LOCKED = "This PDF is locked with a password. eubooks opens it once it is saved without one."
    }
}
