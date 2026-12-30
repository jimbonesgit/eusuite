package com.eumeter.eucalendar.desktop

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.Density
import com.eumeter.common.FamilyCapture
import com.eumeter.common.FamilyClock
import com.eumeter.eucalendar.core.Agenda
import com.eumeter.eucalendar.core.EvTime
import com.eumeter.eucalendar.core.Event
import com.eumeter.eucalendar.core.Shown
import com.eumeter.eucalendar.shared.DetailScreen
import com.eumeter.eucalendar.shared.EumeterSide
import com.eumeter.eucalendar.shared.HAND_OVER
import com.eumeter.eucalendar.shared.LocalCalHost
import com.eumeter.eucalendar.shared.Store
import com.eumeter.look.EuFamily
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.swing.Swing
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.time.LocalDate
import java.time.LocalTime

/**
 * AN EVENT WITH A REMINDER REMINDS, WITH NO BUTTON: saving it hands eumeter the set, saving it again replaces it,
 * deleting it withdraws it; the event's page says "eumeter reminds you." only while that is so, and has the button
 * when it is not. A stand-in for eumeter that keeps what it
 * was handed (never the person's own), made-up events, a throw-away folder. EUCAL_SHOTS=folder keeps the picture
 * of the event's page.
 */
class RemindsTest {
    private class Stand : EumeterSide {
        /** One tile, kept in step by the very rule eumeter uses. */
        @Volatile var config = "{\"reminders\":[]}"
        @Volatile var kept: String? = null
        @Volatile var allowed = false
        /** The person says "Not now". */
        @Volatile var refuses = false
        /** An eumeter from before sets. */
        @Volatile var old = false
        @Volatile var count = 0
        @Volatile var asked = 0
        val single = ArrayList<Triple<String, Long, String>>()
        val items: List<JSONObject> get() = JSONObject(config).getJSONArray("reminders").let { a -> (0 until a.length()).map { a.getJSONObject(it) } }
        override fun present() = true
        override fun installed() = true
        override fun dayChange(): Int? = null
        override fun list(fromMs: Long, toMs: Long) = FamilyClock.Listing(0L, emptyList())
        override fun reminders(act: FamilyClock.RemindersAct): FamilyClock.RemindersPage? = null
        override fun arm(a: FamilyClock.Arm) = false
        override fun edit(e: FamilyClock.Edit) = false
        override fun open(row: Shown) = false
        override fun takesSets() = !old
        private fun change(text: String, now: String?) = FamilyCapture.ReminderSet.change("eucalendar", FamilyCapture.ReminderSet.parse("eucalendar", text)!!, mapOf("t" to config), kept, byHand = now).also { c -> c.configs["t"]?.let { config = it } }
        private fun write(c: FamilyCapture.ReminderSet.Companion.Change) { config = FamilyCapture.ReminderSet.added(config, c.add); kept = c.all }
        @Synchronized override fun hand(itemsText: String, now: String?): FamilyCapture.SetReply? {
            check(!old) { "an older eumeter was handed a set" }
            val c = change(itemsText, now)
            if (allowed || c.add.isEmpty()) write(c) else kept = c.handed
            count++
            return FamilyCapture.SetReply(FamilyCapture.ReminderSet.reminded("eucalendar", listOf(config)), c.ask && !allowed)
        }
        @Synchronized override fun askAll(itemsText: String, now: String?, done: (Boolean) -> Unit) {
            asked++; val c = change(itemsText, now)
            if (refuses) kept = c.refused else { allowed = true; write(c) }
            done(!refuses)
        }
        override fun remindOne(text: String, atMs: Long, link: String, done: (Boolean) -> Unit) { single += Triple(text, atMs, link); done(true) }
    }

    private suspend fun until(ms: Long = 5_000, what: () -> Boolean) { val end = System.currentTimeMillis() + ms; while (!what() && System.currentTimeMillis() < end) delay(20) }

