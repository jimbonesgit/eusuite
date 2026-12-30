package com.eumeter.eucalendar.shared

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.eumeter.common.FamilyCalendar
import com.eumeter.common.FamilyCapture
import com.eumeter.eucalendar.core.Agenda
import com.eumeter.eucalendar.core.Event
import com.eumeter.eucalendar.core.Handover
import com.eumeter.eucalendar.core.EvTime
import com.eumeter.eucalendar.core.Ical
import com.eumeter.eucalendar.core.IcalFile
import com.eumeter.eucalendar.core.Occurrence
import com.eumeter.eucalendar.core.Occurrences
import com.eumeter.eucalendar.core.Reimport
import com.eumeter.eucalendar.core.Shelf
import com.eumeter.eucalendar.core.Shown
import com.eumeter.look.EuChips
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.ZoneId

/**
 * THE SHARED SPACE, IN MEMORY: the calendars in the person's order, each
 * one's events, the settings — read from the shelf's plain files at start
 * and written back on every change (the shelf's safe write, one writer, in
 * order). The same class on the phone and the computer; what differs comes
 * through [host].
 *
 * Rows are worked out per ask ([rows]): own and imported calendars from
 * memory, the phone's calendars and eumeter's layer where they live, each
 * time, so nothing of theirs is ever kept here.
 */
class Store(val host: CalHost) {
    val shelf = Shelf(host.dataDir)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    /** One writer, in order: a later save never lands before an earlier one. */
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    private val disk = Dispatchers.IO.limitedParallelism(1)

    var state by mutableStateOf(Shelf.State(emptyList(), Shelf.Settings()))
        private set
    private var files by mutableStateOf<Map<String, IcalFile>>(emptyMap())
    /** False until the files are read: the first frame says so rather than showing an empty month as if it were true. */
    var ready by mutableStateOf(false)
        private set
    /** Goes up whenever what a screen shows may have changed: screens read their rows again. */
    var changes by mutableIntStateOf(0)
        private set
    var eumeterHere by mutableStateOf(false)
        private set
    var deviceList by mutableStateOf<List<DeviceCal>>(emptyList())
        private set
    /** eumeter is not on this device at all (looked at, not assumed): the day's end is eucalendar's own to offer and set. */
    var alone by mutableStateOf(false)
        private set
    /** A day or an event another app asked to see (a family link): the app goes there and clears it. */
    var wantedDay by mutableStateOf<LocalDate?>(null)
    /** An event's link (FamilyCalendar.eventLink), waiting for the files to be read. */
    var wantedEvent by mutableStateOf<com.eumeter.common.EuLink?>(null)
    /** A calendar file another app opened or shared here (its name and text): the calendars' page takes it and asks. */
    var handed by mutableStateOf<Pair<String, String>?>(null)

    /** One-line notes: what was done, and what was not (with Undo where there is one). */
    val chips = EuChips()

    val zone: ZoneId get() = ZoneId.systemDefault()
    val settings: Shelf.Settings get() = state.settings

    /**
     * WHEN THE PERSON'S DAY ENDS, minutes after midnight (Jim, 2026-12-21: "eucalendar should use user-set days
     * for where to show things … a 1am flight is really kind of part of the day before"). eumeter's "day change
     * time" where eumeter is on the device (one setting, changed there: [refreshOthers] hears it); alone,
     * eucalendar's own "My day ends at", midnight until the person chooses. Every row is placed by it
     * (eu-common FamilyDay, core Occurrences); nothing written ever changes by it.
     */
    val dayEnd: Int get() = state.settings.dayEndMinute

    /** Today, as the person's day: at 01:00 with a day that ends at 04:00 it is still yesterday's date. */
    fun today(): LocalDate = Agenda.dayOf(System.currentTimeMillis(), zone, dayEnd)
    val calendars: List<Shelf.Cal> get() = state.calendars
    val ownCalendars: List<Shelf.Cal> get() = state.calendars.filter { it.kind == Shelf.Kind.OWN }

