package com.eumeter.common

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.security.KeyPair
import java.util.concurrent.Executors
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/**
 * ONE END OF THE DEVICE LINK, whatever carries its lines (docs/DEVICE_LINK.md).
 * The same engine runs in eusync on the phone (over a Bluetooth socket) and
 * on the computer (over the BlueZ helper's pipes), and in the tests (over a
 * local socket pair): a transport only [attach]es a way to write a line, hands
 * every line it reads to [heard], and says [detached] when it drops.
 *
 *  - `hi` both ways (the phone first). Both ends already holding each other's
 *    key → the session is sealed ([LinkCrypto]) at once. Neither → the
 *    pairing: a six-digit code on both screens, confirmed on both
 *    ([confirmPairing]). A peer that sends something other than `hi` first,
 *    or (phone side) says nothing for [v1WaitMs], is an older eumessages
 *    (v1): its plain lines are the `msg` channel and nothing else is said.
 *  - Each channel carries only while switched on at BOTH ends: each says its
 *    own in `on`; what carries is the overlap ([LinkState.chs]).
 *  - ONE WRITER, FAIR: every line but a file's parts goes first; a part (at
 *    most [LinkFrames.CHUNK] bytes) is written only when nothing else waits,
 *    so a message never waits behind a file for more than one part.
 *  - FILES: offered, asked for from where the other end already has, sent in
 *    parts, checked end to end (SHA-256) — a dropped connection carries on
 *    at the next one from what has arrived ([LinkHome] keeps both sides).
 */
