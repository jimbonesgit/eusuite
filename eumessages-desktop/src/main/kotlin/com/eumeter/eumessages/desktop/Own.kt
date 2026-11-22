package com.eumeter.eumessages.desktop

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.OutputStream
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

/**
 * EUMESSAGES' OWN, UNSEEN MESSENGERS (Jim, 2026-11-16: "if eumessages
 * runs its own small instance of eubrowser otherwise hidden that just runs
 * whatsapp web… if eumessages starts signal which is fine then hides it").
 *
 * For each service the person links here, eumessages keeps that service's
 * OWN program running with no window, on a profile of eumessages' own
 * (under its home folder), linked to the person's account the way any other
 * computer is. That program hears the messages (its notifications arrive on
 * the desktop's bus like anyone's) and sends what the person writes here.
 * The phone can be off; the person's everyday browser and Signal are not
 * touched and need not be open.
 *
 *  - WhatsApp: eubrowser's engine, windowless, on one page (WhatsApp Web);
 *    eubrowser's "Send from eumessages" layer does the sending (see [Web]).
 *  - Signal: Signal's own desktop program, windowless, driven over a private
 *    line only the program that starts it can hold (two pipes; no port).
 *
 * Linking is the one moment a window shows: the service's own "link a
 * device" screen. When that window is closed the program comes back unseen.
 */
class Own(private val store: Store, private val web: Web) {
    private val root = File(store.home, "own")

    fun start() {
        whatsapp.resume(); signal.resume()
        Runtime.getRuntime().addShutdownHook(Thread { whatsapp.halt(); signal.halt() })
    }

    /** The service a notification's sending process belongs to, when it is one of ours. */
    fun pkgOf(pid: Long): String? = when {
        pid <= 0 -> null
        whatsapp.owns(pid) -> Sources.WHATSAPP
        signal.owns(pid) -> Sources.SIGNAL
        else -> null
    }

    /** One program kept running for one service. */
    abstract inner class Kept(val pkg: String, private val name: String) {
        protected val dir = File(root, name)
        @Volatile protected var process: Process? = null
        @Volatile private var showing = false
        @Volatile private var wanted = false
        /** Why it is not running although the person asked for it, in words for Settings and the first-run card; "" = no trouble. */
        @Volatile var trouble = ""; private set

        /** The program this needs is on this computer. */
        abstract val possible: Boolean
        /** The person linked it (it is started with eumessages from then on). */
        val on get() = store.pref("own.$name") == "1"
        /** Its window is open for linking. */
        val linking get() = showing && process?.isAlive == true
        val running get() = process?.isAlive == true
        /** Signed in and able to send, now. */
        abstract val ready: Boolean

        protected abstract fun command(visible: Boolean): List<String>
        protected open fun started(p: Process, visible: Boolean) {}
        protected open fun stopped() {}

        fun owns(pid: Long): Boolean {
            val mine = process?.takeIf { it.isAlive }?.pid() ?: return false
            var p = pid
            repeat(6) {
                if (p == mine) return true
                p = runCatching { File("/proc/$p/stat").readText().substringAfterLast(')').trim().split(' ')[1].toLong() }.getOrDefault(0)
                if (p <= 1) return false
            }
            return false
        }

        fun resume() { if (on && possible) run(visible = false) }

        /** Opens the service's own window to link this computer; closing it puts the program out of sight. */
        fun link() {
            if (!possible) return
            store.setPref("own.$name", "1")
            run(visible = true)
        }

        /** Stops it and forgets the profile: the service sees this computer as gone at its next look. */
        fun unlink() {
            store.setPref("own.$name", "")
            halt()
            runCatching { dir.deleteRecursively() }
            store.bump()
        }

        fun halt() {
            wanted = false
            process?.let { p -> p.destroy(); if (!p.waitFor(4, TimeUnit.SECONDS)) p.destroyForcibly() }
            process = null; stopped()
        }

        @Synchronized private fun run(visible: Boolean) {
            halt()
            dir.mkdirs()
            wanted = true; showing = visible
            val p = runCatching {
                ProcessBuilder(command(visible)).redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start()
            }.getOrNull()
            // the person pressed Link and nothing came up: say so where they are looking (the row's own line)
            if (p == null) { trouble = "${Sources.label(pkg)}'s program could not be started on this computer."; store.bump(); return }
            trouble = ""
            process = p
            started(p, visible)
            store.bump()
            Thread({
                p.waitFor()
                stopped()
                if (process !== p || !wanted || !on) return@Thread
                // the linking window was closed: carry on unseen. A crash: again, after a breath.
                if (!visible) Thread.sleep(30_000)
                if (process === p && wanted && on) run(visible = false)
            }, "eumessages-own-$name").apply { isDaemon = true }.start()
        }
    }

