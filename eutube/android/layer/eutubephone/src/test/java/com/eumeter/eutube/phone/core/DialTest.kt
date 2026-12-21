package com.eumeter.eutube.phone.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Finding a TV on the network, from the sender's end. The TV's texts are written by hand in the
 * shape SmartTube's own DIAL server writes them (common/misc/DialServer: answerSearch,
 * deviceDescription, appStatus) and in the shape a TV running YouTube's own app answers, which
 * names its screen. Nothing here touches a network.
 */
class DialTest {
    private val answer = "HTTP/1.1 200 OK\r\nCACHE-CONTROL: max-age=1800\r\nEXT:\r\nLOCATION: http://192.168.1.20:8090/dd.xml\r\n" +
        "SERVER: Linux/12 UPnP/1.0 SmartTube/1.0\r\nST: urn:dial-multiscreen-org:service:dial:1\r\n" +
        "USN: uuid:0a1b2c3d-0000-4000-8000-00000000abcd::urn:dial-multiscreen-org:service:dial:1\r\nBOOTID.UPNP.ORG: 1\r\n\r\n"

    @Test fun `the search asks for DIAL screens and nothing else`() {
        val text = Dial.search()
        assertTrue(text.startsWith("M-SEARCH * HTTP/1.1\r\n"))
        assertTrue("ST: urn:dial-multiscreen-org:service:dial:1\r\n" in text)
        assertTrue("MAN: \"ssdp:discover\"\r\n" in text)
        assertTrue(text.endsWith("\r\n\r\n"))
    }

    @Test fun `SmartTube's answer gives where its description is and which device it is`() {
        val got = Dial.answer(answer)!!
        assertEquals("http://192.168.1.20:8090/dd.xml", got.location)
        assertEquals("uuid:0a1b2c3d-0000-4000-8000-00000000abcd", got.usn)
    }

    @Test fun `an answer for another service, a refusal, or noise is nothing`() {
        assertNull(Dial.answer(answer.replace("service:dial:1\r\nUSN", "service:other:1\r\nUSN")))
        assertNull(Dial.answer(answer.replace("200 OK", "404 Not Found")))
        assertNull(Dial.answer("M-SEARCH * HTTP/1.1\r\nST: urn:dial-multiscreen-org:service:dial:1\r\n\r\n"))
        assertNull(Dial.answer(""))
    }

    @Test fun `an answer can only point at plain http on a private address`() {
        fun located(at: String) = Dial.answer(answer.replace("http://192.168.1.20:8090/dd.xml", at))
        assertNull(located("https://192.168.1.20:8090/dd.xml"))
        assertNull(located("http://example.com/dd.xml"))
        assertNull(located("http://8.8.8.8/dd.xml"))
        assertNull(located("http://127.0.0.1:8090/dd.xml"))
        assertNull(located("http://192.168.1.20@evil.example/dd.xml"))
        assertNull(located("http://192.168.1.20:99999/dd.xml"))
        assertNull(located("http://192.168.1.300/dd.xml"))
        assertNull(located("file:///sdcard/x"))
        assertEquals("http://10.0.0.7/dd.xml", located("HTTP://10.0.0.7/dd.xml")!!.location)
        assertEquals("http://172.16.4.2:1234/x", located("http://172.16.4.2:1234/x")!!.location)
        assertNull(located("http://172.32.0.1/x"))
    }

    @Test fun `a device with no id is known by its address`() {
        assertEquals("http://192.168.1.20:8090/dd.xml", Dial.answer(answer.replace(Regex("USN: [^\r]*\r\n"), ""))!!.usn)
    }

    private val description = "<?xml version=\"1.0\"?>\n<root xmlns=\"urn:schemas-upnp-org:device-1-0\">\n  <specVersion><major>1</major><minor>0</minor></specVersion>\n  <device>\n" +
        "    <deviceType>urn:dial-multiscreen-org:device:dial:1</deviceType>\n    <friendlyName>Living room &amp; den (eutube)</friendlyName>\n" +
        "    <manufacturer>SmartTube</manufacturer>\n    <modelName>BRAVIA</modelName>\n    <UDN>uuid:0a1b</UDN>\n  </device>\n</root>"

