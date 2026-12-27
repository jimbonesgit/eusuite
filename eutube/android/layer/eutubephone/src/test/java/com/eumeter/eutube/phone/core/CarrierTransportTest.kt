package com.eumeter.eutube.phone.core

import com.eumeter.eutube.carrier.Bench
import com.eumeter.eutube.carrier.CarrierCommand
import com.eumeter.eutube.carrier.CarrierReport
import com.eumeter.eutube.carrier.CarrierSocket
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/** The remote's rules over the real carrier and a real socket on 127.0.0.1: a TV's end from the carrier's own bench, the phone's end whole. */
class CarrierTransportTest {
    private class Rig(val bench: Bench = Bench()) {
        val server = CarrierSocket.serve(bench.screen, java.net.InetAddress.getByName("127.0.0.1"), 0)
        val posts = LinkedBlockingQueue<() -> Unit>()
        val store = FakeStore()
        val lounge = FakeTransport()
        /** The sockets the phone opened to the TV: each must be the one it was given (on a phone, one bound to the Wi-Fi, past a VPN). */
        val given = java.util.concurrent.atomic.AtomicInteger()
        /** Where a way that leaves the local network really goes in this test: the stand-in on 127.0.0.1 at this port (0: nowhere). The address asked for is kept. */
        @Volatile var awayPort = 0
        val awayAsked = java.util.concurrent.CopyOnWriteArrayList<String>()
        val carrier = CarrierTransport(store, { "phone" }, { posts.put(it) }, sockets = { given.incrementAndGet(); java.net.Socket() }, plain = {
            object : java.net.Socket() {
                override fun connect(endpoint: java.net.SocketAddress, timeout: Int) {
                    val to = endpoint as java.net.InetSocketAddress
                    awayAsked += to.address.hostAddress + ":" + to.port
                    if (awayPort == 0) throw java.net.ConnectException("nothing there")
                    super.connect(java.net.InetSocketAddress("127.0.0.1", awayPort), timeout)
                }
            }
        })
        val model = RemoteModel(Transports(lounge, carrier), store, { 0L }) { }
        val address get() = "127.0.0.1:${server.port}"

        /** Runs what the transport posted, as the main thread would, until [done] or the time is up. */
        fun until(what: String, done: () -> Boolean) {
            val deadline = System.currentTimeMillis() + 20_000
            while (!done()) {
                val left = deadline - System.currentTimeMillis()
                if (left <= 0) throw AssertionError("never happened: $what")
                posts.poll(minOf(left, 50), TimeUnit.MILLISECONDS)?.invoke()
            }
        }
        fun link() {
            assertTrue(model.pairAt(address))
            until("a code to compare") { model.ui.compare != null }
            model.codeIsSame(true)
            until("linked") { model.ui.link == Link.ON }
        }
        fun close() { carrier.close(); server.close() }
    }

    private fun mine(url: String = "https://media.example/a.mp4") = card("x1", "Mine").copy(mediaUrl = url, fromSource = true)

    @Test fun linkingAEutubeByAddressComparesACodeThenOpensASession() {
        val rig = Rig()
        try {
            assertTrue(rig.model.pairAt(rig.address))
            assertEquals(Link.PAIRING, rig.model.ui.link)
            rig.until("a code to compare") { rig.model.ui.compare != null }
            assertTrue(Regex("\\d{3} \\d{3}").matches(rig.model.ui.compare!!))
            assertTrue(rig.model.ui.devices.isEmpty())                     // nothing is kept before the person has said the codes are the same
            rig.model.codeIsSame(true)
            rig.until("linked") { rig.model.ui.link == Link.ON }
            val device = rig.model.ui.devices.single()
            assertTrue(device.id.startsWith(Transports.CARRIER))
            assertNull(rig.model.ui.compare)
            assertEquals(1, rig.bench.screen.book.list.size)
            assertTrue(rig.lounge.pairings.isEmpty() && rig.lounge.sessions.isEmpty())   // nothing of this went by YouTube
            assertEquals("pairing and the session both went out by the socket given, none by another", 2, rig.given.get())
        } finally { rig.close() }
    }

