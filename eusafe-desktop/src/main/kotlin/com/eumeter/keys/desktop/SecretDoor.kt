package com.eumeter.keys.desktop

import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.text.font.FontFamily
import com.eumeter.keys.core.EntryVersion
import com.eumeter.keys.core.VaultState
import com.eumeter.keys.ui.Hint
import com.eumeter.keys.ui.LockModel
import com.eumeter.keys.ui.Section
import com.eumeter.keys.ui.SwitchRow
import org.json.JSONObject
import java.net.StandardProtocolFamily
import java.net.UnixDomainSocketAddress
import java.nio.ByteBuffer
import java.nio.channels.ServerSocketChannel
import java.nio.channels.SocketChannel
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.PosixFilePermissions

/**
 * A SECRET FOR A COMMAND IN THE TERMINAL (docs/EUSAFE.md §14.27; Jim, 2026-12-21): `eusafe --get "name"` prints
 * one value of one entry, for a script that would otherwise keep it in a file.
 *
 * WHAT IT WILL AND WON'T DO
 *  - nothing unless the person switched it on; the socket is not there while it is off;
 *  - EVERY call is asked about in eusafe's own window: which entry, which value, and what ran the command as the
 *    kernel names it (the program at the other end and those that started it). There is no "don't ask again",
 *    for a minute, until a lock, or ever: a command that has the value keeps it, so each giving is a decision;
 *  - no answer within [ASK_MS] is a no;
 *  - one entry, named exactly (its whole name, any case, or its id), among the vault's own entries (never one of a
 *    shared collection, never an archived one). Two entries with the name: none is given;
 *  - A COMMAND LEARNS NOTHING FROM A REFUSAL: "no such entry", "two of that name", "no such value", "the person
 *    said no" and "nobody answered" are one and the same answer to it, and each of them waits for the person
 *    (a name that matches nothing is shown in the window too, and its answer is held until that is closed or
 *    timed out), so neither the words nor the time say whether an entry exists;
 *  - locked: the window comes up to be unlocked and the command waits ([UNLOCK_MS]); no unlock, the same refusal;
 *  - only this account may connect (the folder is 0700, the socket 0600, and the kernel is asked who is there);
 *  - never the private half of an SSH key (the agent's promise, §14.21, is that it does not leave eusafe): a field
 *    holding one is "no such value";
 *  - a command that asks again and again cannot hold the window: each question has "and switch this off", which
 *    ends the command's way in on the spot;
 *  - one line in (at most [MAX_REQUEST] bytes, within [IDLE_MS]), one line out, then closed. One question at a
 *    time; more than [MAX_CONNECTIONS] waiting: closed.
 */
