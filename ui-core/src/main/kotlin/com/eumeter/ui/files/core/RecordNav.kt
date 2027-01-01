package com.eumeter.ui.files.core

import com.eumeter.ui.files.core.RecordAsk.Item
import com.eumeter.ui.files.core.RecordAsk.Kind
import com.eumeter.ui.files.core.RecordMap.Model

/**
 * THE PLACES OF EUMETER'S RECORD AND WHAT EACH HOLDS — the navigator's
 * listings, pure over a [RecordMap.Model]. A place is a short string:
 *
 *   ""               eumeter (the top): the main record's home — see below
 *   "room:<uid>"     a room: the same, for the room's record
 *   "cab:<uid>"      inside a cabinet or drawer
 *   "tidy"           tidy up, and "tidy:<group>" for each of its groups
 *   "sessions:<uid>" a room's sessions (rooms with sessions on), newest first
 *   "session:<uid>"  one session: when it ran, and what was written in it
 *   "per:<uid>"      one thing's sessions: its versions (entries) grouped by
 *                    the session they were written in, and whether it is
 *                    empty now because no session is open
 *   ("home:<rec>", "cabs:<rec>", "rooms:<rec>": the old separate lists,
 *   still answered for a place remembered from before, never linked to)
 *
 * SHOWN THE WAY HOME IS (Jim, 2026-11-20: "i also dont think we need
 * 'cabinets' as its own thing, just show each room and cabinet … collapsed
 * rather than behind a second screen … its seeing all the stuff thats in
 * home until entering something in home, then you go into that and see
 * whats there"). A record's place lists what its home holds, directly:
 * the things filed at home, each cabinet (Unsorted among them) and each
 * room, in home's own order — where their tiles and doors stand, page by
 * page, row by row ([homeRows]); never a "Cabinets" or "Rooms" screen.
 * Entering a cabinet or a room shows its contents the same way. Since
 * 2026-11-21 those are grouped BY KIND ([Shelf], [byKind]): the ways deeper
 * (cabinets, rooms) first, then notes, tracking, alarms…, and the
 * home-only controls folded at the end — home's order inside each.
 *
 * Everything a person can act on carries a [RecordAsk.Item] — what eufiles
 * names when it asks eumeter.
 */
object RecordNav {
    const val TOP = ""
    fun home(rec: String) = "home:$rec"
    fun cabs(rec: String) = "cabs:$rec"
    fun cab(uid: String) = "cab:$uid"
    fun rooms(rec: String) = "rooms:$rec"
    fun room(uid: String) = "room:$uid"
    fun sessions(roomUid: String) = "sessions:$roomUid"
    fun session(uid: String) = "session:$uid"
    fun per(thingUid: String) = "per:$thingUid"
    const val TIDY = "tidy"
    val TIDY_GROUPS = listOf("archived", "rooms", "removed", "notile", "doorless", "empty", "leftover")

    /**
     * [SECTION]: a kind's plain header (always open); [GROUP]: a folded section's header,
     * whose rows show only while it is open (the home-only controls).
     */
    enum class RowKind { PLACE, THING, CABINET, ROOM, REMOVED, GROUP, SECTION,
        /** One sitting of a room ([RecordMap.Session]): it opens what was written in it. */
        SESSION,
        /** A plain line about the place itself ("No session open now — …"): nothing to select or act on. */
        STATUS }

    /**
     * WHAT A PLACE HOLDS, BY KIND (docs/EUFILES_RECORD_OPS.md §7.3; Jim, 2026-11-21:
     * "the list view of your eumeter record just being tiny icons for control like
     * bluetooth at the top burying anything meaningful"). The ways deeper first, then
     * what the person writes and tracks; home-only controls folded at the end.
     */
    enum class Shelf(val title: String) {
        CABINETS("Cabinets"), ROOMS("Rooms"), NOTES("Notes & to-dos"), TRACKING("Tracking"),
        TIMES("Alarms, timers & reminders"), CONTROLS("On home only"),
    }

    /** The kind a thing is listed under, by its stored inputType. */
    fun shelfOf(inputType: String?): Shelf = when (inputType?.uppercase()) {
        "NOTE", "TODO" -> Shelf.NOTES
        "ALARM", "TIMER", "REMINDER" -> Shelf.TIMES
        // they do something on a device and hold no record: apps, quick settings, spacers, old room tiles
        "WIDGET", "SPACER", "ROOM" -> Shelf.CONTROLS
        else -> Shelf.TRACKING
    }
    /** A place row's picture. */
    enum class Glyph { HOME, CABINETS, CABINET, UNSORTED, ROOMS, ROOM, TIDY, ARCHIVED, REMOVED, NOTILE, DOORLESS, EMPTY, LEFTOVER,
        SESSIONS, SESSION, SESSION_OPEN, IDLE }

