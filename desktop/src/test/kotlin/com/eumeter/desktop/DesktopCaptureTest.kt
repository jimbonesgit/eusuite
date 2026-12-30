package com.eumeter.desktop

import com.eumeter.common.FamilyCapture
import com.eumeter.desk.FamilySocket
import com.eumeter.desktop.model.T
import com.eumeter.desktop.store.DesktopCapture
import com.eumeter.desktop.store.DesktopStore
import com.eumeter.desktop.store.Ops
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * THE CAPTURE DOOR ON THE DESKTOP (DESKTOP_PARITY #3): the first `entry` waits
 * for the person; "without asking" then adds straight into the metric it
 * names; "not now" writes nothing.
 */
class DesktopCaptureTest {
    private lateinit var folder: File

    @Before fun setUp() { folder = Files.createTempDirectory("eumeter-capture").toFile(); DesktopCapture.allowed.value.keys.forEach { DesktopCapture.revoke(it) } }
    @After fun tearDown() { folder.deleteRecursively(); DesktopCapture.allowed.value.keys.forEach { DesktopCapture.revoke(it) } }

    private fun answer(store: DesktopStore, req: JSONObject) =
        DesktopCapture.answer(store, "eutime", req, { FamilySocket.ok() }, { FamilySocket.err(it) })

    @Test fun `asked once, then without asking`() {
        val s = DesktopStore(folder, "desk").also { it.load() }
        val runs = Ops.createMetric(s, "Runs", "DURATION")
        val req = FamilyCapture.Entry(secs = 90, at = 1_000_000L, name = "Stopwatch").toJson("eutime")

        // the person says not now: nothing written
        val declined = Thread { while (DesktopCapture.asks.value.isEmpty()) Thread.sleep(5); DesktopCapture.done(DesktopCapture.asks.value.first(), FamilySocket.err("declined")) }
        declined.start()
        assertFalse(answer(s, req).optBoolean("ok"))
        declined.join()
        assertTrue(s.entriesOf(runs.getString("uid")).isEmpty())

        // the person picks Runs and allows it from now on (what the dialog does)
        val picked = Thread {
            while (DesktopCapture.asks.value.isEmpty()) Thread.sleep(5)
            val a = DesktopCapture.asks.value.first()
            val (uid, name) = DesktopCapture.addEntry(s, a.entry!!, runs.getString("uid"))!!
            DesktopCapture.allowEntries(a.app)
            DesktopCapture.done(a, FamilySocket.ok().put(FamilyCapture.KEY_METRIC, uid).put(FamilyCapture.KEY_METRIC_NAME, name))
        }
        picked.start()
        val r = answer(s, req)
        picked.join()
        assertEquals(runs.getString("uid"), r.getString(FamilyCapture.KEY_METRIC))
        assertEquals(90L, s.entriesOf(runs.getString("uid")).single().optLong("valueInt"))

        // the next names the metric: added at once, no ask
        val again = answer(s, FamilyCapture.Entry(secs = 30, at = 2_000_000L, metricUid = runs.getString("uid")).toJson("eutime"))
        assertTrue(again.optBoolean("ok"))
        assertEquals(2, s.entriesOf(runs.getString("uid")).size)
        assertTrue(DesktopCapture.asks.value.isEmpty())
        assertEquals(0, s.rows(T.METRICS).count { it.optString("inputType") == "DURATION" && it.optString("uid") != runs.getString("uid") })
    }

    @Test fun `a reminder lands in the tile allowed`() {
        val s = DesktopStore(folder, "desk").also { it.load() }
        val tile = Ops.createMetric(s, "Reminders", "REMINDER")
        DesktopCapture.allowReminders("eumessages", tile.getString("uid"))
        val r = DesktopCapture.answer(s, "eumessages", FamilyCapture.Reminder("Answer Ada", null, "").toJson("eumessages"), { FamilySocket.ok() }, { FamilySocket.err(it) })
        assertTrue(r.optBoolean("ok"))
        val cfg = JSONObject(s.row(T.METRICS, tile.getString("uid"))!!.getString("config"))
        assertEquals("Answer Ada", cfg.getJSONArray("reminders").getJSONObject(0).getString("text"))
    }

    /**
     * AN APP'S WHOLE SET (eucalendar's events): the set handed again takes the place of the one before, an empty
     * set withdraws it, and what the person or another app put in the tile is never touched.
     */
    @Test fun `an app's set of reminders is replaced and withdrawn, and nobody else's is touched`() {
        val s = DesktopStore(folder, "desk").also { it.load() }
        val tile = Ops.createMetric(s, "Reminders", "REMINDER")
        val uid = tile.getString("uid")
        DesktopCapture.allowReminders("eucalendar", uid)
        DesktopCapture.allowReminders("eumessages", uid)
        fun texts(): List<String> = JSONObject(s.row(T.METRICS, uid)!!.getString("config")).optJSONArray("reminders")
            ?.let { a -> (0 until a.length()).map { a.getJSONObject(it).getString("text") } }.orEmpty()
        fun hand(vararg items: JSONObject) = DesktopCapture.answer(s, "eucalendar", FamilyCapture.ReminderSet(items.toList()).toJson("eucalendar"), { FamilySocket.ok() }, { FamilySocket.err(it) })
        val tz = java.util.TimeZone.getTimeZone("Europe/Paris")
        val at = java.time.ZonedDateTime.of(2027, 3, 4, 18, 50, 0, 0, tz.toZoneId()).toInstant().toEpochMilli()
        fun dinner(words: String, ms: Long) = FamilyCapture.setItem(words, "eu://eucalendar/event/cal/dinner", listOf(FamilyCapture.onceAt(ms, tz)))!!

        assertTrue(DesktopCapture.answer(s, "eumessages", FamilyCapture.Reminder("Answer Ada", null, "").toJson("eumessages"), { FamilySocket.ok() }, { FamilySocket.err(it) }).optBoolean("ok"))
        assertTrue(hand(dinner("Dinner · 19:00", at)).optBoolean("ok"))
        assertEquals(listOf("Answer Ada", "Dinner · 19:00"), texts())

        // the event moved an hour: one reminder still, the new one
        assertTrue(hand(dinner("Dinner · 20:00", at + 3_600_000L)).optBoolean("ok"))
        assertEquals(listOf("Answer Ada", "Dinner · 20:00"), texts())

        // the same set again changes nothing
        assertTrue(hand(dinner("Dinner · 20:00", at + 3_600_000L)).optBoolean("ok"))
        assertEquals(listOf("Answer Ada", "Dinner · 20:00"), texts())

        // an item with someone else's link is not eucalendar's to hand
        assertTrue(hand(dinner("Dinner · 20:00", at + 3_600_000L), FamilyCapture.setItem("Not mine", "eu://eumessages/x", listOf(FamilyCapture.onceAt(at, tz)))!!).optBoolean("ok"))
        assertEquals(listOf("Answer Ada", "Dinner · 20:00"), texts())

        // eumeter's own list of reminders written back whole (its form's words, not the app's) is still the app's to follow
        s.row(T.METRICS, uid)!!.getString("config").let { c -> s.editRow(T.METRICS, uid) { put("config", com.eumeter.ui.time.configWithReminders(c, com.eumeter.ui.util.parseReminderEditItems(c))) } }

        // the event deleted: its reminder goes, the other stays
        assertTrue(hand().optBoolean("ok"))
        assertEquals(listOf("Answer Ada"), texts())
    }

    /** A tile with [first] in it, put there by nobody's set; then each of [sets] handed by eucalendar. The words left. */
    private fun after(first: List<JSONObject>, vararg sets: List<JSONObject>, between: (String) -> String = { it }): List<String> {
        val s = DesktopStore(folder, "desk").also { it.load() }
        val uid = Ops.createMetric(s, "Reminders", "REMINDER").getString("uid")
        DesktopCapture.allowReminders("eucalendar", uid)
        s.editRow(T.METRICS, uid) { put("config", FamilyCapture.ReminderSet.added("{}", first)) }
        for (set in sets) {
            assertTrue(DesktopCapture.answer(s, "eucalendar", FamilyCapture.ReminderSet(set).toJson("eucalendar"), { FamilySocket.ok() }, { FamilySocket.err(it) }).optBoolean("ok"))
            s.editRow(T.METRICS, uid) { put("config", between(getString("config"))) }
        }
        return JSONObject(s.row(T.METRICS, uid)!!.getString("config")).getJSONArray("reminders").let { a -> (0 until a.length()).map { a.getJSONObject(it).getString("text") } }
    }
    private fun event(uid: String, words: String) = FamilyCapture.setItem(words, "eu://eucalendar/event/own/$uid", listOf(FamilyCapture.onceAt(1_900_000_000_000L)))!!

    @Test fun `what eucalendar handed on the person's other device is not this computer's to take back`() =
        assertEquals(listOf("Rehearsal"), after(listOf(event("p", "Rehearsal")), listOf(event("d", "Dinner")), emptyList()))

    @Test fun `a reminder the person changed in eumeter is theirs, and stays when its event is deleted`() =
        assertEquals(listOf("Dinner, bring wine"), after(emptyList(), listOf(event("d", "Dinner")), emptyList()) { it.replace("\"Dinner\"", "\"Dinner, bring wine\"") })

    /** Asked the first time; a set handed while the question about an earlier one stands takes its place, and only the last is written. */
    @Test fun `a later set takes the place of a question still open`() {
        val s = DesktopStore(folder, "desk").also { it.load() }
        val uid = Ops.createMetric(s, "Reminders", "REMINDER").getString("uid")
        val tz = java.util.TimeZone.getTimeZone("Europe/Paris")
        fun one(words: String, ms: Long) = FamilyCapture.setItem(words, "eu://eucalendar/event/cal/dinner", listOf(FamilyCapture.onceAt(ms, tz)))!!
        fun hand(item: JSONObject) = java.util.concurrent.CompletableFuture.supplyAsync {
            DesktopCapture.answer(s, "eucalendar", FamilyCapture.ReminderSet(listOf(item)).toJson("eucalendar"), { FamilySocket.ok() }, { FamilySocket.err(it) })
        }
        fun asked(words: String): DesktopCapture.Ask {
            val end = System.currentTimeMillis() + 5_000
            while (System.currentTimeMillis() < end) { DesktopCapture.asks.value.singleOrNull()?.takeIf { it.add.single().getString("text") == words }?.let { return it }; Thread.sleep(10) }
            throw AssertionError("not asked about $words: ${DesktopCapture.asks.value.map { it.add }}")
        }
        val first = hand(one("Dinner · 19:00", 1_900_000_000_000L)); asked("Dinner · 19:00")
        val second = hand(one("Dinner · 20:00", 1_900_003_600_000L)); val ask = asked("Dinner · 20:00")
        assertEquals(false, first.get(5, java.util.concurrent.TimeUnit.SECONDS).optBoolean("ok"))
        assertEquals(emptyList<JSONObject>(), DesktopCapture.takeSet(s, "eucalendar", ask.set!!) { DesktopCapture.addReminders(s, it, uid) != null }!!.add)
        DesktopCapture.done(ask, FamilySocket.ok())
        assertTrue(second.get(5, java.util.concurrent.TimeUnit.SECONDS).optBoolean("ok"))
        val all = JSONObject(s.row(T.METRICS, uid)!!.getString("config")).getJSONArray("reminders")
        assertEquals(1, all.length()); assertEquals("Dinner · 20:00", all.getJSONObject(0).getString("text"))
    }

    /** [FamilyCapture.OP_SET]: handed at every start with no question on the screen; "Not now" holds until something changes. */
    @Test fun `the quiet hand-over asks nothing, says what is reminded of, and Not now is remembered`() {
        val s = DesktopStore(folder, "desk").also { it.load() }
        val uid = Ops.createMetric(s, "Reminders", "REMINDER").getString("uid")
        fun quiet(vararg i: JSONObject, now: String? = null) = DesktopCapture.quiet(s, "eucalendar", FamilyCapture.setArg(FamilyCapture.ReminderSet(i.toList()).itemsText(), now))!!
        val d = event("d", "Dinner")
        assertTrue(quiet(d).let { it.ask && it.reminded.isEmpty() }); assertTrue(DesktopCapture.asks.value.isEmpty())
        val asking = java.util.concurrent.CompletableFuture.supplyAsync { DesktopCapture.answer(s, "eucalendar", FamilyCapture.ReminderSet(listOf(d)).toJson("eucalendar"), { FamilySocket.ok() }, { FamilySocket.err(it) }) }
        while (DesktopCapture.asks.value.isEmpty()) Thread.sleep(5)
        DesktopCapture.notNow(s, DesktopCapture.asks.value.single(), FamilySocket.err("declined"))
        assertFalse(asking.get(5, java.util.concurrent.TimeUnit.SECONDS).optBoolean("ok"))
        repeat(2) { assertFalse(quiet(d).ask) }
        assertTrue("asked for by its button", quiet(d, now = d.getString("link")).ask)
        assertTrue("another one set", quiet(d, event("e", "Rehearsal")).ask)
        DesktopCapture.allowReminders("eucalendar", uid)
        assertEquals(setOf("eucalendar/event/own/d"), quiet(d).reminded)
        assertEquals(emptySet<String>(), quiet().reminded)
        assertEquals(null, DesktopCapture.quiet(s, "eucalendar", "nonsense"))
    }

    /**
     * ROOMS (the phone's LogMetricEntryUseCase): while the room in view runs
     * the person's session, its metrics are offered and an entry into one
     * goes into the ROOM'S record, stamped with the session; the main record
     * never sees it. A general metric stays general recording. With the
     * session over, the room's metric takes nothing.
     */
    @Test fun `in a room's session an entry goes into the room's record`() {
        val main = DesktopStore(File(folder, "main").apply { mkdirs() }, "desk").also { it.load() }
        val general = Ops.createMetric(main, "Runs", "DURATION")
        val roomDir = File(folder, "room").apply { mkdirs() }
        File(roomDir, "data.json").writeText(JSONObject().put("version", 2).put("kind", "eumeter-room-data")
            .put("rooms", org.json.JSONArray().put(JSONObject().put("id", 1L).put("uid", "room-1").put("name", "Study")
                .put("updatedAt", 5L).put("writerId", "desk").put("createdAt", 1L))).toString())
        val room = DesktopStore(roomDir, "desk", deviceName = "desk", roomMode = true).also { it.load(); it.roomUid = "room-1" }
        val reading = Ops.createMetric(room, "Reading", "DURATION")

        // no session yet: the room's metrics are not offered, and naming one writes nothing
        assertTrue(DesktopCapture.roomDurationMetrics(room).isEmpty())
        assertEquals(null, DesktopCapture.addEntry(main, FamilyCapture.Entry(secs = 60, at = 1_000L), reading.getString("uid"), room))

        val session = Ops.startSession(room, "room-1")
        assertEquals(listOf(reading.getString("uid")), DesktopCapture.roomDurationMetrics(room).map { it.getString("uid") })
        // into the room's metric: the room's record, with the session
        DesktopCapture.addEntry(main, FamilyCapture.Entry(secs = 60, at = 2_000L), reading.getString("uid"), room)
        val e = room.entriesOf(reading.getString("uid")).single()
        assertEquals(session.getString("uid"), e.getString("sessionUid"))
        assertTrue(main.rows(T.ENTRIES).none { it.optString("metricUid") == reading.getString("uid") })
        // into a general metric during the session: general recording, in the main record
        DesktopCapture.addEntry(main, FamilyCapture.Entry(secs = 30, at = 3_000L), general.getString("uid"), room)
        assertEquals(1, main.entriesOf(general.getString("uid")).size)
        assertTrue(room.rows(T.ENTRIES).none { it.optString("metricUid") == general.getString("uid") })
        // without asking, by the door, during the session
        DesktopCapture.allowEntries("eutime")
        val r = DesktopCapture.answer(main, "eutime", FamilyCapture.Entry(secs = 45, at = 4_000L, metricUid = reading.getString("uid")).toJson("eutime"),
            { FamilySocket.ok() }, { FamilySocket.err(it) }, room)
        assertTrue(r.optBoolean("ok"))
        assertEquals(2, room.entriesOf(reading.getString("uid")).size)
        assertTrue(main.rows(T.ENTRIES).none { it.optString("metricUid") == reading.getString("uid") })

        // the session ends: the room's metric is gone from the offer
        Ops.endSession(room, Ops.activeSession(room)!!)
        assertTrue(DesktopCapture.roomDurationMetrics(room).isEmpty())
    }
}