    @Test fun `the description gives the TV's name and where its YouTube app is`() {
        assertEquals("Living room & den (eutube)" to "http://192.168.1.20:8090/apps/YouTube", Dial.device(description, "http://192.168.1.20:8090/apps/"))
        assertEquals("http://192.168.1.20:8090/apps/YouTube", Dial.device(description, "http://192.168.1.20:8090/apps")!!.second)
    }

    @Test fun `a description without the header, or with one that points away, is no TV`() {
        assertNull(Dial.device(description, null))
        assertNull(Dial.device(description, "http://tv.example/apps/"))
        assertNull(Dial.device(description, "https://192.168.1.20/apps/"))
    }

    @Test fun `a name is plain text of a sensible length`() {
        val (name, _) = Dial.device(description.replace("Living room &amp; den (eutube)", "A\u0007B" + "x".repeat(200)), "http://192.168.1.20/apps/")!!
        assertEquals(Dial.MAX_NAME, name.length)
        assertTrue(name.startsWith("ABx"))
    }

    private fun state(state: String, extra: String = "") = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<service xmlns=\"urn:dial-multiscreen-org:schemas:dial\" dialVer=\"1.7\">\n" +
        "  <name>YouTube</name>\n  <options allowStop=\"false\"/>\n  <state>$state</state>\n$extra</service>"

    @Test fun `SmartTube's app state names no screen`() {
        val app = Dial.app(state("stopped"))!!
        assertFalse(app.running); assertNull(app.screenId)
        assertTrue(Dial.app(state("running"))!!.running)
    }

    @Test fun `a TV running YouTube's own app names its screen`() {
        val app = Dial.app(state("running", "  <additionalData>\n    <screenId>abc_DEF-123</screenId>\n    <theme>cl</theme>\n  </additionalData>\n"))!!
        assertEquals("abc_DEF-123", app.screenId)
    }

    @Test fun `a screen id that is not one is not taken`() {
        assertNull(Dial.app(state("running", "<additionalData><screenId>a b&amp;c=d</screenId></additionalData>"))!!.screenId)
    }

    @Test fun `another app's state, or something else, is not YouTube's`() {
        assertNull(Dial.app(state("running").replace("<name>YouTube</name>", "<name>Netflix</name>")))
        assertNull(Dial.app("<html><body>router</body></html>"))
        assertNull(Dial.app(""))
    }

    @Test fun `the launch carries the code and nothing of the phone`() {
        assertEquals("pairingCode=1f2e-3d&theme=cl", Dial.launchBody("1f2e-3d"))
    }

    // ── which screen a found TV is: the whole path against a fake TV and a fake lounge ──

    /** A TV as SmartTube's DialServer is: serves the state, takes a launch with a pairing code, which reaches the lounge after [slow] asks. */
    private inner class Tv(val namesScreen: String? = null, val running: Boolean = false, val has: Boolean = true, val accepts: Boolean = true) : LocalAsk {
        val asked = ArrayList<String>()
        var launchedWith: String? = null
        override fun get(url: String): LocalAsk.Reply {
            asked += "GET $url"
            if (!has) return LocalAsk.Reply(404, "")
            return LocalAsk.Reply(200, state(if (running || launchedWith != null) "running" else "stopped", namesScreen?.let { "<additionalData><screenId>$it</screenId></additionalData>" }.orEmpty()))
        }
        override fun post(url: String, body: String): LocalAsk.Reply {
            asked += "POST $url"
            if (!accepts) return LocalAsk.Reply(503, "")
            launchedWith = body.substringAfter("pairingCode=").substringBefore("&")
            return LocalAsk.Reply(201, "")
        }
    }