class SecretDoor(
    private val model: LockModel,
    val socketPath: Path = defaultSocket(),
    private val raise: () -> Unit = {},
    private val raiseToUnlock: () -> Unit = {},
    /** What ran the command, for the question: the process that made the connection and those that started it ([Who], [Askers.chain]); null: not known. */
    private val askerOf: (Who?) -> String? = { w -> w?.let { Askers.chain(it.pid) } },
    /** The person pressed "and switch this off" on a question: the setting goes off and the socket goes away. */
    private val switchOff: () -> Unit = {},
    /** The one rest for every door's questions ([AskRest]); the running program gives all three doors the same one. */
    private val rest: AskRest = AskRest(),
    /** Whether what is kept on this computer about other programs is eusafe's own ([Bridge.trusted]); false: nothing is given. */
    private val trusted: () -> Boolean = { true },
) {
    @Volatile private var server: ServerSocketChannel? = null
    private val serving = java.util.concurrent.atomic.AtomicInteger()
    private val watch = java.util.concurrent.Executors.newSingleThreadScheduledExecutor { r -> Thread(r, "eusafe-cli-watch").apply { isDaemon = true } }
    private val asking = Any()
    /** The askers from elsewhere already said ([Who.APART]): once each. */
    private val apartSaid = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    @Volatile internal var unlockMs = UNLOCK_MS
    @Volatile internal var askMs = ASK_MS
    @Volatile internal var idleMs = IDLE_MS

    val running: Boolean get() = server != null

    @Synchronized fun start() {
        if (server != null) return
        // the door lets in only who the kernel says is this account: a Java packed without the means to ask would let
        // in nobody and say nothing (an installed eusafe did exactly that until 2026-12-24), so it says so here ([Peer])
        // (and the folder is looked at before anything listens in it: one start for every door, [Peer.listen])
        val s = Peer.listen(socketPath, "the terminal command")
        server = s
        Thread({
            while (true) {
                val c = runCatching { s.accept() }.getOrNull() ?: break
                if (!Peer.own(c)) { runCatching { c.close() }; continue }
                if (serving.incrementAndGet() > MAX_CONNECTIONS) { serving.decrementAndGet(); runCatching { c.close() }; continue }
                runCatching { Thread({ try { serve(c) } finally { serving.decrementAndGet() } }, "eusafe-cli-client").apply { isDaemon = true }.start() }
                    .onFailure { serving.decrementAndGet(); runCatching { c.close() } }
            }
        }, "eusafe-cli").apply { isDaemon = true }.start()
    }

    @Synchronized fun stop() {
        server?.close(); server = null
        runCatching { Files.deleteIfExists(socketPath) }
    }

    private fun serve(c: SocketChannel) = try {
        c.use {
            val late = watch.schedule({ runCatching { c.close() } }, idleMs, java.util.concurrent.TimeUnit.MILLISECONDS)
            val line = try { readLine(c) } finally { late.cancel(false) } ?: return@use
            val req = runCatching { JSONObject(line) }.getOrNull()
            // (who is asking is read while the command still waits at the other end)
            // (WHICH PROCESS made this connection, asked of the kernel: the question names it and what started it, and the
            // yes counts only if it is still that process running that file, [Who.still]. It was read off `ss`, which names
            // every program connected at that moment, and looked at once.)
            val who = Who.of(c)
            // (one that lives in a sandbox or container of its own can carry any name there: refused and said, [Who.apart])
            if (who?.apart == true && apartSaid.add(who.exe.orEmpty())) model.fail("A command asked eusafe for a secret: ${who.line}. ${Who.APART}")
            val value = if (req == null || who?.apart == true) null else try { give(req.optString("get"), req.optString("field"), askerOf(who)) { who?.still() == true } } catch (e: Throwable) { null }
            val answer = (if (value != null) JSONObject().put("ok", true).put("value", value) else JSONObject().put("ok", false)).toString() + "\n"
            val out = ByteBuffer.wrap(answer.toByteArray(Charsets.UTF_8))
            val slow = watch.schedule({ runCatching { c.close() } }, idleMs, java.util.concurrent.TimeUnit.MILLISECONDS)
            try { while (out.hasRemaining()) c.write(out) } finally { slow.cancel(false) }
        }
    } catch (_: Throwable) {}

    private fun readLine(c: SocketChannel): String? {
        val all = java.io.ByteArrayOutputStream()
        val buf = ByteBuffer.allocate(512)
        while (true) {
            buf.clear()
            val n = c.read(buf); if (n < 0) return null
            all.write(buf.array(), 0, n)
            if (all.size() > MAX_REQUEST) return null
            val bytes = all.toByteArray()
            val end = bytes.indexOf('\n'.code.toByte())
            if (end >= 0) return String(bytes, 0, end, Charsets.UTF_8)
        }
    }

    /** Waits for the vault to be opened, bringing the window up once; null: it was not. A device with no vault is not asked. */
    private fun opened(): VaultState? {
        model.openState()?.let { rest.unlocked(); return it }
        if (model.screen !is LockModel.Screen.Locked) return null
        // (the unlock box is not brought up without end by a command in a loop: the one rest of every door, [AskRest])
        if (!rest.unlockAsked(WHO)) { rest.say(model); return null }
        // (why the unlock is asked, said in the box; taken back when this asker stops waiting)
        val why = "A command in the terminal asks eusafe for a secret"; model.attention = why
        raiseToUnlock()
        val until = System.currentTimeMillis() + unlockMs
        while (System.currentTimeMillis() < until) {
            Thread.sleep(200)
            model.openState()?.let { rest.unlocked(); return it }
            if (model.screen !is LockModel.Screen.Locked) break
        }
        if (model.attention === why) model.attention = null
        return null
    }

    /** The value, after the person said yes to this one call; null for every other outcome, all alike to the command. */
    internal fun give(name: String, field: String, asker: String?, still: () -> Boolean = { true }): String? {
        val state = opened() ?: return null
        if (!trusted()) return null
        // (a command refused three times is not asked about again for a while, and takes no keyboard: [AskRest])
        if (rest.resting(WHO)) { rest.say(model); return null }
        val found = find(state, name)
        val what = fieldWords(field)
        val value = found?.let { valueOf(it.current, field) }?.takeIf { it.isNotEmpty() }
        val answer = kotlinx.coroutines.CompletableDeferred<Boolean>()
        val ask = LockModel.SecretAsk(
            entry = if (value != null) com.eumeter.keys.core.Shown.name(found?.current?.title, 60).ifBlank { "(no name)" } else null,
            asked = shown(name), what = what, asker = asker, answer = answer)
        synchronized(asking) {
            // one question at a time (an SSH question counts): a second asker waits its turn, or its time
            val until = System.currentTimeMillis() + askMs
            while ((model.secretAsk != null || model.sshAsk != null) && System.currentTimeMillis() < until) Thread.sleep(100)
            if (model.secretAsk != null || model.sshAsk != null) return null
            model.secretAsk = ask
        }
        raise()
        val yes = try { kotlinx.coroutines.runBlocking { kotlinx.coroutines.withTimeoutOrNull(askMs) { answer.await() } } == true } finally { if (model.secretAsk === ask) model.secretAsk = null }
        if (ask.switchOff) { runCatching { switchOff() }; return null }
        // (a yes is no refusal, whatever there was to give)
        if (yes) rest.yes(WHO) else if (rest.no(WHO)) rest.say(model)
        if (!yes || value == null || found == null) return null
        // (the yes was for what the question named: a command that became another program while it stood is given nothing)
        if (!still()) { model.fail("Nothing was given: the command that asked for ${ask.entry ?: "a secret"} was no longer the same program when you answered."); return null }
        // (asked while it was open; locked since: nothing is given)
        if (model.openState() == null) return null
        model.used(found.uid)
        return value
    }

    companion object {
        const val MAX_REQUEST = 4096
        const val MAX_CONNECTIONS = 4
        const val UNLOCK_MS = 45_000L
        const val ASK_MS = 60_000L
        const val IDLE_MS = 5_000L
        /** How long the command itself waits for its one line: the unlock, a question ahead of it, its own, and a little. */
        const val CLIENT_MS = UNLOCK_MS + 2 * ASK_MS + 10_000L

        fun defaultSocket(): Path = Bridge.defaultSocket().resolveSibling("cli.sock")

        /** The terminal command's askers, to the one rest ([AskRest]). */
        const val WHO = "terminal"

        /**
         * What was asked for, safe to show ([com.eumeter.keys.core.Shown.name], 2026-12-24): no line breaks, no signs
         * that turn text round or cannot be seen, not endless. It took out control characters only, so a name could
         * still write the question's words backwards.
         */
        internal fun shown(s: String): String = com.eumeter.keys.core.Shown.name(s, 80)

        /** The one entry of the vault's own that [name] names: by its id, or by its whole name in any case. Null: none, or more than one. */
        internal fun find(state: VaultState, name: String): com.eumeter.keys.core.EntryHistory? {
            val n = name.trim(); if (n.isEmpty()) return null
            val mine = state.own.filter { !it.deleted && !it.current.archived && !com.eumeter.keys.core.Sharing.inner(it.current.kind) }
            mine.firstOrNull { it.uid == n || "item:" + it.uid == n }?.let { return it }
            return mine.filter { it.current.title.trim().equals(n, ignoreCase = true) }.singleOrNull()
        }

        /** "" or "password": the password (for a kind without one, its first hidden value); "user"; "code": the one-time code of now; else the field of that name. */
        internal fun valueOf(v: EntryVersion, field: String, epochSeconds: Long = System.currentTimeMillis() / 1000): String? = when (val f = field.trim().lowercase()) {
            "", "password" -> QuickFinder.secretOf(v)
            "user", "username" -> v.user
            "code", "otp", "totp" -> QuickFinder.codeOf(v, epochSeconds)
            else -> v.fields.filter { it.name.trim().lowercase() == f }.singleOrNull()?.value
        }?.takeIf { !privateKey(it) }

        /** The text of a private key (OpenSSH's or PEM): never printed. */
        internal fun privateKey(value: String): Boolean = value.trimStart().startsWith("-----BEGIN") && "PRIVATE KEY" in value.take(80)

        internal fun fieldWords(field: String): String = when (val f = field.trim().lowercase()) {
            "", "password" -> "the password"
            "user", "username" -> "the user name"
            "code", "otp", "totp" -> "the one-time code"
            else -> "the field \u201c${shown(f)}\u201d"
        }

        /**
         * The command line's part: `eusafe --get NAME [--field user|code|<a field's name>]`. Null: [args] were not
         * for it. 0: the value is on [out], with a line end. 1: not given (one message, whatever the reason).
         * 2: eusafe is not running or this is switched off. Starts no window and opens no vault itself.
         *
         * THE NAME CAN COME ON STANDARD INPUT: `eusafe --get -` reads its first line (2026-12-25). What a command is
         * started with can be read by every account on the computer for as long as it runs (`/proc/<pid>/cmdline`),
         * and this command waits for the person's answer: named on the command line, which entries exist and when
         * they are used was on show to all of them. (Never the secret, which only ever went to the command's output.)
         */
        fun commandLine(args: Array<String>, out: java.io.PrintStream = System.out, err: java.io.PrintStream = System.err, socket: Path = defaultSocket(), waitMs: Long = CLIENT_MS,
                        input: java.io.InputStream = System.`in`): Int? {
            val at = args.indexOf("--get"); if (at < 0) return null
            val said = args.getOrNull(at + 1)
            val name = if (said == "-") runCatching { input.bufferedReader(Charsets.UTF_8).readLine() }.getOrNull()?.take(MAX_REQUEST / 4)?.trim() else said?.takeIf { !it.startsWith("--") }
            val field = args.indexOf("--field").let { if (it < 0) "" else args.getOrNull(it + 1).orEmpty() }
            if (name.isNullOrBlank()) { err.println("Say which entry: eusafe --get \"its name\" [--field user|code|a field's name]. With - for the name it is read from standard input, where other accounts on this computer cannot see it."); return 2 }
            if (!Files.exists(socket)) { err.println("eusafe is not running, or its terminal command is switched off (eusafe, Settings, SSH keys and the terminal)."); return 2 }
            val line = runCatching {
                SocketChannel.open(UnixDomainSocketAddress.of(socket)).use { c ->
                    val closer = Thread { runCatching { Thread.sleep(waitMs); c.close() } }.apply { isDaemon = true; start() }
                    try {
                        c.write(ByteBuffer.wrap((JSONObject().put("get", name).put("field", field).toString() + "\n").toByteArray(Charsets.UTF_8)))
                        val all = java.io.ByteArrayOutputStream(); val buf = ByteBuffer.allocate(4096)
                        while (true) { buf.clear(); val n = c.read(buf); if (n < 0) break; all.write(buf.array(), 0, n); if (all.size() > 4 * 1024 * 1024) break }
                        String(all.toByteArray(), Charsets.UTF_8)
                    } finally { closer.interrupt() }
                }
            }.getOrNull()
            val o = line?.let { runCatching { JSONObject(it) }.getOrNull() }
            if (o == null) { err.println("eusafe did not answer."); return 2 }
            if (!o.optBoolean("ok")) { err.println("eusafe did not give it: look at eusafe's window."); return 1 }
            out.println(o.optString("value")); out.flush()
            return 0
        }
    }
}

