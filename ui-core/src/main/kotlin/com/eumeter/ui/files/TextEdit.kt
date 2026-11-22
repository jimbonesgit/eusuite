package com.eumeter.ui.files

import java.nio.ByteBuffer
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction

/**
 * How a text file was written — line endings, a final newline, a byte-order
 * mark — so an edit writes it back the same way and only the typed change
 * shows up as a change.
 */
data class TextFileForm(val crlf: Boolean, val finalNewline: Boolean, val bom: Boolean)

/**
 * TEXT EDITING'S PURE PART (the viewers' Edit). The editor holds plain `\n`
 * text with no BOM and no final newline; [fileText] puts the file's own form
 * back. Pure on purpose: tested without a screen.
 */
object TextEdit {

    /** The most a viewer will open for editing (a text field gets slow long before 2 MB). */
    const val EDIT_BYTES = 1024 * 1024

    /** The form [text] (as decoded from the file) was written in. Mixed endings: the majority wins. */
    fun formOf(text: String): TextFileForm {
        var crlf = 0
        var lf = 0
        for (i in text.indices) if (text[i] == '\n') { if (i > 0 && text[i - 1] == '\r') crlf++ else lf++ }
        return TextFileForm(
            crlf = crlf > 0 && crlf >= lf,
            finalNewline = text.endsWith("\n"),
            bom = text.startsWith("﻿"),
        )
    }

    /** [text] as the editor holds it: `\n` only, no BOM, one final newline taken off (the save puts it back). */
    fun editable(text: String): String {
        var t = text.removePrefix("﻿").replace("\r\n", "\n")
        if (t.endsWith("\n")) t = t.dropLast(1)
        return t
    }

    /** The editor's [edited] text in the file's own [form]. Emptied out stays empty. */
    fun fileText(edited: String, form: TextFileForm): String {
        var t = edited.replace("\r\n", "\n")
        if (t.isEmpty()) return ""
        if (form.finalNewline) t += "\n"
        if (form.crlf) t = t.replace("\n", "\r\n")
        if (form.bom) t = "﻿$t"
        return t
    }

    /** What a save writes: [fileText], in the file's own [charset] (UTF-8 unless it was read as something else). */
    fun encode(edited: String, form: TextFileForm, charset: Charset = Charsets.UTF_8): ByteArray = fileText(edited, form).toByteArray(charset)

    /** Whether every character of [text] exists in [charset] (a save would otherwise write "?" in their place). */
    fun canEncode(text: String, charset: Charset): Boolean =
        charset == Charsets.UTF_8 || runCatching { charset.newEncoder().canEncode(text) }.getOrDefault(false)

    // ── which encoding a file is in ─────────────────────────────────────────

    /** Western Europe's old Windows encoding: what a text file that isn't UTF-8 most often is. */
    val WINDOWS_1252: Charset = runCatching { Charset.forName("windows-1252") }.getOrDefault(Charsets.ISO_8859_1)

    /** The encodings offered when the guess is wrong, most likely first (never the whole of the platform's list). */
    val CHARSETS: List<Charset> = listOf(Charsets.UTF_8, WINDOWS_1252, Charsets.ISO_8859_1, Charsets.UTF_16LE, Charsets.UTF_16BE)

    fun charsetLabel(c: Charset): String = when (c) {
        Charsets.UTF_8 -> "UTF-8"
        WINDOWS_1252 -> "Windows-1252"
        Charsets.ISO_8859_1 -> "Latin-1"
        Charsets.UTF_16LE -> "UTF-16 LE"
        Charsets.UTF_16BE -> "UTF-16 BE"
        else -> c.name()
    }

    /**
     * The encoding [bytes] are most likely in: a byte-order mark says so; valid
     * UTF-8 is UTF-8 ([cut]: the bytes stop mid-file, so a character may be
     * halved at the end); a NUL in every other byte is UTF-16 without its
     * mark; anything else is read as Windows-1252, where every byte is a
     * character, so the file shows as words and not as "�" marks.
     */
    fun detect(bytes: ByteArray, cut: Boolean = false): Charset {
        if (bytes.size >= 2) {
            val a = bytes[0].toInt() and 0xFF
            val b = bytes[1].toInt() and 0xFF
            if (a == 0xFF && b == 0xFE) return Charsets.UTF_16LE
            if (a == 0xFE && b == 0xFF) return Charsets.UTF_16BE
        }
        utf16Guess(bytes)?.let { return it }
        if (isUtf8(bytes)) return Charsets.UTF_8
        // a file cut off mid-character is still UTF-8: the last one to three bytes may be half of one
        if (cut) for (drop in 1..3) if (bytes.size > drop && isUtf8(bytes.copyOf(bytes.size - drop))) return Charsets.UTF_8
        return WINDOWS_1252
    }