    // ── WhatsApp: a windowless eubrowser on one page ───────────────────────

    val whatsapp = object : Kept(Sources.WHATSAPP, "whatsapp") {
        // eubrowser's launcher lays the layer beside the engine on every start (an engine update cannot drop it)
        private val launcher = File(System.getProperty("user.home"), ".local/bin/eubrowser")
        override val possible get() = launcher.canExecute() && runCatching { "--for-eumessages" in launcher.readText() }.getOrDefault(false)
        override val ready get() = running && web.browserReady(pkg)

        override fun command(visible: Boolean): List<String> {
            // This profile exists to hold one page and send from it: the layer's
            // switch is on here (and only here), the page may notify, and
            // nothing of a first run gets in the way.
            File(dir, "user.js").writeText(
                listOf(
                    "eubrowser.eumessages.send" to "true",
                    "permissions.default.desktop-notification" to "1",
                    "browser.aboutwelcome.enabled" to "false",
                    "browser.startup.homepage_override.mstone" to "\"ignore\"",
                    "browser.shell.checkDefaultBrowser" to "false",
                    "browser.startup.page" to "0",
                    "browser.sessionstore.resume_from_crash" to "false",
                    "datareporting.policy.dataSubmissionEnabled" to "false",
                ).joinToString("") { (k, v) -> "user_pref(\"$k\", $v);\n" },
            )
            return listOfNotNull(launcher.path, "--for-eumessages", dir.path, "--headless".takeIf { !visible }, "https://web.whatsapp.com/")
        }
    }

    // ── Signal: its own program, windowless, on a private line ─────────────

    val signal = object : Kept(Sources.SIGNAL, "signal") {
        private val program = listOf("/opt/Signal/signal-desktop", "/usr/bin/signal-desktop").map(::File).firstOrNull { it.canExecute() }
        override val possible get() = program != null
        @Volatile private var line: Cdp? = null
        @Volatile private var linked = false
        override val ready get() = running && !linking && linked

        override fun command(visible: Boolean): List<String> {
            return chromiumLine(program!!.path, File(dir, "data"), File(dir, "line"), visible)
        }

        override fun started(p: Process, visible: Boolean) {
            val pipes = File(dir, "line")
            Thread({
                val cdp = runCatching { Cdp(File(pipes, "in"), File(pipes, "out")) }.getOrNull() ?: return@Thread
                line = cdp
                while (p.isAlive && line === cdp) {
                    val now = runCatching { cdp.page()?.let { cdp.eval(it, SignalPage.READY) } == "true" }.getOrDefault(false)
                    if (now != linked) { linked = now; store.bump() }
                    Thread.sleep(if (now) 15_000 else 3_000)
                }
            }, "eumessages-own-signal-line").apply { isDaemon = true }.start()
        }

        override fun stopped() { line?.close(); line = null; if (linked) { linked = false; store.bump() } }

        /** Sends one message the person wrote, through Signal's own window: (went, why not). */
        fun send(title: String, phone: String, text: String): Pair<Boolean, String> {
            val cdp = line ?: return false to "gone"
            return runCatching {
                val page = cdp.page() ?: return false to "gone"
                cdp.call("Emulation.setFocusEmulationEnabled", JSONObject().put("enabled", true), page)
                val opened = cdp.eval(page, SignalPage.open(title, phone), awaitMs = 20_000)
                if (opened != "ok") return false to opened.ifBlank { "wrong-chat" }
                // typed as keys are typed, a line at a time, Shift+Enter between
                text.split('\n').forEachIndexed { i, l ->
                    if (i > 0) cdp.key(page, "Enter", 13, shift = true)
                    if (l.isNotEmpty()) cdp.call("Input.insertText", JSONObject().put("text", l), page)
                }
                Thread.sleep(150)
                val shows = cdp.eval(page, SignalPage.holds(title, text))
                if (shows != "ok") { cdp.eval(page, SignalPage.CLEAR); return false to shows.ifBlank { "not-written" } }
                cdp.key(page, "Enter", 13, shift = false)
                val end = System.currentTimeMillis() + 6000
                while (System.currentTimeMillis() < end) {
                    if (cdp.eval(page, SignalPage.EMPTY) == "true") return true to ""
                    Thread.sleep(150)
                }
                false to "not-confirmed"
            }.getOrElse { false to "gone" }
        }
    }.also { s ->
        web.doers[Sources.SIGNAL] = Web.Doer(ready = { s.ready }) { job -> s.send(job.optString("title"), job.optString("phone"), job.optString("text")) }
    }
}

