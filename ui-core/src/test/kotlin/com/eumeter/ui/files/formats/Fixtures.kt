package com.eumeter.ui.files.formats

import java.io.ByteArrayOutputStream
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Tiny fixtures built in code: a zip from name → text (or bytes). A name ending in "!" is stored, not compressed. */
internal fun zipOf(vararg parts: Pair<String, Any>): ByteArray {
    val out = ByteArrayOutputStream()
    ZipOutputStream(out).use { z ->
        for ((rawName, content) in parts) {
            val stored = rawName.endsWith("!")
            val name = rawName.removeSuffix("!")
            val data = if (content is ByteArray) content else content.toString().toByteArray(Charsets.UTF_8)
            val e = ZipEntry(name)
            if (stored) { e.method = ZipEntry.STORED; e.size = data.size.toLong(); e.compressedSize = data.size.toLong(); e.crc = CRC32().apply { update(data) }.value }
            z.putNextEntry(e); z.write(data); z.closeEntry()
        }
    }
    return out.toByteArray()
}

internal const val W = "xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\" xmlns:r=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships\""

internal fun docx(body: String, vararg extra: Pair<String, Any>): ByteArray = zipOf(
    "[Content_Types].xml" to "<Types/>",
    "_rels/.rels" to """<Relationships><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="word/document.xml"/></Relationships>""",
    "word/document.xml" to """<?xml version="1.0" encoding="UTF-8" standalone="yes"?><w:document $W><w:body>$body<w:sectPr/></w:body></w:document>""",
    *extra,
)

internal fun paras(doc: RichDoc): List<Block.Para> = doc.sections.flatMap { it.blocks }.filterIsInstance<Block.Para>()
