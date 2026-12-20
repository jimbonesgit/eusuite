package com.eumeter.eubooks.desktop

import com.eumeter.eubooks.core.BookException
import com.eumeter.eubooks.core.Glyph
import com.eumeter.eubooks.core.PdfImage
import com.eumeter.eubooks.core.PdfMark
import com.eumeter.eubooks.core.PdfOpener
import com.eumeter.eubooks.core.PdfPage
import com.eumeter.eubooks.core.PdfSource
import org.apache.pdfbox.Loader
import org.apache.pdfbox.contentstream.operator.Operator
import org.apache.pdfbox.cos.COSBase
import org.apache.pdfbox.cos.COSName
import org.apache.pdfbox.pdmodel.PDDocument
import org.apache.pdfbox.pdmodel.PDPage
import org.apache.pdfbox.pdmodel.encryption.InvalidPasswordException
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject
import org.apache.pdfbox.pdmodel.interactive.action.PDActionGoTo
import org.apache.pdfbox.pdmodel.interactive.documentnavigation.destination.PDPageFitWidthDestination
import org.apache.pdfbox.pdmodel.interactive.documentnavigation.destination.PDPageXYZDestination
import org.apache.pdfbox.pdmodel.interactive.documentnavigation.outline.PDOutlineItem
import org.apache.pdfbox.rendering.PDFRenderer
import org.apache.pdfbox.text.PDFTextStripper
import org.apache.pdfbox.text.TextPosition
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

private class At(val dir: Int, val g: Glyph)

private class DeskPdfSource(file: File) : PdfSource {
    private val doc: PDDocument = try { Loader.loadPDF(file) } catch (e: InvalidPasswordException) { throw BookException("This PDF is locked with a password. eubooks opens it once it is saved without one.") }
        catch (e: Exception) { throw BookException("This PDF is damaged and can't be opened.") }
    private val renderer by lazy { PDFRenderer(doc).apply { isSubsamplingAllowed = true } }
    override val pageCount: Int = doc.numberOfPages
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

    override fun page(i: Int): PdfPage = reader.read(doc.getPage(i))

    override fun picture(i: Int, width: Int): ByteArray? {
        val box = doc.getPage(i).let { p -> if (p.rotation % 180 == 0) p.cropBox.width else p.cropBox.height }
        return jpeg(renderer.renderImage(i, (width / box).coerceIn(0.1f, 6f)))
    }

    override fun part(i: Int, x: Float, y: Float, w: Float, h: Float, width: Int): ByteArray? {
        if (reader.turned(doc.getPage(i))) return null
        val s = (width / w).coerceIn(1f, 4f)
        val all = renderer.renderImage(i, s)
        val a = (x * s).toInt().coerceIn(0, all.width - 1); val b = (y * s).toInt().coerceIn(0, all.height - 1)
        val cut = all.getSubimage(a, b, min((w * s).toInt(), all.width - a).coerceAtLeast(1), min((h * s).toInt(), all.height - b).coerceAtLeast(1))
        return jpeg(cut)
    }

    override fun close() = doc.close()

    private inner class Reader : PDFTextStripper() {
        private val found = ArrayList<At>()
        private val drawn = ArrayList<Pair<FloatArray, PDImageXObject>>()
        private val directions = HashMap<PDPage, Int>()
        init { startPage = 0 }

        fun turned(p: PDPage) = (directions[p] ?: p.rotation) != p.rotation

        fun read(p: PDPage): PdfPage {
            found.clear(); drawn.clear()
            if (p.hasContents()) processPage(p)
            val dir = found.groupingBy { it.dir }.eachCount().maxByOrNull { it.value }?.key ?: ((p.rotation % 360 + 360) % 360)
            directions[p] = dir
            val box = p.cropBox
            val flat = dir % 180 == 0
            val w = if (flat) box.width else box.height; val h = if (flat) box.height else box.width
            val images = drawn.mapNotNull { (m, im) ->
                // the unit square through the matrix, then as the page is held
                val xs = listOf(0f to 0f, 1f to 0f, 0f to 1f, 1f to 1f).map { (u, v) ->
                    val x = m[0] * u + m[2] * v + m[4] - box.lowerLeftX; val y = m[1] * u + m[3] * v + m[5] - box.lowerLeftY
                    when (dir) { 90 -> y to x; 180 -> box.width - x to y; 270 -> box.height - y to box.width - x; else -> x to box.height - y }
                }
                val x0 = max(0f, xs.minOf { it.first }); val x1 = min(w, xs.maxOf { it.first }); val y0 = max(0f, xs.minOf { it.second }); val y1 = min(h, xs.maxOf { it.second })
                if (x1 - x0 < 3 || y1 - y0 < 3) null else PdfImage(x0, y0, x1 - x0, y1 - y0, System.identityHashCode(im.cosObject).toString()) { bytesOf(im) }
            }
            return PdfPage(w, h, found.filter { it.dir == dir }.map { it.g }, images)
        }

        override fun processTextPosition(t: TextPosition) {
            val u = t.unicode ?: return
            val f = t.font; val d = runCatching { f.fontDescriptor }.getOrNull()
            val name = f?.name.orEmpty().substringAfter('+').lowercase()
            val size = abs(t.yScale).let { if (it < 0.5f) t.fontSizeInPt else it }
            found += At(t.dir.toInt(), Glyph(u, t.xDirAdj, t.yDirAdj, t.widthDirAdj, size,
                bold = BOLD.containsMatchIn(name) || d != null && (d.isForceBold || d.fontWeight >= 600),
                italic = ITALIC.containsMatchIn(name) || d != null && (d.isItalic || d.italicAngle != 0f),
                mono = MONO.containsMatchIn(name) || d != null && d.isFixedPitch && "gothic" !in name && "mincho" !in name, space = t.widthOfSpace))
        }

        override fun writePage() {}

        override fun processOperator(operator: Operator, operands: MutableList<COSBase>) {
            if (operator.name == "Do" && operands.isNotEmpty()) {
                val name = operands[0] as? COSName
                if (name != null && resources?.isImageXObject(name) == true) {
                    (runCatching { resources.getXObject(name) }.getOrNull() as? PDImageXObject)?.let { im ->
                        val m = graphicsState.currentTransformationMatrix
                        if (drawn.size < 2000) drawn += floatArrayOf(m.scaleX, m.shearY, m.shearX, m.scaleY, m.translateX, m.translateY) to im
                    }
                    return
                }
            }
            super.processOperator(operator, operands)
        }
    }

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

    private companion object {
        val BOLD = Regex("bold|black|heavy|semibold|demi|cmbx|cmb10|-bd|sfbx")
        val ITALIC = Regex("italic|oblique|slanted|cmti|cmsl|cmmi|-it$|sfti|[a-z]-?ital")
        val MONO = Regex("courier|mono|consol|cmtt|menlo|typewriter|sftt")
    }
}
