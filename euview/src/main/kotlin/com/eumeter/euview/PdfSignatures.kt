package com.eumeter.euview

import java.io.File

/**
 * THE KEPT SIGNATURES' FILE (docs/EUVIEW.md "PDFs: one reader for the family",
 * step 1). The signatures a person ticked "Keep it on this phone" for, in
 * one plain file among euview's own, in the shape the family's readers on
 * the computer share (scripts/mozilla/EuPdfSignatures.sys.mjs):
 *
 *     { "v": 1, "signatures": { "<uuid>": { uuid, description, signatureData, timestamp } }, "gone": { … } }
 *
 * The PDF page (assets/host/sign.mjs) reads and makes that text; it has no
 * storage of its own and no way to a file, so it asks for the text and hands
 * back the whole new one, and this class is the only thing that touches the
 * disk: read whole, written beside and renamed into place (the file is whole
 * or as it was, never half), never larger than [MAX_BYTES]. A text that does
 * not start as the file does is not written. Nothing here leaves the phone,
 * and euview has no way to send it anywhere.
 *
 * Deleting them all ([deleteAll], Settings > PDFs) takes the file away; a
 * PDF already signed keeps its signature, which is in the PDF.
 *
 * Pure but for the file it is given: held by the JVM tests.
 */
class PdfSignatures(private val file: File) {

    /** The file's text, or null: there is none (yet), or it is not one of ours (too large, unreadable). */
    @Synchronized
    fun read(): String? = runCatching {
        file.takeIf { it.isFile && it.length() in 1..MAX_BYTES }?.readText(Charsets.UTF_8)
    }.getOrNull()

    /** Writes [text] as the whole file. false: not written (not the file's shape, too large, or the disk refused); what was there stays. */
    @Synchronized
    fun write(text: String): Boolean {
        // (as the page writes it, whole: `{"v":1,"signatures":{…},"gone":{…}}`; a text cut short does not end so)
        if (!text.startsWith("{\"v\":1,\"signatures\":{") || !text.endsWith("}}")) return false
        val bytes = text.toByteArray(Charsets.UTF_8)
        if (bytes.size > MAX_BYTES) return false
        return runCatching {
            val dir = file.parentFile ?: return false
            dir.mkdirs()
            val tmp = File(dir, file.name + ".tmp")
            tmp.outputStream().use { o -> o.write(bytes); o.fd.sync() }
            if (!tmp.renameTo(file)) { tmp.delete(); return false }
            true
        }.getOrDefault(false)
    }

    /**
     * How many are kept. Counted from the text without reading it as JSON (the Android-free tests have none): the
     * page writes each kept signature with exactly one `"uuid":"` and a quote inside a description is written `\"`,
     * so the count is the kept ones before `"gone"`.
     */
    fun count(): Int {
        val text = read() ?: return 0
        val kept = text.substringBeforeLast(",\"gone\":", text)
        return Regex("(?<!\\\\)\"uuid\":\"").findAll(kept).count()
    }

    /** Every kept signature gone. true when none is left. */
    @Synchronized
    fun deleteAll(): Boolean {
        File(file.parentFile, file.name + ".tmp").delete()
        return !file.exists() || file.delete()
    }

    companion object {
        /** As on the computer: a handful of drawings; a file larger than this is not ours. */
        const val MAX_BYTES = 8L * 1024 * 1024

        /** euview's own file on this phone. */
        fun of(ctx: android.content.Context) = PdfSignatures(File(ctx.filesDir, "eu/pdf-signatures.json"))
    }
}
