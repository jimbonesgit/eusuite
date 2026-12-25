package com.eumeter.eureferences

/**
 * A small XML reader of our own: citation styles (CSL), their locales and Zotero's RDF are XML, and the rules run where
 * there is no Java (the add-ons). Elements, attributes, text, CDATA and comments; names keep their prefix as written.
 * No DTD is ever followed and nothing outside the text is ever fetched. What is wrong is said with its line.
 */
object XmlTree {
    class Bad(val line: Int, val what: String) : Exception("line $line: $what")

    class Node(val name: String, val attrs: Map<String, String>, /** The line its tag begins on, from 1. */ val line: Int) {
        val children = ArrayList<Node>()
        internal val own = StringBuilder()
        /** The text directly inside it (not its children's). */
        val text: String get() = own.toString()
        operator fun get(attr: String): String? = attrs[attr]
        fun child(name: String): Node? = children.firstOrNull { it.name == name }
        fun all(name: String): List<Node> = children.filter { it.name == name }
        /** Its name without a prefix. */
        val local: String get() = name.substringAfter(':')
    }

    fun parse(s: String): Node {
        var i = 0; var line = 1; var seen = 0
        fun at(p: Int): Int { while (seen < p && seen < s.length) { if (s[seen] == '\n') line++; seen++ }; return line }
        fun bad(p: Int, what: String): Nothing = throw Bad(at(p), what)
        val open = ArrayList<Node>(); var root: Node? = null
        if (s.startsWith("\uFEFF")) i = 1
        while (i < s.length) {
            val lt = s.indexOf('<', i)
            val end = if (lt < 0) s.length else lt
            if (end > i) {
                val top = open.lastOrNull()
                if (top == null) { if (s.substring(i, end).isNotBlank()) bad(i, "text outside the first element") }
                else top.own.append(unescape(s, i, end) { p, w -> bad(p, w) })
            }
            if (lt < 0) break
            i = lt
            when {
                s.startsWith("<!--", i) -> { val e = s.indexOf("-->", i + 4); if (e < 0) bad(i, "a comment that never ends"); i = e + 3 }
                s.startsWith("<![CDATA[", i) -> {
                    val e = s.indexOf("]]>", i + 9); if (e < 0) bad(i, "a CDATA part that never ends")
                    (open.lastOrNull() ?: bad(i, "text outside the first element")).own.append(s, i + 9, e); i = e + 3
                }
                s.startsWith("<?", i) -> { val e = s.indexOf("?>", i + 2); if (e < 0) bad(i, "a <? that never ends"); i = e + 2 }
                s.startsWith("<!", i) -> {
                    // a DOCTYPE: stepped over, its inside not read
                    var d = 0; var j = i
                    while (j < s.length) { if (s[j] == '[') d++ else if (s[j] == ']') d-- else if (s[j] == '>' && d <= 0) break; j++ }
                    if (j >= s.length) bad(i, "a <! that never ends"); i = j + 1
                }
                s.startsWith("</", i) -> {
                    val e = s.indexOf('>', i); if (e < 0) bad(i, "a closing tag that never ends")
                    val name = s.substring(i + 2, e).trim()
                    val top = open.removeLastOrNull() ?: bad(i, "</$name> closes nothing")
                    if (top.name != name) bad(i, "</$name> is here, but <${top.name}> from line ${top.line} is still open")
                    i = e + 1
                }
                else -> {
                    var j = i + 1
                    while (j < s.length && !s[j].isWhitespace() && s[j] != '>' && s[j] != '/') j++
                    val name = s.substring(i + 1, j)
                    if (name.isEmpty() || !(name[0].isLetter() || name[0] == '_')) bad(i, "a < that begins no tag (write &lt; for the sign itself)")
                    val attrs = LinkedHashMap<String, String>(); var closed = false
                    while (true) {
                        while (j < s.length && s[j].isWhitespace()) j++
                        if (j >= s.length) bad(i, "<$name that never ends")
                        if (s[j] == '>') { j++; break }
                        if (s[j] == '/') { if (j + 1 >= s.length || s[j + 1] != '>') bad(j, "a / in <$name> that is not its end"); closed = true; j += 2; break }
                        val a = j
                        while (j < s.length && s[j] != '=' && !s[j].isWhitespace() && s[j] != '>' && s[j] != '/') j++
                        val an = s.substring(a, j)
                        while (j < s.length && s[j].isWhitespace()) j++
                        if (j >= s.length || s[j] != '=') bad(a, "$an in <$name> has no value")
                        j++
                        while (j < s.length && s[j].isWhitespace()) j++
                        if (j >= s.length || (s[j] != '"' && s[j] != '\'')) bad(a, "the value of $an in <$name> has to stand in quotes")
                        val q = s[j]; val e = s.indexOf(q, j + 1)
                        if (e < 0) bad(a, "the value of $an in <$name> has no closing quote")
                        if (s.indexOf('<', j + 1).let { it in 0 until e }) bad(a, "the value of $an in <$name> has no closing quote")
                        if (attrs.put(an, unescape(s, j + 1, e) { p, w -> bad(p, w) }) != null) bad(a, "$an is given twice in <$name>")
                        j = e + 1
                    }
                    val n = Node(name, attrs, at(i))
                    if (open.isEmpty()) { if (root != null) bad(i, "a second first element, <$name>"); root = n } else open.last().children += n
                    if (!closed) open += n
                    i = j
                }
            }
        }
        if (open.isNotEmpty()) throw Bad(open.last().line, "<${open.last().name}> is never closed")
        return root ?: throw Bad(1, "there is nothing in it")
    }

