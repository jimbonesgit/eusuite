package com.eumeter.eumessages

import java.util.Calendar
import java.util.TimeZone

/** One message out of an exported chat file. [attachment] = the file name the line says was attached. */
data class ExportMsg(val sender: String, val text: String, val time: Long, val attachment: String?)

/** A parsed chat export: who spoke (most talkative first) and what was said, oldest first. */
/** [signal] = the file is Signal's per-chat export (it calls the person "You"); otherwise WhatsApp's. */
data class ChatExport(val title: String?, val participants: List<String>, val messages: List<ExportMsg>, val signal: Boolean = false)

/**
 * READS THE CHAT FILE AN APP'S OWN "EXPORT CHAT" WRITES — the one sanctioned
 * way to get a conversation's past, and the person's own side of it, into
 * eumessages: the person asks the app for the file and shares it here.
 *
 * WhatsApp writes one line per message, but the line's shape follows the
 * phone it was written on:
 *
 *     12/31/23, 21:15 - Ana: text            (Android; also 31.12.23 / 31/12/2023 / 9:15 PM)
 *     [31.12.23, 21:15:07] Ana: text         (iPhone)
 *
 * A line that does not start that way continues the message above it. A
 * dated line with no "Name:" is the app talking (someone joined, the
 * encryption notice) and is left out. Whether 3/4 means March or April
 * cannot be told from one line, so the whole file is looked at: any first
 * number over 12 settles it, else any second number over 12, else
 * [dayFirstDefault] (the phone's own habit).
 *
 * Signal's per-chat export is the same idea in its own hand:
 *
 *     Chat export: Ana
 *     [2026-01-02 10:00:00] Ana: text        (the person's own lines say "You")
 *     [2026-01-02 10:01:00] You: [Image: media/2026-01-02-12.jpg] caption
 *     --- 2026-01-02 10:02:00 Ana set disappearing messages ---
 *
 * Pure Kotlin on purpose: it is tested on the desk, not on a phone.
 */
object ChatExportParser {
    private val header = Regex(
        """^\[?(\d{1,4})([./-])(\d{1,2})\2(\d{2,4}),? +(\d{1,2})[:.](\d{2})(?:[:.](\d{2}))?(?: ?([AaPp])\.? ?[Mm]\.?)?(?:] ?| - )(.*)$"""
    )
    private val attachedAndroid = Regex("""^(.+\.\w{2,5}) \(.+\)$""")
    private val attachedSignal = Regex("""^\[\w+: (?:[^\]]*/)?([^\]/]+\.\w{2,5})] ?(.*)$""")
    private val attachedIphone = Regex("""^<[^:<>]+: (.+\.\w{2,5})>$""")
    private val fileTitle = Regex("""^WhatsApp Chat (?:with|-) (.+?)\.(?:txt|zip)$""", RegexOption.IGNORE_CASE)
    private val pictureExt = setOf("jpg", "jpeg", "png", "webp", "gif")

    private class Raw(val a: Int, val b: Int, val c: Int, val aLen: Int, val h: Int, val mi: Int, val s: Int, val name: String, val text: StringBuilder)

    /** The chat's name as the export's file name gives it ("WhatsApp Chat with Ana.txt"), when it does. */
    fun titleOf(fileName: String): String? = fileTitle.matchEntire(fileName.trim())?.groupValues?.get(1)

    fun isPicture(fileName: String) = fileName.substringAfterLast('.', "").lowercase() in pictureExt

    fun parse(lines: Sequence<String>, fileName: String?, dayFirstDefault: Boolean, zone: TimeZone = TimeZone.getDefault()): ChatExport? {
        val raws = ArrayList<Raw>()
        var open: Raw? = null
        var signalTitle: String? = null
        for (line0 in lines) {
            // direction marks and odd spaces the apps sprinkle in
            val line = line0.replace("‎", "").replace("‏", "").replace("﻿", "").replace(' ', ' ').replace(' ', ' ')
            val m = header.matchEntire(line)
            if (m == null) {
                when {
                    open == null && signalTitle == null && line.startsWith("Chat export: ") -> signalTitle = line.removePrefix("Chat export: ").trim()
                    line.startsWith("--- ") && line.endsWith(" ---") -> open = null          // Signal's note of an event, nobody's words
                    else -> open?.text?.append('\n')?.append(line)
                }
                continue
            }
            val g = m.groupValues
            val rest = g[9]
            val cut = rest.indexOf(": ")
            if (cut <= 0 || cut > 60) { open = null; continue }      // the app talking, not a person
            var hour = g[5].toInt()
            if (g[8].isNotEmpty()) hour = hour % 12 + if (g[8].equals("p", ignoreCase = true)) 12 else 0
            open = Raw(g[1].toInt(), g[3].toInt(), g[4].toInt(), g[1].length, hour, g[6].toInt(), g[7].toIntOrNull() ?: 0, rest.substring(0, cut).trim(), StringBuilder(rest.substring(cut + 2)))
            raws += open
        }
        if (raws.isEmpty()) return null
        val yearFirst = raws.all { it.aLen == 4 }
        val dayFirst = when {
            yearFirst -> false
            raws.any { it.a > 12 } -> true
            raws.any { it.b > 12 } -> false
            else -> dayFirstDefault
        }
        val cal = Calendar.getInstance(zone)
        var lastBase = Long.MIN_VALUE; var seq = 0
        val messages = raws.map { r ->
            val (y, mo, d) = when {
                yearFirst -> Triple(r.a, r.b, r.c)
                dayFirst -> Triple(r.c, r.b, r.a)
                else -> Triple(r.c, r.a, r.b)
            }
            cal.clear(); cal.set(if (y < 100) 2000 + y else y, mo - 1, d, r.h, r.mi, r.s)
            val base = cal.timeInMillis
            // the file's clock stops at the minute (or second): messages sharing one keep their order
            if (base == lastBase) seq = minOf(seq + 1, 999) else { seq = 0; lastBase = base }
            val body = r.text.toString().trim()
            val first = body.substringBefore('\n')
            val viaSignal = attachedSignal.matchEntire(first)
            val attached = (viaSignal ?: attachedIphone.matchEntire(first) ?: attachedAndroid.matchEntire(first))?.groupValues?.get(1)?.takeIf { '/' !in it }
            val text = when {
                attached != null -> {
                    val caption = (viaSignal?.groupValues?.get(2).orEmpty() + "\n" + body.substringAfter('\n', "")).trim()
                    val tag = if (isPicture(attached)) "[picture]" else "[attachment: $attached]"
                    if (caption.isEmpty()) tag else if (isPicture(attached)) caption else "$tag\n$caption"
                }
                first.startsWith("<") && first.endsWith(">") && '\n' !in body -> "[media]"      // "<Media omitted>", in any language
                else -> body
            }
            ExportMsg(r.name, text, base + seq, attached)
        }.filter { it.text.isNotEmpty() }
        if (messages.isEmpty()) return null
        val participants = messages.groupingBy { it.sender }.eachCount().entries.sortedByDescending { it.value }.map { it.key }
        return ChatExport(signalTitle ?: fileName?.let { fileTitle.matchEntire(it.trim())?.groupValues?.get(1) }, participants, messages, signal = signalTitle != null)
    }
}
