package com.eumeter.eutube.carrier

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MapStore(val held: MutableMap<String, String> = HashMap()) : CarrierStore {
    override fun read(key: String): String? = held[key]
    override fun write(key: String, text: String) { held[key] = text }
}

/** A TV and a phone joined in memory: each end's lines wait in a list until the test delivers them, so a test can read, change, drop or repeat any of them. */
class Bench(val tvStore: MapStore = MapStore(), val phoneStore: MapStore = MapStore()) {
    var clock = 0L
    var pairingOpen = true
    var answer: Boolean? = true                 // what the person at the TV presses; null = nothing yet
    var decide: ((Boolean) -> Unit)? = null
    val tvCodes = ArrayList<String>()
    val commands = java.util.concurrent.CopyOnWriteArrayList<CarrierCommand>()   // read by a test while the socket's thread adds (CarrierTransportTest)
    val events = ArrayList<String>()
    val host = object : CarrierScreen.Host {
        override fun pairingOpen() = pairingOpen
        override fun showCode(code: String, remoteName: String, decide: (Boolean) -> Unit) { tvCodes += code; events += "code for $remoteName"; this@Bench.decide = decide; answer?.let { decide(it) } }
        override fun codeDone(paired: Paired?) { events += if (paired != null) "paired ${paired.name}" else "pairing over" }
        override fun joined(session: CarrierScreen.Session) { events += "joined ${session.remote!!.name}" }
        override fun left(session: CarrierScreen.Session) { events += "left" }
        override fun command(session: CarrierScreen.Session, command: CarrierCommand) { commands += command }
    }
    val screen = CarrierScreen(CarrierIdentity(tvStore, "id"), CarrierBook(tvStore, "remotes"), { clock }, { "Living room" }, host)
    val remote = CarrierRemote(CarrierIdentity(phoneStore, "id"), { "Pixel" })

    inner class Wire {
        val toTv = ArrayList<String>()
        val toPhone = ArrayList<String>()
        var tvClosed = false
        var phoneOver = false
        val phoneCodes = ArrayList<String>()
        var opened: Paired? = null
        val reports = ArrayList<CarrierReport>()
        val session = screen.session({ toPhone += it }, { tvClosed = true })
        val link = remote.link({ toTv += it }, object : CarrierRemote.Events {
            override fun code(code: String) { phoneCodes += code }
            override fun opened(screen: Paired) { opened = screen }
            override fun report(report: CarrierReport) { reports += report }
        })
        /** Deliver everything waiting, both ways, until nothing waits. */
        fun pump() {
            while (toTv.isNotEmpty() || toPhone.isNotEmpty()) {
                if (toTv.isNotEmpty()) { val l = toTv.removeAt(0); if (!tvClosed && !session.line(l)) tvClosed = true }
                if (toPhone.isNotEmpty()) { val l = toPhone.removeAt(0); if (!phoneOver && !link.line(l)) phoneOver = true }
            }
        }
    }

    /** A first link, with the person saying yes at both ends. */
    fun paired(): Wire = Wire().also { w -> w.link.pair(); w.pump(); w.link.confirm(); w.pump() }
    /** A later session with the screen paired before. */
    fun session(tv: Paired): Wire = Wire().also { w -> w.link.open(tv); w.pump() }
}

class CarrierPairingTest {
    @Test fun bothScreensShowTheSameCodeAndBothEndsKeepTheOthersKey() {
        val b = Bench()
        val w = b.paired()
        assertEquals(1, b.tvCodes.size)
        assertEquals(b.tvCodes, w.phoneCodes)
        assertTrue(Regex("\\d{3} \\d{3}").matches(b.tvCodes[0]))
        assertEquals("Living room", w.opened!!.name)
        assertEquals("Pixel", b.screen.book.list.single().name)
        assertEquals(listOf("code for Pixel", "paired Pixel", "joined Pixel"), b.events)
        assertFalse(w.tvClosed)
    }