    @Test fun aCodeThatIsNotTheSameLinksNothingOnEitherEnd() {
        val rig = Rig(Bench().apply { answer = null })
        try {
            assertTrue(rig.model.pairAt(rig.address))
            rig.until("a code to compare") { rig.model.ui.compare != null }
            rig.model.codeIsSame(false)
            assertEquals(Link.OFF, rig.model.ui.link)
            assertTrue(rig.model.ui.devices.isEmpty())
            Thread.sleep(200)
            assertTrue(rig.bench.screen.book.list.isEmpty())
        } finally { rig.close() }
    }

    @Test fun anAddressOfThePersonsOwnPlaysOnAEutubeAndAVideoOfYouTubesToo() {
        val rig = Rig()
        try {
            rig.link()
            assertTrue(rig.model.offers(mine()))
            assertTrue(rig.model.playOn(mine()))
            rig.until("the TV was told") { rig.bench.commands.any { it is CarrierCommand.Play } }
            assertEquals(CarrierCommand.Play(null, "https://media.example/a.mp4", "Mine"), rig.bench.commands.last { it is CarrierCommand.Play })
            assertTrue(rig.model.playOn(card("dQw4w9WgXcQ", "A video")))
            rig.until("the TV was told again") { rig.bench.commands.count { it is CarrierCommand.Play } == 2 }
            assertEquals(CarrierCommand.Play("dQw4w9WgXcQ", null, "A video"), rig.bench.commands.last { it is CarrierCommand.Play })
            rig.model.playPause()
            rig.until("pause or resume arrived") { rig.bench.commands.any { it == CarrierCommand.Pause || it == CarrierCommand.Resume } }
        } finally { rig.close() }
    }

    @Test fun whatTheTvReportsIsShown() {
        val rig = Rig()
        try {
            rig.link()
            rig.server.report(CarrierReport.Now(null, "https://media.example/a.mp4", "Told by the TV", 1, 5_000, 60_000))
            rig.until("now playing") { rig.model.ui.videoId == "https://media.example/a.mp4" }
            assertEquals(TvPhase.PLAYING, rig.model.ui.phase)
            assertEquals("Told by the TV", rig.model.ui.title)
            assertEquals(60_000, rig.model.ui.durationMs)
            rig.server.report(CarrierReport.Volume(40))
            rig.until("volume") { rig.model.ui.volume == 40 }
        } finally { rig.close() }
    }

    @Test fun turnedAwayAtTheTvTheLinkEndsAndCannotBeOpenedAgain() {
        val rig = Rig()
        try {
            rig.link()
            val device = rig.model.ui.devices.single()
            rig.bench.screen.book.remove(rig.bench.screen.book.list.single().id)      // "Turn away" at the TV
            rig.server.dismiss()
            rig.until("the phone is told") { rig.model.ui.link == Link.FAILED }
            assertTrue(rig.model.ui.screenGone)
            rig.model.connect(device)
            rig.until("refused without a word") { rig.model.ui.link == Link.FAILED }
            assertFalse(rig.model.ui.connected)
            assertNotNull(rig.model.ui.error)
        } finally { rig.close() }
    }

    @Test fun aLinkedEutubeIsReachedAgainWithoutPairingAndForgettingCanBeUndone() {
        val rig = Rig()
        try {
            rig.link()
            val device = rig.model.ui.devices.single()
            rig.model.disconnect()
            rig.model.connect(device)
            rig.until("linked again") { rig.model.ui.link == Link.ON }
            rig.model.forget(device)
            assertTrue(rig.model.ui.devices.isEmpty())
            assertFalse(rig.model.offers(mine()))
            rig.model.connect(device)                                   // forgotten: the phone no longer has what reaches it
            rig.until("not linked") { rig.model.ui.link == Link.FAILED }
            rig.model.putBack(device, 0)
            rig.model.connect(device)
            rig.until("linked after undo") { rig.model.ui.link == Link.ON }
        } finally { rig.close() }
    }

