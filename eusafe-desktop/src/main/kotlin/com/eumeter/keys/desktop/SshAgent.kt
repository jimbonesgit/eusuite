package com.eumeter.keys.desktop

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.font.FontFamily
import com.eumeter.keys.core.EntryDraft
import com.eumeter.keys.core.EntryVersion
import com.eumeter.keys.core.Kinds
import com.eumeter.keys.core.SshKeys
import com.eumeter.keys.core.SshWire
import com.eumeter.keys.core.VaultState
import com.eumeter.keys.ui.Hint
import com.eumeter.keys.ui.IconAction
import com.eumeter.keys.ui.Label
import com.eumeter.keys.ui.LockModel
import com.eumeter.keys.ui.Section
import com.eumeter.keys.ui.SwitchRow
import java.io.File
import java.net.StandardProtocolFamily
import java.net.UnixDomainSocketAddress
import java.nio.ByteBuffer
import java.nio.channels.ServerSocketChannel
import java.nio.channels.SocketChannel
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.PosixFilePermissions

/**
 * EUSAFE AS THE SSH AGENT OF THIS COMPUTER (docs/EUSAFE.md §14.21): `ssh`, `git` and `ssh-keygen -Y sign` ask it
 * to sign with the SSH keys kept in the vault. It speaks two requests of the agent protocol and refuses the
 * rest: list the public keys (11 → 12), sign (13 → 14).
 *
 * WHAT IT WILL AND WON'T DO
 *  - nothing unless the person switched it on; the socket is not even there while it is off;
 *  - a private key never leaves eusafe: only signatures do. Keys cannot be added, removed or read through it;
 *  - only the vault's own entries (never an entry of a shared collection: a member could plant a key there);
 *  - locked: the unlock box comes up and the asker waits ([UNLOCK_MS]); no unlock, no keys. A program that only
 *    LISTS the keys (every `git fetch` in the background does) brings the box once; left unanswered, listing does
 *    not bring it again for [LIST_REST_MS] (2026-12-24: it came with the keyboard at every fetch);
 *  - EVERY PROGRAM IS ASKED ABOUT in eusafe's own window before its first signature with a key: which program
 *    (as the kernel names it), which key, and what is being signed as far as the request says (the user name of
 *    a sign-in; the namespace of a signed file). "Until eusafe locks" lasts until the next lock; a program the
 *    kernel could not name is asked about every time;
 *  - only this account may connect (the folder is 0700, and the kernel is asked who is at the other end);
 *  - a request over [MAX_MESSAGE] bytes, a connection that says nothing for [IDLE_MS], more than
 *    [MAX_CONNECTIONS] at once: closed.
 */
