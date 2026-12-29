package com.eumeter.common

import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.InputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.file.Files
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.random.Random

/**
 * Both ends of the device link against each other over a real local socket
 * pair (loopback TCP: the same byte stream an RFCOMM socket gives), no
 * Bluetooth: pairing, each channel, switches, fairness, resume, the v1 peer.
 */
class LinkSessionTest {
    private val dirs = CopyOnWriteArrayList<File>()
    private val sockets = CopyOnWriteArrayList<Socket>()

    @After fun tidy() {
        sockets.forEach { runCatching { it.close() } }
        dirs.forEach { it.deleteRecursively() }
    }

    private fun home(): LinkHome = LinkHome(Files.createTempDirectory("eu-link").toFile().also { dirs += it })

    class Rec : LinkHost {
        val got = LinkedBlockingQueue<Pair<String, JSONObject>>()
        val files = LinkedBlockingQueue<Pair<String, ByteArray>>()
        val sent = LinkedBlockingQueue<String>()
        val failed = LinkedBlockingQueue<String>()
        val codes = LinkedBlockingQueue<String>()
        val msgUps = LinkedBlockingQueue<Boolean>()
        /** What arrived, in the order it was handed over: a channel's name, or a file's. */
        val order = CopyOnWriteArrayList<String>()
        @Volatile var last: LinkState? = null
        override fun deliver(ch: String, frame: JSONObject) { order.add(ch); got.add(ch to frame) }
        override fun fileArrived(part: File, name: String, mime: String) { order.add(name); files.add(name to part.readBytes()); part.delete() }
        override fun fileSent(name: String) { sent.add(name) }
        override fun fileFailed(name: String, why: String) { failed.add("$name: $why") }
        override fun msgUp(up: Boolean) { msgUps.add(up) }
        override fun pairing(code: String) { codes.add(code) }
        override fun changed(state: LinkState) { last = state }
    }

    class End(val home: LinkHome, phone: Boolean, val rec: Rec = Rec(), v1WaitMs: Long = 4_000) {
        val session = LinkSession(home, phone, { if (phone) "Test phone" else "Test computer" }, rec, v1WaitMs)
    }

    /** Joins two sessions by a loopback socket; [tapPhone] sees every line the phone writes (and may throw to cut it). */
    private fun connect(phone: End, computer: End, tapPhone: (String) -> Unit = {}): Pair<Socket, Socket> {
        val server = ServerSocket(0, 1, InetAddress.getLoopbackAddress())
        val a = Socket(InetAddress.getLoopbackAddress(), server.localPort)
        val b = server.accept()
        server.close()
        sockets += a; sockets += b
        wire(computer.session, b) {}
        wire(phone.session, a, tapPhone)
        return a to b
    }

    private fun wire(s: LinkSession, sock: Socket, tap: (String) -> Unit) {
        val out = sock.getOutputStream()
        val conn = s.attach({ line -> tap(line); synchronized(out) { out.write((line + "\n").toByteArray()); out.flush() } }, { runCatching { sock.close() } })
        Thread {
            runCatching { LinkFrames.readLines(sock.getInputStream()) { s.heard(it, conn) } }
            s.detached(conn)
        }.apply { isDaemon = true }.start()
    }

    private fun waitFor(what: String, ms: Long = 5_000, cond: () -> Boolean) {
        val end = System.currentTimeMillis() + ms
        while (System.currentTimeMillis() < end) { if (cond()) return; Thread.sleep(10) }
        throw AssertionError("timed out: $what")
    }

    /** Pairs [p] and [c] (both confirm the code they were shown) and waits until linked. */
    private fun pair(p: End, c: End) {
        connect(p, c)
        val pc = p.rec.codes.poll(5, TimeUnit.SECONDS)
        val cc = c.rec.codes.poll(5, TimeUnit.SECONDS)
        assertNotNull(pc); assertEquals("both screens show the same code", pc, cc)
        assertTrue(pc!!.matches(Regex("\\d{3} \\d{3}")))
        p.session.confirmPairing(true)
        c.session.confirmPairing(true)
        waitFor("linked") { p.session.state.phase == LinkSession.Phase.LINKED && c.session.state.phase == LinkSession.Phase.LINKED }
    }

    private fun on(e: End, vararg chs: String) { chs.forEach { e.home.setChannel(it, true) }; e.session.switchesChanged() }

