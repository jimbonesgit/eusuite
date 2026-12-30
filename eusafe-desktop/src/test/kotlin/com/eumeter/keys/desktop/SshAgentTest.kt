package com.eumeter.keys.desktop

import com.eumeter.keys.core.EntryDraft
import com.eumeter.keys.core.SshKeys
import com.eumeter.keys.core.SshWire
import com.eumeter.keys.ui.LockModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.net.StandardProtocolFamily
import java.net.UnixDomainSocketAddress
import java.nio.ByteBuffer
import java.nio.channels.SocketChannel

/**
 * EUSAFE AS THE SSH AGENT (docs/EUSAFE.md §14.21), spoken to over its real socket as ssh speaks to it: a vault of
 * its own in a temp folder, a key made here. Nothing leaves this computer: no server is signed in to.
 */
class SshAgentTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun waitFor(what: String, cond: () -> Boolean) {
        val until = System.currentTimeMillis() + 20_000
        while (!cond()) { check(System.currentTimeMillis() < until) { stuck("timed out: $what") }; Thread.sleep(20) }
    }

    private lateinit var model: LockModel
    private lateinit var agent: SshAgent
    @Volatile private var program: String? = "/usr/bin/ssh (process 4242)"
    /** The terminal session the asking process runs in, as the agent is told it (Peers.session reads the real one). */
    @Volatile private var session: String? = "900@12345"
    private var restNow = 1_000_000L
    private val rests = AskRest { restNow }
    @Volatile private var believed = true
    private var raised = 0
    private var raisedToUnlock = 0

    @After fun end() { if (::agent.isInitialized) agent.stop(); if (::model.isInitialized) model.closeNow() }

    private fun setUp() {
        val platform = DesktopPlatform(tmp.newFolder("config"), tmp.newFolder("data"))
        model = LockModel(platform, CoroutineScope(SupervisorJob() + Dispatchers.Default)).also { it.start() }
        waitFor("welcome") { model.screen == LockModel.Screen.Welcome }
        model.begin(null)
        val p = (model.screen as LockModel.Screen.Start).phrase
        model.establish(p, tmp.newFolder("Sync").path, "Sync")
        waitFor("quick") { model.screen is LockModel.Screen.Quick }
        model.enrolQuick(p, "computer pass".toCharArray())
        waitFor("open") { model.screen == LockModel.Screen.Open }
        model.save(null, EntryDraft(title = "Bank", user = "me", password = "bank-pw")) {}
        model.save(null, SshAgent.newKeyDraft("laptop")) {}
        waitFor("saved") { model.vault.live.size == 2 }
        agent = SshAgent(model, File(tmp.newFolder("run"), "eusafe/ssh.sock").toPath(), raise = { raised++ }, raiseToUnlock = { raisedToUnlock++ }, peerOf = { program },
            sessionOf = { session }, rest = rests, trusted = { believed })
        agent.unlockMs = 400; agent.askMs = 3_000
        agent.start()
    }

    /** One request over the socket; null when the agent closed the connection without an answer. */
    private fun ask(msg: ByteArray, lengthSaid: Long = msg.size.toLong()): ByteArray? =
        SocketChannel.open(StandardProtocolFamily.UNIX).use { c ->
            c.connect(UnixDomainSocketAddress.of(agent.socketPath))
            c.write(ByteBuffer.wrap(SshWire.Writer().u32(lengthSaid).raw(msg).done()))
            // (closed on us, cleanly or not: no answer)
            fun read(n: Int): ByteArray? { val b = ByteBuffer.allocate(n); while (b.hasRemaining()) if (runCatching { c.read(b) }.getOrDefault(-1) < 0) return null; return b.array() }
            val len = SshWire.Reader(read(4) ?: return null).u32()
            read(len.toInt())
        }

    private fun identities(): List<Pair<ByteArray, String>> {
        val r = SshWire.Reader(ask(byteArrayOf(11))!!)
        assertEquals(12, r.byte())
        return List(r.u32().toInt()) { r.bytes() to r.string() }
    }

    private fun signRequest(blob: ByteArray, data: ByteArray) = SshWire.Writer().byte(13).bytes(blob).bytes(data).u32(0).done()

    /** What ssh signs to sign in: session id, 50, the user, "ssh-connection", "publickey", true, the key's kind and blob. */
    private fun signIn(user: String, blob: ByteArray) = SshWire.Writer().bytes(ByteArray(32) { 7 }).byte(50).string(user).string("ssh-connection").string("publickey").byte(1).string("ssh-ed25519").bytes(blob).done()

    /** The person, answering the next question: [yes], and whether "until eusafe locks" is ticked. Returns what the question said. */
    private fun person(yes: Boolean, untilLock: Boolean = false): () -> LockModel.SshAsk? {
        var seen: LockModel.SshAsk? = null
        val t = Thread {
            runCatching {
                waitFor("the question") { model.sshAsk != null }
                val a = model.sshAsk!!; seen = a
                a.untilLock = untilLock; model.sshAsk = null; a.answer.complete(yes)
            }
        }.apply { isDaemon = true; start() }
        return { t.join(25_000); seen }
    }

    private fun verify(blob: ByteArray, data: ByteArray, answer: ByteArray) {
        val r = SshWire.Reader(answer)
        assertEquals(14, r.byte())
        val sig = SshWire.Reader(r.bytes())
        assertEquals("ssh-ed25519", sig.string())
        val pub = SshWire.Reader(blob).let { it.string(); it.bytes() }
        // (the JDK's own Ed25519: the raw public key behind its fixed twelve-byte heading)
        val head = byteArrayOf(0x30, 0x2a, 0x30, 0x05, 0x06, 0x03, 0x2b, 0x65, 0x70, 0x03, 0x21, 0x00)
        val v = java.security.Signature.getInstance("Ed25519")
        v.initVerify(java.security.KeyFactory.getInstance("Ed25519").generatePublic(java.security.spec.X509EncodedKeySpec(head + pub)))
        v.update(data)
        assertTrue("the signature is the key's", v.verify(sig.bytes()))
    }

    @Test fun listsTheKeysAndSignsOnlyAfterAYes() {
        setUp()
        val (blob, name) = identities().single()
        assertEquals("laptop", name)
        val kept = (SshKeys.of(model.vault.live.first { it.current.title == "laptop" }.current) as SshKeys.Read.Ok).key
        assertArrayEquals(kept.blob, blob)

        // no: nothing is signed, and the question said who, which key and what
        val data = signIn("git", blob)
        var said = person(yes = false)
        assertArrayEquals(byteArrayOf(5), ask(signRequest(blob, data)))
        said()!!.let {
            assertEquals("laptop", it.key); assertEquals("/usr/bin/ssh (process 4242)", it.program); assertEquals(kept.fingerprint, it.fingerprint)
            assertEquals("a sign-in as \u201cgit\u201d", it.what); assertTrue(it.mayRemember)
        }
        assertTrue("the window came up for the question", raised > 0)

        // yes, this once: signed, and asked again the next time
        said = person(yes = true)
        verify(blob, data, ask(signRequest(blob, data))!!); said()
        said = person(yes = true, untilLock = true)
        verify(blob, data, ask(signRequest(blob, data))!!); assertTrue(said() != null)

        // until eusafe locks: the same program and key are not asked about again (the process number is a new one each time)
        program = "/usr/bin/ssh (process 4300)"
        val before = raised
        verify(blob, data, ask(signRequest(blob, data))!!)
        assertEquals(before, raised); assertNull(model.sshAsk)
        // another program is
        program = "/tmp/other (process 4301)"
        said = person(yes = false)
        assertArrayEquals(byteArrayOf(5), ask(signRequest(blob, data))); assertEquals("/tmp/other (process 4301)", said()!!.program)
        // ssh's own server (a key forwarded from another computer: whoever is at the far end is not this person's
        // program): asked every time, the tick is not offered (2026-12-25, the fifth read's finding 11)
        for (server in listOf("/usr/sbin/sshd (process 4302)", "/usr/lib/openssh/sshd-session (process 4303)")) {
            program = server
            said = person(yes = true, untilLock = true)
            verify(blob, data, ask(signRequest(blob, data))!!); assertFalse(server, said()!!.mayRemember)
            said = person(yes = true)
            verify(blob, data, ask(signRequest(blob, data))!!); assertTrue("$server: asked again", said() != null)
        }
        // a yes is for the program the question named: one that is no longer that program gets no signature, and no tick is kept for it
        program = "/usr/bin/scp (process 4310)"
        said = person(yes = true, untilLock = true); model.notice = null
        assertArrayEquals(byteArrayOf(5), agent.handle(signRequest(blob, data), { program }) { false }); said()
        assertTrue(model.notice, model.notice!!.contains("no longer the same program"))
        said = person(yes = true)
        verify(blob, data, ask(signRequest(blob, data))!!); assertTrue("not remembered: asked again", said() != null)
        // a program the computer could not name, or several at once: asked every time, with nothing to remember
        program = null
        said = person(yes = true, untilLock = true)
        verify(blob, data, ask(signRequest(blob, data))!!); assertFalse(said()!!.mayRemember)
        said = person(yes = false)
        assertArrayEquals(byteArrayOf(5), ask(signRequest(blob, data))); said()
        program = "/usr/bin/ssh (process 1)\n/tmp/other (process 2)"
        said = person(yes = true, untilLock = true)
        verify(blob, data, ask(signRequest(blob, data))!!); assertFalse(said()!!.mayRemember)
        said = person(yes = false)
        assertArrayEquals(byteArrayOf(5), ask(signRequest(blob, data))); assertFalse(said()!!.mayRemember)

        // THE TICK IS FOR THAT TERMINAL (2026-12-24): the same file and key asked from another session is asked about
        // (the file is all the kernel says of a process: /usr/bin/ssh with anything loaded into it is /usr/bin/ssh)
        program = "/usr/bin/ssh (process 4310)"; session = "901@777"
        said = person(yes = true)
        verify(blob, data, ask(signRequest(blob, data))!!); said()!!.let { assertTrue(it.mayRemember); assertEquals("/usr/bin/ssh (process 4310)", it.program) }
        // with no terminal session (started by a service, a desktop program): asked, with nothing to tick
        session = null
        said = person(yes = true, untilLock = true)
        verify(blob, data, ask(signRequest(blob, data))!!); assertFalse(said()!!.mayRemember)
        said = person(yes = true)
        verify(blob, data, ask(signRequest(blob, data))!!); assertTrue(said() != null)
        // a file whose name had to be cleaned to be shown is not one a person could check: nothing to tick
        session = "900@12345"; program = Peers.line("/tmp/ssh\u202Egnp.exe", "66")
        said = person(yes = true, untilLock = true)
        verify(blob, data, ask(signRequest(blob, data))!!); said()!!.let { assertFalse(it.mayRemember); assertFalse(it.program!!.contains('\u202E')) }
        // back in the first terminal the tick still holds
        program = "/usr/bin/ssh (process 4311)"
        val quiet = raised
        verify(blob, data, ask(signRequest(blob, data))!!); assertEquals(quiet, raised)

        // a question nobody answers is a no, and is taken off the screen
        program = "/usr/bin/git (process 9)"
        agent.askMs = 300
        assertArrayEquals(byteArrayOf(5), ask(signRequest(blob, data)))
        assertNull(model.sshAsk)
        agent.askMs = 3_000

        // THREE NOES REST THE AGENT'S QUESTIONS (2026-12-24): the next is refused at once and brings nothing to the front
        said = person(yes = false); assertArrayEquals(byteArrayOf(5), ask(signRequest(blob, data))); said()
        said = person(yes = false); assertArrayEquals(byteArrayOf(5), ask(signRequest(blob, data))); said()
        assertTrue(rests.resting(SshAgent.WHO))
        val still = raised
        model.notice = null
        assertArrayEquals(byteArrayOf(5), ask(signRequest(blob, data)))
        assertEquals("nothing came to the front", still, raised); assertNull(model.sshAsk)
        assertTrue(model.notice, model.notice!!.startsWith("Questions from other programs rest until "))
        // ...what was ticked before is still signed: the rest is of questions
        program = "/usr/bin/ssh (process 4312)"
        verify(blob, data, ask(signRequest(blob, data))!!)
        program = "/usr/bin/git (process 9)"
        restNow += AskRest.REST_MS + 1

        // WHAT THIS COMPUTER KEPT IS NOT EUSAFE'S OWN (Bridge.trusted says no): no keys, no signature, no question
        believed = false
        assertTrue(identities().isEmpty())
        val unasked = raised
        assertArrayEquals(byteArrayOf(5), ask(signRequest(blob, data))); assertEquals(unasked, raised)
        believed = true

        // a key eusafe does not keep; what is signed for a file
        assertArrayEquals(byteArrayOf(5), ask(signRequest(blob.copyOf().also { it[it.size - 1] = (it[it.size - 1] + 1).toByte() }, data)))
        assertEquals("a git commit or tag", SshAgent.whatIsSigned("SSHSIG".toByteArray() + SshWire.Writer().string("git").done()))
        assertEquals("something eusafe cannot read", SshAgent.whatIsSigned(ByteArray(40) { 1 }))

        // LOCKED: the window is asked to come up for the unlock; with no unlock there are no keys and no signature
        program = "/usr/bin/ssh (process 4400)"
        model.lock()
        waitFor("locked") { model.screen == LockModel.Screen.Locked }
        assertTrue(identities().isEmpty()); assertTrue(raisedToUnlock > 0)
        assertArrayEquals(byteArrayOf(5), ask(signRequest(blob, data)))
        // ...and what was allowed until the lock is asked about again after it
        model.unlockTyped("computer pass".toCharArray())
        waitFor("open again") { model.screen == LockModel.Screen.Open && model.openState() != null }
        said = person(yes = true)
        verify(blob, data, ask(signRequest(blob, data))!!)
        assertEquals("/usr/bin/ssh (process 4400)", said()!!.program)
    }

    /**
     * The hostile read of 2026-12-24: a program that only LISTS the keys (a `git fetch` in the background) brought the
     * unlock box, with the keyboard, every time. Once, then; left unanswered, a listing asks nobody again for a while.
     */
    /** 2026-12-24: python3, a shell, node or java is the file behind every script of its kind; a tick for it would cover them all. */
    @Test fun aProgramThatRunsScriptsIsAskedAboutEveryTimeWithNothingToTick() {
        for (exe in listOf("/usr/bin/python3", "/usr/bin/python3.12", "/usr/local/bin/python", "/usr/bin/perl5.38.2", "/usr/bin/ruby3.2", "/usr/bin/node", "/usr/bin/bash", "/bin/sh",
            "/usr/bin/dash", "/usr/bin/zsh", "/usr/lib/jvm/java-21/bin/java", "/usr/bin/env", "/usr/bin/php8.3", "/usr/bin/lua5.4", "/usr/bin/pypy3", "/usr/bin/busybox", "/usr/bin/ssh (deleted)"))
            assertTrue(exe, SshAgent.runsScripts(exe))
        for (exe in listOf("/usr/bin/ssh", "/usr/bin/git", "/usr/lib/git-core/git-remote-https", "/usr/bin/scp", "/usr/bin/rsync", "/opt/eubrowser/eubrowser", "/usr/bin/ssh-add", "/usr/bin/shred", "/usr/bin/javac-wrapper"))
            assertFalse(exe, SshAgent.runsScripts(exe))
        setUp()
        val (blob, _) = identities().single()
        val data = signIn("git", blob)
        program = "/usr/bin/python3.12 (process 500)"
        // the tick is not offered; and a yes that says "until eusafe locks" all the same is this once only
        var said = person(yes = true, untilLock = true)
        verify(blob, data, ask(signRequest(blob, data))!!); assertFalse("nothing to tick for an interpreter", said()!!.mayRemember)
        program = "/usr/bin/python3.12 (process 501)"
        said = person(yes = false)
        assertArrayEquals("another script of the same interpreter is asked about, and a no is a no", byteArrayOf(5), ask(signRequest(blob, data)))
        assertEquals("/usr/bin/python3.12 (process 501)", said()!!.program)
    }

    /**
     * Finding 11 of the fourth read: the listing gave each entry's TITLE to any program of the account, with no
     * question. A key is listed under its own comment (what its .pub file carries), cleaned, or a neutral name.
     */
    @Test fun aListingNamesAKeyByItsOwnCommentNeverByItsEntrysTitle() {
        setUp()
        val h = model.vault.live.first { it.current.title == "laptop" }
        val key = (SshKeys.of(h.current) as SshKeys.Read.Ok).key
        model.save(h.uid, EntryDraft.of(h.current).copy(title = "Prod root at the bank (do not lose)")) {}
        waitFor("renamed") { model.vault.entry(h.uid)!!.current.title.startsWith("Prod root") }
        val name = identities().single().second
        assertFalse("the entry's title is not said to whoever lists: $name", "Prod" in name || "bank" in name)
        assertEquals(SshAgent.listed(SshAgent.Kept(h.uid, "Prod root at the bank (do not lose)", key)), name)
        // the rule itself: the comment cleaned; none, a neutral name with the end of the fingerprint
        assertEquals("me@host", SshAgent.listed("me@host", key.fingerprint))
        assertEquals("eusafe " + key.fingerprint.takeLast(8), SshAgent.listed("", key.fingerprint))
        assertEquals("eusafe " + key.fingerprint.takeLast(8), SshAgent.listed(" \u202E\n", key.fingerprint))
        SshAgent.listed("a\nb\u202Ec" + "x".repeat(200), key.fingerprint).let { assertFalse(it.contains('\n') || it.contains('\u202E')); assertTrue(it.length <= 80) }
        // the question in eusafe's own window still names the entry, to the person
        val (blob, _) = identities().single()
        val said = person(yes = false)
        assertArrayEquals(byteArrayOf(5), ask(signRequest(blob, signIn("git", blob))))
        assertEquals("Prod root at the bank (do not lose)", said()!!.key)
    }

    /** The session a process runs in, read from the kernel's own line for it. */
    @Test fun aTerminalSessionIsReadFromTheKernelsLine() {
        //            pid (comm) state ppid pgrp session tty_nr tpgid flags minflt cminflt majflt cmajflt utime stime cutime cstime priority nice threads itreal starttime
        fun stat(pid: Int, comm: String, session: Int, tty: Int, start: Long) = "$pid ($comm) S 1 $pid $session $tty -1 4194304 1 2 3 4 5 6 7 8 20 0 1 0 $start 1000 100"
        val table = mapOf("500" to stat(500, "ssh", 400, 34816, 999), "400" to stat(400, "bash", 400, 34816, 555),
            "600" to stat(600, "ssh) S 1 1 1 1 (x", 400, 34816, 1000), "700" to stat(700, "ssh", 0, 0, 5), "800" to stat(800, "ssh", 790, 0, 5), "790" to stat(790, "systemd", 790, 0, 4),
            "900" to stat(900, "ssh", 880, 34817, 9), "880" to stat(880, "other", 870, 34817, 8))
        assertEquals("400@555", Peers.session("500") { table[it] })
        assertEquals("a name with brackets and spaces of its own does not move the count", "400@555", Peers.session("600") { table[it] })
        assertNull("no session", Peers.session("700") { table[it] })
        assertNull("no terminal", Peers.session("800") { table[it] })
        assertNull("the session's first process is gone and its number is another's now", Peers.session("900") { table[it] })
        assertNull("gone", Peers.session("12345") { table[it] })
        // this test's own process, of the real /proc: read without a failure, whatever it says
        Peers.session(ProcessHandle.current().pid().toString())
    }

    @Test fun aListingBringsTheUnlockBoxOnceAndASignatureStillAsks() {
        setUp()
        val blob = identities().single().first
        model.lock()
        waitFor("locked") { model.screen == LockModel.Screen.Locked && model.openState() == null }
        raisedToUnlock = 0
        assertTrue(identities().isEmpty()); assertEquals(1, raisedToUnlock)
        assertNull("why it was asked is taken back when the asker stops waiting", model.attention)
        repeat(3) { assertTrue(identities().isEmpty()) }
        assertEquals("the next listings bring nothing up", 1, raisedToUnlock)
        // a signature is asked for by someone who is there: it still brings the box
        assertArrayEquals(byteArrayOf(5), ask(signRequest(blob, ByteArray(8))))
        assertEquals(2, raisedToUnlock)
        // the rest is over: a listing asks again
        agent.listRestMs = 0; Thread.sleep(5)
        assertTrue(identities().isEmpty()); assertEquals(3, raisedToUnlock)
        // unlocked: listed, and the rest is forgotten
        model.unlockTyped("computer pass".toCharArray())
        waitFor("open again") { model.screen == LockModel.Screen.Open && model.openState() != null }
        assertEquals(1, identities().size)
    }

    @Test fun refusesEverythingElse() {
        setUp()
        val blob = identities().single().first
        // adding a key (17), removing all (19), locking the agent (22), an extension (27), SSH1 (1): refused, nothing changed
        for (t in listOf(17, 18, 19, 22, 23, 25, 27, 1, 0, 255)) assertArrayEquals("request $t", byteArrayOf(5), ask(byteArrayOf(t.toByte()) + ByteArray(12)))
        assertEquals(2, model.vault.live.size)
        // a sign request cut short, or whose lengths lie: refused in the protocol's own word, the agent still there
        assertArrayEquals(byteArrayOf(5), ask(byteArrayOf(13, 0, 0)))
        assertArrayEquals(byteArrayOf(5), ask(SshWire.Writer().byte(13).u32(0x7fffffff).raw(blob).done()))
        // a message that says it is enormous, or empty: the connection is closed, nothing is read into memory
        assertNull(ask(byteArrayOf(11), lengthSaid = 0x7fffffffL))
        assertNull(ask(ByteArray(0), lengthSaid = 0))
        assertEquals(1, identities().size)
        assertNull("none of it put a question on screen", model.sshAsk)
        // off: the socket itself is gone
        agent.stop()
        assertFalse(java.nio.file.Files.exists(agent.socketPath))
    }

    @Test fun onlyTheVaultsOwnUsableKeysAreOffered() {
        setUp()
        // a key with a passphrase of its own, text that is no key, an archived entry: none is offered
        model.save(null, EntryDraft(kind = "server", title = "junk", fields = listOf(com.eumeter.keys.core.EntryVersion.Field("Private key", "-----BEGIN OPENSSH PRIVATE KEY-----\nAAAA\n-----END OPENSSH PRIVATE KEY-----", true)))) {}
        waitFor("saved") { model.vault.live.size == 3 }
        assertEquals(listOf("laptop"), agent.keys().map { it.title })
        assertEquals(listOf("laptop"), identities().map { it.second })
    }

    @Test fun theCommandLine() {
        setUp()
        fun run(vararg a: String): Triple<Int?, String, String> {
            val o = java.io.ByteArrayOutputStream(); val e = java.io.ByteArrayOutputStream()
            val code = SshAgent.commandLine(arrayOf(*a), java.io.PrintStream(o), java.io.PrintStream(e), agent.socketPath)
            return Triple(code, o.toString().trim(), e.toString().trim())
        }
        assertNull("not its words: eusafe starts as ever", run("--find").first)
        assertEquals("SSH_AUTH_SOCK=${agent.socketPath}; export SSH_AUTH_SOCK;", run("--ssh-env").second)
        val kept = (SshKeys.of(model.vault.live.first { it.current.title == "laptop" }.current) as SshKeys.Read.Ok).key
        run("--ssh-keys").let { (code, out, _) -> assertEquals(0, code); assertEquals(kept.publicLine("laptop"), out) }
        model.lock(); waitFor("locked") { model.screen == LockModel.Screen.Locked }
        run("--ssh-keys").let { (code, out, err) -> assertEquals(1, code); assertEquals("", out); assertTrue(err.contains("locked")) }
        agent.stop()
        run("--ssh-keys").let { (code, _, err) -> assertEquals(1, code); assertTrue(err.contains("not running")) }
    }

    /** OpenSSH's own tools on this computer, pointed at the agent (no server, no network): the list, and a signed file they accept. */
    @Test fun openSshItselfUsesIt() {
        assumeTrue("no ssh-add / ssh-keygen on this computer", runCatching { ProcessBuilder("ssh-add", "-h").redirectErrorStream(true).start().also { it.inputStream.readBytes() }.waitFor(); ProcessBuilder("ssh-keygen", "-?").redirectErrorStream(true).start().also { it.inputStream.readBytes() }.waitFor(); true }.getOrDefault(false))
        setUp()
        fun tool(vararg cmd: String, input: String? = null): Pair<Int, String> {
            val p = ProcessBuilder(*cmd).redirectErrorStream(true).apply { environment()["SSH_AUTH_SOCK"] = agent.socketPath.toString() }.start()
            if (input != null) p.outputStream.use { it.write(input.toByteArray()) } else p.outputStream.close()
            val out = p.inputStream.bufferedReader().readText()
            check(p.waitFor(30, java.util.concurrent.TimeUnit.SECONDS)) { p.destroyForcibly(); "took too long" }
            return p.exitValue() to out
        }
        val kept = (SshKeys.of(model.vault.live.first { it.current.title == "laptop" }.current) as SshKeys.Read.Ok).key
        val (code, listed) = tool("ssh-add", "-L")
        assertEquals(listed, 0, code); assertEquals(kept.publicLine("laptop"), listed.trim())
        // adding a key through the agent is refused
        val dir = tmp.newFolder("keys")
        assertEquals(0, tool("ssh-keygen", "-q", "-t", "ed25519", "-N", "", "-f", File(dir, "other").path).first)
        assertTrue(tool("ssh-add", File(dir, "other").path).first != 0)
        assertEquals(1, identities().size)
        // a file signed through the agent, as git signs a commit, and checked by ssh-keygen
        val pub = File(dir, "laptop.pub").apply { writeText(kept.publicLine("laptop") + "\n") }
        val msg = File(dir, "msg.txt").apply { writeText("a made-up message\n") }
        val said = person(yes = true)
        val (signed, out) = tool("ssh-keygen", "-Y", "sign", "-f", pub.path, "-n", "git", msg.path)
        assertEquals(out, 0, signed)
        assertEquals("a git commit or tag", said()!!.what)
        val allowed = File(dir, "allowed").apply { writeText("me@example.org " + kept.publicLine("laptop") + "\n") }
        val (ok, why) = tool("ssh-keygen", "-Y", "verify", "-f", allowed.path, "-I", "me@example.org", "-n", "git", "-s", msg.path + ".sig", input = msg.readText())
        assertEquals(why, 0, ok)
    }

    /** §14.26: what a start at login runs, and when it has nothing to stay for. The real autostart folder is never written here. */
    @Test fun `started at login only for an installed eusafe with the agent on`() {
        assertEquals("/opt/eusafe/bin/eusafe", AtLogin.launcher("/opt/eusafe/bin/eusafe") { true })
        assertNull("a build run by hand", AtLogin.launcher("/usr/lib/jvm/java-17/bin/java") { true })
        assertNull("not there", AtLogin.launcher("/opt/eusafe/bin/eusafe") { false })
        assertNull(AtLogin.launcher("eusafe") { true }); assertNull(AtLogin.launcher("") { true })
        assertEquals("/opt/eusafe/bin/eusafe --hidden", AtLogin.exec("/opt/eusafe/bin/eusafe"))
        assertNull("nothing is written for a path that would need escaping", AtLogin.exec("/home/a b/eusafe"))
        assertNull(AtLogin.exec("/opt/\"x\"/eusafe")); assertNull(AtLogin.exec("/opt/%f/eusafe")); assertNull(AtLogin.exec("/opt/x\n/eusafe"))
        // what is kept on the computer decides whether a hidden start stays: read without starting anything
        val config = tmp.newFolder("cfg")
        assertFalse("nothing kept: nothing to stay for", AtLogin.wanted(BridgeSettings.kept(config)))
        assertTrue("the person wants it: with no agent too", AtLogin.wanted(BridgeSettings.kept(config), wished = true))
        File(config, "bridge.json").writeText(BridgeSettings(enabled = true).toJson())
        assertFalse("filling in eubrowser alone does not start it at login (eubrowser starts it itself)", AtLogin.wanted(BridgeSettings.kept(config)))
        File(config, "bridge.json").writeText(BridgeSettings(sshAgent = true).toJson())
        assertTrue(AtLogin.wanted(BridgeSettings.kept(config))); assertTrue(BridgeSettings.kept(config).staysOn)
        File(config, "bridge.json").writeText("{ not json")
        assertFalse(AtLogin.wanted(BridgeSettings.kept(config)))
    }

    /** One entry for two who want it: neither the agent's going nor its coming touches what the person chose (Jim, 2026-12-30). */
    @Test fun `the agent and the person do not switch each other's start off`() {
        val dir = tmp.newFolder("start"); var entry = false; val put = { on: Boolean -> entry = on; true }
        AtLogin.agent(true, dir, put); assertTrue("the agent alone", entry); AtLogin.agent(false, dir, put); assertFalse("goes with it", entry)
        AtLogin.person(true, dir, put); assertTrue(entry && AtLogin.wished(dir))
        AtLogin.agent(true, dir, put); AtLogin.agent(false, dir, put); assertTrue("the agent went, the person's stays", entry && AtLogin.wished(dir))
        AtLogin.person(false, dir, put); assertFalse("the person's off is off", entry || AtLogin.wished(dir))
        AtLogin.person(true, dir) { false }; assertFalse("could not be put on: not taken for a wish", AtLogin.wished(dir))
        // the entry itself, in this test's own home: written, noted for the uninstalling (eu-desk Leaves), gone again
        val f = com.eumeter.desk.Autostart.file("eusafe"); assertFalse(f.exists())
        com.eumeter.desk.Autostart.set("eusafe", AtLogin.exec("/opt/eusafe/bin/eusafe"), true)
        assertTrue(AtLogin.isOn()); assertTrue("Exec=/opt/eusafe/bin/eusafe --hidden" in f.readText()); assertTrue(AtLogin.set(false)); assertFalse(f.exists())
    }
}
