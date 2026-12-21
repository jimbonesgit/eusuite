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

    /** This device's address on the local network (a private IPv4 address of an interface that is up), or null when it has none. */
    fun localAddress(): InetAddress? = try {
        pick(NetworkInterface.getNetworkInterfaces().toList().filter { it.isUp && !it.isLoopback }.flatMap { card ->
            val tunnel = try { card.isPointToPoint } catch (e: Exception) { false }
            card.inetAddresses.toList().map { Card(card.name.orEmpty(), it, tunnel) }
        })
    } catch (e: Exception) { null }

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

    class Server(private val screen: CarrierScreen, private val server: ServerSocket) : Runnable, Closeable {
        val port: Int get() = server.localPort
        private val live = AtomicInteger()
        private val sessions = java.util.Collections.synchronizedSet(HashSet<CarrierScreen.Session>())

        override fun run() {
            while (!server.isClosed) {
                val socket = try { server.accept() } catch (e: Exception) { break }
                if (!isLocal(socket.inetAddress) || live.get() >= MAX_CONNECTIONS) { quiet { socket.close() }; continue }
                live.incrementAndGet()
                Thread({ try { talk(socket) } finally { live.decrementAndGet(); quiet { socket.close() } } }, "eutube-carrier-peer").apply { isDaemon = true }.start()
            }
        }

        private fun talk(socket: Socket) {
            socket.soTimeout = HANDSHAKE_MS
            socket.tcpNoDelay = true
            val output = socket.getOutputStream()
            val session = screen.session({ line -> synchronized(output) { quiet { output.write((line + "\n").toByteArray(Charsets.UTF_8)); output.flush() } } }, { quiet { socket.close() } })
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
        fun dismiss(id: String? = null) { sessions.toList().filter { id == null || it.remote?.id == id }.forEach { it.dismiss() } }

        fun report(report: CarrierReport) { sessions.toList().forEach { it.report(report) } }

        override fun close() { dismiss(); quiet { server.close() } }
    }

    /** A remote's connection: [drive] gets the link once the socket is up; lines are read on the calling thread until the end. */
    /** [open]: a socket not yet connected; the phone gives one that goes out by its Wi-Fi itself, so a VPN on the phone is not in between. */
    fun dial(remote: CarrierRemote, host: String, port: Int, events: CarrierRemote.Events, connectMs: Int = 8_000, open: () -> Socket = { Socket() }, drive: (CarrierRemote.Link, Closeable) -> Unit) {
        val address = InetAddress.getByName(host)
        if (!isLocal(address)) throw java.io.IOException("not an address on the local network")
        open().use { socket ->
            socket.connect(InetSocketAddress(address, port), connectMs)
            socket.soTimeout = HANDSHAKE_MS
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