class SshAgent(
    private val model: LockModel,
    val socketPath: Path = defaultSocket(),
    private val raise: () -> Unit = {},
    private val raiseToUnlock: () -> Unit = {},
    /** The program asking, for the question and the tick: the process that made the connection ([Who]); null: not known. */
    private val peerOf: (Who?) -> String? = { it?.line },
    /** The terminal session a process runs in ([Peers.session]); null: none that can be told. */
    private val sessionOf: (String) -> String? = { Peers.session(it) },
    /** The one rest for every door's questions ([AskRest]); the running program gives all three doors the same one. */
    private val rest: AskRest = AskRest(),
    /** Whether what is kept on this computer about other programs is eusafe's own ([Bridge.trusted]); false: nothing is given. */
    private val trusted: () -> Boolean = { true },
) {
    @Volatile private var server: ServerSocketChannel? = null
    private val serving = java.util.concurrent.atomic.AtomicInteger()
    private val watch = java.util.concurrent.Executors.newSingleThreadScheduledExecutor { r -> Thread(r, "eusafe-ssh-watch").apply { isDaemon = true } }
    /** "fingerprint|program file|terminal session" the person allowed until the next lock, with the unlock they were allowed in. */
    private val allowed = HashSet<String>()
    private var allowedIn = -1
    private val asking = Any()
    @Volatile internal var unlockMs = UNLOCK_MS
    /** When a listing last brought the unlock box and nobody unlocked; 0: never, or unlocked since. */
    @Volatile private var listUnanswered = 0L
    @Volatile internal var listRestMs = LIST_REST_MS
    @Volatile internal var askMs = ASK_MS
    @Volatile internal var idleMs = IDLE_MS

    val running: Boolean get() = server != null

    @Synchronized fun start() {
        if (server != null) return
        // (who connects is asked of the kernel each time, and the folder is looked at: one start for every door, [Peer.listen])
        val s = Peer.listen(socketPath, "the SSH agent")
        server = s
        Thread({
            while (true) {
                val c = runCatching { s.accept() }.getOrNull() ?: break
                if (!Peer.own(c)) { runCatching { c.close() }; continue }
                if (serving.incrementAndGet() > MAX_CONNECTIONS) { serving.decrementAndGet(); runCatching { c.close() }; continue }
                runCatching { Thread({ try { serve(c) } finally { serving.decrementAndGet() } }, "eusafe-ssh-client").apply { isDaemon = true }.start() }
                    .onFailure { serving.decrementAndGet(); runCatching { c.close() } }
            }
        }, "eusafe-ssh-agent").apply { isDaemon = true }.start()
    }

    @Synchronized fun stop() {
        server?.close(); server = null
        runCatching { Files.deleteIfExists(socketPath) }
        synchronized(allowed) { allowed.clear() }
    }

    private fun serve(c: SocketChannel) = try {
        c.use {
            while (true) {
                // each request must come whole within the idle time; an answer that is never read holds no thread
                val late = watch.schedule({ runCatching { c.close() } }, idleMs, java.util.concurrent.TimeUnit.MILLISECONDS)
                val msg = try { readMessage(c) } finally { late.cancel(false) } ?: break
                // (which process made this connection, asked of the kernel for each request: [Who])
                val who = Who.of(c)
                // (one that lives in a sandbox or container of its own can carry any name there: refused and said, [Who.apart])
                if (who?.apart == true) { if (apartSaid.add(who.exe.orEmpty())) model.fail("A program asked eusafe's SSH agent for a key: ${who.line}. ${Who.APART}"); break }
                val answer = try { handle(msg, { peerOf(who) }) { who?.still() == true } } catch (e: Throwable) { FAILURE }
                val out = ByteBuffer.wrap(SshWire.Writer().bytes(answer).done())
                val slow = watch.schedule({ runCatching { c.close() } }, idleMs, java.util.concurrent.TimeUnit.MILLISECONDS)
                try { while (out.hasRemaining()) c.write(out) } finally { slow.cancel(false) }
            }
        }
    } catch (_: Throwable) {}

    /** The askers from elsewhere already said ([Who.APART]): once each. */
    private val apartSaid = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

    private fun readFully(c: SocketChannel, n: Int): ByteArray? {
        val buf = ByteBuffer.allocate(n)
        while (buf.hasRemaining()) if (c.read(buf) < 0) return null
        return buf.array()
    }

    private fun readMessage(c: SocketChannel): ByteArray? {
        val head = readFully(c, 4) ?: return null
        val len = SshWire.Reader(head).u32()
        if (len < 1 || len > MAX_MESSAGE) return null     // (closed: no real request is that long, and none is empty)
        return readFully(c, len.toInt())
    }

    /** One of the vault's own SSH keys, with the entry that keeps it. */
    class Kept(val uid: String, val title: String, val key: SshKeys.Key)

    /** The keys of an open vault, for showing (their private halves already let go): its own entries, not archived, each with a key eusafe reads; the most recently changed first. */
    fun keys(state: VaultState = model.openState() ?: VaultState.EMPTY): List<Kept> = keysOf(state).onEach { it.key.wipe() }

    /** Waits for the vault to be opened, bringing the window up once; null: it was not. A device with no vault is not asked. */
    private fun opened(listing: Boolean = false): VaultState? {
        model.openState()?.let { listUnanswered = 0; rest.unlocked(); return it }
        if (model.screen !is LockModel.Screen.Locked) return null
        // (a listing that was left unanswered a short while ago asks nobody again: the program is told "no keys")
        if (listing && listUnanswered != 0L && System.currentTimeMillis() - listUnanswered in 0..listRestMs) return null
        // (and the unlock box is not brought up without end for a signature either: the one rest of every door, [AskRest])
        if (!rest.unlockAsked(WHO)) { rest.say(model); return null }
        // (why the unlock is asked, said in the box; taken back when this asker stops waiting)
        val why = "ssh asks for a key kept in eusafe"; model.attention = why
        raiseToUnlock()
        val until = System.currentTimeMillis() + unlockMs
        while (System.currentTimeMillis() < until) {
            Thread.sleep(200)
            model.openState()?.let { listUnanswered = 0; rest.unlocked(); return it }
            if (model.screen !is LockModel.Screen.Locked) break
        }
        if (model.attention === why) model.attention = null
        if (listing && model.screen is LockModel.Screen.Locked) listUnanswered = System.currentTimeMillis()
        return null
    }

    internal fun handle(msg: ByteArray, peer: () -> String? = { null }, still: () -> Boolean = { true }): ByteArray {
        val r = SshWire.Reader(msg)
        return when (r.byte()) {
            REQUEST_IDENTITIES -> {
                val ks = opened(listing = true)?.takeIf { trusted() }?.let(::keysOf).orEmpty()
                val w = SshWire.Writer().byte(IDENTITIES_ANSWER).u32(ks.size.toLong())
                // (only the public half is asked for; and beside it the key's own comment, never the entry's name: [listed])
                for (k in ks) { k.key.wipe(); w.bytes(k.key.blob).string(listed(k)) }
                w.done()
            }
            SIGN_REQUEST -> {
                val blob = r.bytes(); val data = r.bytes(); val flags = r.u32().toInt()
                val state = opened() ?: return FAILURE
                if (!trusted()) return FAILURE
                val all = keysOf(state)
                try {
                    val k = all.firstOrNull { it.key.blob.contentEquals(blob) } ?: return FAILURE
                    if (!allow(k, peer(), whatIsSigned(data), still)) return FAILURE
                    // (asked while it was open; locked since: nothing is signed)
                    if (model.openState() == null) return FAILURE
                    val sig = k.key.sign(data, flags) ?: return FAILURE
                    model.used(k.uid)
                    SshWire.Writer().byte(SIGN_RESPONSE).bytes(sig).done()
                } finally { all.forEach { it.key.wipe() } }   // the private halves read for this request are let go with it
            }
            else -> FAILURE
        }
    }

    private fun allow(k: Kept, program: String?, what: String, still: () -> Boolean = { true }): Boolean {
        // (the process number changes with every ssh; the program's file is what the person allowed)
        // A PROGRAM THAT RUNS OTHER PEOPLE'S TEXT IS NOT ONE PROGRAM (2026-12-24): python3, a shell, node or java is
        // the file behind every script of its kind, so a tick for it would let all of them sign unasked. For those
        // the tick is not offered and every signature is asked ([runsScripts]).
        // THE TICK IS FOR ONE KEY, ONE PROGRAM FILE AND ONE TERMINAL (2026-12-24). It was for the file alone, and the
        // file is all the kernel says of a process: /usr/bin/ssh started by anything, with anything loaded into it
        // (LD_PRELOAD), is /usr/bin/ssh. Now the tick also holds the terminal session the asking process runs in (its
        // session's first process, which a program cannot join from outside, with that process's start time), and is
        // offered only where there is one: exactly one program named, its file read and shown as it is ([Peers.one]),
        // not a runner of scripts, in a session with a terminal. Started anywhere else, the same file is asked about.
        // AND NEVER FOR SSH'S OWN SERVER (2026-12-25): where the asker is sshd, the request came through a forwarded
        // agent from another computer, and a tick would let that far end sign unasked for as long as eusafe is open.
        val one = Peers.one(program)?.takeIf { !runsScripts(it.first) && !forwards(it.first) }
        val tag = one?.let { (file, pid) -> sessionOf(pid)?.let { k.key.fingerprint + "|" + file + "|" + it } }
        synchronized(allowed) {
            if (allowedIn != model.locks) { allowed.clear(); allowedIn = model.locks }
            if (tag != null && tag in allowed) return true
        }
        // (a program refused three times is not asked about again for a while, and takes no keyboard: [AskRest])
        if (rest.resting(WHO)) { rest.say(model); return false }
        val answer = kotlinx.coroutines.CompletableDeferred<Boolean>()
        val ask = LockModel.SshAsk(com.eumeter.keys.core.Shown.name(k.title.ifBlank { k.key.comment }, 60), k.key.kindWords, k.key.fingerprint, program, what, mayRemember = tag != null, answer = answer)
        synchronized(asking) {
            // one question at a time: a second asker waits its turn (or its time)
            val until = System.currentTimeMillis() + askMs
            while (model.sshAsk != null && System.currentTimeMillis() < until) Thread.sleep(100)
            if (model.sshAsk != null) return false
            model.sshAsk = ask
        }
        raise()
        val yes = try { kotlinx.coroutines.runBlocking { kotlinx.coroutines.withTimeoutOrNull(askMs) { answer.await() } } == true } finally { if (model.sshAsk === ask) model.sshAsk = null }
        if (yes) rest.yes(WHO) else if (rest.no(WHO)) rest.say(model)
        // (the yes was for what the question named: a program that became another while it stood gets no signature and no tick)
        if (yes && !still()) { model.fail("Nothing was signed: the program that asked to use ${ask.key} was no longer the same program when you answered."); return false }
        if (yes && tag != null && ask.untilLock) synchronized(allowed) { if (allowedIn == model.locks) allowed += tag }
        return yes
    }

    companion object {
        const val REQUEST_IDENTITIES = 11
        const val IDENTITIES_ANSWER = 12
        const val SIGN_REQUEST = 13
        const val SIGN_RESPONSE = 14
        internal val FAILURE = byteArrayOf(5)
        const val MAX_MESSAGE = 256 * 1024L
        const val MAX_CONNECTIONS = 16
        const val UNLOCK_MS = 45_000L
        /** How long a listing of the keys that nobody unlocked for keeps the next listings from asking again. */
        const val LIST_REST_MS = 10 * 60_000L
        const val ASK_MS = 60_000L
        const val IDLE_MS = 30_000L

        /** The SSH agent's askers, to the one rest ([AskRest]): ssh says nothing of itself that could tell them apart. */
        const val WHO = "ssh"

        fun defaultSocket(): Path = Bridge.defaultSocket().resolveSibling("ssh.sock")

        /**
         * WHAT A LISTING SAYS BESIDE A PUBLIC KEY (2026-12-24): the key's own comment, the words that are part of the
         * key (for one made here, the name the person gave it; for one pasted in, what its file said), cleaned; where
         * it has none, "eusafe" and the end of its fingerprint. It was the ENTRY'S NAME ("prod root"), which is the
         * person's own note about the key and goes to any program of this account that asks while eusafe is unlocked,
         * with no question.
         */
        internal fun listed(k: Kept): String = listed(k.key.comment, k.key.fingerprint)
        internal fun listed(comment: String, fingerprint: String): String =
            com.eumeter.keys.core.Shown.name(comment, 80).ifBlank { "eusafe " + fingerprint.takeLast(8) }

        /**
         * Whether the program file [exe] is one that runs whatever script or command it is given, so that its file
         * says nothing about what is asking: the interpreters and shells, by the file's own name with any version
         * taken off ("python3.12" is python). A file that was deleted or replaced since it started is one too (the
         * kernel writes " (deleted)" after it): what runs is no longer the file a person could look at.
         */
        internal fun runsScripts(exe: String): Boolean {
            if (exe.endsWith(" (deleted)")) return true
            val name = exe.substringAfterLast('/').lowercase().replace(Regex("[-_.]?[0-9][0-9.]*([a-z]*)$"), "")
            return name in SCRIPT_RUNNERS
        }
        /** [exe] is ssh's server, which asks on behalf of another computer (agent forwarding): "sshd", "sshd-session", "sshd-auth". */
        internal fun forwards(exe: String): Boolean = exe.substringAfterLast('/').lowercase().let { it == "sshd" || it.startsWith("sshd-") }

        private val SCRIPT_RUNNERS = setOf("python", "pypy", "perl", "ruby", "node", "nodejs", "deno", "bun", "php", "lua", "luajit", "tclsh", "wish",
            "guile", "rscript", "r", "julia", "java", "kotlin", "groovy", "scala", "jshell", "dotnet", "mono", "pwsh", "powershell",
            "sh", "bash", "dash", "zsh", "fish", "ksh", "mksh", "csh", "tcsh", "ash", "busybox", "toybox", "env", "xargs", "nohup", "timeout",
            "awk", "gawk", "mawk", "sed", "expect", "make", "qemu-x86_64", "ld-linux-x86-64.so", "ld.so", "wine", "electron")

        internal fun keysOf(state: VaultState): List<Kept> = state.own.asSequence()
            .filter { !it.deleted && !it.current.archived && !com.eumeter.keys.core.Sharing.inner(it.current.kind) }
            .sortedByDescending { it.current.at }
            .mapNotNull { h -> (SshKeys.of(h.current) as? SshKeys.Read.Ok)?.let { Kept(h.uid, h.current.title, it.key) } }
            .distinctBy { it.key.fingerprint }.take(64).toList()

        /**
         * What a request asks to have signed, as far as the request itself says: a sign-in names its user (never its
         * server: that is not in what is signed), a signed file its namespace ("git" for a commit).
         */
        internal fun whatIsSigned(data: ByteArray): String = runCatching {
            if (data.size >= 6 && String(data, 0, 6, Charsets.US_ASCII) == "SSHSIG") {
                val ns = SshWire.Reader(data, 6).string().filter { it.isLetterOrDigit() || it in "-_.@" }.take(40)
                return if (ns == "git") "a git commit or tag" else "a file or message (as \u201c$ns\u201d)"
            }
            val r = SshWire.Reader(data)
            r.bytes()
            if (r.byte() != 50) return "something eusafe cannot read"
            // (the name is the asking program's own words: cleaned for showing, line breaks and signs that turn text round taken out)
            val user = com.eumeter.keys.core.Shown.name(r.string(), 64)
            val service = r.string(); val method = r.string()
            if (service == "ssh-connection" && method.startsWith("publickey")) "a sign-in as \u201c$user\u201d" else "something eusafe cannot read"
        }.getOrDefault("something eusafe cannot read")

        /** A new Server entry holding a new Ed25519 key; what is saved (the caller saves it). */
        fun newKeyDraft(name: String): EntryDraft = EntryDraft(kind = Kinds.SERVER, title = name, fields = listOf(EntryVersion.Field("Private key", SshKeys.generate(name), true)))

        /** The command line's part (`eusafe --ssh-env`, `--ssh-keys`): true when [args] were for it, with its exit code in [code]. Starts no window and opens no vault. */
        fun commandLine(args: Array<String>, out: java.io.PrintStream = System.out, err: java.io.PrintStream = System.err, socket: Path = defaultSocket()): Int? {
            when {
                "--ssh-env" in args -> { out.println("SSH_AUTH_SOCK=$socket; export SSH_AUTH_SOCK;"); return 0 }
                "--ssh-keys" in args -> {
                    if (!Files.exists(socket)) { err.println("eusafe's SSH agent is not running: start eusafe and switch it on (Settings, SSH keys)."); return 1 }
                    return runCatching {
                        SocketChannel.open(UnixDomainSocketAddress.of(socket)).use { c ->
                            c.write(ByteBuffer.wrap(SshWire.Writer().bytes(byteArrayOf(REQUEST_IDENTITIES.toByte())).done()))
                            fun read(n: Int): ByteArray { val b = ByteBuffer.allocate(n); while (b.hasRemaining()) require(c.read(b) >= 0) { "cut short" }; return b.array() }
                            val len = SshWire.Reader(read(4)).u32()
                            require(len in 1..MAX_MESSAGE * 8)
                            val r = SshWire.Reader(read(len.toInt()))
                            require(r.byte() == IDENTITIES_ANSWER)
                            val n = r.u32()
                            if (n == 0L) { err.println("eusafe gave no keys: it is locked, or keeps no SSH key."); return@use 1 }
                            repeat(n.toInt()) {
                                val blob = r.bytes(); val comment = r.string()
                                out.println(SshWire.Reader(blob).string() + " " + java.util.Base64.getEncoder().encodeToString(blob) + " " + comment.replace(Regex("[\\r\\n]"), " "))
                            }
                            0
                        }
                    }.getOrElse { err.println("eusafe's SSH agent did not answer."); 1 }
                }
                else -> return null
            }
        }
    }
}