    private class Lounge(val tv: () -> String?, val screenId: String = "screen-1", val slow: Int = 0) {
        val asked = ArrayList<String>()
        private var asks = 0
        fun post(url: String, form: Map<String, String>): String {
            asked += url.substringAfterLast('/') + " " + form
            return when (url) {
                LoungeWire.PAIR_URL -> if (form["pairing_code"] == tv() && asks++ >= slow) "{\"screen\":{\"screenId\":\"$screenId\",\"loungeToken\":\"tok\",\"name\":\"\"}}" else throw java.io.IOException("HTTP 404")
                LoungeWire.TOKEN_URL -> if (form["screen_ids"] == screenId) "{\"screens\":[{\"screenId\":\"$screenId\",\"loungeToken\":\"tok\"}]}" else "{\"screens\":[]}"
                else -> throw java.io.IOException("unexpected")
            }
        }
    }

    private val found = FoundTv("uuid:0a1b", "Living room", "http://192.168.1.20:8090/apps/YouTube")
    private val pauses = ArrayList<Long>()
    private fun link(tv: LocalAsk, lounge: Lounge, cancelled: () -> Boolean = { false }) =
        DialLink(tv, lounge::post, { "code-made-here" }, { pauses += it }, cancelled)

    @Test fun `SmartTube on a TV - launched with a code made here, then the lounge says which screen`() {
        val tv = Tv()
        val lounge = Lounge({ tv.launchedWith })
        val device = link(tv, lounge).screen(found)
        assertEquals(RemoteDevice("screen-1", "Living room"), device)
        assertEquals("code-made-here", tv.launchedWith)
        assertEquals(listOf("GET http://192.168.1.20:8090/apps/YouTube", "POST http://192.168.1.20:8090/apps/YouTube"), tv.asked)
        assertEquals(listOf("get_screen {pairing_code=code-made-here}"), lounge.asked)
    }

    @Test fun `the TV needs a moment to register the code - the lounge is asked again, with a pause between`() {
        val tv = Tv()
        val lounge = Lounge({ tv.launchedWith }, slow = 2)
        assertEquals("screen-1", link(tv, lounge).screen(found).id)
        assertEquals(listOf(DialLink.FIRST_PAUSE_MS, DialLink.PAUSE_MS, DialLink.PAUSE_MS), pauses)
    }

    @Test fun `a TV that names its screen is not launched - the lounge is only asked for that screen`() {
        val tv = Tv(namesScreen = "screen-1", running = true)
        val lounge = Lounge({ null })
        assertEquals(RemoteDevice("screen-1", "Living room"), link(tv, lounge).screen(found))
        assertNull(tv.launchedWith)
        assertEquals(listOf("get_lounge_token_batch {screen_ids=screen-1}"), lounge.asked)
    }

    @Test fun `a TV that names its screen but does not show the app is asked to bring it forward`() {
        val tv = Tv(namesScreen = "screen-1")
        assertEquals("screen-1", link(tv, Lounge({ null })).screen(found).id)
        assertEquals("code-made-here", tv.launchedWith)
    }

    @Test fun `a screen the lounge does not know is not taken at the TV's word - the TV is launched instead`() {
        val tv = Tv(namesScreen = "made-up")
        val lounge = Lounge({ tv.launchedWith })
        assertEquals("screen-1", link(tv, lounge).screen(found).id)
        assertEquals("code-made-here", tv.launchedWith)
    }

    @Test fun `a device without a YouTube app says so`() {
        val failed = runCatching { link(Tv(has = false), Lounge({ null })).screen(found) }.exceptionOrNull() as DialLink.Failed
        assertEquals(DialLink.Why.NOT_YOUTUBE, failed.why)
    }

