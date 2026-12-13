package com.eumeter.eutube.phone.data

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import com.eumeter.eutube.phone.core.Dial
import com.eumeter.eutube.phone.core.FoundTv
import com.eumeter.eutube.phone.core.LocalAsk
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.SocketTimeoutException
import java.net.URL
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * The phone's local network, when it is on one: Wi-Fi or a cable. Everything that looks for a TV
 * or asks one goes out through it and nowhere else, so a phone that also has mobile data does not
 * send any of it there.
 */
internal object LocalNetwork {
    /** Null when the phone is on no local network; [Unknown] before Android 6, where it cannot be asked. */
    sealed class Via { class On(val network: Network) : Via(); object Unknown : Via() }

    fun of(context: Context): Via? {
        if (Build.VERSION.SDK_INT < 23) return Via.Unknown
        return try {
            val manager = context.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return Via.Unknown
            @Suppress("DEPRECATION")
            manager.allNetworks.firstOrNull { network ->
                // A tunnel that runs over Wi-Fi also says Wi-Fi: it is not the local network, and nothing of this goes into it.
                manager.getNetworkCapabilities(network)?.let { !it.hasTransport(NetworkCapabilities.TRANSPORT_VPN) && (it.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) || it.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) } == true
            }?.let { Via.On(it) }
        } catch (e: Exception) { Via.Unknown }   // the system would not say: the look is tried anyway
    }
}

/**
 * Plain http to a device on the local network ([LocalAsk]): a TV's description and its YouTube
 * app. Only addresses [Dial.local] passes are asked; nothing is followed elsewhere; an answer is
 * read up to a small size. Blocking: call it off the main thread.
 */
class LocalHttp(context: Context) : LocalAsk {
    private val app = context.applicationContext

    override fun get(url: String): LocalAsk.Reply = ask(url, null)
    override fun post(url: String, body: String): LocalAsk.Reply = ask(url, body)

    private fun ask(address: String, body: String?): LocalAsk.Reply {
        val checked = Dial.local(address) ?: throw java.io.IOException("not a local address")
        val via = LocalNetwork.of(app) ?: throw java.io.IOException("no local network")
        val connection = (if (via is LocalNetwork.Via.On && Build.VERSION.SDK_INT >= 21) via.network.openConnection(URL(checked)) else URL(checked).openConnection()) as HttpURLConnection
        try {
            connection.connectTimeout = 3_000
            connection.readTimeout = 4_000
            connection.instanceFollowRedirects = false
            connection.useCaches = false
            if (body != null) {
                connection.requestMethod = "POST"
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "text/plain; charset=utf-8")
                connection.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            }
            val code = connection.responseCode
            val text = try {
                (if (code in 200..299) connection.inputStream else connection.errorStream)?.use { stream ->
                    val out = java.io.ByteArrayOutputStream()
                    val buffer = ByteArray(4096)
                    while (out.size() < MAX_BODY) { val n = stream.read(buffer); if (n < 0) break; out.write(buffer, 0, n) }
                    out.toString("UTF-8")
                }.orEmpty()
            } catch (e: Exception) { "" }
            return LocalAsk.Reply(code, text, connection.getHeaderField("Application-URL"))
        } finally {
            connection.disconnect()
        }
    }

    private companion object { const val MAX_BODY = 64 * 1024 }
}

/**
 * Looking for TVs on this network (DIAL's search, core/Dial.kt): the way YouTube's own app finds
 * a TV with no setup. ONE look is a few packets and about four seconds, and it is made only when
 * the "Play on TV" screen asks: when it opens, and when the person taps "Look again". Nothing
 * listens before, between or after; nothing is announced about this phone but the question.
 *
 * What it sends: the search (two small packets to the local network's multicast group), then, to
 * each device that answers, a request for its description and for the state of its YouTube app.
 * Only devices that have a YouTube app are reported. Nothing goes to the internet from here, and
 * nothing is written to any log.
 *
 * Permissions: none is added. Sending the search and hearing its answers (which come back
 * addressed to this phone) needs only INTERNET. The multicast lock, which some phones need to
 * hear anything of this kind on Wi-Fi, is taken for the seconds a look lasts under
 * CHANGE_WIFI_MULTICAST_STATE, which SmartTube's own manifest already asks for its DIAL server
 * (apply.py checks it is still there); without it the look is simply tried without the lock.
 *
 * NEVER RUN on a phone or against a TV.
 */
