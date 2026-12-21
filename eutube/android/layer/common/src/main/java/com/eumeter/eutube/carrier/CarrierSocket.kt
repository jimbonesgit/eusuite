package com.eumeter.eutube.carrier

import java.io.Closeable
import java.io.InputStream
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.atomic.AtomicInteger

/**
 * The carrier on real sockets: lines of text over TCP on the local network. Everything that
 * decides anything is CarrierScreen / CarrierRemote; this only moves their lines, and enforces
 * the outer bounds: local peers only, a few connections at a time, a line no longer than
 * [CarrierWire.MAX_LINE], silence only for so long.
 */
object CarrierSocket {
    const val MAX_CONNECTIONS = 4
    /** How long a connection may take to open a session (a pairing waits for two people). */
    const val HANDSHAKE_MS = 120_000
    /** An open session with nothing said for this long is over; a remote says "ask" well inside it. */
    const val IDLE_MS = 90_000
    /** Connections from outside the local network have a count of their own, so that filling it leaves the room's phones their four. */
    const val MAX_OUTSIDE = 2
    /** From outside nobody is waited for: a paired phone opens its session in a second or two. */
    const val OUTSIDE_HANDSHAKE_MS = 15_000

    /** This device's address on the local network (a private IPv4 address of an interface that is up), or null when it has none. */
    fun localAddress(): InetAddress? = pick(cards())

    /** Every address this device has, with its card. */
    fun cards(): List<Card> = try {
        NetworkInterface.getNetworkInterfaces().toList().filter { it.isUp && !it.isLoopback }.flatMap { card ->
            val tunnel = try { card.isPointToPoint } catch (e: Exception) { false }
            card.inetAddresses.toList().map { Card(card.name.orEmpty(), it, tunnel) }
        }
    } catch (e: Exception) { emptyList() }

    /**
     * The addresses this device has BESIDE its local one, as it may give them to a paired phone
     * (remote.md §27): a private network of the person's own (a tunnel's address), an IPv6
     * address the world can route to. Not the local one, not one that means "this cable only".
     * Whether any of them leads here from where the phone is, only trying tells. At most
     * [CarrierWire.MAX_REACH], IPv4 first.
     */
    fun reach(cards: List<Card>, local: InetAddress?, port: Int): List<String> = cards.map { it.address }
        .filter { it != local && !it.isLoopbackAddress && !it.isLinkLocalAddress && !it.isMulticastAddress && !it.isAnyLocalAddress }
        .filter { it is Inet4Address || !it.isSiteLocalAddress }
        .sortedBy { if (it is Inet4Address) 0 else 1 }
        .map { a -> if (a is Inet4Address) "${a.hostAddress}:$port" else "[${a.hostAddress.orEmpty().substringBefore('%')}]:$port" }
        .filter { CarrierWire.hostPort(it) != null }.distinct().take(CarrierWire.MAX_REACH)

    /** A connection is the room's own when it came from a local address to this device's local address; every other is from outside. */
    fun fromOutside(peer: InetAddress, arrivedAt: InetAddress, local: InetAddress?): Boolean = !(isLocal(peer) && !peer.isLoopbackAddress && arrivedAt == local)

    /** An address of this device with the network card it is on; [tunnel]: the card is a line to one far end (a VPN), not a network of neighbours. */
    class Card(val name: String, val address: InetAddress, val tunnel: Boolean = false)

    /**
     * Which of this device's addresses the local network reaches it at. A VPN's tunnel has a
     * private address too (10.x.x.x as a rule) and nobody in the room can reach it: with a VPN on,
     * the first private address found was often the tunnel's, and the TV listened where no phone
     * could come (2026-12-21). So: never a tunnel; Wi-Fi and cable first; then any other.
     */
    fun pick(cards: List<Card>): InetAddress? {
        val local = cards.filter { it.address is Inet4Address && it.address.isSiteLocalAddress && !it.tunnel && TUNNELS.none { t -> it.name.lowercase().startsWith(t) } }
        return (local.firstOrNull { c -> NETWORKS.any { c.name.lowercase().startsWith(it) } } ?: local.firstOrNull())?.address
    }
    private val TUNNELS = listOf("tun", "tap", "ppp", "wg", "ipsec", "utun", "vpn", "clat", "rmnet", "ccmni", "pdp")
    private val NETWORKS = listOf("wlan", "eth", "wl", "en")

    /** A peer on the same network, or this device itself: a private, link-local or loopback address. */
    fun isLocal(address: InetAddress): Boolean = address.isSiteLocalAddress || address.isLinkLocalAddress || address.isLoopbackAddress

    /** One line, or null at the end; throws when it is longer than allowed. */
    fun readLine(input: InputStream): String? {
        val out = java.io.ByteArrayOutputStream()
        while (true) {
            val b = input.read()
            if (b < 0) return if (out.size() == 0) null else out.toString("UTF-8")
            if (b == '\n'.code) return out.toString("UTF-8").trimEnd('\r')
            if (out.size() >= CarrierWire.MAX_LINE) throw java.io.IOException("line too long")
            out.write(b)
        }
    }

