package com.eumeter.eutube.phone.core

import com.eumeter.eutube.carrier.CarrierBook
import com.eumeter.eutube.carrier.CarrierCommand
import com.eumeter.eutube.carrier.CarrierCrypto
import com.eumeter.eutube.carrier.CarrierIdentity
import com.eumeter.eutube.carrier.CarrierRemote
import com.eumeter.eutube.carrier.CarrierReport
import com.eumeter.eutube.carrier.CarrierSocket
import com.eumeter.eutube.carrier.CarrierStore
import com.eumeter.eutube.carrier.CarrierWire
import com.eumeter.eutube.carrier.Paired
import java.io.Closeable
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit

/**
 * The remote's end of eutube's own carrier (eutube/docs/remote.md §8), as a [RemoteTransport]:
 * the phone to a eutube on the same local network, nothing in between and nothing beyond. The
 * rules of the conversation are the carrier's (com.eumeter.eutube.carrier); this is only the
 * sockets' threads, the screens kept, and the two vocabularies put side by side.
 *
 * Kept in the store: this phone's identity key ([KEY_ME]), and per screen its key and the address
 * it was last reached at ([KEY_SCREENS], [KEY_WHERE]). None of it is in the export of settings.
 *
 * Away from the local network (remote.md §27): a screen ALREADY PAIRED may also be reached at
 * the other addresses it gave for itself inside a session ([KEY_AWAY]) and at one the person
 * typed for it ([KEY_TYPED]). They are tried after the local address, by an ordinary socket
 * (whatever carries the phone's traffic), and the phone does not name itself there: it knocks.
 * An address only has to lead somewhere; the key kept from pairing is what proves the TV.
 * [post] runs a block on the caller's thread; [words] are the few sentences it can fail with.
 */
