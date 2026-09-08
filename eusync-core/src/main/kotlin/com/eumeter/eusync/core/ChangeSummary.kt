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