    @Test fun anAddressWaitsForAScreenThatTakesAddressesAndNeverGoesToTheLounge() {
        val store = FakeStore()
        val lounge = FakeTransport()
        val model = RemoteModel(Transports(lounge, CarrierTransport(store, { "phone" }, { it() })), store, { 0L }) { }
        assertFalse(model.offers(mine()))                               // no eutube known: not offered
        assertFalse(model.playOn(mine()))
        assertTrue(model.pair("123 456 789 012"))
        lounge.pairings.single().onResult(RemoteDevice("lounge-1", "Living room"))
        lounge.sessions.single().onEvent(RemoteEvent.Connected)
        assertFalse(model.playOn(mine()))                               // a TV over YouTube's protocol takes ids only
        assertTrue(lounge.sent.isEmpty())
        assertTrue(model.playOn(card("dQw4w9WgXcQ", "A video")))
        assertEquals(listOf<RemoteCommand>(RemoteCommand.PlayNow("dQw4w9WgXcQ")), lounge.sent)
    }

    @Test fun onlyLocalAddressesAreTakenForAScreen() {
        assertEquals("192.168.1.20", RemoteModel.screenAddress(" 192.168.1.20 "))
        assertEquals("10.0.0.7:5000", RemoteModel.screenAddress("10.0.0.7:5000"))
        assertEquals("172.16.4.1", RemoteModel.screenAddress("172.16.4.1"))
        for (bad in listOf("", "8.8.8.8", "172.32.0.1", "tv.local", "192.168.1", "192.168.1.300", "192.168.1.2:0", "192.168.1.2:70000", "http://192.168.1.2", "192.168.1.2:1:2"))
            assertNull(bad, RemoteModel.screenAddress(bad))
        val model = RemoteModel(FakeTransport(), FakeStore(), { 0L }) { }
        assertFalse(model.pairAt("example.com"))
        assertTrue(model.ui.addressProblem)
        model.codeEdited()
        assertFalse(model.ui.addressProblem)
    }

    @Test fun theRemotesWordsInTheCarriers() {
        assertEquals(CarrierCommand.Play("dQw4w9WgXcQ", null, "", 0), CarrierTransport.carried(RemoteCommand.PlayNow("dQw4w9WgXcQ")))
        assertEquals(CarrierCommand.Queue(null, "https://a.example/b.m3u8", "T"), CarrierTransport.carried(RemoteCommand.AddToQueue("https://a.example/b.m3u8", "https://a.example/b.m3u8", "T")))
        assertNull(CarrierTransport.carried(RemoteCommand.PlayNow("not an id")))
        assertNull(CarrierTransport.carried(RemoteCommand.PlayNow("x", 0, "file:///sdcard/a.mp4")))
        assertNull(CarrierTransport.carried(RemoteCommand.PlayNow("x", 0, "intent://foo")))
        assertEquals(CarrierCommand.Volume(100), CarrierTransport.carried(RemoteCommand.SetVolume(400)))
        assertEquals(CarrierCommand.Seek(0), CarrierTransport.carried(RemoteCommand.SeekTo(-5)))
    }

    // ── away from the local network (remote.md §27) ──

    /** The TV as it listens with "Away from this network" on, every connection to it judged to be from outside. */
    private fun wide(bench: Bench) = CarrierSocket.serveWide(bench.screen, 0, java.net.InetAddress.getByName("127.0.0.1")) { true }

    @Test fun aPairedTvIsReachedAtTheAddressItGaveWhenTheLocalOneDoesNotAnswer() {
        val rig = Rig(Bench().apply { reach = listOf("100.64.0.7:47216") })
        var outside: CarrierSocket.Server? = null
        try {
            rig.link()
            val device = rig.model.ui.devices.single()
            val id = device.id.removePrefix(Transports.CARRIER)
            rig.until("the TV's other address kept") { rig.carrier.awayOf(id).reported == listOf("100.64.0.7:47216") }
            assertTrue("at home the local address was enough", rig.awayAsked.isEmpty())
            rig.model.disconnect()
            rig.server.close()                                            // the phone left the house: nothing at the local address
            outside = wide(rig.bench)
            rig.awayPort = outside.port
            rig.bench.pairingOpen = false
            // One link is opened, and the card waits for it. (Play first and then connect opened TWO: with nothing linked and
            // one TV known, playOn links by itself, and connect then ended that link and began another. The address outside
            // was asked once only when the second call came before the first link's thread had found the local address shut;
            // on a busy computer it came after, and this test counted two asks. Nothing was asked twice by one link.)
            rig.model.connect(device)
            rig.model.playOn(mine())
            rig.until("linked from outside") { rig.model.ui.link == Link.ON }
            assertEquals(listOf("100.64.0.7:47216"), rig.awayAsked.toList())
            rig.until("played") { rig.bench.commands.any { it is CarrierCommand.Play } }
            assertEquals("joined phone from outside", rig.bench.events.last { it.startsWith("joined") })
            assertEquals("the local address is still the one kept for home", 1, rig.model.ui.devices.size)
        } finally { outside?.close(); rig.close() }
    }

