package com.eumeter.ui.data

import com.eumeter.ui.model.PanelEntry
import com.eumeter.ui.model.PanelInputType
import com.eumeter.ui.reminder.reminderNoteText
import com.eumeter.ui.reminder.reminderRowText

/**
 * ONE ENTRY OF ANY METRIC, SAID AS WHAT HAPPENED (James, 2026-12-20: "chaotic
 * numbers and uninterpretable … nonsense shown to the user"). Some types keep
 * something else than what the person would say: a reminder's row its answer
 * time in seconds and the engine's stamp, an alarm's the seconds it rang, a
 * timer's and a duration's the seconds they lasted. Every list that can show
 * any metric's row (the log, its grid, a session, a data page, a report)
 * asks here first; null = the type keeps what it means, the list's own rule
 * stands.
 */
fun saidEntry(type: PanelInputType, e: PanelEntry): String? = when (type) {
    PanelInputType.REMINDER -> reminderRowText(e.valueText, e.valueInt, e.note)
    PanelInputType.ALARM, PanelInputType.TIMER -> reportEntryText(type.name, e)
    PanelInputType.DURATION -> numberOf(e)?.let { formatExactSecs(Math.round(it)) }
    else -> null
}

/** The entry's note as the person wrote it: a reminder's row keeps the engine's stamp in its first line, which is never shown. */
fun saidNote(type: PanelInputType, note: String?): String? =
    (if (type == PanelInputType.REMINDER) reminderNoteText(note) else note)?.takeIf { it.isNotBlank() }
