package com.eumeter.keys.desktop

import com.eumeter.keys.core.RecoverySheet
import java.awt.BasicStroke
import java.awt.Color
import java.awt.Font
import java.awt.Graphics
import java.awt.Graphics2D
import java.awt.RenderingHints
import java.awt.print.PageFormat
import java.awt.print.Paper
import java.awt.print.Printable
import java.awt.print.PrinterJob

/**
 * THE RECOVERY SHEET ON PAPER (docs/EUSAFE.md §14.6): the core's [RecoverySheet] drawn straight to the printer
 * the person chooses in Java's own print dialog. Plain black on white, one A4 page (it is made smaller to fit
 * where a printer's own margins leave less room, never cut). No file is written by eusafe for it; the system's
 * print service (CUPS) keeps a job in its queue until it is printed, which the screen says before printing.
 */
object SheetPrint {
    private const val W = 483.0          // the text's width on A4 with the PDF's margins, in points
    private const val H = 730.0

    /** The page, drawn into [g] with its top left at the origin, [W] points wide. Returns how tall it came out. */
    fun draw(g: Graphics2D, sheet: RecoverySheet): Double {
        g.color = Color.BLACK
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON)
        g.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON)
        val plain = Font(Font.SANS_SERIF, Font.PLAIN, 10); val bold = Font(Font.SANS_SERIF, Font.BOLD, 11)
        val title = Font(Font.SANS_SERIF, Font.BOLD, 20); val mono = Font(Font.MONOSPACED, Font.PLAIN, 10); val words = Font(Font.MONOSPACED, Font.BOLD, 12)
        var y = 0.0
        fun line(f: Font, s: String, x: Double = 0.0) { g.font = f; g.drawString(s, x.toFloat(), (y + g.fontMetrics.ascent).toFloat()); y += g.fontMetrics.height * 1.08 }
        fun wrapped(f: Font, s: String, x: Double = 0.0) {
            val fm = g.getFontMetrics(f); var cur = StringBuilder()
            for (word in s.split(' ')) {
                var rest = word
                // a word wider than the line (a long path) is broken where the line ends
                while (fm.stringWidth(rest) > W - x && rest.length > 1) {
                    if (cur.isNotEmpty()) { line(f, cur.toString(), x); cur = StringBuilder() }
                    var n = rest.length; while (n > 1 && fm.stringWidth(rest.substring(0, n)) > W - x) n--
                    line(f, rest.substring(0, n), x); rest = rest.substring(n)
                }
                val joined = if (cur.isEmpty()) rest else "$cur $rest"
                if (fm.stringWidth(joined) > W - x && cur.isNotEmpty()) { line(f, cur.toString(), x); cur = StringBuilder(rest) } else cur = StringBuilder(joined)
            }
            if (cur.isNotEmpty()) line(f, cur.toString(), x)
        }
        for (b in sheet.blocks()) when (b) {
            is RecoverySheet.Block.Title -> { line(title, b.text); y += 4 }
            is RecoverySheet.Block.Head -> { y += 7; line(bold, b.text); y += 1 }
            is RecoverySheet.Block.Para -> { wrapped(plain, b.text); y += 3 }
            is RecoverySheet.Block.Mono -> { wrapped(mono, b.text, 12.0); y += 3 }
            RecoverySheet.Block.Gap -> y += 8
            RecoverySheet.Block.Words -> {
                y += 6
                val rows = 6; val rowH = 19.0; val h = rows * rowH + 14
                g.stroke = BasicStroke(0.8f)
                g.draw(java.awt.geom.Rectangle2D.Double(0.4, y, W - 0.8, h))
                g.font = words
                val colW = (W - 20) / 4
                for (i in 0 until 24) g.drawString(sheet.numbered(i), (12 + (i / rows) * colW).toFloat(), (y + 21 + (i % rows) * rowH).toFloat())
                y += h + 12
            }
        }
        return y
    }

    fun printable(sheet: RecoverySheet) = Printable { g: Graphics, pf: PageFormat, page: Int ->
        if (page > 0) return@Printable Printable.NO_SUCH_PAGE
        val g2 = g as Graphics2D
        g2.translate(pf.imageableX, pf.imageableY)
        val scale = minOf(1.0, pf.imageableWidth / W, pf.imageableHeight / H)
        g2.translate((pf.imageableWidth - W * scale) / 2, 0.0)
        g2.scale(scale, scale)
        draw(g2, sheet)
        Printable.PAGE_EXISTS
    }

    /** A4 with the PDF's margins; a printer that cannot print that close to the edge narrows it, and the page is scaled. */
    fun a4(job: PrinterJob): PageFormat = job.defaultPage().also { pf ->
        pf.paper = Paper().apply { setSize(595.0, 842.0); setImageableArea(56.0, 56.0, W, H) }
        pf.orientation = PageFormat.PORTRAIT
    }

    /** The print dialog, then the page. Null once it was handed to the printer; "" when the dialog was closed; else why not. Blocks: not for the UI thread. */
    fun print(sheet: RecoverySheet): String? = try {
        val job = PrinterJob.getPrinterJob()
        if (job.printService == null && javax.print.PrintServiceLookup.lookupPrintServices(null, null).isEmpty()) "no printer is set up on this computer"
        else {
            job.jobName = "eusafe"          // (what the queue shows: not what the page is)
            job.setPrintable(printable(sheet), job.validatePage(a4(job)))
            if (!job.printDialog()) "" else { job.print(); null }
        }
    } catch (e: Exception) { e.message ?: e.javaClass.simpleName }
}