    @Test fun nothingIsKeptUntilThePersonAtTheTvAllows() {
        val b = Bench().apply { answer = null }
        val w = b.paired()
        assertTrue(b.screen.book.list.isEmpty())
        assertNull(w.opened)
        b.decide!!(true); w.pump()
        assertNotNull(w.opened)
        assertEquals(1, b.screen.book.list.size)
    }

    @Test fun nothingIsKeptUntilThePersonAtThePhoneConfirms() {
        val b = Bench()
        val w = b.Wire().also { it.link.pair(); it.pump() }
        assertEquals(1, w.phoneCodes.size)
        assertTrue(b.screen.book.list.isEmpty())           // allowed at the TV, but the phone has not proved its key
        assertNull(w.opened)
        w.link.confirm(); w.pump()
        assertEquals(1, b.screen.book.list.size)
    }

    @Test fun refusingAtTheTvEndsItAndKeepsNothing() {
        val b = Bench().apply { answer = false }
        val w = b.paired()
        assertTrue(w.tvClosed)
        assertTrue(b.screen.book.list.isEmpty())
        assertNull(w.opened)
        assertTrue("pairing over" in b.events)
    }

    @Test fun pairingIsNotAnsweredUnlessThePairingScreenIsOpen() {
        val b = Bench().apply { pairingOpen = false }
        val w = b.paired()
        assertTrue(w.tvClosed)
        assertTrue(b.tvCodes.isEmpty())
        assertTrue(w.toPhone.isEmpty())
    }

    @Test fun onlyOnePairingAtATime() {
        val b = Bench().apply { answer = null }
        val first = b.Wire().also { it.link.pair(); it.pump() }
        val second = b.Wire().also { it.link.pair(); it.pump() }
        assertFalse(first.tvClosed)
        assertTrue(second.tvClosed)
    }

    /** Someone between the two, with keys of their own toward each side: the codes differ, so the person does not confirm. */
    @Test fun someoneInTheMiddleIsSeenInTheCodes() {
        val b = Bench().apply { answer = null }
        val mallory = CarrierRemote(CarrierIdentity(MapStore(), "id"), { "Pixel" })
        val fakeTv = CarrierScreen(CarrierIdentity(MapStore(), "id"), CarrierBook(MapStore(), "r"), { 0L }, { "Living room" }, object : CarrierScreen.Host {
            override fun pairingOpen() = true
            override fun showCode(code: String, remoteName: String, decide: (Boolean) -> Unit) { decide(true) }
            override fun codeDone(paired: Paired?) {}
            override fun joined(session: CarrierScreen.Session) {}
            override fun left(session: CarrierScreen.Session) {}
            override fun command(session: CarrierScreen.Session, command: CarrierCommand) {}
        })
        // phone ↔ fake TV
        val toFake = ArrayList<String>(); val toPhone = ArrayList<String>(); val phoneCodes = ArrayList<String>()
        val fakeSession = fakeTv.session({ toPhone += it }, {})
        val phoneLink = b.remote.link({ toFake += it }, object : CarrierRemote.Events {
            override fun code(code: String) { phoneCodes += code }
            override fun opened(screen: Paired) {}
            override fun report(report: CarrierReport) {}
        })
        phoneLink.pair()
        while (toFake.isNotEmpty() || toPhone.isNotEmpty()) { if (toFake.isNotEmpty()) fakeSession.line(toFake.removeAt(0)); if (toPhone.isNotEmpty()) phoneLink.line(toPhone.removeAt(0)) }
        // mallory ↔ real TV
        val toTv = ArrayList<String>(); val toMallory = ArrayList<String>()
        val realSession = b.screen.session({ toMallory += it }, {})
        val malloryLink = mallory.link({ toTv += it }, object : CarrierRemote.Events {
            override fun code(code: String) {}
            override fun opened(screen: Paired) {}
            override fun report(report: CarrierReport) {}
        })
        malloryLink.pair()
        while (toTv.isNotEmpty() || toMallory.isNotEmpty()) { if (toTv.isNotEmpty()) realSession.line(toTv.removeAt(0)); if (toMallory.isNotEmpty()) malloryLink.line(toMallory.removeAt(0)) }
        assertEquals(1, phoneCodes.size); assertEquals(1, b.tvCodes.size)
        assertNotEquals(phoneCodes[0], b.tvCodes[0])
    }

