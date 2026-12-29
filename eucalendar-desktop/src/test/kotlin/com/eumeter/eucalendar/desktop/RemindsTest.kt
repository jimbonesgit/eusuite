package com.eumeter.eucalendar.desktop

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Density
import com.eumeter.common.FamilyClock
import com.eumeter.eucalendar.core.Agenda
import com.eumeter.eucalendar.core.EvTime
import com.eumeter.eucalendar.core.Event
import com.eumeter.eucalendar.core.Shown
import com.eumeter.eucalendar.shared.DetailScreen
import com.eumeter.eucalendar.shared.EumeterSide
import com.eumeter.eucalendar.shared.LocalCalHost
import com.eumeter.eucalendar.shared.Store
import com.eumeter.look.EuFamily
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.swing.Swing
import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.time.LocalDate
import java.time.LocalTime

/**
 * AN EVENT WITH A REMINDER REMINDS, WITH NO BUTTON: saving it hands eumeter the set, saving it again replaces it,
 * deleting it withdraws it; an event with no reminder hands nothing. A stand-in for eumeter that keeps what it
 * was handed (never the person's own), made-up events, a throw-away folder. EUCAL_SHOTS=folder keeps the picture
 * of the event's page.
 */
class RemindsTest {
    private class Stand : EumeterSide {
        val handed = ArrayList<JSONArray>()
        /** An eumeter that says no: "Not now", or one too old to know a set. */
        @Volatile var refuses = false
        override fun present() = true
        override fun installed() = true
        override fun dayChange(): Int? = null
        override fun list(fromMs: Long, toMs: Long) = FamilyClock.Listing(0L, emptyList())
        override fun reminders(act: FamilyClock.RemindersAct): FamilyClock.RemindersPage? = null
        override fun arm(a: FamilyClock.Arm) = false
        override fun edit(e: FamilyClock.Edit) = false
        override fun open(row: Shown) = false
        override fun remindAll(itemsText: String, done: (Boolean) -> Unit) { synchronized(handed) { handed += JSONArray(itemsText) }; done(!refuses) }
        val count: Int get() = synchronized(handed) { handed.size }
        val last: JSONArray get() = synchronized(handed) { handed.last() }
    }

    private suspend fun until(ms: Long = 5_000, what: () -> Boolean) { val end = System.currentTimeMillis() + ms; while (!what() && System.currentTimeMillis() < end) delay(20) }

