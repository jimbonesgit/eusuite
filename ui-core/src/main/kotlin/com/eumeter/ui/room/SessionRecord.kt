package com.eumeter.ui.room

import com.eumeter.app.domain.sync.SessionLength
import com.eumeter.app.domain.sync.SessionLink
import com.eumeter.ui.data.entryValueText
import com.eumeter.ui.data.saidEntry
import com.eumeter.ui.data.saidNote
import com.eumeter.ui.model.PanelEntry
import com.eumeter.ui.model.PanelInputType
import com.eumeter.ui.note.HistoryFind
import com.eumeter.ui.note.NoteFind
import com.eumeter.ui.note.TextMatch
import com.eumeter.ui.survey.SurveySitting
import org.json.JSONObject

/** A session's row, as either side holds it. Keys are the host's own (the phone's ids, the computer's uids). */
data class SessionRow(
    val key: String,
    val startedAt: Long,
    val endedAt: Long?,
    val tzOffsetMin: Int? = null,
    val pausedAccumMs: Long = 0L,
    val pauseStartedAt: Long? = null,
    val pauses: String? = null,
    val paramsJson: String? = null,
    val note: String? = null,
)

/** One saved version of a note or a list, or a reset of it, without its text. */
data class NoteMark(
    val key: String,
    val metricId: Long,
    val at: Long,
    val session: String?,
    val isReset: Boolean,
    val hasText: Boolean,
    /** The version's own uid, and those of the versions it was written from. */
    val uid: String = key,
    val from: List<String> = emptyList(),
)

/** A note as one session left it: every version it was saved as, oldest first, and the one that stands. */
data class NotePiece(
    val metricId: Long,
    val session: String,
    val versions: List<String>,
    val final: String,
    /** When it was left empty at the end, after [final]. */
    val emptiedAt: Long? = null,
    /** Saved after the session's end. */
    val later: Boolean = false,
)

/** The answers a session was started with. */
data class StartAnswers(
    val title: String,
    val said: List<SurveySitting.Said>,
    /** The session kept no link to them: found by their time, just before it. */
    val byTime: Boolean = false,
    /** The session names answers that are not on this device. */
    val away: Boolean = false,
)

data class SessionNote(val piece: NotePiece, val name: String, val text: String, val at: Long, val tzOffsetMin: Int?)

data class SessionEntry(val key: String, val at: Long, val tzOffsetMin: Int?, val value: String, val note: String?, val locked: Boolean,
    /** A survey taken in the session: its answers. */
    val said: List<SurveySitting.Said> = emptyList())

data class SessionMetric(val metricId: Long, val name: String, val entries: List<SessionEntry>)

data class SessionCapture(val key: String, val kind: Kind, val at: Long, val tzOffsetMin: Int?, val text: String, val color: Int? = null) {
    enum class Kind(val word: String) { PULSE("Pulse"), NOTE("Note"), HUE("Hue"), AUDIO("Recording") }
}

/** Everything one session holds, ready to be read. */
data class SessionRecord(
    val row: SessionRow,
    val length: SessionLength.Said?,
    val start: StartAnswers?,
    val notes: List<SessionNote>,
    val metrics: List<SessionMetric>,
    val captures: List<SessionCapture>,
) {
    val isEmpty get() = start == null && notes.isEmpty() && metrics.isEmpty() && captures.isEmpty() && row.note.isNullOrBlank()

    /** What tells this session from another in a list: the first thing written at its start, else its first note's first line. */
    val line: String by lazy {
        val answered = start?.said.orEmpty().filter { !it.answer.isNullOrBlank() }
        answered.firstOrNull { it.answer!!.any(Char::isLetter) && !Regex("-?\\d+: .*").containsMatchIn(it.answer) }?.answer?.oneLine()
            ?: answered.firstOrNull()?.let { "${it.prompt} ${it.answer}".oneLine() }
            ?: notes.firstNotNullOfOrNull { n -> firstWords(n.text) }
            ?: row.note?.takeIf { it.isNotBlank() }?.oneLine()
            ?: captures.firstOrNull { it.kind == SessionCapture.Kind.NOTE }?.text?.oneLine()
            ?: metrics.firstOrNull()?.let { m -> "${m.name}: ${m.entries.firstOrNull()?.value.orEmpty()}".oneLine() }
            ?: if (captures.isNotEmpty()) captures.first().kind.word else "Nothing was recorded"
    }

    private fun String.oneLine() = trim().replace(Regex("\\s+"), " ")
    private fun firstWords(text: String): String? = text.lineSequence()
        .map { it.trim().trimStart('#', '-', '*', '>', ' ').removePrefix("[ ]").removePrefix("[x]").trim() }.firstOrNull { it.isNotEmpty() }
}