    data class Row(
        val key: String,
        val kind: RowKind,
        val title: String,
        /** The quiet second line's facts, joined by the UI with the date. */
        val facts: List<String>,
        /** When it last changed (0 = unknown). */
        val changed: Long = 0L,
        /** A thing's stored kind (inputType), for its icon. */
        val type: String? = null,
        val glyph: Glyph? = null,
        /** The place it opens; null when it opens nothing in the navigator. */
        val opens: String? = null,
        /** What eumeter is asked about; null when nothing can be asked (a removed tile, a room's left-behind folder). */
        val item: Item? = null,
        val archived: Boolean = false,
        /** The inline section ([RowKind.GROUP] row's key) this row is folded into; null = always shown. */
        val group: String? = null,
        /** The word before [changed] on the row's line: "edited" (a note), "last" (an entry); null = the date alone. */
        val whenWord: String? = null,
    )

    /** The rows a host shows with [open] sections open: a folded section's rows only while it is open. */
    fun visible(rows: List<Row>, open: Set<String>): List<Row> = rows.filter { it.group == null || it.group in open }

    private fun counted(n: Int, one: String, many: String = one + "s") = "%,d %s".format(n, if (n == 1) one else many)
    private fun recOf(r: String) = r.ifEmpty { null }

    fun thingItem(t: RecordMap.Thing) = Item(Kind.THING, t.uid, recOf(t.record), t.name)
    fun cabinetItem(m: Model, c: RecordMap.Cabinet) = Item(Kind.CABINET, c.uid, recOf(c.record), m.label(c))
    fun roomItem(r: RecordMap.Room) = Item(Kind.ROOM, r.uid, null, r.name)

    /**
     * A thing's row. Its line says what matters for its kind: a note "12 versions",
     * a counter "Number · 340 entries" ([whenWord] then adds "edited …" / "last …");
     * a home-only control just what it is. [where] (search, tidy up): where it lives.
     */
    internal fun thingRow(m: Model, t: RecordMap.Thing, where: Boolean): Row {
        val kind = shelfOf(t.type)
        val note = kind == Shelf.NOTES
        // IN A ROOM WITH SESSIONS a thing is told by its sessions: how many it was written in, and whether it is
        // empty now because none is open (Jim, 2026-11-26: "no awareness like no session active so currently empty")
        val room = if (kind == Shelf.CONTROLS) null else m.sessionRoom(t)
        val sessions = if (room != null) t.sessionUids.size else 0
        return Row(
            "t:" + t.uid, RowKind.THING, t.name.ifBlank { "Untitled" },
            listOfNotNull(
                // a note's icon says note or to-do; the other kinds mix, so their word leads
                if (note && !where) null else t.noun.replaceFirstChar { it.uppercase() },
                if (where) m.whereOf(t.record, t.drawerUid) else null,
                if (room != null && sessions > 0) counted(sessions, "session") else null,
                when {
                    kind == Shelf.CONTROLS -> null
                    note -> counted(t.entries, "version")
                    else -> counted(t.entries, "entry", "entries")
                },
                if (room != null) nowWords(room, t, note) else null,
                if (t.archived) "archived" else if (!m.hasTile(t) && kind != Shelf.CONTROLS) "no tile" else null,
            ),
            t.changed, t.type,
            // in a room with sessions, a tap shows its sessions here; eumeter's editor would show only what is there now
            opens = if (room != null && (sessions > 0 || room.sessions.isNotEmpty())) per(t.uid) else null,
            item = thingItem(t), archived = t.archived,
            whenWord = when { kind == Shelf.CONTROLS -> null; note -> "edited"; t.entries > 0 -> "last"; else -> "made" },
        )
    }

    /** What a thing in a room with sessions holds NOW, as a few words; null when there is nothing to say. */
    private fun nowWords(room: RecordMap.Room, t: RecordMap.Thing, note: Boolean): String? {
        val open = room.openSessions
        if (open.isNotEmpty()) {
            val n = open.sumOf { t.bySession[it.uid]?.count ?: 0 }
            return if (n > 0) "this session: " + counted(n, if (note) "version" else "entry", if (note) "versions" else "entries")
            else if (t.emptyNow) "empty in this session so far" else null
        }
        return if (t.emptyNow) "empty now, no session open" else null
    }

    // ── sessions: when, how long, by whom ──

    /** "2026/11/24 14:02" (the date alone while the clock is hidden — eu-common HiddenClock). */
    fun whenWords(ms: Long, zone: java.time.ZoneId = java.time.ZoneId.systemDefault()): String =
        com.eumeter.common.HiddenClock.dateTime(com.eumeter.common.EuDate.date(ms, java.util.TimeZone.getTimeZone(zone)), clock(ms, zone), " ")

    private fun clock(ms: Long, zone: java.time.ZoneId) =
        java.time.format.DateTimeFormatter.ofPattern("HH:mm").format(java.time.Instant.ofEpochMilli(ms).atZone(zone))

