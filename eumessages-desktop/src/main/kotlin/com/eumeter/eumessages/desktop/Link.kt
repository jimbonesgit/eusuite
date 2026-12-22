package com.eumeter.eumessages.desktop

import org.json.JSONObject
import java.io.File
import java.io.Writer
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** The line to the phone: started with somewhere to put what arrives, written to a line at a time. */
interface Wire {
    fun start(onLine: (String) -> Unit)
    fun write(line: String)
    fun stop()
}

/** The real line: the Bluetooth helper (resources/link.py), one process, lines through its pipes. */
class HelperWire(private val home: File, private val address: String) : Wire {
    @Volatile private var proc: Process? = null
    @Volatile private var out: Writer? = null
    @Volatile private var stopped = false

    override fun start(onLine: (String) -> Unit) {
        Thread({
            while (!stopped) {
                try {
                    val p = ProcessBuilder("python3", script(home).path, address).redirectError(ProcessBuilder.Redirect.DISCARD).start()
                    proc = p; out = p.outputStream.bufferedWriter()
                    p.inputStream.bufferedReader().forEachLine(onLine)
                } catch (t: Throwable) { onLine("#err This computer cannot run the Bluetooth helper (python3).") }
                out = null
                if (!stopped) { onLine("#down"); Thread.sleep(15_000) }
            }
        }, "eumessages-link").apply { isDaemon = true }.start()
        Runtime.getRuntime().addShutdownHook(Thread { proc?.destroy() })
    }

    override fun write(line: String) { runCatching { synchronized(this) { out?.apply { write(line); write("\n"); flush() } } } }
    override fun stop() { stopped = true; proc?.destroy() }

    companion object {
        /** The helper, laid out of the program's own resources (and laid again when it changes). */
        fun script(home: File): File = File(home, "link.py").also { f ->
            val body = HelperWire::class.java.getResourceAsStream("/link.py")!!.readBytes()
            if (!f.exists() || !f.readBytes().contentEquals(body)) f.writeBytes(body)
        }

        /** The phones this computer is paired with: (address, name); null = the helper could not be run at all (no python3). */
        fun pairedOrNull(home: File): List<Pair<String, String>>? = runCatching { paired(home, strict = true) }.getOrNull()

        /** The phones this computer is paired with: (address, name). */
        fun paired(home: File, strict: Boolean = false): List<Pair<String, String>> = runCatching {
            val p = ProcessBuilder("python3", script(home).path, "--list").redirectError(ProcessBuilder.Redirect.DISCARD).start()
            val lines = p.inputStream.bufferedReader().readLines()
            p.waitFor(5, TimeUnit.SECONDS)
            lines.mapNotNull { l -> runCatching { JSONObject(l).let { it.getString("addr") to it.getString("name") } }.getOrNull() }
        }.getOrElse { if (strict) throw it else emptyList() }
    }
}

/**
 * THE LINE THROUGH EUSYNC'S NEARBY (docs/DEVICE_LINK.md): when eusync on this
 * computer owns the device link, eumessages' own Bluetooth helper stands down
 * (both would claim the same service) and the same v1 lines go through eusync:
 * written with eusync's family socket `linkSend` (ch msg), heard on this
 * program's own socket as `linkIn` ([hear]), `up` / `down` read as the helper's
 * `#up` / `#down`.
 */
class EusyncWire(private val ask: (JSONObject) -> JSONObject?) : Wire {
    @Volatile private var onLine: ((String) -> Unit)? = null
    override fun start(onLine: (String) -> Unit) { this.onLine = onLine }
    override fun write(line: String) {
        ask(JSONObject().put("op", com.eumeter.common.LinkFamily.SEND).put("ch", com.eumeter.common.LinkFrames.MSG).put("line", line))
    }
    override fun stop() { onLine = null }

    /** What eusync handed over (`linkIn`): a line, or the msg channel going up / down. */
    fun hear(req: JSONObject) {
        val f = onLine ?: return
        when (req.optString("event")) {
            "up" -> f("#up")
            "down" -> f("#down")
            else -> req.optString("line").takeIf { it.isNotBlank() }?.let(f)
        }
    }
}

