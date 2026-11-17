package com.eumeter.ui.files.formats

import java.nio.charset.Charset

/**
 * A SAVED E-MAIL (.eml): who, when, what about; the message as text (its
 * plain part, or its HTML part read as a document — never run, nothing
 * fetched); and its attachments, each of which opens like any other file.
 */
object Eml {
    class Attachment(val name: String, val mime: String, val bytes: ByteArray)
    class Mail(
        /** From, To, Cc, Date, Subject… as (label, value), in reading order. */
        val headers: List<Pair<String, String>>,
        val body: List<Block>,
        val attachments: List<Attachment>,
    ) { val subject: String? get() = headers.firstOrNull { it.first == "Subject" }?.second }

    private class Part(val headers: Map<String, String>, val body: String)

    fun read(bytes: ByteArray): Mail {
        // bytes kept one to one; each part is decoded by the charset it names
        val raw = String(bytes, Charsets.ISO_8859_1)
        val top = part(raw)
        if (top.headers.isEmpty() || listOf("from", "subject", "date", "to", "received", "mime-version").none { it in top.headers })
            throw FormatException("This doesn't look like a saved e-mail.")
        val texts = ArrayList<Pair<String, String>>()          // (subtype, decoded text)
        val files = ArrayList<Attachment>()
        walk(top, texts, files, 0)
        val plain = texts.firstOrNull { it.first == "plain" }?.second
        val html = texts.firstOrNull { it.first == "html" }?.second
        val body: List<Block> = when {
            plain != null && plain.isNotBlank() -> plain.replace("\r\n", "\n").trimEnd().split(Regex("\n{2,}")).map { para ->
                Block.Para(listOf(Span(para)), quote = para.lineSequence().all { it.startsWith(">") })
            }
            html != null -> HtmlDoc.read(html) { src ->
                // pictures carried inside the mail itself ("cid:") show; anything on the network does not
                if (!src.startsWith("cid:", ignoreCase = true)) null
                else files.firstOrNull { it.name == src.substring(4) || it.mime.endsWith(";cid=" + src.substring(4)) }?.bytes
            }.blocks
            else -> emptyList()
        }
        val show = listOf("from" to "From", "to" to "To", "cc" to "Cc", "bcc" to "Bcc", "reply-to" to "Reply to", "date" to "Date", "subject" to "Subject")
        val headers = show.mapNotNull { (k, label) -> top.headers[k]?.let { label to decodeWords(it) } }
        return Mail(headers, body, files.map { Attachment(it.name, it.mime.substringBefore(";cid="), it.bytes) })
    }

    private fun part(raw: String): Part {
        // no headers at all (a part may begin with its blank line): everything is body
        if (raw.startsWith("\r\n")) return Part(emptyMap(), raw.substring(2))
        if (raw.startsWith("\n")) return Part(emptyMap(), raw.substring(1))
        val split = Regex("\r?\n\r?\n").find(raw)
        val head = if (split == null) raw else raw.substring(0, split.range.first)
        val body = if (split == null) "" else raw.substring(split.range.last + 1)
        val headers = LinkedHashMap<String, String>()
        var name: String? = null
        val value = StringBuilder()
        fun put() { name?.let { n -> headers.putIfAbsent(n, value.toString().trim()) }; name = null; value.setLength(0) }
        for (line in head.split(Regex("\r?\n"))) {
            if (line.startsWith(" ") || line.startsWith("\t")) { value.append(' ').append(line.trim()); continue }
            put()
            val colon = line.indexOf(':')
            if (colon <= 0 || line.substring(0, colon).any { it.isWhitespace() }) continue
            name = line.substring(0, colon).lowercase(); value.append(line.substring(colon + 1))
        }
        put()
        return Part(headers, body)
    }

    private fun param(header: String?, key: String): String? = header?.let {
        Regex("""(?i);\s*$key\*?\s*=\s*(?:"([^"]*)"|([^;\s]+))""").find(it)?.let { m -> (m.groups[1] ?: m.groups[2])?.value }
    }