/**
 * EUSAFE STARTED WITH THE COMPUTER, for the person who wants it running (Settings › This computer, 2026-12-30) or for the SSH agent
 * (docs/EUSAFE.md §14.26): one entry in `~/.config/autostart`
 * (eu-desk [com.eumeter.desk.Autostart], as eusync's own) that runs the installed program with [ARG]. Written when
 * the person switches it on or the agent is switched on; taken away when the person switches it off, or with the agent where the
 * person never asked for it themselves ([wished]). Started so, eusafe is in the
 * tray with no window (never out of sight: with no tray its window comes up, SafeStay) and stays locked; the agent brings the window up for the unlock when a key is first asked for.
 */
internal object AtLogin {
    const val ARG = "--hidden"

    /** The person's own word, one empty file beside this computer's record: what keeps the entry when the agent goes. */
    private fun wish(dir: File) = File(dir, "start-with-computer")
    private val config: File get() = DesktopPlatform.xdg("XDG_CONFIG_HOME", ".config").resolve("eusafe")
    fun wished(dir: File = config): Boolean = wish(dir).isFile

    /** Whether a start with [ARG] has anything to stay for. */
    fun wanted(s: BridgeSettings, wished: Boolean = wished()): Boolean = s.sshAgent || wished

    /** The person's switch. Gives how it stands after. */
    fun person(on: Boolean, dir: File = config, put: (Boolean) -> Boolean = ::set): Boolean {
        if (put(on)) runCatching { if (on) com.eumeter.common.SafeFile.writeText(wish(dir), "", ownerOnly = true) else wish(dir).delete() }
        return isOn()
    }