/** HOW A SESSION'S RECORD IS PUT TOGETHER, the same on the phone and the computer (2027-01-01). Plain, so it can be tested. */
object SessionRecords {
    /** The words a session's params hold for the app itself; anything else in them is a start question of the old kind. */
    private val OWN = setOf(SessionLink.RESPONSE_ID, SessionLink.RESPONSE_UID, "startSurveyId")

    /** Answers are saved and the session starts: the sitting is seconds older than the session it started. */
    private const val JUST_BEFORE = 2 * 60_000L

    /**
     * A note's versions shared out to the sessions they were written in. What was submitted in a session and what
     * was written after it are two pieces: a page that took only the last version showed an emptied note where a
     * submitted one had been. A version saved with no session goes to the one it edits ([SessionLink.ofEdit], the
     * rule new versions are saved by), so edits made after the end show on their session.
     */
    fun pieces(marks: List<NoteMark>, sessions: List<SessionRow>, clears: Boolean): List<NotePiece> {
        val byKey = sessions.associateBy { it.key }
        class Open(val metricId: Long, val session: String) { val marks = ArrayList<NoteMark>(); var later = false }
        val done = ArrayList<Open>()
        for ((metricId, all) in marks.groupBy { it.metricId }) {
            val open = HashMap<String, Open>()
            var last: String? = null
            var cleared = false
            val sessionOfUid = HashMap<String, String>()
            for (m in all.sortedBy { it.at }) {
                if (m.isReset) {
                    cleared = true
                    // the clearing at a session's own end is not a submit: what is saved after it is still that note
                    open.entries.removeAll { (s, _) -> byKey[s]?.endedAt.let { end -> end == null || m.at < end - 2_000L } }
                    continue
                }
                // after a clearing, only what was written from a version of the session goes on from it: the rest is new
                val edited = (if (cleared) m.from.firstNotNullOfOrNull { sessionOfUid[it] } else last)?.let { byKey[it] }
                val s = m.session?.takeIf { it in byKey }
                    ?: if (m.session != null) null
                       else SessionLink.ofEdit(null, edited, editedEnded = edited?.endedAt?.let { m.at > it } == true, clears = clears)?.key
                if (s == null) { last = null; continue }
                last = s
                cleared = false
                sessionOfUid[m.uid] = s
                val o = open.getOrPut(s) { Open(metricId, s).also { done += it } }
                o.marks += m
                if (byKey[s]?.endedAt?.let { m.at > it + 2_000L } == true) o.later = true
            }
        }
        return done.mapNotNull { o ->
            val final = o.marks.lastOrNull { it.hasText } ?: return@mapNotNull null
            NotePiece(o.metricId, o.session, o.marks.map { it.key }, final.key, o.marks.last().takeIf { !it.hasText }?.at, o.later)
        }
    }

    /**
     * Sessions whose link to their answers was lost: a sitting of the room's start survey that no session names,
     * completed within two minutes before the start, was that session's. Said as such on the page; nothing is written.
     */
    fun byTime(sessions: List<SessionRow>, sittings: List<Pair<String, Long>>): Map<String, String> {
        val free = sittings.toMutableList()
        val out = HashMap<String, String>()
        for (s in sessions.filter { !SessionLink.names(it.paramsJson) }.sortedBy { it.startedAt }) {
            val hit = free.filter { (_, at) -> at in s.startedAt - JUST_BEFORE..s.startedAt + 5_000L }.maxByOrNull { it.second } ?: continue
            free -= hit
            out[s.key] = hit.first
        }
        return out
    }

    /** A completed survey, as either side holds it. [id] is this device's own number for it. */
    data class Sitting(val key: String, val id: Long, val uid: String, val survey: String, val at: Long, val deleted: Boolean = false)

    /** The sitting a session was started with; [sitting] null: it names one that is not here. */
    data class Link(val sitting: String?, val byTime: Boolean = false)

