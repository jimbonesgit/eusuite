package com.eumeter.eusync.desktop.nearby

import com.eumeter.common.LinkFamily
import com.eumeter.common.LinkFrames
import com.eumeter.common.LinkHome
import com.eumeter.common.LinkHost
import com.eumeter.common.LinkSession
import com.eumeter.common.LinkState
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.random.Random

/**
 * The computer's end (NearbyDesk: the helper's lines, the family socket ops,
 * where things land) against the phone's engine, over a stand-in for the
 * Bluetooth helper. No Bluetooth, no display, no real clipboard or Downloads.
 */
class NearbyDeskTest {
    private val temp = CopyOnWriteArrayList<File>()
    @After fun tidy() { temp.forEach { it.deleteRecursively() } }
    private fun dir() = Files.createTempDirectory("nearby-desk").toFile().also { temp += it }

    class FakePorts(val landing: File) : NearbyPorts {
        @Volatile var clip: String? = null
        val opened = LinkedBlockingQueue<String>()
        val notes = LinkedBlockingQueue<Pair<String, String>>()
        val toEumessages = LinkedBlockingQueue<JSONObject>()
        override fun setClipboard(text: String) { clip = text }
        override fun clipboard(): String? = clip
        override fun open(url: String) { opened.add(url) }
        override fun notify(title: String, body: String, click: (() -> Unit)?) { notes.add(title to body) }
        override fun landing(): File = landing
        override fun toEumessages(req: JSONObject): JSONObject? { toEumessages.add(req); return JSONObject().put("ok", true) }
        override fun showWindow() {}
        override fun openFolder(dir: File) {}
    }

    /** The helper's stand-in: lines it "hears from the phone" go to the desk; what the desk writes goes to the phone. */
    class TestWire : NearbyWire {
        @Volatile var onLine: ((String) -> Unit)? = null
        @Volatile var toPhone = LinkedBlockingQueue<String>()
        override fun start(onLine: (String) -> Unit) { this.onLine = onLine; onLine("#ready") }
        override fun write(line: String) { toPhone.add(line) }
        override fun stop() { onLine = null }
    }

    class PhoneRec : LinkHost {
        val got = LinkedBlockingQueue<Pair<String, JSONObject>>()
        val files = LinkedBlockingQueue<Pair<String, ByteArray>>()
        val codes = LinkedBlockingQueue<String>()
        override fun deliver(ch: String, frame: JSONObject) { got.add(ch to frame) }
        override fun fileArrived(part: File, name: String, mime: String) { files.add(name to part.readBytes()) }
        override fun pairing(code: String) { codes.add(code) }
        override fun changed(state: LinkState) {}
    }

    private fun waitFor(what: String, ms: Long = 5_000, cond: () -> Boolean) {
        val end = System.currentTimeMillis() + ms
        while (System.currentTimeMillis() < end) { if (cond()) return; Thread.sleep(10) }
        throw AssertionError("timed out: $what")
    }

    private class Rig(val desk: NearbyDesk, val wire: TestWire, val ports: FakePorts, val phone: LinkSession, val phoneRec: PhoneRec, val phoneHome: LinkHome)

    /** A desk with Nearby on and a phone chosen, a phone engine, and the stand-in helper between them (not yet connected). */
    private fun rig(): Rig {
        val wire = TestWire()
        val ports = FakePorts(File(dir(), "Downloads/From phone"))
        val desk = NearbyDesk(LinkHome(dir()), { "Test computer" }, ports, { wire })
        val phoneHome = LinkHome(dir())
        val rec = PhoneRec()
        val phone = LinkSession(phoneHome, phone = true, myName = { "Test phone" }, host = rec)
        return Rig(desk, wire, ports, phone, rec, phoneHome)
    }

    /** The phone connects: the helper says #up, and lines flow both ways on their own threads. */
    private fun connect(r: Rig) {
        val toDesk = LinkedBlockingQueue<String>()
        val toPhone = LinkedBlockingQueue<String>().also { r.wire.toPhone = it }
        r.wire.onLine!!("#up")
        val conn = r.phone.attach({ toDesk.add(it) }, {})
        Thread { while (true) { val l = toDesk.take(); r.wire.onLine?.invoke(l) } }.apply { isDaemon = true }.start()
        Thread {
            while (true) {
                val l = toPhone.take()
                if (l == "#drop") { r.phone.detached(conn); r.wire.onLine?.invoke("#down") } else r.phone.heard(l, conn)
            }
        }.apply { isDaemon = true }.start()
    }

