package com.eumeter.eusync.desktop.nearby

import com.eumeter.common.LinkFamily
import com.eumeter.common.LinkFrames
import com.eumeter.common.LinkHome
import com.eumeter.common.LinkHost
import com.eumeter.common.LinkSession
import com.eumeter.common.LinkState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.Writer
import java.util.concurrent.TimeUnit

/** The line to the phone: started with somewhere to put what arrives, written to a line at a time. */
interface NearbyWire {
    fun start(onLine: (String) -> Unit)
    fun write(line: String)
    fun stop()
}

/**
 * The real line: the Bluetooth helper (resources/nearby-link.py, BlueZ's
 * ProfileManager1), one process, lines through its pipes. Its own words begin
 * with '#': #ready, #up, #down, #err …; `#drop` written to it closes the
 * phone's connection, `#audio keep` / `#audio quiet` is the person's switch
 * for the phone's sound ([NearbyDesk.setPhoneAudio]).
 */
class HelperWire(
    private val dir: File,
    private val address: String,
    /** The person's switch "Play the phone's sound and calls through this computer", read each time the helper starts. */
    private val phoneAudio: () -> Boolean = { false },
) : NearbyWire {
    @Volatile private var proc: Process? = null
    @Volatile private var out: Writer? = null
    @Volatile private var stopped = false

    override fun start(onLine: (String) -> Unit) {
        Thread({
            while (!stopped) {
                try {
                    val p = ProcessBuilder(listOf("python3", script(dir).path, address) + if (phoneAudio()) listOf("--phone-audio") else emptyList()).redirectError(ProcessBuilder.Redirect.DISCARD).start()
                    proc = p; out = p.outputStream.bufferedWriter()
                    p.inputStream.bufferedReader().forEachLine(onLine)
                } catch (t: Throwable) { onLine("#err This computer cannot run the Bluetooth helper (python3 with dbus and gi).") }
                out = null
                if (!stopped) { onLine("#down"); runCatching { Thread.sleep(15_000) } }
            }
        }, "eusync-nearby-helper").apply { isDaemon = true }.start()
        Runtime.getRuntime().addShutdownHook(Thread { proc?.destroy() })
    }

    override fun write(line: String) { runCatching { synchronized(this) { out?.apply { write(line); write("\n"); flush() } } } }
    override fun stop() { stopped = true; proc?.destroy() }

    companion object {
        /** The helper, laid out of the program's own resources (and again when it changes). */
        fun script(dir: File): File = File(dir.apply { mkdirs() }, "nearby-link.py").also { f ->
            val body = HelperWire::class.java.getResourceAsStream("/nearby-link.py")!!.readBytes()
            if (!f.exists() || !f.readBytes().contentEquals(body)) f.writeBytes(body)
        }

        /** The devices this computer is paired with: (address, name); null = the helper could not be run. */
        fun paired(dir: File): List<Pair<String, String>>? = runCatching {
            val p = ProcessBuilder("python3", script(dir).path, "--list").redirectError(ProcessBuilder.Redirect.DISCARD).start()
            val lines = p.inputStream.bufferedReader().readLines()
            p.waitFor(5, TimeUnit.SECONDS)
            if (p.exitValue() != 0 && lines.none { it.startsWith("{") }) return@runCatching null
            lines.mapNotNull { l -> runCatching { JSONObject(l).let { it.getString("addr") to it.getString("name") } }.getOrNull() }
        }.getOrNull()
    }
}

/** What the computer end does with the world outside it: kept apart so the tests run headless. */
interface NearbyPorts {
    fun setClipboard(text: String)
    fun clipboard(): String?
    /** Opens a web address or a family link with the person's own handler. */
    fun open(url: String)
    fun notify(title: String, body: String, click: (() -> Unit)? = null)
    /** Where files from the phone land ("Downloads/From phone"). */
    fun landing(): File
    /** One request to eumessages' family socket (`linkIn`); its answer, or null when absent. */
    fun toEumessages(req: JSONObject): JSONObject?
    fun showWindow()
    fun openFolder(dir: File)
}

/**
 * THE COMPUTER END OF THE DEVICE LINK (docs/DEVICE_LINK.md), owned by eusync:
 * eu-common's [LinkSession] over the Bluetooth helper, the family's way to it
 * (family socket ops, [LinkFamily]), and what arrives put where it belongs.
 * Runs the helper only while Nearby is on and a phone is chosen.
 */