    /** "1 h 8 min", "12 min", "under a minute". */
    fun spanWords(ms: Long): String {
        val min = ms / 60_000
        return when {
            min < 1 -> "under a minute"
            min < 60 -> "$min min"
            else -> "${min / 60} h" + (if (min % 60 > 0) " ${min % 60} min" else "")
        }
    }

    /** "on Pixel", "Anna · on Pixel"; null when the registry doesn't say. */
    private fun byWords(s: RecordMap.Session): String? =
        listOfNotNull(s.person, s.device?.let { "on $it" }).joinToString(" · ").ifEmpty { null }

    private fun lengthWords(l: com.eumeter.app.domain.sync.SessionLength.Said): String =
        l.ranMs?.let { spanWords(it) } ?: "length not known: it ends before it starts"

    /** A session's line of facts: how long it ran (or "open now"), paused, by whom. */
    private fun sessionFacts(s: RecordMap.Session, now: Long, saysOpen: Boolean = true): List<String> = listOfNotNull(
        // under a title that already says it is open, only how long and whether paused
        if (s.open) (if (saysOpen) (if (s.pausedSince != null) "open now, paused · " else "open now · ") else if (s.pausedSince != null) "paused · " else "") +
            lengthWords(s.length(now)) + " so far"
        else s.endedAt?.let { e -> lengthWords(s.length(now)) + com.eumeter.common.HiddenClock.phrase(" · until " + clock(e, java.time.ZoneId.systemDefault())) },
        s.length(now).pausedMs.takeIf { it >= 60_000 && !s.open }?.let { "paused " + spanWords(it) },
        byWords(s),
    )

    /** A session as a row: when it began, its facts, and how much was written in it. */
    private fun sessionRow(m: Model, s: RecordMap.Session, now: Long, written: Int? = null, word: Pair<String, String> = "thing" to "things"): Row {
        val n = written ?: m.things.count { s.uid in it.sessionUids }
        return Row("s:" + s.uid, RowKind.SESSION, whenWords(s.startedAt),
            sessionFacts(s, now) + listOf(if (n == 0) "nothing written" else counted(n, word.first, word.second)),
            glyph = if (s.open) Glyph.SESSION_OPEN else Glyph.SESSION, opens = session(s.uid))
    }

    /** The line at the top of a room with sessions: is one open now, and what that means for what it shows. */
    private fun roomStatus(r: RecordMap.Room, now: Long): Row {
        val open = r.openSessions
        return if (open.isNotEmpty()) {
            val s = open.first()
            Row("i:room:" + r.uid, RowKind.STATUS, if (open.size > 1) "${open.size} sessions open now" else "Session open now",
                listOf("since " + whenWords(s.startedAt)) + sessionFacts(s, now, saysOpen = false), glyph = Glyph.SESSION_OPEN)
        } else Row("i:room:" + r.uid, RowKind.STATUS, "No session open now",
            listOfNotNull(
                if (r.cleanSlate) "its notes and counts are empty until the next one starts" else null,
                r.sessions.firstOrNull()?.let { "last one " + whenWords(it.startedAt) },
            ), glyph = Glyph.IDLE)
    }

    /** A room's way to its sessions, beside its contents. */
    private fun sessionsPlaceRow(r: RecordMap.Room) = Row("p:" + sessions(r.uid), RowKind.PLACE, "Sessions",
        listOfNotNull(counted(r.sessions.size, "session"), r.sessions.firstOrNull()?.let { "last " + whenWords(it.startedAt) }),
        glyph = Glyph.SESSIONS, opens = sessions(r.uid))

    /** What a room with sessions shows above its contents: whether one is open now, and its sessions. */
    private fun roomHead(m: Model, rec: String, now: Long): List<Row> {
        // a room that never held one says nothing of sessions (sleek until asked)
        val r = m.roomBy[rec]?.takeIf { it.usesSessions && it.sessions.isNotEmpty() } ?: return emptyList()
        return listOf(roomStatus(r, now)) + if (r.sessions.isNotEmpty()) listOf(sessionsPlaceRow(r)) else emptyList()
    }