    private fun pair(r: Rig) {
        connect(r)
        val code = r.phoneRec.codes.poll(5, TimeUnit.SECONDS)
        assertNotNull(code)
        waitFor("desk shows the code") { r.desk.state.value?.code == code }
        assertTrue("the computer says so in a notification", r.ports.notes.any { it.second.contains(code!!) })
        r.desk.confirm(true); r.phone.confirmPairing(true)
        waitFor("linked") { r.desk.state.value?.phase == LinkSession.Phase.LINKED && r.phone.state.phase == LinkSession.Phase.LINKED }
    }

    private fun op(r: Rig, op: String, req: JSONObject = JSONObject()): JSONObject = r.desk.answer(op, req.put("op", op))!!

    @Test fun offFromTheStartAndEveryChannelOff() {
        val r = rig()
        assertFalse(r.desk.home.on)
        assertTrue(r.desk.liveOffers().isEmpty())
        r.desk.start()
        assertEquals("no helper while off", null, r.wire.onLine)
        val st = op(r, LinkFamily.STATUS)
        assertFalse(st.getBoolean("on")); assertFalse(st.getBoolean("linked"))
        val sent = op(r, LinkFamily.SEND, JSONObject().put("ch", LinkFrames.CLIP).put("frame", LinkFrames.clip("x")))
        assertFalse(sent.getBoolean("ok")); assertEquals("Nearby is off in eusync.", sent.getString("why"))
        r.desk.setOn(true)
        assertEquals(listOf(LinkFamily.OFFER), r.desk.liveOffers())
        assertEquals("no phone chosen yet: no helper", null, r.wire.onLine)
        r.desk.choose("AA:BB:CC:DD:EE:FF", "Test phone")
        assertNotNull(r.wire.onLine)
        assertTrue(r.desk.home.onChannels().isEmpty())
        assertEquals(null, r.desk.answer("show", JSONObject()))
    }