/**
 * THE PHONE. The phone's eumessages can do what this computer cannot: answer
 * a conversation through its notification's own reply action. Joined to it
 * over Bluetooth (no network; the phone's Link.kt is the other end), this
 * program is told every message the phone writes down — every app the phone
 * hears, with real senders and times — and hands it what the person types
 * here, which the phone sends. Enter here, sent there, nothing else opens.
 *
 * The wire, one JSON object per line:
 *   phone → hello {v, epoch, name}            computer → since {epoch, id}
 *   phone → msg {id, pkg, key, title, group, addr, sender, text, time, out}
 *   phone → state {convs: [{pkg, key, unread, reply}], label: {pkg: name},
 *                  notify: [{pkg, key, n}]}   (n: 1 quiet, 2 always through; absent = as usual)
 *   computer → send {n, pkg, key, text}       phone → sent {n, ok}
 *   computer → read {pkg, key}
 *   computer → notify {pkg, key, n}           (set here: set there too)
 *   computer → face {pkg, key}                phone → face {pkg, key, png}
 * A reaction travels as the plain `msg` line it arrived as; both ends read it
 * with the one detector (eu-common Reactions) and show it as a chip.
 * "epoch" names the phone's store; "id" is the last message row this
 * computer has from it, so a reconnect brings only what is new.
 *
 * A CONVERSATION'S NOTIFICATIONS (as usual / quiet / always through) are one
 * choice on both: the phone's conversations come here under the phone's own
 * keys, so the same row is meant. Set here, the phone is told (`notify`; when
 * it is out of reach, at the next hello, before `since`, so the state that
 * answers already holds it); set there, its `state` brings it. A phone too old
 * to send `notify` changes nothing here, and a conversation only this
 * computer keeps is never touched.
 */