    @Test fun filesClipboardAndOpenAreOnOnceLinkedAndTheOthersWait() {
        val p = End(home(), true); val c = End(home(), false)
        assertTrue(p.home.onChannels().isEmpty()); assertFalse(p.home.on)
        pair(p, c)
        val three = setOf(LinkFrames.OPEN, LinkFrames.CLIP, LinkFrames.FILE)
        assertEquals(three, p.session.state.chs); assertEquals(three, c.session.state.chs)
        assertTrue(p.session.send(LinkFrames.CLIP, LinkFrames.clip("x")))
        assertEquals("x", c.rec.got.poll(5, TimeUnit.SECONDS)!!.second.getString("text"))
        assertNull(c.session.sendFile("abc".byteInputStream(), "a.txt", "text/plain"))
        assertEquals("a.txt", p.rec.files.poll(10, TimeUnit.SECONDS)!!.first)
        assertFalse(p.session.sendMsgLine("{\"t\":\"hello\"}"))
        assertFalse(p.session.send(LinkFrames.CODE, LinkFrames.code("482913", "Bank", 1L)))
        for (ch in listOf(LinkFrames.UNLOCK, LinkFrames.SYNC)) assertFalse(p.home.channelOn(ch))
    }

    /** Linked by an eusync of before: only the switches the person pressed are written there. */
    @Test fun aDeviceLinkedBeforeGetsTheSameAndWhatWasSwitchedOffByHandStaysOff() {
        val p = End(home(), true); val c = End(home(), false)
        pair(p, c)
        p.home.setChannel(LinkFrames.CLIP, false)
        val again = LinkHome(p.home.dir)
        assertEquals(setOf(LinkFrames.OPEN, LinkFrames.FILE), again.onChannels())
        again.forgetPeer()
        assertTrue(again.onChannels().isEmpty())
    }

    @Test fun pairingPinsBothKeysAndTheNextConnectionNeedsNoCode() {
        val p = End(home(), true); val c = End(home(), false)
        pair(p, c)
        assertEquals(c.home.fingerprint, p.home.peerFingerprint)
        assertEquals(p.home.fingerprint, c.home.peerFingerprint)
        assertEquals("Test computer", p.home.peerName)
        sockets.forEach { it.close() }
        waitFor("dropped") { p.session.state.phase == LinkSession.Phase.IDLE && c.session.state.phase == LinkSession.Phase.IDLE }
        connect(p, c)
        waitFor("linked again") { p.session.state.phase == LinkSession.Phase.LINKED && c.session.state.phase == LinkSession.Phase.LINKED }
        assertNull("no second code", p.rec.codes.poll(200, TimeUnit.MILLISECONDS))
    }

    @Test fun codesThatDoNotMatchKeepNothing() {
        val p = End(home(), true); val c = End(home(), false)
        connect(p, c)
        assertNotNull(p.rec.codes.poll(5, TimeUnit.SECONDS)); assertNotNull(c.rec.codes.poll(5, TimeUnit.SECONDS))
        c.session.confirmPairing(true)
        p.session.confirmPairing(false)
        waitFor("dropped") { p.session.state.phase == LinkSession.Phase.IDLE && c.session.state.phase == LinkSession.Phase.IDLE }
        assertNull(p.home.peerPub); assertNull(c.home.peerPub)
    }

    @Test fun aStrangerWithAnotherKeyIsNotLinkedWithoutANewCode() {
        val p = End(home(), true); val c = End(home(), false)
        pair(p, c)
        sockets.forEach { it.close() }
        waitFor("dropped") { p.session.state.phase == LinkSession.Phase.IDLE }
        // another computer, claiming nothing: the phone's pinned key doesn't match, so it is a pairing again
        val stranger = End(home(), false)
        connect(p, stranger)
        assertNotNull(p.rec.codes.poll(5, TimeUnit.SECONDS))
        assertEquals(LinkSession.Phase.PAIRING, p.session.state.phase)
        assertEquals("the old key stays until a new code is confirmed", c.home.fingerprint, p.home.peerFingerprint)
    }