    /** One thing's sessions (§ "per:"): itself, what it holds now, then each session it was written in, newest first. */
    private fun perRows(m: Model, t: RecordMap.Thing, now: Long): List<Row> {
        val room = m.sessionRoom(t) ?: return listOf(thingRow(m, t, false).copy(opens = null))
        val note = shelfOf(t.type) == Shelf.NOTES
        val word = if (note) "version" to "versions" else "entry" to "entries"
        val open = room.openSessions
        val inOpen = open.sumOf { t.bySession[it.uid]?.count ?: 0 }
        val status = when {
            open.isNotEmpty() && inOpen > 0 -> Row("i:per:" + t.uid, RowKind.STATUS, "Session open now",
                listOf("written in it: " + counted(inOpen, word.first, word.second)), glyph = Glyph.SESSION_OPEN)
            open.isNotEmpty() -> Row("i:per:" + t.uid, RowKind.STATUS, "Session open now",
                listOf(if (t.emptyNow) "nothing written in it yet, empty so far" else "nothing written in it yet"), glyph = Glyph.SESSION_OPEN)
            t.emptyNow -> Row("i:per:" + t.uid, RowKind.STATUS, "No session open now",
                listOf("empty until the next one" + (if (t.entries > 0) ": what was written is kept with each session below" else "")), glyph = Glyph.IDLE)
            else -> Row("i:per:" + t.uid, RowKind.STATUS, "No session open now",
                listOf("shows what was written last"), glyph = Glyph.IDLE)
        }
        val sessions = room.sessions.filter { (t.bySession[it.uid]?.count ?: 0) > 0 || it.open }
            .map { s -> sessionRow(m, s, now, t.bySession[s.uid]?.count ?: 0, word) }
        val outside = t.bySession[""]?.takeIf { it.count > 0 }?.let { o ->
            Row("o:" + t.uid, RowKind.STATUS, "Outside sessions", listOf(counted(o.count, word.first, word.second), "last " + whenWords(o.newest)), glyph = Glyph.IDLE)
        }
        return listOf(thingRow(m, t, false).copy(opens = null), status) +
            (if (sessions.isEmpty()) emptyList() else listOf(Row("s:per:${t.uid}", RowKind.SECTION, "Sessions", listOf(sessions.size.toString()))) + sessions) +
            listOfNotNull(outside)
    }

    /** One session (§ "session:"): when it ran, then what was written in it, by kind. */
    private fun sessionRows(m: Model, s: RecordMap.Session, now: Long): List<Row> {
        val head = Row("i:session:" + s.uid, RowKind.STATUS, if (s.open) "Open now" else "Ended",
            listOf("began " + whenWords(s.startedAt)) + sessionFacts(s, now, saysOpen = false), glyph = if (s.open) Glyph.SESSION_OPEN else Glyph.SESSION)
        val written = m.things.filter { (it.bySession[s.uid]?.count ?: 0) > 0 }
        if (written.isEmpty()) return listOf(head, Row("i:none:" + s.uid, RowKind.STATUS, "Nothing written in it", emptyList(), glyph = Glyph.IDLE))
        val rows = m.ordered(written, RecordMap.surfaceKey(s.roomUid, null)).map { t ->
            val n = t.bySession[s.uid]?.count ?: 0
            val note = shelfOf(t.type) == Shelf.NOTES
            val r = thingRow(m, t, false)
            r.copy(facts = listOf(counted(n, if (note) "version" else "entry", if (note) "versions" else "entries") + " in this session"),
                changed = t.bySession[s.uid]?.newest ?: r.changed)
        }
        return listOf(head) + byKind("session:${s.uid}", emptyList(), emptyList(), rows)
    }

    private fun cabinetRow(m: Model, c: RecordMap.Cabinet, where: Boolean): Row {
        return Row("c:" + c.uid, RowKind.CABINET, m.label(c),
            listOfNotNull(
                // under its kind's header the word is said already; in search and tidy up it isn't
                if (!where) null else if (m.isUnsorted(c)) "Unsorted" else if (c.isTop) "Cabinet" else "Drawer",
                if (where) m.whereOf(c.record, c.parentUid) else null,
                holds(m, cab(c.uid)).words(),
                if (m.cabinetDoor(c) == null && !m.isUnsorted(c)) "no door" else null,
            ),
            maxOf(c.updatedAt, m.thingsIn(c).maxOfOrNull { it.changed } ?: 0L),
            glyph = if (m.isUnsorted(c)) Glyph.UNSORTED else Glyph.CABINET, opens = cab(c.uid), item = cabinetItem(m, c), whenWord = "changed")
    }

    private fun roomRow(m: Model, r: RecordMap.Room): Row {
        return Row("r:" + r.uid, RowKind.ROOM, r.name.ifBlank { "Room" },
            listOfNotNull(
                when {
                    r.deleted -> "deleted"
                    r.archived -> "archived"
                    !m.hasDoor(r) -> "no door"
                    else -> null
                },
                if (!r.deleted) holds(m, room(r.uid)).words() else null,
                if (!r.deleted && r.usesSessions) (if (r.openSessions.isNotEmpty()) "session open now" else if (r.sessions.isNotEmpty()) counted(r.sessions.size, "session") else null) else null,
                r.parentRoom?.let { p -> "in " + (m.roomBy[p]?.name ?: "a room") },
            ),
            r.updatedAt, glyph = Glyph.ROOM, opens = if (r.deleted) null else room(r.uid), item = roomItem(r), archived = r.archived,
            whenWord = "changed")
    }

    private fun place(key: String, title: String, glyph: Glyph, facts: List<String>, opens: String) =
        Row("p:$key", RowKind.PLACE, title, facts, glyph = glyph, opens = opens)

