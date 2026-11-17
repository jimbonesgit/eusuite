package com.eumeter.ui.files.formats

import com.eumeter.ui.files.formats.MiniXml.Type

/**
 * POWERPOINT DECKS (.pptx) as their words and pictures: each slide's title,
 * its text (bulleted where the slide bullets it), tables, pictures and
 * speaker notes, in slide order. Not the layout — a deck to read, not to
 * present. Read-only.
 */
object Pptx {

    fun read(bytes: ByteArray): RichDoc {
        val zip = ZipBytes(bytes)
        val main = zip.text("_rels/.rels")?.let(MiniXml::tree)?.all("Relationship")
            ?.firstOrNull { it.attr("Type").orEmpty().endsWith("/officeDocument") }?.attr("Target")?.trimStart('/')?.takeIf { zip.has(it) } ?: "ppt/presentation.xml"
        val rels = relsOf(zip, main)
        val ordered = zip.text(main)?.let(MiniXml::tree)?.child("sldIdLst")?.all("sldId")?.mapNotNull { rels[it.attr("id").orEmpty()]?.first }
        val slides = ordered?.takeIf { it.isNotEmpty() }
            ?: zip.entries.map { it.name }.filter { Regex("ppt/slides/slide\\d+\\.xml").matches(it) }.sortedBy { it.filter(Char::isDigit).toIntOrNull() ?: 0 }
        if (slides.isEmpty()) throw FormatException("This doesn't look like a PowerPoint deck (no slides inside).")
        var imageBytes = 0L
        val sections = slides.mapIndexed { i, path ->
            DocSection("Slide ${i + 1}") {
                val srels = relsOf(zip, path)
                val blocks = ArrayList<Block>()
                zip.text(path)?.let { xml ->
                    blocks += shapes(xml, srels, notes = false) { target ->
                        val name = target.substringAfterLast('/')
                        val showable = name.substringAfterLast('.', "").lowercase() in setOf("png", "jpg", "jpeg", "gif", "bmp", "webp")
                        Block.Image(name, if (!showable || imageBytes > 64L * 1024 * 1024) null
                            else runCatching { zip.read(target, 16 * 1024 * 1024) }.getOrNull()?.also { imageBytes += it.size })
                    }
                }
                srels.values.firstOrNull { it.second.endsWith("/notesSlide") }?.first?.let { zip.text(it) }?.let { xml ->
                    val notes = shapes(xml, emptyMap(), notes = true) { null }.filterIsInstance<Block.Para>().filter { it.text.isNotBlank() }
                    if (notes.isNotEmpty()) {
                        blocks += Block.Para(listOf(Span("Notes", bold = true)))
                        blocks += notes.map { n -> n.copy(spans = n.spans.map { it.copy(italic = true) }, heading = 0) }
                    }
                }
                blocks
            }
        }
        val title = zip.text("docProps/core.xml")?.let(MiniXml::tree)?.find("title")?.firstOrNull()?.deepText()?.trim()?.takeIf { it.isNotEmpty() }
        return RichDoc(sections, title, listOf("Slides are shown as their text and pictures, not their layout."))
    }

    /** rId → (target path, relationship type). */
    private fun relsOf(zip: ZipBytes, part: String): Map<String, Pair<String, String>> =
        zip.text(part.substringBeforeLast('/') + "/_rels/" + part.substringAfterLast('/') + ".rels")?.let(MiniXml::tree)?.all("Relationship")?.associate { r ->
            val target = r.attr("Target").orEmpty()
            r.attr("Id").orEmpty() to ((if (r.attr("TargetMode") == "External") target else ZipBytes.resolve(part, target)) to r.attr("Type").orEmpty())
        }.orEmpty()