    @Test fun eachChannelCarriesOnlyWhenOnAtBothEnds() {
        val p = End(home(), true); val c = End(home(), false)
        pair(p, c)
        on(p, LinkFrames.CODE)
        waitFor("computer hears the phone's switches") { LinkFrames.CODE in c.session.state.theirChs }
        assertFalse("on at one end only", p.session.send(LinkFrames.CODE, LinkFrames.code("1", "x", 1L)))
        on(c, LinkFrames.CODE)
        waitFor("both") { p.session.state.chs == setOf(LinkFrames.OPEN, LinkFrames.CLIP, LinkFrames.FILE, LinkFrames.CODE) }

        assertTrue(p.session.send(LinkFrames.OPEN, LinkFrames.open("https://example.org/a", "A page")))
        val open = c.rec.got.poll(5, TimeUnit.SECONDS)!!
        assertEquals(LinkFrames.OPEN, open.first); assertEquals("https://example.org/a", open.second.getString("url"))

        assertTrue(c.session.send(LinkFrames.OPEN, LinkFrames.open("eu://euweather/place/home")))
        assertEquals("eu://euweather/place/home", p.rec.got.poll(5, TimeUnit.SECONDS)!!.second.getString("url"))

        assertTrue(c.session.send(LinkFrames.CLIP, LinkFrames.clip("line one\nline two", "Test computer")))
        val clip = p.rec.got.poll(5, TimeUnit.SECONDS)!!
        assertEquals(LinkFrames.CLIP, clip.first); assertEquals("line one\nline two", clip.second.getString("text"))

        assertTrue(p.session.send(LinkFrames.CODE, LinkFrames.code("482913", "Bank", 1L)))
        assertEquals("482913", c.rec.got.poll(5, TimeUnit.SECONDS)!!.second.getString("code"))
        assertFalse("codes go phone → computer only", c.session.send(LinkFrames.CODE, LinkFrames.code("1", "x", 1L)))

        // switched off at one end: it stops carrying
        c.home.setChannel(LinkFrames.CLIP, false); c.session.switchesChanged()
        waitFor("clip stops") { LinkFrames.CLIP !in p.session.state.chs }
        assertFalse(p.session.send(LinkFrames.CLIP, LinkFrames.clip("no")))
    }

    @Test fun messagesRideTheMsgChannelBothWaysInV1Words() {
        val p = End(home(), true); val c = End(home(), false)
        on(p, LinkFrames.MSG); on(c, LinkFrames.MSG)
        pair(p, c)
        waitFor("msg up both ends") { p.rec.msgUps.contains(true) && c.rec.msgUps.contains(true) }
        val hello = JSONObject().put("t", "hello").put("v", 1).put("epoch", "e1").put("name", "Pixel")
        assertTrue(p.session.sendMsgLine(hello.toString()))
        val got = c.rec.got.poll(5, TimeUnit.SECONDS)!!
        assertEquals(LinkFrames.MSG, got.first); assertEquals("hello", got.second.getString("t")); assertFalse(got.second.has("ch"))
        assertTrue(c.session.sendMsgLine(JSONObject().put("t", "since").put("epoch", "e1").put("id", 0).toString()))
        assertEquals("since", p.rec.got.poll(5, TimeUnit.SECONDS)!!.second.getString("t"))
    }

    @Test fun aFileArrivesWholeAndCheckedAndTheOutboxEmpties() {
        val p = End(home(), true); val c = End(home(), false)
        on(p, LinkFrames.FILE); on(c, LinkFrames.FILE)
        pair(p, c)
        val bytes = Random(1).nextBytes(300_000)
        assertNull(p.session.sendFile(bytes.inputStream(), "../photo.jpg", "image/jpeg"))
        val (name, got) = c.rec.files.poll(10, TimeUnit.SECONDS)!!
        assertEquals("photo.jpg", name)
        assertArrayEquals(bytes, got)
        assertEquals("photo.jpg", p.rec.sent.poll(5, TimeUnit.SECONDS))
        waitFor("outbox empty") { p.home.outbox().isEmpty() }
        // and the other way
        assertNull(c.session.sendFile("hello".byteInputStream(), "note.txt", "text/plain"))
        assertEquals("note.txt", p.rec.files.poll(10, TimeUnit.SECONDS)!!.first)
    }

