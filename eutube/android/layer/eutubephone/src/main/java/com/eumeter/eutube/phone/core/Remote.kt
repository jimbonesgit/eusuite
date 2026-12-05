package com.eumeter.eutube.phone.core

/** A screen this phone was linked to: the transport's own id for it, and the name shown. */
data class RemoteDevice(val id: String, val name: String)

/** What a remote can ask of a screen. Times are milliseconds, volume is 0–100. */
sealed class RemoteCommand {
    /**
     * Play this now; it replaces what the screen was playing and its queue. [address] and
     * [title] are only filled for a screen that takes them ([RemoteTransport.takesAddresses]):
     * with an address, [videoId] is that address again and names no video of YouTube's.
     */
    data class PlayNow(val videoId: String, val positionMs: Long = 0, val address: String? = null, val title: String = "") : RemoteCommand()
    data class AddToQueue(val videoId: String, val address: String? = null, val title: String = "") : RemoteCommand()
    object Play : RemoteCommand()
    object Pause : RemoteCommand()
    data class SeekTo(val positionMs: Long) : RemoteCommand()
    object Next : RemoteCommand()
    object Previous : RemoteCommand()
    data class SetVolume(val percent: Int) : RemoteCommand()
    object Stop : RemoteCommand()
}

enum class TvPhase { IDLE, PLAYING, PAUSED, BUFFERING }

/** What a screen tells its remote. */
sealed class RemoteEvent {
    /** The session is open: commands are heard from here on. */
    object Connected : RemoteEvent()
    /** [title] only from a screen that says it (a eutube over our carrier). */
    data class NowPlaying(val videoId: String?, val phase: TvPhase, val positionMs: Long, val durationMs: Long, val title: String? = null) : RemoteEvent()
    data class StateChanged(val phase: TvPhase, val positionMs: Long, val durationMs: Long) : RemoteEvent()
    data class Volume(val percent: Int) : RemoteEvent()
    /** The session ended and not by our asking. */
    data class Lost(val message: String) : RemoteEvent()
    /** The screen itself went away (its app was closed). */
    object ScreenGone : RemoteEvent()
}

/**
 * What carries a remote's commands to a screen and the screen's state back. The rules below know
 * nothing of how: the real one today speaks the protocol SmartTube's receiver already listens to
 * (data/LoungeRemote); the tests use a fake; a carrier of our own can take its place
 * (eutube/docs/remote.md). Every answer comes on the caller's thread.
 */
interface RemoteTransport {
    /** Which screen shows this code. */
    fun pair(code: String, onResult: (RemoteDevice) -> Unit, onError: (String) -> Unit): Cancel
    /** Opens a session; events come until it is cancelled or [RemoteEvent.Lost] / [RemoteEvent.ScreenGone]. */
    fun connect(device: RemoteDevice, onEvent: (RemoteEvent) -> Unit): Cancel
    /** To the open session. A command that cannot be delivered ends the session with [RemoteEvent.Lost]. */
    fun send(command: RemoteCommand)

    /**
     * A eutube on the local network, at the address it shows, never linked before. Both ends
     * work out a short code; [onCode] gets it with the answer to give once the person has
     * compared it with the TV's (true = the same). Nothing is linked unless the person says so
     * here and allows it at the TV.
     */
    fun pairAt(address: String, onCode: (code: String, answer: (Boolean) -> Unit) -> Unit, onResult: (RemoteDevice) -> Unit, onError: (String) -> Unit): Cancel {
        onError(""); return Cancel.NONE
    }

    /** True for a screen that plays an http(s) media address as well as a video of YouTube's. */
    fun takesAddresses(device: RemoteDevice): Boolean = false

    /** The person forgot this screen: whatever was kept to reach it is dropped. Returns what [recalled] needs to bring it back. */
    fun forgot(device: RemoteDevice): String? = null
    /** Undo of [forgot]. */
    fun recalled(device: RemoteDevice, kept: String) {}
}

