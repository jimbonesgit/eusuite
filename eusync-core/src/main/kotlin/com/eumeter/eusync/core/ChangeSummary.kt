package com.eumeter.eusync.core

import com.eumeter.app.domain.sync.Journal

/**
 * WHAT A SYNC ACTUALLY CARRIED, in words.
 *
 * The history listed paths: "journal/3f9c2a….jsonl". That is the least
 * informative true thing it could say — the file name is an install id, and
 * the interesting part (a note added, a metric logged at a time) is inside
 * it. Every journal line already carries its table and its row, so the
 * answer is right there; nothing new needs recording.
 *
 * Pure Kotlin so the phone and the desktop describe a run identically.
 */
object ChangeSummary {

    /** One kind of change, counted. */
    data class Item(val what: String, val count: Int) {
        // Always the number: "1 entry" reads as a count, bare "entry" reads
        // as a label and makes a list of them ambiguous.
        override fun toString(): String =
            if (count == 1) "1 $what" else "$count ${plural(what)}"
    }

    private fun plural(what: String): String = when {
        what.endsWith("y") -> what.dropLast(1) + "ies"
        what.endsWith("s") -> what
        else -> what + "s"
    }

    /** A table name in the user's words, singular. */
    fun nameOf(table: String): String = when (table) {
        "notes" -> "quick note"
        "metricEntries" -> "entry"
        "metrics" -> "metric"
        "pulses" -> "pulse"
        "hues" -> "colour"
        "audioRecordings" -> "recording"
        "tags" -> "tag"
        "rooms" -> "room"
        "roomSessions" -> "visit"
        "surveys" -> "survey"
        "surveyQuestions" -> "survey question"
        "surveyResponses" -> "survey answer"
        "answers" -> "answer"
        "annotations" -> "annotation"
        "drawers" -> "drawer"
        "settings" -> "setting"
        else -> table
    }

    /**
     * Describe the rows a journal carries.
     *
     * [sinceStamp] limits it to what THIS run added, so a long-lived
     * journal does not report its whole history every time.
     */
    fun ofJournal(text: String, sinceStamp: Long = 0L): List<Item> {
        val counts = LinkedHashMap<String, Int>()
        for ((table, row) in Journal.parse(text)) {
            val stamp = (row.opt("updatedAt") as? Number)?.toLong() ?: 0L
            if (stamp <= sinceStamp) continue
            // A tombstone is a removal, not an edit — saying "1 quick note"
            // for a deletion would be actively misleading.
            val deleted = row.opt("deletedAt").let { it != null && it != org.json.JSONObject.NULL }
            val key = if (deleted) "removed " + nameOf(table) else nameOf(table)
            counts[key] = (counts[key] ?: 0) + 1
        }
        return counts.map { (what, n) -> Item(what, n) }
    }

    /** "2 quick notes, 1 entry" — or null when there is nothing to say. */
    fun describe(items: List<Item>): String? =
        items.takeIf { it.isNotEmpty() }?.joinToString(", ") { it.toString() }

    /**
     * What a carried FILE was, when it is not a journal.
     *
     * Falls back to the file's own name rather than inventing detail: a
     * standing note's file IS its identity, so saying so is honest and
     * useful, where guessing at contents would not be.
     */
    /**
     * The room a path in the RECORD belongs to, as a path ("A/B" for a
     * nested room), or null at the top level. The record's mirror holds
     * every room's folder under rooms/, so a record run legitimately
     * carries room files — and must say so, or "Your record — pushing
     * rooms/Gym/…" reads as the record and a shared room being confused.
     */
    fun roomOfPath(path: String): String? {
        if (!path.startsWith("rooms/")) return null
        val segs = path.split('/')
        val names = mutableListOf<String>()
        var i = 0
        while (i + 1 < segs.size && segs[i] == "rooms") {
            names += segs[i + 1]
            i += 2
        }
        return names.takeIf { it.isNotEmpty() }?.joinToString("/")
    }

    /**
     * THE SUBJECT FOLLOWS THE FILE. A run over the record carries every
     * room folder under rooms/ too, and a line headed "Your record" while
     * the engine is inside a room implied the room was part of the record
     * — the one thing the separation must never read as, whatever the
     * carry does (Jim). So the line's subject is whatever the path
     * belongs to: "Room “Gym” — pushing recent changes" inside a room,
     * "Your record — pushing the record" at the top level, and
     * [runSubject] for lines that name no path at all.
     */
    fun progressLine(runSubject: String, op: String): String {
        val (subject, words) = subjectAndWords(runSubject, op)
        return "$subject \u2014 $words"
    }

    /** The subject a progress line belongs to, and the line in the
     *  user's words. */
    fun subjectAndWords(runSubject: String, op: String): Pair<String, String> {
        // The path token, wherever it sits in the line: "pushing <p>",
        // "listing <p> — 3 folders", "<p> moved on both sides",
        // "could not read <p> — left for the next run".
        val token = op.split(' ').firstOrNull { it.startsWith("rooms/") && it.contains('/') }
        val room = token?.let { roomOfPath(it) }
        if (room == null) return runSubject to describeProgress(op)
        val prefix = room.split('/').joinToString("/") { "rooms/$it" }
        val rel = token.removePrefix(prefix).trimStart('/')
        val subject = "Room \u201C$room\u201D"
        val words = when {
            op.startsWith("listing ") ->
                op.replaceFirst(token, rel.ifEmpty { "the folder" })
            rel.isEmpty() -> op.replaceFirst(token, "the folder")
            else -> describeProgress(op.replaceFirst(token, rel))
        }
        return subject to words
    }

    /**
     * A progress line from the engine ("pushing standing-notes/x.md") in
     * the user's words ("pushing standing note “x”"). Lines that name no
     * path pass through unchanged.
     */
    fun describeProgress(op: String): String {
        val verb = listOf("pushing ", "pulling ", "sending ").firstOrNull { op.startsWith(it) }
            ?: return op
        val path = op.removePrefix(verb)
        if (path.contains(' ') || path.isBlank()) return op
        return verb + describePath(path)
    }

    fun describePath(path: String): String {
        val name = path.substringAfterLast('/')
        val dir = path.substringBeforeLast('/', "")
        return when {
            ConflictSet.isJournalPath(path) -> "recent changes"
            name == "data.json" -> "the record"
            ConflictSet.isCabinetNote(path) || dir.endsWith("standing-notes") ->
                "standing note “${name.removeSuffix(".md")}”"
            dir.endsWith("quick-notes") -> "quick note"
            dir.endsWith("audio") -> "recording"
            dir.endsWith("exports") -> "export “$name”"
            else -> name
        }
    }
}