class CarrierTransport(
    private val store: TextStore,
    private val name: () -> String,
    private val post: (() -> Unit) -> Unit,
    private val words: Words = Words(),
    private val log: (String) -> Unit = {},
    /** A socket not yet connected, for the way to a TV: on the phone, one bound to the Wi-Fi itself (a VPN is then not in between). */
    private val sockets: () -> java.net.Socket = { java.net.Socket() },
    /** A socket not yet connected for a way that leaves the local network: an ordinary one. */
    private val plain: () -> java.net.Socket = { java.net.Socket() },
) : RemoteTransport {
    class Words(val noAnswer: String = "no answer at this address", val ended: String = "the link ended", val unknown: String = "this TV is not linked any more", val refused: String = "not linked: the TV did not allow it",
        val notSame: String = "what answered at the new address did not prove it is the TV this phone is linked to; nothing was changed",
        val noAnswerAway: String = "no answer on this network or at the TV's addresses outside it")

    /** One way to a screen: an address, and whether it leaves the local network. */
    private class Way(val host: String, val port: Int, val away: Boolean)

    private val keys = object : CarrierStore {
        override fun read(key: String) = store.read(key)
        override fun write(key: String, text: String) = store.write(key, text)
    }
    private val remote by lazy { CarrierRemote(CarrierIdentity(keys, KEY_ME), name) }
    private val book = CarrierBook(keys, KEY_SCREENS)
    private val sender: ScheduledExecutorService = Executors.newSingleThreadScheduledExecutor { Thread(it, "eutube-carrier-send").apply { isDaemon = true } }

    private val seen = java.util.concurrent.ConcurrentHashMap<String, Pair<String, Int>>()   // where a paired screen says it is now, not yet proven

    private class Live(val link: CarrierRemote.Link, val socket: Closeable)

    @Volatile private var live: Live? = null

    private fun dial(host: String, port: Int, events: CarrierRemote.Events, connectMs: Int = 8_000, away: Boolean = false, drive: (CarrierRemote.Link, Closeable) -> Unit) =
        CarrierSocket.dial(remote, host, port, events, connectMs, if (away) plain else sockets, away, drive)

    override fun pair(code: String, onResult: (RemoteDevice) -> Unit, onError: (String) -> Unit): Cancel { onError(""); return Cancel.NONE }

    override fun pairAt(address: String, onCode: (String, (Boolean) -> Unit) -> Unit, onResult: (RemoteDevice) -> Unit, onError: (String) -> Unit): Cancel {
        val (host, port) = split(address)
        var cancelled = false
        var mine: Live? = null
        var done = false
        thread("eutube-carrier-pair") {
            try {
                dial(host, port, object : CarrierRemote.Events {
                    override fun code(code: String) {
                        log("pairing: code worked out, waiting for the person")
                        post { if (!cancelled) onCode(code) { same -> val now = mine; sender.execute { if (same) quiet { now?.link?.confirm() } else quiet { now?.socket?.close() } } } }
                    }
                    override fun opened(screen: Paired) {
                        // Paired: the screen is kept, and this connection has done its work (the session proper is opened by connect()).
                        book.add(screen)
                        where(screen.id, host, port)
                        done = true
                        log("pairing: done with ${screen.id.take(8)}")
                        quiet { mine?.socket?.close() }
                        post { if (!cancelled) onResult(RemoteDevice(Transports.CARRIER + screen.id, screen.name)) }
                    }
                    override fun report(report: CarrierReport) {}
                }) { link, socket -> mine = Live(link, socket); if (cancelled) socket.close() else link.pair() }
                if (!done) post { if (!cancelled) onError(words.refused) }
            } catch (e: Exception) {
                if (!done) log("pairing: failed (${e.javaClass.simpleName})")
                if (!done) post { if (!cancelled) onError(words.noAnswer) }
            }
        }
        return Cancel { cancelled = true; val now = mine; sender.execute { quiet { now?.socket?.close() } } }
    }

    override fun connect(device: RemoteDevice, onEvent: (RemoteEvent) -> Unit): Cancel {
        val screen = book.find(device.id.removePrefix(Transports.CARRIER))
        // A screen that said it moved is tried where it says it is; the address is kept only once it has proven its key there.
        val trial = screen?.let { seen[it.id] }
        val at = trial ?: screen?.let { where(it.id) }
        // Then, for a screen that gave them or was given one, its addresses outside the local network.
        val ways = listOfNotNull(at?.let { Way(it.first, it.second, false) }) +
            (screen?.let { s -> (awayOf(s.id).let { it.reported + listOfNotNull(typed(it.typed)) }).distinct().mapNotNull { text -> split(text).let { (host, port) -> Way(host, port, true) } } } ?: emptyList())
        if (screen == null || ways.isEmpty()) { post { onEvent(RemoteEvent.Lost(words.unknown)) }; return Cancel.NONE }
        var cancelled = false
        var over = false
        var mine: Live? = null
        fun end(event: RemoteEvent) { if (!over) { over = true; post { if (!cancelled) onEvent(event) } } }
        thread("eutube-carrier-link") {
            var opened = false
            var last: RemoteEvent = RemoteEvent.Lost(words.unknown)
            // One way after the other until a session opens; what is said when none does is what the local way said, or that none answered.
            for (way in ways) {
              if (cancelled || opened) break
              val local = !way.away
              try {
                dial(way.host, way.port, object : CarrierRemote.Events {
                    override fun code(code: String) {}
                    override fun opened(screen: Paired) {
                        opened = true
                        live = mine
                        if (local && trial != null) { seen.remove(screen.id, trial); where(screen.id, trial.first, trial.second); log("session: followed ${screen.id.take(8)} to its new address") }
                        log("session: open with ${screen.id.take(8)}" + if (local) "" else ", outside the local network")
                        post { if (!cancelled) onEvent(RemoteEvent.Connected) }
                        val now = mine
                        sender.execute { quiet { now?.link?.send(CarrierCommand.Ask) } }
                    }
                    override fun report(report: CarrierReport) {
                        when (report) {
                            is CarrierReport.Now -> post { if (!cancelled && !over) onEvent(RemoteEvent.NowPlaying(report.videoId ?: report.address, phase(report.state), report.positionMs, report.durationMs, report.title.takeIf { it.isNotEmpty() })) }
                            is CarrierReport.Volume -> post { if (!cancelled && !over) onEvent(RemoteEvent.Volume(report.percent)) }
                            CarrierReport.Bye -> { log("session: the screen ended it"); end(RemoteEvent.ScreenGone) }
                            // Where else the TV is: believed because it came sealed from the TV itself, and replaced whole each time.
                            is CarrierReport.Reach -> { reported(screen.id, report.addresses); log("session: the TV gave ${report.addresses.size} other addresses") }
                        }
                    }
                }, if (local && ways.size > 1) 4_000 else if (local) 8_000 else 6_000, way.away) { link, socket -> mine = Live(link, socket); if (cancelled) socket.close() else link.open(screen, hidden = way.away) }
                log("session: closed")
                if (local && !opened && trial != null) { seen.remove(screen.id, trial); log("session: the new address did not prove the key; refused") }
                if (opened) last = RemoteEvent.Lost(words.ended) else if (local) last = RemoteEvent.Lost(if (trial != null) words.notSame else words.unknown)
              } catch (e: Exception) {
                log("session: failed (${e.javaClass.simpleName})")
                if (local && !opened && trial != null) seen.remove(screen.id, trial)
                if (opened) last = RemoteEvent.Lost(words.ended) else if (local) last = RemoteEvent.Lost(if (ways.size > 1) words.noAnswerAway else words.noAnswer)
              } finally {
                if (live === mine) live = null
              }
            }
            if (!opened && ways.none { !it.away }) last = RemoteEvent.Lost(words.noAnswerAway)
            end(last)
        }
        // The screen ends a session that says nothing for a while: a question every so often keeps it, and brings the state back.
        val asking = sender.scheduleWithFixedDelay({ quiet { mine?.takeIf { it === live }?.link?.send(CarrierCommand.Ask) } }, ASK_EVERY_S, ASK_EVERY_S, TimeUnit.SECONDS)
        return Cancel { cancelled = true; asking.cancel(false); val now = mine; if (live === now) live = null; sender.execute { quiet { now?.socket?.close() } } }
    }

    override fun send(command: RemoteCommand) {
        val now = live ?: return
        val carried = carried(command) ?: return
        sender.execute {
            val sent = try { now.link.send(carried) } catch (e: Exception) { false }
            log("sent ${carried.javaClass.simpleName}: $sent")
            if (!sent) quiet { now.socket.close() }       // the reading thread ends and says Lost
        }
    }

    override fun takesAddresses(device: RemoteDevice): Boolean = device.id.startsWith(Transports.CARRIER)

    override fun forgot(device: RemoteDevice): String? {
        val id = device.id.removePrefix(Transports.CARRIER)
        val screen = book.remove(id) ?: return null
        val at = where(id)
        store.write(KEY_WHERE, Rows.encode(Rows.decode(store.read(KEY_WHERE)).filter { it.getOrNull(0) != id }))
        val away = awayOf(id)
        for (key in listOf(KEY_AWAY, KEY_TYPED)) store.write(key, Rows.encode(Rows.decode(store.read(key)).filter { it.getOrNull(0) != id }))
        return listOf(CarrierCrypto.hex(screen.pub), screen.name, at?.first.orEmpty(), (at?.second ?: CarrierWire.PORT).toString(), away.typed, away.reported.joinToString(" ")).joinToString("\t")
    }

    override fun recalled(device: RemoteDevice, kept: String) {
        val parts = kept.split('\t')
        val pub = CarrierCrypto.unhex(parts.getOrNull(0).orEmpty()) ?: return
        val id = device.id.removePrefix(Transports.CARRIER)
        if (CarrierCrypto.fingerprint(pub) != id) return
        book.add(Paired(id, parts.getOrNull(1).orEmpty(), pub))
        parts.getOrNull(2)?.takeIf { it.isNotEmpty() }?.let { where(id, it, parts.getOrNull(3)?.toIntOrNull() ?: CarrierWire.PORT) }
        parts.getOrNull(4)?.let { typeAway(id, it) }
        parts.getOrNull(5)?.split(' ')?.filter { CarrierWire.hostPort(it) != null }?.take(CarrierWire.MAX_REACH)?.let { reported(id, it) }
    }

    /** What is kept to reach a paired screen away from the local network: what the TV gave for itself, and what the person typed. */
    class Away(val reported: List<String>, val typed: String)

    fun awayOf(id: String): Away = Away(
        Rows.decode(store.read(KEY_AWAY)).firstOrNull { it.getOrNull(0) == id }?.drop(1)?.filter { CarrierWire.hostPort(it) != null }?.take(CarrierWire.MAX_REACH) ?: emptyList(),
        Rows.decode(store.read(KEY_TYPED)).firstOrNull { it.getOrNull(0) == id }?.getOrNull(1).orEmpty())

    /**
     * The person's own address for a paired screen (their home's address or a name for it, where
     * the router passes the port on). Empty takes it away. False when it is not an address or a
     * name, or the screen is not paired; nothing is asked of the network here.
     */
    @Synchronized fun typeAway(id: String, text: String): Boolean {
        val wanted = text.trim()
        if (book.find(id) == null || (wanted.isNotEmpty() && typed(wanted) == null)) return false
        val rest = Rows.decode(store.read(KEY_TYPED)).filter { it.getOrNull(0) != id }
        store.write(KEY_TYPED, Rows.encode(if (wanted.isEmpty()) rest else listOf(listOf(id, wanted)) + rest))
        return true
    }

    @Synchronized private fun reported(id: String, addresses: List<String>) {
        val rest = Rows.decode(store.read(KEY_AWAY)).filter { it.getOrNull(0) != id }
        store.write(KEY_AWAY, Rows.encode(if (addresses.isEmpty()) rest else listOf(listOf(id) + addresses) + rest))
    }

    /**
     * A eutube announces itself on the local network under this id at this address. True when the
     * id is a screen this phone is linked to (at this address or a new one). A new address is only
     * noted: the next link is tried there, with the key kept from pairing and no pairing again,
     * and it replaces the old address only once the screen has proven that key. An announcement
     * is a claim anyone on the network can make; one that cannot prove the key is refused, said
     * so, and the old address stays.
     */
    fun seenAt(id: String, host: String, port: Int): Boolean {
        if (book.find(id) == null) return false
        if (where(id) == host to port) seen.remove(id) else seen[id] = host to port
        return true
    }

    fun close() { sender.shutdownNow() }

    private fun where(id: String): Pair<String, Int>? =
        Rows.decode(store.read(KEY_WHERE)).firstOrNull { it.getOrNull(0) == id }?.let { row -> row.getOrNull(1)?.takeIf { it.isNotEmpty() }?.let { it to (row.getOrNull(2)?.toIntOrNull() ?: CarrierWire.PORT) } }

    @Synchronized private fun where(id: String, host: String, port: Int) =
        store.write(KEY_WHERE, Rows.encode(listOf(listOf(id, host, port.toString())) + Rows.decode(store.read(KEY_WHERE)).filter { it.getOrNull(0) != id }))

    private fun thread(name: String, block: () -> Unit) = Thread(block, name).apply { isDaemon = true }.start()
    private inline fun quiet(block: () -> Unit) { try { block() } catch (e: Exception) { } }

    companion object {
        const val KEY_ME = "carrier.me"
        const val KEY_SCREENS = "carrier.screens"
        const val KEY_WHERE = "carrier.where"
        const val KEY_AWAY = "carrier.away"
        const val KEY_TYPED = "carrier.typed"
        const val ASK_EVERY_S = 25L

        /** "host", "host:port", "[v6]" or "[v6]:port" as its two parts; the carrier's own port when none is written. */
        fun split(address: String): Pair<String, Int> =
            if (address.startsWith("[")) address.substring(1).substringBefore(']') to (address.substringAfter("]:", "").toIntOrNull() ?: CarrierWire.PORT)
            else address.substringBefore(':') to (address.substringAfter(':', "").toIntOrNull() ?: CarrierWire.PORT)

        private val NAME = Regex("^(?=.{1,253}$)[A-Za-z0-9]([A-Za-z0-9-]{0,62})(\\.[A-Za-z0-9]([A-Za-z0-9-]{0,62}))+$")

        /**
         * What the person may type as a paired TV's address outside the local network: a number
         * address (IPv4, or IPv6 in square brackets) or a name with a dot in it, with or without
         * ":port". Never a scheme, a path, a space or a name of one word. As it is to be kept, or null.
         */
        fun typed(text: String): String? {
            val wanted = text.trim()
            if (wanted.isEmpty() || wanted.length > 270) return null
            val bare = if (wanted.startsWith("[")) wanted.endsWith("]") else !wanted.contains(':')
            val full = if (bare) wanted + ":" + CarrierWire.PORT else wanted
            if (CarrierWire.hostPort(full) != null) return wanted
            if (wanted.startsWith("[")) return null
            val host = full.substringBeforeLast(':')
            val port = full.substringAfterLast(':').takeIf { it.length in 1..5 && it.all { c -> c in '0'..'9' } }?.toInt() ?: return null
            if (port !in 1..65535 || !NAME.matches(host) || host.substringAfterLast('.').all { it in '0'..'9' }) return null
            return wanted
        }

        fun phase(state: Int): TvPhase = when (state) { 1 -> TvPhase.PLAYING; 2 -> TvPhase.PAUSED; 3 -> TvPhase.BUFFERING; else -> TvPhase.IDLE }

        /** The remote's words in the carrier's; null for what cannot be said (an id that is not YouTube's with no address). */
        fun carried(command: RemoteCommand): CarrierCommand? = when (command) {
            is RemoteCommand.PlayNow -> item(command.videoId, command.address)?.let { (id, address) -> CarrierCommand.Play(id, address, CarrierWire.words(command.title, CarrierWire.MAX_TITLE), command.positionMs.coerceAtLeast(0)) }
            is RemoteCommand.AddToQueue -> item(command.videoId, command.address)?.let { (id, address) -> CarrierCommand.Queue(id, address, CarrierWire.words(command.title, CarrierWire.MAX_TITLE)) }
            RemoteCommand.Play -> CarrierCommand.Resume
            RemoteCommand.Pause -> CarrierCommand.Pause
            is RemoteCommand.SeekTo -> CarrierCommand.Seek(command.positionMs.coerceAtLeast(0))
            RemoteCommand.Next -> CarrierCommand.Next
            RemoteCommand.Previous -> CarrierCommand.Previous
            is RemoteCommand.SetVolume -> CarrierCommand.Volume(command.percent.coerceIn(0, 100))
            RemoteCommand.Stop -> CarrierCommand.Stop
        }

        private fun item(videoId: String, address: String?): Pair<String?, String?>? =
            if (address != null) CarrierWire.address(address)?.let { null to it } else CarrierWire.videoId(videoId)?.let { it to null }
    }
}