class DialFind(context: Context, private val onFound: (List<FoundTv>) -> Unit, private val onDone: (onLocalNetwork: Boolean) -> Unit) {
    private val app = context.applicationContext
    private val main = Handler(Looper.getMainLooper())
    private val http = LocalHttp(app)
    @Volatile private var run = 0

    /** False when it is off in code ([ENABLED]) and nothing was sent. A look already going on is left to finish. */
    fun look(): Boolean {
        if (!ENABLED) return false
        if (looking) return true
        looking = true
        val mine = ++run
        Thread({ search(mine) }, "eutube-dial").apply { isDaemon = true }.start()
        return true
    }

    @Volatile var looking = false
        private set

    /** The screen went away: what the look still finds is dropped, and it ends at its next step. */
    fun stop() { run++; looking = false }

    private fun search(mine: Int) {
        val via = LocalNetwork.of(app)
        if (via == null) { finish(mine, false); return }
        val found = LinkedHashMap<String, FoundTv>()
        val asked = HashSet<String>()
        val pool = Executors.newFixedThreadPool(2)
        val lock = try {
            (app.getSystemService(Context.WIFI_SERVICE) as? WifiManager)?.createMulticastLock("eutube-dial")?.apply { setReferenceCounted(false); acquire() }
        } catch (e: Exception) { null }
        try {
            DatagramSocket().use { socket ->
                // Bound to the local network, or not sent at all: the search must not leave by another way.
                if (via is LocalNetwork.Via.On && Build.VERSION.SDK_INT >= 22) via.network.bindSocket(socket)
                socket.soTimeout = 400
                val question = Dial.search().toByteArray(Charsets.UTF_8)
                val group = InetAddress.getByName(Dial.GROUP)
                val start = System.nanoTime()
                fun elapsed() = (System.nanoTime() - start) / 1_000_000
                var sent = 0
                val buffer = ByteArray(2048)
                while (run == mine && elapsed() < LOOK_MS) {
                    // The question is asked twice, a second apart: a packet of this kind is easily lost.
                    if (sent < 2 && elapsed() >= sent * 1_000L) { socket.send(DatagramPacket(question, question.size, group, Dial.PORT)); sent++ }
                    val packet = DatagramPacket(buffer, buffer.size)
                    try { socket.receive(packet) } catch (e: SocketTimeoutException) { continue }
                    val answer = Dial.answer(String(packet.data, 0, packet.length, Charsets.UTF_8)) ?: continue
                    // A device is asked once per look, however often it answers.
                    if (!asked.add(Dial.authority(answer.location)) || asked.size > MAX_DEVICES) continue
                    pool.execute {
                        val tv = describe(answer) ?: return@execute
                        val list = synchronized(found) { found[tv.usn] = tv; found.values.toList() }
                        main.post { if (run == mine) onFound(list) }
                    }
                }
            }
        } catch (e: Exception) {
            // No socket, no route, no leave: nothing was found, and the screen says so.
        } finally {
            pool.shutdown()
            try { pool.awaitTermination(8, TimeUnit.SECONDS) } catch (e: InterruptedException) { }
            try { lock?.release() } catch (e: Exception) { }
            finish(mine, true)
        }
    }

    /** A device that answered: its name, and whether it has a YouTube app at all (most things that answer are not TVs). */
    private fun describe(answer: Dial.Answer): FoundTv? = try {
        val description = http.get(answer.location)
        val (name, appUrl) = (if (description.code in 200..299) Dial.device(description.body, description.applicationUrl) else null) ?: throw IllegalStateException()
        val state = http.get(appUrl)
        if (state.code in 200..299 && Dial.app(state.body) != null) FoundTv(answer.usn, name.ifEmpty { Dial.authority(appUrl).substringBefore(':') }, appUrl) else null
    } catch (e: Exception) { null }

    private fun finish(mine: Int, onLocalNetwork: Boolean) = main.post { if (run == mine) { looking = false; onDone(onLocalNetwork) } }

    companion object {
        /**
         * The one switch for looking on the local network. On: no permission had to be added for
         * it (see the class note). If a future Android level the app targets asks the person's
         * leave for the local network, this is where it is turned off until that is decided.
         */
        const val ENABLED = true
        private const val LOOK_MS = 4_000L
        private const val MAX_DEVICES = 32
    }
}