    init {
        scope.launch(disk) {
            val s = runCatching { shelf.load() }.getOrElse { Shelf.State(listOf(Shelf.Cal(Shelf.FIRST_ID, Shelf.FIRST_NAME, Shelf.Kind.OWN)), Shelf.Settings()) }
            val f = s.calendars.associate { it.id to shelf.read(it.id) }
            state = s; files = f; ready = true; changes++
            s.calendars.filter { f[it.id]?.unreadable == true }.forEach { said(it) }
            refreshOthers()
        }
    }

    private var wasHere = false

    /** Looks again at who else is here: eumeter, the phone's calendars. Called at start and when the window comes back. */
    fun refreshOthers() {
        scope.launch(Dispatchers.IO) {
            val here = runCatching { host.eumeter.present() }.getOrDefault(false)
            val dev = host.deviceCalendars
            val list = if (dev != null && settings.device && runCatching { dev.granted() }.getOrDefault(false)) runCatching { dev.list() }.getOrDefault(emptyList()) else emptyList()
            eumeterHere = here; deviceList = list
            if (ready) runCatching { followEumeterDay() }
            alone = !here && !runCatching { host.eumeter.installed() }.getOrDefault(false)
            // what they hold may have changed while this window was away: the rows are read again, not only the list of who is here
            if (here || list.isNotEmpty() || wasHere) changes++
            // what was saved while eumeter was away, and later times of events already saved: once each time it is there
            if (!here) handedOnceHere = false else if (ready) { remind(mayAsk = !handedOnceHere); handedOnceHere = true }
            wasHere = here
        }
    }

    /**
     * eumeter's day is the calendar's day. Heard: kept (so the days stand the same with no screen open, and while
     * eumeter is not running). eumeter gone from the device: its last word becomes eucalendar's own setting, so
     * nothing moves, and the person may now change it here.
     */
    private fun followEumeterDay() {
        val heard = host.eumeter.dayChange()?.takeIf { it in 0 until 24 * 60 }
        val s = state.settings
        when {
            heard != null && heard != s.eumeterDay -> keep(state.copy(settings = s.copy(eumeterDay = heard)))
            heard == null && s.eumeterDay != null && !host.eumeter.installed() ->
                keep(state.copy(settings = s.copy(eumeterDay = null, dayEnd = s.dayEnd ?: s.eumeterDay)))
        }
    }

    fun eventsOf(id: String): List<Event> = files[id]?.events.orEmpty()
    fun calendar(id: String): Shelf.Cal? = state.calendars.firstOrNull { it.id == id }

    /** Every row of the person's days [from] to [to], from every layer that is switched on. */
    suspend fun rows(from: LocalDate, to: LocalDate): List<Shown> = withContext(Dispatchers.IO) {
        val s = state; val f = files; val z = zone; val end = s.settings.dayEndMinute
        val out = ArrayList<Shown>(Agenda.shelfRows(s.calendars, { f[it]?.events.orEmpty() }, from, to, z, end))
        val dev = host.deviceCalendars
        if (dev != null && s.settings.device && runCatching { dev.granted() }.getOrDefault(false))
            runCatching { out += dev.rows(from, to, z, s.settings.deviceOff, s.calendars.size, end) }
        if (s.settings.eumeterLayer) runCatching {
            val (a, b) = Agenda.window(from, to, z, end)
            host.eumeter.list(a, b)?.let { out += Agenda.eumeter(it, z, s.calendars.size + 1, end) }
        }
        out
    }

    // ── writing ──────────────────────────────────────────────────────────

    private fun keep(next: Shelf.State) {
        state = next; changes++
        scope.launch(disk) { runCatching { shelf.save(next) }.onFailure { chips.say("The calendars' list could not be saved: ${it.message ?: "the disk refused"}.") } }
    }

