package com.eumeter.eutube.phone.core

import com.eumeter.eutube.phone.core.TvWire.Keys
import com.eumeter.eutube.phone.core.TvWire.Out
import java.net.InetAddress
import java.net.Socket
import java.security.KeyStore
import java.security.cert.X509Certificate
import java.security.interfaces.RSAPublicKey
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLServerSocket
import javax.net.ssl.SSLSocket
import javax.net.ssl.X509TrustManager
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** A TV of our own on this machine: real TLS both ways, the protocol's two ports, answers as a TV gives them. */
private class StandInTv(val key: PhoneKey = PhoneKey.make("tv")) {
    val heard = LinkedBlockingQueue<TvWire.In>()
    val paired = CopyOnWriteArrayList<X509Certificate>()
    var code = ""
    var drop: Socket? = null
    private val context = SSLContext.getInstance("TLS").apply {
        val store = KeyStore.getInstance(KeyStore.getDefaultType()).apply { load(null, null); setKeyEntry("tv", key.pair.private, CharArray(0), arrayOf(key.certificate)) }
        init(KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm()).apply { init(store, CharArray(0)) }.keyManagers, arrayOf(object : X509TrustManager {
            override fun checkClientTrusted(chain: Array<out X509Certificate>, type: String?) {}
            override fun checkServerTrusted(chain: Array<out X509Certificate>, type: String?) {}
            override fun getAcceptedIssuers() = emptyArray<X509Certificate>()
        }), null)
    }
    private fun serve(talk: (SSLSocket) -> Unit) = (context.serverSocketFactory.createServerSocket(0, 5, InetAddress.getLoopbackAddress()) as SSLServerSocket).also { server ->
        server.needClientAuth = true
        Thread { while (!server.isClosed) try { val s = server.accept() as SSLSocket; Thread { try { s.use(talk) } catch (e: Exception) { } }.apply { isDaemon = true }.start() } catch (e: Exception) { } }.apply { isDaemon = true }.start()
    }
    private fun phone(s: SSLSocket) = s.session.peerCertificates.first() as X509Certificate
    private fun SSLSocket.say(message: ByteArray) { outputStream.write(message); outputStream.flush() }
    private fun ok(field: Int, fill: Out.() -> Unit = {}) = Out().number(1, 2).number(2, 200).inside(field, fill).framed()

    val pairing = serve { s ->
        assertEquals("atvremote", TvWire.next(s.inputStream).inside(10)!!.text(1)); s.say(ok(TvWire.PAIR_REQUEST_ACK) { text(1, "tv") })
        assertEquals(6, TvWire.next(s.inputStream).inside(20)!!.inside(1)!!.number(2)); s.say(ok(TvWire.PAIR_OPTIONS) { number(3, 1) })
        assertNotNull(TvWire.next(s.inputStream).inside(30))
        // The code a TV shows: the digest's own first sign pair, then four signs of its choosing. It is up before the phone is told to ask for it.
        val phoneKey = phone(s).publicKey as RSAPublicKey
        val digest = TvWire.digest("1A2B", phoneKey, key.pair.public as RSAPublicKey)
        code = "%02X".format(digest[0]) + "1A2B"
        s.say(ok(TvWire.PAIR_CONFIGURATION_ACK))
        val secret = TvWire.next(s.inputStream).inside(40)!!
        assertNotNull(secret); assertTrue(secret.has(1))
        paired += phone(s); s.say(ok(TvWire.PAIR_SECRET_ACK) { bytes(1, digest) })
    }
    val remote = serve { s ->
        if (phone(s) !in paired) return@serve s.close()
        drop = s
        s.say(Out().inside(TvWire.CONFIGURE) { number(1, 1 or 2 or 4 or 8 or 32 or 64 or 512) }.framed())
        heard += TvWire.next(s.inputStream)
        s.say(Out().inside(TvWire.SET_ACTIVE) { }.framed())
        heard += TvWire.next(s.inputStream)
        s.say(Out().inside(TvWire.START) { number(1, 1) }.framed())
        s.say(Out().inside(TvWire.VOLUME) { number(6, 100); number(7, 12) }.framed())
        s.say(Out().inside(TvWire.IME_KEY) { inside(1) { text(12, "com.netflix.ninja") } }.framed())
        s.say(Out().inside(TvWire.IME_EDIT) { number(1, 4); number(2, 9) }.framed())
        s.say(Out().inside(TvWire.PING) { number(1, 77) }.framed())
        while (true) heard += TvWire.next(s.inputStream)
    }
    fun hear(): TvWire.In = heard.poll(5, TimeUnit.SECONDS) ?: throw AssertionError("nothing was heard")
    fun close() { pairing.close(); remote.close(); drop?.close() }
}

