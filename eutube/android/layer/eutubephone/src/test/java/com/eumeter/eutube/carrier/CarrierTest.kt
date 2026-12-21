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
    /** What the TV gives as its other addresses when a remote joins; null = it says nothing (the first version did not). */
    var reach: List<String>? = null
    val host = object : CarrierScreen.Host {
        override fun pairingOpen() = pairingOpen
        override fun showCode(code: String, remoteName: String, decide: (Boolean) -> Unit) { tvCodes += code; events += "code for $remoteName"; this@Bench.decide = decide; answer?.let { decide(it) } }
        override fun codeDone(paired: Paired?) { events += if (paired != null) "paired ${paired.name}" else "pairing over" }
        override fun joined(session: CarrierScreen.Session) { events += "joined ${session.remote!!.name}" + if (session.outside) " from outside" else ""; reach?.let { session.report(CarrierReport.Reach(it)) } }
        override fun left(session: CarrierScreen.Session) { events += "left" }
        override fun command(session: CarrierScreen.Session, command: CarrierCommand) { commands += command }
    }
    val screen = CarrierScreen(CarrierIdentity(tvStore, "id"), CarrierBook(tvStore, "remotes"), { clock }, { "Living room" }, host)
    val remote = CarrierRemote(CarrierIdentity(phoneStore, "id"), { "Pixel" })

    inner class Wire(outside: Boolean = false) {
        val toTv = ArrayList<String>()
        val toPhone = ArrayList<String>()
        var tvClosed = false
        var phoneOver = false
        val phoneCodes = ArrayList<String>()
        var opened: Paired? = null
        val reports = ArrayList<CarrierReport>()
        val session = screen.session({ toPhone += it }, { tvClosed = true }, outside)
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
    /** A later session from outside the local network: the phone knocks. */
    fun away(tv: Paired): Wire = Wire(true).also { w -> w.link.open(tv, hidden = true); w.pump() }
}

/** "Away from this network" (remote.md §27): what a connection from outside the local network is and is not answered. */
class CarrierAwayTest {
    private val play = CarrierCommand.Play(null, "https://media.example/a.mp4", "Mine")

    @Test fun aPairedPhoneKnocksFromOutsideAndIsHeard() {
        val b = Bench()
        val tv = b.paired().opened!!
        val w = b.away(tv)
        assertEquals(tv, w.opened)
        assertTrue(w.link.send(play)); w.pump()
        assertEquals(listOf<CarrierCommand>(play), b.commands.toList())
        assertEquals("joined Pixel from outside", b.events.last())
    }

    @Test fun theKnockDoesNotNameThePhone() {
        val b = Bench()
        val tv = b.paired().opened!!
        val id = b.screen.book.list.single().id
        val first = b.Wire(true).also { it.link.open(tv, hidden = true) }.toTv.single()
        val second = b.Wire(true).also { it.link.open(tv, hidden = true) }.toTv.single()
        assertEquals("hi2", first.split(' ')[0])
        assertFalse("the phone's id is not on the wire", first.contains(id))
        // Nothing in one knock is in the next: two of them cannot be told to be the same phone's.
        assertTrue(first.split(' ').drop(1).intersect(second.split(' ').drop(1).toSet()).isEmpty())
    }

    @Test fun pairingIsNeverAnsweredFromOutsideEvenWithThePairingScreenOpen() {
        val b = Bench()                                       // pairingOpen = true, the person would even press Allow
        val w = b.Wire(true)
        w.link.pair(); w.pump()
        assertTrue(w.tvClosed)
        assertTrue("not a word went back", w.phoneCodes.isEmpty() && b.tvCodes.isEmpty())
        assertTrue(b.screen.book.list.isEmpty())
        assertTrue("and it did not count against the gate either", b.screen.gate.open())
        assertNotNull("the room's own phone still pairs", b.paired().opened)
    }

