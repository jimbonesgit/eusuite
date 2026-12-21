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
import com.eumeter.eutube.phone.core.DialAir
import com.eumeter.eutube.phone.core.DialLook
import com.eumeter.eutube.phone.core.FoundTv
import com.eumeter.eutube.phone.core.LocalAsk
import java.net.DatagramPacket
import java.net.HttpURLConnection
import java.net.Inet4Address
import java.net.InetAddress
import java.net.MulticastSocket
import java.net.NetworkInterface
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

    /** The phone's own address there and how many bits name the network; null when it is not said. */
    fun address(context: Context, via: Via): Pair<Inet4Address, Int>? = try {
        val manager = context.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        (via as? Via.On)?.let { manager?.getLinkProperties(it.network) }?.linkAddresses?.firstNotNullOfOrNull { a -> (a.address as? Inet4Address)?.let { it to a.prefixLength } }
    } catch (e: Exception) { null }

    /**
     * A socket not yet connected that goes out by the local network itself, not by whatever carries
     * the phone's traffic: with a VPN on, a plain socket goes into the tunnel, and the TV in the same
     * room is not at the other end of it. A plain socket where the system will not bind one.
     */
    fun socket(context: Context): java.net.Socket {
        val socket = java.net.Socket()
        val via = of(context)
        if (via is Via.On && Build.VERSION.SDK_INT >= 21) try { via.network.bindSocket(socket) } catch (e: Exception) { /* as it is */ }
        return socket
    }

    /** A VPN carries this phone's traffic: Android may then refuse a socket of ours on the Wi-Fi itself. */
    fun behindVpn(context: Context): Boolean = Build.VERSION.SDK_INT >= 23 && try {
        val manager = context.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        manager?.activeNetwork?.let { manager.getNetworkCapabilities(it) }?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true
    } catch (e: Exception) { false }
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
        if (via !is LocalNetwork.Via.On || Build.VERSION.SDK_INT < 21) return ask(URL(checked).openConnection() as HttpURLConnection, body)
        return try { ask(via.network.openConnection(URL(checked)) as HttpURLConnection, body) } catch (e: java.io.IOException) {
            // With a VPN on, Android does not let an app past it onto the Wi-Fi; the system's own way there is left to try.
            if (!LocalNetwork.behindVpn(app)) throw e
            ask(URL(checked).openConnection() as HttpURLConnection, body)
        }
    }

    private fun ask(connection: HttpURLConnection, body: String?): LocalAsk.Reply {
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
 * a TV with no setup. One look (core DialLook) is a few packets and about five seconds, and it is
 * made only when the "Play on TV" screen asks: when it opens, when the person taps "Look again",
 * and quietly now and then for a minute while that screen stays open and has found none. Nothing
 * listens before, between or after; nothing is announced about this phone but the question.
 *
 * What it sends: the search (five small packets to the local network's multicast group; when no
 * TV answers those, one to each address of a home-sized network), then, to each device that
 * answers, a request for its description and for the state of its YouTube app.
 * Only devices that have a YouTube app are reported. Nothing goes to the internet from here, and
 * nothing is written to any log.
 *
 * Permissions: none is added. Sending the search and hearing its answers (which come back
 * addressed to this phone) needs only INTERNET. The multicast lock, which some phones need to
 * hear anything of this kind on Wi-Fi, is taken for the seconds a look lasts under
 * CHANGE_WIFI_MULTICAST_STATE, which SmartTube's own manifest already asks for its DIAL server
 * (apply.py checks it is still there); without it the look is simply tried without the lock.
 *
 * RUN once by the owner, 2026-12-20: it found none where YouTube's own app offered his SmartTube
 * TV (eutube/docs/remote.md §21: what that app knows that a look cannot, and what was widened here).
 */
class DialFind(context: Context, private val onFound: (List<FoundTv>) -> Unit, private val onDone: (onLocalNetwork: Boolean, behindVpn: Boolean) -> Unit) {
    private val app = context.applicationContext
    private val main = Handler(Looper.getMainLooper())
    private val http = LocalHttp(app)
    @Volatile private var run = 0

    /**
     * False when it is off in code ([ENABLED]) and nothing was sent. A look already going on is left to finish.
     * [everyone]: when no TV answers, the addresses of a home network are asked one by one too.
     */
    fun look(everyone: Boolean = true): Boolean {
        if (!ENABLED) return false
        if (looking) return true
        looking = true
        val mine = ++run
        Thread({ search(mine, everyone) }, "eutube-dial").apply { isDaemon = true }.start()
        return true
    }

    @Volatile var looking = false
        private set

    /** The screen went away: what the look still finds is dropped, and it ends at its next step. */
    fun stop() { run++; looking = false }

    /** The socket the question goes out by and the answers come back to: bound to the Wi-Fi, or, where a VPN forbids that, told to send by it. */
    private class Air(via: LocalNetwork.Via, own: Inet4Address?, vpn: Boolean) : DialAir, java.io.Closeable {
        private val socket = MulticastSocket(0)
        private val buffer = ByteArray(2048)
        init {
            try {
                if (via is LocalNetwork.Via.On && Build.VERSION.SDK_INT >= 22) try { via.network.bindSocket(socket) } catch (e: Exception) { if (!vpn || own == null) throw e }
                if (own != null) try { socket.networkInterface = NetworkInterface.getByInetAddress(own) } catch (e: Exception) { if (vpn) throw e }
            } catch (e: Exception) { socket.close(); throw e }
        }
        override fun send(text: String, to: String) {
            val data = text.toByteArray(Charsets.UTF_8)
            try { socket.send(DatagramPacket(data, data.size, InetAddress.getByName(to), Dial.PORT)) } catch (e: java.io.IOException) { /* lost, like any packet */ }
        }
        override fun hear(ms: Int): Pair<String, String>? {
            socket.soTimeout = ms
            val packet = DatagramPacket(buffer, buffer.size)
            try { socket.receive(packet) } catch (e: SocketTimeoutException) { return null } catch (e: java.net.PortUnreachableException) { return null }
            return String(packet.data, 0, packet.length, Charsets.UTF_8) to packet.address.hostAddress.orEmpty()
        }
        override fun close() = socket.close()
    }

    private fun search(mine: Int, everyone: Boolean) {
        val vpn = LocalNetwork.behindVpn(app)
        val via = LocalNetwork.of(app)
        if (via == null) { finish(mine, false, vpn); return }
        val found = LinkedHashMap<String, FoundTv>()
        val pool = Executors.newFixedThreadPool(4)
        val lock = try {
            (app.getSystemService(Context.WIFI_SERVICE) as? WifiManager)?.createMulticastLock("eutube-dial")?.apply { setReferenceCounted(false); acquire() }
        } catch (e: Exception) { null }
        try {
            val own = LocalNetwork.address(app, via)
            Air(via, own?.first, vpn).use { air ->
                DialLook(air, { System.nanoTime() / 1_000_000 },
                    sweep = if (everyone && own != null) Dial.neighbours(own.first.hostAddress.orEmpty(), own.second) else emptyList(),
                    going = { run == mine }, anyTv = { synchronized(found) { found.isNotEmpty() } }) { answer, from ->
                    pool.execute {
                        val tv = Dial.describe(http, answer, from) ?: return@execute
                        val list = synchronized(found) { found[tv.usn] = tv; Dial.oneEach(found.values) }
                        main.post { if (run == mine) onFound(list) }
                    }
                }.run()
            }
        } catch (e: Exception) {
            // No socket, no route, no leave: nothing was found, and the screen says so.
        } finally {
            pool.shutdown()
            try { pool.awaitTermination(8, TimeUnit.SECONDS) } catch (e: InterruptedException) { }
            try { lock?.release() } catch (e: Exception) { }
            finish(mine, true, vpn)
        }
    }

    private fun finish(mine: Int, onLocalNetwork: Boolean, vpn: Boolean) = main.post { if (run == mine) { looking = false; onDone(onLocalNetwork, vpn) } }

    companion object {
        /**
         * The one switch for looking on the local network. On: no permission had to be added for
         * it (see the class note). If a future Android level the app targets asks the person's
         * leave for the local network, this is where it is turned off until that is decided.
         */
        const val ENABLED = true
    }
}