    @Test fun aRevealThatDoesNotMatchTheCommitmentIsTheEnd() {
        val b = Bench()
        val w = b.Wire()
        w.link.pair()
        w.session.line(w.toTv.removeAt(0))                  // pair1
        w.link.line(w.toPhone.removeAt(0))                  // pair2 → the phone answers pair3
        val pair3 = w.toTv.removeAt(0).split(' ')
        val otherKey = CarrierCrypto.hex(CarrierCrypto.newPair().public.encoded)
        assertFalse(w.session.line("pair3 $otherKey ${pair3[2]}"))
        assertTrue(b.tvCodes.isEmpty())
    }

    @Test fun pairingsLeftUnfinishedCloseTheGateForAWhile() {
        val b = Bench().apply { answer = false }
        repeat(PairGate.FREE) { assertEquals(1 + it, b.also { x -> x.paired() }.tvCodes.size) }
        assertFalse(b.screen.gate.open())
        b.answer = true
        assertTrue(b.paired().tvClosed)                     // not even a code
        assertEquals(PairGate.FREE, b.tvCodes.size)
        b.clock += PairGate.FIRST_WAIT_MS
        assertNotNull(b.paired().opened)
        assertTrue(b.screen.gate.open())
    }

    @Test fun theWaitDoublesAndIsCapped() {
        var now = 0L
        val gate = PairGate { now }
        repeat(PairGate.FREE) { gate.failed() }
        assertEquals(PairGate.FIRST_WAIT_MS, gate.waitMs())
        gate.failed()
        assertEquals(2 * PairGate.FIRST_WAIT_MS, gate.waitMs())
        repeat(30) { gate.failed() }
        assertEquals(PairGate.MAX_WAIT_MS, gate.waitMs())
        now += PairGate.MAX_WAIT_MS
        assertTrue(gate.open())
        gate.succeeded(); gate.failed()
        assertTrue(gate.open())
    }
}

class CarrierSessionTest {
    private val play = CarrierCommand.Play("hWKr20RnVM0", null, "A video", 5_000)

    @Test fun aPairedRemoteOpensASessionAndIsHeard() {
        val b = Bench()
        val tv = b.paired().opened!!
        val w = b.session(tv)
        assertEquals(tv, w.opened)
        assertTrue(w.link.send(play)); assertTrue(w.link.send(CarrierCommand.Play(null, "https://media.example/a.mp4", "Mine")))
        w.pump()
        assertEquals(listOf(play, CarrierCommand.Play(null, "https://media.example/a.mp4", "Mine")), b.commands)
        w.session.report(CarrierReport.Now("hWKr20RnVM0", null, "A video", 1, 6_000, 60_000)); w.pump()
        assertEquals(listOf<CarrierReport>(CarrierReport.Now("hWKr20RnVM0", null, "A video", 1, 6_000, 60_000)), w.reports)
    }

    @Test fun keysAndPairedDevicesSurviveARestart() {
        val b = Bench()
        val tv = b.paired().opened!!
        val again = Bench(b.tvStore, b.phoneStore)
        assertNotNull(again.session(tv).opened)
    }

    @Test fun aStrangerGetsTheSameGreetingAndThenNothing() {
        val b = Bench()
        val tv = b.paired().opened!!
        val known = b.session(tv)
        val stranger = Bench(b.tvStore, MapStore())          // the same TV, a phone it never met
        val w = stranger.Wire()
        w.link.open(tv)
        w.session.line(w.toTv.removeAt(0))
        val greeting = w.toPhone.single().split(' ')
        assertEquals(listOf("hi", 3), listOf(greeting[0], greeting.size))   // the shape a known remote gets
        assertFalse(known.tvClosed)
        w.pump()
        assertTrue(w.tvClosed)
        assertNull(w.opened)
        assertTrue(stranger.commands.isEmpty())
    }