/** Two transports as one: a eutube's own carrier for the screens linked over it (ids starting [CARRIER]), the other for the rest. */
class Transports(private val other: RemoteTransport, private val carrier: RemoteTransport) : RemoteTransport {
    private var current: RemoteTransport = other
    private fun of(device: RemoteDevice) = if (device.id.startsWith(CARRIER)) carrier else other
    override fun pair(code: String, onResult: (RemoteDevice) -> Unit, onError: (String) -> Unit) = other.pair(code, onResult, onError)
    override fun pairAt(address: String, onCode: (String, (Boolean) -> Unit) -> Unit, onResult: (RemoteDevice) -> Unit, onError: (String) -> Unit) = carrier.pairAt(address, onCode, onResult, onError)
    override fun connect(device: RemoteDevice, onEvent: (RemoteEvent) -> Unit): Cancel { current = of(device); return current.connect(device, onEvent) }
    override fun send(command: RemoteCommand) = current.send(command)
    override fun takesAddresses(device: RemoteDevice) = of(device).takesAddresses(device)
    override fun forgot(device: RemoteDevice) = of(device).forgot(device)
    override fun recalled(device: RemoteDevice, kept: String) = of(device).recalled(device, kept)
    companion object { const val CARRIER = "eu:" }
}

enum class Link { OFF, PAIRING, CONNECTING, ON, FAILED }

/** Something this phone sent to the screen: the screen only names videos by id, so the title is kept here. */
data class Queued(val videoId: String, val title: String, /** A media address instead of a video of YouTube's; [videoId] is then the same address. */ val address: String? = null)

/** Everything the remote screen draws. */
data class RemoteUi(
    val devices: List<RemoteDevice> = emptyList(),
    val link: Link = Link.OFF,
    /** The screen being linked to or controlled. */
    val device: RemoteDevice? = null,
    val phase: TvPhase = TvPhase.IDLE,
    /** What the screen says it is playing. */
    val videoId: String? = null,
    val positionMs: Long = 0,
    val durationMs: Long = 0,
    /** Null until the screen has said. */
    val volume: Int? = null,
    /** What this phone sent, in order. Not what another remote added: the screen does not say. */
    val queue: List<Queued> = emptyList(),
    /** Chosen to play on a screen, waiting for one to be linked. */
    val waiting: Queued? = null,
    /** Why the link failed, in the transport's words; null with [screenGone]. */
    val error: String? = null,
    val screenGone: Boolean = false,
    /** The code typed is not twelve digits. */
    val codeProblem: Boolean = false,
    /** Linking a eutube: the code both ends worked out, for the person to compare with the TV's. */
    val compare: String? = null,
    /** The address typed for a eutube is not one on a local network. */
    val addressProblem: Boolean = false,
    /** What the screen calls what it plays, when it says. */
    val saidTitle: String? = null,
) {
    val connected: Boolean get() = link == Link.ON
    /** The title of what plays, when this phone sent it. */
    val title: String? get() = queue.firstOrNull { it.videoId == videoId }?.title?.takeIf { it.isNotEmpty() } ?: saidTitle?.takeIf { it.isNotEmpty() }
    val canSeek: Boolean get() = connected && videoId != null && durationMs > 0
    val offersPause: Boolean get() = phase == TvPhase.PLAYING || phase == TvPhase.BUFFERING
}

/**
 * The remote's rules: the screens the person linked, linking by the code a screen shows, "play
 * this on the TV" from a card (kept until a screen is linked, then sent), the transport controls,
 * and where playback stands between the screen's reports.
 */