    @Test fun aFileOverFiftyMegabytesIsRefusedBeforeAnythingIsKept() {
        val p = End(home(), true)
        p.home.setChannel(LinkFrames.FILE, true)
        val huge = object : InputStream() {
            var left = LinkFrames.FILE_CAP + 1
            override fun read(): Int = if (left-- > 0) 0 else -1
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                if (left <= 0) return -1
                val n = minOf(len.toLong(), left).toInt(); left -= n; return n
            }
        }
        val why = p.session.sendFile(huge, "big.iso", "application/octet-stream")
        assertNotNull(why); assertTrue(why!!.contains("50 MB"))
        assertTrue(p.home.outbox().isEmpty())
        assertTrue(p.home.outDir.listFiles().orEmpty().isEmpty())
    }

    /**
     * The message is sent from inside the write of the file's twentieth part, so it is asked for in the middle of the
     * file however fast the socket is; nothing here waits to see the file on its way.
     */
    @Test fun aMessageNeverWaitsBehindAFile() {
        val p = End(home(), true); val c = End(home(), false)
        on(p, LinkFrames.FILE, LinkFrames.MSG, LinkFrames.CLIP); on(c, LinkFrames.FILE, LinkFrames.MSG, LinkFrames.CLIP)
        pair(p, c)
        sockets.forEach { it.close() }
        waitFor("dropped") { p.session.state.phase == LinkSession.Phase.IDLE && c.session.state.phase == LinkSession.Phase.IDLE }
        val bytes = Random(2).nextBytes(1_000_000)
        assertNull(p.session.sendFile(bytes.inputStream(), "big.bin", "application/octet-stream"))
        val message = JSONObject().put("t", "msg").put("id", 1).put("text", "hi").toString()
        var parts = 0; var partsWhenAsked = 0
        var asked = false
        var next: Int? = null                               // how long the first line after the ask is
        connect(p, c) { line ->
            if (asked && next == null) next = line.length
            if (line.length > 10_000 && ++parts == 20) { partsWhenAsked = parts; asked = p.session.sendMsgLine(message) }
        }
        assertEquals("big.bin", c.rec.files.poll(30, TimeUnit.SECONDS)!!.first)
        assertTrue("the message was taken in the middle of the file", asked)
        assertTrue("much of the file was still to go ($parts parts)", parts > partsWhenAsked + 20)
        assertTrue("the line after the ask is the message, not a part ($next)", next!! < 1_000)
        assertEquals("the message came while the file was still going", listOf("msg", "big.bin"), c.rec.order)
    }

    @Test fun aDroppedTransferCarriesOnFromWhereItStopped() {
        val p = End(home(), true); val c = End(home(), false)
        on(p, LinkFrames.FILE); on(c, LinkFrames.FILE)
        pair(p, c)
        sockets.forEach { it.close() }
        waitFor("dropped") { p.session.state.phase == LinkSession.Phase.IDLE && c.session.state.phase == LinkSession.Phase.IDLE }
        val bytes = Random(3).nextBytes(1_000_000)
        assertNull(p.session.sendFile(bytes.inputStream(), "video.mp4", "video/mp4"))
        // first connection: cut after 30 parts have gone
        var parts = 0
        connect(p, c) { line -> if (line.length > 10_000 && ++parts >= 30) throw java.io.IOException("cut") }
        waitFor("cut") { parts >= 30 && p.session.state.phase == LinkSession.Phase.IDLE }
        waitFor("receiver dropped too") { c.session.state.phase == LinkSession.Phase.IDLE }
        val kept = c.home.inDir.listFiles().orEmpty().firstOrNull { it.name.endsWith(".part") }?.length() ?: 0L
        assertTrue("part kept ($kept)", kept > 0 && kept < bytes.size)
        // second connection: only the rest goes
        var bytesAgain = 0L
        connect(p, c) { line -> if (line.length > 10_000) bytesAgain += line.length }
        val (name, got) = c.rec.files.poll(15, TimeUnit.SECONDS)!!
        assertEquals("video.mp4", name)
        assertArrayEquals(bytes, got)
        // a part line is ~ (12 KB → base64 → sealed → base64) ≈ 2.2 KB of line per KB of file
        val fullCost = bytes.size * 2.2
        assertTrue("resumed, not restarted ($bytesAgain of ~$fullCost)", bytesAgain < fullCost - kept * 2.0)
    }

    @Test fun aChangedLineClosesTheConnection() {
        val p = End(home(), true); val c = End(home(), false)
        on(p, LinkFrames.CLIP); on(c, LinkFrames.CLIP)
        pair(p, c)
        waitFor("clip") { LinkFrames.CLIP in p.session.state.chs }
        // a line sealed for another connection (replayed) or changed on the way does not open
        c.session.heard(JSONObject().put("x", LinkFrames.b64(Random(4).nextBytes(60))).toString())
        waitFor("closed") { c.session.state.phase == LinkSession.Phase.IDLE }
        assertTrue(c.session.state.line.contains("did not open"))
        assertTrue(c.rec.got.isEmpty())
    }

    // ── an older eumessages at the other end (v1) ──────────────────────────

    @Test fun aV1PhoneIsHeardAsMessagesOnly() {
        val c = End(home(), false)
        on(c, LinkFrames.MSG, LinkFrames.OPEN)
        val server = ServerSocket(0, 1, InetAddress.getLoopbackAddress())
        val raw = Socket(InetAddress.getLoopbackAddress(), server.localPort)
        val b = server.accept(); server.close(); sockets += raw; sockets += b
        wire(c.session, b) {}
        val toComputer = raw.getOutputStream()
        val fromComputer = LinkedBlockingQueue<String>()
        Thread { runCatching { LinkFrames.readLines(raw.getInputStream()) { fromComputer.add(it) } } }.apply { isDaemon = true }.start()
        toComputer.write("{\"t\":\"hello\",\"v\":1,\"epoch\":\"e9\",\"name\":\"Old phone\"}\n".toByteArray()); toComputer.flush()
        val got = c.rec.got.poll(5, TimeUnit.SECONDS)!!
        assertEquals(LinkFrames.MSG, got.first); assertEquals("e9", got.second.getString("epoch"))
        assertEquals(LinkSession.Phase.OLD, c.session.state.phase)
        assertEquals(setOf(LinkFrames.MSG), c.session.state.chs)
        assertFalse("nothing but messages to an old peer", c.session.send(LinkFrames.OPEN, LinkFrames.open("https://example.org")))
        assertTrue(c.session.sendMsgLine("{\"t\":\"since\",\"epoch\":\"e9\",\"id\":0}"))
        assertEquals("plain v1 words, unsealed", "{\"t\":\"since\",\"epoch\":\"e9\",\"id\":0}", fromComputer.poll(5, TimeUnit.SECONDS))
    }

    @Test fun aV1PhoneIsNotHeardWhenMessagesAreOffHere() {
        val c = End(home(), false)
        val server = ServerSocket(0, 1, InetAddress.getLoopbackAddress())
        val raw = Socket(InetAddress.getLoopbackAddress(), server.localPort)
        val b = server.accept(); server.close(); sockets += raw; sockets += b
        wire(c.session, b) {}
        raw.getOutputStream().apply { write("{\"t\":\"hello\",\"v\":1}\n".toByteArray()); flush() }
        waitFor("old") { c.session.state.phase == LinkSession.Phase.OLD }
        assertNull(c.rec.got.poll(300, TimeUnit.MILLISECONDS))
    }

    @Test fun aPhoneFacingAV1ComputerSpeaksPlainMessagesAfterItsSilence() {
        val p = End(home(), true, v1WaitMs = 300)
        on(p, LinkFrames.MSG, LinkFrames.CLIP)
        val server = ServerSocket(0, 1, InetAddress.getLoopbackAddress())
        val a = Socket(InetAddress.getLoopbackAddress(), server.localPort)
        val raw = server.accept(); server.close(); sockets += a; sockets += raw
        val fromPhone = LinkedBlockingQueue<String>()
        Thread { runCatching { LinkFrames.readLines(raw.getInputStream()) { fromPhone.add(it) } } }.apply { isDaemon = true }.start()
        wire(p.session, a) {}
        // the v1 computer ignores the hi (an unknown word to it) and says nothing
        assertEquals("hi", JSONObject(fromPhone.poll(5, TimeUnit.SECONDS)!!).getString("t"))
        waitFor("old") { p.session.state.phase == LinkSession.Phase.OLD }
        assertEquals(true, p.rec.msgUps.poll(5, TimeUnit.SECONDS))
        assertTrue(p.session.sendMsgLine("{\"t\":\"hello\",\"v\":1,\"epoch\":\"e\"}"))
        assertEquals("hello", JSONObject(fromPhone.poll(5, TimeUnit.SECONDS)!!).getString("t"))
        assertFalse(p.session.send(LinkFrames.CLIP, LinkFrames.clip("x")))
        raw.getOutputStream().apply { write("{\"t\":\"since\",\"epoch\":\"e\",\"id\":3}\n".toByteArray()); flush() }
        assertEquals("since", p.rec.got.poll(5, TimeUnit.SECONDS)!!.second.getString("t"))
    }
}