class TvLinkTest {
    private val tv = StandInTv()
    private val key = PhoneKey.make("phone")
    private val kept = CopyOnWriteArrayList<WholeTv>()
    private val states = LinkedBlockingQueue<TvUi>()
    private fun link(to: StandInTv = tv, pauses: List<Long> = listOf(50, 50)) = TvLink({ key }, "Phone", { host, port -> Socket(host, port) }, { it() }, { kept += it }, to.pairing.localPort to to.remote.localPort, pauses) { states += it }
    private fun until(what: String, test: (TvUi) -> Boolean): TvUi {
        val end = System.nanoTime() + 15_000_000_000
        while (System.nanoTime() < end) states.poll(200, TimeUnit.MILLISECONDS)?.let { if (test(it)) return it }
        throw AssertionError("never: $what")
    }
    @After fun close() = tv.close()

    @Test fun `pairs with the code, connects, and is the whole remote`() {
        val link = link()
        link.pair(WholeTv("127.0.0.1", "Front room"))
        until("a code") { it.state == TvState.CODE }
        assertFalse("too short", link.code("12"))
        // A slip: one sign of the first pair wrong. The TV is not told, its code stays up.
        val slip = (if (tv.code[0] == '0') '1' else '0') + tv.code.drop(1)
        assertTrue(link.code(slip))
        assertEquals(TvWhy.WRONG_CODE, until("wrong") { it.state == TvState.CODE && it.why != null }.why)
        assertTrue(link.code(tv.code.lowercase().chunked(3).joinToString(" ")))
        val on = until("on, with all it says") { it.state == TvState.ON && it.typing }
        assertEquals(true, on.awake); assertEquals("com.netflix.ninja", on.app); assertEquals(12, on.volume); assertEquals(100, on.volumeMax)
        assertEquals(1, kept.size); assertEquals(64, kept[0].seal!!.length)

        val configure = tv.hear().inside(TvWire.CONFIGURE)!!
        assertEquals("only what both do: no voice", 1 or 2 or 4 or 32 or 64 or 512, configure.number(1)); assertEquals("atvremote", configure.inside(2)!!.text(5))
        assertEquals(configure.number(1), tv.hear().inside(TvWire.SET_ACTIVE)!!.number(1))
        assertEquals(77, tv.hear().inside(9)!!.number(1))
        link.press(Keys.LEFT); tv.hear().inside(10)!!.let { assertEquals(21, it.number(1)); assertEquals(3, it.number(2)) }
        link.press(Keys.OK, TvWire.Press.DOWN); assertEquals(1, tv.hear().inside(10)!!.number(2))
        link.press(Keys.OK, TvWire.Press.UP); assertEquals(2, tv.hear().inside(10)!!.number(2))
        link.type("héllo"); tv.hear().inside(21)!!.let { edit -> assertEquals(4, edit.number(1)); assertEquals(9, edit.number(2)); assertEquals("héllo", edit.inside(3)!!.inside(2)!!.text(3)); assertEquals(4, edit.inside(3)!!.inside(2)!!.number(1)) }
        link.open(TvWire.app("com.disney.disneyplus")); assertEquals("market://launch?id=com.disney.disneyplus", tv.hear().inside(90)!!.text(1))
        link.stop(); assertEquals(TvState.OFF, link.ui.state)
    }