    @Test fun `a TV that will not start the app says so, and the lounge is never asked`() {
        val lounge = Lounge({ null })
        val failed = runCatching { link(Tv(accepts = false), lounge).screen(found) }.exceptionOrNull() as DialLink.Failed
        assertEquals(DialLink.Why.NOT_STARTED, failed.why)
        assertTrue(lounge.asked.isEmpty())
    }

    @Test fun `a TV that is gone says so`() {
        val gone = object : LocalAsk {
            override fun get(url: String): LocalAsk.Reply = throw java.io.IOException("connect timed out")
            override fun post(url: String, body: String): LocalAsk.Reply = throw java.io.IOException("connect timed out")
        }
        val failed = runCatching { link(gone, Lounge({ null })).screen(found) }.exceptionOrNull() as DialLink.Failed
        assertEquals(DialLink.Why.NO_ANSWER, failed.why)
    }

    @Test fun `the lounge never linking ends after a fixed number of tries`() {
        val tv = Tv()
        val lounge = Lounge({ "another code" })
        val failed = runCatching { link(tv, lounge).screen(found) }.exceptionOrNull() as DialLink.Failed
        assertEquals(DialLink.Why.NOT_LINKED, failed.why)
        assertEquals("HTTP 404", failed.said)
        assertEquals(DialLink.TRIES, lounge.asked.size)
        assertEquals("the code is handed over a second time, once", 2, tv.asked.count { it.startsWith("POST") })
        assertTrue("a TV that starts YouTube cold has half a minute", pauses.sum() >= 30_000)
    }

    @Test fun `a phone that cannot reach YouTube says that, not that the TV failed`() {
        val tv = Tv()
        val failed = runCatching { DialLink(tv, { _, _ -> throw java.io.IOException("Unable to resolve host") }, { "c" }, { }).screen(found) }.exceptionOrNull() as DialLink.Failed
        assertEquals(DialLink.Why.NO_YOUTUBE, failed.why)
    }

    @Test fun `a TV that names its screen only once YouTube has started is linked by that`() {
        val tv = object : LocalAsk {
            var asks = 0
            override fun get(url: String) = LocalAsk.Reply(200, if (asks++ < 9) state("stopped") else state("running", "<additionalData><screenId>screen-1</screenId></additionalData>"))
            override fun post(url: String, body: String) = LocalAsk.Reply(201, "")
        }
        assertEquals("screen-1", link(tv, Lounge({ "never" })).screen(found).id)
    }

    @Test fun `given up, it stops asking`() {
        val tv = Tv()
        val lounge = Lounge({ "another code" })
        var stop = false
        val failed = runCatching { DialLink(tv, lounge::post, { "c" }, { stop = true }, { stop }).screen(found) }.exceptionOrNull() as DialLink.Failed
        assertEquals(DialLink.Why.NOT_LINKED, failed.why)
        assertTrue(lounge.asked.isEmpty())
    }

    // ── one TV that answers twice: its built-in cast receiver, and SmartTube or eutube on it (2026-12-21) ──

    /** An Android TV: at :8008 the TV's own receiver, which takes a launch and never says a screen; at :8090 SmartTube, when [app]. */
    private inner class AndroidTv(val app: Boolean = true, val appRegisters: Boolean = true) : LocalAsk {
        val asked = ArrayList<String>()
        var code: String? = null
        override fun get(url: String): LocalAsk.Reply { asked += "GET $url"; return if (":8090" in url && !app) throw java.io.IOException("refused") else LocalAsk.Reply(200, state("running")) }
        override fun post(url: String, body: String): LocalAsk.Reply {
            asked += "POST $url"
            if (":8090" in url) { if (!app) throw java.io.IOException("refused"); if (appRegisters) code = body.substringAfter("pairingCode=").substringBefore("&") }
            return LocalAsk.Reply(201, "")
        }
    }
    private val receiver = FoundTv("uuid:cast", "Living room", "http://192.168.1.20:8008/apps/YouTube")
    private val smarttube = FoundTv("uuid:st", "Living room (SmartTube)", "http://192.168.1.20:8090/apps/YouTube", sure = true)
    private var codes = 0
    private fun linkEach(tv: LocalAsk, lounge: Lounge) = DialLink(tv, lounge::post, { "code-" + ++codes }, { pauses += it })