    @Test fun aStrangerFromOutsideGetsNotAWordWhateverItSends() {
        val b = Bench()
        val tv = b.paired().opened!!
        val id = b.screen.book.list.single().id
        val stranger = Bench(b.tvStore, MapStore())           // the same TV, a phone it never met
        val knock = stranger.Wire(true).also { it.link.open(tv, hidden = true) }.toTv.single()
        val named = b.Wire().also { it.link.open(tv) }.toTv.single()      // the greeting a paired phone gives in the room, its id in it
        assertTrue(named.startsWith("hi $id "))
        for (line in listOf(knock, named, "hi2", "hi2 00 00 00", "pair1 " + "0".repeat(64) + " x", "GET / HTTP/1.1", "", "s 00", "hello")) {
            var said = 0; var closed = false
            val session = b.screen.session({ said++ }, { closed = true }, true)
            assertFalse(line, session.line(line))
            assertEquals("not a word for: $line", 0, said)
            assertTrue(closed)
        }
        assertTrue(b.commands.isEmpty())
    }

    @Test fun aRecordedKnockSentAgainIsNotAnswered() {
        val b = Bench()
        val tv = b.paired().opened!!
        val w = b.Wire(true)
        w.link.open(tv, hidden = true)
        val knock = w.toTv.single()
        w.pump()
        assertNotNull(w.opened)
        var said = 0
        assertFalse(b.screen.session({ said++ }, {}, true).line(knock))
        assertEquals(0, said)
        assertFalse("nor in the room", b.screen.session({ said++ }, {}).line(knock))
        assertEquals(0, said)
    }

    @Test fun aChangedKnockIsNotAnswered() {
        val b = Bench()
        val tv = b.paired().opened!!
        val parts = b.Wire(true).also { it.link.open(tv, hidden = true) }.toTv.single().split(' ')
        for (at in 1..3) {
            val changed = parts.toMutableList().also { it[at] = it[at].dropLast(1) + (if (it[at].last() == '0') '1' else '0') }.joinToString(" ")
            var said = 0
            assertFalse(b.screen.session({ said++ }, {}, true).line(changed))
            assertEquals(0, said)
        }
        // The knock as it was made is still good: nothing above used it up.
        var said = 0
        assertTrue(b.screen.session({ said++ }, {}, true).line(parts.joinToString(" ")))
        assertEquals(1, said)
    }

    @Test fun aPhoneTurnedAwayKnocksInVain() {
        val b = Bench()
        val tv = b.paired().opened!!
        assertNotNull(b.away(tv).opened)
        b.screen.book.remove(b.screen.book.list.single().id)
        val w = b.away(tv)
        assertNull(w.opened); assertTrue(w.tvClosed)
        assertTrue("not a word", w.reports.isEmpty())
    }

    @Test fun whatIsSaidFromOutsideIsHeldToTheSameVocabulary() {
        val b = Bench()
        val w = b.away(b.paired().opened!!)
        assertTrue(w.link.send(CarrierCommand.Pause)); w.pump()
        assertEquals(listOf<CarrierCommand>(CarrierCommand.Pause), b.commands.toList())
        assertFalse("a known phone cannot start a pairing on its open session", w.session.line("pair1 " + "0".repeat(64) + " x"))
        assertTrue(w.tvClosed)
    }

    @Test fun theTvGivesItsOtherAddressesOnlyInsideASessionAndOnlyToAPhoneThatKnowsTheWord() {
        val b = Bench().apply { reach = listOf("100.64.0.7:47216", "[2001:db8::7]:47216") }
        val tv = b.paired().opened!!
        val w = b.session(tv)
        assertEquals(listOf<CarrierReport>(CarrierReport.Reach(listOf("100.64.0.7:47216", "[2001:db8::7]:47216"))), w.reports)
        assertEquals("from outside too", w.reports, b.away(tv).reports)
        // Before a session is open nothing sealed is said at all: a greeting under a known id gets the greeting back and no more.
        var sealed = 0
        val session = b.screen.session({ if (it.startsWith("s ")) sealed++ }, {})
        assertTrue(session.line("hi " + b.screen.book.list.single().id + " " + CarrierCrypto.hex(CarrierCrypto.newPair().public.encoded) + " " + CarrierCrypto.hex(CarrierCrypto.randomBytes(16))))
        session.report(CarrierReport.Reach(listOf("100.64.0.7:47216")))
        assertEquals(0, sealed)
    }