    @Test fun `saving hands the reminder over, saving again replaces it, deleting withdraws it`() {
        val home = Files.createTempDirectory("eucal-reminds").toFile()
        val shots = System.getenv("EUCAL_SHOTS")?.let(::File)?.apply { mkdirs() }
        System.setProperty("eucalendar.data", home.absolutePath)
        try {
            runBlocking(Dispatchers.Swing) {
                val stand = Stand()
                val host = DeskHost(DeskBack(), stand)
                val store = Store(host)
                until { store.ready && store.eumeterHere }
                val cal = store.ownCalendars.first().id
                val day = LocalDate.now().plusDays(3)
                val zone = store.zone.id

                // no reminder: nothing is handed
                store.saveEvent(cal, Event("walk@test", "Walk", start = EvTime(day, LocalTime.of(9, 0), zone)))
                delay(1_200)
                assertEquals(0, stand.count)

                // a reminder ten minutes before: one item, at 18:50 on its day, with the event's link
                val dinner = Event("dinner@test", "Dinner with Ada", start = EvTime(day, LocalTime.of(19, 0), zone), reminderMin = 10)
                store.saveEvent(cal, dinner)
                until { stand.count == 1 }
                assertEquals(1, stand.last.length())
                stand.last.getJSONObject(0).let {
                    assertEquals("Dinner with Ada · 19:00", it.getString("text"))
                    assertEquals("18:50", it.getString("anchor")); assertEquals(day.toString(), it.getString("date"))
                    assertTrue(it.getString("link").startsWith("eu://eucalendar/"))
                }
                until { store.settings.handedMark.isNotEmpty() }

                // the event's page: the reminder and who reminds, no button
                val row = Agenda.day(store.rows(day, day), day).first { it.title == "Dinner with Ada" }
                val s = ImageComposeScene(412, 860, Density(1f), coroutineContext = Dispatchers.Swing) {
                    EuFamily(true) { Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                        CompositionLocalProvider(LocalCalHost provides host) { DetailScreen(store, row, day, back = {}, edit = { _, _ -> }) }
                    } }
                }
                try {
                    val end = System.currentTimeMillis() + 900
                    while (System.currentTimeMillis() < end) { s.render(System.nanoTime()).close(); delay(8) }
                    shots?.let { File(it, "reminds-detail.png").writeBytes(s.render(System.nanoTime()).use { i -> i.encodeToData()!!.bytes }) }
                } finally { s.close() }

                // moved to 20:00: the set is handed again with the new time, in place of the old
                store.saveEvent(cal, dinner.copy(start = EvTime(day, LocalTime.of(20, 0), zone)), cal, dinner.key)
                until { stand.count == 2 }
                assertEquals(1, stand.last.length())
                assertEquals("19:50", stand.last.getJSONObject(0).getString("anchor"))

                // saved again with nothing changed: nothing is handed
                store.saveEvent(cal, dinner.copy(start = EvTime(day, LocalTime.of(20, 0), zone)), cal, dinner.key)
                delay(1_200)
                assertEquals(2, stand.count)

                // deleted: an empty set withdraws it
                store.deleteEvent(cal, dinner)
                until { stand.count == 3 }
                assertEquals(0, stand.last.length())
                until { store.settings.handedMark.isEmpty() }
                assertEquals("", store.settings.handedMark)
            }
        } finally { System.clearProperty("eucalendar.data"); home.deleteRecursively() }
    }

    /** A store of its own in a throw-away folder, with one event that reminds already handed over. */
    private fun handedOver(then: suspend (Store, Stand, String, LocalDate) -> Unit) {
        val home = Files.createTempDirectory("eucal-reminds").toFile()
        System.setProperty("eucalendar.data", home.absolutePath)
        try {
            runBlocking(Dispatchers.Swing) {
                val stand = Stand(); val store = Store(DeskHost(DeskBack(), stand))
                until { store.ready && store.eumeterHere }
                val day = LocalDate.now().plusDays(3)
                val cal = store.addOwn("Choir").id
                store.saveEvent(cal, song(day, store.zone.id))
                until { stand.count == 1 && store.settings.handedMark.isNotEmpty() }
                assertEquals(1, stand.last.length())
                then(store, stand, cal, day)
            }
        } finally { System.clearProperty("eucalendar.data"); home.deleteRecursively() }
    }
    private fun song(day: LocalDate, zone: String) = Event("song@test", "Rehearsal", start = EvTime(day, LocalTime.of(18, 0), zone), reminderMin = 0)

    @Test fun `a calendar removed takes its events' reminders with it`() = handedOver { store, stand, cal, _ ->
        store.remove(cal)
        until { stand.count == 2 }
        assertEquals(2, stand.count); assertEquals(0, stand.last.length())
    }

    @Test fun `a calendar that cannot be read withdraws nothing`() = handedOver { store, stand, cal, _ ->
        delay(500)   // its file is written
        store.shelf.file(cal).writeText("not a calendar")
        val again = Store(DeskHost(DeskBack(), stand))   // eucalendar started again
        until { again.ready && again.eumeterHere }
        assertEquals("the reminder is known to be with eumeter", store.settings.handedMark, again.settings.handedMark)
        delay(1_200)
        assertEquals(1, stand.count)
    }

    @Test fun `when eumeter says no it is not taken for handed, and the next save hands it again`() = handedOver { store, stand, cal, day ->
        stand.refuses = true
        val was = store.settings.handedMark
        store.saveEvent(cal, song(day.plusDays(1), store.zone.id))
        until { stand.count == 2 }; delay(300)
        assertEquals(was, store.settings.handedMark)
        stand.refuses = false
        store.saveEvent(cal, Event("walk@test", "Walk", start = EvTime(day, LocalTime.of(9, 0), store.zone.id)))
        until { stand.count == 3 && store.settings.handedMark != was }
        assertEquals(1, stand.last.length()); assertTrue(store.settings.handedMark != was)
    }
}