    @Test fun `a TV that answers for itself and for SmartTube is one row, and SmartTube is the one asked`() {
        val one = Dial.oneEach(listOf(receiver, smarttube, FoundTv("uuid:bed", "Bedroom", "http://192.168.1.21:8008/apps/YouTube")))
        assertEquals(listOf("uuid:st", "uuid:bed"), one.map { it.usn })
        assertEquals(listOf("http://192.168.1.20:8008/apps/YouTube"), one[0].also)
        assertEquals("the same whichever answered first", one[0], Dial.oneEach(listOf(smarttube, receiver))[0])
        val tv = AndroidTv()
        assertEquals(RemoteDevice("screen-1", "Living room (SmartTube)"), linkEach(tv, Lounge({ tv.code })).screen(one[0]))
        assertTrue("the TV's own receiver is left alone: launching it would put another app in front", tv.asked.none { ":8008" in it })
    }

    @Test fun `the TV's own receiver takes the launch and never links - said after the whole wait, not before`() {
        val tv = AndroidTv(app = false)
        val lounge = Lounge({ tv.code })
        val failed = runCatching { linkEach(tv, lounge).screen(receiver) }.exceptionOrNull() as DialLink.Failed
        assertEquals(DialLink.Why.NOT_LINKED, failed.why); assertEquals(DialLink.TRIES, lounge.asked.size)
    }

    @Test fun `an app that does not link in a short while gives way to the TV's other one, each with a code of its own`() {
        val tv = AndroidTv(appRegisters = false)
        val lounge = Lounge({ "code-2" })                 // the lounge comes to know the second program's code
        assertEquals("screen-1", linkEach(tv, lounge).screen(Dial.oneEach(listOf(receiver, smarttube))[0]).id)
        assertEquals(DialLink.QUICK_TRIES + 1, lounge.asked.size)
        assertEquals(listOf("POST http://192.168.1.20:8090/apps/YouTube", "POST http://192.168.1.20:8008/apps/YouTube"), tv.asked.filter { it.startsWith("POST") })
    }

    @Test fun `an app that is gone gives way too, and when neither links the one that got furthest is said`() {
        val tv = AndroidTv(app = false)
        val failed = runCatching { linkEach(tv, Lounge({ "never" })).screen(Dial.oneEach(listOf(receiver, smarttube))[0]) }.exceptionOrNull() as DialLink.Failed
        assertEquals(DialLink.Why.NOT_LINKED, failed.why)
    }

    @Test fun `what answers is known for SmartTube by its maker, or by naming its screen`() {
        fun described(maker: String, extra: String = "") = Dial.describe(object : LocalAsk {
            override fun get(url: String) = if (url.endsWith("/dd.xml")) LocalAsk.Reply(200, description.replace("SmartTube", maker), "http://192.168.1.20:8090/apps/") else LocalAsk.Reply(200, state("stopped", extra))
            override fun post(url: String, body: String): LocalAsk.Reply = throw java.io.IOException()
        }, Dial.answer(answer)!!, "192.168.1.20")!!
        assertTrue(described("SmartTube").sure); assertFalse(described("Google Inc.").sure)
        assertTrue(described("Sony", "<additionalData><screenId>abc</screenId></additionalData>").sure)
    }

    // ── the look: what is sent, when, and to whom, with no network ──