    @Test fun aRemoteTurnedAwayIsAStrangerAgain() {
        val b = Bench()
        val tv = b.paired().opened!!
        val w = b.session(tv)
        b.screen.book.remove(b.screen.book.list.single().id)
        w.link.send(play); w.pump()                          // the open session is not heard any more
        assertTrue(b.commands.isEmpty()); assertTrue(w.tvClosed)
        assertNull(b.session(tv).opened)
    }

    @Test fun aChangedFrameEndsTheSession() {
        val b = Bench(); val w = b.session(b.paired().opened!!)
        w.link.send(play)
        val line = w.toTv.removeAt(0)
        val flipped = line.dropLast(1) + (if (line.last() == '0') '1' else '0')
        assertFalse(w.session.line(flipped))
        assertTrue(b.commands.isEmpty()); assertTrue(w.tvClosed)
    }

    @Test fun aRepeatedFrameEndsTheSession() {
        val b = Bench(); val w = b.session(b.paired().opened!!)
        w.link.send(CarrierCommand.Pause)
        val line = w.toTv.removeAt(0)
        assertTrue(w.session.line(line))
        assertFalse(w.session.line(line))
        assertEquals(1, b.commands.size)
    }

    @Test fun framesOutOfOrderEndTheSession() {
        val b = Bench(); val w = b.session(b.paired().opened!!)
        w.link.send(CarrierCommand.Pause); w.link.send(CarrierCommand.Resume)
        assertFalse(w.session.line(w.toTv[1]))
        assertTrue(b.commands.isEmpty())
    }

    @Test fun aFrameRecordedFromOneSessionOpensNothingInAnother() {
        val b = Bench(); val tv = b.paired().opened!!
        val first = b.session(tv)
        first.link.send(play)
        val recorded = first.toTv.removeAt(0)
        val second = b.session(tv)
        assertFalse(second.session.line(recorded))
        assertTrue(b.commands.isEmpty())
    }

    @Test fun aRecordedGreetingCannotBeReplayedIntoASession() {
        val b = Bench(); val tv = b.paired().opened!!
        val w = b.Wire()
        w.link.open(tv)
        val hi = w.toTv.removeAt(0)
        w.session.line(hi); w.link.line(w.toPhone.removeAt(0))
        val hello = w.toTv.removeAt(0)                        // the phone's first sealed frame
        val replay = b.Wire()
        assertTrue(replay.session.line(hi))                   // answered, as every greeting is
        assertFalse(replay.session.line(hello))               // but the TV's half of the keys is new
    }

    @Test fun anOversizedLineEndsTheSession() {
        val b = Bench(); val w = b.session(b.paired().opened!!)
        assertFalse(w.session.line("s " + "a".repeat(CarrierWire.MAX_LINE)))
    }

    @Test fun plainTextAfterTheGreetingEndsTheSession() {
        val b = Bench(); val w = b.session(b.paired().opened!!)
        assertFalse(w.session.line("t=pause"))
        assertTrue(b.commands.isEmpty())
    }

    @Test fun garbageAtTheStartEndsItWithoutAWord() {
        val b = Bench()
        for (line in listOf("", "GET / HTTP/1.1", "hi", "hi a b c", "pair1 zz name", "pair3 00 00", "s 00")) {
            val w = b.Wire()
            assertFalse(line, w.session.line(line))
            assertTrue(line, w.toPhone.isEmpty())
        }
    }

