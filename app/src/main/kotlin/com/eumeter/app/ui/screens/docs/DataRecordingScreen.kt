package com.eumeter.app.ui.screens.docs

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp

/**
 * Power-user documentation: exactly how each metric type turns actions into
 * rows, field by field, so users can take their data and do as they like with
 * it. Everything here states actual behaviour — if the app changes, this page
 * must change in the same commit. Transparency above all else.
 */
private data class DocSection(val title: String, val body: String)

private val SECTIONS = listOf(
    DocSection(
        "How eumeter organizes data",
        "Three layers. METRICS are the things you chose to measure — each has a type, a configuration, " +
        "and a home panel; metrics are the organizing principle of every data surface. " +
        "ENTRIES are the observations: every recording, of any kind, is one row under its metric. " +
        "Around them sits CONTEXT: tags (on anything), annotations (attachable to any observation), " +
        "notes on individual entries, rooms grouping activity into sessions, and reset periods giving entries their rhythm. " +
        "Time is two-layered: each metric can keep its own period anchors, while day/week/month views " +
        "always use the one global calendar (your day-change time and week start in Settings) so metrics stay comparable. " +
        "Nothing is aggregated destructively — summaries and resets are extra rows, and the raw entries always remain.",
    ),
    DocSection(
        "The entry row",
        "Every observation of every metric type is one row with the same shape: " +
        "a timestamp (ms since epoch — absolute time, timezone-free), " +
        "the UTC offset of the place it was recorded (so your local wall-clock at that moment is kept forever — " +
        "travel never rewrites history; views and exports render at the recorded offset), " +
        "at most one value field (number, integer, yes/no, or text), " +
        "an optional note, optional comma-separated tags, and a few flags — " +
        "backfill (entered after the fact via the log), reset (written by the period engine, never by you), " +
        "and summary (a period rollup). " +
        "Deleting anything sets a deleted-at marker on the row; rows are never removed. " +
        "Undo clears the marker. Your data file always contains the full record, markers included.",
    ),
    DocSection(
        "Yes / No",
        "A tap logs a yes/no value. In event mode every tap is its own timestamped row; " +
        "in toggle mode the latest row is the current state. " +
        "Reset periods write a reset row at each boundary so \"this period\" always starts clean.",
    ),
    DocSection(
        "Number",
        "Each entry stores one number. " +
        "Accumulate mode: every tap, slider release or typed entry is its own row and period totals are their sum. " +
        "New-entry mode: the newest row is the value; older rows remain as history. " +
        "Tap increments add the configured step as a new row — nothing is edited in place.",
    ),
    DocSection(
        "Duration",
        "Every entry is a length of time stored as whole seconds in the integer value field. " +
        "Stopwatch, countdown, custom countdown and typed entry all produce identical rows — " +
        "the capture method is not recorded, only the duration. " +
        "A running clock is wall-clock anchored and survives app closes and reboots; " +
        "a countdown that finishes while the app is closed logs its full length with the timestamp it actually hit zero. " +
        "Pausing is bookkeeping only — paused time never counts. " +
        "Goals entered in minutes are stored and compared in seconds.",
    ),
    DocSection(
        "Alarm",
        "One ring episode = one row, always. The row's timestamp is the moment the alarm rang. " +
        "Turning it off stores seconds-from-ring-to-off as the integer value, with outcome \"off\" in the text field; " +
        "an unanswered ring stores outcome \"missed\" with no value. " +
        "Snoozes are steps inside the episode, never separate alarms: they write nothing on their own, " +
        "never stop the response clock, and each snooze's clock time is listed in the row's note " +
        "(e.g. \"rang 07:30 · snoozed 07:35, 07:45 · off at 08:01\"). " +
        "Your actual wake moment is ring time + response seconds.",
    ),
    DocSection(
        "Text entry / Multiple choice",
        "Each entry stores its text (or the chosen option) in the text value field, one row per entry. " +
        "These types are interchangeable with Standing Note — switching type never touches existing rows " +
        "and appends a type-changed event to the metric's lifecycle log.",
    ),
    DocSection(
        "Standing note",
        "A living document. Every save is a full version row (text value field), so the complete edit history is kept. " +
        "With a reset period, the boundary logs the current text as history and writes a reset row that clears the editor — " +
        "log-and-clear, nothing lost. The current entry can carry its own NAME (an essay title, a report heading), " +
        "stored on its version rows and cleared at reset, like period tags. " +
        "A period belongs to the day/week/month it STARTED, respecting your boundary times — " +
        "a daily note resetting at 04:00 on the 7th is the 6th's entry. " +
        "The backup file (cabinets/<cabinet>/<drawer>/<note>.md — where the note is filed) is a parseable list of FINAL states: one '## <period> · <name>' block per period " +
        "under '---' rules, newest first, blank periods skipped, the in-progress entry on top. " +
        "A standing note filed in a room's cabinet writes under rooms/<room>/cabinets/ instead — room content stays in the room. " +
        "The data view offers Final states (default) or All edits.",
    ),
    DocSection(
        "To-do list",
        "Stored exactly like a standing note: every save is a full version row (text value field), " +
        "so completed work is never lost. Markdown boxes (\"- [ ]\") are the tasks; the panel's " +
        "colour follows completion (progress lerp by default \u2014 3 of 4 ticked is 75% lit; " +
        "switchable in the metric's settings). With a reset period, the boundary clears COMPLETED " +
        "tasks only: a reset row marks the boundary, unchecked tasks (and any non-task lines) carry " +
        "into the new period as a fresh entry, and the full pre-reset list \u2014 ticks included " +
        "\u2014 stays in history, browsable in the data view. Always editable, like standing notes.",
    ),
    DocSection(
        "Survey",
        "Completing a survey writes one response row (survey id + completion time) plus one answer row per question " +
        "(number or text, linked to response and question). " +
        "A hidden yes/no companion entry powers goals and panel colours; it never appears in the log timeline. " +
        "Question edits are reconciled — past answers keep pointing at the question they answered, " +
        "and survey versions are snapshotted so old responses stay interpretable. " +
        "A survey is NOT automatically a metric or panel: the metric + panel pairing is created only " +
        "when you pick Survey as a new metric's type. A survey built from room settings or the " +
        "surveys hub is just a survey.",
    ),
    DocSection(
        "Rooms & sessions",
        "A room is a separate space with its own panels and its own record; entering it records nothing. " +
        "SESSIONS ARE OPTIONAL, per room, and OFF for a new room: without them a room has no Start button, " +
        "no session row, nothing to end — you simply record in it. With them on, an explicit session start creates a session row: " +
        "start time, end time, accumulated pause, and your start-survey answers linked by id. " +
        "By default a new session is a BLANK SLATE: starting one writes a reset row for every metric " +
        "in the room — even never-resetting ones — so each session stands alone (room settings: " +
        "\"New session starts clean\"). " +
        "One session = one data point, and a SEPARATE data context: every entry recorded while a session runs " +
        "carries that session's id — an explicit link stamped at log time, never a time-window guess. " +
        "In the log the SESSION is the entry: session-linked rows fold into their session's line — " +
        "tap it to open the session's own record, where its entries, pulses, notes, hues and audio " +
        "live and stay editable. " +
        "Each room chooses whether recording requires a session (strict, separated data) or is free " +
        "(an organisation space; entries link only while a session runs). Backfilled entries never link. " +
        "CAPTURES (pulses, words, quick notes, hues, audio) each pick a scope per room: SUPER-ROOM " +
        "(the default — only your main data, nothing lands in the room), IN ROOM (kept only in the " +
        "room, carrying its roomId, session or not — free-mode rooms keep captures too), or BOTH " +
        "(room-linked AND in the main streams — a note can belong to its sitting and still browse " +
        "with every loose note). At least one place, always; every kind decides independently. " +
        "Discarding a session marks it deleted (the trace is kept). " +
        "ROOMS ARE SECTIONED OFF: any metric placed in a room belongs to that room — " +
        "except PERSONAL-RECORD panels, the one deliberate exception: created via the room's add " +
        "chooser, a personal-record panel is a window OUT of the room — its metric stays in your personal record, " +
        "everything recorded through it goes to the general log and backup, sessions ignore it " +
        "(no gate, no clean-slate reset, no session link), and it renders with hard-cut corners " +
        "so it never passes for room data. Otherwise: " +
        "its entries, notes and lifecycle stay out of the general timeline, browse lists and grid. " +
        "A room is a self-contained sub-app whose folder MIRRORS the base layout: " +
        "data.json in the exact schema of the main store, filtered to the room (take the folder " +
        "and you have the room); sessions/ ONLY for a room that uses sessions — ONE readable file per session (its entries and " +
        "captures inline — navigate by session) plus outside-sessions.md; quick-notes/ with one " +
        "file per room-kept note in exactly the base format; cabinets/, exports/, and " +
        "audio/ for room-kept recordings. Nothing of a room blends into the general " +
        "folders, and nothing about it is organized differently from the base level. The room's " +
        "folder is the room's OWN complete machine record — the main data.json holds only your " +
        "general data (plus your room definitions), so a room can be shared, moved, or archived " +
        "as a folder without your personal record ever traveling with it. An unshared room can " +
        "explicitly opt back in (“Store in personal data”, at creation or in room " +
        "settings); a shared room never can — that separation is the trust guarantee.",
    ),
    DocSection(
        "Resets, summaries & goal history",
        "Fixed and rolling periods are computed from each metric's own anchor " +
        "(\"04:00\", \"MON,THU 06:00\", \"1,15 04:00\", or a rolling window) — the same grammar alarms schedule with. " +
        "Period boundaries write reset rows; period rollups write summary rows. Both are flagged, never disguised as your entries. " +
        "Every goal change is itself recorded with its effective-from time, so historical charts judge old entries " +
        "by the goal that existed then — the past is never re-scored.",
    ),
    DocSection(
        "Tags, annotations & lifecycle",
        "Tags go on anything — metrics, entries, notes, audio, hues, pulses, rooms — as plain comma-separated text on the row. " +
        "Annotations are their own registry rows (kind + id of what they annotate, text, tags, timestamps) " +
        "attachable to any observation at any time. " +
        "Each metric carries a lifecycle log of created / archived / unarchived / type-changed events with timestamps.",
    ),
    DocSection(
        "Where it all lives",
        "The backup folder's data.json holds every table as a named array, tombstones included, " +
        "and is merged entry-by-entry on every backup — never overwritten, never pruned. " +
        "Alongside it: quick-notes/ and cabinets/ (markdown — standing notes in their drawers, plus any files an import copied in), audio/ (recordings), " +
        "with NAME-SORTABLE dated filenames throughout — \"2026-08-19_143210 first words.md\" for " +
        "quick notes, \"2026-08-19_143210.m4a\" for recordings (dates in names are trustworthy " +
        "where file dates are not; existing files were renamed in place, keeping sync identity). " +
        "quick-notes/_all-quick-notes.md holds every loose note in one parseable document, newest " +
        "first — per-note files remain. " +
        "rooms/<name>/ (the room's own data.json, notes, cabinets, exports and audio), and readable exports. " +
        "Metric configuration (schedules, presets, goals, colours) travels inside each metric's config field in data.json.",
    ),
)

@Composable
fun DataRecordingScreen(onBack: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .verticalScroll(rememberScrollState())
            .navigationBarsPadding()
            .padding(horizontal = 16.dp)
            .padding(bottom = 112.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back")
            }
            Text(
                text  = "how data is recorded",
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
        Text(
            text  = "know thyself — starting with your own rows. This page states exactly what each action writes, so the data is yours to use however you like.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(16.dp))

        SECTIONS.forEachIndexed { i, section ->
            if (i > 0) {
                Spacer(Modifier.height(14.dp))
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                Spacer(Modifier.height(14.dp))
            }
            Text(
                text       = section.title,
                style      = MaterialTheme.typography.titleSmall,
                fontFamily = FontFamily.Monospace,
                color      = MaterialTheme.colorScheme.primary,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text  = section.body,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.85f),
            )
        }
    }
}