class NearbyDesk(
    val home: LinkHome,
    private val myName: () -> String,
    private val ports: NearbyPorts,
    private val wireFor: (String) -> NearbyWire,
    v1WaitMs: Long = 4_000,
) {
    private val _state = MutableStateFlow<LinkState?>(null)
    /** Where the link stands (null before the first word). */
    val state: StateFlow<LinkState?> = _state
    /** The helper's own word when no phone is connected ("Waiting for …", or why it can't run). */
    val helperNote = MutableStateFlow("")
    /** Bumped when a switch, the choice of phone or the key changes (settings redraw). */
    val version = MutableStateFlow(0L)

    @Volatile private var wire: NearbyWire? = null
    @Volatile private var conn = -1
    @Volatile private var code: Triple<String, String, Long>? = null

    private val host = object : LinkHost {
        override fun deliver(ch: String, frame: JSONObject) {
            val peer = peerName()
            when (ch) {
                LinkFrames.MSG -> ports.toEumessages(JSONObject().put("op", LinkFamily.IN).put("line", frame.toString()))
                // whatever the phone sent: only a web address or a family link is ever handed on, and exactly what was checked
                LinkFrames.OPEN -> LinkFrames.openTarget(frame.optString("url"))?.let { ports.open(it) }
                LinkFrames.CLIP -> {
                    val text = frame.optString("text").take(LinkFrames.CLIP_CAP)
                    if (text.isNotEmpty()) {
                        ports.setClipboard(text)
                        ports.notify("Copied from $peer", LinkFrames.firstLine(text))
                    }
                }
                LinkFrames.CODE -> frame.optString("code").filter { it.isLetterOrDigit() }.take(12).takeIf { it.isNotEmpty() }?.let {
                    code = Triple(it, frame.optString("from").ifBlank { peer }, System.currentTimeMillis())
                }
            }
        }

        override fun fileArrived(part: File, name: String, mime: String) {
            val dir = ports.landing().apply { mkdirs() }
            val dest = LinkFrames.freeFile(dir, name)
            val moved = runCatching { part.renameTo(dest) || run { part.copyTo(dest); part.delete() } }.getOrDefault(false)
            if (moved) ports.notify("Received ${dest.name}", "From ${peerName()}, in ${dir.parentFile?.name ?: ""} › ${dir.name}.") { ports.openFolder(dir) }
            else ports.notify("${name} could not be saved", "It arrived from ${peerName()} but ${dir.path} could not be written.")
        }

        override fun fileSent(name: String) { ports.notify("Sent $name", "To ${peerName()}.") }
        override fun fileFailed(name: String, why: String) { ports.notify("$name was not sent", why) }

        override fun msgUp(up: Boolean) {
            ports.toEumessages(JSONObject().put("op", LinkFamily.IN).put("event", if (up) "up" else "down"))
        }

        override fun pairing(code: String) {
            ports.notify("Pair with ${peerName()}?", "Check that the phone shows $code, then confirm in eusync on both.") { ports.showWindow() }
            // it waits on the person, so eusync's window comes forward: a notice alone was missed (Jim, 2026-12-23).
            // ONCE, kept over a restart, until the person has done something about it here: a phone never paired asks
            // again at every return into reach, which is every time the computer wakes (Jim, 2026-12-26). The notice
            // above comes each time, and the code stands on the Nearby page.
            if (!home.codeRaised) { home.codeRaised = true; ports.showWindow() }
        }

        override fun changed(state: LinkState) { _state.value = state }
    }

    val session = LinkSession(home, phone = false, myName = myName, host = host, v1WaitMs = v1WaitMs)

    private fun peerName() = _state.value?.peer?.takeIf { it.isNotBlank() } ?: home.peerName.ifBlank { home.deviceName }.ifBlank { "the phone" }

    // ── the person's choices ─────────────────────────────────────────────

    /** Starts the helper when Nearby is on and a phone is chosen (idempotent). */
    @Synchronized
    fun start() {
        if (wire != null || !home.on || home.deviceAddr.isBlank()) return
        helperNote.value = "Looking for ${home.deviceName.ifBlank { "the phone" }}…"
        wire = wireFor(home.deviceAddr).also { it.start(::heard) }
    }

    @Synchronized
    fun stop() {
        wire?.stop(); wire = null
        session.detached()
        helperNote.value = ""
    }

    fun setOn(on: Boolean) { home.on = on; home.codeRaised = false; if (on) start() else stop(); bump() }

    fun choose(addr: String, name: String) {
        stop()
        if (addr != home.deviceAddr) home.clearOutbox()
        home.chooseDevice(addr, name)
        home.codeRaised = false
        start(); bump()
    }

    fun setChannel(ch: String, on: Boolean) { home.setChannel(ch, on); session.switchesChanged(); bump() }

    /**
     * "Play the phone's sound and calls through this computer". Off (as it starts): the helper closes the chosen
     * phone's music and call connections to this computer for as long as it runs. On: it leaves them alone.
     */
    fun setPhoneAudio(on: Boolean) {
        home.phoneAudio = on
        wire?.write(if (on) "#audio keep" else "#audio quiet")
        bump()
    }

    fun confirm(same: Boolean) { home.codeRaised = false; session.confirmPairing(same) }

    /** Forgets the phone's key: the next connection asks for a code again. */
    fun forget() {
        home.forgetPeer()
        home.codeRaised = false
        wire?.write("#drop")
        session.detached()
        bump()
    }

    private fun bump() { version.value = version.value + 1 }

    // ── the helper's lines ───────────────────────────────────────────────

    internal fun heard(l: String) {
        if (l.startsWith("#")) {
            when {
                l == "#ready" -> helperNote.value = "Waiting for ${home.deviceName.ifBlank { "the phone" }} to connect."
                l == "#up" -> { helperNote.value = ""; val w = wire; conn = session.attach({ line -> (w ?: wire)?.write(line) }, { (w ?: wire)?.write("#drop") }) }
                l == "#down" -> { session.detached(conn); helperNote.value = "${home.deviceName.ifBlank { "The phone" }} is out of reach." }
                l.startsWith("#err ") -> { session.detached(conn); helperNote.value = l.removePrefix("#err ") }
            }
            return
        }
        session.heard(l, conn)
    }

    // ── for the family (socket ops) ──────────────────────────────────────

    /** hello's offers while on: `nearby`, and `nearby.<ch>` for each channel switched on here. */
    fun liveOffers(): List<String> =
        if (!home.on) emptyList() else listOf(LinkFamily.OFFER) + home.onChannels().map { LinkFamily.offer(it) }

    /** Where it stands, in one line for settings and status. */
    fun line(): String {
        if (!home.on) return ""
        if (home.deviceAddr.isBlank()) return "Choose your phone above."
        val s = _state.value ?: session.state
        return if (s.phase == LinkSession.Phase.IDLE) helperNote.value.ifBlank { s.line } else s.line
    }

    private fun why(ch: String): String {
        val s = session.state
        return LinkFamily.whyNot(home.on, s.linked, ch in s.chs, ch, s.peer, phone = false).ifBlank { "It could not be sent." }
    }

    /** Sends this computer's clipboard text to the phone; null when it went, else why not. */
    fun sendClipboard(): String? {
        val text = runCatching { ports.clipboard() }.getOrNull()
        if (text.isNullOrEmpty()) return "The clipboard holds no text."
        if (text.length > LinkFrames.CLIP_CAP) return "That is longer than the link carries as clipboard text."
        return if (session.send(LinkFrames.CLIP, LinkFrames.clip(text, myName()))) null else why(LinkFrames.CLIP)
    }

    /** Files to the phone; null when all were taken (they go one after another, when linked). */
    fun sendFiles(paths: List<String>): String? {
        if (!home.on) return why(LinkFrames.FILE)
        if (paths.isEmpty()) return "No file was named."
        val problems = ArrayList<String>()
        for (p in paths) {
            val f = File(p)
            if (!f.isFile) { problems += "${f.name}: not a file."; continue }
            if (f.length() > LinkFrames.FILE_CAP) { problems += "${f.name}: larger than 50 MB."; continue }
            // the family's one table first, so the phone is told the kind this computer itself gives the file
            val mime = runCatching { com.eumeter.desk.MimeTable.system.of(f.name) }.getOrNull()
                ?: runCatching { java.nio.file.Files.probeContentType(f.toPath()) }.getOrNull() ?: "application/octet-stream"
            session.sendFile(f.inputStream(), f.name, mime)?.let { problems += "${f.name}: $it" }
        }
        return problems.takeIf { it.isNotEmpty() }?.joinToString(" ")
    }

    /** The newest code from the phone while fresh: (code, from). */
    fun freshCode(now: Long = System.currentTimeMillis()): Pair<String, String>? =
        code?.takeIf { now - it.third in 0..LinkFamily.CODE_FRESH_MS }?.let { it.first to it.second }

    /** A family socket op about the link, or null when [op] isn't one. */
    fun answer(op: String, req: JSONObject): JSONObject? = when (op) {
        LinkFamily.STATUS -> {
            val s = session.state
            JSONObject().put("ok", true).put("on", home.on).put("linked", s.linked).put("peer", s.peer)
                .put("chs", JSONArray(s.chs.toList())).put("line", line())
        }
        LinkFamily.SEND -> {
            val ch = req.optString("ch")
            val sent = when {
                ch == LinkFrames.MSG -> req.optString("line").takeIf { it.isNotBlank() }?.let { session.sendMsgLine(it) } ?: false
                ch !in LinkFrames.CHANNELS -> false
                else -> req.optJSONObject("frame")?.let { f ->
                    if (ch == LinkFrames.OPEN && !LinkFrames.openable(f.optString("url"))) false else session.send(ch, f)
                } ?: false
            }
            if (sent) JSONObject().put("ok", true) else JSONObject().put("ok", false).put("why", if (ch in LinkFrames.CHANNELS) why(ch) else "No such channel.")
        }
        LinkFamily.FILE -> {
            val paths = req.optJSONArray("paths")?.let { a -> (0 until a.length()).map { a.optString(it) } }
                ?: listOfNotNull(req.optString("path").takeIf { it.isNotBlank() })
            val why = sendFiles(paths)
            if (why == null) JSONObject().put("ok", true).apply { if (!session.state.linked) put("note", "Waiting for ${peerName()}; it goes when the phone is linked.") }
            else JSONObject().put("ok", false).put("why", why)
        }
        LinkFamily.CODE -> freshCode()?.let { (c, from) -> JSONObject().put("ok", true).put("code", c).put("from", from) }
            ?: JSONObject().put("ok", false).put("error", "none")
        LinkFamily.CLIPBOARD -> sendClipboard()?.let { JSONObject().put("ok", false).put("why", it) } ?: JSONObject().put("ok", true)
        else -> null
    }
}