/** The command that starts a Chromium-built [program] on its own [data] folder with the private line's two pipes in [pipes]. */
internal fun chromiumLine(program: String, data: File, pipes: File, visible: Boolean): List<String> {
    pipes.mkdirs()
    val toIt = File(pipes, "in"); val fromIt = File(pipes, "out")
    for (f in listOf(toIt, fromIt)) { f.delete(); ProcessBuilder("mkfifo", "-m", "600", f.path).start().waitFor() }
    // the program reads its orders on descriptor 3 and answers on 4; the shell hands it both and becomes it
    return listOf("sh", "-c", "i=\"$1\"; o=\"$2\"; shift 2; exec \"$@\" 3<\"${'$'}i\" 4>\"${'$'}o\"", "sh", toIt.path, fromIt.path,
        program, "--user-data-dir=${data.path}", "--remote-debugging-pipe") +
        (if (visible) emptyList() else listOf("--ozone-platform=headless"))
}

/**
 * The private line to a Chromium-built program started with
 * `--remote-debugging-pipe`: JSON messages ended by a zero byte, ours on its
 * descriptor 3, its on 4. Only the process that made the pipes holds them.
 */
internal class Cdp(toIt: File, fromIt: File) {
    // Opening a named pipe waits for the other end; the order matches the shell's (3< then 4>).
    private val out: OutputStream = FileOutputStream(toIt)
    private val input = FileInputStream(fromIt)
    private val ids = AtomicLong()
    private val waiting = ConcurrentHashMap<Long, CompletableFuture<JSONObject>>()
    @Volatile private var session: Pair<String, String>? = null   // target id → session id

    init {
        Thread({
            val buf = java.io.ByteArrayOutputStream()
            runCatching {
                while (true) {
                    val b = input.read()
                    if (b < 0) break
                    if (b != 0) { buf.write(b); continue }
                    val o = runCatching { JSONObject(buf.toString(Charsets.UTF_8)) }.getOrNull(); buf.reset()
                    if (o != null && o.has("id")) waiting.remove(o.getLong("id"))?.complete(o)
                }
            }
            waiting.values.forEach { it.completeExceptionally(java.io.IOException("closed")) }
        }, "eumessages-cdp").apply { isDaemon = true }.start()
    }

    fun close() { runCatching { out.close() }; runCatching { input.close() } }

    fun call(method: String, params: JSONObject = JSONObject(), sessionId: String? = null, waitMs: Long = 10_000): JSONObject {
        val id = ids.incrementAndGet()
        val f = CompletableFuture<JSONObject>(); waiting[id] = f
        val m = JSONObject().put("id", id).put("method", method).put("params", params)
        if (sessionId != null) m.put("sessionId", sessionId)
        synchronized(out) { out.write(m.toString().toByteArray(Charsets.UTF_8)); out.write(0); out.flush() }
        val o = try { f.get(waitMs, TimeUnit.MILLISECONDS) } finally { waiting.remove(id) }
        if (o.has("error")) throw java.io.IOException(o.getJSONObject("error").optString("message"))
        return o.optJSONObject("result") ?: JSONObject()
    }

    /** A session on the program's main window, or null while it has none. */
    fun page(): String? {
        val targets = call("Target.getTargets").optJSONArray("targetInfos") ?: JSONArray()
        val t = (0 until targets.length()).map { targets.getJSONObject(it) }.filter { it.optString("type") == "page" }
            .let { ps -> ps.firstOrNull { it.optString("url").endsWith("background.html") } ?: ps.firstOrNull() } ?: return null
        val id = t.getString("targetId")
        session?.takeIf { it.first == id }?.let { return it.second }
        val s = call("Target.attachToTarget", JSONObject().put("targetId", id).put("flatten", true)).getString("sessionId")
        session = id to s
        return s
    }

    /** Runs [js] (an expression; may be a promise) in the page and returns its value as text. */
    fun eval(sessionId: String, js: String, awaitMs: Long = 8_000): String {
        val r = call("Runtime.evaluate", JSONObject().put("expression", js).put("awaitPromise", true).put("returnByValue", true), sessionId, awaitMs)
        if (r.has("exceptionDetails")) return "error"
        val v = r.optJSONObject("result") ?: return ""
        return if (v.has("value")) v.get("value").toString() else ""
    }

    fun key(sessionId: String, key: String, code: Int, shift: Boolean) {
        for (type in listOf("rawKeyDown", "keyUp")) {
            val p = JSONObject().put("type", type).put("key", key).put("code", key).put("windowsVirtualKeyCode", code).put("nativeVirtualKeyCode", code)
            if (shift) p.put("modifiers", 8)
            if (type == "rawKeyDown" && key == "Enter") p.put("type", "keyDown").put("text", "\r").put("unmodifiedText", "\r")
            call("Input.dispatchKeyEvent", p, sessionId)
        }
    }
}

