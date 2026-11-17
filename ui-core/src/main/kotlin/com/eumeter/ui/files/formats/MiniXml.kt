package com.eumeter.ui.files.formats

/**
 * A SMALL XML READER for the document formats (docx, xlsx, pptx, odt, ods,
 * odp, epub): the same code on Android and the desktop JVM, tested on the
 * JVM, with no platform parser underneath — Android's and the JDK's differ
 * in exactly the namespace details these formats lean on.
 *
 * Pull style: [next] moves to the next start tag, end tag or text. Names are
 * given without their prefix ([name]) and with it ([qname]); an empty
 * element (`<a/>`) is a START followed by an END. Entities are decoded; no
 * DTD is ever read, nothing is ever fetched. [start]/[end] are the event's
 * offsets in the source, which is what lets an edit change one paragraph of
 * a document and leave every other character of it as it was.
 */
class MiniXml(val src: String) {
    enum class Type { START, END, TEXT, EOF }

    var type = Type.EOF; private set
    /** The tag's name without its prefix ("p" for `w:p`); "" for text. */
    var name = ""; private set
    /** The tag's name as written ("w:p"). */
    var qname = ""; private set
    /** Decoded text (TEXT events). */
    var text = ""; private set
    /** Where this event begins and ends in [src] (end exclusive). For an empty element both events cover the whole tag. */
    var start = 0; private set
    var end = 0; private set
    /** The START came from an empty element (`<a/>`). */
    var empty = false; private set
    /** How many elements are open after this event. */
    var depth = 0; private set

    private val attrNames = ArrayList<String>()
    private val attrValues = ArrayList<String>()
    private var pos = 0
    private var pendingEnd = false

    /** An attribute by its name without prefix ("val" for `w:val`), or by its full name; null when absent. */
    fun attr(local: String): String? {
        for (i in attrNames.indices) { val n = attrNames[i]; if (n == local || n.substringAfter(':') == local) return attrValues[i] }
        return null
    }

    fun next(): Type {
        if (pendingEnd) { pendingEnd = false; type = Type.END; depth--; return type }
        val s = src
        while (pos < s.length) {
            if (s[pos] != '<') {
                val lt = s.indexOf('<', pos).let { if (it < 0) s.length else it }
                start = pos; end = lt; text = decodeEntities(s, pos, lt); name = ""; qname = ""; pos = lt
                type = Type.TEXT; return type
            }
            when {
                s.startsWith("<!--", pos) -> { pos = s.indexOf("-->", pos + 4).let { if (it < 0) s.length else it + 3 } }
                s.startsWith("<![CDATA[", pos) -> {
                    val close = s.indexOf("]]>", pos + 9).let { if (it < 0) s.length else it }
                    start = pos; text = s.substring(pos + 9, close); pos = minOf(s.length, close + 3); end = pos
                    name = ""; qname = ""; type = Type.TEXT; return type
                }
                s.startsWith("<?", pos) -> { pos = s.indexOf("?>", pos + 2).let { if (it < 0) s.length else it + 2 } }
                s.startsWith("<!", pos) -> {
                    // DOCTYPE, with or without an internal subset: skipped whole, never read
                    var i = pos + 2; var square = 0
                    while (i < s.length) { val c = s[i]; if (c == '[') square++ else if (c == ']') square-- else if (c == '>' && square <= 0) break; i++ }
                    pos = minOf(s.length, i + 1)
                }
                s.startsWith("</", pos) -> {
                    val gt = s.indexOf('>', pos).let { if (it < 0) s.length else it }
                    start = pos; end = minOf(s.length, gt + 1)
                    qname = s.substring(minOf(pos + 2, gt), gt).trim(); name = qname.substringAfter(':'); pos = end
                    type = Type.END; depth--; return type
                }
                else -> { readStart(); return type }
            }
        }
        start = s.length; end = s.length; type = Type.EOF
        return type
    }