/**
 * What ran a command that is connected to a socket, as the kernel says: the program at the other end and those
 * that started it, nearest first, a line each ("/usr/bin/bash (process 12)", then "started by
 * /usr/libexec/gnome-terminal-server (process 9)"). Null where that cannot be told, or where more than one program is connected. A program's file is
 * `/proc/<pid>/exe` and its starter the fourth figure of `/proc/<pid>/stat`: neither is said by the program itself.
 * (A program can be started BY a trusted-looking one, a shell or a terminal, on someone else's orders: the names
 * say what ran, not who wanted it.)
 */
internal object Askers {
    fun of(socket: String): String? {
        val peers = Peers.of(socket) ?: return null
        if ('\n' in peers) return null
        val pid = Regex("\\(process (\\d+)[;)]").findAll(peers).lastOrNull()?.groupValues?.get(1)?.toLongOrNull() ?: return null
        return chain(pid)
    }

    // ([lineOf]: how one of them is shown. A program that started the asker can live elsewhere and be called anything there: said as that, [Who.line].)
    internal fun chain(pid: Long, exeOf: ((Long) -> String?)? = null, parentOf: (Long) -> Long? = ::parent,
                       lineOf: (Long) -> String = { p -> if (exeOf != null) Peers.line(exeOf(p), p.toString()) else Who.look(p).line }): String? {
        val out = ArrayList<String>()
        var p = pid
        while (p > 1 && out.size < 5) {
            out += lineOf(p)      // (each file's name cleaned for showing)
            p = parentOf(p) ?: break
        }
        // each program on a line of its own, nearest first
        return out.takeIf { it.isNotEmpty() }?.joinToString("\nstarted by ")
    }