class Link(
    private val store: Store, private val bus: Bus?,
    /** eusync's family socket (absent = null answers): the Nearby link messages ride when eusync has it on. */
    private val eusync: (JSONObject) -> JSONObject? = { com.eumeter.desk.FamilySocket.ask(com.eumeter.common.EuApps.EUSYNC, it) },
    private val recheckMs: Long = 30_000,
    private val wire: (String) -> Wire = { HelperWire(store.home, it) },
) {
    private enum class Mode { NONE, HELPER, RIDE }
    @Volatile private var mode = Mode.NONE
    /** Messages go through eusync's Nearby (its link is on here), not this program's own helper. */
    val riding get() = mode == Mode.RIDE
    /** eusync's Nearby is on but its Messages switch is off: nothing goes until it is on. */
    @Volatile var ridingMsgOff = false; private set

    private class Sent(val conv: Long, val row: Long, val text: String)

    @Volatile private var line: Wire? = null
    @Volatile var up = false; private set
    /** Where the link stands, in words for Settings. */
    @Volatile var status = ""; private set
    /** A message that did not go: (conversation, why) — the thread shows it until the next send. */
    @Volatile var failed: Pair<Long, String>? = null
    /** The phone-free way to send (through eubrowser), when there is one; asked first. */
    @Volatile var web: Web? = null
    /** Reading an open WhatsApp chat on eumessages' own page (PageRead), once [web] is there. */
    @Volatile var page: PageRead? = null
    /** eumessages' own unseen messengers, when it keeps any. */
    @Volatile var own: Own? = null
    /** The phone's messages carried sealed by eusync (DeskCarry), shown in Settings beside the link. */
    @Volatile var carry: DeskCarry? = null
    private val replyable = ConcurrentHashMap.newKeySet<String>()
    private val carried = ConcurrentHashMap.newKeySet<String>()
    private val pending = ConcurrentHashMap<Long, Sent>()
    private val askedFace = ConcurrentHashMap.newKeySet<String>()
    private val clock = Executors.newSingleThreadScheduledExecutor { r -> Thread(r, "eumessages-link-clock").apply { isDaemon = true } }
    private var n = 0L
    private var sinceSaved = 0L

    val address get() = store.pref("link.addr")
    val name get() = store.pref("link.name")

    fun start() {
        bus?.carried = { up && it in carried }
        store.onNotify = { conv, n -> store.conv(conv)?.let { notifyChanged(it, n) } }
        store.pref("link.labels").lines().forEach { l -> l.split('\t').takeIf { it.size == 2 }?.let { Sources.learnt[it[0]] = it[1] } }
        recheck()
        if (recheckMs > 0) clock.scheduleWithFixedDelay({ runCatching { recheck() } }, recheckMs, recheckMs, TimeUnit.MILLISECONDS)
    }

    /** The person chose a phone (or none: "" forgets it). */
    fun choose(addr: String, name: String) {
        synchronized(this) {
            if (mode == Mode.HELPER) { close(); mode = Mode.NONE }
            store.setPref("link.addr", addr); store.setPref("link.name", name)
        }
        recheck()
    }

    /**
     * Which line messages take, looked at again (every [recheckMs], and when
     * settings open): eusync's Nearby when eusync has it on, else this
     * program's own helper when a phone is chosen, else none.
     */
    fun recheck() {
        val offers = eusync(JSONObject().put("op", "hello"))?.optJSONArray("offers")
            ?.let { a -> (0 until a.length()).map { a.optString(it) }.toSet() }.orEmpty()
        val nearby = com.eumeter.common.LinkFamily.OFFER in offers
        val msgOn = com.eumeter.common.LinkFamily.offer(com.eumeter.common.LinkFrames.MSG) in offers
        synchronized(this) {
            ridingMsgOff = nearby && !msgOn
            val want = when { nearby -> Mode.RIDE; address.isNotBlank() -> Mode.HELPER; else -> Mode.NONE }
            if (want == mode) {
                if (mode == Mode.RIDE && !up) status = ridingLine()
                return
            }
            close(); mode = want
            when (want) {
                Mode.HELPER -> open()
                Mode.RIDE -> {
                    status = ridingLine()
                    val w = EusyncWire(eusync)
                    line = w.also { it.start(::heard) }
                    // eusync's link may already carry messages (it came up before this program did): ask the phone to say hello again
                    val st = eusync(JSONObject().put("op", com.eumeter.common.LinkFamily.STATUS))
                    val chs = st?.optJSONArray("chs")?.let { a -> (0 until a.length()).map { a.optString(it) } }.orEmpty()
                    if (st?.optBoolean("linked") == true && com.eumeter.common.LinkFrames.MSG in chs) {
                        heard("#up")
                        write(JSONObject().put("t", "again"))
                    }
                }
                Mode.NONE -> {}
            }
        }
        store.bump()
    }

    private fun ridingLine() = if (ridingMsgOff) "Messages go through eusync's Nearby now: switch Messages on there (eusync › Settings › Nearby)."
        else "Through eusync's Nearby: waiting for the phone."

    /** eusync handed over a line from the phone, or the msg channel went up / down (family socket `linkIn`). */
    fun linkIn(req: JSONObject): JSONObject {
        val w = line as? EusyncWire ?: return com.eumeter.desk.FamilySocket.err("not-riding")
        w.hear(req)
        return com.eumeter.desk.FamilySocket.ok()
    }

    private fun open() {
        status = "Looking for $name…"
        line = wire(address).also { it.start(::heard) }
    }

    private fun close() {
        line?.stop(); line = null
        down(); status = ""
    }

    /** The phone's name as it is shown: the one chosen here, else "your phone" (riding eusync, none need be chosen here). */
    private val shown get() = name.ifBlank { "your phone" }

    private fun down() {
        up = false; replyable.clear()
        for (k in pending.keys.toList()) fail(k, "The phone went out of reach before this was sent.")
        store.bump()
    }

    private fun key(pkg: String, key: String) = pkg + "\u0000" + key
    private fun write(o: JSONObject) { line?.write(o.toString()) }

    /** Whether Enter here sends this conversation's message from the phone, now. */
    /** The phone can answer somebody in [pkg] right now. */
    fun canSendTo(pkg: String): Boolean = up && replyable.any { it.startsWith(pkg + "\u0000") }
    fun canSend(c: Conv): Boolean = up && key(c.pkg, c.key) in replyable
    /** Whether a phone is chosen at all, here or by riding eusync's Nearby (for saying why a message cannot go through it). */
    val chosen get() = address.isNotBlank() || riding

    fun send(c: Conv, text: String) {
        failed = null; web?.failed = null
        val id = ++n
        // "sending" until the phone answers `sent` ([SendState])
        val row = store.addOutgoing(c.id, text, System.currentTimeMillis(), SendState.SENDING)
        pending[id] = Sent(c.id, row, text)
        write(JSONObject().put("t", "send").put("n", id).put("pkg", c.pkg).put("key", c.key).put("text", text))
        clock.schedule({ fail(id, "The phone did not answer. It may have gone out of reach.") }, 20, TimeUnit.SECONDS)
    }

    /** It did not go: the message stays in the thread as "Not sent · Retry", with [why] on it (kept with the row). */
    private fun fail(id: Long, why: String) {
        val s = pending.remove(id) ?: return
        store.setSendState(s.row, SendState.FAILED, why)
        failed = s.conv to why
    }

    // ── a conversation's notifications, kept as one with the phone ───────────

    private fun pairs(pref: String): Map<Pair<String, String>, Int> = store.pref(pref).lines().mapNotNull { l ->
        l.split('\t').takeIf { it.size == 3 }?.let { (it[0] to it[1]) to (it[2].toIntOrNull() ?: 0) }
    }.toMap()
    private fun savePairs(pref: String, m: Map<Pair<String, String>, Int>) =
        store.setPref(pref, m.entries.joinToString("\n") { (k, v) -> "${k.first}\t${k.second}\t$v" })

    /** Changes made here the phone has not answered for yet. */
    private val notifyOut get() = pairs("link.notify.out")
    /** Sent this connection: the next state already holds them. */
    private val notifySent = ConcurrentHashMap.newKeySet<Pair<String, String>>()

    /** The person set a conversation's notifications here: the phone hears now, or at the next hello. */
    internal fun notifyChanged(c: Conv, n: Int) {
        if (c.pkg !in carried && c.pkg !in Sources.learnt.keys) return     // a source the phone never carried: this computer's alone
        val k = c.pkg to c.key
        synchronized(this) { savePairs("link.notify.out", notifyOut + (k to n)) }
        if (up) { write(JSONObject().put("t", "notify").put("pkg", c.pkg).put("key", c.key).put("n", n)); notifySent += k }
    }

    private fun sendNotifyOut() {
        for ((k, n) in notifyOut) { write(JSONObject().put("t", "notify").put("pkg", k.first).put("key", k.second).put("n", n)); notifySent += k }
    }

    /** Which community the phone files each group under; what it said last is kept, so a group it no longer files comes out here too. */
    private fun filedFromPhone(a: org.json.JSONArray) {
        val filed = (0 until a.length()).map { a.getJSONObject(it) }.associate { (it.optString("pkg") to it.optString("key")) to it.optString("c") }.filterValues { it.isNotBlank() }
        val before = store.pref("link.filed").split('\n').mapNotNull { l -> l.split('\t', limit = 2).takeIf { it.size == 2 }?.let { it[0] to it[1] } }.toSet()
        store.fileFromPhone(filed, before)
        store.setPrefQuiet("link.filed", filed.keys.joinToString("\n") { it.first + "\t" + it.second })
    }

    /** The phone's notification settings arrived with its state. */
    private fun notifyFromPhone(arr: org.json.JSONArray) {
        val now = HashMap<Pair<String, String>, Int>()
        for (i in 0 until arr.length()) arr.getJSONObject(i).let { now[it.optString("pkg") to it.optString("key")] = it.optInt("n") }
        val before = pairs("link.notify.seen").keys
        val pending: Set<Pair<String, String>>
        synchronized(this) {
            // what was sent this connection is answered by this state; what was not stays this computer's word
            val out = notifyOut
            val answered = out.keys.filter { it in notifySent }
            notifySent.removeAll(answered.toSet())
            if (answered.isNotEmpty()) savePairs("link.notify.out", out - answered.toSet())
            pending = (out - answered.toSet()).keys
        }
        store.setNotifyFromPhone(now, before, pending)
        savePairs("link.notify.seen", now)
    }

    /** Read here: read on the phone too. */
    /** Whether a read of [pkg]'s conversation reaches the phone now (ReadReach: "also on the phone"). */
    fun carries(pkg: String): Boolean = up && pkg in carried

    fun read(c: Conv) { if (up && c.pkg in carried) write(JSONObject().put("t", "read").put("pkg", c.pkg).put("key", c.key)) }

    /** Asks the phone for a conversation's face, once, when this computer has none. */
    fun wantFace(c: Conv) {
        if (!up || c.pkg !in carried || store.avatarFile(c.id).exists() || !askedFace.add(key(c.pkg, c.key))) return
        write(JSONObject().put("t", "face").put("pkg", c.pkg).put("key", c.key))
    }

    internal fun heard(l: String) {
        if (l.startsWith("#")) {
            when {
                l == "#ready" -> { status = "Looking for $shown…"; store.bump() }
                l == "#up" -> { status = "Reaching $shown…"; store.bump() }
                l == "#down" -> { if (up) status = "$shown is out of reach."; down(); if (riding) status = ridingLine().takeIf { ridingMsgOff } ?: "Through eusync's Nearby: $shown is out of reach." }
                l.startsWith("#err ") -> { status = l.removePrefix("#err "); down() }
            }
            return
        }
        val o = runCatching { JSONObject(l) }.getOrNull() ?: return
        when (o.optString("t")) {
            "hello" -> {
                val epoch = o.optString("epoch")
                if (store.pref("link.epoch") != epoch) { store.setPref("link.epoch", epoch); store.setPref("link.id", "0") }
                sinceSaved = store.pref("link.id", "0").toLongOrNull() ?: 0
                up = true; status = "Linked with ${o.optString("name").ifBlank { shown }}" + (if (riding) " through eusync's Nearby." else ".")
                notifySent.clear()
                sendNotifyOut()
                write(JSONObject().put("t", "since").put("epoch", epoch).put("id", sinceSaved))
                store.bump()
            }
            "msg" -> {
                val pkg = o.optString("pkg"); val time = o.optLong("time")
                carried += pkg
                val now = System.currentTimeMillis()
                val old = now - time > 20_000
                // mail the phone tells of is taken only while this computer shows mail by itself (Settings › Mail), as from the desktop's own notifications
                val landed = if ((DeskEumail.isMailSource(pkg) && !store.mailAlone) || !store.records(pkg)) Landed(-1, 0) else store.ingest(pkg, Parsed(o.optString("key"), o.optString("title"), o.optBoolean("group"), styled = true,
                    messages = listOf(Incoming(o.optString("sender"), o.optString("text"), time, o.optBoolean("out"))), addr = o.optString("addr")), twin = old)
                // only what is arriving now is announced; what the phone already had is history
                if (landed.fresh > 0 && !old && bus != null && (store.deliver || bus.throughWhileQuiet(landed.conv)) && bus.mayDeliver(landed.conv)) bus.announce(landed.conv)
                val id = o.optLong("id")
                if (id - sinceSaved >= 50) { sinceSaved = id; store.setPref("link.id", id.toString()) } else if (id > sinceSaved) lastId = id
            }
            "state" -> {
                if (lastId > sinceSaved) { sinceSaved = lastId; store.setPref("link.id", lastId.toString()) }
                val counts = HashMap<Pair<String, String>, Int>()
                replyable.clear()
                val convs = o.optJSONArray("convs")
                for (i in 0 until (convs?.length() ?: 0)) {
                    val c = convs!!.getJSONObject(i)
                    counts[c.optString("pkg") to c.optString("key")] = c.optInt("unread")
                    if (c.optBoolean("reply")) replyable += key(c.optString("pkg"), c.optString("key"))
                }
                o.optJSONObject("label")?.let { lab ->
                    for (k in lab.keys()) { carried += k; Sources.learnt[k] = lab.optString(k) }
                    store.setPref("link.labels", Sources.learnt.entries.joinToString("\n") { it.key + "\t" + it.value })
                }
                store.setUnread(carried.toSet(), counts)
                o.optJSONArray("notify")?.let(::notifyFromPhone)
                o.optJSONArray("filed")?.let(::filedFromPhone)
                store.bump()
            }
            "sent" -> {
                val id = o.optLong("n")
                // the phone's word is what makes it "sent"
                if (o.optBoolean("ok")) pending.remove(id)?.let { store.setSendState(it.row, SendState.SENT) }
                else fail(id, "The phone no longer holds a way to answer this conversation. It gets one back with their next message.")
            }
            "face" -> runCatching {
                val c = store.convByKey(o.optString("pkg"), o.optString("key")) ?: return
                store.avatarFile(c.id).writeBytes(Base64.getDecoder().decode(o.optString("png")))
                store.bump()
            }
        }
    }
    private var lastId = 0L
}
