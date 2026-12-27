package com.eumeter.desk

import com.eumeter.common.EuApps
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.StandardProtocolFamily
import java.net.UnixDomainSocketAddress
import java.nio.ByteBuffer
import java.nio.channels.ServerSocketChannel
import java.nio.channels.SocketChannel
import java.nio.file.Files
import java.nio.file.attribute.PosixFilePermissions
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * HOW FAMILY APPS ON THE DESKTOP SPEAK TO EACH OTHER: one Unix socket per
 * running app, `$XDG_RUNTIME_DIR/eu/<app>.sock` (folder 0700, socket 0600 —
 * the person's own programs only), one JSON line in and one JSON line out per
 * connection, 64 KB at most each way.
 *
 * Every app answers, by itself:
 *  - `hello`  → `{ok, app, version, offers}`;
 *  - `show`   → the app's window comes forward (the handler is asked);
 *  - `status` → whatever the app adds, at least `{ok, app}`;
 *  - `tones`  → `{on}` sets this app's tones switch ([TonesPref]).
 *  - `quit`   → the app ends itself by its own Quit ([FamilyQuit]; `hello`
 *    then also says whether it has a window and a tray icon).
 * Anything else goes to the app's handler; an op it doesn't know answers
 * `{ok:false, error:"unknown"}`, which a caller reads as "absent".
 *
 * It is also the single-instance lock: [start] returns false when another
 * live copy of the app already answers on the socket, and the caller sends
 * that one `show` and leaves (the eusync-desktop wedge of 2026-09-10 taught
 * that a dead copy's leftover socket must not block a new one: a socket file
 * nobody answers on is removed and taken).
 *
 * Built on eusafe's bridge, with eusync's hardening: a reader that hasn't
 * sent its line within [READ_DEADLINE_MS] is dropped (a stuck or hostile
 * client can't hold a thread forever), the accept loop never waits on a
 * client, and [ask] gives up after its timeout and returns null — absent.
 */
class FamilySocket(
    val app: String,
    private val offers: List<String> = emptyList(),
    val file: File = XdgPaths.socket(app),
    /** Offers that come and go while the app runs (eusync's `nearby.<ch>`), added to [offers] in hello. */
    private val liveOffers: () -> List<String> = { emptyList() },
    private val handler: (op: String, req: JSONObject) -> JSONObject?,
) {
    @Volatile private var server: ServerSocketChannel? = null

    /**
     * Starts listening. False when another live copy of [app] already holds
     * the socket (then this copy should `ask(app, show)` and exit).
     */
    @Synchronized
    fun start(): Boolean {
        if (server != null) return true
        EndSure.arm()   // closed is gone: where Java's exit never finishes, the kernel ends this process
        file.parentFile.mkdirs()
        runCatching { Files.setPosixFilePermissions(file.parentFile.toPath(), PosixFilePermissions.fromString("rwx------")) }
        // THE FOLDER IS THIS ACCOUNT'S OWN AND CLOSED, LOOKED AT AND NOT HOPED FOR (2026-12-24, [FamilyPeer]): in
        // another account's folder, or one that would not close, nothing listens and nothing there is asked (whoever
        // answers in it is not this app). The app runs; its door is shut, and it says so.
        FamilyPeer.closed(file.parentFile)?.let { FamilyPeer.say(app, it); return true }
        // (looking and taking are one step, [OneCopy.starting]: of two copies starting together the second took the first
        // one's fresh socket for a dead copy's, and both ran; 2026-12-26)
        if (!OneCopy.starting(app) { take() }) return false
        // a copy from before, frozen in its exit (it answers nobody): out of the way, or its update waits for ever
        if (file == XdgPaths.socket(app)) Thread({ runCatching { EndSure.clearLeftovers(app) } }, "eu-leftovers").apply { isDaemon = true }.start()
        // and "check, if you have not lately" to the update helper, where there is one (DeskNudge: later, on a thread of its own)
        if (file == XdgPaths.socket(app)) runCatching { DeskNudge.atStart() }
        return true
    }

    /** Nobody answers on the socket: it is ours, and answers from here on. False: another live copy does. (True too where it cannot be made: the app works, only its door is shut.) */
    private fun take(): Boolean {
        // (somebody took the connection and said nothing in time: asked once more with longer to answer. On a busy machine a
        // copy that was only slow lost its socket to the next one; the ninth read's finding 1, 2026-12-26)
        fun answered(): Boolean {
            val at = System.nanoTime()
            if (ask(file, JSONObject().put("op", "hello"), 800) != null) return true
            return System.nanoTime() - at > 700_000_000 && ask(file, JSONObject().put("op", "hello"), 4_000) != null
        }
        if (file.exists()) {
            if (answered()) return false
            Files.deleteIfExists(file.toPath())   // a dead copy's leftover
        }
        val s = runCatching { ServerSocketChannel.open(StandardProtocolFamily.UNIX).bind(UnixDomainSocketAddress.of(file.toPath())) }.getOrElse { return !answered() }
        runCatching { Files.setPosixFilePermissions(file.toPath(), PosixFilePermissions.fromString("rw-------")) }
        server = s
        Thread({ accept(s) }, "eu-$app-socket").apply { isDaemon = true }.start()   // (it answers before the next one looks)
        return true
    }

    private fun accept(s: ServerSocketChannel) {
        while (s.isOpen) {
            val c = runCatching { s.accept() }.getOrNull() ?: break
            // only this account, as the kernel says; where it cannot be asked, nobody ([FamilyPeer])
            if (!FamilyPeer.own(c)) { runCatching { c.close() }; continue }
            runCatching { clients.execute { serve(c) } }.onFailure { runCatching { c.close() } }
        }
    }

    @Synchronized
    fun stop() {
        runCatching { server?.close() }
        server = null
        runCatching { Files.deleteIfExists(file.toPath()) }
    }

    val running: Boolean get() = server?.isOpen == true

    private val clients = Executors.newCachedThreadPool { r -> Thread(r, "eu-$app-client").apply { isDaemon = true } }

    private fun serve(c: SocketChannel) {
        c.use {
            val watchdog = deadlines.schedule({ runCatching { c.close() } }, READ_DEADLINE_MS, TimeUnit.MILLISECONDS)
            val line = readLine(c)
            watchdog.cancel(false)
            if (line == null) return
            val answer = runCatching { answer(JSONObject(line)) }.getOrElse { err("bad request") }
            runCatching { writeLine(c, answer.toString()) }
        }
    }

    /** The answer to one request (public for tests and for an app answering itself). */
    fun answer(req: JSONObject): JSONObject {
        val op = req.optString("op")
        return when (op) {
            // (also: has it a window, is its tray icon showing, can it be asked to quit: FamilyQuit)
            "hello" -> FamilyQuit.hello(ok(app).put("version", VERSION).put("offers", org.json.JSONArray(offers + runCatching(liveOffers).getOrDefault(emptyList()) + com.eumeter.common.TonesFamily.OP + FamilyQuit.offers)))
            // asked to quit (euinstaller, for an update that waits): the program's own Quit, once it has said how
            FamilyQuit.OP -> FamilyQuit.answer() ?: err("unknown")
            // every app's tones switch, set by eumeter's "Apply to all family apps" (TonesPref)
            com.eumeter.common.TonesFamily.OP -> TonesPref.answer(app, req)
            "status" -> runCatching { handler(op, req) }.getOrNull()?.also { if (!it.has("app")) it.put("app", app) } ?: ok(app)
            else -> (runCatching { handler(op, req) }.getOrElse { err("failed") } ?: err("unknown"))
                // asked for by name: a page of its that stands behind another tab in another app's window comes home
                .also { if ((op == "show" || op == "open") && it.optBoolean("ok")) SelfWindow.asked() }
        }
    }

    companion object {
        /** The socket protocol's version. A newer caller must work with an older answerer. */
        const val VERSION = 1
        const val MAX_LINE = 64 * 1024
        const val READ_DEADLINE_MS = 2_000L
        const val DEFAULT_TIMEOUT_MS = 1_500L

        private val deadlines = Executors.newSingleThreadScheduledExecutor { r ->
            Thread(r, "eu-socket-deadlines").apply { isDaemon = true }
        }
        private val askers = Executors.newCachedThreadPool { r -> Thread(r, "eu-socket-ask").apply { isDaemon = true } }

        fun ok(app: String? = null): JSONObject = JSONObject().put("ok", true).apply { if (app != null) put("app", app) }
        fun err(why: String): JSONObject = JSONObject().put("ok", false).put("error", why)

        /**
         * Asks the running [app]. The answer, or null — absent: not running,
         * no socket, too slow, or it said it doesn't know the op.
         */
        fun ask(app: EuApps.App, req: JSONObject, timeoutMs: Long = DEFAULT_TIMEOUT_MS): JSONObject? =
            ask(XdgPaths.socket(app.name), req, timeoutMs)

        fun ask(app: String, op: String, timeoutMs: Long = DEFAULT_TIMEOUT_MS): JSONObject? =
            ask(XdgPaths.socket(app), JSONObject().put("op", op), timeoutMs)

        fun ask(file: File, req: JSONObject, timeoutMs: Long = DEFAULT_TIMEOUT_MS): JSONObject? {
            if (!file.exists()) return null
            val task = askers.submit<JSONObject?> {
                runCatching {
                    SocketChannel.open(StandardProtocolFamily.UNIX).use { c ->
                        c.connect(UnixDomainSocketAddress.of(file.toPath()))
                        // WHO ANSWERS IS ASKED TOO (2026-12-24): a socket of that name held by another account's
                        // program is not the app, whatever it says; nothing is sent to it and nothing it says is read
                        if (!FamilyPeer.own(c)) return@use null
                        writeLine(c, req.toString())
                        readLine(c)?.let { JSONObject(it) }
                    }
                }.getOrNull()
            }
            val got = runCatching { task.get(timeoutMs, TimeUnit.MILLISECONDS) }.getOrElse { task.cancel(true); null }
            return got?.takeUnless { !it.optBoolean("ok", false) && it.optString("error") == "unknown" }
        }

        /** True when [app] is running and answers. */
        fun isRunning(app: String, timeoutMs: Long = 800): Boolean =
            ask(XdgPaths.socket(app), JSONObject().put("op", "hello"), timeoutMs) != null

        private fun writeLine(c: SocketChannel, text: String) {
            val bytes = (text.replace('\n', ' ') + "\n").toByteArray(Charsets.UTF_8)
            require(bytes.size <= MAX_LINE + 1) { "too long" }
            val buf = ByteBuffer.wrap(bytes)
            while (buf.hasRemaining()) c.write(buf)
        }

        private fun readLine(c: SocketChannel): String? {
            val out = ByteArrayOutputStream()
            val buf = ByteBuffer.allocate(4096)
            while (out.size() < MAX_LINE) {
                buf.clear()
                val n = runCatching { c.read(buf) }.getOrDefault(-1)
                if (n < 0) break
                for (i in 0 until n) {
                    val b = buf.get(i)
                    if (b == '\n'.code.toByte()) return out.toString(Charsets.UTF_8)
                    out.write(b.toInt())
                }
            }
            return out.takeIf { it.size() > 0 }?.toString(Charsets.UTF_8)
        }
    }
}