    private fun shapes(xml: String, rels: Map<String, Pair<String, String>>, notes: Boolean, image: (String) -> Block?): List<Block> {
        val x = MiniXml(xml)
        val titles = ArrayList<Block>(); val body = ArrayList<Block>()
        while (true) {
            val t = x.next()
            if (t == Type.EOF) break
            if (t != Type.START) continue
            when (x.name) {
                "sp" -> {
                    val depth = x.depth
                    var ph: String? = null; var hasPh = false
                    val paras = ArrayList<Block.Para>()
                    while (true) {
                        val u = x.next()
                        if (u == Type.EOF || (u == Type.END && x.depth < depth)) break
                        if (u != Type.START) continue
                        when (x.name) {
                            "ph" -> { hasPh = true; ph = x.attr("type") }
                            "p" -> paragraph(x, rels)?.let { paras += it }
                        }
                    }
                    when {
                        ph == "dt" || ph == "ftr" || ph == "sldNum" || ph == "hdr" || ph == "sldImg" -> {}
                        notes -> if (ph == "body" || !hasPh) body += paras
                        ph == "title" || ph == "ctrTitle" -> titles += paras.map { it.copy(heading = 2) }
                        ph == "subTitle" -> body += paras
                        // a content placeholder is bulleted unless a paragraph says otherwise; a free text box is not
                        hasPh -> body += paras.map { if (it.marker == NO_BULLET) it.copy(marker = null) else it.copy(marker = it.marker ?: "•") }
                        else -> body += paras
                    }
                }
                "blip" -> x.attr("embed")?.let { rels[it]?.first }?.let(image)?.let { body += it }
                "tbl" -> {
                    val depth = x.depth
                    val rows = ArrayList<ArrayList<String>>()
                    while (true) {
                        val u = x.next()
                        if (u == Type.EOF || (u == Type.END && x.depth < depth)) break
                        if (u != Type.START) continue
                        when (x.name) {
                            "tr" -> rows += ArrayList<String>()
                            "tc" -> {
                                val cd = x.depth
                                val cell = ArrayList<String>()
                                while (true) {
                                    val v = x.next()
                                    if (v == Type.EOF || (v == Type.END && x.depth < cd)) break
                                    if (v == Type.START && x.name == "p") paragraph(x, rels)?.let { cell += it.text }
                                }
                                (rows.lastOrNull() ?: ArrayList<String>().also { rows += it }) += cell.joinToString("\n")
                            }
                        }
                    }
                    val w = rows.maxOfOrNull { it.size } ?: 0
                    if (w > 0) body += Block.Table(rows.map { if (it.size < w) it + List(w - it.size) { "" } else it })
                }
            }
        }
        return (titles + body).map { if (it is Block.Para && it.marker == NO_BULLET) it.copy(marker = null) else it }
    }

    /** With the reader on an `a:p`: the paragraph, or null when it holds no text. */
    private fun paragraph(x: MiniXml, rels: Map<String, Pair<String, String>>): Block.Para? {
        val depth = x.depth
        val spans = ArrayList<Span>()
        var level = 0; var noBullet = false; var numbered = false; var bullet = false
        var bold = false; var italic = false; var under = false; var strike = false; var link: String? = null
        while (true) {
            val t = x.next()
            if (t == Type.EOF || (t == Type.END && x.depth < depth)) break
            if (t != Type.START) continue
            when (x.name) {
                "pPr" -> level = x.attr("lvl")?.toIntOrNull() ?: 0
                "buNone" -> noBullet = true
                "buChar" -> bullet = true
                "buAutoNum" -> numbered = true
                "rPr" -> {
                    bold = x.attr("b").let { it == "1" || it == "true" }
                    italic = x.attr("i").let { it == "1" || it == "true" }
                    under = x.attr("u").let { it != null && it != "none" }
                    strike = x.attr("strike").let { it != null && it != "noStrike" }
                    link = null
                }
                "hlinkClick" -> link = x.attr("id")?.let { rels[it]?.first }
                "t" -> { spans += Span(x.innerText(), bold, italic, under, strike, link = link); bold = false; italic = false; under = false; strike = false; link = null }
                "br" -> spans += Span("\n")
                "endParaRPr" -> x.skip()
            }
        }
        val tidy = tidySpans(spans)
        if (tidy.all { it.text.isBlank() }) return null
        return Block.Para(tidy, marker = if (noBullet) NO_BULLET else if (numbered) "–" else if (bullet) "•" else null, indent = level)
    }

    /** A paragraph that says "no bullet here", until its shape has been looked at. */
    private const val NO_BULLET = "\u0000"
}