    /** UTF-16 with no byte-order mark: plain Latin text has a NUL as every second byte, on one side only. */
    private fun utf16Guess(bytes: ByteArray): Charset? {
        val n = minOf(bytes.size, 4096) and 1.inv()
        if (n < 8) return null
        var even = 0
        var odd = 0
        for (i in 0 until n) if (bytes[i] == 0.toByte()) { if (i % 2 == 0) even++ else odd++ }
        val half = n / 2
        return when {
            odd * 10 >= half * 6 && even * 20 <= half -> Charsets.UTF_16LE
            even * 10 >= half * 6 && odd * 20 <= half -> Charsets.UTF_16BE
            else -> null
        }
    }

    // ── a draft parked while the editor is left (FilePlatform.drafts) ───────

    /** What was typed and not saved, as it was parked: the text, and a mark of the file it was typed over. */
    class Draft(val text: String, val baseMark: Long)

    /** A mark of a file's bytes (CRC-32): tells whether the file is still what a draft was typed over. */
    fun mark(bytes: ByteArray?): Long = if (bytes == null) -1 else java.util.zip.CRC32().apply { update(bytes) }.value

    fun draftBytes(text: String, baseMark: Long): ByteArray = ("eudraft1\n$baseMark\n" + text).toByteArray(Charsets.UTF_8)

    /** null when [bytes] aren't a draft this version wrote. */
    fun readDraft(bytes: ByteArray): Draft? {
        val s = String(bytes, Charsets.UTF_8)
        if (!s.startsWith("eudraft1\n")) return null
        val at = s.indexOf('\n', 9)
        if (at < 0) return null
        val mark = s.substring(9, at).toLongOrNull() ?: return null
        return Draft(s.substring(at + 1), mark)
    }

    // ── find and replace ────────────────────────────────────────────────────

    /** [text] with every [query] (any case, left to right, never overlapping) put as [with]; and how many there were. */
    fun replaceAll(text: String, query: String, with: String): Pair<String, Int> {
        val starts = TextFind.starts(text, query, Int.MAX_VALUE)
        if (starts.isEmpty()) return text to 0
        val out = StringBuilder(text.length + starts.size * (with.length - query.length).coerceAtLeast(0))
        var from = 0
        for (s in starts) { out.append(text, from, s).append(with); from = s + query.length }
        out.append(text, from, text.length)
        return out.toString() to starts.size
    }

    /** Whether [edited] differs from what editing began with ([base], already [editable]). */
    fun changed(base: String, edited: String): Boolean = base != edited.replace("\r\n", "\n")

    /** Strict UTF-8: false when any byte sequence isn't valid (a save would rewrite those as U+FFFD). */
    fun isUtf8(bytes: ByteArray): Boolean = runCatching {
        Charsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
            .decode(ByteBuffer.wrap(bytes))
    }.isSuccess

    /**
     * Why these loaded bytes can't be edited, or null when they can. Never a
     * partial file: a save would write the part over the whole.
     */
    fun refusal(bytes: ByteArray, truncated: Boolean, readFailed: Boolean): String? = when {
        readFailed -> "Couldn't read the whole file to edit it"
        truncated || bytes.size > EDIT_BYTES -> "Too large to edit here"
        // (a file that isn't UTF-8 is edited in the encoding it was read as, and saved back in it)
        else -> null
    }
}

/**
 * UNDO AND REDO for the text editor — the pure part. A run of typing is one
 * step (a pause of [pauseMs], or [runMs] of typing, ends the run), so Undo
 * takes back a phrase and not a letter. The steps kept are bounded by their
 * size together ([budget] characters), so a 1 MB file can't fill the memory
 * with copies of itself: the oldest go first.
 */
class EditHistory(initial: String, caret: Int = initial.length, private val budget: Long = 12_000_000, private val pauseMs: Long = 900, private val runMs: Long = 4_000) {
    class Step(val text: String, val caret: Int)

    private val past = ArrayDeque<Step>()
    private val future = ArrayDeque<Step>()
    private var now = Step(initial, caret)
    private var runStart = Long.MIN_VALUE
    private var last = Long.MIN_VALUE

    val canUndo: Boolean get() = past.isNotEmpty()
    val canRedo: Boolean get() = future.isNotEmpty()

    /** The editor now holds [text] with the caret at [caret]; [at] is the clock (ms). [whole]: a step of its own (a replace). */
    fun record(text: String, caret: Int, at: Long, whole: Boolean = false) {
        if (text == now.text) { now = Step(text, caret); return }
        val sameRun = !whole && past.isNotEmpty() && last != Long.MIN_VALUE && at - last < pauseMs && at - runStart < runMs
        if (!sameRun) { past.addLast(now); runStart = at; trim() }
        now = Step(text, caret)
        last = if (whole) Long.MIN_VALUE else at
        future.clear()
    }

    fun undo(): Step? {
        val to = past.removeLastOrNull() ?: return null
        future.addLast(now); now = to; last = Long.MIN_VALUE
        return to
    }

    fun redo(): Step? {
        val to = future.removeLastOrNull() ?: return null
        past.addLast(now); now = to; last = Long.MIN_VALUE
        return to
    }

    private fun trim() {
        var held = past.sumOf { it.text.length.toLong() }
        while (past.size > 1 && held > budget) held -= past.removeFirst().text.length
    }
}