    /** The SSH agent was switched on or off: with it eusafe is there from the login on; without it, only where the person wants that. */
    fun agent(on: Boolean, dir: File = config, put: (Boolean) -> Boolean = ::set) { if (on || !wished(dir)) put(on) }

    /** The installed program this eusafe was started from; null for one run another way (a build run by hand, a test): then no entry is written. */
    fun launcher(me: String = ProcessHandle.current().info().command().orElse(""), there: (String) -> Boolean = { File(it).canExecute() }): String? =
        me.takeIf { it.startsWith("/") && File(it).name == "eusafe" && there(it) }

    /** What the entry runs; null for a path the entry's own rules would need escaping for (none that eusafe is installed at): then nothing is written. */
    fun exec(launcher: String): String? =
        if (launcher.all { it.isLetterOrDigit() || it in "/._-+" }) "$launcher $ARG" else null

    private const val ENTRY = "eusafe.desktop"
    /** (an entry written by an eusafe from before the note existed is noted when it is next looked at: eu-desk Leaves) */
    fun isOn(): Boolean = com.eumeter.desk.Autostart.isOn("eusafe").also { if (it) com.eumeter.desk.Leaves.note("eusafe", com.eumeter.desk.Leaves.AUTOSTART, ENTRY) }

    /** On or off. False: it could not be put on (this eusafe is not an installed one). */
    fun set(on: Boolean): Boolean {
        val e = launcher()?.let(::exec)
        if (on && e == null) return false
        return runCatching { com.eumeter.desk.Autostart.set("eusafe", e, on) }.isSuccess.also { ok ->
            // noted while it is there, so that euinstaller takes it out once eusafe is off this computer
            if (ok && on) com.eumeter.desk.Leaves.note("eusafe", com.eumeter.desk.Leaves.AUTOSTART, ENTRY)
            if (ok && !on) com.eumeter.desk.Leaves.forget("eusafe", com.eumeter.desk.Leaves.AUTOSTART, ENTRY)
        }
    }
}

