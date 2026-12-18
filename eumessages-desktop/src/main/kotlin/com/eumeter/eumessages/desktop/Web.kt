package com.eumeter.eumessages.desktop

import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.StandardProtocolFamily
import java.net.UnixDomainSocketAddress
import java.nio.ByteBuffer
import java.nio.channels.ServerSocketChannel
import java.nio.channels.SocketChannel
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.PosixFilePermissions
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/**
 * SENDING WITH NO PHONE (Jim, 2026-11-16: "ideally desktop works even if
 * phone is dead or not present"). The messenger's own web page, open in a
 * tab of eubrowser, is the thing on this computer that can send. eubrowser's
 * layer (eubrowser/desktop/layer/eumessages) asks here for work over a Unix
 * socket only this user can reach, puts the text into that page's own
 * message box for the named conversation and presses its Send, as the
 * person would — one message, typed by them, each time they press Enter
 * here. Nothing of the page is read back but "is it signed in" and "did it
 * go".
 *
 * The browser asks ({"op":"next","ready":[services]}) and is held up to
 * [HOLD] seconds for an answer: a job {"send":n,"pkg","title","phone",
 * "text"} or {}. It reports {"op":"done","n","ok","why"}. While a browser
 * is asking, the services it named can be sent to.
 *
 * READING ONE CHAT (2026-12-18; Jim: "do the eumessages desktop reading"
 * — seeing sent, reactions, read or not, as the phone does): a job
 * {"read":n,"pkg","title","phone","open"} has the page read that chat's
 * last messages ([read]); the browser hands back {"op":"page","n",
 * "reading":{…}} (the shared WaReading shape) or {"op":"page","n","why"}.
 * A chat still unread in WhatsApp is not opened there unless [read] is
 * told it may be (opening it shows the other side it was read).
 */
class Web(private val store: Store, private val path: Path = defaultSocket()) {
    private class Sent(val conv: Long, val row: Long, val text: String)

    /** A message that did not go: (conversation, why). */
    @Volatile var failed: Pair<Long, String>? = null
    @Volatile private var ready: Set<String> = emptySet()
    @Volatile private var seen = 0L
    /** A way to send for one service that is not a browser asking: (ready now, do one job → went, why not). */
    class Doer(val ready: () -> Boolean, val send: (JSONObject) -> Pair<Boolean, String>)
    val doers = ConcurrentHashMap<String, Doer>()
    private val jobs = LinkedBlockingQueue<JSONObject>()
    private val pending = ConcurrentHashMap<Long, Sent>()
    private val clock = Executors.newSingleThreadScheduledExecutor { r -> Thread(r, "eumessages-web-clock").apply { isDaemon = true } }
    private val direct = Executors.newSingleThreadExecutor { r -> Thread(r, "eumessages-web-direct").apply { isDaemon = true } }
    private var n = 0L
    /** Readings asked for and not yet answered: job number → what to do with the page's answer ("" = none came). */
    private val reads = ConcurrentHashMap<Long, (String) -> Unit>()
    private var server: ServerSocketChannel? = null

    fun start() {
        runCatching {
            val dir = path.parent.toFile()
            dir.mkdirs()
            runCatching { Files.setPosixFilePermissions(dir.toPath(), PosixFilePermissions.fromString("rwx------")) }
            Files.deleteIfExists(path)
            val s = ServerSocketChannel.open(StandardProtocolFamily.UNIX).bind(UnixDomainSocketAddress.of(path))
            runCatching { Files.setPosixFilePermissions(path, PosixFilePermissions.fromString("rw-------")) }
            server = s
            Thread({
                while (s.isOpen) {
                    val c = runCatching { s.accept() }.getOrNull() ?: break
                    Thread({ runCatching { serve(c) } }, "eumessages-web-client").apply { isDaemon = true }.start()
                }
            }, "eumessages-web").apply { isDaemon = true }.start()
        }
        // a browser that stopped asking can no longer send
        clock.scheduleWithFixedDelay({ if (ready.isNotEmpty() && !live()) { ready = emptySet(); store.bump() } }, 5, 5, TimeUnit.SECONDS)
    }

    fun stop() { runCatching { server?.close() }; runCatching { Files.deleteIfExists(path) } }

    private fun live() = System.currentTimeMillis() - seen < (HOLD + 8) * 1000L

    /** Whether Enter here sends this conversation's message through its page in eubrowser, now. */
    fun canSend(c: Conv): Boolean = c.title.isNotBlank() && (browserReady(c.pkg) || doers[c.pkg]?.ready?.invoke() == true)
    /** Whether a message to a conversation in [pkg] would be sent from here, now (the New form says which way it will go). */
    fun canSendTo(pkg: String): Boolean = browserReady(pkg) || doers[pkg]?.ready?.invoke() == true
    /** A browser is asking for work and has this service's page signed in. */
    fun browserReady(pkg: String): Boolean = pkg in ready && live()