    private fun walk(p: Part, texts: MutableList<Pair<String, String>>, files: MutableList<Attachment>, depth: Int) {
        val ct = p.headers["content-type"] ?: "text/plain"
        val type = ct.substringBefore(';').trim().lowercase()
        if (type.startsWith("multipart/") && depth < 12) {
            val boundary = param(ct, "boundary") ?: return
            val pieces = p.body.split("--$boundary")
            for (piece in pieces.drop(1)) {
                if (piece.startsWith("--")) break
                // the rest of the boundary's own line goes; what follows is the part (headers, a blank line, its body)
                walk(part(piece.substringAfter('\n', "")), texts, files, depth + 1)
            }
            return
        }
        val data = body(p)
        val disposition = p.headers["content-disposition"].orEmpty()
        val name = (param(disposition, "filename") ?: param(ct, "name"))?.let(::decodeWords)?.let { n ->
            // a name written the RFC 2231 way: charset'lang'percent-encoded
            if (Regex("^[A-Za-z0-9-]+'[^']*'").containsMatchIn(n)) runCatching { java.net.URLDecoder.decode(n.substringAfterLast('\''), n.substringBefore('\'')) }.getOrDefault(n) else n
        }
        val cid = p.headers["content-id"]?.trim()?.trim('<', '>')
        if (type == "message/rfc822" && depth < 12) { files += Attachment(name ?: "Forwarded message.eml", type, data); return }
        val isText = type == "text/plain" || type == "text/html"
        if (isText && name == null && !disposition.trim().startsWith("attachment", ignoreCase = true)) {
            val cs = param(ct, "charset")?.let { runCatching { Charset.forName(it) }.getOrNull() }
                ?: if (com.eumeter.ui.files.TextEdit.isUtf8(data)) Charsets.UTF_8 else runCatching { Charset.forName("windows-1252") }.getOrDefault(Charsets.ISO_8859_1)
            texts += type.substringAfter('/') to String(data, cs)
        } else files += Attachment(name ?: cid ?: ("Attachment " + (files.size + 1)), type + (cid?.let { ";cid=$it" } ?: ""), data)
    }

    private fun body(p: Part): ByteArray = when (p.headers["content-transfer-encoding"]?.trim()?.lowercase()) {
        "base64" -> base64(p.body)
        "quoted-printable" -> quotedPrintable(p.body, underscoreIsSpace = false)
        else -> p.body.trimEnd('\r', '\n').toByteArray(Charsets.ISO_8859_1)
    }

    /** Base64 (and its URL form), forgiving of line breaks and missing padding. Written out: the platform decoder refuses both. */
    internal fun base64(s: String): ByteArray {
        val out = java.io.ByteArrayOutputStream(s.length * 3 / 4)
        var acc = 0; var bits = 0
        for (c in s) {
            val v = when (c) { in 'A'..'Z' -> c - 'A'; in 'a'..'z' -> c - 'a' + 26; in '0'..'9' -> c - '0' + 52; '+', '-' -> 62; '/', '_' -> 63; else -> -1 }
            if (v < 0) continue
            acc = (acc shl 6) or v; bits += 6
            if (bits >= 8) { bits -= 8; out.write((acc shr bits) and 0xFF) }
        }
        return out.toByteArray()
    }

    internal fun quotedPrintable(s: String, underscoreIsSpace: Boolean): ByteArray {
        val out = java.io.ByteArrayOutputStream(s.length)
        var i = 0
        while (i < s.length) {
            val c = s[i]
            if (c == '=') {
                if (i + 1 < s.length && s[i + 1] == '\n') { i += 2; continue }
                if (i + 2 < s.length && s[i + 1] == '\r' && s[i + 2] == '\n') { i += 3; continue }
                val v = if (i + 2 < s.length) s.substring(i + 1, i + 3).toIntOrNull(16) else null
                if (v != null) { out.write(v); i += 3; continue }
            }
            out.write(if (underscoreIsSpace && c == '_') 0x20 else c.code and 0xFF)
            i++
        }
        return out.toByteArray()
    }

    /** "=?UTF-8?B?…?=" and "=?iso-8859-1?Q?…?=" in a header, as the words they stand for. */
    internal fun decodeWords(s: String): String {
        val word = Regex("""=\?([^?\s]+)\?([bBqQ])\?([^?\s]*)\?=""")
        // white space between two encoded words is not part of the text
        val joined = s.replace(Regex("""(\?=)\s+(=\?)"""), "$1$2")
        val decoded = word.replace(joined) { m ->
            val cs = runCatching { Charset.forName(m.groupValues[1].substringBefore('*')) }.getOrNull() ?: return@replace m.value
            val data = if (m.groupValues[2].lowercase() == "b") base64(m.groupValues[3]) else quotedPrintable(m.groupValues[3], underscoreIsSpace = true)
            String(data, cs)
        }
        // a header that carries raw UTF-8 (many do) reads as UTF-8
        return if (decoded.any { it.code in 0x80..0xFF } && decoded.all { it.code < 0x100 }) {
            val b = decoded.toByteArray(Charsets.ISO_8859_1)
            if (com.eumeter.ui.files.TextEdit.isUtf8(b)) String(b, Charsets.UTF_8) else decoded
        } else decoded
    }
}

