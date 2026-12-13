package com.eumeter.ui.panel

import com.eumeter.ui.note.TASK_LINE
import com.eumeter.ui.note.TodoTaskRow
import com.eumeter.ui.note.isTaskChecked
import com.eumeter.ui.note.parseTodoRows
import com.eumeter.ui.time.alarmsOn
import com.eumeter.ui.time.parseReminders
import org.json.JSONObject

/**
 * HOW LIT A TILE IS WHEN ITS COLOUR IS NOT ITS GOAL'S (2026-12-08, second pass), 0 (unlit) to 1 (its own
 * colour); null = the ordinary rule (the goal's level, else whether it was logged this period).
 *
 * An alarm's tile is lit while it is armed, a reminder's while one of its reminders is, a timer's while it runs,
 * a to-do list's by how much of it is ticked, a note's while it has words (AlarmPanelContent,
 * ReminderPanelContent, TimerPanelContent, TodoPanelContent, NotePanelContent: this is their colour rule, said
 * once for a face that cannot call them). The phone's widget drew all of these by the ordinary rule, so an armed
 * alarm stood unlit on the launcher until it had rung that day, and one switched off stayed lit after it had.
 *
 * [type] is the kind's stored name; [text] the words that stand now for a note or a list (null after a reset);
 * [goalLevel] the goal's level where the metric has one; [running] whether a timer's run is in flight (a still
 * picture that cannot know shows the resting face, which is unlit).
 */
fun faceLitOf(type: String, config: String?, text: String?, goalLevel: Float? = null, running: Boolean = false): Float? = when (type) {
    "ALARM" -> if (alarmsOn(config)) 1f else 0f
    "REMINDER" -> if (parseReminders(config).any { it.armed && it.schedules.isNotEmpty() }) 1f else 0f
    "TIMER" -> if (running) 1f else 0f
    "TODO", "NOTE" -> {
        val mode = runCatching { JSONObject(config ?: "{}").optString("noteColourMode", "") }.getOrDefault("")
            .ifBlank { if (type == "TODO") "checkProgress" else "auto" }
        val words = text.orEmpty()
        // the list's tasks as its own tile counts them: a to-do list's rows, a note's task lines
        val ticks: Pair<Int, Int>? = if (mode != "checkDone" && mode != "checkProgress") null else if (type == "TODO") {
            parseTodoRows(words.lines()).filterIsInstance<TodoTaskRow>().takeIf { it.isNotEmpty() }?.let { t -> t.count { it.checked } to t.size }
        } else {
            words.lines().mapNotNull { TASK_LINE.matchEntire(it) }.takeIf { it.isNotEmpty() }?.let { t -> t.count { it.isTaskChecked() } to t.size }
        }
        when {
            mode == "lit" -> 1f
            mode == "unlit" -> 0f
            mode == "length" && type == "NOTE" -> {
                val target = runCatching { JSONObject(config ?: "{}").optInt("noteLengthFull", 500) }.getOrDefault(500).coerceAtLeast(1)
                val len = words.lineSequence().filterNot { it.startsWith("## ") }.sumOf { it.trim().length }
                (len.toFloat() / target).coerceIn(0f, 1f)
            }
            ticks != null && mode == "checkDone" -> if (ticks.first == ticks.second) 1f else 0f
            ticks != null -> ticks.first.toFloat() / ticks.second
            goalLevel != null -> goalLevel.coerceIn(0f, 1f)
            // a note is lit while it has words; a to-do list with no tasks and no goal is unlit
            type == "NOTE" -> if (words.isNotBlank()) 1f else 0f
            else -> 0f
        }
    }
    else -> null
}