    private fun unescape(s: String, from: Int, to: Int, bad: (Int, String) -> Nothing): String {
        if (s.indexOf('&', from).let { it < 0 || it >= to }) return s.substring(from, to)
        val sb = StringBuilder(); var i = from
        while (i < to) {
            val c = s[i]
            if (c != '&') { sb.append(c); i++; continue }
            val e = s.indexOf(';', i)
            if (e < 0 || e >= to || e - i > 12) bad(i, "a bare & (write &amp;)")
            val n = s.substring(i + 1, e)
            when {
                n == "lt" -> sb.append('<'); n == "gt" -> sb.append('>'); n == "amp" -> sb.append('&'); n == "quot" -> sb.append('"'); n == "apos" -> sb.append('\''); n == "nbsp" -> sb.append('\u00A0')
                n.startsWith("#") -> {
                    val code = (if (n.startsWith("#x") || n.startsWith("#X")) n.substring(2).toIntOrNull(16) else n.substring(1).toIntOrNull()) ?: bad(i, "&$n; is not a letter")
                    if (code >= 0x10000) { val v = code - 0x10000; sb.append((0xD800 + (v shr 10)).toChar()).append((0xDC00 + (v and 0x3FF)).toChar()) } else sb.append(code.toChar())
                }
                else -> bad(i, "&$n; is not known here")
            }
            i = e + 1
        }
        return sb.toString()
    }

    fun escape(s: String): String = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")

    /** [n] written out again, indented; what [parse] reads back to the same. A text with children keeps no blanks of its own. */
    fun write(n: Node, declaration: Boolean = true): String = StringBuilder().also { if (declaration) it.append("<?xml version=\"1.0\" encoding=\"utf-8\"?>\n"); put(it, n, 0) }.toString()
    /** The first line of a file and the tag of its first element, for a writer that writes what is in it one by one ([within]) and closes it itself. */
    fun open(to: Appendable, name: String, attrs: Map<String, String>) { to.append("<?xml version=\"1.0\" encoding=\"utf-8\"?>\n<").append(name); for ((k, v) in attrs) to.append(' ').append(k).append("=\"").append(escape(v)).append('"'); to.append(">\n") }
    fun within(to: Appendable, n: Node) = put(to, n, 1)
    private fun put(sb: Appendable, n: Node, depth: Int) {
        sb.append("  ".repeat(depth)).append('<').append(n.name)
        for ((k, v) in n.attrs) sb.append(' ').append(k).append("=\"").append(escape(v).replace("\n", "&#10;")).append('"')
        val t = if (n.children.isEmpty()) n.text else n.text.trim()
        if (n.children.isEmpty() && t.isEmpty()) { sb.append("/>\n"); return }
        sb.append('>').append(escape(t))
        if (n.children.isNotEmpty()) { sb.append('\n'); for (c in n.children) put(sb, c, depth + 1); sb.append("  ".repeat(depth)) }
        sb.append("</").append(n.name).append(">\n")
    }

    /** A node made by hand, for writing. */
    fun node(name: String, attrs: Map<String, String> = emptyMap(), text: String = "", children: List<Node> = emptyList(), line: Int = 0): Node =
        Node(name, attrs, line).also { it.own.append(text); it.children += children }
}
