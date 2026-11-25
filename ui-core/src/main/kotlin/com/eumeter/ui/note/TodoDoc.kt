package com.eumeter.ui.note

/**
 * A TO-DO LIST'S DOCUMENT OPERATIONS — pure functions over the raw lines.
 *
 * The phone's task editor (TodoEditorViewModel) and the desktop's are the
 * same editor with different chrome, so the rules of what a tick, an add,
 * an edit, a removal or a drag DOES to the document live here once. Each
 * function takes the lines and returns the new lines; undo, saving and
 * screens are the callers' business.
 */
object TodoDoc {

    /** The document IN ORDER — tasks, headings and notes between them, so a
     *  list has structure. Blank lines are not rows. */
    sealed interface Row {
        val lineIndex: Int
        /** The words the row shows. */
        val shownText: String
    }
    data class TaskRow(override val lineIndex: Int, val checked: Boolean, val label: String) : Row { override val shownText get() = label }
    data class HeadingRow(override val lineIndex: Int, val level: Int, val text: String) : Row { override val shownText get() = text }
    data class TextRow(override val lineIndex: Int, val text: String) : Row { override val shownText get() = text }

    fun rows(lines: List<String>): List<Row> = lines.mapIndexedNotNull { i, line ->
        val m = TASK_LINE.matchEntire(line)
        when {
            m != null -> TaskRow(i, m.isTaskChecked(), m.groupValues[3])
            line.isBlank() -> null
            line.startsWith("#") -> HeadingRow(
                i,
                line.takeWhile { it == '#' }.length.coerceAtMost(3),
                line.dropWhile { it == '#' }.trim(),
            )
            else -> TextRow(i, line)
        }
    }

    fun linesOf(text: String): List<String> = if (text.isBlank()) emptyList() else text.lines()

    fun docOf(lines: List<String>): String = lines.joinToString("\n")

    /** Flip a task's box; null when the line is not a task. */
    fun toggle(lines: List<String>, lineIndex: Int): List<String>? {
        val flipped = lines.getOrNull(lineIndex)?.let { toggleTaskLine(it) } ?: return null
        return lines.toMutableList().also { it[lineIndex] = flipped }
    }

    /** Adds a task — or, when the text starts with "#", a section heading. */
    fun addTask(lines: List<String>, text: String): List<String> {
        val t = text.trim()
        if (t.isBlank()) return lines
        val list = lines.toMutableList()
        if (t.startsWith("#")) {
            if (list.isNotEmpty() && list.last().isNotBlank()) list.add("")
            list.add(t)
        } else {
            // Under a just-added trailing heading, new tasks go there; else
            // they join the last task block (or start one at the end).
            val lastNonBlank = list.indexOfLast { it.isNotBlank() }
            val lastTask = list.indexOfLast { TASK_LINE.matchEntire(it) != null }
            val line = "- [ ] $t"
            when {
                lastNonBlank >= 0 && list[lastNonBlank].startsWith("#") -> list.add(line)
                lastTask >= 0 -> list.add(lastTask + 1, line)
                else -> list.add(line)
            }
        }
        return list
    }

    /** Rewrite a task's label, keeping its box. Blank = no-op (removal is
     *  the X's job — an implicit commit must never shift line indices). */
    fun editTask(lines: List<String>, lineIndex: Int, newText: String): List<String>? {
        val m = lines.getOrNull(lineIndex)?.let { TASK_LINE.matchEntire(it) } ?: return null
        val box = if (m.isTaskChecked()) "- [x]" else "- [ ]"
        val t = newText.trim()
        if (t.isBlank()) return null
        val newLine = "${m.groupValues[1]}$box $t"
        if (newLine == lines[lineIndex]) return null
        return lines.toMutableList().also { it[lineIndex] = newLine }
    }

    /** Raw edit for heading / free-text lines. Blank = no-op (see editTask). */
    fun editLine(lines: List<String>, lineIndex: Int, newRaw: String): List<String>? {
        if (lineIndex !in lines.indices) return null
        if (newRaw.isBlank() || lines[lineIndex] == newRaw) return null
        return lines.toMutableList().also { it[lineIndex] = newRaw }
    }

    fun removeLine(lines: List<String>, lineIndex: Int): List<String>? {
        if (lineIndex !in lines.indices) return null
        return lines.toMutableList().also { it.removeAt(lineIndex) }
    }

    /** Reshuffle [fromLine] to sit at [toLine]. Returns the new lines and the
     *  moved line's new index — position IS the structure, so moving across
     *  headings needs nothing special. */
    fun move(lines: List<String>, fromLine: Int, toLine: Int): Pair<List<String>, Int> {
        if (fromLine !in lines.indices) return lines to fromLine
        val to = toLine.coerceIn(0, lines.size - 1)
        if (to == fromLine) return lines to fromLine
        val list = lines.toMutableList()
        val line = list.removeAt(fromLine)
        list.add(to, line)
        return list to to
    }

    /** A task's check-off moment: the first version in which its line
     *  turned checked. [versionsAsc] = (text, timestamp, tzOffsetMin) oldest
     *  first. Newest completion first in the result. */
    data class Completion(val label: String, val timestamp: Long, val tzOffsetMin: Int?)

    fun completions(versionsAsc: List<Triple<String, Long, Int?>>): List<Completion> {
        val out = mutableListOf<Completion>()
        var prevChecked = emptySet<String>()
        versionsAsc.forEach { (text, ts, tz) ->
            val checked = text.lines()
                .mapNotNull { TASK_LINE.matchEntire(it) }
                .filter { it.isTaskChecked() }
                .map { it.groupValues[3].trim() }
                .toSet()
            (checked - prevChecked).forEach { out += Completion(it, ts, tz) }
            prevChecked = checked
        }
        return out.sortedByDescending { it.timestamp }
    }
}