    /** A network with a clock of its own: [reply] gets every packet sent and may put an answer on its way. */
    private class Air(val reply: Air.(to: String) -> Unit) : DialAir {
        var clock = 0L
        val sent = ArrayList<Pair<Long, String>>()
        val coming = ArrayDeque<Pair<String, String>>()
        override fun send(text: String, to: String) { assertEquals(Dial.search(), text); sent += clock to to; reply(to) }
        override fun hear(ms: Int): Pair<String, String>? = if (coming.isEmpty()) { clock += ms; null } else { clock += 1; coming.removeFirst() }
    }
    private fun look(air: Air, sweep: List<String> = emptyList()): List<Pair<String, String>> {
        val heard = ArrayList<Pair<String, String>>()
        DialLook(air, { air.clock }, sweep, { true }, { heard.isNotEmpty() }) { a, from -> heard += a.usn to from }.run()
        return heard
    }
    private val home = Dial.neighbours("192.168.1.7", 24)

    @Test fun `a TV that misses the first questions hears a later one, and is told of once`() {
        var asked = 0
        val heard = look(Air { to -> if (to == Dial.GROUP && ++asked >= 4) { coming += answer to "192.168.1.20" } }, home)
        assertEquals(listOf("uuid:0a1b2c3d-0000-4000-8000-00000000abcd" to "192.168.1.20"), heard)
        assertEquals(5, asked)
    }

    @Test fun `where the router keeps the question to all from the TV, the TV is asked by its own address`() {
        val air = Air { to -> if (to == "192.168.1.20") coming += answer to to }
        assertEquals("192.168.1.20", look(air, home).single().second)
        assertTrue(air.sent.filter { it.second != Dial.GROUP }.all { it.first >= DialLook.SWEEP_AFTER_MS })
        assertEquals(home.size, air.sent.count { it.second != Dial.GROUP })
    }

    @Test fun `a TV found by the question to all - nobody else is asked`() {
        val air = Air { to -> if (to == Dial.GROUP) coming += answer to "192.168.1.20" }
        look(air, home)
        assertTrue(air.sent.all { it.second == Dial.GROUP })
    }

    @Test fun `only a home's own addresses are asked one by one, never this phone's or a large network's`() {
        assertEquals(253, home.size)
        assertFalse("192.168.1.7" in home || "192.168.1.0" in home || "192.168.1.255" in home)
        assertEquals(listOf("10.0.0.65"), Dial.neighbours("10.0.0.66", 30))
        assertTrue(Dial.neighbours("10.0.0.66", 16).isEmpty())
        assertTrue(Dial.neighbours("10.0.0.66", 23).isEmpty())
        assertTrue(Dial.neighbours("8.8.8.8", 24).isEmpty())
    }

    /** A TV on a cable and on Wi-Fi: it writes the cable's address, and only the Wi-Fi's can be reached from here. */
    private inner class TwoAddresses(val reachable: String) : LocalAsk {
        val asked = ArrayList<String>()
        override fun get(url: String): LocalAsk.Reply {
            asked += url
            if (Dial.authority(url) != reachable) throw java.io.IOException("connect timed out")
            return if (url.endsWith("/dd.xml")) LocalAsk.Reply(200, description, "http://192.168.1.20:8090/apps/") else LocalAsk.Reply(200, state("stopped"))
        }
        override fun post(url: String, body: String): LocalAsk.Reply = throw java.io.IOException()
    }

    @Test fun `a TV that names an address this phone cannot reach is asked where its answer came from`() {
        val tv = Dial.describe(TwoAddresses("192.168.1.31:8090"), Dial.answer(answer)!!, "192.168.1.31")!!
        assertEquals("http://192.168.1.31:8090/apps/YouTube", tv.appUrl)
        assertEquals("Living room & den (eutube)", tv.name)
    }

    @Test fun `a TV that names the address it has is asked there and nowhere else`() {
        val ask = TwoAddresses("192.168.1.20:8090")
        assertEquals("http://192.168.1.20:8090/apps/YouTube", Dial.describe(ask, Dial.answer(answer)!!, "192.168.1.31")!!.appUrl)
        assertTrue(ask.asked.all { "192.168.1.20:8090" in it })
    }