/**
 * What is done on Signal's own window to send one message, as the person
 * would by hand: find the conversation, check its heading IS the name asked
 * for, leave the caret in its message box. It would rather not send than
 * send wrongly. Every place the window's parts are named is in [PARTS] —
 * when Signal changes its window's shape, that is the place to mend.
 */
internal object SignalPage {
    private const val PARTS = """
      const P = {
        list: () => document.querySelector('.module-left-pane, #LeftPane, [class*="LeftPane"]'),
        heading: () => { const h = document.querySelector('.module-ConversationHeader, [class*="ConversationHeader"]'); if (!h) return '';
          const t = h.querySelector('[class*="title"], [class*="Title"]'); return ((t || h).innerText || '').split('\n')[0]; },
        box: () => document.querySelector('.ql-editor[contenteditable="true"], [class*="CompositionInput"] [contenteditable="true"]'),
        search: () => { const l = P.list(); return l && l.querySelector('input[type="text"], input[type="search"], input:not([type])'); },
        rows: name => { const l = P.list(); if (!l) return []; const rows = new Set();
          for (const e of l.querySelectorAll('[title], [class*="name"], [class*="Name"], bdi')) {
            if (e.querySelector('[title], [class*="name"], [class*="Name"]')) continue;
            if (same(e.getAttribute('title') || e.innerText, name)) rows.add(e.closest('button, [role="row"], [role="button"], [role="listitem"]') || e); }
          return [...rows]; },
      };
      const norm = s => String(s || '').normalize('NFC').replace(/[‎‏‪-‮⁦-⁩]/g, '').replace(/\s+/g, ' ').trim();
      const digits = s => String(s || '').replace(/\D/g, '');
      const same = (a, b) => { const x = norm(a), y = norm(b); if (!x || !y) return false; if (x === y) return true;
        const dx = digits(x), dy = digits(y); return dx.length >= 7 && dx === dy && !/[^\d\s+()\-.]/.test(x + y); };
      const sleep = ms => new Promise(r => setTimeout(r, ms));
      const until = async (f, ms) => { const end = Date.now() + ms; for (;;) { const v = f(); if (v) return v; if (Date.now() >= end) return null; await sleep(120); } };
      const press = el => { for (const t of ['mousedown', 'mouseup', 'click']) el.dispatchEvent(new MouseEvent(t, { bubbles: true, cancelable: true, view: window, button: 0 })); };
      const setInput = (el, v) => { Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value').set.call(el, v); el.dispatchEvent(new Event('input', { bubbles: true })); };
    """

    private fun q(s: String) = JSONObject.quote(s)

    /** Linked and showing its conversations (not the link-a-device screen). */
    val READY = "(() => { $PARTS return String(!!P.list()); })()"

    /** Opens the conversation named [title] and leaves the caret in its empty box: "ok" or why not. */
    fun open(title: String, phone: String) = """(async () => { $PARTS
      const name = ${q(title)}, phone = ${q(phone)};
      if (!P.list()) return 'signed-out';
      if (!same(P.heading(), name)) {
        let rows = P.rows(name);
        if (rows.length > 1) return 'two-chats';
        let searched = null;
        if (!rows.length) {
          searched = P.search(); if (!searched) return 'no-chat';
          searched.focus(); setInput(searched, digits(phone).length >= 7 ? phone : name);
          rows = (await until(() => { const r = P.rows(name); return r.length ? r : null; }, 5000)) || [];
          if (!rows.length) { setInput(searched, ''); return 'no-chat'; }
          rows = [rows[0]];
        }
        press(rows[0]);
        const opened = await until(() => same(P.heading(), name), 5000);
        if (searched) setInput(searched, '');
        if (!opened) return 'wrong-chat';
      }
      const box = await until(P.box, 3000);
      if (!box) return 'no-box';
      if (norm(box.innerText)) return 'not-written:the window already holds unsent text for this conversation';
      box.focus();
      const sel = getSelection(); sel.selectAllChildren(box); sel.collapseToEnd();
      return document.activeElement === box || box.contains(document.activeElement) ? 'ok' : 'no-box';
    })()"""

    /** The open conversation is still [title] and its box holds exactly [text]. */
    fun holds(title: String, text: String) = """(() => { $PARTS
      if (!same(P.heading(), ${q(title)})) return 'wrong-chat';
      const box = P.box(); return box && norm(box.innerText) === norm(${q(text)}) ? 'ok' : 'not-written';
    })()"""

    val EMPTY = "(() => { $PARTS const b = P.box(); return String(!b || !norm(b.innerText)); })()"
    val CLEAR = "(() => { $PARTS const b = P.box(); if (b) { b.focus(); document.execCommand('selectAll'); document.execCommand('delete'); } return 'ok'; })()"
}
