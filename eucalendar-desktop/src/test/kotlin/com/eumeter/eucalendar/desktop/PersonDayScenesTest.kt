package com.eumeter.eucalendar.desktop

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Density
import com.eumeter.common.FamilyClock
import com.eumeter.eucalendar.core.Agenda
import com.eumeter.eucalendar.core.EvTime
import com.eumeter.eucalendar.core.Event
import com.eumeter.eucalendar.core.Shelf
import com.eumeter.eucalendar.core.Shown
import com.eumeter.eucalendar.shared.CalendarApp
import com.eumeter.eucalendar.shared.DetailScreen
import com.eumeter.eucalendar.shared.EditorScreen
import com.eumeter.eucalendar.shared.EumeterSide
import com.eumeter.eucalendar.shared.LocalCalHost
import com.eumeter.eucalendar.shared.Store
import com.eumeter.look.EuFamily
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.swing.Swing
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime

/**
 * THE CALENDAR'S DAY IS THE PERSON'S DAY, ON THE SCREENS (Jim, 2026-12-21): the month, the day, an event's
 * page and the editor drawn off screen over a throw-away folder, with a stand-in for eumeter (never the
 * person's own). Made-up events: a 01:00 flight, a party from 22:00 to 03:00, a 03:59 and a 04:00.
 * EUCAL_SHOTS=folder keeps the pictures.
 */
class PersonDayScenesTest {
    private val sat = LocalDate.parse("2026-12-26")
    private val sun = LocalDate.parse("2026-12-27")

    /** eumeter as a stand-in: there or not, its day change, one alarm at 01:30 on Sunday. */
    private class Stand(var here: Boolean, var day: Int?) : EumeterSide {
        val ring: Long = Instant.parse("2026-12-27T00:30:00Z").toEpochMilli()
        override fun present() = here
        override fun installed() = here
        override fun dayChange() = if (here) day else null
        override fun list(fromMs: Long, toMs: Long): FamilyClock.Listing? =
            if (!here) null else FamilyClock.Listing(0L, listOf(FamilyClock.Item("a1", FamilyClock.Kind.ALARM, "Taxi", true, null, rings = listOf(ring).filter { it in fromMs..toMs })))
        override fun reminders(act: FamilyClock.RemindersAct): FamilyClock.RemindersPage? = null
        override fun arm(a: FamilyClock.Arm) = false
        override fun edit(e: FamilyClock.Edit) = false
        override fun open(row: Shown) = false
        override fun takesSets() = true
        override fun hand(itemsText: String, now: String?): com.eumeter.common.FamilyCapture.SetReply? = null
        override fun askAll(itemsText: String, now: String?, done: (Boolean) -> Unit) = done(false)
        override fun remindOne(text: String, atMs: Long, link: String, done: (Boolean) -> Unit) = done(false)
    }

    private suspend fun ImageComposeScene.settle(ms: Long = 600) {
        val end = System.currentTimeMillis() + ms
        while (System.currentTimeMillis() < end) { render(System.nanoTime()).close(); delay(8) }
    }

