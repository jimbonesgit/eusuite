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
) : RemoteTransport {
    class Words(val noAnswer: String = "no answer at this address", val ended: String = "the link ended", val unknown: String = "this TV is not linked any more", val refused: String = "not linked: the TV did not allow it",
        val notSame: String = "what answered at the new address did not prove it is the TV this phone is linked to; nothing was changed")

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

    private fun dial(host: String, port: Int, events: CarrierRemote.Events, drive: (CarrierRemote.Link, Closeable) -> Unit) =
        CarrierSocket.dial(remote, host, port, events, open = sockets, drive = drive)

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
        if (screen == null || at == null) { post { onEvent(RemoteEvent.Lost(words.unknown)) }; return Cancel.NONE }
        var cancelled = false
        var over = false
        var mine: Live? = null
        fun end(event: RemoteEvent) { if (!over) { over = true; post { if (!cancelled) onEvent(event) } } }
        thread("eutube-carrier-link") {
            var opened = false
            try {
                dial(at.first, at.second, object : CarrierRemote.Events {
                    override fun code(code: String) {}
                    override fun opened(screen: Paired) {
                        opened = true
                        live = mine
                        if (trial != null) { seen.remove(screen.id, trial); where(screen.id, trial.first, trial.second); log("session: followed ${screen.id.take(8)} to its new address") }
                        log("session: open with ${screen.id.take(8)}")
                        post { if (!cancelled) onEvent(RemoteEvent.Connected) }
                        val now = mine
                        sender.execute { quiet { now?.link?.send(CarrierCommand.Ask) } }
                    }
                    override fun report(report: CarrierReport) {
                        when (report) {
                            is CarrierReport.Now -> post { if (!cancelled && !over) onEvent(RemoteEvent.NowPlaying(report.videoId ?: report.address, phase(report.state), report.positionMs, report.durationMs, report.title.takeIf { it.isNotEmpty() })) }
                            is CarrierReport.Volume -> post { if (!cancelled && !over) onEvent(RemoteEvent.Volume(report.percent)) }
                            CarrierReport.Bye -> { log("session: the screen ended it"); end(RemoteEvent.ScreenGone) }
                        }
                    }
                }) { link, socket -> mine = Live(link, socket); if (cancelled) socket.close() else link.open(screen) }
                log("session: closed")
                if (!opened && trial != null) { seen.remove(screen.id, trial); log("session: the new address did not prove the key; refused") }
                end(RemoteEvent.Lost(if (opened) words.ended else if (trial != null) words.notSame else words.unknown))
            } catch (e: Exception) {
                log("session: failed (${e.javaClass.simpleName})")
                if (!opened && trial != null) seen.remove(screen.id, trial)
                end(RemoteEvent.Lost(if (opened) words.ended else words.noAnswer))
            } finally {
                if (live === mine) live = null
            }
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
        return listOf(CarrierCrypto.hex(screen.pub), screen.name, at?.first.orEmpty(), (at?.second ?: CarrierWire.PORT).toString()).joinToString("\t")
    }

    override fun recalled(device: RemoteDevice, kept: String) {
        val parts = kept.split('\t')
        val pub = CarrierCrypto.unhex(parts.getOrNull(0).orEmpty()) ?: return
        val id = device.id.removePrefix(Transports.CARRIER)
        if (CarrierCrypto.fingerprint(pub) != id) return
        book.add(Paired(id, parts.getOrNull(1).orEmpty(), pub))
        parts.getOrNull(2)?.takeIf { it.isNotEmpty() }?.let { where(id, it, parts.getOrNull(3)?.toIntOrNull() ?: CarrierWire.PORT) }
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
        const val ASK_EVERY_S = 25L

        fun split(address: String): Pair<String, Int> = address.substringBefore(':') to (address.substringAfter(':', "").toIntOrNull() ?: CarrierWire.PORT)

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