class LinkSession(
    val home: LinkHome,
    /** Which end this is: the phone (connects, speaks first, sends codes) or the computer. */
    val phone: Boolean,
    private val myName: () -> String,
    private val host: LinkHost,
    private val v1WaitMs: Long = 4_000,
) {
    enum class Phase { IDLE, HELLO, PAIRING, LINKED, OLD }

    private class Item(val gen: Int, val line: String, val seal: Boolean)

    private class Sending(val out: LinkHome.Out, val raf: RandomAccessFile, var at: Long, var shown: Int = -1)
    private class Receiving(val id: String, val name: String, val size: Long, val sha: String, val mime: String, val part: File, val stream: FileOutputStream, var at: Long, var shown: Int = -1)

    private val lock = Any()
    @Volatile private var gen = 0
    private var write: ((String) -> Unit)? = null
    private var close: (() -> Unit)? = null
    private var phase = Phase.IDLE
    private var heardAny = false
    private var eph: KeyPair? = null
    private var myNonce = ByteArray(0)
    private var theirHi: JSONObject? = null
    private var box: LinkCrypto.Box? = null
    private var theirChs: Set<String> = emptySet()
    private var theirName = ""
    private var note = ""
    /** What the host was last told of the `msg` channel. */
    private var msgSaid = false

    // pairing
    private var myR = ByteArray(0)
    private var theirCommit: ByteArray? = null
    private var theirPub: ByteArray? = null
    private var theirR: ByteArray? = null
    private var code = ""
    private var confirmedHere = false
    private var confirmedThere = false

    // files
    private val offered = HashSet<String>()
    private var sending: Sending? = null
    private val receiving = HashMap<String, Receiving>()
    private var receivingNote = ""
    private var sendingNote = ""

    private val queue = LinkedBlockingQueue<Item>()
    private val deliver = Executors.newSingleThreadExecutor { r -> Thread(r, "eu-link-deliver").apply { isDaemon = true } }
    private val timers = Executors.newSingleThreadScheduledExecutor { r -> Thread(r, "eu-link-timer").apply { isDaemon = true } }

    init {
        Thread(::writer, "eu-link-writer").apply { isDaemon = true }.start()
    }

    // ── what the transport calls ─────────────────────────────────────────

    /** A connection is up: [write] sends one line (throws when it can't), [close] ends the connection. */
    fun attach(write: (String) -> Unit, close: () -> Unit = {}): Int {
        val g: Int
        synchronized(lock) {
            dropLocked()
            gen++
            g = gen
            this.write = write; this.close = close
            phase = Phase.HELLO; heardAny = false
            eph = LinkCrypto.newPair(); myNonce = LinkCrypto.randomBytes(16)
            note = ""
            if (phone) enqueue(hi(), seal = false)
        }
        if (phone) timers.schedule({
            synchronized(lock) {
                if (gen == g && phase == Phase.HELLO && !heardAny) becomeOld()
            }
            changed()
        }, v1WaitMs, TimeUnit.MILLISECONDS)
        changed()
        return g
    }

    /**
     * The connection dropped (or was closed here). [conn] = what [attach]
     * returned: a late word about an older connection leaves a newer one alone.
     */
    fun detached(conn: Int = -1) {
        synchronized(lock) { if (conn != -1 && conn != gen) return; dropLocked() }
        changed()
    }

    /** One line from the other end ([conn]: as for [detached]). */
    fun heard(line: String, conn: Int = -1) {
        val o = runCatching { JSONObject(line) }.getOrNull() ?: return
        var dropWhy: String? = null
        synchronized(lock) {
            if (phase == Phase.IDLE || (conn != -1 && conn != gen)) return
            val first = !heardAny
            heardAny = true
            if (o.has("x")) {
                val b = box
                val inner = b?.open(o.optString("x"))
                if (inner == null) dropWhy = "A line from ${peerLabel()} did not open with the link's key, so the connection was closed."
                else runCatching { JSONObject(inner) }.getOrNull()?.let { sealedLocked(it) }
            } else if (LinkFrames.channelOf(o) == LinkFrames.LINK) {
                plainLinkLocked(o)
            } else {
                // a plain line that isn't the link's own: an older eumessages (v1) is speaking
                if (first && phase == Phase.HELLO) becomeOld()
                if (phase == Phase.OLD && LinkFrames.channelOf(o) == LinkFrames.MSG && home.channelOn(LinkFrames.MSG)) post { host.deliver(LinkFrames.MSG, o) }
            }
        }
        dropWhy?.let { drop(it) }
        changed()
    }

    // ── what the app calls ───────────────────────────────────────────────

    /** Where the link stands now. */
    val state: LinkState
        get() = synchronized(lock) {
            LinkState(phase, peerLabel(), code.takeIf { phase == Phase.PAIRING && it.isNotEmpty() }, confirmedHere, confirmedThere,
                effective(), theirChs, statusLine(), sendingNote, receivingNote, home.outbox().size)
        }

    /**
     * Sends [frame] on [ch] (it carries its own `ch`). False when that channel
     * isn't carrying now (the link is down, or the channel is off at either end).
     */
    fun send(ch: String, frame: JSONObject): Boolean = synchronized(lock) {
        if (ch == LinkFrames.MSG) return sendMsgLine(frame.toString())
        if (phase != Phase.LINKED || ch !in effective() || !LinkFrames.sends(ch, phone)) return false
        frame.put("ch", ch)
        enqueue(frame.toString(), seal = true)
        true
    }

    /** One eumessages line (v1 words) on the `msg` channel. */
    fun sendMsgLine(line: String): Boolean = synchronized(lock) {
        if (LinkFrames.MSG !in effective()) return false
        when (phase) {
            Phase.OLD -> enqueue(line, seal = false)
            Phase.LINKED -> enqueue(line, seal = true)
            else -> return false
        }
        true
    }

    /**
     * A file to send: copied into the outbox now and sent when the `file`
     * channel carries (at once if it does). The error to show, or null.
     */
    fun sendFile(input: java.io.InputStream, name: String, mime: String): String? {
        if (!home.channelOn(LinkFrames.FILE)) return "Files are switched off in Nearby."
        try { home.queue(input, name, mime) } catch (t: LinkHome.TooBig) { return t.message } catch (t: Throwable) { return "The file could not be read." }
        synchronized(lock) { offerNextLocked() }
        changed()
        return null
    }

    /** The person compared the codes: [same] = they match (pin the other end's key), else nothing is kept. */
    fun confirmPairing(same: Boolean) {
        var drop: String? = null
        synchronized(lock) {
            if (phase != Phase.PAIRING || code.isEmpty()) return
            enqueue(LinkFrames.linkFrame("p4").put("ok", same).toString(), seal = false)
            if (!same) drop = "The codes did not match, so nothing was kept. Check both are your own devices and try again."
            else { confirmedHere = true; maybeFinishPairingLocked() }
        }
        drop?.let { drop(it, delayMs = 300) }
        changed()
    }

    /** A switch changed here: the other end is told, and what carries follows. */
    fun switchesChanged() {
        synchronized(lock) {
            if (phase == Phase.LINKED) sendOnLocked()
            if (phase == Phase.LINKED || phase == Phase.OLD) {
                val msg = LinkFrames.MSG in effective()
                if (msg != msgSaid) { msgSaid = msg; post { host.msgUp(msg) } }
            }
            offerNextLocked()
        }
        changed()
    }

    /** Ends the connection from this side (the transport is closed; it calls [detached] or not). */
    fun drop(why: String, delayMs: Long = 0) {
        val c: (() -> Unit)?
        synchronized(lock) { note = why; c = close }
        val act = {
            runCatching { c?.invoke() }
            synchronized(lock) { dropLocked(); note = why }
            changed()
        }
        if (delayMs > 0) timers.schedule(act, delayMs, TimeUnit.MILLISECONDS) else act()
    }

    // ── inside ───────────────────────────────────────────────────────────

    private fun peerLabel() = theirName.ifBlank { home.peerName }.ifBlank { home.deviceName }.ifBlank { if (phone) "the computer" else "the phone" }

    private fun effective(): Set<String> = when (phase) {
        Phase.OLD -> if (home.channelOn(LinkFrames.MSG)) setOf(LinkFrames.MSG) else emptySet()
        Phase.LINKED -> home.onChannels().intersect(theirChs)
        else -> emptySet()
    }

    private fun statusLine(): String = when (phase) {
        Phase.IDLE -> note
        Phase.HELLO -> "Reaching ${peerLabel()}…"
        Phase.PAIRING -> if (code.isEmpty()) "Pairing with ${peerLabel()}…"
            else if (confirmedHere) "Confirmed here. Waiting for ${peerLabel()} to confirm the same code."
            else "Pairing: check that ${peerLabel()} shows $code, then confirm here."
        Phase.LINKED -> "Linked with ${peerLabel()}."
        Phase.OLD -> "Linked with ${peerLabel()}. Its eumessages is older, so only messages go."
    }

    private fun hi(): String = LinkFrames.linkFrame("hi").put("v", LinkFrames.VERSION).put("name", myName())
        .put("e", LinkFrames.b64(LinkCrypto.publicBytes(eph!!))).put("n", LinkFrames.b64(myNonce))
        .put("id", home.fingerprint).put("peer", home.peerFingerprint).toString()

    private fun becomeOld() {
        phase = Phase.OLD
        msgSaid = home.channelOn(LinkFrames.MSG)
        theirName = theirName.ifBlank { home.deviceName }
        post { host.msgUp(home.channelOn(LinkFrames.MSG)) }
    }

    private fun plainLinkLocked(o: JSONObject) {
        when (o.optString("t")) {
            "hi" -> {
                // a computer slow to answer was taken for an older one: it is newer after all
                if (phase == Phase.OLD && phone && theirHi == null) phase = Phase.HELLO
                if (phase != Phase.HELLO) return
                theirHi = o
                theirName = o.optString("name")
                if (!phone) enqueue(hi(), seal = false)
                val pinned = home.peerPub
                val known = pinned != null && LinkCrypto.fingerprint(pinned) == o.optString("id") && o.optString("peer") == home.fingerprint
                if (known) { keyLocked(pinned!!); return }
                // not yet each other's: the pairing, by commit and reveal (LinkCrypto)
                phase = Phase.PAIRING
                code = ""; confirmedHere = false; confirmedThere = false
                theirCommit = null; theirPub = null; theirR = null
                myR = LinkCrypto.randomBytes(16)
                if (phone) enqueue(LinkFrames.linkFrame("p1").put("c", LinkFrames.b64(LinkCrypto.commit(LinkCrypto.publicBytes(home.identity), myR))).toString(), seal = false)
            }
            "p1" -> if (phase == Phase.PAIRING && !phone) {
                theirCommit = LinkFrames.unb64(o.optString("c"))
                enqueue(LinkFrames.linkFrame("p2").put("pub", LinkFrames.b64(LinkCrypto.publicBytes(home.identity))).put("r", LinkFrames.b64(myR)).toString(), seal = false)
            }
            "p2" -> if (phase == Phase.PAIRING && phone && theirPub == null) {
                theirPub = LinkFrames.unb64(o.optString("pub")); theirR = LinkFrames.unb64(o.optString("r"))
                val tp = theirPub; val tr = theirR
                if (tp == null || tr == null || tr.size != 16) return
                enqueue(LinkFrames.linkFrame("p3").put("pub", LinkFrames.b64(LinkCrypto.publicBytes(home.identity))).put("r", LinkFrames.b64(myR)).toString(), seal = false)
                code = runCatching { LinkCrypto.publicKey(tp); LinkCrypto.code(LinkCrypto.publicBytes(home.identity), tp, myR, tr) }.getOrDefault("")
                if (code.isNotEmpty()) post { host.pairing(code) }
            }
            "p3" -> if (phase == Phase.PAIRING && !phone && theirPub == null) {
                val tp = LinkFrames.unb64(o.optString("pub")); val tr = LinkFrames.unb64(o.optString("r"))
                val c = theirCommit
                if (tp == null || tr == null || c == null || !LinkCrypto.commit(tp, tr).contentEquals(c) || runCatching { LinkCrypto.publicKey(tp) }.isFailure) {
                    note = "The pairing did not check out, so nothing was kept."
                    timers.execute { drop(note) }
                    return
                }
                theirPub = tp; theirR = tr
                code = LinkCrypto.code(tp, LinkCrypto.publicBytes(home.identity), tr, myR)
                post { host.pairing(code) }
            }
            "p4" -> if (phase == Phase.PAIRING) {
                if (o.optBoolean("ok")) { confirmedThere = true; maybeFinishPairingLocked() }
                else timers.execute { drop("${peerLabel()} said the codes did not match, so nothing was kept.") }
            }
        }
    }

    private fun maybeFinishPairingLocked() {
        val tp = theirPub ?: return
        if (!confirmedHere || !confirmedThere) return
        home.pin(tp, theirName)
        code = ""
        keyLocked(tp)
    }

    /** Both ends hold each other's key: the session's box, then `on` inside it. */
    private fun keyLocked(theirIdentity: ByteArray) {
        val hi = theirHi ?: return
        val theirE = LinkFrames.unb64(hi.optString("e")); val theirN = LinkFrames.unb64(hi.optString("n"))
        if (theirE == null || theirN == null) { timers.execute { drop("${peerLabel()} sent a greeting this end can't read.") }; return }
        box = runCatching {
            LinkCrypto.session(phone, eph!!.private, theirE, home.identity.private, theirIdentity,
                phoneNonce = if (phone) myNonce else theirN, computerNonce = if (phone) theirN else myNonce)
        }.getOrNull()
        if (box == null) { timers.execute { drop("The link's key could not be made.") }; return }
        if (phase != Phase.PAIRING) phase = Phase.HELLO
        sendOnLocked()
    }

    private fun sendOnLocked() {
        enqueue(LinkFrames.linkFrame("on").put("chs", JSONArray(home.onChannels().toList())).put("name", myName()).toString(), seal = true)
    }

    private fun sealedLocked(o: JSONObject) {
        val ch = LinkFrames.channelOf(o)
        if (ch == LinkFrames.LINK) {
            if (o.optString("t") == "on") {
                val arr = o.optJSONArray("chs")
                theirChs = (0 until (arr?.length() ?: 0)).map { arr!!.optString(it) }.filter { it in LinkFrames.CHANNELS }.toSet()
                o.optString("name").takeIf { it.isNotBlank() }?.let { theirName = it }
                val was = phase
                phase = Phase.LINKED
                code = ""
                if (was != Phase.LINKED) {
                    // the name the other end goes by, kept with its key
                    if (theirName.isNotBlank() && theirName != home.peerName) home.peerPub?.let { home.pin(it, theirName) }
                }
                val msg = LinkFrames.MSG in effective()
                if (msg != msgSaid) { msgSaid = msg; post { host.msgUp(msg) } }
                if (was != Phase.LINKED) offered.clear()
                offerNextLocked()
            }
            return
        }
        if (phase != Phase.LINKED || ch !in effective()) {
            if (ch == LinkFrames.FILE && o.optString("t") == "offer") enqueue(LinkFrames.frame(LinkFrames.FILE).put("t", "no").put("id", o.optString("id")).put("why", "Files are switched off there.").toString(), seal = true)
            return
        }
        when (ch) {
            LinkFrames.FILE -> fileLocked(o)
            LinkFrames.CODE -> if (!phone) post { host.deliver(ch, o) }
            else -> post { host.deliver(ch, o) }
        }
    }

    // ── files ────────────────────────────────────────────────────────────

    private fun offerNextLocked() {
        if (phase != Phase.LINKED || LinkFrames.FILE !in effective() || sending != null) return
        if (offered.isNotEmpty()) return            // one at a time: the next goes when this one is answered
        val next = home.outbox().firstOrNull() ?: return
        offered += next.id
        sendingNote = "Offering ${next.name}…"
        enqueue(LinkFrames.frame(LinkFrames.FILE).put("t", "offer").put("id", next.id).put("name", next.name).put("size", next.size)
            .put("sha", next.sha).put("mime", next.mime).toString(), seal = true)
    }

    private fun fileLocked(o: JSONObject) {
        val id = o.optString("id")
        when (o.optString("t")) {
            "offer" -> {
                val size = o.optLong("size", -1)
                val sha = o.optString("sha")
                val no = { why: String -> enqueue(LinkFrames.frame(LinkFrames.FILE).put("t", "no").put("id", id).put("why", why).toString(), seal = true) }
                if (id.isBlank() || size < 0 || sha.length != 64) return no("The offer could not be read.")
                if (size > LinkFrames.FILE_CAP) return no("Larger than 50 MB.")
                home.inDir.mkdirs()
                val part = home.partFile(id); val meta = home.partMeta(id)
                val old = runCatching { JSONObject(meta.readText()) }.getOrNull()
                if (old == null || old.optString("sha") != sha || old.optLong("size") != size || part.length() > size) { part.delete() }
                SafeFile.write(meta, JSONObject().put("id", id).put("name", LinkFrames.safeName(o.optString("name"))).put("size", size).put("sha", sha).put("mime", o.optString("mime")).toString().toByteArray())
                receiving.remove(id)?.let { runCatching { it.stream.close() } }
                val from = if (part.exists()) part.length() else 0L
                receiving[id] = Receiving(id, LinkFrames.safeName(o.optString("name")), size, sha, o.optString("mime"), part, FileOutputStream(part, true), from)
                receivingNote = "Receiving ${LinkFrames.safeName(o.optString("name"))}…"
                enqueue(LinkFrames.frame(LinkFrames.FILE).put("t", "want").put("id", id).put("from", from).toString(), seal = true)
            }
            "part" -> {
                val r = receiving[id] ?: return
                val bytes = LinkFrames.unb64(o.optString("b")) ?: return
                if (o.optLong("at") != r.at || r.at + bytes.size > r.size) return
                r.stream.write(bytes); r.stream.flush()
                r.at += bytes.size
                val pct = if (r.size == 0L) 100 else (r.at * 100 / r.size).toInt()
                if (pct / 5 != r.shown) { r.shown = pct / 5; receivingNote = "Receiving ${r.name}: $pct%"; post { host.changed(state) } }
            }
            "end" -> {
                val r = receiving.remove(id) ?: return
                runCatching { r.stream.close() }
                val ok = r.part.length() == r.size && runCatching { LinkFrames.sha256Hex(r.part) }.getOrNull() == r.sha
                receivingNote = ""
                if (!ok) {
                    r.part.delete(); home.partMeta(id).delete()
                    enqueue(LinkFrames.frame(LinkFrames.FILE).put("t", "got").put("id", id).put("ok", false).put("why", "It arrived damaged (the checksum did not match).").toString(), seal = true)
                    return
                }
                enqueue(LinkFrames.frame(LinkFrames.FILE).put("t", "got").put("id", id).put("ok", true).toString(), seal = true)
                home.partMeta(id).delete()
                post { host.fileArrived(r.part, r.name, r.mime) }
            }
            "want" -> {
                val out = home.outbox().firstOrNull { it.id == id } ?: return
                val from = o.optLong("from").coerceIn(0, out.size)
                sending?.let { runCatching { it.raf.close() } }
                sending = runCatching { Sending(out, RandomAccessFile(out.file, "r"), from) }.getOrNull()
                sendingNote = "Sending ${out.name}…"
            }
            "got", "no" -> {
                val out = home.outbox().firstOrNull { it.id == id }
                if (sending?.out?.id == id) { runCatching { sending?.raf?.close() }; sending = null }
                offered.remove(id)
                sendingNote = ""
                if (out != null) {
                    home.done(id)
                    val ok = o.optString("t") == "got" && o.optBoolean("ok")
                    val why = o.optString("why").ifBlank { "It was refused." }
                    post { if (ok) host.fileSent(out.name) else host.fileFailed(out.name, why) }
                }
                offerNextLocked()
            }
        }
    }

    /** The next part of the file being sent, or its end; null when nothing is streaming. */
    private fun nextPartLocked(): Item? {
        val s = sending ?: return null
        if (phase != Phase.LINKED || LinkFrames.FILE !in effective()) return null
        val f = LinkFrames.frame(LinkFrames.FILE).put("id", s.out.id)
        if (s.at >= s.out.size) {
            runCatching { s.raf.close() }
            sending = null
            sendingNote = "Sent ${s.out.name}; waiting for ${peerLabel()} to check it."
            return Item(gen, f.put("t", "end").toString(), true)
        }
        val n = minOf(LinkFrames.CHUNK.toLong(), s.out.size - s.at).toInt()
        val buf = ByteArray(n)
        val ok = runCatching { s.raf.seek(s.at); s.raf.readFully(buf) }.isSuccess
        if (!ok) { runCatching { s.raf.close() }; sending = null; return null }
        val item = Item(gen, f.put("t", "part").put("at", s.at).put("b", LinkFrames.b64(buf)).toString(), true)
        s.at += n
        val pct = if (s.out.size == 0L) 100 else (s.at * 100 / s.out.size).toInt()
        if (pct / 5 != s.shown) { s.shown = pct / 5; sendingNote = "Sending ${s.out.name}: $pct%"; post { host.changed(state) } }
        return item
    }

    // ── the one writer ───────────────────────────────────────────────────

    private fun enqueue(line: String, seal: Boolean) { queue.add(Item(gen, line, seal)) }

    private fun writer() {
        while (true) {
            val streaming = synchronized(lock) { sending != null }
            val item = (if (streaming) queue.poll() else queue.poll(250, TimeUnit.MILLISECONDS))
                ?: synchronized(lock) { nextPartLocked() }
                ?: continue
            var failed = false
            synchronized(lock) {
                if (item.gen != gen || phase == Phase.IDLE) return@synchronized
                val w = write ?: return@synchronized
                val text = if (item.seal) { val b = box ?: return@synchronized; JSONObject().put("x", b.seal(item.line)).toString() } else item.line
                failed = runCatching { w(text) }.isFailure
            }
            if (failed) drop("${peerLabel()} went out of reach.")
        }
    }

    private fun dropLocked() {
        if (msgSaid) post { host.msgUp(false) }
        msgSaid = false
        gen++
        write = null; close = null
        phase = Phase.IDLE
        box = null; theirHi = null; theirChs = emptySet()
        code = ""; confirmedHere = false; confirmedThere = false
        sending?.let { runCatching { it.raf.close() } }; sending = null
        for (r in receiving.values) runCatching { r.stream.close() }
        receiving.clear(); offered.clear()
        receivingNote = ""; sendingNote = ""
        queue.clear()
    }

    private fun post(act: () -> Unit) { deliver.execute { runCatching(act) } }
    private fun changed() { post { host.changed(state) } }
}