    /** “My calendar” could not be read: said in one line, with where its file is. */
    private fun said(cal: Shelf.Cal) =
        chips.say("“${cal.name}” could not be read, so it is shown empty and nothing is saved to it. Its file is kept as it is: ${shelf.file(cal.id).path}")

    /**
     * Is [id] a calendar whose file could not be read? Looked at again each time it is asked (the disk may
     * have refused only for a moment): readable now, its events are taken in and it is an ordinary calendar.
     */
    private fun stillUnreadable(id: String): Boolean {
        if (files[id]?.unreadable != true) return false
        val again = runCatching { shelf.read(id) }.getOrNull() ?: return true
        if (again.unreadable) return true
        files = files + (id to again); changes++
        return false
    }

    private fun put(cal: Shelf.Cal, events: List<Event>) {
        // NEVER OVER A FILE THAT COULD NOT BE READ: what is held for it is "empty", and saving that with one new
        // event would replace everything the file still has (Shelf.write refuses too, whoever asks).
        if (files[cal.id]?.unreadable == true) {
            if (stillUnreadable(cal.id)) { said(cal); return }
            // readable after all: what was asked for was worked out from "empty", so it is not applied; ask again
            chips.say("“${cal.name}” can be read again. Nothing was changed: please do that once more.")
            return
        }
        val other = files[cal.id]?.other.orEmpty()
        files = files + (cal.id to IcalFile(cal.name, events, other, 0))
        changes++
        scope.launch(disk) {
            runCatching { shelf.write(cal, events, other) }.onFailure { chips.say("“${cal.name}” could not be saved: ${it.message ?: "the disk refused"}.") }
        }
        remind()
    }

    fun set(change: Shelf.Settings.() -> Shelf.Settings) {
        keep(state.copy(settings = state.settings.change()))
        refreshOthers()
    }

    /** A new own event, or [e] in place of the one it had the key of ([wasIn], [wasKey]); it may move to another own calendar. */
    fun saveEvent(calId: String, e: Event, wasIn: String? = null, wasKey: String? = null) {
        val cal = calendar(calId)?.takeIf { it.kind == Shelf.Kind.OWN } ?: return
        if (wasIn != null && wasIn != calId) calendar(wasIn)?.let { old -> put(old, eventsOf(wasIn).filterNot { it.key == wasKey }) }
        val now = eventsOf(calId)
        val at = now.indexOfFirst { it.key == (wasKey ?: e.key) }
        put(cal, if (at >= 0 && (wasIn == null || wasIn == calId)) now.toMutableList().also { it[at] = e } else now + e)
    }

    /** The whole event goes, with every changed occurrence of it. Offers Undo. */
    fun deleteEvent(calId: String, e: Event) {
        val cal = calendar(calId)?.takeIf { it.kind == Shelf.Kind.OWN } ?: return
        val before = eventsOf(calId)
        put(cal, before.filterNot { it.uid == e.uid })
        chips.offer("“${e.summary.ifBlank { "The event" }}” deleted.") { calendar(calId)?.let { put(it, before) } }
    }

    /** One occurrence of a repeating event goes; the rest stay. Offers Undo. */
    fun deleteOccurrence(calId: String, o: Occurrence) {
        val cal = calendar(calId)?.takeIf { it.kind == Shelf.Kind.OWN } ?: return
        val before = eventsOf(calId)
        // a changed occurrence is taken out by the start it replaced
        val gone: EvTime = o.event.recurrenceId ?: o.start
        val after = before.filterNot { it.uid == o.event.uid && it.recurrenceId != null && it.key == o.event.key }
            .map { if (it.uid == o.event.uid && it.recurrenceId == null) it.copy(exdates = it.exdates + gone) else it }
        put(cal, after)
        chips.offer("That one day of “${o.event.summary.ifBlank { "the event" }}” deleted.") { calendar(calId)?.let { put(it, before) } }
    }

    // ── calendars ────────────────────────────────────────────────────────