    fun send(c: Conv, text: String) {
        failed = null
        val id = synchronized(this) { ++n }
        // "sending" until the page says it went ([SendState]); never drawn as sent before that
        val row = store.addOutgoing(c.id, text, System.currentTimeMillis(), SendState.SENDING)
        pending[id] = Sent(c.id, row, text)
        val job = JSONObject().put("send", id).put("pkg", c.pkg).put("title", c.title).put("phone", c.addr).put("group", c.group).put("text", text)
        val doer = doers[c.pkg]?.takeIf { it.ready() }
        if (doer != null && !browserReady(c.pkg)) {
            // one at a time: two messages never share the box
            direct.execute {
                val (went, why) = runCatching { doer.send(job) }.getOrElse { false to "gone" }
                if (went) went(id) else fail(id, why(why))
            }
            return
        }
        jobs.put(job)
        clock.schedule({ fail(id, "The page did not answer.") }, 45, TimeUnit.SECONDS)
    }

    /**
     * Has the page read [c]'s last messages; [done] gets the reading (JSON, the shared WaReading shape) or "" when
     * there was none (not signed in, not found, no answer within a minute). [mayOpen]: see the class's note.
     */
    fun read(c: Conv, mayOpen: Boolean, done: (String) -> Unit) {
        if (!browserReady(c.pkg) || c.title.isBlank()) { done(""); return }
        val id = synchronized(this) { ++n }
        reads[id] = done
        jobs.put(JSONObject().put("read", id).put("pkg", c.pkg).put("title", c.title).put("phone", c.addr).put("open", mayOpen))
        clock.schedule({ reads.remove(id)?.invoke("") }, 60, TimeUnit.SECONDS)
    }

    /** The page said it went: only now is it "sent". */
    private fun went(id: Long) { pending.remove(id)?.let { store.setSendState(it.row, SendState.SENT) } }

    /** It did not go: the message stays in the thread as "Not sent · Retry", with [why] on it (kept with the row). */
    private fun fail(id: Long, why: String) {
        val s = pending.remove(id) ?: return
        store.setSendState(s.row, SendState.FAILED, why)
        failed = s.conv to why
    }

    private fun serve(c: SocketChannel) = c.use {
        val o = JSONObject(readLine(c) ?: return)
        val answer = when (o.optString("op")) {
            "next" -> {
                val now = (o.optJSONArray("ready") ?: JSONArray()).let { a -> (0 until a.length()).map { a.getString(it) }.toSet() }
                seen = System.currentTimeMillis()
                if (now != ready) { ready = now; store.bump() }
                var job: JSONObject? = null
                val until = System.currentTimeMillis() + HOLD * 1000L
                while (job == null && System.currentTimeMillis() < until) {
                    job = jobs.poll(1, TimeUnit.SECONDS)
                    seen = System.currentTimeMillis()
                    // a job given up on (timed out) is not sent late, nor a reading no one waits for any more
                    if (job != null && job.has("send") && !pending.containsKey(job.getLong("send"))) job = null
                    if (job != null && job.has("read") && !reads.containsKey(job.getLong("read"))) job = null
                }
                job ?: JSONObject()
            }
            "page" -> {
                val r = o.optJSONObject("reading")
                reads.remove(o.optLong("n"))?.let { f -> Thread({ runCatching { f(r?.toString() ?: "") } }, "eumessages-web-page").apply { isDaemon = true }.start() }
                JSONObject()
            }
            "done" -> {
                val id = o.optLong("n")
                if (o.optBoolean("ok")) went(id) else fail(id, why(o.optString("why")))
                JSONObject()
            }
            else -> JSONObject().put("error", "unknown")
        }
        val buf = ByteBuffer.wrap((answer.toString() + "\n").toByteArray(Charsets.UTF_8))
        while (buf.hasRemaining()) c.write(buf)
    }

    private fun readLine(c: SocketChannel): String? {
        val out = ByteArrayOutputStream()
        val buf = ByteBuffer.allocate(4096)
        // a chat's reading carries its pictures (at most eight, each no larger than 1280 px)
        while (out.size() < 48 shl 20) {
            buf.clear()
            val got = c.read(buf)
            if (got < 0) break
            out.write(buf.array(), 0, got)
            if (got > 0 && buf.array()[got - 1] == '\n'.code.toByte()) break
        }
        return out.toString(Charsets.UTF_8).trim().takeIf { it.isNotEmpty() }
    }

    companion object {
        const val HOLD = 10

        fun defaultSocket(): Path {
            val runtime = System.getenv("XDG_RUNTIME_DIR")?.takeIf { it.isNotBlank() }
                ?: File(System.getProperty("user.home"), ".cache").path
            return Path.of(runtime, "eumessages", "web.sock")
        }

        /** The page's step that failed, said plainly: shown on the message's bubble beside "Not sent". */
        internal fun why(code: String): String = when (code.substringBefore(':')) {
            "signed-out" -> "The service's own page is not signed in."
            "no-chat" -> "Could not find this conversation on the page in eubrowser."
            "two-chats" -> "The service's own page shows more than one conversation by this name; not sent, so it cannot go to the wrong one."
            "wrong-chat" -> "The service's own page did not open this conversation; not sent."
            "no-box" -> "The service's own page has no message box for this conversation."
            "not-written" -> "The service's own page did not take the text; not sent."
            "not-confirmed" -> "The service's own page took the text but did not show it going. Look there before sending again."
            "gone" -> "The service's own page was closed before this was sent."
            else -> "The service's own page could not send it."
        }
    }
}