    /**
     * The screen listening on [bind] (never the wildcard address: one interface's own). Closing
     * the returned handle closes the port and every connection.
     */
    fun serve(screen: CarrierScreen, bind: InetAddress, port: Int): Server {
        val server = ServerSocket()
        server.reuseAddress = true
        server.bind(InetSocketAddress(bind, port), 8)
        return Server(screen, server).also { Thread(it, "eutube-carrier").apply { isDaemon = true }.start() }
    }

    /**
     * The screen listening on every address this device has, for the one case the person turned
     * on at the TV: "Away from this network" (remote.md §27). [outside] says of each connection
     * whether it is from outside the local network; those get the stricter session
     * ([CarrierScreen.session]), a count of their own and little time. [bind] is for tests.
     */
    fun serveWide(screen: CarrierScreen, port: Int, bind: InetAddress? = null, outside: (Socket) -> Boolean): Server {
        val server = ServerSocket()
        server.reuseAddress = true
        server.bind(if (bind != null) InetSocketAddress(bind, port) else InetSocketAddress(port), 8)
        return Server(screen, server, outside).also { Thread(it, "eutube-carrier").apply { isDaemon = true }.start() }
    }

    class Server(private val screen: CarrierScreen, private val server: ServerSocket, private val outside: ((Socket) -> Boolean)? = null) : Runnable, Closeable {
        val port: Int get() = server.localPort
        private val live = AtomicInteger()
        private val liveOutside = AtomicInteger()
        private val sessions = java.util.Collections.synchronizedSet(HashSet<CarrierScreen.Session>())

        override fun run() {
            while (!server.isClosed) {
                val socket = try { server.accept() } catch (e: Exception) { break }
                // Without "Away from this network" a connection that is not local is closed unread, as ever.
                val far = if (outside == null) { if (!isLocal(socket.inetAddress)) { quiet { socket.close() }; continue }; false } else try { outside.invoke(socket) } catch (e: Exception) { true }
                val count = if (far) liveOutside else live
                if (count.get() >= (if (far) MAX_OUTSIDE else MAX_CONNECTIONS)) { quiet { socket.close() }; continue }
                count.incrementAndGet()
                Thread({ try { talk(socket, far) } finally { count.decrementAndGet(); quiet { socket.close() } } }, "eutube-carrier-peer").apply { isDaemon = true }.start()
            }
        }

        private fun talk(socket: Socket, far: Boolean) {
            socket.soTimeout = if (far) OUTSIDE_HANDSHAKE_MS else HANDSHAKE_MS
            socket.tcpNoDelay = true
            val output = socket.getOutputStream()
            val session = screen.session({ line -> synchronized(output) { quiet { output.write((line + "\n").toByteArray(Charsets.UTF_8)); output.flush() } } }, { quiet { socket.close() } }, far)
            sessions += session
            try {
                val input = socket.getInputStream().buffered()
                while (true) {
                    val line = readLine(input) ?: break
                    if (!session.line(line)) break
                    if (session.remote != null) socket.soTimeout = IDLE_MS
                }
            } catch (e: Exception) {
                // a timeout, a line too long, the peer gone: all the same end
            } finally {
                sessions -= session
                session.end()
            }
        }

        /** Every remote now connected is told and dropped (the screen was switched off), or only [id] (it was turned away). */
        fun dismiss(id: String? = null) { now().filter { id == null || it.remote?.id == id }.forEach { it.dismiss() } }

        fun report(report: CarrierReport) { now().forEach { it.report(report) } }

        /** The sessions as they are this moment. Copied under the set's own lock: copied without it while a connection ended, the copy threw (seen 2026-12-21 in a test; on a TV it would have ended the app). */
        private fun now(): List<CarrierScreen.Session> = synchronized(sessions) { sessions.toList() }

        override fun close() { dismiss(); quiet { server.close() } }
    }

    /** A remote's connection: [drive] gets the link once the socket is up; lines are read on the calling thread until the end. */
    /** [open]: a socket not yet connected; the phone gives one that goes out by its Wi-Fi itself, so a VPN on the phone is not in between. */
    /** [away]: a way to a screen already paired that leaves the local network (remote.md §27); only then may the address be other than local, and nothing is waited for long. */
    fun dial(remote: CarrierRemote, host: String, port: Int, events: CarrierRemote.Events, connectMs: Int = 8_000, open: () -> Socket = { Socket() }, away: Boolean = false, drive: (CarrierRemote.Link, Closeable) -> Unit) {
        val address = InetAddress.getByName(host)
        if (!away && !isLocal(address)) throw java.io.IOException("not an address on the local network")
        open().use { socket ->
            socket.connect(InetSocketAddress(address, port), connectMs)
            socket.soTimeout = if (away) OUTSIDE_HANDSHAKE_MS else HANDSHAKE_MS
            socket.tcpNoDelay = true
            val output = socket.getOutputStream()
            val link = remote.link({ line -> synchronized(output) { output.write((line + "\n").toByteArray(Charsets.UTF_8)); output.flush() } }, events)
            drive(link, Closeable { quiet { socket.close() } })
            val input = socket.getInputStream().buffered()
            while (true) {
                val line = readLine(input) ?: break
                if (!link.line(line)) break
                if (link.isOpen) socket.soTimeout = IDLE_MS
            }
        }
    }

    private inline fun quiet(block: () -> Unit) { try { block() } catch (e: Exception) { } }
}
