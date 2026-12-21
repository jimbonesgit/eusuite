package com.eumeter.eutube.phone.core

import java.io.IOException
import java.io.OutputStream
import java.net.Socket
import java.security.MessageDigest
import java.security.Principal
import java.security.PrivateKey
import java.security.SecureRandom
import java.security.cert.X509Certificate
import java.security.interfaces.RSAPublicKey
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLEngine
import javax.net.ssl.SSLException
import javax.net.ssl.SSLSocket
import javax.net.ssl.X509ExtendedKeyManager
import javax.net.ssl.X509TrustManager

/**
 * A TV whose whole self this phone controls. [seal] is the digest of the certificate its remote
 * answers with, kept from the first time after pairing: another device at its address is not
 * spoken to, so what is typed for the TV (a password, say) reaches the TV alone.
 */
data class WholeTv(val host: String, val name: String, val seal: String? = null)

enum class TvState { OFF, CONNECTING, CODE, CHECKING, ON, FAILED }

enum class TvWhy {
    /** Nothing answered at that address. */ NO_ANSWER,
    /** Something did, and it is no such TV. */ NOT_THIS,
    /** The code was not the one shown. */ WRONG_CODE,
    /** The TV no longer knows this phone. */ NOT_PAIRED,
    /** Another certificate than the one kept. */ ANOTHER_TV,
    /** It was there and went. */ LOST,
}

/** What the screen draws. [app] is the package in front on the TV, when the TV said. */
data class TvUi(
    val state: TvState = TvState.OFF, val tv: WholeTv? = null, val why: TvWhy? = null,
    val awake: Boolean? = null, val app: String? = null,
    val volume: Int = 0, val volumeMax: Int = 0, val muted: Boolean = false,
    /** The TV has a field open and waits for text. */ val typing: Boolean = false,
)

/**
 * The conversation with one TV (words: core/TvWire.kt): pairing once, then the remote. One
 * connection at a time, held only while the person is at the remote's screen; a connection that
 * drops is taken up again a few times by itself. Plain Java sockets, so it is tested whole against
 * a stand-in TV (TvLinkTest). [sockets] reaches the TV over the local network; [say] is handed
 * every new state through [post] (the main thread); [kept] is told what is to be remembered.
 */