    @Test fun somethingSealedButOutsideTheVocabularyEndsTheSession() {
        val b = Bench(); val tv = b.paired().opened!!
        // A remote that holds real keys but says something else: built from the phone's own store.
        val w = b.Wire()
        w.link.open(tv); w.pump()
        val box = CarrierCrypto::class                         // (the link's box is private: say it through a second, raw link instead)
        assertNotNull(box)
        val raw = b.Wire()
        val id = CarrierIdentity(b.phoneStore, "id")
        val eph = CarrierCrypto.newPair(); val nonce = CarrierCrypto.randomBytes(16)
        raw.session.line("hi ${CarrierCrypto.fingerprint(id.pub)} ${CarrierCrypto.hex(eph.public.encoded)} ${CarrierCrypto.hex(nonce)}")
        val hi = raw.toPhone.removeAt(0).split(' ')
        val sealer = CarrierCrypto.session(true, eph.private, CarrierCrypto.unhex(hi[1])!!, id.private, tv.pub, nonce, CarrierCrypto.unhex(hi[2])!!)
        assertTrue(raw.session.line("s " + sealer.seal("t=hello")))
        assertFalse(raw.session.line("s " + sealer.seal("t=run&cmd=ls")))
        assertTrue(b.commands.isEmpty())
    }

    @Test fun theScreenSayingGoodbyeEndsTheLink() {
        val b = Bench(); val w = b.session(b.paired().opened!!)
        w.session.dismiss(); w.pump()
        assertEquals(listOf<CarrierReport>(CarrierReport.Bye), w.reports)
        assertTrue(w.phoneOver); assertTrue(w.tvClosed)
        assertFalse(w.link.send(play))
        assertTrue("left" in b.events)
    }

    @Test fun nothingIsSentBeforeTheSessionIsOpen() {
        val b = Bench()
        val w = b.Wire()
        assertFalse(w.link.send(play))
        w.session.report(CarrierReport.Volume(5))
        assertTrue(w.toTv.isEmpty()); assertTrue(w.toPhone.isEmpty())
    }
}

class CarrierWireTest {
    private fun round(c: CarrierCommand) = assertEquals(c, CarrierWire.command(CarrierWire.encode(c)))

    @Test fun everyCommandSurvivesTheWire() {
        round(CarrierCommand.Play("hWKr20RnVM0", null, "A & B = C?", 12_345))
        round(CarrierCommand.Play(null, "https://media.example/a%20b.mp4?x=1&y=2#t", "Épisode 2", 0))
        round(CarrierCommand.Queue("hWKr20RnVM0", null, "t"))
        round(CarrierCommand.Queue(null, "http://192.168.1.5:8080/a.m3u8", ""))
        round(CarrierCommand.Resume); round(CarrierCommand.Pause); round(CarrierCommand.Seek(0)); round(CarrierCommand.Next)
        round(CarrierCommand.Previous); round(CarrierCommand.Volume(100)); round(CarrierCommand.Stop); round(CarrierCommand.Ask)
    }

    @Test fun everyReportSurvivesTheWire() {
        for (r in listOf(CarrierReport.Now("hWKr20RnVM0", null, "A video", 1, 5, 10), CarrierReport.Now(null, "https://m.example/a.mp3", "Sound", 2, 0, 0),
            CarrierReport.Now(null, null, "", 0, 0, 0), CarrierReport.Volume(0), CarrierReport.Bye)) assertEquals(r, CarrierWire.report(CarrierWire.encode(r)))
    }

    @Test fun whatIsOutsideTheVocabularyIsNothing() {
        for (text in listOf("", "t=open&app=settings", "t=intent&uri=x", "t=shell&cmd=ls", "t=play", "t=play&id=hWKr20RnVM0&url=https%3A%2F%2Fa.example%2Fa.mp4",
            "t=pause&extra=1", "t=play&id=hWKr20RnVM0&path=%2Fsdcard", "t=vol&v=101", "t=vol&v=-1", "t=vol", "t=seek&pos=-1", "t=seek&pos=abc", "t=seek",
            "t=queue&id=hWKr20RnVM0&pos=5", "t=pause&t=play", "pause", "t=PLAY&id=hWKr20RnVM0", "t=play&id=hWKr20RnVM0&pos=99999999999999")) assertNull(text, CarrierWire.command(text))
    }