    @Test fun aPhoneOfTheFirstVersionIsNotToldTheNewWord() {
        // The TV's end, driven by hand as the first version's phone would: "t=hello" with no version in it.
        val b = Bench().apply { reach = listOf("100.64.0.7:47216") }
        val tv = b.paired().opened!!
        val phone = CarrierIdentity(b.phoneStore, "id")
        val eph = CarrierCrypto.newPair(); val nonce = CarrierCrypto.randomBytes(16)
        val out = ArrayList<String>()
        val session = b.screen.session({ out += it }, {})
        assertTrue(session.line("hi ${CarrierCrypto.fingerprint(phone.pub)} ${CarrierCrypto.hex(eph.public.encoded)} ${CarrierCrypto.hex(nonce)}"))
        val hi = out.removeAt(0).split(' ')
        val box = CarrierCrypto.session(true, eph.private, CarrierCrypto.unhex(hi[1])!!, phone.private, tv.pub, nonce, CarrierCrypto.unhex(hi[2])!!)
        assertTrue(session.line("s " + box.seal("t=hello")))
        assertEquals("the welcome and nothing after it", 1, out.size)
        assertEquals("welcome", CarrierWire.fields(box.open(out.single().removePrefix("s "))!!)!!["t"])
        session.report(CarrierReport.Volume(10))
        assertEquals(2, out.size)
    }

    @Test fun onlyNumberAddressesThatLeadSomewhereAreAddressesOfAScreen() {
        assertEquals("100.64.0.7" to 47216, CarrierWire.hostPort("100.64.0.7:47216"))
        assertEquals("2001:db8::7" to 5000, CarrierWire.hostPort("[2001:db8::7]:5000"))
        assertEquals("fd7a:115c:a1e0:0:0:0:0:7" to 1, CarrierWire.hostPort("[fd7a:115c:a1e0:0:0:0:0:7]:1"))
        for (bad in listOf("", "tv.example.org:47216", "localhost:47216", "100.64.0.7", "100.64.0.7:0", "100.64.0.7:70000", "100.64.0.7:47216/x", "http://100.64.0.7:47216",
            "127.0.0.1:47216", "0.0.0.0:47216", "224.0.0.1:47216", "169.254.1.1:47216", "[::1]:47216", "[::]:47216", "[fe80::1]:47216", "[ff02::1]:47216", "[fe80::1%wlan0]:47216",
            "[2001:db8::7]", "2001:db8::7:47216", "[2001:db8:::7]:1", "[1:2:3:4:5:6:7:8:9]:1", "[1:2:3]:1", "[::ffff:10.0.0.1]:1", "999.1.1.1:1", "1.2.3:1", "1.2.3.4:1 ", " 1.2.3.4:1", "1.2.3.4:１"))
            assertNull(bad, CarrierWire.hostPort(bad))
    }

    @Test fun aReportOfAddressesIsCheckedWholeOrIsNothing() {
        fun reach(a: String) = CarrierWire.report(CarrierWire.form(linkedMapOf("t" to "reach", "a" to a)))
        assertEquals(CarrierReport.Reach(emptyList()), reach(""))
        assertEquals(CarrierReport.Reach(listOf("100.64.0.7:47216")), reach("100.64.0.7:47216"))
        assertNull("a name", reach("100.64.0.7:47216,home.example.org:47216"))
        assertNull("this phone itself", reach("127.0.0.1:47216"))
        assertNull("too many", reach((1..CarrierWire.MAX_REACH + 1).joinToString(",") { "100.64.0.$it:47216" }))
        assertNull("one twice", reach("100.64.0.7:47216,100.64.0.7:47216"))
        assertNull("no list at all", CarrierWire.report("t=reach"))
        assertNull("another field beside it", CarrierWire.report("t=reach&a=&url=https%3A%2F%2Fa.example"))
        // And it is a report, not a command: a phone cannot say it to a TV.
        assertNull(CarrierWire.command("t=reach&a=100.64.0.7%3A47216"))
    }

