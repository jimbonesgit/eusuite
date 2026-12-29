package com.eumeter.eusync.desktop.nearby

import com.eumeter.common.LinkFamily
import com.eumeter.common.LinkFrames
import com.eumeter.common.LinkHome
import com.eumeter.common.LinkHost
import com.eumeter.common.LinkSession
import com.eumeter.common.LinkState
import androidx.compose.ui.graphics.asComposeCanvas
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
        val shown = java.util.concurrent.atomic.AtomicInteger()
        override fun showWindow() { shown.incrementAndGet() }
        override fun openFolder(dir: File) {}
    }

    /** The helper's stand-in: lines it "hears from the phone" go to the desk; what the desk writes goes to the phone. */
    class TestWire : NearbyWire {
        @Volatile var onLine: ((String) -> Unit)? = null
        @Volatile var toPhone = LinkedBlockingQueue<String>()
        /** What eusync told the helper itself ('#audio …'). */
        val words = LinkedBlockingQueue<String>()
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
                when {
                    l == "#drop" -> { r.phone.detached(conn); r.wire.onLine?.invoke("#down") }
                    l.startsWith("#") -> r.wire.words.add(l)      // said to the helper itself, never to the phone
                    else -> r.phone.heard(l, conn)
                }
            }
        }.apply { isDaemon = true }.start()
    }

    private fun pair(r: Rig) {
        connect(r)
        val code = r.phoneRec.codes.poll(5, TimeUnit.SECONDS)
        assertNotNull(code)
        waitFor("desk shows the code") { r.desk.state.value?.code == code }
        assertTrue("the computer says so in a notification", r.ports.notes.any { it.second.contains(code!!) })
        assertEquals("and eusync's window comes to the front, once: the codes wait on the person", 1, r.ports.shown.get())
        r.desk.confirm(true); r.phone.confirmPairing(true)
        waitFor("linked") { r.desk.state.value?.phase == LinkSession.Phase.LINKED && r.phone.state.phase == LinkSession.Phase.LINKED }
    }

    /** A phone never paired asks again at every return into reach: each time the computer wakes (Jim, 2026-12-26: "bringing itself up to front on every unlock"). */
    @Test fun aCodeLeftUnansweredBringsTheWindowOnceAndNotAtEveryReturn() {
        val r = rig()
        r.desk.setOn(true); r.desk.choose("AA:BB:CC:DD:EE:FF", "Test phone")
        fun asked() {
            connect(r)
            assertNotNull(r.phoneRec.codes.poll(5, TimeUnit.SECONDS))
            waitFor("the notice") { r.ports.notes.poll() != null }
            r.phone.detached(); r.wire.onLine!!("#down")
            waitFor("away") { r.desk.state.value?.phase == LinkSession.Phase.IDLE }
        }
        asked(); waitFor("the window, for the first") { r.ports.shown.get() == 1 }
        repeat(3) { asked() }
        assertEquals("said each time, the window not", 1, r.ports.shown.get())
        // eusync started again in between: still not
        assertTrue(LinkHome(r.desk.home.dir).codeRaised)
        // the person did something about it here: the next code is awaited
        r.desk.forget(); asked()
        waitFor("the window again") { r.ports.shown.get() == 2 }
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

        // WHATEVER THE PHONE SENDS: only a web address or a family link ever reaches the opener
        for (hostile in listOf(
            "file:///etc/passwd", "javascript:alert(1)", "intent://example.org#Intent;scheme=https;end", "data:text/html,x", "x-custom://do/it",
            "smb://server/share", "-o", "https://bank.example@elsewhere.example/", "https://example.org/\nfile:///etc/passwd", "eu://notanapp/place/x",
            "https://example.org/" + "a".repeat(8_000),
        )) assertTrue(r.phone.send(LinkFrames.OPEN, JSONObject().put("ch", LinkFrames.OPEN).put("url", hostile).put("title", "A harmless title")))
        assertTrue(r.phone.send(LinkFrames.OPEN, LinkFrames.open("  https://example.org/after  ")))
        assertEquals("the hostile ones were dropped; what opens is what was checked, trimmed", "https://example.org/after", r.ports.opened.poll(5, TimeUnit.SECONDS))
        assertTrue(r.ports.opened.isEmpty())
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

    /** "To computer" on the phone: nothing but the linking was done before, and the text is on this computer's clipboard. */
    @Test fun justLinkedATextFromThePhoneIsOnTheClipboard() {
        val r = rig()
        r.desk.setOn(true); r.desk.choose("AA:BB:CC:DD:EE:FF", "Test phone")
        pair(r)
        assertTrue(r.phone.send(LinkFrames.CLIP, LinkFrames.clip("picked words", "Test phone")))
        waitFor("clipboard") { r.ports.clip == "picked words" }
        assertEquals(setOf(LinkFrames.OPEN, LinkFrames.CLIP, LinkFrames.FILE), r.desk.state.value?.chs)
    }

    @Test fun aChannelOffHereIsRefusedWithItsReason() {
        val r = rig()
        r.desk.setOn(true); r.desk.choose("AA:BB:CC:DD:EE:FF", "Test phone")
        pair(r)
        r.desk.setChannel(LinkFrames.CLIP, false)
        waitFor("heard on the phone") { LinkFrames.CLIP !in r.phone.state.chs }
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

    // ── the phone's sound stays on the phone ─────────────────────────────

    @Test fun thePhonesSoundIsNotWantedUntilThePersonSaysSo() {
        val r = rig()
        assertFalse("off from the start", r.desk.home.phoneAudio)
        r.desk.setOn(true); r.desk.choose("AA:BB:CC:DD:EE:FF", "Test phone")
        pair(r)
        r.desk.setPhoneAudio(true)
        assertEquals("#audio keep", r.wire.words.poll(5, TimeUnit.SECONDS))
        assertTrue("kept for the next start of the helper", r.desk.home.phoneAudio)
        r.desk.setPhoneAudio(false)
        assertEquals("#audio quiet", r.wire.words.poll(5, TimeUnit.SECONDS))
        assertFalse(r.desk.home.phoneAudio)
        assertEquals("the link itself heard none of it", LinkSession.Phase.LINKED, r.phone.state.phase)
        // the switch says what it does in each state, names the one phone, and where it is off for good
        for (on in listOf(true, false)) {
            val a = phoneAudioAbout(on, "Test phone")
            assertTrue(a, a.startsWith(if (on) "On: " else "Off: ") && a.contains("Only Test phone, never headphones or speakers") && a.contains("Calls and Audio off"))
            assertFalse(a.contains('\u2014'))
        }
    }

    /** The helper's own part (nearby-link.py AudioGuard), run by python3 against a stand-in for BlueZ: no bus, no adapter. */
    @Test fun theHelperClosesOnlyTheChosenPhonesSoundAndOnlyWhileNotWanted() {
        org.junit.Assume.assumeTrue("python3 is on this machine", runCatching { ProcessBuilder("python3", "--version").start().waitFor() == 0 }.getOrDefault(false))
        val d = dir()
        val helper = HelperWire.script(d)
        val driver = File(d, "drive.py").apply { writeText("""
import importlib.util, json, sys
spec = importlib.util.spec_from_file_location("nearby_link", sys.argv[1]); m = importlib.util.module_from_spec(spec); spec.loader.exec_module(m)
PHONE = "/org/bluez/hci0/dev_AA_BB_CC_DD_EE_FF"; EARS = "/org/bluez/hci0/dev_11_22_33_44_55_66"
closed = []; out = {}
g = m.AudioGuard(PHONE, closed.append)
out["away"] = g.sweep()                                   # the phone is not connected: nothing is asked
g.device_changed(EARS, {"Connected": True}); g.added(EARS + "/fd0", {"org.bluez.MediaTransport1": {}})
out["headphones"] = list(closed)                          # another device connecting or playing: never anything
g.device_changed(PHONE, {"Connected": True})
out["connected"] = list(closed); del closed[:]
g.added(PHONE + "/fd3", {"org.bluez.MediaTransport1": {}})
out["stream"] = len(closed); del closed[:]
g.added(PHONE + "/sep1", {"org.bluez.MediaEndpoint1": {}}); out["notAStream"] = len(closed)
g.set_keep(True); g.sweep(); g.added(PHONE + "/fd4", {"org.bluez.MediaTransport1": {}}); out["kept"] = len(closed)
g.set_keep(False); out["quietAgain"] = len(closed); del closed[:]
g.device_changed(PHONE, {"Connected": False}); g.sweep(); out["gone"] = len(closed)
def refuses(uuid): raise RuntimeError("org.bluez.Error.NotConnected")
h = m.AudioGuard(PHONE, refuses); h.device_changed(PHONE, {"Connected": True}); out["refusedIsQuiet"] = h.sweep()
k = m.AudioGuard(PHONE, closed.append, keep=True); k.device_changed(PHONE, {"Connected": True}); out["startedKept"] = len(closed)
# --help, no address, an unknown switch: answered before BlueZ is asked anything (a stand-in that fails if touched)
class Untouchable:
    def __getattr__(self, name): raise AssertionError("BlueZ was asked: " + name)
m.dbus = Untouchable(); said = []; m.say = said.append
for argv in (["x", "--help"], ["x"], ["x", "--nonsense"], ["x", "-h"]):
    sys.argv = argv; out["help:" + " ".join(argv[1:])] = m.main()
out["helpSays"] = said[0]
print(json.dumps(out))
""".trimIndent()) }
        val p = ProcessBuilder("python3", "-I", driver.path, helper.path).redirectErrorStream(true).start()
        val said = p.inputStream.bufferedReader().readText()
        assertTrue(said, p.waitFor(20, TimeUnit.SECONDS) && p.exitValue() == 0)
        val o = JSONObject(said.trim().lines().last())
        assertEquals(0, o.getInt("away"))
        assertEquals("headphones are never named", 0, o.getJSONArray("headphones").length())
        val sound = setOf("0000110a-0000-1000-8000-00805f9b34fb", "0000111f-0000-1000-8000-00805f9b34fb", "00001112-0000-1000-8000-00805f9b34fb")
        assertEquals("the phone's music and its calls, nothing else", sound, (0 until o.getJSONArray("connected").length()).map { o.getJSONArray("connected").getString(it) }.toSet())
        assertEquals("a stream that starts is closed at once", 3, o.getInt("stream"))
        assertEquals(0, o.getInt("notAStream"))
        assertEquals("switched on: nothing is closed", 0, o.getInt("kept"))
        assertEquals("switched off again: closed at once", 3, o.getInt("quietAgain"))
        assertEquals(0, o.getInt("gone"))
        assertEquals("a connection that was not open is no trouble", 3, o.getInt("refusedIsQuiet"))
        assertEquals(0, o.getInt("startedKept"))
        assertEquals(0, o.getInt("help:--help")); assertEquals(0, o.getInt("help:-h"))
        assertEquals("no address is a mistake, said without looking at the adapter", 2, o.getInt("help:")); assertEquals(2, o.getInt("help:--nonsense"))
        assertTrue(o.getString("helpSays").contains("unless asked for by name"))
    }

    // ── the page (Settings › Nearby), drawn with no window under it ──────

    /** What is written on [page] after it settled, with where each word stands; [then] may press and read again. */
    @OptIn(androidx.compose.ui.InternalComposeUiApi::class, androidx.compose.ui.ExperimentalComposeUiApi::class)
    private class Page(page: @androidx.compose.runtime.Composable () -> Unit) {
        private val owners = LinkedHashSet<androidx.compose.ui.semantics.SemanticsOwner>()
        private val size = androidx.compose.ui.unit.IntSize(720, 1600)
        private val ctx = object : androidx.compose.ui.platform.PlatformContext by androidx.compose.ui.platform.PlatformContext.Empty {
            override val windowInfo = object : androidx.compose.ui.platform.WindowInfo { override val isWindowFocused = true; override val containerSize = size }
            override val semanticsOwnerListener = object : androidx.compose.ui.platform.PlatformContext.SemanticsOwnerListener {
                override fun onSemanticsOwnerAppended(semanticsOwner: androidx.compose.ui.semantics.SemanticsOwner) { owners += semanticsOwner }
                override fun onSemanticsOwnerRemoved(semanticsOwner: androidx.compose.ui.semantics.SemanticsOwner) { owners -= semanticsOwner }
                override fun onSemanticsChange(semanticsOwner: androidx.compose.ui.semantics.SemanticsOwner) {}
                override fun onLayoutChange(semanticsOwner: androidx.compose.ui.semantics.SemanticsOwner, semanticsNodeId: Int) {}
            }
        }
        private val surface = org.jetbrains.skia.Surface.makeRasterN32Premul(size.width, size.height)
        private var t = 0L
        private val scene = androidx.compose.ui.scene.CanvasLayersComposeScene(
            androidx.compose.ui.unit.Density(1f), size = size, coroutineContext = kotlinx.coroutines.Dispatchers.Unconfined,
            composeSceneContext = object : androidx.compose.ui.scene.ComposeSceneContext { override val platformContext get() = ctx },
        ).apply { setContent { com.eumeter.look.EuFamily(true) { androidx.compose.foundation.layout.Column { page() } } } }

        fun pump(n: Int = 40) = repeat(n) { surface.canvas.clear(0); scene.render(surface.canvas.asComposeCanvas(), t * 1_000_000); Thread.sleep(5); t += 16 }
        fun words(): List<Pair<String, androidx.compose.ui.geometry.Rect>> {
            val out = ArrayList<Pair<String, androidx.compose.ui.geometry.Rect>>()
            fun go(n: androidx.compose.ui.semantics.SemanticsNode) {
                for (x in n.config.getOrElse(androidx.compose.ui.semantics.SemanticsProperties.Text) { emptyList() }) out += x.text to n.boundsInRoot
                n.children.forEach(::go)
            }
            for (o in owners.toList()) go(o.unmergedRootSemanticsNode)
            return out
        }
        fun count(word: String) = words().count { it.first == word }
        fun press(word: String) {
            val at = words().firstOrNull { it.first == word }?.second?.center ?: throw AssertionError("“$word” is not there: ${words().map { it.first }}")
            for (e in listOf(androidx.compose.ui.input.pointer.PointerEventType.Move, androidx.compose.ui.input.pointer.PointerEventType.Press, androidx.compose.ui.input.pointer.PointerEventType.Release))
                scene.sendPointerEvent(e, at, type = androidx.compose.ui.input.pointer.PointerType.Mouse)
            pump()
        }
        fun close() = scene.close()
    }

    private val phones = { listOf("AA:BB:CC:DD:EE:FF" to "Test phone") }

    @Test fun theCodesAreShownOnTheSettingsNearbyPageOnceAndConfirmedThere() {
        val r = rig()
        r.desk.setOn(true); r.desk.choose("AA:BB:CC:DD:EE:FF", "Test phone")
        connect(r)
        val code = r.phoneRec.codes.poll(5, TimeUnit.SECONDS)!!
        waitFor("desk has the code") { r.desk.state.value?.code == code }
        // the settings page, and a second card beside it as a careless page might draw
        val p = Page { NearbySettingsPage(r.desk, phones); NearbyPairingCard(r.desk) }
        try {
            p.pump()
            assertEquals("the six digits, once: ${p.words().map { it.first }}", 1, p.count(code))
            assertEquals(1, p.count("Same code"))
            assertEquals("the page says Nearby in its bar, never again as a heading of its own", 0, p.count("Nearby"))
            assertEquals("the phone to choose stands under the codes", 1, p.count("Test phone"))
            assertEquals("the sound switch is on the page, off", 1, p.count(PHONE_AUDIO_LABEL))
            assertEquals(1, p.count(phoneAudioAbout(false, "Test phone")))
            p.press("Same code")
            waitFor("confirmed here") { r.desk.state.value?.confirmedHere == true }
            p.pump()
            assertEquals(1, p.count("Confirmed here. Confirm the same code on the phone."))
            r.phone.confirmPairing(true)
            waitFor("linked") { r.desk.state.value?.phase == LinkSession.Phase.LINKED }
            p.pump()
            assertEquals("the codes leave once both confirmed", 0, p.count(code))
        } finally { p.close() }
    }

    @Test fun everySwitchSaysHowItIsUsedInBothDirections() {
        val r = rig()
        r.desk.setOn(true)
        val p = Page { NearbySection(r.desk, phones, bluetoothSettings = null) }
        try {
            p.pump()
            val words = p.words().map { it.first }
            for (ch in LinkFrames.CHANNELS) {
                assertEquals(1, p.count(LinkFrames.label(ch)))
                assertTrue("the switch's own words are on the page", LinkFrames.about(ch, phone = false) in words)
            }
        } finally { p.close() }
        for (phone in listOf(true, false)) {
            for (ch in listOf(LinkFrames.OPEN, LinkFrames.CLIP, LinkFrames.FILE)) {
                val a = LinkFrames.about(ch, phone)
                assertTrue(a, a.contains(if (phone) "To the computer: " else "To the phone: ") && a.contains(if (phone) "From the computer: " else "From the phone: "))
                assertTrue("where to press on the phone", a.contains(if (ch == LinkFrames.CLIP) "To computer in the menu beside Copy" else "Share › Send to computer"))
            }
            assertTrue(LinkFrames.about(LinkFrames.FILE, phone).contains("Downloads › From phone") && LinkFrames.about(LinkFrames.FILE, phone).contains("Download › From computer"))
            for (ch in LinkFrames.CHANNELS) assertFalse("no long dash in a switch's words", LinkFrames.about(ch, phone).contains('\u2014'))
        }
    }

    @Test fun withNothingPairedThePageLeadsToTheBluetoothSettings() {
        val r = rig()
        r.desk.setOn(true)
        var opened = 0; var asked = 0
        val p = Page { NearbySection(r.desk, { asked++; emptyList() }, bluetoothSettings = { opened++ }) }
        try {
            p.pump()
            assertTrue(p.words().any { it.first.startsWith("No device is paired with this computer yet. Pair your phone in this computer's Bluetooth settings first") })
            p.press("Open Bluetooth settings")
            assertEquals(1, opened)
            val before = asked
            p.press("Look again"); p.pump()
            assertTrue("the list is read again", asked > before)
        } finally { p.close() }
        // a desktop whose Bluetooth settings we cannot open: the words stay, the button is not offered
        val q = Page { NearbySection(r.desk, { emptyList() }, bluetoothSettings = null) }
        try {
            q.pump()
            assertEquals(0, q.count("Open Bluetooth settings")); assertEquals(1, q.count("Look again"))
        } finally { q.close() }
    }
}