    /**
     * HOW MUCH IS IN A PLACE (Jim, 2026-12-17: "maybe users want to see like on home not counting buried in buried in buried
     * in right, just straight?"): what is straight there, the same things its page lists; [everything] = all that is inside
     * what is there too, however deep. A place's row says the first; the second is for its details.
     */
    data class Holds(val things: Int = 0, val cabinets: Int = 0, val rooms: Int = 0, val drawers: Int = 0) {
        val all get() = things + cabinets + rooms + drawers
        operator fun plus(o: Holds) = Holds(things + o.things, cabinets + o.cabinets, rooms + o.rooms, drawers + o.drawers)
        /** "2 cabinets, 1 room, 12 things"; "empty". */
        fun words(): String = listOf(cabinets to "cabinet", drawers to "drawer", rooms to "room", things to "thing").filter { it.first > 0 }
            .joinToString(", ") { (n, w) -> counted(n, w) }.ifEmpty { "empty" }
    }

    fun holds(m: Model, place: String, everything: Boolean = false): Holds = when {
        place.startsWith("cab:") -> m.cabinetBy[place.removePrefix("cab:")]?.let { c ->
            val kids = m.children(c)
            val here = Holds(things = m.thingsIn(c).size, drawers = kids.size)
            if (everything) kids.fold(here) { sum, k -> sum + holds(m, cab(k.uid), true) } else here
        } ?: Holds()
        place == TOP || place.startsWith("room:") -> {
            val rec = if (place == TOP) "" else place.removePrefix("room:")
            val cabs = m.topCabinets(rec); val rooms = m.roomsIn(rec)
            val here = Holds(things = homeThings(m, rec).size, cabinets = cabs.size, rooms = rooms.size)
            if (everything) (cabs.map { cab(it.uid) } + rooms.map { room(it.uid) }).fold(here) { sum, p -> sum + holds(m, p, true) } else here
        }
        else -> Holds()
    }

    /** For a place's details: "12 here, 340 with everything inside"; just "12 here" where nothing is buried. */
    fun holdsWords(m: Model, place: String): String {
        val here = holds(m, place).all; val all = holds(m, place, everything = true).all
        return if (here == 0) "empty" else "%,d here".format(here) + if (all > here) ", %,d with everything inside".format(all) else ""
    }

    /** Things housed at a record's home (no cabinet). */
    fun homeThings(m: Model, rec: String) = m.things.filter { it.record == rec && it.drawerUid == null && !it.archived }

    /**
     * WHAT A RECORD'S HOME HOLDS, BY KIND ([Shelf], docs/EUFILES_RECORD_OPS.md §7.3): its
     * cabinets (Unsorted too), its rooms, then the things filed at home — notes, tracking,
     * alarms…, and the home-only controls folded at the end. Inside each kind, home's own
     * order: where each tile or door stands (page, row, column), then the most recently
     * changed, names only to break a tie.
     */
    fun homeRows(m: Model, rec: String, now: Long = System.currentTimeMillis()): List<Row> {
        val surface = RecordMap.surfaceKey(rec.ifEmpty { null }, null)
        val things = m.ordered(homeThings(m, rec), surface).map { thingRow(m, it, false) }
        val cabs = m.orderedCabinets(m.topCabinets(rec)).map { cabinetRow(m, it, false) }
        val rooms = m.orderedRooms(m.roomsIn(rec)).map { roomRow(m, it) }
        return roomHead(m, rec, now) + byKind("rec:$rec", cabs, rooms, things)
    }

    /**
     * The kinds, each under its header ([RowKind.SECTION]); the home-only controls as a
     * folded section ([RowKind.GROUP], closed). A kind with nothing shows no header; a
     * place holding one kind shows none at all. [things] keep their order within a kind.
     */
    fun byKind(id: String, cabinets: List<Row>, rooms: List<Row>, things: List<Row>, cabinetsTitle: String = Shelf.CABINETS.title): List<Row> {
        val parts = listOf(Shelf.CABINETS to cabinets, Shelf.ROOMS to rooms) +
            listOf(Shelf.NOTES, Shelf.TRACKING, Shelf.TIMES, Shelf.CONTROLS).map { k -> k to things.filter { shelfOf(it.type) == k } }
        val live = parts.filter { it.second.isNotEmpty() }
        if (live.size <= 1) return live.flatMap { it.second }
        return live.flatMap { (k, rows) ->
            val title = if (k == Shelf.CABINETS) cabinetsTitle else k.title
            if (k == Shelf.CONTROLS) group("$id:controls", title, null, counted(rows.size, "tile"), rows)
            else listOf(Row("s:$id:${k.name}", RowKind.SECTION, title, listOf(rows.size.toString()))) + rows
        }
    }

