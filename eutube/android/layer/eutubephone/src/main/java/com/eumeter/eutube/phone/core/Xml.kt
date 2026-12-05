package com.eumeter.eutube.phone.core

/** One element of a document: its name as written ("item", "media:content"), its attributes, what is inside. */
class XmlNode(val name: String, val attrs: Map<String, String>) {
    val children = ArrayList<XmlNode>()
    /** Text and elements inside, in the document's order. */
    internal val parts = ArrayList<Any>()

    /** The name without its prefix, lower case: "media:content" → "content". */
    val local: String = name.substringAfter(':').lowercase()
    val lower: String = name.lowercase()
    /** The text directly inside, trimmed. */
    val text: String get() = parts.filterIsInstance<String>().joinToString("").trim()
    /**
     * All the text inside, that of the elements inside included, trimmed: what a title or a
     * description says when it was written with markup that was not escaped.
     */
    val deep: String get() = StringBuilder().also { collect(it) }.toString().trim()
    private fun collect(out: StringBuilder) { for (part in parts) if (part is XmlNode) part.collect(out) else out.append(part as String) }

    internal fun say(text: String) { if (text.isNotEmpty()) parts.add(text) }
    internal fun hold(node: XmlNode) { children.add(node); parts.add(node) }

    fun attr(name: String): String? = attrs[name] ?: attrs.entries.firstOrNull { it.key.equals(name, ignoreCase = true) }?.value
    fun child(lowerName: String): XmlNode? = children.firstOrNull { it.lower == lowerName }
    fun all(lowerName: String): List<XmlNode> = children.filter { it.lower == lowerName }
    /** Every element below this one, nearest first by depth order of the document. */
    fun below(): Sequence<XmlNode> = sequence { for (c in children) { yield(c); yieldAll(c.below()) } }
}

/**
 * A forgiving reader of XML, enough for feeds as they are found: it does not stop at a tag closed
 * out of turn, an unknown entity or a missing end, and it never fetches anything a document names
 * (no DTDs, no outside entities). Pure Kotlin on purpose: the same code runs in the JVM tests and
 * on the phone, where the platform's XML parsers differ.
 */
object Xml {
    /** The document's outermost element, or null when there is none. */
    fun parse(text: String): XmlNode? {
        val top = XmlNode("", emptyMap())
        val open = ArrayList<XmlNode>().apply { add(top) }
        var i = 0
        val n = text.length
        while (i < n) {
            val lt = text.indexOf('<', i)
            if (lt < 0) { open.last().say(decode(text.substring(i))); break }
            if (lt > i) open.last().say(decode(text.substring(i, lt)))
            when {
                text.startsWith("<!--", lt) -> { i = endAfter(text, "-->", lt + 4) }
                text.startsWith("<![CDATA[", lt) -> {
                    val end = text.indexOf("]]>", lt + 9).let { if (it < 0) n else it }
                    open.last().say(text.substring(lt + 9, end))
                    i = (end + 3).coerceAtMost(n)
                }
                text.startsWith("<?", lt) -> { i = endAfter(text, "?>", lt + 2) }
                text.startsWith("<!", lt) -> { i = endOfDeclaration(text, lt + 2) }
                text.startsWith("</", lt) -> {
                    val gt = text.indexOf('>', lt).let { if (it < 0) n else it }
                    val name = text.substring(lt + 2, gt).trim().lowercase()
                    // Close the nearest open element of that name; a close with no open is passed over.
                    val at = open.indexOfLast { it.lower == name }
                    if (at > 0) while (open.size > at) open.removeAt(open.lastIndex)
                    i = (gt + 1).coerceAtMost(n)
                }
                else -> {
                    val gt = endOfTag(text, lt + 1)
                    val inside = text.substring(lt + 1, gt).trim()
                    val closed = inside.endsWith("/")
                    val body = if (closed) inside.dropLast(1) else inside
                    val nameEnd = body.indexOfFirst { it.isWhitespace() }.let { if (it < 0) body.length else it }
                    val name = body.substring(0, nameEnd)
                    if (name.isEmpty() || !(name[0].isLetter() || name[0] == '_')) {
                        open.last().say("<")        // a stray "<" in text
                        i = lt + 1
                    } else {
                        val node = XmlNode(name, attributes(body.substring(nameEnd)))
                        open.last().hold(node)
                        if (!closed) open.add(node)
                        i = (gt + 1).coerceAtMost(n)
                    }
                }
            }
        }
        return top.children.firstOrNull()
    }

    private fun endAfter(text: String, mark: String, from: Int): Int = text.indexOf(mark, from).let { if (it < 0) text.length else it + mark.length }

    /** After "<!DOCTYPE … [ … ]>" or "<!…>". */
    private fun endOfDeclaration(text: String, from: Int): Int {
        var i = from; var square = 0
        while (i < text.length) {
            when (text[i]) { '[' -> square++; ']' -> square--; '>' -> if (square <= 0) return i + 1 }
            i++
        }
        return text.length
    }

    /** The ">" that ends a tag, not one inside a quoted attribute. */
    private fun endOfTag(text: String, from: Int): Int {
        var i = from; var quote = 0.toChar()
        while (i < text.length) {
            val c = text[i]
            if (quote != 0.toChar()) { if (c == quote) quote = 0.toChar() }
            else if (c == '"' || c == '\'') quote = c
            else if (c == '>') return i
            i++
        }
        return text.length
    }

    private val ATTR = Regex("""([^\s=]+)\s*=\s*(?:"([^"]*)"|'([^']*)'|([^\s"'>]+))""")

    private fun attributes(text: String): Map<String, String> {
        if (text.isBlank()) return emptyMap()
        val out = LinkedHashMap<String, String>()
        for (m in ATTR.findAll(text)) out[m.groupValues[1]] = decode(m.groups[2]?.value ?: m.groups[3]?.value ?: m.groups[4]?.value ?: "")
        return out
    }

    private val ENTITY = Regex("&(#[0-9]+|#[xX][0-9a-fA-F]+|[A-Za-z][A-Za-z0-9]*);")
    private val NAMED = mapOf("amp" to "&", "lt" to "<", "gt" to ">", "quot" to "\"", "apos" to "'", "nbsp" to " ",
        "ndash" to "–", "mdash" to "—", "hellip" to "…", "rsquo" to "’", "lsquo" to "‘", "rdquo" to "”", "ldquo" to "“")

    /** &amp; and friends, &#38; and &#x26;. An entity it does not know stays as written. */
    fun decode(text: String): String {
        if (text.indexOf('&') < 0) return text
        return ENTITY.replace(text) { m ->
            val body = m.groupValues[1]
            when {
                body.startsWith("#x") || body.startsWith("#X") -> codePoint(body.substring(2).toIntOrNull(16)) ?: m.value
                body.startsWith("#") -> codePoint(body.substring(1).toIntOrNull()) ?: m.value
                else -> NAMED[body] ?: m.value
            }
        }
    }

    private fun codePoint(code: Int?): String? = if (code == null || code <= 0 || code > 0x10FFFF || code in 0xD800..0xDFFF) null else String(Character.toChars(code))
}
