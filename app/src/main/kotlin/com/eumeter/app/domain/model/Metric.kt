package com.eumeter.app.domain.model

data class Metric(
    val id: Long = 0,
    val name: String,
    val inputType: InputType,
    val surveyId: Long? = null,
    val config: String? = null,
    val unit: String? = null,
    val icon: String? = null,
    // Two-slot colour model (see docs/design-system/COLOUR.md):
    //   completeColorHex   — shown when the metric's goal is met (default amber).
    //   incompleteColorHex — shown when there is a goal and it is not met
    //                        (default warm grey — the legacy `BoolFalseDefault`).
    // For metrics with no goal defined, renderers should fall back to the
    // complete colour (the metric's identity colour).
    val completeColorHex: String? = null,
    val incompleteColorHex: String? = null,
    val description: String? = null,
    val groupTag: String? = null,
    val tags: String? = null,
    val editLockMode: EditLockMode = EditLockMode.GRACE_WINDOW,
    val editGraceMinutes: Int? = 5,
    val isArchived: Boolean = false,
    val createdAt: Long = 0L,
    val lifecycleLog: String? = null,
) {
    enum class InputType {
        BOOLEAN, NUMERIC, INTEGER, STRING, MULTIPLE_CHOICE, SURVEY, SPACER, NOTE, ROOM, DURATION, ALARM, TODO, REMINDER, WIDGET, TIMER;

        val displayName: String get() = when (this) {
            BOOLEAN         -> "Yes / No"
            NUMERIC         -> "Number"
            INTEGER         -> "Number"   // treated as NUMERIC with accumulate; hidden from picker
            STRING          -> "Text Entry"
            MULTIPLE_CHOICE -> "Multiple Choice"
            SURVEY          -> "Survey"
            SPACER          -> "Spacer"
            WIDGET          -> "Widget"
            NOTE            -> "Standing Note"
            TODO            -> "To-do list"
            ROOM            -> "Room"
            DURATION        -> "Duration"
            ALARM           -> "Alarm"
            TIMER           -> "Timer"
            REMINDER        -> "Reminder"
        }

        /** NOTE-like: markdown documents whose entries are text versions.
         *  Standing notes and to-do lists share storage, editor, resets,
         *  projections and always-editability; TODO adds carry-over resets
         *  (completed tasks clear, unchecked carry) and progress colour. */
        val isNoteLike: Boolean get() = this == NOTE || this == TODO

        /** One-line plain-language guidance shown under the type picker. */
        val description: String get() = when (this) {
            BOOLEAN         -> "A yes/no logged with a tap — habits, events, did-it-or-not checks."
            NUMERIC,
            INTEGER         -> "A number you enter, tap or slide — weight, minutes, reps, totals."
            STRING          -> "Short free-text entries logged over time — one line per entry."
            MULTIPLE_CHOICE -> "Pick one of your own predefined options each time you log."
            SURVEY          -> "A multi-question form — each completion is one dated response."
            SPACER          -> "A blank tile for visual spacing on the home grid — holds no data."
            WIDGET          -> "A tile that does something on this device — flashlight, camera, another app, a website. Holds no data."
            NOTE            -> "A living document you keep editing — pages, markdown, full history kept. An optional reset period logs and clears it each cycle (e.g. a daily diary)."
            TODO            -> "A task list with markdown checkboxes. Tile colour follows completion; an optional reset period clears finished tasks each cycle — unchecked ones carry over, completed ones stay in history."
            ROOM            -> "A separate homescreen you enter through this tile, with its own tiles and its own record. Sessions are optional per room \u2014 off unless you switch them on \u2014 and when on, starting one times the visit and makes it one data point (study or experiment data). Otherwise a room is simply somewhere to keep and record things."
            DURATION        -> "How long something took, typed in. Every entry is a duration."
            TIMER           -> "A countdown or a stopwatch. Tap to start the last length; tap the time to change it. A countdown rings like an alarm when it finishes. Every run is recorded, and can also be logged into a duration metric."
            ALARM           -> "An alarm that rings on your schedule and records what happened: when it rang, when you turned it off, snoozes, and misses. Great for wake times and prompted check-ins."
            REMINDER        -> "Gentle nudges as ordinary notifications — no ringing, your device's sound rules decide. One tile manages any number: one-offs (tap to arm), daily or weekly times, every-N-hours. Each firing is recorded, and whether you responded."
        }

        companion object {
            /** The kind a stored row names. A row written by a newer version
             *  may name one this build does not know: it reads as text, and
             *  the row itself is never changed. Read raw, one such row stopped
             *  eumeter from opening at all (2026-12-20). */
            fun fromStored(raw: String?): InputType = entries.firstOrNull { it.name == raw } ?: STRING
        }
    }

    enum class EditLockMode {
        GRACE_WINDOW, ALWAYS_EDITABLE;

        companion object {
            /**
             * The mode a STORED default stands for (Settings › Default metric
             * edit-lock). The one reading of that value, for the form that
             * applies it and the settings page that shows it: the store has
             * held "grace_window" (its own fallback, lower case),
             * "GRACE_WINDOW" / "ALWAYS_EDITABLE" (what the page writes) and
             * the retired "never_editable". Any case; anything that is not
             * "always editable" is the grace window. The page compared the
             * raw text with its upper-case options, so with nothing chosen
             * yet neither option showed as selected (2026-11-17).
             */
            fun fromStored(raw: String?): EditLockMode =
                if (raw?.trim().equals(ALWAYS_EDITABLE.name, ignoreCase = true)) ALWAYS_EDITABLE else GRACE_WINDOW
        }
    }
}