class TvLink(
    private val key: () -> PhoneKey,
    private val phone: String,
    private val sockets: (host: String, port: Int) -> Socket,
    private val post: (() -> Unit) -> Unit,
    private val kept: (WholeTv) -> Unit,
    private val ports: Pair<Int, Int> = TvWire.PAIR_PORT to TvWire.REMOTE_PORT,
    private val pauses: List<Long> = listOf(500, 1500, 4000),
    private val say: (TvUi) -> Unit,
) {
    @Volatile var ui = TvUi(); private set
    @Volatile private var run = 0
    @Volatile private var socket: Socket? = null
    @Volatile private var out: OutputStream? = null
    @Volatile private var ime = 0
    @Volatile private var field = 0
    private var codes = ArrayBlockingQueue<String>(1)
    private val writer = Executors.newSingleThreadExecutor { Thread(it, "eutube-tv-say").apply { isDaemon = true } }

    /** To a TV paired before. */
    fun connect(tv: WholeTv) = begin(tv) { mine -> remote(mine, tv) }

    /** To a TV for the first time, or one that no longer knows this phone: it will show a code. */
    fun pair(tv: WholeTv) = begin(tv) { mine -> pairing(mine, tv)?.let { remote(mine, it.copy(seal = null)) } }

    /** The code the TV shows; false when it cannot be one. */
    fun code(typed: String): Boolean {
        val code = TvWire.code(typed) ?: return false
        return ui.state == TvState.CODE && codes.offer(code)
    }

    fun stop() { run++; shut(); ui = TvUi(); say(ui) }

    fun press(code: Int, press: TvWire.Press = TvWire.Press.SHORT) = send(TvWire.key(code, press))
    fun type(text: String) { if (text.isNotEmpty()) send(TvWire.type(text, ime, field)) }
    fun open(address: String) = send(TvWire.open(address))

    private fun send(message: ByteArray) {
        val to = out ?: return
        if (ui.state != TvState.ON) return
        writer.execute { try { to.write(message); to.flush() } catch (e: IOException) { try { socket?.close() } catch (e: IOException) { } } }
    }

    private fun begin(tv: WholeTv, work: (Int) -> Unit) {
        val mine = ++run
        shut()
        codes = ArrayBlockingQueue(1)
        ui = TvUi(TvState.CONNECTING, tv); say(ui)
        Thread({ work(mine) }, "eutube-tv").apply { isDaemon = true }.start()
    }

    private fun shut() { out = null; socket?.let { old -> socket = null; writer.execute { try { old.close() } catch (e: Exception) { } } } }

    private fun tell(mine: Int, change: (TvUi) -> TvUi) = post { if (run == mine) { ui = change(ui); say(ui) } }
    private fun failed(mine: Int, why: TvWhy) = tell(mine) { it.copy(state = TvState.FAILED, why = why, typing = false) }

    /** An encrypted connection that shows our certificate and takes any of the TV's: who the TV is, the code and [WholeTv.seal] say. */
    private fun dial(mine: Int, host: String, port: Int): SSLSocket {
        val key = key()
        val raw = sockets(host, port)
        try {
            val context = SSLContext.getInstance("TLS").apply { init(arrayOf(Ours(key)), arrayOf(Anyone), SecureRandom()) }
            val safe = context.socketFactory.createSocket(raw, host, port, true) as SSLSocket
            safe.soTimeout = HANDSHAKE_MS
            safe.tcpNoDelay = true
            socket = safe
            if (run != mine) throw IOException("left")
            safe.startHandshake()
            return safe
        } catch (e: Exception) { try { raw.close() } catch (x: IOException) { }; throw e }
    }

    private fun tvCertificate(socket: SSLSocket) = socket.session.peerCertificates.first() as X509Certificate

    // ── pairing ──

    /** The TV, once it took the code; one reached by its address alone has the name it gives itself from then on. */
    private fun pairing(mine: Int, first: WholeTv): WholeTv? {
        var tv = first
        var answered = false
        try {
            dial(mine, tv.host, ports.first).use { socket ->
                val input = socket.inputStream; val output = socket.outputStream
                fun ask(message: ByteArray, answer: Int): TvWire.In {
                    output.write(message); output.flush()
                    val said = TvWire.next(input); answered = true
                    if (said.number(TvWire.PAIR_STATUS) != TvWire.PAIR_OK) throw Refused(said.number(TvWire.PAIR_STATUS))
                    if (!said.has(answer)) throw IOException("another answer")
                    return said
                }
                val itself = ask(TvWire.pairRequest(phone), TvWire.PAIR_REQUEST_ACK).inside(TvWire.PAIR_REQUEST_ACK)?.text(1)?.filterNot { it.isISOControl() }?.trim()?.take(80)
                if (tv.name == tv.host && !itself.isNullOrEmpty()) { tv = tv.copy(name = itself); tell(mine) { it.copy(tv = tv) } }
                ask(TvWire.pairOptions(), TvWire.PAIR_OPTIONS)
                ask(TvWire.pairConfiguration(), TvWire.PAIR_CONFIGURATION_ACK)
                tell(mine) { it.copy(state = TvState.CODE, why = null) }
                val theirs = tvCertificate(socket).publicKey as? RSAPublicKey ?: throw IOException("another kind of key")
                val ours = key().pair.public as RSAPublicKey
                while (true) {
                    val typed = waitForCode(mine) ?: return null
                    // A slip of the finger is seen here: the TV's code stays up and is typed again.
                    val secret = TvWire.secret(typed, ours, theirs)
                    if (secret == null) { tell(mine) { it.copy(state = TvState.CODE, why = TvWhy.WRONG_CODE) }; continue }
                    tell(mine) { it.copy(state = TvState.CHECKING, why = null) }
                    ask(TvWire.pairSecret(secret), TvWire.PAIR_SECRET_ACK)
                    return tv
                }
            }
        } catch (e: Refused) {
            failed(mine, if (e.status == TvWire.PAIR_BAD_CODE) TvWhy.WRONG_CODE else TvWhy.NOT_THIS)
        } catch (e: Exception) {
            failed(mine, when { answered -> TvWhy.LOST; e is SSLException -> TvWhy.NOT_THIS; else -> TvWhy.NO_ANSWER })
        }
        return null
    }

    /** Five minutes at most; the TV takes its code away sooner or later too. */
    private fun waitForCode(mine: Int): String? {
        val here = codes
        val until = System.nanoTime() + TimeUnit.MINUTES.toNanos(5)
        while (run == mine) {
            here.poll(500, TimeUnit.MILLISECONDS)?.let { return it }
            if (System.nanoTime() > until) throw IOException("no code")
        }
        return null
    }

    private class Refused(val status: Int) : IOException()

    // ── the remote ──

    private fun remote(mine: Int, first: WholeTv) {
        var tv = first
        var tries = 0
        while (run == mine) {
            var spoke = false
            val why = try {
                dial(mine, tv.host, ports.second).use { socket ->
                    val seal = seal(tvCertificate(socket))
                    if (tv.seal != null && tv.seal != seal) return failed(mine, TvWhy.ANOTHER_TV)
                    socket.soTimeout = IDLE_MS
                    talk(mine, socket) {
                        spoke = true; tries = 0
                        if (tv.seal == null) { tv = tv.copy(seal = seal); kept(tv) }
                    }
                }
                TvWhy.LOST
            } catch (e: SSLException) {
                // A TV that does not know this phone's certificate ends the greeting; one that does has spoken first.
                if (spoke) TvWhy.LOST else TvWhy.NOT_PAIRED
            } catch (e: Exception) { if (spoke) TvWhy.LOST else TvWhy.NO_ANSWER }
            if (run != mine) return
            if (why == TvWhy.NOT_PAIRED || tries >= pauses.size) return failed(mine, why)
            tell(mine) { it.copy(state = TvState.CONNECTING, typing = false) }
            try { Thread.sleep(pauses[tries++]) } catch (e: InterruptedException) { return }
        }
    }

    private fun talk(mine: Int, socket: SSLSocket, first: () -> Unit) {
        val input = socket.inputStream; val output = socket.outputStream
        var active = TvWire.FEATURES
        // Every word goes out by the one writer, so a key and an answer to a ping never mix.
        fun answer(message: ByteArray) = writer.execute { try { output.write(message); output.flush() } catch (e: IOException) { try { socket.close() } catch (x: IOException) { } } }
        var begun = false
        while (run == mine) {
            val said = TvWire.next(input)
            if (!begun) { begun = true; first() }
            said.inside(TvWire.CONFIGURE)?.let { active = TvWire.FEATURES and it.number(1); answer(TvWire.configure(active)) }
            if (said.has(TvWire.SET_ACTIVE)) {
                answer(TvWire.setActive(active))
                out = output
                tell(mine) { it.copy(state = TvState.ON, why = null) }
            }
            said.inside(TvWire.PING)?.let { answer(TvWire.pong(it.number(1))) }
            said.inside(TvWire.START)?.let { start ->
                out = output
                tell(mine) { it.copy(state = TvState.ON, why = null, awake = start.flag(1)) }
            }
            said.inside(TvWire.VOLUME)?.let { v -> tell(mine) { it.copy(volume = v.number(7), volumeMax = v.number(6), muted = v.flag(8)) } }
            said.inside(TvWire.IME_KEY)?.let { one ->
                val app = one.inside(1)?.text(12)
                tell(mine) { it.copy(app = app?.takeIf { p -> p.isNotEmpty() } ?: it.app, typing = if (app != null && app != it.app) false else it.typing) }
            }
            said.inside(TvWire.IME_EDIT)?.let { ime = it.number(1); field = it.number(2); tell(mine) { ui -> ui.copy(typing = true) } }
            if (said.has(TvWire.IME_SHOW)) tell(mine) { it.copy(typing = true) }
        }
    }

    private fun seal(certificate: X509Certificate) = MessageDigest.getInstance("SHA-256").digest(certificate.encoded).joinToString("") { "%02x".format(it) }

    /** Our one certificate, whatever the TV says it would like: it names no authority of ours, and the stock picker would then send none. */
    private class Ours(private val key: PhoneKey) : X509ExtendedKeyManager() {
        override fun getClientAliases(type: String?, issuers: Array<out Principal>?) = arrayOf(NAME)
        override fun chooseClientAlias(types: Array<out String>?, issuers: Array<out Principal>?, socket: Socket?) = NAME
        override fun chooseEngineClientAlias(types: Array<out String>?, issuers: Array<out Principal>?, engine: SSLEngine?) = NAME
        override fun getServerAliases(type: String?, issuers: Array<out Principal>?): Array<String>? = null
        override fun chooseServerAlias(type: String?, issuers: Array<out Principal>?, socket: Socket?): String? = null
        override fun getCertificateChain(alias: String?): Array<X509Certificate> = arrayOf(key.certificate)
        override fun getPrivateKey(alias: String?): PrivateKey = key.pair.private
        private companion object { const val NAME = "eutube" }
    }

    private object Anyone : X509TrustManager {
        override fun checkClientTrusted(chain: Array<out X509Certificate>?, type: String?) = throw java.security.cert.CertificateException()
        override fun checkServerTrusted(chain: Array<out X509Certificate>?, type: String?) { if (chain.isNullOrEmpty()) throw java.security.cert.CertificateException() }
        override fun getAcceptedIssuers() = emptyArray<X509Certificate>()
    }

    companion object {
        private const val HANDSHAKE_MS = 10_000
        /** The TV asks every five seconds whether the remote is there; three missed and it is gone. */
        private const val IDLE_MS = 16_000
    }
}

/** The TVs paired, newest first, as lines of the phone's own store. */
object WholeTvs {
    const val KEY = "whole_tvs"
    fun read(store: TextStore): List<WholeTv> = store.read(KEY).orEmpty().lines().mapNotNull { line ->
        val p = line.split('\t'); if (p.size == 3 && p[0].isNotEmpty() && p[2].isNotEmpty()) WholeTv(p[0], p[1], p[2]) else null
    }
    fun write(store: TextStore, tvs: List<WholeTv>) = store.write(KEY, tvs.joinToString("\n") { listOf(it.host, it.name.replace(Regex("\\s+"), " "), it.seal.orEmpty()).joinToString("\t") })
    /** [tv] first. One that was there under its seal at another address is the same TV, moved. */
    fun with(tvs: List<WholeTv>, tv: WholeTv) = listOf(tv) + tvs.filter { it.seal != tv.seal && it.host != tv.host }
    /** A TV kept, found now by its name at another address: the router gave it a new one. */
    fun moved(kept: WholeTv, found: List<WholeTv>): WholeTv = if (found.any { it.host == kept.host }) kept else found.singleOrNull { it.name == kept.name }?.let { kept.copy(host = it.host) } ?: kept
}