    fun addOwn(name: String): Shelf.Cal {
        val cal = Shelf.Cal(shelf.newId(Shelf.Kind.OWN, state.calendars), name.trim().ifBlank { "Calendar" }, Shelf.Kind.OWN, freeColour())
        files = files + (cal.id to IcalFile(cal.name, emptyList(), emptyList(), 0))
        keep(state.copy(calendars = state.calendars + cal))
        put(cal, emptyList())
        return cal
    }

    private fun freeColour(): Int {
        val used = state.calendars.map { it.colour }.toSet()
        return com.eumeter.eucalendar.core.Dots.COLOURS.indices.firstOrNull { it !in used } ?: (state.calendars.size % com.eumeter.eucalendar.core.Dots.COLOURS.size)
    }

    fun change(id: String, how: Shelf.Cal.() -> Shelf.Cal) {
        val was = calendar(id) ?: return
        val now = was.how().copy(id = was.id, kind = was.kind)
        keep(state.copy(calendars = state.calendars.map { if (it.id == id) now else it }))
        // the file carries the calendar's name too
        if (now.name != was.name) put(now, eventsOf(id))
    }

    /** One place up or down in the person's order. */
    fun move(id: String, by: Int) {
        val list = state.calendars.toMutableList()
        val i = list.indexOfFirst { it.id == id }
        val j = i + by
        if (i < 0 || j !in list.indices) return
        list.add(j, list.removeAt(i))
        keep(state.copy(calendars = list))
    }

    /** May [id] be removed? The last own calendar stays: there must be somewhere to add an event. */
    fun removable(id: String): Boolean = calendar(id)?.let { it.kind == Shelf.Kind.FILE || ownCalendars.size > 1 || files[id]?.unreadable == true } ?: false

    /** The calendar and its events go from eucalendar (an imported one's original file is not touched). Offers Undo. */
    fun remove(id: String) {
        val cal = calendar(id) ?: return
        if (!removable(id)) return
        val file = files[id]
        val at = state.calendars.indexOf(cal)
        if (file?.unreadable == true) {
            // its file is set aside, never deleted, and there is nothing to put back: no Undo that would write "empty"
            files = files - id
            keep(state.copy(calendars = state.calendars - cal))
            scope.launch(disk) { shelf.delete(id) }
            remind()
            chips.say("“${cal.name}” removed. Its file could not be read and is kept: ${shelf.asideOf(id).path}")
            if (ownCalendars.isEmpty()) addOwn(Shelf.FIRST_NAME)
            return
        }
        files = files - id
        keep(state.copy(calendars = state.calendars - cal))
        scope.launch(disk) { shelf.delete(id) }
        remind()
        chips.offer("“${cal.name}” removed.") {
            if (calendar(id) == null) {
                keep(state.copy(calendars = state.calendars.toMutableList().also { it.add(at.coerceIn(0, it.size), cal) }))
                files = files + (id to (file ?: IcalFile(cal.name, emptyList(), emptyList(), 0)))
                put(cal, file?.events.orEmpty())
            }
        }
    }

    // ── calendar files in and out ────────────────────────────────────────

    /** A picked file, read and compared with what is kept, before anything is changed. */
    class Incoming(val fileName: String, val file: IcalFile, val name: String, /** The kept calendar this looks like a newer export of. */ val match: Shelf.Cal?, val shared: Int)

    /** [text] as a calendar file; null when it is not one. */
    fun read(fileName: String, text: String): Incoming? {
        val f = Ical.parse(text) ?: return null
        val name = f.name ?: fileName.substringAfterLast('/').removeSuffix(".ics").removeSuffix(".ical").removeSuffix(".ifb").ifBlank { "Calendar" }
        // the same calendar again: the imported one that shares the most events with it (by uid), else one of the same name
        val best = state.calendars.filter { it.kind == Shelf.Kind.FILE }.map { it to Reimport.shared(eventsOf(it.id), f.events) }.filter { it.second > 0 }.maxByOrNull { it.second }
        val match = best?.first ?: state.calendars.firstOrNull { it.kind == Shelf.Kind.FILE && it.name == name }
        return Incoming(fileName, f, name, match, best?.second ?: 0)
    }