/** One thing in a calendar or contacts file, as a card of labelled lines. */
class Card(val title: String, val kind: String, val fields: List<Pair<String, String>>)

/**
 * CALENDAR FILES (.ics) AND CONTACT CARDS (.vcf) as readable cards: each
 * event, task or person with its fields under plain labels. Dates and times
 * are shown as written (with their zone when the file names one) — nothing
 * is converted, so nothing can be converted wrongly.
 */
object Cards {
    private class Prop(val name: String, val params: Map<String, String>, val value: String)

    private fun props(text: String): List<Prop> {
        // a line that begins with a space or tab continues the one before
        val lines = ArrayList<String>()
        for (l in text.replace("\r\n", "\n").replace('\r', '\n').split('\n')) {
            if ((l.startsWith(" ") || l.startsWith("\t")) && lines.isNotEmpty()) lines[lines.size - 1] = lines.last() + l.substring(1)
            // vCard 2.1's quoted-printable soft break
            else if (lines.isNotEmpty() && lines.last().endsWith("=") && lines.last().contains("QUOTED-PRINTABLE", ignoreCase = true)) lines[lines.size - 1] = lines.last().dropLast(1) + l
            else lines += l
        }
        return lines.mapNotNull { line ->
            // the first colon outside quotes ends the name and its parameters
            var q = false; var colon = -1
            for (i in line.indices) { val c = line[i]; if (c == '"') q = !q else if (c == ':' && !q) { colon = i; break } }
            if (colon <= 0) return@mapNotNull null
            val head = line.substring(0, colon).split(';')
            val params = LinkedHashMap<String, String>()
            for (p in head.drop(1)) { val eq = p.indexOf('='); val (k, v) = if (eq > 0) p.substring(0, eq).uppercase() to p.substring(eq + 1).trim('"') else "TYPE" to p; params[k] = params[k]?.let { "$it,$v" } ?: v }
            var value = line.substring(colon + 1)
            if (params["ENCODING"].equals("QUOTED-PRINTABLE", ignoreCase = true)) {
                val cs = params["CHARSET"]?.let { runCatching { java.nio.charset.Charset.forName(it) }.getOrNull() } ?: Charsets.UTF_8
                value = String(Eml.quotedPrintable(value, underscoreIsSpace = false), cs)
            }
            Prop(head[0].substringAfterLast('.').uppercase(), params, value)
        }
    }

    private fun unescape(v: String): String {
        val sb = StringBuilder(v.length)
        var i = 0
        while (i < v.length) {
            val c = v[i]
            if (c == '\\' && i + 1 < v.length) { when (v[i + 1]) { 'n', 'N' -> sb.append('\n'); else -> sb.append(v[i + 1]) }; i += 2 } else { sb.append(c); i++ }
        }
        return sb.toString()
    }

    /** "20261117T093000Z" → "2026-11-17 09:30 UTC"; "20261117" → "2026-11-17"; anything else as written. */
    internal fun whenText(value: String, tzid: String?): String {
        val m = Regex("""^(\d{4})-?(\d{2})-?(\d{2})(?:T(\d{2}):?(\d{2})(?::?(\d{2}))?(Z)?)?$""").find(value.trim()) ?: return value
        val (y, mo, d, h, mi, s, z) = m.destructured
        val day = "$y-$mo-$d"
        if (h.isEmpty()) return day
        return "$day $h:$mi" + (if (s.isNotEmpty() && s != "00") ":$s" else "") + (if (z.isNotEmpty()) " UTC" else tzid?.let { " ($it)" } ?: "")
    }

    private fun person(p: Prop): String {
        val who = p.value.removePrefix("mailto:").removePrefix("MAILTO:")
        return p.params["CN"]?.takeIf { it.isNotBlank() && !it.equals(who, ignoreCase = true) }?.let { "$it <$who>" } ?: who
    }