    @Test fun anAddressThePersonTypedIsTriedAfterTheOnesTheTvGave() {
        val rig = Rig(Bench().apply { reach = listOf("100.64.0.7:47216") })
        try {
            rig.link()
            val id = rig.model.ui.devices.single().id.removePrefix(Transports.CARRIER)
            rig.until("kept") { rig.carrier.awayOf(id).reported.isNotEmpty() }
            assertFalse(rig.carrier.typeAway(id, "not an address"))
            assertFalse("a TV never paired has no address", rig.carrier.typeAway("0".repeat(32), "203.0.113.7"))
            assertTrue(rig.carrier.typeAway(id, " 203.0.113.7:4000 "))
            assertEquals("203.0.113.7:4000", rig.carrier.awayOf(id).typed)
            rig.model.disconnect()
            rig.server.close()
            rig.model.connect(rig.model.ui.devices.single())              // nothing answers anywhere
            rig.until("failed") { rig.model.ui.link == Link.FAILED }
            assertEquals(listOf("100.64.0.7:47216", "203.0.113.7:4000"), rig.awayAsked.toList())
            assertEquals(CarrierTransport.Words().noAnswerAway, rig.model.ui.error)
            assertTrue(rig.carrier.typeAway(id, ""))
            assertEquals("", rig.carrier.awayOf(id).typed)
        } finally { rig.close() }
    }

    @Test fun whatAnswersAtAnAddressOutsideWithoutTheTvsKeyIsToldNothingAndGetsNoCommand() {
        val rig = Rig(Bench().apply { reach = listOf("100.64.0.7:47216") })
        val other = Bench()                                               // whoever now has the address the TV once had
        val taker = wide(other)
        try {
            rig.link()
            val device = rig.model.ui.devices.single()
            val id = device.id.removePrefix(Transports.CARRIER)
            rig.until("kept") { rig.carrier.awayOf(id).reported.isNotEmpty() }
            rig.model.disconnect()
            rig.server.close()
            rig.awayPort = taker.port
            other.pairingOpen = true                                      // it would even pair: the phone never asks to
            rig.model.playOn(mine())
            rig.model.connect(device)
            rig.until("failed") { rig.model.ui.link == Link.FAILED }
            assertTrue(other.commands.isEmpty() && other.screen.book.list.isEmpty() && other.tvCodes.isEmpty())
            assertEquals("the TV is still the one linked, at the addresses kept", listOf("100.64.0.7:47216"), rig.carrier.awayOf(id).reported)
        } finally { taker.close(); rig.close() }
    }

    @Test fun aTvThatTurnedTheSwitchOffTakesItsAddressesBack() {
        val rig = Rig(Bench().apply { reach = listOf("100.64.0.7:47216") })
        try {
            rig.link()
            val device = rig.model.ui.devices.single()
            val id = device.id.removePrefix(Transports.CARRIER)
            rig.until("kept") { rig.carrier.awayOf(id).reported.isNotEmpty() }
            rig.model.disconnect()
            rig.bench.reach = emptyList()
            rig.model.connect(device)
            rig.until("dropped") { rig.carrier.awayOf(id).reported.isEmpty() }
            // Forgetting the TV takes what was typed with it; Undo brings it back.
            assertTrue(rig.carrier.typeAway(id, "home.example.org"))
            rig.model.forget(device)
            assertEquals("", rig.carrier.awayOf(id).typed)
            assertNull(rig.store.held[CarrierTransport.KEY_TYPED]?.takeIf { it.isNotEmpty() })
        } finally { rig.close() }
    }