    /** [inc] as a calendar of its own in the shared space. */
    fun importNew(inc: Incoming): Shelf.Cal {
        val cal = Shelf.Cal(shelf.newId(Shelf.Kind.FILE, state.calendars), inc.name, Shelf.Kind.FILE, freeColour(), true, inc.fileName, System.currentTimeMillis())
        files = files + (cal.id to IcalFile(cal.name, inc.file.events, inc.file.other, 0))
        keep(state.copy(calendars = state.calendars + cal))
        put(cal, inc.file.events)
        chips.say("“${cal.name}” added: ${count(inc.file.events.size, "event")}" + skippedWords(inc.file) + ".")
        return cal
    }

    /** [inc] read in over [cal], matched by uid: nothing doubles; what the file no longer has is kept and counted. */
    fun importInto(inc: Incoming, cal: Shelf.Cal) {
        if (stillUnreadable(cal.id)) { said(cal); return }
        val r = Reimport.merge(eventsOf(cal.id), inc.file.events)
        val now = cal.copy(source = inc.fileName, importedAt = System.currentTimeMillis())
        files = files + (cal.id to IcalFile(now.name, r.events, inc.file.other.ifEmpty { files[cal.id]?.other.orEmpty() }, 0))
        keep(state.copy(calendars = state.calendars.map { if (it.id == cal.id) now else it }))
        put(now, r.events)
        chips.say("“${cal.name}” updated: ${r.added} new, ${r.updated} changed, ${r.same} the same" +
            (if (r.kept > 0) ", ${r.kept} not in this file and kept" else "") + skippedWords(inc.file) + ".")
    }

    private fun skippedWords(f: IcalFile) = if (f.skipped > 0) "; ${count(f.skipped, "event")} could not be read and ${if (f.skipped == 1) "was" else "were"} left out" else ""
    private fun count(n: Int, word: String) = if (n == 1) "1 $word" else "$n ${word}s"

    /** One calendar as a calendar file. */
    fun exportText(id: String): String? = calendar(id)?.let { Ical.write(it.name, eventsOf(id), files[id]?.other.orEmpty()) }

    /** Every own and imported calendar in one file (the phone's calendars and eumeter's layer are not eucalendar's to export). */
    fun exportAllText(): String = Ical.write("eucalendar", state.calendars.flatMap { eventsOf(it.id) })

    // ── the phone's calendars ────────────────────────────────────────────

    /** "Show the calendars on this phone": the one moment READ_CALENDAR is asked for. */
    fun showDevice() {
        val dev = host.deviceCalendars ?: return
        val on = { set { copy(device = true) } }
        if (dev.granted()) on() else dev.ask { ok ->
            if (ok) on() else chips.say("Android did not let eucalendar read this ${host.device}'s calendars. Nothing was changed.")
        }
    }

    // ── eumeter ──────────────────────────────────────────────────────────

    private var handedOnceHere = false
    /** The events eumeter said it reminds of (FamilyCapture.ReminderSet.eventOf); null = not heard yet. */
    private var remindedOf by mutableStateOf<Set<String>?>(null)
    /** The eumeter here takes an event's reminder by itself; false = an older one, which takes one at a time by the button. */
    var eumeterTakesSets by mutableStateOf(true)
        private set
    @Volatile private var handing = 0
    private var reminding: kotlinx.coroutines.Job? = null

