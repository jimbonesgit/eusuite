package com.eumeter.keys.core

import java.io.ByteArrayOutputStream

/**
 * THE RECOVERY SHEET (docs/EUSAFE.md §14.6): one page to print, holding the
 * 24 words in their numbered order, the day it was made, where the vault's
 * files were on that day, what the words open and what they do not, and how
 * to get back in without eusafe.
 *
 * It is made in memory from words that are already on the screen, behind the
 * same unlock as showing them, and it exists only as long as whoever asked
 * for it holds it: eusafe writes it nowhere by itself. [blocks] is what it
 * says (drawn by a printer's own page on the desktop); [pdf] is the same page
 * as a PDF, for the phone's print dialog and for "save as a PDF" where the
 * person asks for a file and says where. Plain black on white, the fonts every
 * printer has; nothing of the family's look, no code a camera reads.
 */
class RecoverySheet(
    val words: List<String>,
    /** The day it was made, as the family writes a date. */
    val date: String,
    /** The vault's name in its files: tells one vault's paper from another's, and is no secret. */
    val keyId: String,
    /** Where the backup folder was that day, as the person knows it; "" when none was chosen. */
    val folder: String,
    /** "phone" / "computer". */
    val device: String,
) {
    sealed interface Block {
        class Title(val text: String) : Block
        class Head(val text: String) : Block
        class Para(val text: String) : Block
        /** A line in a typewriter's letters: a command, a place. */
        class Mono(val text: String) : Block
        /** The 24 words, numbered, four columns of six, read down each column. */
        data object Words : Block
        data object Gap : Block
    }

    /** True when every letter of [folder] is one the page's plain fonts have; otherwise the place is left to be written in by hand. */
    private val folderPrints: Boolean get() = folder.isNotBlank() && folder.all { latin(it) != null }

    fun blocks(): List<Block> = buildList {
        add(Block.Title("eusafe recovery sheet"))
        add(Block.Para("Made on $date. Vault $keyId (this name tells one vault from another and is no secret)."))
        add(Block.Para("These 24 words are the key to your eusafe vault. With them and the vault's files, everything kept in it comes back, on any " +
            "phone or computer. Whoever has this page can do the same: keep it where you keep your most important papers, and take no picture of it."))
        add(Block.Words)
        add(Block.Head("Where the vault's files are"))
        when {
            folder.isBlank() -> add(Block.Para("On $date no backup folder was chosen: the vault was only on the $device this page was made on. Choose one in eusafe " +
                "(Settings > Recovery). Until then, if that $device is lost, these words have nothing to open."))
            folderPrints -> { add(Block.Para("On $date the backup folder was:")); add(Block.Mono(folder)) }
            else -> add(Block.Para("On $date a backup folder was chosen; its name has letters this page cannot print. Write it here:"))
        }
        add(Block.Para("eusafe keeps the vault in a folder named eulock inside it. If it moves, write the new place here:  ____________________________________"))
        add(Block.Head("What the words open"))
        add(Block.Para("Every entry of the vault, with its older versions and what was deleted, read from the files in eulock/vault. " +
            "The sealed backups of eusafe's Protect, if you use it."))
        add(Block.Head("What they do not open"))
        add(Block.Para("Nothing without those files: the words are a key, not a copy. Not an encrypted export file of eusafe: that opens with the " +
            "passphrase chosen for it. They are not the PIN or passphrase of a device either; with the words, a new one is set."))
        add(Block.Head("To get back in"))
        add(Block.Para("With eusafe: install it, choose \"I have a recovery phrase\", point it at the folder and type the words."))
        add(Block.Para("Without eusafe, on any computer with Java 11 or newer:"))
        add(Block.Para("1. Get the one file Recover.java from eusafe's source (eusafe-core/recovery/Recover.java). It needs nothing else."))
        add(Block.Para("2. Run it on the folder:"))
        add(Block.Mono("java Recover.java /path/to/eulock"))
        add(Block.Para("3. Type the 24 words when it asks. It prints every entry."))
    }

    /** The sheet's words outside the 24, as lines to read on a screen before printing. */
    fun text(): String = blocks().mapNotNull { b ->
        when (b) {
            is Block.Title -> b.text; is Block.Head -> "\n" + b.text; is Block.Para -> b.text; is Block.Mono -> "    " + b.text
            Block.Words -> "\n[ the 24 words, numbered ]"; Block.Gap -> null
        }
    }.joinToString("\n")

    /** "07. word": a word with its number, as both the PDF and the printer's page write it. */
    fun numbered(i: Int): String = "%2d. %s".format(i + 1, words.getOrElse(i) { "" })

    // ---- the page as a PDF -----------------------------------------------------------------

    /**
     * One A4 page, written by hand: the fourteen fonts every PDF reader and printer has (Helvetica, Courier), text
     * and one frame, no compression, no date or program name inside. The caller owns the bytes and wipes them.
     */
    fun pdf(): ByteArray {
        val c = StringBuilder()
        val left = 56.0; val right = 595.0 - 56.0
        var y = 842.0 - 64.0
        fun put(font: String, size: Double, x: Double, yy: Double, s: String) {
            c.append("BT /").append(font).append(' ').append(num(size)).append(" Tf ").append(num(x)).append(' ').append(num(yy)).append(" Td (").append(escape(s)).append(") Tj ET\n")
        }
        fun para(font: String, size: Double, s: String, bold: Boolean = false, lead: Double = size * 1.38) {
            for (line in wrap(s, right - left, size, bold)) { put(font, size, left, y, line); y -= lead }
        }
        for (b in blocks()) when (b) {
            is Block.Title -> { put("F2", 20.0, left, y, b.text); y -= 26.0 }
            is Block.Head -> { y -= 6.0; put("F2", 11.0, left, y, b.text); y -= 15.5 }
            is Block.Para -> { para("F1", 10.0, b.text); y -= 3.0 }
            is Block.Mono -> { for (line in b.text.chunked(78)) { put("F4", 10.0, left + 12, y, line); y -= 13.8 }; y -= 3.0 }
            Block.Gap -> y -= 8.0
            Block.Words -> {
                y -= 6.0
                val rows = 6; val rowH = 19.0; val top = y + 6; val h = rows * rowH + 14
                c.append("0.8 w ").append(num(left)).append(' ').append(num(top - h)).append(' ').append(num(right - left)).append(' ').append(num(h)).append(" re S\n")
                val colW = (right - left - 20) / 4
                for (i in 0 until 24) {
                    val col = i / rows; val row = i % rows
                    put("F3", 12.5, left + 12 + col * colW, top - 21 - row * rowH, numbered(i))
                }
                y = top - h - 16
            }
        }
        val content = c.toString().toByteArray(Charsets.ISO_8859_1)
        val out = ByteArrayOutputStream()
        val offsets = ArrayList<Int>()
        fun w(s: String) = out.write(s.toByteArray(Charsets.ISO_8859_1))
        fun obj(body: String) { offsets += out.size(); w("${offsets.size} 0 obj\n$body\nendobj\n") }
        w("%PDF-1.4\n")
        obj("<< /Type /Catalog /Pages 2 0 R >>")
        obj("<< /Type /Pages /Kids [3 0 R] /Count 1 >>")
        obj("<< /Type /Page /Parent 2 0 R /MediaBox [0 0 595 842] /Contents 4 0 R /Resources << /Font << /F1 5 0 R /F2 6 0 R /F3 7 0 R /F4 8 0 R >> >> >>")
        offsets += out.size(); w("4 0 obj\n<< /Length ${content.size} >>\nstream\n"); out.write(content); w("\nendstream\nendobj\n")
        for (font in listOf("Helvetica", "Helvetica-Bold", "Courier-Bold", "Courier"))
            obj("<< /Type /Font /Subtype /Type1 /BaseFont /$font /Encoding /WinAnsiEncoding >>")
        val xref = out.size()
        w("xref\n0 ${offsets.size + 1}\n0000000000 65535 f \n")
        for (o in offsets) w("%010d 00000 n \n".format(o))
        w("trailer\n<< /Size ${offsets.size + 1} /Root 1 0 R >>\nstartxref\n$xref\n%%EOF\n")
        content.fill(0)
        return out.toByteArray()
    }

    companion object {
        /** The letter as the page's fonts have it (Latin-1 as PDF's WinAnsi shares it); null for one they lack. */
        internal fun latin(ch: Char): Char? = if (ch.code in 0x20..0x7e || ch.code in 0xa0..0xff) ch else null

        private fun escape(s: String): String = buildString {
            for (ch in s) when (val l = latin(ch)) { null -> append('?'); '\\' -> append("\\\\"); '(' -> append("\\("); ')' -> append("\\)"); else -> append(l) }
        }

        private fun num(d: Double): String = if (d == Math.rint(d)) d.toLong().toString() else "%.2f".format(java.util.Locale.ROOT, d)

        /** Helvetica's widths in thousandths of the size (Adobe's font metrics); a letter not listed counts as a wide one. */
        private fun width(ch: Char): Int = when (ch) {
            ' ', '.', ',', ':', ';', '/', '!', 'f', 't', 'I', '\\' -> 278
            'i', 'j', 'l' -> 222
            '\'' -> 191
            '"' -> 355
            '(', ')', '-', 'r' -> 333
            'c', 'k', 's', 'v', 'x', 'y', 'z', 'J' -> 500
            'a', 'b', 'd', 'e', 'g', 'h', 'n', 'o', 'p', 'q', 'u', 'L', '?', '_', '#', '$' -> 556
            in '0'..'9' -> 556
            'm', 'M' -> 833
            'w', 'C', 'D', 'H', 'N', 'R', 'U' -> 722
            'A', 'B', 'E', 'K', 'P', 'S', 'V', 'X', 'Y' -> 667
            'F', 'T', 'Z' -> 611
            'G', 'O', 'Q' -> 778
            'W' -> 944
            '>', '<', '=', '+' -> 584
            else -> 700
        }

        /** [s] broken at spaces to fit [max] points at [size]; a word longer than a line is broken where it must be. */
        internal fun wrap(s: String, max: Double, size: Double, bold: Boolean = false): List<String> {
            fun w(t: String) = t.sumOf { width(it) } * size / 1000.0 * (if (bold) 1.1 else 1.0)
            val lines = ArrayList<String>(); var line = StringBuilder()
            for (word in s.split(' ')) {
                var rest = word
                while (w(rest) > max) {           // one word wider than the page
                    if (line.isNotEmpty()) { lines += line.toString(); line = StringBuilder() }
                    var n = rest.length; while (n > 1 && w(rest.substring(0, n)) > max) n--
                    lines += rest.substring(0, n); rest = rest.substring(n)
                }
                val joined = if (line.isEmpty()) rest else "$line $rest"
                if (w(joined) > max && line.isNotEmpty()) { lines += line.toString(); line = StringBuilder(rest) } else line = StringBuilder(joined)
            }
            if (line.isNotEmpty()) lines += line.toString()
            return lines
        }
    }
}