    /** A store of its own in a throw-away folder with one calendar of its own. */
    private fun with(stand: Stand = Stand(), then: suspend (Store, DeskHost, Stand, String, LocalDate) -> Unit) {
        val home = Files.createTempDirectory("eucal-reminds").toFile()
        System.setProperty("eucalendar.data", home.absolutePath)
        try {
            runBlocking(Dispatchers.Swing) {
                val host = DeskHost(DeskBack(), stand); val store = Store(host)
                until { store.ready && store.eumeterHere }
                then(store, host, stand, store.addOwn("Choir").id, LocalDate.now().plusDays(3))
            }
        } finally { System.clearProperty("eucalendar.data"); home.deleteRecursively() }
    }
    private fun ev(uid: String, title: String, day: LocalDate, hour: Int, min: Int?, zone: String) = Event(uid, title, start = EvTime(day, LocalTime.of(hour, 0), zone), reminderMin = min)
    private suspend fun page(store: Store, host: DeskHost, day: LocalDate, title: String, name: String): ImageComposeScene {
        val row = Agenda.day(store.rows(day, day), day).first { it.title == title }
        val s = ImageComposeScene(412, 860, Density(1f), coroutineContext = Dispatchers.Swing) {
            EuFamily(true) { Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                CompositionLocalProvider(LocalCalHost provides host) { DetailScreen(store, row, day, back = {}, edit = { _, _ -> }) }
            } }
        }
        val end = System.currentTimeMillis() + 900
        while (System.currentTimeMillis() < end) { s.render(System.nanoTime()).close(); Thread.sleep(8) }
        System.getenv("EUCAL_SHOTS")?.let(::File)?.apply { mkdirs() }?.let { File(it, "$name.png").writeBytes(s.render(System.nanoTime()).use { i -> i.encodeToData()!!.bytes }) }
        return s
    }
    private fun ImageComposeScene.said(): List<String> { val out = ArrayList<String>(); fun walk(n: androidx.compose.ui.semantics.SemanticsNode) { n.config.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.Text)?.forEach { out += it.text }; n.children.forEach(::walk) }
        fun Any.field(name: String): Any? = generateSequence(javaClass as Class<*>?) { it.superclass }.firstNotNullOf { c -> runCatching { c.getDeclaredField(name) }.getOrNull() }.apply { isAccessible = true }.get(this)
        walk((field("scene")!!.field("mainOwner")!!.field("semanticsOwner") as androidx.compose.ui.semantics.SemanticsOwner).unmergedRootSemanticsNode); return out }

    @Test fun `saving hands the reminder over, saving again replaces it, deleting withdraws it`() = with { store, host, stand, cal, day ->
        val zone = store.zone.id
        store.saveEvent(cal, ev("walk@test", "Walk", day, 9, null, zone)); until { stand.count > 0 }; delay(600)
        assertEquals("no reminder: nothing in eumeter, nothing asked", 0 to 0, stand.items.size to stand.asked)

        val dinner = ev("dinner@test", "Dinner with Ada", day, 19, 10, zone)
        store.saveEvent(cal, dinner); until { stand.items.size == 1 && store.reminds(cal, dinner) == true }
        stand.items.single().let {
            assertEquals("Dinner with Ada · 19:00", it.getString("text"))
            assertEquals("18:50", it.getString("anchor")); assertEquals(day.toString(), it.getString("date"))
            assertTrue(it.getString("link").startsWith("eu://eucalendar/"))
        }
        page(store, host, day, "Dinner with Ada", "reminds-detail").let { s -> assertTrue("${s.said()}", "eumeter reminds you." in s.said() && HAND_OVER !in s.said()); s.close() }

        store.saveEvent(cal, dinner.copy(start = EvTime(day, LocalTime.of(20, 0), zone)), cal, dinner.key)
        until { stand.items.singleOrNull()?.getString("anchor") == "19:50" }
        assertEquals("19:50", stand.items.single().getString("anchor")); assertEquals("asked once for all", 1, stand.asked)

        store.deleteEvent(cal, dinner); until { stand.items.isEmpty() }
        assertEquals(0, stand.items.size)
    }

    @Test fun `a calendar removed takes its events' reminders with it, one that cannot be read withdraws nothing`() = with { store, _, stand, cal, day ->
        store.saveEvent(cal, ev("song@test", "Rehearsal", day, 18, 0, store.zone.id)); until { stand.items.size == 1 }; delay(500)
        val text = store.shelf.file(cal).readText(); store.shelf.file(cal).writeText("not a calendar")
        val n = stand.count; val again = Store(DeskHost(DeskBack(), stand)); until { again.ready && again.eumeterHere }; delay(1_200)
        assertEquals(n, stand.count); assertEquals(1, stand.items.size)
        store.shelf.file(cal).writeText(text)
        store.remove(cal); until { stand.items.isEmpty() }; assertEquals(0, stand.items.size)
    }

    @Test fun `eumeter put back empty has the reminders again at eucalendar's next start`() = with { store, _, stand, cal, day ->
        store.saveEvent(cal, ev("song@test", "Rehearsal", day, 18, 0, store.zone.id)); until { stand.items.size == 1 }; delay(500)
        stand.config = "{\"reminders\":[]}"; stand.kept = null; stand.allowed = false
        val again = Store(DeskHost(DeskBack(), stand)); until { again.ready && stand.items.size == 1 }
        assertEquals(1, stand.items.size)
    }

    @Test fun `after Not now the page says so and has the button, and nothing is asked until a reminder is set or changed`() = with { store, host, stand, cal, day ->
        stand.refuses = true; val e = ev("song@test", "Rehearsal", day, 18, 0, store.zone.id)
        store.saveEvent(cal, e); until { stand.asked == 1 && store.reminds(cal, e) == false }; delay(500)
        page(store, host, day, "Rehearsal", "reminds-not").let { s -> assertTrue("${s.said()}", "eumeter reminds you." !in s.said() && HAND_OVER in s.said()); s.close() }
        repeat(2) { val n = stand.count; val again = Store(DeskHost(DeskBack(), stand)); until { again.ready && stand.count > n }; delay(300) }
        assertEquals("started again: not asked", 1, stand.asked)
        store.saveEvent(cal, ev("walk@test", "Walk", day, 9, null, store.zone.id)); delay(1_200)
        assertEquals("an event with no reminder: not asked", 1, stand.asked)
        store.saveEvent(cal, e.copy(reminderMin = 30), cal, e.key); until { stand.asked == 2 }
        assertEquals("its reminder changed: asked", 2, stand.asked)
        stand.refuses = false; store.remindInEumeter(cal, e.copy(reminderMin = 30)); until { store.reminds(cal, e) == true }
        assertEquals(3, stand.asked); assertEquals("17:30", stand.items.single().getString("anchor"))
    }

    @Test fun `an eumeter from before sets has the button that hands it one reminder, and is never said to remind by itself`() = with(Stand().apply { old = true }) { store, host, stand, cal, day ->
        val e = ev("song@test", "Rehearsal", day, 18, 15, store.zone.id)
        store.saveEvent(cal, e); until { store.reminds(cal, e) == false }
        page(store, host, day, "Rehearsal", "reminds-old").let { s -> assertTrue("${s.said()}", "eumeter reminds you." !in s.said() && HAND_OVER in s.said()); s.close() }
        store.remindInEumeter(cal, e)
        val (text, at, link) = stand.single.single()
        assertEquals("Rehearsal · 18:00", text); assertEquals(day.atTime(17, 45).atZone(store.zone).toInstant().toEpochMilli(), at); assertTrue(link.startsWith("eu://eucalendar/"))
        assertEquals(0, stand.asked)
    }
}