/**
 * The programs connected to a socket right now, as the kernel says: "/path/to/program (process 1234)"; null where
 * that cannot be told. Asked of `ss -Hxp`, which reads the kernel's own table of sockets; `/proc/<pid>/exe` is the
 * file that process runs. None of it is said by the program itself. (Bridge.peers, for the bridge's socket, is this.)
 */
internal object Peers {
    fun of(socket: String): String? = runCatching {
        val ss = listOf("/usr/bin/ss", "/usr/sbin/ss", "/bin/ss", "/sbin/ss").firstOrNull { File(it).canExecute() } ?: return null
        val p = ProcessBuilder(ss, "-Hxp").redirectErrorStream(true).start()
        val reader = Thread { runCatching { p.waitFor(3, java.util.concurrent.TimeUnit.SECONDS) }; p.destroyForcibly() }.apply { isDaemon = true; start() }
        val lines = p.inputStream.bufferedReader().readLines()
        reader.interrupt()
        named(lines, socket) { pid -> runCatching { Files.readSymbolicLink(Path.of("/proc/$pid/exe")).toString() }.getOrNull() }
    }.getOrNull()

    /**
     * Who is connected to [socket], out of the lines `ss -Hxp` gave. ONE RULE FOR EVERY DOOR (the browser's, ssh's,
     * the terminal's; 2026-12-24): a connection whose other end names no process (a program this account cannot see)
     * means nobody is named, and the question says that eusafe could not find out who asks. Naming only the others
     * would let the unseen one pass as one of them.
     */
    internal fun named(lines: List<String>, socket: String, exeOf: (String) -> String?): String? {
        val rows = lines.map { it.trim().split(Regex("\\s+")) }.filter { it.size >= 8 }
        // (columns: kind, state, two queues, local name, local number, peer name, peer number, who holds it)
        val others = rows.filter { it[4] == socket && it[1] == "ESTAB" }.map { it[7] }.toSet()
        val held = rows.filter { it[5] in others }.map { r -> Regex("pid=(\\d+)").findAll(r.drop(8).joinToString(" ")).map { it.groupValues[1] }.toList() }
        if (held.size < others.size || held.any { it.isEmpty() }) return null
        // EVERY HOLDER IS NAMED OR COUNTED (2026-12-24): the list was cut at four without a word, so four well-known
        // programs holding the socket hid a fifth. One line each for the first [MAX_NAMED], then how many more there
        // are; a list with more than one line is never one program ([one]), so nothing is ticked or trusted for it.
        val pids = held.flatten().distinct()
        if (pids.isEmpty()) return null
        val more = pids.size - MAX_NAMED
        return (pids.take(MAX_NAMED).map { line(exeOf(it), it) } +
            listOfNotNull(if (more > 0) "and $more more ${if (more == 1) "program" else "programs"}, not named here" else null)).joinToString("\n")
    }