    /** (the name in the second place may hold spaces and brackets: counted from the LAST closing one) */
    private fun parent(pid: Long): Long? = runCatching {
        Files.readString(Path.of("/proc/$pid/stat")).substringAfterLast(')').trim().split(' ').getOrNull(1)?.toLongOrNull()
    }.getOrNull()
}

/** Settings: the switch, and how the command is written. */
@Composable
fun TerminalSection(model: LockModel, bridge: Bridge, door: SecretDoor) {
    Section("A secret for a command")
    SwitchRow("Let a command in the terminal ask eusafe for a secret", bridge.settings.terminal,
        detail = "For a script that would otherwise keep a password in a file. This window asks every single time, naming the entry and what ran the command. There is no way to make it stop asking.") { on ->
        // (a door that cannot ask who connects is not switched on, and the switch stays off: [Peer])
        if (on) Peer.cannot()?.let { model.fail(it); return@SwitchRow }
        if (!bridge.update { it.copy(terminal = on) }) return@SwitchRow      // (not made, and said: Bridge.NOT_KEPT)
        if (on) runCatching { door.start() }.onFailure { model.fail("The terminal command couldn't be switched on: ${it.message ?: it.javaClass.simpleName}.") } else door.stop()
    }
    if (!bridge.settings.terminal) return
    val me = FindShortcut.command().removeSuffix(" --find")
    Hint("The entry's whole name, in quotes. The password is printed; add --field user, --field code (the one-time code) or --field \"a field's name\" for another value. eusafe must be running.")
    SelectionContainer { Text("$me --get \"entry name\"\n$me --get \"entry name\" --field code\n$me --get - <<< \"entry name\"", fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodyMedium) }
    Hint("The last form gives the name on standard input. While the command waits for your answer, what it was started with can be read by every account on this computer; given this way, the entry's name is not among it.")
    Hint("Whatever runs the command has the value afterwards, and eusafe cannot take it back. Say yes only to a command you ran just now.")
}
