package com.eumeter.ui.files

import java.nio.ByteBuffer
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

    /** What a save writes: [fileText], UTF-8. */
    fun encode(edited: String, form: TextFileForm): ByteArray = fileText(edited, form).toByteArray(Charsets.UTF_8)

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
        !isUtf8(bytes) -> "Not UTF-8 text — can't edit here"
        else -> null
    }
}