    @Test fun `a connection that drops is taken up again`() {
        tv.paired += key.certificate
        val link = link()
        link.connect(WholeTv("127.0.0.1", "tv"))
        until("on") { it.state == TvState.ON }
        tv.drop!!.close()
        until("connecting") { it.state == TvState.CONNECTING }
        until("on again") { it.state == TvState.ON }
        link.stop()
    }

    @Test fun `another device at the kept address is not spoken to`() {
        tv.paired += key.certificate
        val link = link()
        link.connect(WholeTv("127.0.0.1", "tv", "0".repeat(64)))
        assertEquals(TvWhy.ANOTHER_TV, until("failed") { it.state == TvState.FAILED }.why)
        assertNull(tv.heard.poll(300, TimeUnit.MILLISECONDS))
    }

    @Test fun `a TV that does not know the phone, and an address where nothing is`() {
        val link = link(pauses = listOf(10))
        link.connect(WholeTv("127.0.0.1", "tv"))
        assertTrue(until("failed") { it.state == TvState.FAILED }.why in setOf(TvWhy.NOT_PAIRED, TvWhy.NO_ANSWER))
        val nobody = TvLink({ key }, "Phone", { _, _ -> throw java.net.ConnectException() }, { it() }, { }, 1 to 1, listOf(10)) { states += it }
        nobody.pair(WholeTv("127.0.0.1", "tv"))
        assertEquals(TvWhy.NO_ANSWER, until("no answer") { it.state == TvState.FAILED }.why)
    }

    @Test fun `the key comes back from the store as it was`() {
        val again = PhoneKey.of(key.pair.private.encoded, key.certificate.encoded)
        assertEquals(key.certificate, again.certificate); assertEquals(key.pair.private, again.pair.private)
        key.certificate.verify(key.pair.public)
    }

    @Test fun `messages are read, and what is not one is refused`() {
        val message = Out().number(1, 300).text(2, "x").inside(3) { number(1, 1) }.done()
        val read = TvWire.read(message)!!
        assertEquals(300, read.number(1)); assertEquals("x", read.text(2)); assertTrue(read.inside(3)!!.flag(1))
        for (cut in 1 until message.size) TvWire.read(message.copyOf(cut))      // never throws
        assertNull(TvWire.read(byteArrayOf(0x12, 0x7F, 1)))
        assertArrayEquals(byteArrayOf(2, 8, 1), Out().number(1, 1).framed())
        assertEquals("1A2B3C", TvWire.code("1a2 b3c")); assertNull(TvWire.code("1A2B3G"))
    }

    @Test fun `apps and kept TVs`() {
        val store = object : TextStore { val all = HashMap<String, String>(); override fun read(key: String) = all[key]; override fun write(key: String, text: String) { all[key] = text } }
        assertEquals(listOf("YouTube", "Disney+"), TvApps.shown(store, listOf(com.eumeter.eutube.films.Service("disney", "Disney+"), com.eumeter.eutube.films.Service("mubi", "Mubi"))).map { it.name })
        TvApps.set(store, emptyList()); assertTrue("none is kept as none", TvApps.shown(store, emptyList()).isEmpty())
        assertEquals("market://launch?id=org.example.tv", TvApps.typed(" org.example.tv ")!!.link)
        assertEquals("https://example.org/a", TvApps.typed("https://example.org/a")!!.link)
        for (bad in listOf("", "netflix", "http://example.org", "intent://x", "file:///a", "www.example.org")) assertNull(bad, TvApps.typed(bad))
        val a = WholeTv("10.0.0.2", "Front", "aa"); WholeTvs.write(store, listOf(a)); assertEquals(listOf(a), WholeTvs.read(store))
        val moved = WholeTvs.moved(a, listOf(WholeTv("10.0.0.9", "Front"))); assertEquals("10.0.0.9", moved.host)
        assertEquals(listOf(moved), WholeTvs.with(listOf(a), moved))
    }
}
