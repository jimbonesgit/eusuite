package com.eumeter.desktop

import com.eumeter.desktop.model.T
import com.eumeter.desktop.model.isLive
import com.eumeter.desktop.store.DesktopStore
import com.eumeter.desktop.store.FamilyRecordDesk
import com.eumeter.desktop.ui.FamilyAsking
import com.eumeter.ui.files.core.RecordAccess
import com.eumeter.ui.files.core.RecordAsk
import com.eumeter.ui.files.core.RecordAsk.Item
import com.eumeter.ui.files.core.RecordAsk.Kind
import com.eumeter.ui.files.core.RecordMap
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * EUFILES ASKS, EUMETER ASKS THE PERSON, AND BOTH SAY THE SAME (Jim, 2026-12-17: "it actually did bring up the
 * 'delete?' prompt in eumeter correctly at the same time as telling me 'eumeter doesn't have that any more'"). A made-up
 * record in a temporary folder, the real socket answer, the real plan, and eufiles' own reading of the folder after.
 */
class FamilyAskingTest {
    private lateinit var folder: File
    private lateinit var main: DesktopStore
    private val rooms = HashMap<String, DesktopStore>()
    private var prompt: FamilyRecordDesk.Plan? = null

    private fun row(uid: String, name: String, more: JSONObject.() -> Unit = {}) = JSONObject()
        .put("uid", uid).put("id", uid.hashCode().toLong() and 0xffff).put("name", name).put("updatedAt", 10L).put("writerId", "phone").put("timestamp", 1000L).apply(more)
    private fun arr(vararg o: JSONObject) = JSONArray().apply { o.forEach { put(it) } }

    @Before fun setUp() {
        folder = Files.createTempDirectory("eumeter-family-asking").toFile()
        fun room(dir: String, uid: String, vararg metrics: JSONObject) = File(folder, "rooms/$dir").apply { mkdirs() }.let {
            File(it, "data.json").writeText(JSONObject().put("version", 2).put("kind", "eumeter-room-data").put("rooms", arr(row(uid, dir)))
                .put("metrics", arr(*metrics)).put("drawers", JSONArray()).toString()) }
        room("Band", "r-band", row("m-song", "Songs") { put("inputType", "NOTE") })
        room("Joined", "r-joined")
        File(folder, "data.json").writeText(JSONObject().put("version", 1)
            .put("metrics", arr(row("m-diary", "Diary") { put("inputType", "NOTE") }, row("m-weight", "Weight") { put("inputType", "NUMERIC") },
                row("m-todo", "Shopping") { put("inputType", "TODO") }, row("m-plan", "Plan") { put("inputType", "NOTE"); put("config", """{"drawerUid":"c-work"}""") }))
            .put("drawers", arr(row("c-work", "Work"))).put("rooms", arr(row("r-band", "Band"))).toString())
        main = DesktopStore(folder, "desk-writer", "desk", 1L).also { it.load() }
        FamilyDoor.onRecordAsk = { r ->
            FamilyAsking.answer(busy = { prompt != null }, find = {
                FamilyRecordDesk.plan(main, r,
                    recordOf = { uid -> if (uid.isNullOrBlank()) main else roomStore(uid) ?: main },
                    shared = { _, _ -> false }, doorStoreOf = { main })
            }, show = { prompt = it }, on = kotlin.coroutines.EmptyCoroutineContext)
        }
    }

    @After fun tearDown() { FamilyDoor.onRecordAsk = null; folder.deleteRecursively() }

    private fun roomStore(uid: String): DesktopStore? = com.eumeter.desktop.store.RoomOps.folderFor(main, uid)?.let { dir ->
        rooms.getOrPut(uid) { DesktopStore(dir, "desk-writer", "desk", 1L, roomMode = true).also { it.load(); it.roomUid = uid } } }

    /** eufiles' ask, through eumeter's door. */
    private fun ask(op: String, vararg items: Item): JSONObject =
        FamilyDoor.answer(JSONObject().put("op", op).put("from", "eufiles").apply { RecordAsk.args(RecordAsk.Request(op, items.toList())).forEach { (k, v) -> put(k, v) } })

    /** What eufiles lists, read from the folder as it does. */
    private fun listed(): RecordMap.Model = RecordMap.load(object : RecordAccess {
        override fun open(rel: String) = File(folder, rel).takeIf { it.isFile }?.inputStream()
        override fun list(rel: String) = File(folder, rel).listFiles()?.map { RecordAccess.Child(it.name, it.isDirectory, it.length(), it.lastModified()) }
    })
    private fun shows(i: Item) = listed().let { m -> when (i.kind) { Kind.THING -> m.thingBy[i.uid]?.archived == false; Kind.CABINET -> i.uid in m.cabinetBy; Kind.ROOM -> m.roomBy[i.uid]?.deleted == false } }

    private val kinds = listOf(Item(Kind.THING, "m-diary", null, "Diary"), Item(Kind.THING, "m-weight", null, "Weight"), Item(Kind.THING, "m-todo", null, "Shopping"),
        Item(Kind.THING, "m-song", "r-band", "Songs"), Item(Kind.CABINET, "c-work", null, "Work"), Item(Kind.ROOM, "r-band", null, "Band"))

    @Test fun `while eumeter asks the person, eufiles is told that it asks, for every kind`() {
        for (i in kinds) {
            prompt = null
            val a = ask(RecordAsk.DELETE, i)
            assertNotNull("${i.name}: eumeter put its prompt up", prompt)
            assertTrue("${i.name}: eufiles was told ${a.optString("error")} while eumeter was asking", a.optBoolean("ok"))
        }
    }

    @Test fun `no leaves the row, yes takes it, with nothing pressed in eufiles`() {
        for (i in kinds) {
            prompt = null
            assertTrue(shows(i)); ask(RecordAsk.DELETE, i)
            assertTrue("${i.name}: still there while eumeter asks, and after a no", shows(i))
            prompt!!.run()
            assertFalse("${i.name}: gone from eufiles' listing after the yes", shows(i))
        }
    }

    @Test fun `not found only when it truly is, and busy while one prompt is up`() {
        val a = ask(RecordAsk.DELETE, Item(Kind.THING, "m-never", null, "Never"))
        assertEquals("not-found", a.optString("error")); assertNull(prompt)
        ask(RecordAsk.DELETE, kinds[0]); val first = prompt
        assertEquals("busy", ask(RecordAsk.DELETE, kinds[1]).optString("error"))
        assertTrue("the prompt that is up stays", prompt === first)
    }

    /** eumeter's window was slow: the prompt may come up as the time runs out, and then eumeter IS asking. */
    @Test fun `a prompt that came up late is still said to be up`() {
        var up = false
        assertNull(FamilyAsking.answer({ false }, { Thread.sleep(80); "x" }, { up = true }, kotlinx.coroutines.Dispatchers.IO, capMs = 20))
        assertTrue(up)
    }

    /** eufiles may name a thing with a room it only stands in, or with none although a room holds it. */
    @Test fun `a thing named with the wrong record is found where it is`() {
        for (i in listOf(Item(Kind.THING, "m-weight", "r-band", "Weight"), Item(Kind.THING, "m-song", null, "Songs"))) {
            prompt = null
            assertTrue(i.name, ask(RecordAsk.DELETE, i).optBoolean("ok"))
            prompt!!.run(); assertFalse(i.name, shows(i))
        }
    }

    /** A room whose only row is its folder's own: eumeter lists it, so its delete must work. */
    @Test fun `a room known only by its folder can be deleted`() {
        val i = Item(Kind.ROOM, "r-joined", null, "Joined")
        assertTrue(shows(i))
        assertTrue(ask(RecordAsk.DELETE, i).optBoolean("ok"))
        prompt!!.run()
        assertFalse(main.row(T.ROOMS, "r-joined")!!.isLive)
        assertFalse(shows(i))
        assertTrue("its folder is kept, for Deleted rooms", File(folder, "rooms/Joined/data.json").isFile)
    }

    // ── gentle by default (Jim, 2026-12-17: "we normally prefer archiving and tombstones") ──

    @Test fun `the ordinary yes archives with every entry kept, and Undo brings it back`() {
        for (i in kinds.filter { it.kind != Kind.CABINET }) {
            prompt = null
            ask(RecordAsk.DELETE, i)
            assertFalse("${i.name}: the first choice can't be one that wipes", prompt!!.ask.wipes)
            val done = prompt!!.run()
            assertFalse(shows(i))
            if (i.kind == Kind.THING) listed().thingBy[i.uid]!!.let { assertTrue(it.archived) }
            assertNotNull("${i.name}: ${done.said}", done.undo); done.undo!!()
            assertTrue("${i.name}: back after Undo", shows(i))
        }
    }

    @Test fun `for good is a choice of its own in the same prompt, and has no Undo`() {
        ask(RecordAsk.DELETE, kinds[0])
        assertEquals(RecordAsk.FOR_GOOD, prompt!!.ask.forGood); assertEquals("Archive", prompt!!.ask.confirm)
        val done = prompt!!.run(forGood = true)
        assertNull(listed().thingBy["m-diary"]); assertNull(done.undo)
        assertEquals("Deleted “Diary” for good", done.said)
    }

    @Test fun `what is archived already can only go for good, and the prompt says so`() {
        ask(RecordAsk.DELETE, kinds[1]); prompt!!.run(); prompt = null
        ask(RecordAsk.DELETE, kinds[1])
        assertTrue(prompt!!.ask.wipes); assertNull(prompt!!.ask.forGood); assertEquals(RecordAsk.FOR_GOOD, prompt!!.ask.confirm)
        prompt!!.run(); assertNull(listed().thingBy["m-weight"])
    }

    @Test fun `a cabinet goes and what was in it is archived`() {
        ask(RecordAsk.DELETE, Item(Kind.CABINET, "c-work", null, "Work")); prompt!!.run()
        assertTrue(listed().thingBy["m-plan"]!!.archived)
    }

    @Test fun `a deleted room is restored from eufiles`() {
        val band = Item(Kind.ROOM, "r-band", null, "Band")
        ask(RecordAsk.DELETE, band); prompt!!.run(); prompt = null
        assertFalse(shows(band))
        assertTrue(ask(RecordAsk.RESTORE, band).optBoolean("ok")); prompt!!.run()
        assertTrue(shows(band)); assertTrue("with what was in it", "m-song" in listed().thingBy)
    }

    /** An eufiles from before the navigator sends its own words; it gets the same one prompt. */
    @Test fun `the older delete asks get the same prompt`() {
        val a = FamilyDoor.answer(JSONObject().put("op", "delete-note").put("from", "eufiles").put("note", "m-diary").put("name", "Diary"))
        assertTrue(a.optBoolean("ok")); assertEquals(RecordAsk.FOR_GOOD, prompt!!.ask.forGood)
    }
}