    @Test fun onlyWebAddressesAreAddresses() {
        for (bad in listOf("file:///sdcard/a.mp4", "content://media/1", "intent://x#Intent;end", "javascript:alert(1)", "ftp://a.example/a.mp4", "rtsp://a.example/a", "/sdcard/a.mp4",
            "https://", "https:///a.mp4", "https://a.example/a b.mp4", "https://a.example/\u0000", "https://a.example/" + "a".repeat(CarrierWire.MAX_ADDRESS)))
            assertNull(bad, CarrierWire.command(CarrierWire.form(linkedMapOf("t" to "play", "url" to bad, "title" to "x"))))
        assertNotNull(CarrierWire.address("HTTPS://A.example/a.mp4"))
    }

    @Test fun onlyVideoIdsAreVideoIds() {
        for (bad in listOf("", "abc", "hWKr20RnVM0;rm", "../../etc", "a".repeat(21), "hWKr20 RnVM0")) assertNull(bad, CarrierWire.videoId(bad))
        assertEquals("hWKr20RnVM0", CarrierWire.videoId("hWKr20RnVM0"))
    }

    @Test fun titlesAreOneLineOfWordsOfBoundedLength() {
        val c = CarrierWire.command(CarrierWire.form(linkedMapOf("t" to "play", "id" to "hWKr20RnVM0", "title" to "  a\nb\u0007c\t" + "x".repeat(500)))) as CarrierCommand.Play
        assertEquals(CarrierWire.MAX_TITLE, c.title.length)
        assertTrue(c.title.startsWith("abcx"))
    }

    @Test fun aBadReportIsNothing() {
        for (text in listOf("t=now&state=9&pos=0&dur=0", "t=now&state=1&pos=0", "t=now&state=1&pos=0&dur=0&id=a&url=https%3A%2F%2Fa.example", "t=now&state=1&pos=0&dur=0&url=file%3A%2F%2F%2Fa", "t=vol&v=500", "t=else"))
            assertNull(text, CarrierWire.report(text))
    }

    @Test fun hexGoesThereAndBack() {
        val bytes = ByteArray(256) { it.toByte() }
        assertTrue(bytes.contentEquals(CarrierCrypto.unhex(CarrierCrypto.hex(bytes))!!))
        assertNull(CarrierCrypto.unhex("abc")); assertNull(CarrierCrypto.unhex("zz")); assertNull(CarrierCrypto.unhex("AB"))
    }

    @Test fun hkdfMatchesItsPublishedExample() {
        // RFC 5869, test case 1.
        val okm = CarrierCrypto.hkdf(CarrierCrypto.unhex("000102030405060708090a0b0c")!!, ByteArray(22) { 0x0b }, CarrierCrypto.unhex("f0f1f2f3f4f5f6f7f8f9")!!, 42)
        assertEquals("3cb25f25faacd57a90434f64d0362f2a2d2d0a90cf1a5a4c5db02d56ecc4c5bf34007208d5b887185865", CarrierCrypto.hex(okm))
    }
}