    /**
     * AN EVENT WITH A REMINDER REMINDS: every own event's reminder goes to eumeter as one set (core Handover), after
     * every save and at each start, and eumeter does what differs: a changed event's reminder is replaced there, a
     * deleted event's withdrawn, later times follow. It asks the person only when something new needs their yes and
     * they have not said "Not now" to just that. Nothing is said when eumeter is not here: the line under the
     * reminder says so already. A calendar that could not be read hands nothing: its events are unknown, not gone.
     * [now]: the link of the event whose button was pressed.
     */
    private fun remind(mayAsk: Boolean = true, now: String? = null) {
        reminding?.cancel()
        // a hand-over that may ask is not lost to one that may not and came right after it
        val ask = mayAsk || askWaits; askWaits = ask
        reminding = scope.launch(Dispatchers.IO) {
            if (now == null) delay(400)   // an event moved to another calendar is two saves: one hand-over
            val f = files
            if (ownCalendars.any { f[it.id]?.unreadable == true }) return@launch
            if (!runCatching { host.eumeter.present() }.getOrDefault(false)) { eumeterHere = false; handedOnceHere = false; return@launch }
            val takes = runCatching { host.eumeter.takesSets() }.getOrDefault(false)
            eumeterTakesSets = takes
            if (!takes) { remindedOf = emptySet(); return@launch }
            val items = Handover.items(ownCalendars.map { it.id to f[it.id]?.events.orEmpty() }, System.currentTimeMillis(), zone)
            val text = FamilyCapture.ReminderSet(items).itemsText()
            val mine = ++handing
            val reply = runCatching { host.eumeter.hand(text, now) }.getOrNull()
            if (reply == null) { if (remindedOf == null) remindedOf = emptySet(); if (now != null) chips.say("eumeter did not answer. Nothing was changed: try again."); return@launch }
            remindedOf = reply.reminded; changes++
            askWaits = false
            if (reply.ask && ask) host.eumeter.askAll(text, now) { ok ->
                if (mine != handing) return@askAll
                if (!ok) chips.say("eumeter did not take the reminder, so it will not remind you.")
                scope.launch(Dispatchers.IO) { runCatching { host.eumeter.hand(text, null) }.getOrNull()?.let { if (mine == handing) { remindedOf = it.reminded; changes++ } } }
            }
        }
    }
    @Volatile private var askWaits = false

    /** Does eumeter remind of [e]? Null = not heard yet, or [e] has no time still to come. */
    fun reminds(calId: String, e: Event): Boolean? {
        val of = remindedOf ?: return null
        if (FamilyCapture.ReminderSet.eventOf(FamilyCalendar.eventLink(calId, e.uid).format()) in of) return true
        val min = e.reminderMin ?: return null
        return if (Occurrences.nextStart(eventsOf(calId), e, System.currentTimeMillis() + min * 60_000L, zone) == null) null else false
    }

    /** The button on an event's page: this event's reminder, whatever was said to eumeter about it before; an older eumeter is handed its next time alone. */
    fun remindInEumeter(calId: String, e: Event) {
        if (eumeterTakesSets) { remind(now = FamilyCalendar.eventLink(calId, e.uid).format()); return }
        val min = e.reminderMin ?: 0
        val next = Occurrences.nextStart(eventsOf(calId), e, System.currentTimeMillis() + min * 60_000L, zone) ?: return
        val title = e.summary.ifBlank { "Event" }
        val words = if (next.allDay) title else title + " · " + Agenda.clock(next.startMs, zone)
        host.eumeter.remindOne(words, next.startMs - min * 60_000L, FamilyCalendar.eventLink(calId, e.uid, title).format()) { ok ->
            changes++
            if (!ok) chips.say("eumeter did not take the reminder, so it will not remind you.")
        }
    }

    /** Something of eumeter's was changed or looked at here: the rows are read again. */
    fun looked() { changes++; if (eumeterHere && ready) remind(mayAsk = false) }

    fun open(row: Shown) {
        scope.launch(Dispatchers.IO) {
            if (!runCatching { host.eumeter.open(row) }.getOrDefault(false)) chips.say("eumeter did not open. Nothing was changed.")
        }
    }
}