/** Where one end of the link stands, for its settings and its notifications. */
data class LinkState(
    val phase: LinkSession.Phase,
    val peer: String,
    /** The code to compare while pairing ("123 456"), else null. */
    val code: String?,
    val confirmedHere: Boolean,
    val confirmedThere: Boolean,
    /** The channels carrying now (on at both ends). */
    val chs: Set<String>,
    /** The channels the other end has on. */
    val theirChs: Set<String>,
    /** One plain line: "Linked with …", "Reaching …", "Pairing: …", or why it dropped. */
    val line: String,
    val sending: String,
    val receiving: String,
    val waitingFiles: Int,
) {
    val linked: Boolean get() = phase == LinkSession.Phase.LINKED || phase == LinkSession.Phase.OLD
}

/** What one end of the link does with what arrives. Called on the link's own delivery thread, in order. */
interface LinkHost {
    /** A line on [ch] (`msg`: the v1 line itself; `open`, `clip`, `code`: the frame). */
    fun deliver(ch: String, frame: JSONObject)
    /** A file arrived whole and checked, at [part]: the host moves it where it belongs. */
    fun fileArrived(part: File, name: String, mime: String)
    fun fileSent(name: String) {}
    fun fileFailed(name: String, why: String) {}
    /** The `msg` channel started ([up]) or stopped carrying: eumessages says hello on its own words. */
    fun msgUp(up: Boolean) {}
    /** A first link: [code] is to be shown and confirmed on this end. */
    fun pairing(code: String) {}
    fun changed(state: LinkState) {}
}