    /**
     * WHAT A TILE SHOWS OF ITS INSIDE (the grid, §7.4): a cabinet's or a room's first [n]
     * names in its own order (drawers and cabinets, rooms, then its things, controls left
     * out), so the house can be browsed one look per cabinet instead of a step into each.
     */
    fun inside(m: Model, r: Row, n: Int = 3): List<String> {
        val place = r.opens ?: return emptyList()
        if (r.kind != RowKind.CABINET && r.kind != RowKind.ROOM) return emptyList()
        return rows(m, place).asSequence()
            .filter { it.group == null && (it.kind == RowKind.THING || it.kind == RowKind.CABINET || it.kind == RowKind.ROOM) }
            .take(n).map { it.title }.toList()
    }

    /** An inline section: its header row, then its rows, each marked as folded into it. */
    private fun group(id: String, title: String, glyph: Glyph?, count: String, rows: List<Row>): List<Row> {
        val key = "g:$id"
        return listOf(Row(key, RowKind.GROUP, title, listOf(count), glyph = glyph)) + rows.map { it.copy(group = key) }
    }

    /** What a record holds, as places: its home, cabinets, Unsorted, rooms (the old overview, kept for remembered places). */
    private fun overview(m: Model, rec: String): List<Row> = buildList {
        val home = homeThings(m, rec)
        add(place(home(rec), "Home", Glyph.HOME, listOf(counted(home.size, "thing")), home(rec)))
        val cabs = m.topCabinets(rec).filter { !m.isUnsorted(it) }
        add(place(cabs(rec), "Cabinets", Glyph.CABINETS, listOf(counted(cabs.size, "cabinet")), cabs(rec)))
        m.topCabinets(rec).firstOrNull { m.isUnsorted(it) }?.let { u ->
            add(place(cab(u.uid), "Unsorted", Glyph.UNSORTED, listOf(counted(m.thingsIn(u).size, "thing")), cab(u.uid)).copy(item = cabinetItem(m, u)))
        }
        val rooms = m.roomsIn(rec)
        if (rec.isEmpty() || rooms.isNotEmpty()) add(place(rooms(rec), "Rooms", Glyph.ROOMS, listOf(counted(rooms.size, "room")), rooms(rec)))
    }

    private fun tidyCount(m: Model, g: String) = when (g) {
        "archived" -> m.archived.size; "removed" -> m.removed.size; "notile" -> m.noTile.size
        "doorless" -> m.doorless.size; "rooms" -> m.deletedRooms.size; "empty" -> m.empty.size; else -> m.leftovers.size
    }
    fun tidyTitle(g: String) = when (g) {
        "archived" -> "Archived"; "removed" -> "Removed tiles"; "notile" -> "No tile anywhere"
        "doorless" -> "Rooms with no door"; "rooms" -> "Deleted rooms"; "empty" -> "Empty cabinets"; else -> "Leftovers"
    }
    private fun tidyGlyph(g: String) = when (g) {
        "archived" -> Glyph.ARCHIVED; "removed" -> Glyph.REMOVED; "notile" -> Glyph.NOTILE
        "doorless" -> Glyph.DOORLESS; "rooms" -> Glyph.REMOVED; "empty" -> Glyph.EMPTY; else -> Glyph.LEFTOVER
    }
    private fun tidyBlurb(g: String) = when (g) {
        "archived" -> "Out of view; history kept"
        "removed" -> "Tiles taken off a grid in the last 30 days: restore them in eumeter (gear › Removed tiles)"
        "notile" -> "Housed, but shown nowhere"
        "doorless" -> "No door leads to them: archived or forgotten"
        "rooms" -> "Each with everything recorded in it; restore brings it back"
        "empty" -> "Nothing inside"
        else -> "Old default cabinets, notes never written in, things filed in a cabinet that's gone"
    }