    const val MAX_NAMED = 4

    /**
     * One program as it is shown: its file and its process number. THE FILE'S NAME IS CLEANED (2026-12-24): it is
     * whatever its owner called it, line breaks and signs that turn text round included, and it was shown as it came.
     * A name that had to be changed to be shown says so, and is never taken for a file a person could check ([one]).
     */
    internal fun line(exe: String?, pid: String): String {
        if (exe == null) return "a program whose file could not be read (process $pid)"
        val clean = com.eumeter.keys.core.Shown.name(exe, 200)
        return if (clean == exe) "$exe (process $pid)" else "$clean (process $pid; its file's name holds signs that are not shown)"
    }

    /** A program that lives in a sandbox or container of its own ([Who.apart]): the name it has there, as that. Never one that can be ticked ([one]). */
    internal fun elsewhere(exe: String?, pid: String): String =
        "a program in a sandbox or container of its own" + (exe?.let { ", called " + com.eumeter.keys.core.Shown.name(it, 200) + " in there" } ?: "") + " (process $pid)"

    /** The file and process number of [program], where it names exactly one program whose file was read and is shown as it is; else null. */
    internal fun one(program: String?): Pair<String, String>? {
        if (program == null || '\n' in program) return null
        val m = Regex("^(/.*) \\(process (\\d+)\\)$").find(program) ?: return null
        return m.groupValues[1] to m.groupValues[2]
    }