/** The same two ends over real sockets on this machine's own loopback address: nothing leaves it. */
class CarrierSocketTest {
    @Test fun pairThenPlayOverALocalSocket() {
        val b = Bench()
        val server = CarrierSocket.serve(b.screen, java.net.InetAddress.getByName("127.0.0.1"), 0)
        try {
            val opened = java.util.concurrent.LinkedBlockingQueue<Paired>()
            val reports = java.util.concurrent.LinkedBlockingQueue<CarrierReport>()
            fun events(link: () -> CarrierRemote.Link) = object : CarrierRemote.Events {
                override fun code(code: String) { link().confirm() }
                override fun opened(screen: Paired) { opened.put(screen) }
                override fun report(report: CarrierReport) { reports.put(report) }
            }
            var link: CarrierRemote.Link? = null
            var hang: java.io.Closeable? = null
            val first = Thread { try { CarrierSocket.dial(b.remote, "127.0.0.1", server.port, events { link!! }) { l, c -> link = l; hang = c; l.pair() } } catch (e: Exception) { } }.apply { start() }
            val tv = opened.poll(20, java.util.concurrent.TimeUnit.SECONDS)
            assertNotNull(tv)
            assertTrue(link!!.send(CarrierCommand.Play(null, "https://media.example/a.mp4", "Mine")))
            val deadline = System.currentTimeMillis() + 20_000
            while (b.commands.isEmpty() && System.currentTimeMillis() < deadline) Thread.sleep(20)
            assertEquals(listOf<CarrierCommand>(CarrierCommand.Play(null, "https://media.example/a.mp4", "Mine")), b.commands.toList())
            server.report(CarrierReport.Volume(30))
            assertEquals(CarrierReport.Volume(30), reports.poll(20, java.util.concurrent.TimeUnit.SECONDS))
            server.dismiss()                                   // the TV is switched off: the phone is told and the link ends
            assertEquals(CarrierReport.Bye, reports.poll(20, java.util.concurrent.TimeUnit.SECONDS))
            first.join(20_000)
            assertFalse(first.isAlive)
            hang?.close()
        } finally { server.close() }
    }

    @Test fun aStrangerOnTheSocketIsDroppedWithoutAWord() {
        val b = Bench().apply { pairingOpen = false }
        val server = CarrierSocket.serve(b.screen, java.net.InetAddress.getByName("127.0.0.1"), 0)
        try {
            java.net.Socket("127.0.0.1", server.port).use { socket ->
                socket.soTimeout = 20_000
                socket.getOutputStream().write("GET / HTTP/1.1\r\n\r\n".toByteArray())
                assertEquals(-1, socket.getInputStream().read())
            }
            java.net.Socket("127.0.0.1", server.port).use { socket ->
                socket.soTimeout = 20_000
                socket.getOutputStream().write(ByteArray(CarrierWire.MAX_LINE + 100) { 'a'.code.toByte() })
                assertEquals(-1, socket.getInputStream().read())
            }
        } finally { server.close() }
    }

    @Test fun onlyLocalAddressesAreLocal() {
        assertTrue(CarrierSocket.isLocal(java.net.InetAddress.getByName("192.168.1.20")))
        assertTrue(CarrierSocket.isLocal(java.net.InetAddress.getByName("10.0.0.2")))
        assertTrue(CarrierSocket.isLocal(java.net.InetAddress.getByName("127.0.0.1")))
        assertFalse(CarrierSocket.isLocal(java.net.InetAddress.getByAddress(byteArrayOf(8, 8, 8, 8))))
    }

    @Test fun withAVpnOnTheTvListensOnItsWifiNotInTheTunnel() {
        fun card(name: String, address: String, tunnel: Boolean = false) = CarrierSocket.Card(name, java.net.InetAddress.getByName(address), tunnel)
        fun picked(vararg cards: CarrierSocket.Card) = CarrierSocket.pick(cards.toList())?.hostAddress
        assertEquals("the tunnel's private address is not the room's", "192.168.1.20", picked(card("tun0", "10.8.0.2", true), card("wlan0", "192.168.1.20")))
        assertEquals("known for a tunnel by its name too", "192.168.1.20", picked(card("wg0", "10.2.0.2"), card("wlan0", "192.168.1.20")))
        assertEquals("Wi-Fi or cable before anything else", "192.168.1.20", picked(card("p2p0", "192.168.49.1"), card("eth0", "192.168.1.20")))
        assertEquals("another network card when that is all there is", "192.168.49.1", picked(card("p2p0", "192.168.49.1")))
        assertNull("only a tunnel: no local address at all", picked(card("tun0", "10.8.0.2", true)))
        assertNull("never a public one", picked(card("wlan0", "8.8.8.8")))
    }
}