    @Test fun whatMayBeTypedAsATvsAddressOutside() {
        for (good in listOf("203.0.113.7", "203.0.113.7:4000", "home.example.org", "home.example.org:4000", "[2001:db8::7]", "[2001:db8::7]:4000", "a-b.c1.example"))
            assertEquals(good, CarrierTransport.typed(" $good "))
        for (bad in listOf("", "home", "localhost", "127.0.0.1", "http://home.example.org", "home.example.org/x", "home.example.org:0", "home.example.org:99999", "home..org", "-a.example", "a b.example",
            "1.2.3", "1.2.3.999", "home.123", "[::1]", "[2001:db8::7", "2001:db8::7", "user@home.example.org", "home.example.org:"))
            assertNull(bad, CarrierTransport.typed(bad))
        assertEquals("203.0.113.7" to 4000, CarrierTransport.split("203.0.113.7:4000"))
        assertEquals("2001:db8::7" to 4000, CarrierTransport.split("[2001:db8::7]:4000"))
        assertEquals("2001:db8::7" to com.eumeter.eutube.carrier.CarrierWire.PORT, CarrierTransport.split("[2001:db8::7]"))
        assertEquals("home.example.org" to com.eumeter.eutube.carrier.CarrierWire.PORT, CarrierTransport.split("home.example.org"))
    }

    @Test fun aLinkedTvThatMovedIsFollowedWithItsKeyAndNoPairing() {
        val rig = Rig()
        var second: CarrierSocket.Server? = null
        try {
            rig.link()
            val device = rig.model.ui.devices.single()
            val id = device.id.removePrefix(Transports.CARRIER)
            rig.model.disconnect()
            rig.server.close()                                            // the TV left its old address…
            second = CarrierSocket.serve(rig.bench.screen, java.net.InetAddress.getByName("127.0.0.1"), 0)   // …and is the same TV at another
            assertFalse(rig.carrier.seenAt("0".repeat(32), "127.0.0.1", second.port))   // an announcement of a TV never linked means nothing
            assertTrue(rig.carrier.seenAt(id, "127.0.0.1", second.port))
            rig.bench.pairingOpen = false                                 // no pairing is possible, and none is needed
            rig.model.connect(device)
            rig.until("linked at the new address") { rig.model.ui.link == Link.ON }
            assertEquals(1, rig.model.ui.devices.size)
            rig.model.disconnect()
            rig.model.connect(device)                                     // the new address was kept
            rig.until("linked there again") { rig.model.ui.link == Link.ON }
        } finally { second?.close(); rig.close() }
    }

    @Test fun anAnnouncementUnderALinkedTvsIdWithAnotherKeyIsRefusedAndTheOldAddressKept() {
        val rig = Rig()
        val other = Bench()                                               // another device, another key, claiming to be our TV
        val liar = CarrierSocket.serve(other.screen, java.net.InetAddress.getByName("127.0.0.1"), 0)
        try {
            rig.link()
            val device = rig.model.ui.devices.single()
            rig.model.disconnect()
            assertTrue(rig.carrier.seenAt(device.id.removePrefix(Transports.CARRIER), "127.0.0.1", liar.port))
            rig.model.connect(device)
            rig.until("refused") { rig.model.ui.link == Link.FAILED }
            assertEquals(CarrierTransport.Words().notSame, rig.model.ui.error)
            assertTrue(other.commands.isEmpty())
            assertTrue(other.screen.book.list.isEmpty())
            rig.model.playOn(card("dQw4w9WgXcQ", "A video"))               // what waits is not sent to the liar either
            rig.model.retry()                                             // the old address still holds
            rig.until("linked at the old address") { rig.model.ui.link == Link.ON }
            rig.until("played on the real TV") { rig.bench.commands.any { it is CarrierCommand.Play } }
            assertTrue(other.commands.isEmpty())
        } finally { liar.close(); rig.close() }
    }
}