    @Test fun theAddressesATvGivesAreItsOthersNeverItsLocalOneOrOneThatLeadsNowhere() {
        fun card(name: String, address: String, tunnel: Boolean = false) = CarrierSocket.Card(name, java.net.InetAddress.getByName(address), tunnel)
        val local = java.net.InetAddress.getByName("192.168.1.20")
        val cards = listOf(card("wlan0", "192.168.1.20"), card("wlan0", "fe80::1"), card("wlan0", "2001:db8::7"), card("tun0", "100.64.0.7", true), card("lo", "127.0.0.1"), card("wlan0", "fd00::7"))
        assertEquals(listOf("100.64.0.7:47216", "[2001:db8:0:0:0:0:0:7]:47216", "[fd00:0:0:0:0:0:0:7]:47216"), CarrierSocket.reach(cards, local, 47216))
        assertEquals(emptyList<String>(), CarrierSocket.reach(listOf(card("wlan0", "192.168.1.20"), card("wlan0", "fe80::1")), local, 47216))
        assertEquals(CarrierWire.MAX_REACH, CarrierSocket.reach((1..20).map { card("tun$it", "10.9.0.$it", true) }, local, 47216).size)
    }

    @Test fun aConnectionIsTheRoomsOnlyFromALocalAddressToTheLocalAddress() {
        fun a(text: String) = java.net.InetAddress.getByName(text)
        val local = a("192.168.1.20")
        assertFalse(CarrierSocket.fromOutside(a("192.168.1.31"), local, local))
        assertTrue("a public address, through a port the router passes on", CarrierSocket.fromOutside(a("203.0.113.9"), local, local))
        assertTrue("a private address that came in by the tunnel", CarrierSocket.fromOutside(a("10.8.0.3"), a("10.8.0.2"), local))
        assertTrue("over IPv6", CarrierSocket.fromOutside(a("2001:db8::9"), a("2001:db8::7"), local))
        assertTrue("another program on the TV itself", CarrierSocket.fromOutside(a("127.0.0.1"), a("127.0.0.1"), local))
        assertTrue("a TV with no local network at all", CarrierSocket.fromOutside(a("192.168.1.31"), a("192.168.1.20"), null))
    }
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
            CarrierReport.Now(null, null, "", 0, 0, 0), CarrierReport.Volume(0), CarrierReport.Bye, CarrierReport.Reach(emptyList()), CarrierReport.Reach(listOf("100.64.0.7:47216", "[2001:db8::7]:5000")))) assertEquals(r, CarrierWire.report(CarrierWire.encode(r)))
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

    /** One connection's first line and what came back: the bytes read until the TV closed it. */
    private fun ask(port: Int, line: String): String = java.net.Socket("127.0.0.1", port).use { socket ->
        socket.soTimeout = 20_000
        socket.getOutputStream().write((line + "\n").toByteArray())
        socket.getInputStream().readBytes().toString(Charsets.UTF_8)
    }

    @Test fun fromOutsideAStrangerOnTheSocketGetsNothingAndAPairedPhoneIsHeard() {
        val b = Bench()                                       // the pairing screen is open: from outside that changes nothing
        val tv = b.paired().opened!!
        val id = b.screen.book.list.single().id
        val server = CarrierSocket.serveWide(b.screen, 0, java.net.InetAddress.getByName("127.0.0.1")) { true }   // every connection judged to be from outside
        try {
            val fresh = CarrierCrypto.hex(CarrierCrypto.newPair().public.encoded); val nonce = CarrierCrypto.hex(CarrierCrypto.randomBytes(16))
            for (line in listOf("GET / HTTP/1.1\r", "pair1 " + "0".repeat(64) + " x", "hi $id $fresh $nonce", "hi2 $fresh $nonce " + "0".repeat(64), "a".repeat(CarrierWire.MAX_LINE + 100)))
                assertEquals("not a byte for: ${line.take(40)}", "", ask(server.port, line))
            assertTrue(b.tvCodes.size == 1 && b.commands.isEmpty())           // the one code is the pairing in memory above

            val opened = java.util.concurrent.LinkedBlockingQueue<Paired>()
            var link: CarrierRemote.Link? = null
            var hang: java.io.Closeable? = null
            val phone = Thread { try { CarrierSocket.dial(b.remote, "127.0.0.1", server.port, object : CarrierRemote.Events {
                override fun code(code: String) {}
                override fun opened(screen: Paired) { opened.put(screen) }
                override fun report(report: CarrierReport) {}
            }, away = true) { l, c -> link = l; hang = c; l.open(tv, hidden = true) } } catch (e: Exception) { } }.apply { start() }
            assertEquals(tv, opened.poll(20, java.util.concurrent.TimeUnit.SECONDS))
            assertTrue(link!!.send(CarrierCommand.Pause))
            val deadline = System.currentTimeMillis() + 20_000
            while (b.commands.isEmpty() && System.currentTimeMillis() < deadline) Thread.sleep(20)
            assertEquals(listOf<CarrierCommand>(CarrierCommand.Pause), b.commands.toList())
            hang?.close(); phone.join(20_000)
        } finally { server.close() }
    }

    @Test fun connectionsFromOutsideCannotTakeTheRoomsPlaces() {
        val b = Bench()
        val tv = b.paired().opened!!
        var far = true
        val server = CarrierSocket.serveWide(b.screen, 0, java.net.InetAddress.getByName("127.0.0.1")) { far }
        val held = ArrayList<java.net.Socket>()
        try {
            // Someone outside opens connections and says nothing: only so many are held, the next is closed at once.
            repeat(CarrierSocket.MAX_OUTSIDE) { held += java.net.Socket("127.0.0.1", server.port) }
            Thread.sleep(300)
            java.net.Socket("127.0.0.1", server.port).use { extra -> extra.soTimeout = 20_000; assertEquals(-1, extra.getInputStream().read()) }
            // The room's own phone is not kept out by them.
            far = false
            val opened = java.util.concurrent.LinkedBlockingQueue<Paired>()
            var hang: java.io.Closeable? = null
            val phone = Thread { try { CarrierSocket.dial(b.remote, "127.0.0.1", server.port, object : CarrierRemote.Events {
                override fun code(code: String) {}
                override fun opened(screen: Paired) { opened.put(screen) }
                override fun report(report: CarrierReport) {}
            }) { l, c -> hang = c; l.open(tv) } } catch (e: Exception) { } }.apply { start() }
            assertEquals(tv, opened.poll(20, java.util.concurrent.TimeUnit.SECONDS))
            hang?.close(); phone.join(20_000)
        } finally { held.forEach { it.close() }; server.close() }
    }

    @Test fun withoutTheSwitchNothingListensWide() {
        // serve() is what runs with the switch off: one address, and its sessions are the room's (pairing answered while the screen is open).
        val b = Bench()
        val server = CarrierSocket.serve(b.screen, java.net.InetAddress.getByName("127.0.0.1"), 0)
        try {
            java.net.Socket("127.0.0.1", server.port).use { socket ->
                socket.soTimeout = 20_000
                socket.getOutputStream().write(("pair1 " + "0".repeat(64) + " x\n").toByteArray())
                assertTrue(CarrierSocket.readLine(socket.getInputStream())!!.startsWith("pair2 "))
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