    /**
     * The terminal session process [pid] runs in: the number of the session's first process and when that process
     * started, both the kernel's (`/proc/<pid>/stat`); null where the process has no terminal, or its session's
     * first process is gone or cannot be read. A process cannot be put into a session from outside it.
     */
    internal fun session(pid: String, statOf: (String) -> String? = { p -> runCatching { Files.readString(Path.of("/proc/$p/stat")) }.getOrNull() }): String? {
        // (the name in the second place may hold spaces and brackets: counted from the LAST closing one)
        fun fields(p: String): List<String>? = statOf(p)?.substringAfterLast(')')?.trim()?.split(' ')?.takeIf { it.size > 19 }
        val mine = fields(pid) ?: return null
        val sid = mine[3].takeIf { it.toLongOrNull()?.let { n -> n > 1 } == true } ?: return null
        if (mine[4] == "0") return null                       // no terminal: not something a person sits at
        val first = fields(sid) ?: return null
        if (first[3] != sid) return null                       // (the number was given to another process since)
        return sid + "@" + first[19]
    }
}

/** Settings: the agent's switch, how ssh is pointed at it, the keys it offers, and a new key. */
@Composable
fun SshSection(model: LockModel, bridge: Bridge, agent: SshAgent) {
    var name by remember { mutableStateOf("") }
    Section("SSH keys")
    SwitchRow("Let ssh and git use the SSH keys kept in eusafe", bridge.settings.sshAgent,
        detail = "eusafe signs for them; a key itself never leaves it. eusafe asks before a program first uses a key, and again after every lock.") { on ->
        // (a door that cannot ask who connects is not switched on, and the switch stays off: [Peer])
        if (on) Peer.cannot()?.let { model.fail(it); return@SwitchRow }
        if (!bridge.update { it.copy(sshAgent = on) }) return@SwitchRow      // (not made, and said: Bridge.NOT_KEPT)
        if (on) runCatching { agent.start() }.onFailure { model.fail("The SSH agent couldn't start: ${it.message ?: it.javaClass.simpleName}.") } else agent.stop()
        // with the switch, eusafe is there from the login on (§14.26); without it, it is not started for nothing
        AtLogin.agent(on)
    }
    if (!bridge.settings.sshAgent) return
    Hint(if (AtLogin.isOn()) "eusafe starts with the computer, in the tray and locked, so ssh and git find it without you opening it first. Its panel comes up to be unlocked when a key is first asked for. The switch is in Settings \u203a This computer."
        else "eusafe does not start with the computer, so ssh and git find it only once you have opened it. The switch is in Settings \u203a This computer.")
    Hint("Point ssh at eusafe once: put these two lines in ~/.ssh/config. (For one terminal only: eval \"\$(${FindShortcut.command().removeSuffix(" --find")} --ssh-env)\".)")
    SelectionContainer { Text("Host *\n    IdentityAgent ${agent.socketPath}", fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodyMedium) }
    val keys = remember(model.vault) { agent.keys(model.vault) }
    if (keys.isEmpty()) Hint("No SSH key is kept yet. A key is the text of a private key in a Server entry's \u201cPrivate key\u201d field: paste one there, or make a new one here.")
    keys.forEach { k ->
        androidx.compose.foundation.layout.Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            androidx.compose.foundation.layout.Column(androidx.compose.ui.Modifier.weight(1f)) {
                Text(k.title.ifBlank { "(no name)" } + " · " + k.key.kindWords, style = MaterialTheme.typography.bodyMedium)
                SelectionContainer { Text(k.key.fingerprint, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
            IconAction(Icons.Outlined.ContentCopy, "Copy the public key of ${k.title}",
                onClick = { model.copy(k.key.publicLine(k.title.ifBlank { k.key.comment }), sensitive = false, what = "Public key copied: paste it where the server or git host asks for your SSH key") })
        }
    }
    com.eumeter.look.EuOutlinedTextField(name, { name = it.take(80) }, label = { Label("A name for a new key (this computer, a server)") }, singleLine = true, modifier = androidx.compose.ui.Modifier.fillMaxWidth())
    FilledTonalButton(onClick = { val n = name.trim(); name = ""; model.save(null, SshAgent.newKeyDraft(n)) { model.notice = "A new SSH key is kept as \u201c$n\u201d. Copy its public key from the row above." } },
        enabled = name.isNotBlank() && !model.busy && !model.readOnly) { Label("Make a new key") }
}