    @Test fun pairedThenEachChannelArrivesAndLands() {
        val r = rig()
        r.desk.setOn(true); r.desk.choose("AA:BB:CC:DD:EE:FF", "Test phone")
        pair(r)
        for (ch in listOf(LinkFrames.MSG, LinkFrames.OPEN, LinkFrames.CLIP, LinkFrames.FILE, LinkFrames.CODE)) {
            r.desk.setChannel(ch, true); r.phoneHome.setChannel(ch, true)
        }
        r.phone.switchesChanged()
        waitFor("all carrying") { r.desk.state.value?.chs?.size == 5 }
        assertTrue(r.desk.liveOffers().containsAll(listOf("nearby", "nearby.open", "nearby.clip", "nearby.file", "nearby.code", "nearby.msg")))

        // messages: eumessages is told the channel is up, and every line in order
        assertEquals("up", r.ports.toEumessages.poll(5, TimeUnit.SECONDS)!!.getString("event"))
        assertTrue(r.phone.sendMsgLine(JSONObject().put("t", "hello").put("v", 1).put("epoch", "e1").toString()))
        val m = r.ports.toEumessages.poll(5, TimeUnit.SECONDS)!!
        assertEquals(LinkFamily.IN, m.getString("op")); assertEquals("hello", JSONObject(m.getString("line")).getString("t"))
        assertTrue(op(r, LinkFamily.SEND, JSONObject().put("ch", LinkFrames.MSG).put("line", "{\"t\":\"since\",\"id\":0}")).getBoolean("ok"))
        assertEquals("since", r.phoneRec.got.poll(5, TimeUnit.SECONDS)!!.second.getString("t"))

        // open: the person's own handler
        assertTrue(r.phone.send(LinkFrames.OPEN, LinkFrames.open("https://example.org/x", "X")))
        assertEquals("https://example.org/x", r.ports.opened.poll(5, TimeUnit.SECONDS))

        // clip: on the clipboard, one quiet note with the first line
        assertTrue(r.phone.send(LinkFrames.CLIP, LinkFrames.clip("first line\nsecond", "Test phone")))
        waitFor("clipboard") { r.ports.clip == "first line\nsecond" }
        waitFor("note") { r.ports.notes.any { it.first == "Copied from Test phone" && it.second == "first line" } }

        // code: held for eubrowser, no notification
        assertTrue(r.phone.send(LinkFrames.CODE, LinkFrames.code("482913", "Bank", System.currentTimeMillis())))
        waitFor("code") { r.desk.freshCode() != null }
        val c = op(r, LinkFamily.CODE)
        assertEquals("482913", c.getString("code")); assertEquals("Bank", c.getString("from"))
        assertEquals(null, r.desk.freshCode(System.currentTimeMillis() + LinkFamily.CODE_FRESH_MS + 1_000))

        // file: into Downloads › From phone, never over a file already there
        File(r.ports.landing.apply { mkdirs() }, "photo.jpg").writeText("older")
        val bytes = Random(7).nextBytes(200_000)
        assertEquals(null, r.phone.sendFile(bytes.inputStream(), "photo.jpg", "image/jpeg"))
        waitFor("landed") { File(r.ports.landing, "photo (2).jpg").isFile }
        waitFor("whole") { File(r.ports.landing, "photo (2).jpg").length() == bytes.size.toLong() }
        assertArrayEquals(bytes, File(r.ports.landing, "photo (2).jpg").readBytes())
        assertEquals("older", File(r.ports.landing, "photo.jpg").readText())
        waitFor("received note") { r.ports.notes.any { it.first == "Received photo (2).jpg" } }

        // the other way, by the family socket: clipboard, a page, a file
        r.ports.clip = "from the computer"
        assertTrue(op(r, LinkFamily.CLIPBOARD).getBoolean("ok"))
        assertEquals("from the computer", r.phoneRec.got.poll(5, TimeUnit.SECONDS)!!.second.getString("text"))
        assertTrue(op(r, LinkFamily.SEND, JSONObject().put("ch", LinkFrames.OPEN).put("frame", LinkFrames.open("eu://euweather/place/home"))).getBoolean("ok"))
        assertEquals("eu://euweather/place/home", r.phoneRec.got.poll(5, TimeUnit.SECONDS)!!.second.getString("url"))
        assertFalse("not a web address", op(r, LinkFamily.SEND, JSONObject().put("ch", LinkFrames.OPEN).put("frame", LinkFrames.open("file:///etc/passwd"))).getBoolean("ok"))
        assertFalse("codes go phone → computer only", op(r, LinkFamily.SEND, JSONObject().put("ch", LinkFrames.CODE).put("frame", LinkFrames.code("1", "x", 1))).getBoolean("ok"))
        val doc = File(dir(), "notes.txt").apply { writeText("hello phone") }
        assertTrue(op(r, LinkFamily.FILE, JSONObject().put("paths", JSONArray(listOf(doc.path)))).getBoolean("ok"))
        val (name, got) = r.phoneRec.files.poll(10, TimeUnit.SECONDS)!!
        assertEquals("notes.txt", name); assertEquals("hello phone", String(got))
        val missing = op(r, LinkFamily.FILE, JSONObject().put("path", "/nonexistent/nothing.txt"))
        assertFalse(missing.getBoolean("ok")); assertTrue(missing.getString("why").contains("not a file"))

        val st = op(r, LinkFamily.STATUS)
        assertTrue(st.getBoolean("linked")); assertEquals("Test phone", st.getString("peer"))
        assertEquals("Linked with Test phone.", st.getString("line"))
    }

    @Test fun aChannelOffHereIsRefusedWithItsReason() {
        val r = rig()
        r.desk.setOn(true); r.desk.choose("AA:BB:CC:DD:EE:FF", "Test phone")
        pair(r)
        r.phoneHome.setChannel(LinkFrames.CLIP, true); r.phone.switchesChanged()
        waitFor("phone's switches heard") { r.desk.state.value?.theirChs?.contains(LinkFrames.CLIP) == true }
        r.ports.clip = "x"
        val res = op(r, LinkFamily.CLIPBOARD)
        assertFalse(res.getBoolean("ok"))
        assertTrue(res.getString("why").contains("switched off"))
        assertFalse(r.phone.send(LinkFrames.CLIP, LinkFrames.clip("nope")))
    }

    @Test fun forgettingTheKeyDropsTheConnectionAndAsksForACodeAgain() {
        val r = rig()
        r.desk.setOn(true); r.desk.choose("AA:BB:CC:DD:EE:FF", "Test phone")
        pair(r)
        assertNotNull(r.desk.home.peerPub)
        r.desk.forget()
        assertEquals(null, r.desk.home.peerPub)
        waitFor("phone dropped") { r.phone.state.phase == LinkSession.Phase.IDLE }
        connect(r)
        assertNotNull("a new code is asked for", r.phoneRec.codes.poll(5, TimeUnit.SECONDS))
    }
}