    private fun readStart() {
        val s = src
        start = pos
        var i = pos + 1
        while (i < s.length && !s[i].isWhitespace() && s[i] != '>' && s[i] != '/') i++
        qname = s.substring(pos + 1, i); name = qname.substringAfter(':')
        attrNames.clear(); attrValues.clear(); empty = false
        while (i < s.length) {
            while (i < s.length && s[i].isWhitespace()) i++
            if (i >= s.length) break
            val c = s[i]
            if (c == '>') { i++; break }
            if (c == '/') { empty = true; i++; continue }
            val ns = i
            while (i < s.length && s[i] != '=' && !s[i].isWhitespace() && s[i] != '>' && s[i] != '/') i++
            val an = s.substring(ns, i)
            while (i < s.length && s[i].isWhitespace()) i++
            if (i < s.length && s[i] == '=') {
                i++
                while (i < s.length && s[i].isWhitespace()) i++
                if (i < s.length && (s[i] == '"' || s[i] == '\'')) {
                    val q = s[i]; val close = s.indexOf(q, i + 1).let { if (it < 0) s.length else it }
                    attrNames += an; attrValues += decodeEntities(s, i + 1, close); i = minOf(s.length, close + 1)
                } else {
                    val vs = i
                    while (i < s.length && !s[i].isWhitespace() && s[i] != '>') i++
                    attrNames += an; attrValues += decodeEntities(s, vs, i)
                }
            } else if (an.isNotEmpty()) { attrNames += an; attrValues += "" }
        }
        pos = i; end = i
        type = Type.START; depth++
        if (empty) pendingEnd = true
    }

    /** After a START: moves past its matching END (everything inside is skipped). */
    fun skip() {
        if (type != Type.START) return
        val target = depth - 1
        while (true) { val t = next(); if (t == Type.EOF || (t == Type.END && depth == target)) return }
    }

    /** After a START: all the text inside it, tags dropped; ends on its matching END. */
    fun innerText(): String {
        if (type != Type.START) return ""
        val target = depth - 1
        val sb = StringBuilder()
        while (true) {
            val t = next()
            if (t == Type.EOF || (t == Type.END && depth == target)) return sb.toString()
            if (t == Type.TEXT) sb.append(text)
        }
    }

    /** A small tree, for the small parts (relationships, manifests, styles). */
    class Node(val name: String, val attrs: Map<String, String>, val children: List<Node>, val text: String) {
        fun attr(local: String): String? = attrs[local] ?: attrs.entries.firstOrNull { it.key.substringAfter(':') == local }?.value
        fun child(name: String): Node? = children.firstOrNull { it.name == name }
        fun all(name: String): List<Node> = children.filter { it.name == name }
        /** Every descendant called [name], in document order. */
        fun find(name: String, into: MutableList<Node> = ArrayList()): List<Node> {
            for (c in children) { if (c.name == name) into += c; c.find(name, into) }
            return into
        }
        /** This element's text and all its descendants'. */
        fun deepText(): String = if (children.isEmpty()) text else buildString { append(text); children.forEach { append(it.deepText()) } }
    }

    companion object {
        /** The root element of [xml] as a tree, or null when there is none. */
        fun tree(xml: String): Node? {
            val x = MiniXml(xml)
            while (true) { val t = x.next(); if (t == Type.EOF) return null; if (t == Type.START) return x.node() }
        }

        /**
         * XML bytes as text: a byte-order mark decides, else the declared
         * encoding, else UTF-8 (what every format here writes).
         */
        fun decode(bytes: ByteArray): String {
            fun at(i: Int) = if (i < bytes.size) bytes[i].toInt() and 0xFF else -1
            return when {
                at(0) == 0xEF && at(1) == 0xBB && at(2) == 0xBF -> String(bytes, 3, bytes.size - 3, Charsets.UTF_8)
                at(0) == 0xFF && at(1) == 0xFE -> String(bytes, 2, bytes.size - 2, Charsets.UTF_16LE)
                at(0) == 0xFE && at(1) == 0xFF -> String(bytes, 2, bytes.size - 2, Charsets.UTF_16BE)
                else -> {
                    val head = String(bytes, 0, minOf(bytes.size, 200), Charsets.ISO_8859_1)
                    val declared = Regex("""<\?xml[^>]*encoding\s*=\s*["']([A-Za-z0-9._-]+)["']""").find(head)?.groupValues?.get(1)
                    val cs = declared?.let { runCatching { java.nio.charset.Charset.forName(it) }.getOrNull() } ?: Charsets.UTF_8
                    String(bytes, cs)
                }
            }
        }

        /** [text] safe to put between tags or in an attribute. */
        fun escape(text: String): String {
            if (text.none { it == '&' || it == '<' || it == '>' || it == '"' }) return text
            val sb = StringBuilder(text.length + 16)
            for (c in text) when (c) { '&' -> sb.append("&amp;"); '<' -> sb.append("&lt;"); '>' -> sb.append("&gt;"); '"' -> sb.append("&quot;"); else -> sb.append(c) }
            return sb.toString()
        }

        internal fun decodeEntities(s: String, from: Int, to: Int): String {
            val amp = s.indexOf('&', from)
            if (amp < 0 || amp >= to) return s.substring(from, to)
            val sb = StringBuilder(to - from)
            var i = from
            while (i < to) {
                val c = s[i]
                if (c != '&') { sb.append(c); i++; continue }
                val semi = s.indexOf(';', i + 1)
                if (semi < 0 || semi >= to || semi - i > 12) { sb.append(c); i++; continue }
                val ent = s.substring(i + 1, semi)
                val rep: String? = when {
                    ent == "amp" -> "&"; ent == "lt" -> "<"; ent == "gt" -> ">"; ent == "quot" -> "\""; ent == "apos" -> "'"
                    ent.startsWith("#x") || ent.startsWith("#X") -> ent.substring(2).toIntOrNull(16)?.let(::codePoint)
                    ent.startsWith("#") -> ent.substring(1).toIntOrNull()?.let(::codePoint)
                    else -> HtmlEntities.named(ent)
                }
                if (rep == null) { sb.append(c); i++ } else { sb.append(rep); i = semi + 1 }
            }
            return sb.toString()
        }

        private fun codePoint(cp: Int): String? = if (cp in 1..0x10FFFF && cp !in 0xD800..0xDFFF) String(Character.toChars(cp)) else null
    }