    fun rows(m: Model, place: String, now: Long = System.currentTimeMillis()): List<Row> = when {
        place.startsWith("sessions:") -> m.roomBy[place.removePrefix("sessions:")]?.let { r -> listOf(roomStatus(r, now)) + r.sessions.map { sessionRow(m, it, now) } }.orEmpty()
        place.startsWith("session:") -> m.sessionBy[place.removePrefix("session:")]?.let { sessionRows(m, it, now) }.orEmpty()
        place.startsWith("per:") -> m.thingBy[place.removePrefix("per:")]?.let { perRows(m, it, now) }.orEmpty()
        place == TOP -> homeRows(m, "") + listOf(
            place(TIDY, "Tidy up", Glyph.TIDY, listOf(counted(TIDY_GROUPS.filter { it != "rooms" }.sumOf { tidyCount(m, it) }, "thing") + " to look at"), TIDY))
        place.startsWith("home:") -> place.removePrefix("home:").let { rec -> m.ordered(homeThings(m, rec), RecordMap.surfaceKey(rec.ifEmpty { null }, null)).map { thingRow(m, it, false) } }
        place.startsWith("cabs:") -> m.orderedCabinets(m.topCabinets(place.removePrefix("cabs:")).filter { !m.isUnsorted(it) }).map { cabinetRow(m, it, false) }
        place.startsWith("cab:") -> m.cabinetBy[place.removePrefix("cab:")]?.let { c ->
            val drawers = m.orderedCabinets(m.children(c)).map { cabinetRow(m, it, false) }
            val things = m.ordered(m.thingsIn(c), RecordMap.surfaceKey(null, c.uid)).map { thingRow(m, it, false) }
            byKind("cab:${c.uid}", drawers, emptyList(), things, cabinetsTitle = "Drawers")
        }.orEmpty()
        place.startsWith("rooms:") -> m.orderedRooms(m.roomsIn(place.removePrefix("rooms:"))).map { roomRow(m, it) }
        place.startsWith("room:") -> place.removePrefix("room:").let { uid -> if (uid in m.roomBy) homeRows(m, uid, now) else emptyList() }
        place == TIDY -> TIDY_GROUPS.map { g -> place("$TIDY:$g", tidyTitle(g), tidyGlyph(g), listOf(counted(tidyCount(m, g), "thing"), tidyBlurb(g)), "$TIDY:$g") }
        place == "$TIDY:archived" -> m.archived.map { thingRow(m, it, true) }
        place == "$TIDY:notile" -> m.noTile.map { thingRow(m, it, true) }
        place == "$TIDY:doorless" -> m.doorless.map { roomRow(m, it) }
        place == "$TIDY:rooms" -> m.deletedRooms.map { roomRow(m, it) }
        place == "$TIDY:empty" -> m.empty.map { cabinetRow(m, it, true) }
        place == "$TIDY:leftover" -> m.leftovers.map { x -> if (x is RecordMap.Cabinet) cabinetRow(m, x, true) else thingRow(m, x as RecordMap.Thing, true) }
        place == "$TIDY:removed" -> m.removed.map { r ->
            Row("x:" + r.uid, RowKind.REMOVED, r.name, listOfNotNull(r.kind.replaceFirstChar { it.uppercase() },
                r.count.takeIf { it > 0 }?.let { counted(it, "thing") }, r.roomUid?.let { u -> "in " + (m.roomBy[u]?.name ?: "a room") }), r.removedAt)
        }
        else -> emptyList()
    }

    fun title(m: Model?, place: String): String = when {
        place == TOP -> "eumeter"
        place.startsWith("home:") -> "Home"
        place.startsWith("cabs:") -> "Cabinets"
        place.startsWith("cab:") -> m?.cabinetBy?.get(place.removePrefix("cab:"))?.let { m.label(it) } ?: "Cabinet"
        place.startsWith("rooms:") -> "Rooms"
        place.startsWith("room:") -> m?.roomBy?.get(place.removePrefix("room:"))?.name?.ifBlank { "Room" } ?: "Room"
        place == TIDY -> "Tidy up"
        place.startsWith("$TIDY:") -> tidyTitle(place.removePrefix("$TIDY:"))
        place.startsWith("sessions:") -> "Sessions"
        place.startsWith("session:") -> m?.sessionBy?.get(place.removePrefix("session:"))?.let { "Session " + whenWords(it.startedAt) } ?: "Session"
        place.startsWith("per:") -> m?.thingBy?.get(place.removePrefix("per:"))?.name?.ifBlank { "Untitled" } ?: "Note"
        else -> "eumeter"
    }

    /** The quiet line under a place's title, where it says more than a count: whose sessions, where a thing lives. */
    fun subtitle(m: Model, place: String): String? = when {
        place.startsWith("sessions:") -> m.roomBy[place.removePrefix("sessions:")]?.name?.ifBlank { "Room" }
        place.startsWith("session:") -> m.sessionBy[place.removePrefix("session:")]?.let { s -> m.roomBy[s.roomUid]?.name?.ifBlank { "Room" } }
        place.startsWith("per:") -> m.thingBy[place.removePrefix("per:")]?.let { t -> m.whereOf(t.record, t.drawerUid) }
        else -> null
    }

    /** The place above [place] (Up); null above the top. */
    /** A record's own place: the top for the main record, the room's for a room. */
    fun recordPlace(rec: String) = if (rec.isEmpty()) TOP else room(rec)

    fun parent(m: Model?, place: String): String? = when {
        place == TOP -> null
        place.startsWith("home:") || place.startsWith("cabs:") || place.startsWith("rooms:") -> recordPlace(place.substringAfter(':'))
        // a top cabinet's place above is its record's home (where it shows), a drawer's its cabinet
        place.startsWith("cab:") -> m?.cabinetBy?.get(place.removePrefix("cab:"))?.let { c ->
            c.parentUid?.let { cab(it) } ?: recordPlace(c.record)
        } ?: TOP
        // a room's place above is the home it shows in: the main record's, or the room it is in
        place.startsWith("room:") -> m?.roomBy?.get(place.removePrefix("room:"))?.let { recordPlace(it.parentRoom.orEmpty()) } ?: TOP
        place == TIDY -> TOP
        place.startsWith("$TIDY:") -> TIDY
        place.startsWith("sessions:") -> room(place.removePrefix("sessions:"))
        place.startsWith("session:") -> m?.sessionBy?.get(place.removePrefix("session:"))?.let { sessions(it.roomUid) } ?: TOP
        // a thing's sessions sit where the thing is housed: its cabinet, else its record's home
        place.startsWith("per:") -> m?.thingBy?.get(place.removePrefix("per:"))?.let { t ->
            t.drawerUid?.takeIf { it in m.cabinetBy }?.let { cab(it) } ?: recordPlace(t.record)
        } ?: TOP
        else -> TOP
    }

