package com.eumeter.keys.desktop

import com.eumeter.keys.core.EntryDraft
import com.eumeter.keys.core.EntryVersion
import com.eumeter.keys.ui.LockModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.PrintStream

/**
 * A SECRET FOR A COMMAND (docs/EUSAFE.md §14.27), asked for over its real socket by the command line's own code:
 * a vault of its own in a temp folder. The person's answer is given by the test, as the window would.
 */
class SecretDoorTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun waitFor(what: String, cond: () -> Boolean) {
        val until = System.currentTimeMillis() + 20_000
        while (!cond()) { check(System.currentTimeMillis() < until) { stuck("timed out: $what") }; Thread.sleep(20) }
    }

    private lateinit var model: LockModel
    private lateinit var door: SecretDoor
    private var raised = 0
    private var raisedToUnlock = 0
    @Volatile private var switchedOff = 0
    /** What the person does with each question: true yes, false no, null looks away. Every question seen is kept. */
    @Volatile private var person: Boolean? = true
    private val seen = java.util.concurrent.CopyOnWriteArrayList<LockModel.SecretAsk>()
    @Volatile private var watching = true

    @After fun end() { watching = false; if (::door.isInitialized) door.stop(); if (::model.isInitialized) model.closeNow() }

    private var restNow = 1_000_000L
    private val rests = AskRest { restNow }
    @Volatile private var believed = true

    /** Finding 9 of the fourth read: the command's question could be raised without end. Three noes rest it. */
    @Test fun `three noes rest the command's question and nothing comes to the front`() {
        setUp()
        person = false
        repeat(AskRest.NOS) { assertEquals(1, run("--get", "Deploy key").code) }
        assertEquals(AskRest.NOS, seen.size); assertEquals(AskRest.NOS, raised)
        model.notice = null
        val r = run("--get", "Deploy key")
        assertEquals(1, r.code); assertEquals("", r.out)
        assertEquals("no fourth question, and nothing came to the front", AskRest.NOS, seen.size); assertEquals(AskRest.NOS, raised)
        assertTrue(model.notice, model.notice!!.startsWith("Questions from other programs rest until "))
        // its time over, it is asked again, and a yes gives
        restNow += AskRest.REST_MS + 1
        person = true
        assertEquals("deploy-pw\n", run("--get", "Deploy key").out)
        // what this computer kept is not eusafe's own (Bridge.trusted says no): nothing is asked and nothing given
        believed = false
        val n = seen.size
        assertEquals(1, run("--get", "Deploy key").code); assertEquals(n, seen.size)
    }

    /** Finding 2 of the fourth read: names and paths went into the question as they came. */
    @Test fun `what is shown of the asker and the name is cleaned`() {
        assertEquals("/usr/bin/bash (process 41)\nstarted by /tmp/x gnp.sh (process 7; its file's name holds signs that are not shown)",
            Askers.chain(41, { if (it == 41L) "/usr/bin/bash" else "/tmp/x\n\u202Egnp.sh" }, { if (it == 41L) 7L else 1L }))
        SecretDoor.shown("a\u202Eb\nc" + "z".repeat(300)).let { assertFalse(it.contains('\u202E') || it.contains('\n')); assertTrue(it.length <= 80) }
        // the lines the question draws: one per program, none holding a break or a sign that turns text round
        val lines = com.eumeter.keys.ui.askerLines("/usr/bin/bash (process 41)\nstarted by /usr/bin/sshd (process 7)\n\n\u202E")
        assertEquals(listOf("/usr/bin/bash (process 41)", "started by /usr/bin/sshd (process 7)"), lines)
        assertEquals(listOf("a program with no name that can be shown"), com.eumeter.keys.ui.askerLines("\u202E\n"))
        assertTrue(com.eumeter.keys.ui.askerLines("/a/" + "b".repeat(1000)).single().length <= 240)
    }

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
        model.save(null, EntryDraft(title = "Deploy key", user = "robot", password = "deploy-pw", totp = "JBSWY3DPEHPK3PXP",
            fields = listOf(EntryVersion.Field("Token", "tok-123", true)))) {}
        waitFor("one") { model.vault.live.size == 1 }
        model.save(null, EntryDraft(title = "Twin", password = "one")) {}
        waitFor("two") { model.vault.live.size == 2 }
        model.save(null, EntryDraft(title = "twin", password = "two")) {}
        waitFor("saved") { model.vault.live.size == 3 }
        door = SecretDoor(model, File(tmp.newFolder("run"), "eusafe/cli.sock").toPath(), raise = { raised++ }, raiseToUnlock = { raisedToUnlock++ },
            askerOf = { "/usr/bin/bash (process 41)\nstarted by /usr/bin/sshd (process 7)" }, switchOff = { switchedOff++; door.stop() },
            rest = rests, trusted = { believed })
        door.unlockMs = 400; door.askMs = 1_500
        door.start()
        // the person at the window
        Thread {
            while (watching) {
                val a = model.secretAsk
                if (a != null && seen.lastOrNull() !== a) { seen += a; person?.let { yes -> model.secretAsk = null; a.answer.complete(yes) } }
                Thread.sleep(10)
            }
        }.apply { isDaemon = true }.start()
    }

    private class Ran(val code: Int?, val out: String, val err: String)
    private fun run(vararg args: String, stdin: String = ""): Ran {
        val o = ByteArrayOutputStream(); val e = ByteArrayOutputStream()
        val code = SecretDoor.commandLine(arrayOf(*args), PrintStream(o, true), PrintStream(e, true), door.socketPath, waitMs = 10_000, input = stdin.byteInputStream())
        return Ran(code, o.toString(), e.toString())
    }

    /**
     * The fifth read's finding 10: while the command waits for the answer, what it was started with (the entry's
     * name) can be read by every account of the computer (`ps`). With `-` the name comes on standard input.
     */
    @Test fun `the name can be given on standard input`() {
        setUp(); person = true
        assertEquals("deploy-pw\n", run("--get", "-", stdin = "Deploy key\n").out)
        assertEquals("tok-123\n", run("--get", "-", "--field", "Token", stdin = "  Deploy key  \nanything after the first line is not read\n").out)
        assertEquals("the question names the entry as ever", "Deploy key", seen.last().entry)
        run("--get", "-", stdin = "").let { assertEquals(2, it.code); assertEquals("", it.out); assertTrue(it.err, "standard input" in it.err) }
    }

    /** The fifth read's finding 4, at this door: a yes is for the program the question named, still running the same file. */
    @Test fun `a yes goes to nothing when the asker is no longer the program that asked`() {
        setUp(); person = true; model.notice = null
        assertNull(door.give("Deploy key", "password", "/usr/bin/bash (process 41)") { false })
        assertTrue(model.notice, model.notice!!.contains("no longer the same program"))
        assertEquals("deploy-pw", door.give("Deploy key", "password", "/usr/bin/bash (process 41)") { true })
    }

    @Test fun `a yes gives the value and every call asks again`() {
        setUp()
        val a = run("--get", "Deploy key")
        assertEquals(0, a.code); assertEquals("deploy-pw\n", a.out); assertEquals("", a.err)
        assertEquals(1, seen.size); assertEquals(1, raised)
        seen[0].let { assertEquals("Deploy key", it.entry); assertEquals("the password", it.what); assertTrue(it.asker!!.contains("/usr/bin/bash")) }
        // again at once: asked again. Nothing was remembered
        assertEquals("deploy-pw\n", run("--get", "deploy KEY").out)
        assertEquals("robot\n", run("--get", "Deploy key", "--field", "user").out)
        assertEquals("tok-123\n", run("--get", "Deploy key", "--field", "token").out)
        val code = run("--get", "Deploy key", "--field", "code"); assertEquals(0, code.code); assertTrue(code.out.trim().matches(Regex("\\d{6}")))
        assertEquals("by its id", "deploy-pw\n", run("--get", model.vault.live.first { it.current.title == "Deploy key" }.uid).out)
        assertEquals(6, seen.size); assertEquals(6, raised)
        assertEquals(listOf("the password", "the password", "the user name", "the field \u201ctoken\u201d", "the one-time code", "the password"), seen.map { it.what })
    }

    @Test fun `every refusal is the same to the command and each waits for the person`() {
        setUp()
        person = false
        val no = run("--get", "Deploy key")
        assertEquals(1, no.code); assertEquals("", no.out)
        // no such entry, two of the name, no such field, part of a name: the same words, and the person saw each
        person = true
        val others = listOf(run("--get", "Nothing here"), run("--get", "Twin"), run("--get", "Deploy key", "--field", "pin"), run("--get", "Deploy"))
        for (r in others) { assertEquals(1, r.code); assertEquals("", r.out); assertEquals(no.err, r.err) }
        assertEquals(5, seen.size)
        assertEquals("Deploy key", seen[0].entry)
        for (a in seen.drop(1)) assertNull("nothing is offered to be given", a.entry)
        assertEquals("Nothing here", seen[1].asked)
        // nobody at the window: the same answer, after the time a question is given, for a name that is there and one that is not
        person = null
        val t0 = System.currentTimeMillis(); val away = run("--get", "Deploy key"); val real = System.currentTimeMillis() - t0
        val t1 = System.currentTimeMillis(); val awayNone = run("--get", "Nothing here"); val none = System.currentTimeMillis() - t1
        assertEquals(1, away.code); assertEquals(no.err, away.err); assertEquals(1, awayNone.code); assertEquals(no.err, awayNone.err)
        assertTrue("both waited for the person: $real, $none", real >= 1_400 && none >= 1_400)
        assertNull("the question is taken down", model.secretAsk)
    }

    @Test fun `locked it waits to be unlocked and gives nothing if it is not`() {
        setUp()
        model.lock(); waitFor("locked") { model.screen == LockModel.Screen.Locked }
        val r = run("--get", "Deploy key")
        assertEquals(1, r.code); assertEquals("", r.out); assertEquals(1, raisedToUnlock); assertEquals(0, seen.size)
        // unlocked while the command waits: then the question, then the value
        door.unlockMs = 10_000
        val t = Thread { Thread.sleep(300); model.unlockTyped("computer pass".toCharArray()) }.apply { start() }
        val ok = run("--get", "Deploy key"); t.join()
        assertEquals("deploy-pw\n", ok.out); assertEquals(1, seen.size)
        // locked between the yes and the giving: nothing
        person = null
        val late = Thread { waitFor("asked") { model.secretAsk != null }; val a = model.secretAsk!!; model.lock(); waitFor("locked") { model.screen == LockModel.Screen.Locked }; a.answer.complete(true) }.apply { start() }
        val gone = run("--get", "Deploy key"); late.join()
        assertEquals(1, gone.code); assertEquals("", gone.out)
    }

    @Test fun `an SSH private key is never printed and one press ends the command's way in`() {
        setUp()
        model.save(null, SshAgent.newKeyDraft("laptop")) {}
        waitFor("key") { model.vault.live.size == 4 }
        val r = run("--get", "laptop", "--field", "private key")
        assertEquals(1, r.code); assertEquals("", r.out); assertNull(seen.last().entry)
        assertEquals("its first hidden value is the key: not that either", 1, run("--get", "laptop").code); assertNull(seen.last().entry)
        assertTrue(SecretDoor.privateKey("-----BEGIN OPENSSH PRIVATE KEY-----\nabc")); assertTrue(SecretDoor.privateKey("  -----BEGIN RSA PRIVATE KEY-----\n"))
        assertFalse(SecretDoor.privateKey("-----BEGIN CERTIFICATE-----")); assertFalse(SecretDoor.privateKey("hunter2"))
        // "and switch this off": this call is a no, and the next finds no socket
        person = null
        val t = Thread { waitFor("asked") { model.secretAsk != null }; val a = model.secretAsk!!; a.switchOff = true; model.secretAsk = null; a.answer.complete(false) }.apply { start() }
        val off = run("--get", "Deploy key"); t.join()
        assertEquals(1, off.code); assertEquals(1, switchedOff); assertFalse(door.running)
        assertEquals(2, run("--get", "Deploy key").code)
    }

    @Test fun `switched off or spoken to badly`() {
        setUp()
        door.stop()
        val off = run("--get", "Deploy key"); assertEquals(2, off.code); assertTrue(off.err.contains("switched off")); assertFalse(File(door.socketPath.toString()).exists())
        assertEquals(2, run("--get").code); assertEquals(2, run("--get", "--field", "user").code)
        assertNull("not its words", SecretDoor.commandLine(arrayOf("--find")))
        door.start()
        // not a request at all, and one that never ends: closed, nothing asked
        fun raw(bytes: ByteArray): String = java.nio.channels.SocketChannel.open(java.net.UnixDomainSocketAddress.of(door.socketPath)).use { c ->
            c.write(java.nio.ByteBuffer.wrap(bytes))
            val b = java.nio.ByteBuffer.allocate(4096); val o = ByteArrayOutputStream()
            while (true) { b.clear(); val n = runCatching { c.read(b) }.getOrDefault(-1); if (n < 0) break; o.write(b.array(), 0, n) }
            o.toString()
        }
        assertEquals("{\"ok\":false}\n", raw("hello\n".toByteArray()))
        assertEquals("", raw(ByteArray(SecretDoor.MAX_REQUEST + 600) { 'a'.code.toByte() }))
        assertEquals(0, seen.size)
        assertEquals("the folder and the socket are this account's alone", "rwx------" to "rw-------",
            java.nio.file.attribute.PosixFilePermissions.toString(java.nio.file.Files.getPosixFilePermissions(door.socketPath.parent)) to
                java.nio.file.attribute.PosixFilePermissions.toString(java.nio.file.Files.getPosixFilePermissions(door.socketPath)))
    }

    @Test fun `what ran it is read from the kernel's own table`() {
        val exes = mapOf(50L to "/opt/eusafe/bin/eusafe", 41L to "/usr/bin/bash", 7L to null)
        val parents = mapOf(50L to 41L, 41L to 7L, 7L to 1L)
        assertEquals("/opt/eusafe/bin/eusafe (process 50)\nstarted by /usr/bin/bash (process 41)\nstarted by a program whose file could not be read (process 7)",
            Askers.chain(50, { exes[it] }, { parents[it] }))
        assertNull(Askers.chain(1, { "x" }, { null }))
        // this very test, asked of the real /proc: it names a java
        val me = Askers.chain(ProcessHandle.current().pid())
        assertTrue(me, me!!.contains("java") && me.contains("(process ${ProcessHandle.current().pid()})"))
    }
}
