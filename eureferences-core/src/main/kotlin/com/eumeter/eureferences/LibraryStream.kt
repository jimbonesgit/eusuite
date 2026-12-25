package com.eumeter.eureferences

import java.io.File
import java.io.Reader

/**
 * A LIBRARY FILE READ AS A STREAM (the fifth walk: our own export of 5,000 works could not be read back, because a file
 * was held whole, as text and again as everything read of it, before a work was taken from it). The file is read entry by
 * entry; what is held is the works and one entry's text. Every kind this program writes is read so, and EndNote's and
 * PubMed's, of any size the works themselves have room for. Only a list that says nothing of what it is (a .txt), and a
 * JSON that is no bare list, are still held whole: for them a host keeps a limit ([streams] says which is which).
 *
 * What is read is what [Shelf.gathered] reads of the same text, work for work (`LibraryStreamTest`): a file small enough to
 * hold goes through that.
 */
object LibraryStream {
    /** Up to here a file is simply held: every rule about odd and broken files is [Shelf.gathered]'s. */
    const val SMALL = 2L * 1024 * 1024
    /** Works read so far: a host ends the reading here (by throwing) when it has no more room. */
    fun interface Room { fun check(works: Int) }

    private enum class Form { JSON, BIB, RIS, ENW, NBIB, RDF, XML }
    private fun form(name: String, head: String): Form? {
        val n = name.lowercase(); val start = head.removePrefix("\uFEFF").trimStart()
        if (n.endsWith(".rdf") || (start.startsWith("<") && "<rdf:RDF" in start.take(3000))) return Form.RDF
        if (n.endsWith(".xml") || start.startsWith("<")) return if (EndNote.looksXml(start)) Form.XML else null
        return when {
            n.endsWith(".json") || (start.startsWith("[") && '{' in start.take(200)) -> if (start.startsWith("[")) Form.JSON else null
            n.endsWith(".bib") || n.endsWith(".bibtex") || Regex("""^\s*@\w+\s*[{(]""", RegexOption.MULTILINE).containsMatchIn(head) -> Form.BIB
            n.endsWith(".enw") || EndNote.looksTagged(head) -> Form.ENW
            n.endsWith(".nbib") || Medline.looks(head) -> Form.NBIB
            n.endsWith(".ris") || Regex("""^TY\s\s?-""", RegexOption.MULTILINE).containsMatchIn(head) -> Form.RIS
            else -> null
        }
    }
    private fun head(f: File, set: java.nio.charset.Charset): String = f.reader(set).use { r -> val b = CharArray(8192); var n = 0; while (n < b.size) { val k = r.read(b, n, b.size - n); if (k < 0) break; n += k }; String(b, 0, n) }

    /** Whether [f] is of a kind that is read entry by entry, so that its size alone is no reason to refuse it. */
    fun streams(f: File, name: String = f.name): Boolean = runCatching { form(name, head(f, FileText.writing(f).first)) != null }.getOrDefault(false)

    /** What [f] holds, and what the person is told of how it was written ([FileText]). Throws as [Shelf.gathered] and [FileText.read] do, and whatever [room] throws. */
    fun gathered(f: File, beside: String = "", room: Room = Room {}): Pair<Gathered, String?> {
        if (f.length() <= SMALL) { val r = FileText.read(f); return Shelf.gathered(f.name, r.text, beside) to r.said }
        val (set, said) = FileText.writing(f)
        val form = form(f.name, head(f, set)) ?: run { val r = FileText.read(f); return Shelf.gathered(f.name, r.text, beside) to r.said }
        f.reader(set).buffered(1 shl 16).use { r ->
            return when (form) {
                Form.JSON -> json(r, room); Form.BIB -> BibTex.gathered(pieces(r), beside) { room.check(it) }.of(Out.BIBLATEX)
                Form.RIS -> RisFull.read(lines(r, room)).of(Out.RIS); Form.ENW -> EndNote.tagged(lines(r, room)); Form.NBIB -> Medline.read(lines(r, room))
                Form.RDF -> kind("a Zotero RDF export") { ZoteroRdf.read(beside) { nodes(f, set, room) { depth, _ -> depth == 1 } }.of(Out.RDF) }
                Form.XML -> kind("an EndNote XML export") { EndNote.records(nodes(f, set, room) { _, name -> name == "record" }) }
            } to said
        }
    }
    private fun lines(r: java.io.BufferedReader, room: Room): Sequence<String> = r.lineSequence().withIndex().map { (n, l) -> if (n % 20_000 == 19_999) room.check(-1); l }

    /** The text of a .bib in pieces of a megabyte or so, each beginning where a line begins an entry; with the line each begins at. */
    private fun pieces(r: java.io.BufferedReader): Sequence<Pair<Int, String>> = sequence {
        val sb = StringBuilder(); var line = 0; var from = 1
        while (true) { val l = r.readLine() ?: break; line++
            if (sb.length > 1 shl 20 && BibTex.begins(l)) { yield(from to sb.toString()); sb.setLength(0); from = line }
            sb.append(l).append('\n') }
        if (sb.isNotEmpty()) yield(from to sb.toString())
    }

    private fun <T> kind(what: String, read: () -> T): T = try { read() } catch (e: XmlTree.Bad) { throw Shelf.Unread(what, e.message ?: "it is not XML") } catch (e: Json.Bad) { throw Shelf.Unread(what, e.message ?: "it cannot be read") }