class RemoteModel(
    private val transport: RemoteTransport,
    private val store: TextStore,
    private val now: () -> Long,
    private val onChange: (RemoteUi) -> Unit,
) {
    var ui = RemoteUi(devices = load())
        private set

    private var session: Cancel = Cancel.NONE
    private var pairing: Cancel = Cancel.NONE
    private val forgotten = HashMap<String, String?>()
    private var sameCode: ((Boolean) -> Unit)? = null
    private var generation = 0       // the link whose answers are still wanted
    private var basePositionMs = 0L  // where the screen said it was…
    private var baseAt = 0L          // …and when it said so

    // ── linking ──

    /** The code a screen shows under "Link with TV code". False when it is not a code (nothing is asked). */
    fun pair(codeText: String): Boolean {
        val code = pairingCode(codeText)
        if (code == null) { set(ui.copy(codeProblem = true)); return false }
        close()
        val mine = ++generation
        set(ui.copy(link = Link.PAIRING, device = null, error = null, screenGone = false, codeProblem = false))
        pairing = transport.pair(code,
            onResult = { device -> if (mine == generation) { remember(device); connect(device) } },
            onError = { message -> if (mine == generation) set(ui.copy(link = Link.FAILED, error = message)) })
        return true
    }

    /** The field changed: the complaint about the last code leaves. */
    fun codeEdited() { if (ui.codeProblem || ui.addressProblem) set(ui.copy(codeProblem = false, addressProblem = false)) }

    /** A eutube on the local network, by the address its screen shows. False when the text is no such address (nothing is asked). */
    fun pairAt(addressText: String): Boolean {
        val address = screenAddress(addressText)
        if (address == null) { set(ui.copy(addressProblem = true)); return false }
        close()
        val mine = ++generation
        set(ui.copy(link = Link.PAIRING, device = null, error = null, screenGone = false, codeProblem = false, addressProblem = false, compare = null))
        pairing = transport.pairAt(address,
            onCode = { code, answer -> if (mine == generation) { sameCode = answer; set(ui.copy(compare = code)) } else answer(false) },
            onResult = { device -> if (mine == generation) { sameCode = null; set(ui.copy(compare = null)); remember(device); connect(device) } },
            onError = { message -> if (mine == generation) { sameCode = null; set(ui.copy(link = Link.FAILED, error = message, compare = null)) } })
        return true
    }

    /** The person compared the code with the TV's. Not the same: nothing is linked, and the screen is told no. */
    fun codeIsSame(same: Boolean) {
        val answer = sameCode ?: return
        sameCode = null
        if (same) { set(ui.copy(compare = null)); answer(true) }
        else { answer(false); close(); generation++; set(ui.copy(link = Link.OFF, compare = null)) }
    }

    fun connect(device: RemoteDevice) {
        close()
        val mine = ++generation
        set(ui.copy(link = Link.CONNECTING, device = device, error = null, screenGone = false, codeProblem = false,
            phase = TvPhase.IDLE, videoId = null, positionMs = 0, durationMs = 0, volume = null, queue = emptyList()))
        session = transport.connect(device) { event -> if (mine == generation) on(event) }
    }

    /** After a failure: the same screen again. */
    fun retry() { ui.device?.let { connect(it) } }

    fun disconnect() {
        close(); generation++
        set(RemoteUi(devices = ui.devices))
    }

    /** The screen leaves the list; if it is the one linked, the link ends. */
    fun forget(device: RemoteDevice) {
        val current = ui.device?.id == device.id
        if (current) { close(); generation++ }
        val left = ui.devices.filter { it.id != device.id }
        save(left)
        forgotten[device.id] = transport.forgot(device)
        set(if (current) RemoteUi(devices = left) else ui.copy(devices = left))
    }

    /** Undo of [forget]: the screen is known again, at [at] in the list. The link it had is not reopened. */
    fun putBack(device: RemoteDevice, at: Int) {
        if (ui.devices.any { it.id == device.id }) return
        forgotten.remove(device.id)?.let { transport.recalled(device, it) }
        val next = ui.devices.toMutableList().also { it.add(at.coerceIn(0, it.size), device) }
        save(next)
        set(ui.copy(devices = next))
    }

    fun rename(device: RemoteDevice, name: String) {
        val wanted = name.trim()
        if (wanted.isEmpty()) return
        val renamed = ui.devices.map { if (it.id == device.id) it.copy(name = wanted) else it }
        save(renamed)
        set(ui.copy(devices = renamed, device = ui.device?.let { if (it.id == device.id) it.copy(name = wanted) else it }))
    }

    /** A screen linked again keeps the name the person gave it, and goes first. */
    private fun remember(device: RemoteDevice) {
        val known = ui.devices.firstOrNull { it.id == device.id }
        val kept = known ?: device.copy(name = device.name.trim().ifEmpty { device.id })
        val next = listOf(kept) + ui.devices.filter { it.id != device.id }
        save(next)
        set(ui.copy(devices = next))
    }

    // ── sending ──

    /**
     * "Play on TV" from a card. True when it was sent, or will be as soon as the link in progress
     * (or to the only screen known) opens. False when the person has to choose or link a screen
     * first: the card waits meanwhile ([RemoteUi.waiting]).
     */
    fun playOn(card: Card): Boolean = offer(card, queue = false)

    /** As [playOn], but behind what the screen is playing when it is playing something. */
    fun queueOn(card: Card): Boolean = offer(card, queue = true)

    /**
     * Whether "Play on TV" is offered for this card: any video of YouTube's; a thing from one of
     * the person's sources only when it has an address that plays as it is and a screen that
     * takes addresses is linked or known.
     */
    fun offers(card: Card): Boolean = canSend(card) || (address(card) != null && (ui.device?.let { ui.link != Link.FAILED && transport.takesAddresses(it) } == true || ui.devices.any { transport.takesAddresses(it) }))

    private fun offer(card: Card, queue: Boolean): Boolean {
        val address = if (canSend(card)) null else (address(card) ?: return false)
        val item = if (address == null) Queued(card.videoId, card.title) else Queued(address, card.title, address)
        fun takes(device: RemoteDevice?) = address == null || (device != null && transport.takesAddresses(device))
        return when (ui.link) {
            Link.ON -> {
                if (!takes(ui.device)) return false
                if (queue && ui.videoId != null && ui.phase != TvPhase.IDLE) add(item) else play(item); true
            }
            Link.PAIRING, Link.CONNECTING -> { if (ui.device != null && !takes(ui.device)) return false; set(ui.copy(waiting = item)); true }
            Link.OFF, Link.FAILED -> {
                set(ui.copy(waiting = item))
                val only = ui.devices.filter { takes(it) }.singleOrNull()
                if (only != null) { connect(only); true } else false
            }
        }
    }

    /** The person changed their mind about what waits for a screen. */
    fun dropWaiting() { if (ui.waiting != null) set(ui.copy(waiting = null)) }

    private fun play(item: Queued) {
        transport.send(if (rich()) RemoteCommand.PlayNow(item.videoId, 0, item.address, item.title) else RemoteCommand.PlayNow(item.videoId))
        stamp(0)
        set(ui.copy(queue = listOf(item), waiting = null, videoId = item.videoId, phase = TvPhase.BUFFERING, positionMs = 0, durationMs = 0))
    }

    private fun add(item: Queued) {
        if (ui.queue.any { it.videoId == item.videoId }) { set(ui.copy(waiting = null)); return }
        transport.send(if (rich()) RemoteCommand.AddToQueue(item.videoId, item.address, item.title) else RemoteCommand.AddToQueue(item.videoId))
        set(ui.copy(queue = ui.queue + item, waiting = null))
    }

    /** The linked screen takes a title and an address with what it is told to play. */
    private fun rich(): Boolean = ui.device?.let { transport.takesAddresses(it) } == true

    fun playPause() {
        if (!ui.connected) return
        transport.send(if (ui.offersPause) RemoteCommand.Pause else RemoteCommand.Play)
    }

    fun seekTo(positionMs: Long) {
        if (!ui.canSeek) return
        val to = positionMs.coerceIn(0, ui.durationMs)
        transport.send(RemoteCommand.SeekTo(to))
        stamp(to)
        set(ui.copy(positionMs = to))
    }

    fun skip(seconds: Int) { if (ui.canSeek) seekTo(position() + seconds * 1000L) }

    fun volume(percent: Int) {
        if (!ui.connected) return
        val to = percent.coerceIn(0, 100)
        transport.send(RemoteCommand.SetVolume(to))
        set(ui.copy(volume = to))
    }

    /** A step up or down from where the screen said its volume is; nothing until it has said. */
    fun volumeBy(delta: Int) { ui.volume?.let { volume(it + delta) } }

    fun next() { if (ui.connected) transport.send(RemoteCommand.Next) }
    fun previous() { if (ui.connected) transport.send(RemoteCommand.Previous) }

    /** The screen stops playing; the link stays. */
    fun stop() {
        if (!ui.connected) return
        transport.send(RemoteCommand.Stop)
        set(ui.copy(phase = TvPhase.IDLE, videoId = null, positionMs = 0, durationMs = 0, queue = emptyList()))
    }

    // ── what the screen says ──

    private fun on(event: RemoteEvent) {
        when (event) {
            RemoteEvent.Connected -> {
                set(ui.copy(link = Link.ON, error = null, screenGone = false))
                // What waited for a screen goes to it, unless it is an address and this screen takes none.
                ui.waiting?.let { if (it.address == null || rich()) play(it) }
            }
            is RemoteEvent.NowPlaying -> {
                if (event.videoId.isNullOrEmpty()) set(ui.copy(videoId = null, phase = TvPhase.IDLE, positionMs = 0, durationMs = 0, saidTitle = null))
                else {
                    stamp(event.positionMs)
                    set(ui.copy(videoId = event.videoId, phase = event.phase, positionMs = event.positionMs.coerceAtLeast(0), durationMs = event.durationMs.coerceAtLeast(0), saidTitle = event.title))
                }
            }
            is RemoteEvent.StateChanged -> {
                stamp(event.positionMs)
                // A report without a length keeps the one already known.
                set(ui.copy(phase = event.phase, positionMs = event.positionMs.coerceAtLeast(0), durationMs = if (event.durationMs > 0) event.durationMs else ui.durationMs))
            }
            is RemoteEvent.Volume -> set(ui.copy(volume = event.percent.coerceIn(0, 100)))
            is RemoteEvent.Lost -> { close(); generation++; set(ui.copy(link = Link.FAILED, error = event.message, phase = TvPhase.IDLE)) }
            RemoteEvent.ScreenGone -> { close(); generation++; set(ui.copy(link = Link.FAILED, error = null, screenGone = true, phase = TvPhase.IDLE, videoId = null, queue = emptyList())) }
        }
    }

    /** Called a few times a second while the remote is on screen: the position runs on between reports. */
    fun tick() {
        if (!ui.connected || ui.phase != TvPhase.PLAYING) return
        val at = position()
        if (at / 500 != ui.positionMs / 500) set(ui.copy(positionMs = at))
    }

    private fun position(): Long {
        if (ui.phase != TvPhase.PLAYING) return ui.positionMs
        val at = basePositionMs + (now() - baseAt)
        return if (ui.durationMs > 0) at.coerceIn(0, ui.durationMs) else at.coerceAtLeast(0)
    }

    private fun stamp(positionMs: Long) { basePositionMs = positionMs.coerceAtLeast(0); baseAt = now() }

    private fun close() {
        sameCode = null
        pairing.cancel(); pairing = Cancel.NONE
        session.cancel(); session = Cancel.NONE
    }

    private fun load(): List<RemoteDevice> =
        Rows.decode(store.read(KEY)).mapNotNull { row -> row.getOrNull(0)?.takeIf { it.isNotEmpty() }?.let { RemoteDevice(it, row.getOrNull(1).orEmpty().ifEmpty { it }) } }

    private fun save(devices: List<RemoteDevice>) = store.write(KEY, Rows.encode(devices.map { listOf(it.id, it.name) }))

    private fun set(next: RemoteUi) {
        if (next == ui) return
        ui = next
        onChange(next)
    }

    companion object {
        const val KEY = "remote.devices"
        const val CODE_DIGITS = 12

        /** Only YouTube's videos can be sent: a screen is told an id and fetches the video itself. */
        fun canSend(card: Card): Boolean = !card.fromSource && card.videoId.isNotEmpty()

        /** The address that plays as it is of a thing from one of the person's sources; null for anything else. */
        fun address(card: Card): String? = card.mediaUrl?.takeIf { card.fromSource && (it.startsWith("https://", true) || it.startsWith("http://", true)) && it.length <= 2048 }

        /**
         * "192.168.1.20" or "192.168.1.20:47216" as typed, when it is a private IPv4 address (the
         * only kind a eutube listens on); null otherwise. Names are not taken: nothing is looked up.
         */
        fun screenAddress(text: String): String? {
            val parts = text.trim().split(':')
            if (parts.size > 2) return null
            val numbers = parts[0].split('.').map { it.toIntOrNull()?.takeIf { n -> n in 0..255 } ?: return null }
            if (numbers.size != 4 || parts[0].any { it !in '0'..'9' && it != '.' }) return null
            val local = numbers[0] == 10 || (numbers[0] == 172 && numbers[1] in 16..31) || (numbers[0] == 192 && numbers[1] == 168) || (numbers[0] == 169 && numbers[1] == 254) || numbers[0] == 127
            if (!local) return null
            val port = if (parts.size == 2) (parts[1].toIntOrNull()?.takeIf { it in 1..65535 } ?: return null) else null
            return numbers.joinToString(".") + (port?.let { ":$it" } ?: "")
        }

        /** The twelve digits of a code however it was typed ("123 456 789 012", "123-456-…"); null when it is not one. */
        fun pairingCode(text: String): String? {
            if (text.any { it !in '0'..'9' && !it.isWhitespace() && it != '-' && it != '–' && it != '.' }) return null
            return text.filter { it in '0'..'9' }.takeIf { it.length == CODE_DIGITS }
        }

        /** "123 456 789 012" while it is being typed: groups of three. */
        fun showCode(text: String): String = text.filter { it in '0'..'9' }.take(CODE_DIGITS).chunked(3).joinToString(" ")
    }
}