    /** With the reader on a START: that element as a [Node]; ends on its matching END. */
    fun node(): Node {
        val n = name
        val a = LinkedHashMap<String, String>()
        for (i in attrNames.indices) a[attrNames[i]] = attrValues[i]
        val kids = ArrayList<Node>()
        val sb = StringBuilder()
        val target = depth - 1
        while (true) {
            val t = next()
            if (t == Type.EOF || (t == Type.END && depth == target)) break
            if (t == Type.TEXT) sb.append(text) else if (t == Type.START) kids += node()
        }
        return Node(n, a, kids, sb.toString())
    }
}

/** The named entities HTML and XHTML books lean on (XML's own five are handled by the reader). */
internal object HtmlEntities {
    private val map = mapOf(
        "nbsp" to " ", "copy" to "©", "reg" to "®", "trade" to "™", "hellip" to "…", "mdash" to "—", "ndash" to "–",
        "lsquo" to "‘", "rsquo" to "’", "ldquo" to "“", "rdquo" to "”", "sbquo" to "‚", "bdquo" to "„", "laquo" to "«", "raquo" to "»",
        "bull" to "•", "middot" to "·", "deg" to "°", "plusmn" to "±", "times" to "×", "divide" to "÷", "frac12" to "½", "frac14" to "¼", "frac34" to "¾",
        "euro" to "€", "pound" to "£", "yen" to "¥", "cent" to "¢", "sect" to "§", "para" to "¶", "dagger" to "†", "Dagger" to "‡",
        "larr" to "←", "rarr" to "→", "uarr" to "↑", "darr" to "↓", "harr" to "↔", "le" to "≤", "ge" to "≥", "ne" to "≠", "asymp" to "≈",
        "micro" to "µ", "shy" to "", "ensp" to " ", "emsp" to " ", "thinsp" to " ", "zwnj" to "", "zwj" to "", "prime" to "′", "Prime" to "″",
        "aacute" to "á", "eacute" to "é", "iacute" to "í", "oacute" to "ó", "uacute" to "ú", "agrave" to "à", "egrave" to "è", "igrave" to "ì",
        "ograve" to "ò", "ugrave" to "ù", "acirc" to "â", "ecirc" to "ê", "icirc" to "î", "ocirc" to "ô", "ucirc" to "û", "auml" to "ä",
        "euml" to "ë", "iuml" to "ï", "ouml" to "ö", "uuml" to "ü", "ccedil" to "ç", "ntilde" to "ñ", "aring" to "å", "oslash" to "ø",
        "aelig" to "æ", "szlig" to "ß", "Aacute" to "Á", "Eacute" to "É", "Iacute" to "Í", "Oacute" to "Ó", "Uacute" to "Ú", "Auml" to "Ä",
        "Ouml" to "Ö", "Uuml" to "Ü", "Ccedil" to "Ç", "Ntilde" to "Ñ", "Aring" to "Å", "Oslash" to "Ø", "AElig" to "Æ", "iexcl" to "¡", "iquest" to "¿",
    )
    fun named(name: String): String? = map[name]
}