    @Test fun `an answer from outside the local network moves nothing`() {
        val ask = TwoAddresses("8.8.8.8:8090")
        assertNull(Dial.describe(ask, Dial.answer(answer)!!, "8.8.8.8"))
        assertTrue(ask.asked.none { "8.8.8.8" in it })
    }

    @Test fun `an app address that is not local is never asked`() {
        val tv = Tv()
        val failed = runCatching { link(tv, Lounge({ null })).screen(found.copy(appUrl = "http://tv.example/apps/YouTube")) }.exceptionOrNull() as DialLink.Failed
        assertEquals(DialLink.Why.NO_ANSWER, failed.why)
        assertTrue(tv.asked.isEmpty())
    }
}

/** The remote's rules for TVs found on the network: one tap, remembered, offered first next time. */
class FoundTvTest {
    private val transport = FakeTransport()
    private val store = FakeStore()
    private fun model() = RemoteModel(transport, store, { 0L }) { }
    private val living = FoundTv("uuid:living", "Living room", "http://192.168.1.20:8090/apps/YouTube")
    private val bedroom = FoundTv("uuid:bedroom", "Bedroom", "http://192.168.1.21:8090/apps/YouTube")
    private val video = card("v1", "A video")

    @Test fun `found TVs are offered by name, one tap links and connects`() {
        val model = model()
        model.looking(); model.found(listOf(living, bedroom)); model.looked()
        assertEquals(listOf("Living room", "Bedroom"), model.ui.tvs.map { it.name })
        model.choose(model.ui.tvs[0])
        assertEquals(Link.PAIRING, model.ui.link)
        assertEquals("Living room", model.ui.linkingFound)
        transport.findings[0].onResult(RemoteDevice("screen-1", "Living room"))
        assertEquals(Link.CONNECTING, model.ui.link)
        assertEquals("screen-1", transport.sessions[0].device.id)
        transport.sessions[0].onEvent(RemoteEvent.Connected)
        assertTrue(model.ui.connected)
        assertEquals(listOf(RemoteDevice("screen-1", "Living room")), model.ui.devices)
    }

    @Test fun `a TV linked once is offered first next time, and is one row, not two`() {
        model().apply { found(listOf(bedroom, living)); linkFound(living) }
        transport.findings[0].onResult(RemoteDevice("screen-1", "Living room"))
        val again = model()                                  // the app started again: only the store is left
        assertEquals(listOf("Living room"), again.ui.tvs.map { it.name })
        assertNull(again.ui.tvs[0].found)
        again.found(listOf(bedroom, living)); again.looked()
        assertEquals(listOf("Living room", "Bedroom"), again.ui.tvs.map { it.name })
        assertEquals(living, again.ui.tvs[0].found)
        assertEquals("screen-1", again.ui.tvs[0].device!!.id)
    }

    @Test fun `a remembered TV that answers here is asked here again, and keeps the name it was given`() {
        val model = model().apply { linkFound(living) }
        transport.findings[0].onResult(RemoteDevice("screen-1", "Living room"))
        model.rename(model.ui.devices[0], "Big screen")
        model.disconnect()
        model.found(listOf(living)); model.looked()
        model.choose(model.ui.tvs[0])
        assertEquals(2, transport.findings.size)
        // The service knows the TV's screen by a new id since: still the same TV, the same name, one row.
        transport.findings[1].onResult(RemoteDevice("screen-2", "Living room"))
        assertEquals(listOf(RemoteDevice("screen-2", "Big screen")), model.ui.devices)
        assertEquals("screen-2", transport.sessions.last().device.id)
        assertEquals(1, model.ui.tvs.size)
    }

    @Test fun `a remembered TV that did not answer here is reached as it was linked`() {
        val model = model().apply { linkFound(living) }
        transport.findings[0].onResult(RemoteDevice("screen-1", "Living room"))
        model.disconnect()
        model.found(emptyList()); model.looked()
        model.choose(model.ui.tvs[0])
        assertEquals(1, transport.findings.size)
        assertEquals(2, transport.sessions.size)
    }