    /** Each session's start answers: by the link it keeps (the uid before the number, which is one device's), else by their time. */
    fun links(sessions: List<SessionRow>, sittings: List<Sitting>, startSurvey: String?): Map<String, Link> {
        val byUid = sittings.associateBy { it.uid }
        val byId = sittings.associateBy { it.id }
        val out = HashMap<String, Link>()
        val named = HashSet<String>()
        val surveys = HashSet<String>().apply { startSurvey?.let { add(it) } }
        for (s in sessions) {
            val uid = SessionLink.responseUid(s.paramsJson)
            val id = SessionLink.responseId(s.paramsJson)
            if (uid == null && id == null) continue
            // a number alone may be another device's: answers given after the session began are not the ones it began with
            val hit = if (uid != null) byUid[uid] else byId[id]?.takeIf { it.at <= s.startedAt + 60_000L }
            if (hit != null) { named += hit.key; surveys += hit.survey }
            if (hit?.deleted != true) out[s.key] = Link(hit?.key)
        }
        // the room may have asked another survey once: those its sessions name count too
        val free = sittings.filter { !it.deleted && it.key !in named && it.survey in surveys }.map { it.key to it.at }
        byTime(sessions, free).forEach { (s, k) -> out[s] = Link(k, byTime = true) }
        return out
    }

    data class Named(val name: String, val type: PanelInputType)
    /** A row of a metric that is not a note, in [session]. */
    data class Row(val key: String, val session: String, val entry: PanelEntry)
    /** A survey taken on its tile. */
    data class Taken(val metricId: Long, val at: Long, val said: List<SurveySitting.Said>)

    /** Everything put in its session. What is missing from [names] (a metric deleted since) is left out. */
    fun all(
        sessions: List<SessionRow>, names: Map<Long, Named>, pieces: List<NotePiece>,
        /** The versions [pieces] end in. */ texts: Map<String, PanelEntry>,
        rows: List<Row>, captures: Map<String, List<SessionCapture>>, starts: Map<String, StartAnswers>,
        taken: List<Taken>, /** When each version of a note was saved, by session. */ saves: Map<String, List<Long>>, now: Long,
    ): List<SessionRecord> {
        val piecesOf = pieces.groupBy { it.session }
        val rowsOf = rows.groupBy { it.session }
        return sessions.sortedByDescending { it.startedAt }.map { s ->
            val own = rowsOf[s.key].orEmpty()
            val caught = captures[s.key].orEmpty()
            record(
                s, starts[s.key],
                notes = piecesOf[s.key].orEmpty().mapNotNull { p ->
                    val n = names[p.metricId] ?: return@mapNotNull null
                    val e = texts[p.final] ?: return@mapNotNull null
                    SessionNote(p, n.name, e.valueText.orEmpty(), e.timestamp, e.tzOffsetMin)
                },
                metrics = own.groupBy { it.entry.metricId }.mapNotNull { (id, rs) ->
                    val n = names[id] ?: return@mapNotNull null
                    SessionMetric(id, n.name, rs.sortedBy { it.entry.timestamp }.map { r ->
                        val said = if (n.type == PanelInputType.SURVEY) taken.filter { it.metricId == id && kotlin.math.abs(it.at - r.entry.timestamp) < 10_000L }
                            .minByOrNull { kotlin.math.abs(it.at - r.entry.timestamp) }?.said.orEmpty() else emptyList()
                        entry(r.key, n.type, r.entry, said)
                    })
                }.sortedBy { it.entries.first().at },
                captures = caught,
                // an entry added afterwards for a past moment says nothing of when the person was there
                recordedAt = own.filter { !it.entry.isBackfill }.map { it.entry.timestamp } + caught.map { it.at } + saves[s.key].orEmpty(),
                now = now,
            )
        }
    }

    /** A start question of the old kind, kept in the session itself. */
    fun oldAnswers(paramsJson: String?): List<SurveySitting.Said> {
        val o = runCatching { JSONObject(paramsJson ?: return emptyList()) }.getOrNull() ?: return emptyList()
        return o.keys().asSequence().filter { it !in OWN }.map { SurveySitting.Said(it, o.opt(it)?.toString()?.takeIf { v -> v.isNotBlank() && v != "null" }) }.toList()
    }