    fun readIcs(text: String): List<Card> {
        val all = props(text)
        if (all.none { it.name == "BEGIN" && it.value.equals("VCALENDAR", ignoreCase = true) }) throw FormatException("This doesn't look like a calendar file.")
        val cards = ArrayList<Card>()
        var kind: String? = null; var cur = ArrayList<Prop>(); var nested = 0
        for (p in all) {
            val v = p.value.uppercase()
            if (p.name == "BEGIN") {
                if (kind != null) nested++                                   // an alarm inside an event: not a card of its own
                else if (v == "VEVENT" || v == "VTODO" || v == "VJOURNAL") { kind = v; cur = ArrayList() }
                continue
            }
            if (p.name == "END") {
                if (kind != null && nested > 0) nested--
                else if (kind != null && v == kind) {
                    val fields = ArrayList<Pair<String, String>>()
                    fun one(name: String) = cur.firstOrNull { it.name == name }
                    fun date(name: String, label: String) = one(name)?.let { fields += label to whenText(it.value, it.params["TZID"]) }
                    date("DTSTART", if (kind == "VTODO") "Start" else "Starts"); date("DTEND", "Ends"); date("DUE", "Due")
                    one("DURATION")?.let { fields += "Lasts" to it.value.removePrefix("P").removePrefix("T").lowercase() }
                    one("RRULE")?.let { fields += "Repeats" to it.value }
                    one("LOCATION")?.let { fields += "Where" to unescape(it.value) }
                    one("STATUS")?.let { fields += "Status" to it.value.lowercase().replaceFirstChar { c -> c.uppercase() } }
                    one("ORGANIZER")?.let { fields += "Organiser" to person(it) }
                    cur.filter { it.name == "ATTENDEE" }.takeIf { it.isNotEmpty() }?.let { a -> fields += "With" to a.joinToString("\n") { person(it) } }
                    one("URL")?.let { fields += "Link" to it.value }
                    one("DESCRIPTION")?.let { d -> unescape(d.value).trim().takeIf { it.isNotEmpty() }?.let { fields += "Notes" to it } }
                    val label = when (kind) { "VTODO" -> "Task"; "VJOURNAL" -> "Journal entry"; else -> "Event" }
                    cards += Card(one("SUMMARY")?.let { unescape(it.value) }?.takeIf { it.isNotBlank() } ?: "(no title)", label, fields)
                    kind = null
                }
                continue
            }
            if (kind != null && nested == 0) cur += p
        }
        return cards
    }

    fun readVcf(text: String): List<Card> {
        val all = props(text)
        if (all.none { it.name == "BEGIN" && it.value.equals("VCARD", ignoreCase = true) }) throw FormatException("This doesn't look like a contact card.")
        val cards = ArrayList<Card>()
        var cur: ArrayList<Prop>? = null
        fun kindOf(p: Prop): String = p.params["TYPE"].orEmpty().split(',').map { it.trim().lowercase() }
            .filter { it.isNotEmpty() && it != "pref" && it != "voice" && it != "internet" && !it.startsWith("x-") }.joinToString(", ")
        fun labelled(base: String, p: Prop) = kindOf(p).let { if (it.isEmpty()) base else "$base ($it)" }
        for (p in all) {
            when {
                p.name == "BEGIN" && p.value.equals("VCARD", true) -> cur = ArrayList()
                p.name == "END" && p.value.equals("VCARD", true) -> {
                    val c = cur ?: continue
                    cur = null
                    fun one(name: String) = c.firstOrNull { it.name == name }
                    val fields = ArrayList<Pair<String, String>>()
                    val n = one("N")?.value?.split(';')?.map(::unescape)
                    val name = one("FN")?.let { unescape(it.value) }?.takeIf { it.isNotBlank() }
                        ?: n?.let { listOf(it.getOrNull(3), it.getOrNull(1), it.getOrNull(2), it.getOrNull(0), it.getOrNull(4)).filter { x -> !x.isNullOrBlank() }.joinToString(" ") }?.takeIf { it.isNotBlank() }
                        ?: one("ORG")?.value?.split(';')?.firstOrNull()?.let(::unescape) ?: "(no name)"
                    one("ORG")?.let { o -> o.value.split(';').map(::unescape).filter { it.isNotBlank() }.joinToString(", ").takeIf { it.isNotEmpty() && it != name }?.let { fields += "Organisation" to it } }
                    one("TITLE")?.let { fields += "Role" to unescape(it.value) }
                    c.filter { it.name == "TEL" }.forEach { fields += labelled("Phone", it) to it.value.removePrefix("tel:") }
                    c.filter { it.name == "EMAIL" }.forEach { fields += labelled("E-mail", it) to it.value }
                    c.filter { it.name == "ADR" }.forEach { a ->
                        a.value.split(';').map(::unescape).map { it.trim() }.filter { it.isNotEmpty() }.joinToString("\n").takeIf { it.isNotEmpty() }?.let { fields += labelled("Address", a) to it }
                    }
                    c.filter { it.name == "URL" }.forEach { fields += "Link" to it.value }
                    one("BDAY")?.let { fields += "Birthday" to whenText(it.value, null) }
                    one("NOTE")?.let { nt -> unescape(nt.value).trim().takeIf { it.isNotEmpty() }?.let { fields += "Notes" to it } }
                    cards += Card(name, "Contact", fields)
                }
                else -> cur?.add(p)
            }
        }
        return cards
    }
}