    private fun scene(w: Int, h: Int, density: Float = 1f, content: @Composable () -> Unit) =
        ImageComposeScene(w, h, Density(density), coroutineContext = Dispatchers.Swing) { EuFamily(true) { Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) { content() } } }

    private fun events(zone: String) = listOf(
        Event("flight@test", "Flight to Lisbon", start = EvTime(sun, LocalTime.of(1, 0), zone), end = EvTime(sun, LocalTime.of(3, 10), zone)),
        Event("party@test", "Party", start = EvTime(sat, LocalTime.of(22, 0), zone), end = EvTime(sun, LocalTime.of(3, 0), zone)),
        Event("last@test", "Last train", start = EvTime(sun, LocalTime.of(3, 59), zone)),
        Event("first@test", "First train", start = EvTime(sun, LocalTime.of(4, 0), zone)),
        Event("dinner@test", "Dinner", start = EvTime(sat, LocalTime.of(19, 0), zone), end = EvTime(sat, LocalTime.of(21, 0), zone)),
        Event("bday@test", "Anna's birthday", start = EvTime(sun)),
    )

    private fun <T> withHome(run: (File, File?) -> T): T {
        val home = Files.createTempDirectory("eucal-day").toFile()
        val shots = System.getenv("EUCAL_SHOTS")?.let(::File)?.apply { mkdirs() }
        System.setProperty("eucalendar.data", home.absolutePath)
        val was = java.util.Locale.getDefault()
        java.util.Locale.setDefault(java.util.Locale.UK)
        try { return run(home, shots) } finally { java.util.Locale.setDefault(was); System.clearProperty("eucalendar.data"); home.deleteRecursively() }
    }

    private suspend fun until(ms: Long = 5_000, what: () -> Boolean) { val end = System.currentTimeMillis() + ms; while (!what() && System.currentTimeMillis() < end) delay(20) }

    @Test fun `with eumeter the day is eumeter's, and a late night stands under its evening on every screen`() = withHome { home, shots ->
        runBlocking(Dispatchers.Swing) {
            val stand = Stand(here = true, day = 4 * 60)
            val host = DeskHost(DeskBack(), stand)
            val store = Store(host)
            until { store.ready && store.settings.eumeterDay != null }
            assertEquals(240, store.dayEnd)
            assertTrue(store.settings.dayFollowsEumeter)
            val cal = store.ownCalendars.first().id
            events(store.zone.id).forEach { store.saveEvent(cal, it) }
            val saturday = Agenda.day(store.rows(sat, sat), sat)
            // the evening in order, eumeter's alarm among it at its real time; the 04:00 is Sunday's
            assertEquals(listOf("Dinner", "Party", "Flight to Lisbon", "Taxi", "Last train"), saturday.map { it.title })
            assertEquals(listOf("19:00 – 21:00", "22:00 – Sun 03:00", "Sun 01:00 – 03:10", "Sun 01:30", "Sun 03:59"), saturday.map { Agenda.span(it, sat, store.zone) })
            assertEquals(listOf("Anna's birthday", "First train"), Agenda.day(store.rows(sun, sun), sun).map { it.title })
            for ((name, w, h) in listOf(Triple("phone", 412, 860), Triple("window", 1100, 720))) {
                val s = scene(w, h) { CompositionLocalProvider(LocalCalHost provides host) { CalendarApp(store) } }
                try {
                    s.settle(1200)
                    store.wantedDay = sat
                    s.settle(1500)
                    shots?.let { File(it, "day-$name-saturday.png").writeBytes(s.render(System.nanoTime()).use { i -> i.encodeToData()!!.bytes }) }
                    store.wantedDay = sun
                    s.settle(1200)
                    shots?.let { File(it, "day-$name-sunday.png").writeBytes(s.render(System.nanoTime()).use { i -> i.encodeToData()!!.bytes }) }
                } finally { s.close() }
            }
            // the flight's own page, and its editor: the real date first, and where it is shown said beside it
            val flight = saturday.first { it.title == "Flight to Lisbon" }
            for ((name, page) in listOf<Pair<String, @Composable () -> Unit>>(
                "detail" to { DetailScreen(store, flight, sat, back = {}, edit = { _, _ -> }) },
                "editor" to { EditorScreen(store, cal, flight.occurrence!!.event, sat, done = {}) },
                "editor-new" to { EditorScreen(store, null, null, sat, done = {}) },
            )) {
                val s = scene(412, 860) { CompositionLocalProvider(LocalCalHost provides host) { page() } }
                try { s.settle(900); shots?.let { File(it, "day-$name.png").writeBytes(s.render(System.nanoTime()).use { i -> i.encodeToData()!!.bytes }) } } finally { s.close() }
            }
            // WHAT IS WRITTEN NEVER MOVED: the file still says Sunday 01:00
            until { File(home, "cal/$cal.ics").let { it.isFile && it.readText().contains("flight@test") } }
            val text = File(home, "cal/$cal.ics").readText()
            assertTrue(text, text.contains(":20261227T010000"))
            assertTrue(text, text.contains(":20261226T220000"))
            // kept, so the days stand the same with no screen open and while eumeter is not running
            until { Shelf(home).load().settings.eumeterDay == 240 }
            assertEquals(240, Shelf(home).load().settings.eumeterDay)
            // eumeter changes its day change: followed when the window comes back
            stand.day = 0
            store.refreshOthers(); until { store.dayEnd == 0 }
            assertEquals(0, store.dayEnd)
            assertEquals(listOf("Dinner", "Party"), Agenda.day(store.rows(sat, sat), sat).map { it.title })
            // eumeter leaves the device: its last word becomes eucalendar's own setting, and nothing moves
            stand.day = 300; store.refreshOthers(); until { store.dayEnd == 300 }
            stand.here = false
            store.refreshOthers(); until { !store.settings.dayFollowsEumeter }
            assertFalse(store.settings.dayFollowsEumeter)
            assertEquals(300, store.settings.dayEnd)
            assertEquals(300, store.dayEnd)
        }
    }

    @Test fun `alone the day ends at midnight until the person says, and nothing asks`() = withHome { home, shots ->
        runBlocking(Dispatchers.Swing) {
            val host = DeskHost(DeskBack(), Stand(here = false, day = null))
            val store = Store(host)
            until { store.ready && store.alone }
            assertEquals(0, store.dayEnd)
            assertNull(store.settings.dayEnd)
            val cal = store.ownCalendars.first().id
            events(store.zone.id).forEach { store.saveEvent(cal, it) }
            // as every calendar had it: the flight is Sunday's, plainly
            assertEquals(listOf("Dinner", "Party"), Agenda.day(store.rows(sat, sat), sat).map { it.title })
            assertEquals("01:00 – 03:10", Agenda.span(store.rows(sun, sun).first { it.title == "Flight to Lisbon" }, sun, store.zone))
            val s = scene(412, 860) { CompositionLocalProvider(LocalCalHost provides host) { CalendarApp(store) } }
            try {
                s.settle(1200); store.wantedDay = sat; s.settle(1500)
                shots?.let { File(it, "day-alone.png").writeBytes(s.render(System.nanoTime()).use { i -> i.encodeToData()!!.bytes }) }
                // the person sets it: their own setting, kept, and the night comes together
                store.set { copy(dayEnd = 4 * 60) }
                s.settle(1200)
                shots?.let { File(it, "day-alone-set.png").writeBytes(s.render(System.nanoTime()).use { i -> i.encodeToData()!!.bytes }) }
            } finally { s.close() }
            assertEquals(240, store.dayEnd)
            assertEquals(listOf("Dinner", "Party", "Flight to Lisbon", "Last train"), Agenda.day(store.rows(sat, sat), sat).map { it.title })
            until { Shelf(home).load().settings.dayEnd == 240 }
            assertEquals(Shelf.Settings(dayEnd = 240), Shelf(home).load().settings.copy(dayShare = Shelf.Settings().dayShare))
        }
    }

    private fun ImageComposeScene.png(to: File) = to.writeBytes(render(System.nanoTime()).use { i -> i.encodeToData()!!.bytes })

    private suspend fun ImageComposeScene.tap(x: Float, y: Float) {
        sendPointerEvent(androidx.compose.ui.input.pointer.PointerEventType.Press, androidx.compose.ui.geometry.Offset(x, y), type = androidx.compose.ui.input.pointer.PointerType.Touch); settle(40)
        sendPointerEvent(androidx.compose.ui.input.pointer.PointerEventType.Release, androidx.compose.ui.geometry.Offset(x, y), type = androidx.compose.ui.input.pointer.PointerType.Touch)
    }

    /**
     * THE WEEK AND THE DAY AS COLUMNS OF HOURS (docs/EUCALENDAR.md §12), from the person's day start to the next:
     * drawn at a phone's size and a window's, a night the clocks move among them, and a press on an empty half hour
     * of Saturday's small hours, which must write Sunday. STORE_SHOTS=folder keeps the store's picture.
     */
    @OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class, androidx.compose.ui.InternalComposeUiApi::class)
    @Test fun `the week and the day are columns from the day's start to the next, and a late slot pressed writes the next date`() = withHome { home, shots ->
        runBlocking(Dispatchers.Swing) {
            val stand = Stand(here = true, day = 4 * 60)
            val host = DeskHost(DeskBack(), stand)
            val store = Store(host)
            until { store.ready && store.settings.eumeterDay != null }
            val cal = store.ownCalendars.first().id
            val zone = store.zone.id
            (events(zone) + listOf(
                Event("yoga@test", "Yoga", start = EvTime(sat, LocalTime.of(19, 30), zone), end = EvTime(sat, LocalTime.of(20, 30), zone)),
                Event("work@test", "Work", start = EvTime(sat.minusDays(3), LocalTime.of(9, 0), zone), end = EvTime(sat.minusDays(3), LocalTime.of(17, 0), zone)),
                Event("lunch@test", "Lunch with Ines", start = EvTime(sat.minusDays(3), LocalTime.of(12, 30), zone), end = EvTime(sat.minusDays(3), LocalTime.of(13, 30), zone)),
                Event("trip@test", "Lisbon", start = EvTime(sun), end = EvTime(sun.plusDays(4))),
                Event("spring@test", "Night train", start = EvTime(LocalDate.parse("2026-03-28"), LocalTime.of(23, 0), zone), end = EvTime(LocalDate.parse("2026-03-29"), LocalTime.of(3, 30), zone)),
            )).forEach { store.saveEvent(cal, it) }
            store.set { copy(view = "week") }
            for ((name, w, h) in listOf(Triple("phone", 412, 860), Triple("window", 1100, 720))) {
                val s = scene(w, h) { CompositionLocalProvider(LocalCalHost provides host) { CalendarApp(store) } }
                try {
                    s.settle(1000); store.wantedDay = sat; s.settle(1500)
                    shots?.let { s.png(File(it, "hours-$name-week.png")) }
                    // down to the small hours, where the night is
                    s.sendPointerEvent(androidx.compose.ui.input.pointer.PointerEventType.Scroll, androidx.compose.ui.geometry.Offset(w / 2f, h / 2f), scrollDelta = androidx.compose.ui.geometry.Offset(0f, 200f)); s.settle(500)
                    shots?.let { s.png(File(it, "hours-$name-week-night.png")) }
                    // the week the clocks go forward (where this computer's zone has such a night)
                    store.wantedDay = LocalDate.parse("2026-03-28"); s.settle(1500)
                    s.sendPointerEvent(androidx.compose.ui.input.pointer.PointerEventType.Scroll, androidx.compose.ui.geometry.Offset(w / 2f, h / 2f), scrollDelta = androidx.compose.ui.geometry.Offset(0f, 200f)); s.settle(500)
                    shots?.let { s.png(File(it, "hours-$name-week-clocks.png")) }
                } finally { s.close() }
            }
            // the store's picture: the week in a window, Saturday's night whole under Saturday
            System.getenv("STORE_SHOTS")?.let(::File)?.apply { mkdirs() }?.let { folder ->
                val s = scene(1680, 1050, 1.5f) { CompositionLocalProvider(LocalCalHost provides host) { CalendarApp(store) } }
                try {
                    s.settle(1000); store.wantedDay = sat; s.settle(1500)
                    s.sendPointerEvent(androidx.compose.ui.input.pointer.PointerEventType.Scroll, androidx.compose.ui.geometry.Offset(800f, 600f), scrollDelta = androidx.compose.ui.geometry.Offset(0f, 200f)); s.settle(500)
                    s.png(File(folder, "eucalendar-week.png"))
                } finally { s.close() }
            }
            // THE DAY, and a press on it
            store.set { copy(view = "day") }
            val s = scene(412, 860) { CompositionLocalProvider(LocalCalHost provides host) { CalendarApp(store) } }
            try {
                s.settle(1000); store.wantedDay = sat; s.settle(1500)
                shots?.let { s.png(File(it, "hours-phone-day.png")) }
                s.sendPointerEvent(androidx.compose.ui.input.pointer.PointerEventType.Scroll, androidx.compose.ui.geometry.Offset(200f, 500f), scrollDelta = androidx.compose.ui.geometry.Offset(0f, 200f)); s.settle(500)
                shots?.let { s.png(File(it, "hours-phone-day-night.png")) }
                // the column ends 8 dp above the foot (04:00 on Sunday): 52 dp above that is 02:49, the 02:30 half hour.
                // At the right edge, clear of the blocks.
                val before = store.eventsOf(cal).size
                s.tap(404f, 800f); s.settle(900)
                shots?.let { s.png(File(it, "hours-phone-day-pressed.png")) }
                // Save, as the person would
                s.tap(360f, 24f); s.settle(900)
                val made = store.eventsOf(cal)
                assertEquals(before + 1, made.size)
                val e = made.last()
                // WRITTEN SUNDAY 02:30, shown in Saturday's column
                assertEquals(sun, e.start.date)
                assertEquals(LocalTime.of(2, 30), e.start.time)
                assertEquals(sat, store.rows(sat, sat).first { it.occurrence?.event?.uid == e.uid }.firstDay)
                s.settle(600)
                shots?.let { s.png(File(it, "hours-phone-day-saved.png")) }
            } finally { s.close() }
            // the night the clocks go back, as a day: 25 hours
            val t = scene(412, 860) { CompositionLocalProvider(LocalCalHost provides host) { CalendarApp(store) } }
            try {
                t.settle(1000); store.wantedDay = LocalDate.parse("2026-10-24"); t.settle(1500)
                t.sendPointerEvent(androidx.compose.ui.input.pointer.PointerEventType.Scroll, androidx.compose.ui.geometry.Offset(200f, 500f), scrollDelta = androidx.compose.ui.geometry.Offset(0f, 200f)); t.settle(500)
                shots?.let { t.png(File(it, "hours-phone-day-clocks-back.png")) }
            } finally { t.close() }
            until { Shelf(home).load().settings.view == "day" }
            assertEquals("day", Shelf(home).load().settings.view)
        }
    }
}