    /** One row of a metric that is not a note, as the page writes it. */
    fun entry(key: String, type: PanelInputType, e: PanelEntry, said: List<SurveySitting.Said> = emptyList()) = SessionEntry(
        key, e.timestamp, e.tzOffsetMin,
        value = if (type == PanelInputType.SURVEY) "taken" else saidEntry(type, e) ?: entryValueText(e, false, false),
        note = saidNote(type, e.note), locked = e.editLockedAt != null, said = said,
    )

    fun record(
        row: SessionRow, start: StartAnswers?, notes: List<SessionNote>, metrics: List<SessionMetric>,
        captures: List<SessionCapture>, /** When anything was recorded in it, each version of a note included. */ recordedAt: Collection<Long>,
        now: Long,
    ) = SessionRecord(
        row,
        SessionLength.of(row.startedAt, row.endedAt ?: now, row.pausedAccumMs, row.pauseStartedAt, row.pauses, recordedAt),
        start ?: oldAnswers(row.paramsJson).takeIf { it.isNotEmpty() }?.let { StartAnswers("", it) },
        notes.sortedBy { it.at }, metrics, captures.sortedBy { it.at },
    )
}

/** FINDING A SESSION BY WHAT IS IN IT: the answers, the notes, the entries, the captures. Plain, so it can be tested. */
object SessionFind {
    /** One place the words were found, and where on the page it is. */
    data class Place(val anchor: String, val label: String, val snippet: String, val lit: List<TextMatch>)
    data class Hit(val record: SessionRecord, val places: List<Place>)

    const val START = "start"
    const val SESSION_NOTE = "session-note"
    fun noteAnchor(key: String) = "note:$key"
    fun entryAnchor(key: String) = "entry:$key"
    fun captureAnchor(key: String) = "capture:$key"

    /** What a line of a note begins with and the page draws instead: a found line is shown without it. */
    private val MARKS = Regex("(?m)^[ \\t]*(?:#{1,6}|>|[-*+](?: \\[[ xX]])?)[ \\t]+")

    private class Part(val anchor: String, val label: String, val text: String)

    private fun parts(r: SessionRecord): List<Part> = buildList {
        r.start?.said?.forEach { add(Part(START, r.start.title.ifBlank { "Start" }, listOfNotNull(it.prompt, it.answer).joinToString(" ")))  }
        r.row.note?.takeIf { it.isNotBlank() }?.let { add(Part(SESSION_NOTE, "About this session", it)) }
        r.notes.forEach { add(Part(noteAnchor(it.piece.final), it.name, it.text.replace(MARKS, ""))) }
        r.metrics.forEach { m ->
            m.entries.forEach { e ->
                add(Part(entryAnchor(e.key), m.name, (listOfNotNull(m.name, e.value, e.note) + e.said.flatMap { listOfNotNull(it.prompt, it.answer) }).joinToString(" ")))
            }
        }
        r.captures.forEach { if (it.text.isNotBlank()) add(Part(captureAnchor(it.key), it.kind.word, it.text)) }
    }

    /** Every place a word of [words] stands in [text], left to right, none over another. */
    fun lit(text: String, words: List<String>): List<TextMatch> {
        if (words.isEmpty() || text.isEmpty()) return emptyList()
        val folded = NoteFind.fold(text)
        val out = ArrayList<TextMatch>()
        for (m in words.flatMap { folded.matches(it) }.sortedBy { it.start }) if (out.isEmpty() || m.start >= out.last().end) out += m
        return out
    }

    /** The sessions holding every word of [query], each anywhere in it, in the order given. */
    fun find(records: List<SessionRecord>, query: String): List<Hit> {
        val words = HistoryFind.words(query)
        if (words.isEmpty()) return emptyList()
        return records.mapNotNull { r ->
            val missing = words.toMutableSet()
            val places = parts(r).mapNotNull { p ->
                val folded = NoteFind.fold(p.text)
                val here = words.filter { folded.matches(it).isNotEmpty() }
                if (here.isEmpty()) return@mapNotNull null
                missing -= here.toSet()
                val (snippet, inside) = HistoryFind.snippet(p.text, lit(p.text, here))
                Triple(here.size, p, Place(p.anchor, p.label, snippet, inside))
            }
            if (missing.isNotEmpty() || places.isEmpty()) null
            // the places holding most of the words first, else as they stand on the page
            else Hit(r, places.sortedByDescending { it.first }.map { it.third })
        }
    }
}