    /** From the top down to [place]: (title, place). */
    fun crumbs(m: Model?, place: String): List<Pair<String, String>> {
        val out = ArrayList<Pair<String, String>>()
        var p: String? = place; var hops = 0
        while (p != null && hops++ < 64) { out += title(m, p) to p; p = parent(m, p) }
        return out.reversed()
    }

    // ── what can be done to a selection ──

    enum class Act { OPEN_IN_EUMETER, VERSIONS, RENAME, MOVE, ARCHIVE, UNARCHIVE, RESTORE, DELETE }

    fun acts(m: Model, items: List<Item>): List<Act> {
        if (items.isEmpty()) return emptyList()
        // in Deleted rooms there is one thing to do
        if (items.any { it.kind == Kind.ROOM && m.roomBy[it.uid]?.deleted == true }) return if (items.all { it.kind == Kind.ROOM && m.roomBy[it.uid]?.deleted == true }) listOf(Act.RESTORE) else emptyList()
        val one = items.singleOrNull()
        val things = items.mapNotNull { if (it.kind == Kind.THING) m.thingBy[it.uid] else null }
        val allThings = things.size == items.size
        return buildList {
            if (one?.kind == Kind.THING) add(Act.OPEN_IN_EUMETER)
            // a note's or to-do's every version, in eumeter's log (docs/EUFILES_RECORD_OPS.md §7.5)
            if (one?.kind == Kind.THING && m.thingBy[one.uid]?.let { shelfOf(it.type) == Shelf.NOTES } == true) add(Act.VERSIONS)
            if (one != null && when (one.kind) {
                    Kind.THING -> true
                    Kind.CABINET -> m.cabinetBy[one.uid]?.let { !m.isUnsorted(it) } == true
                    Kind.ROOM -> m.roomBy[one.uid]?.deleted == false
                }) add(Act.RENAME)
            if (destinations(m, items).isNotEmpty()) add(Act.MOVE)
            if (allThings && things.none { it.archived }) add(Act.ARCHIVE)
            if (allThings && things.all { it.archived }) add(Act.UNARCHIVE)
            add(Act.DELETE)
        }
    }

    /** Where a selection can be moved to: one record only, things and drawers (a cabinet stays a cabinet). */
    data class Dest(val to: String, val label: String, val depth: Int)

    fun destinations(m: Model, items: List<Item>): List<Dest> {
        if (items.isEmpty() || items.map { it.room }.toSet().size != 1) return emptyList()
        if (items.any { it.kind == Kind.ROOM }) return emptyList()
        val cabs = items.filter { it.kind == Kind.CABINET }.map { m.cabinetBy[it.uid] ?: return emptyList() }
        if (cabs.any { it.isTop }) return emptyList()
        val things = items.filter { it.kind == Kind.THING }.map { m.thingBy[it.uid] ?: return emptyList() }
        val rec = items.first().room.orEmpty()
        val barred = cabs.flatMap { m.subtree(it) }.map { it.uid }.toSet()
        val currentParents = (cabs.map { it.parentUid } + things.map { it.drawerUid }).toSet()
        val unsorted = m.topCabinets(rec).firstOrNull { m.isUnsorted(it) }
        return buildList {
            if (cabs.isEmpty() && currentParents != setOf(null)) add(Dest(RecordAsk.TO_HOME, "Home", 0))
            if (currentParents != setOf(unsorted?.uid ?: RecordMap.unsortedUid(rec.ifEmpty { null })))
                add(Dest(if (cabs.isEmpty() && unsorted == null) RecordAsk.TO_UNSORTED else (unsorted?.uid ?: RecordAsk.TO_UNSORTED), "Unsorted", 0))
            fun walk(c: RecordMap.Cabinet, depth: Int) {
                if (c.uid in barred) return
                if (setOf(c.uid) != currentParents) add(Dest(c.uid, m.label(c), depth))
                m.orderedCabinets(m.children(c)).forEach { walk(it, depth + 1) }
            }
            m.orderedCabinets(m.topCabinets(rec).filter { !m.isUnsorted(it) }).forEach { walk(it, 0) }
        }.filter { !(it.to == RecordAsk.TO_UNSORTED && cabs.isNotEmpty()) }
    }
}