    @Test fun `a video waiting and exactly one TV found - it goes there without a tap`() {
        val model = model()
        assertFalse(model.playOn(video))
        model.looking(); model.found(listOf(living))
        assertTrue(transport.findings.isEmpty())             // not before the look is over: a second TV may still answer
        model.looked()
        assertEquals(living, transport.findings.single().tv)
        transport.findings[0].onResult(RemoteDevice("screen-1", "Living room"))
        transport.sessions[0].onEvent(RemoteEvent.Connected)
        assertEquals(listOf<RemoteCommand>(RemoteCommand.PlayNow("v1")), transport.sent)
    }

    @Test fun `a video waiting and two TVs found - the person chooses`() {
        val model = model()
        model.playOn(video)
        model.found(listOf(living, bedroom)); model.looked()
        assertTrue(transport.findings.isEmpty())
        assertEquals(Link.OFF, model.ui.link)
        model.choose(model.ui.tvs[1])
        assertEquals(bedroom, transport.findings.single().tv)
    }

    @Test fun `nothing waiting - a found TV is never linked by itself`() {
        val model = model()
        model.found(listOf(living)); model.looked()
        assertTrue(transport.findings.isEmpty())
    }

    @Test fun `a found TV that cannot be linked says why, and Try again asks it again`() {
        val model = model()
        model.found(listOf(living)); model.looked()
        model.choose(model.ui.tvs[0])
        transport.findings[0].onError("the TV did not answer")
        assertEquals(Link.FAILED, model.ui.link)
        assertEquals("the TV did not answer", model.ui.error)
        assertEquals("Living room", model.ui.linkingFound)
        assertTrue(model.ui.devices.isEmpty())
        model.retry()
        assertEquals(2, transport.findings.size)
    }

    @Test fun `choosing another TV drops the answer of the first`() {
        val model = model()
        model.found(listOf(living, bedroom)); model.looked()
        model.choose(model.ui.tvs[0]); model.choose(model.ui.tvs[1])
        assertTrue(transport.findings[0].cancelled)
        transport.findings[0].onResult(RemoteDevice("screen-1", "Living room"))
        assertTrue(model.ui.devices.isEmpty())
    }

    @Test fun `a forgotten TV is a TV never linked again, and undo brings it back as it was`() {
        val model = model().apply { found(listOf(living)); linkFound(living) }
        transport.findings[0].onResult(RemoteDevice("screen-1", "Living room"))
        val device = model.ui.devices[0]
        model.forget(device)
        assertNull(model.ui.tvs.single().device)
        assertTrue(model().ui.foundIds.isEmpty())
        model.putBack(device, 0)
        assertEquals(device, model.ui.tvs.single().device)
        assertEquals(living, model.ui.tvs.single().found)
    }

    @Test fun `no local network - nothing is found and it is said so`() {
        val model = model()
        model.looking(); model.looked(onLocalNetwork = false)
        assertFalse(model.ui.onLocalNetwork)
        assertTrue(model.ui.looked)
        assertTrue(model.ui.tvs.isEmpty())
    }

    @Test fun `leaving the screen forgets what answered, not what was linked`() {
        val model = model().apply { found(listOf(living, bedroom)); linkFound(living) }
        transport.findings[0].onResult(RemoteDevice("screen-1", "Living room"))
        model.stoppedLooking()
        assertEquals(listOf("Living room"), model.ui.tvs.map { it.name })
        assertFalse(model.ui.looked)
    }

    @Test fun `a thing from the person's own sources is never sent to a TV found this way`() {
        val model = model()
        val own = Card(videoId = "s1", title = "Episode", mediaUrl = "https://example.org/a.mp3", fromSource = true)
        assertFalse(model.playOn(own))
        model.found(listOf(living)); model.looked()
        assertTrue(transport.findings.isEmpty())
    }
}