    /**
     * The elements of an XML file that [take] says (by how many stand around it, and its name without a prefix), one after
     * another, each read whole by [XmlTree] and let go again. A tag is one from its < to its >, with what stands in quotes passed over.
     */
    private fun nodes(f: File, set: java.nio.charset.Charset, room: Room, take: (Int, String) -> Boolean): Sequence<XmlTree.Node> = sequence {
        f.reader(set).buffered(1 shl 16).use { r ->
            var line = 1; var depth = 0; var count = 0; val tag = StringBuilder(); var sb: StringBuilder? = null; var from = 0; var at = 0
            fun next(): Int { val c = r.read(); if (c == '\n'.code) line++; return c }
            while (true) {
                val c = next(); if (c < 0) break
                if (c != '<'.code) { sb?.append(c.toChar()); continue }
                val began = line; tag.setLength(0); tag.append('<'); var quote = 0; var done = false
                while (!done) { val d = next(); if (d < 0) throw XmlTree.Bad(began, "a tag that never ends"); tag.append(d.toChar())
                    when { tag.startsWith("<!--") -> done = tag.length > 6 && tag.endsWith("-->"); tag.startsWith("<![CDATA[") -> done = tag.endsWith("]]>"); tag.startsWith("<?") -> done = tag.endsWith("?>")
                        quote != 0 -> if (d == quote) quote = 0; d == '"'.code || d == '\''.code -> if (!tag.startsWith("<!")) quote = d; d == '>'.code -> done = true } }
                if (tag.startsWith("<!") || tag.startsWith("<?")) { if (!tag.startsWith("<!--")) sb?.append(tag); continue }
                if (tag.startsWith("</")) { depth--; sb?.append(tag); if (sb != null && depth == at) { yield(read(sb!!, from)); sb = null; if (++count % 1000 == 0) room.check(count) }; continue }
                val alone = tag.endsWith("/>"); val name = tag.substring(1).takeWhile { !it.isWhitespace() && it != '>' && it != '/' }.substringAfter(':')
                if (sb == null && take(depth, name)) { sb = StringBuilder(); at = depth; from = began }
                sb?.append(tag); if (!alone) depth++ else if (sb != null && depth == at) { yield(read(sb!!, from)); sb = null }
            }
            if (depth > 0) throw XmlTree.Bad(if (sb != null) from else line, "an element that is never closed (the file may be cut off)")
        }
    }
    private fun read(sb: StringBuilder, from: Int): XmlTree.Node = try { XmlTree.parse(sb.toString()) } catch (e: XmlTree.Bad) { throw XmlTree.Bad(from + e.line - 1, e.what) }

    /** A list of entries, one at a time. */
    private fun json(r: Reader, room: Room): Gathered {
        val out = ArrayList<Any?>(); var cut: Json.Bad? = null
        try { items(r) { v -> out += v; if (out.size % 1000 == 0) room.check(out.size) } } catch (e: Json.Bad) { cut = e }
        if (cut != null && out.none { Json.obj(it) != null }) throw Shelf.Unread("JSON", cut.message ?: "it cannot be read")
        return Shelf.entries(out, cut)
    }

    /**
     * Each value of the list [r] holds, in turn; the text of one is all that is held. Throws [Json.Bad] where the text is broken,
     * with the line it is on in the whole file; what stood before that has been given.
     */
    fun items(r: Reader, each: (Any?) -> Unit) {
        val buf = CharArray(1 shl 16); var n = 0; var at = 0; var line = 1
        fun next(): Int { if (at >= n) { n = r.read(buf); at = 0; if (n <= 0) return -1 }; val c = buf[at++]; if (c == '\n') line++; return c.code }
        fun blank(c: Int) = c == 0xFEFF || c.toChar().isWhitespace()
        fun bad(what: String): Nothing = throw Json.Bad("line $line: $what", line)
        var c = next(); while (c >= 0 && blank(c)) c = next()
        if (c != '['.code) bad("this is not a list")
        c = next(); while (c >= 0 && blank(c)) c = next()
        if (c == ']'.code) return
        val sb = StringBuilder()
        while (true) {
            while (c >= 0 && blank(c)) c = next()
            if (c < 0) bad("the list is never closed with ]")
            // one value: up to the , or ] that stands outside every list, entry and text of it
            sb.setLength(0); val from = line; var depth = 0; var quoted = false; var escaped = false
            while (true) {
                if (c < 0) break
                val ch = c.toChar()
                if (quoted) { if (escaped) escaped = false else if (ch == '\\') escaped = true else if (ch == '"') quoted = false }
                else if (ch == '"') quoted = true else if (ch == '{' || ch == '[') depth++
                else if (depth == 0 && (ch == ',' || ch == ']')) break else if (ch == '}' || ch == ']') depth--
                sb.append(ch); c = next()
            }
            val v = try { Json.parse(sb.toString()) } catch (e: Json.Bad) { val l = from + maxOf(e.line, 1) - 1; throw Json.Bad("line $l: " + e.message.orEmpty().substringAfter(": "), l) }
            each(v)
            if (c < 0) bad("the list is never closed with ]")
            if (c == ']'.code) { c = next(); while (c >= 0 && blank(c)) c = next(); if (c >= 0) bad("there is more text after the end of the JSON"); return }
            c = next()
        }
    }
}
