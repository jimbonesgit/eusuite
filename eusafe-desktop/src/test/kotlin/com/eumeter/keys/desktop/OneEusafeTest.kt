package com.eumeter.keys.desktop

import com.eumeter.desk.OneCopy
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** One eusafe for a home, however it is started (docs/EUSAFE.md §14.55). The kernel's part is eu-desk's OneCopyTest; the packaged program, twenty at once, eushell's `closes` play. */
class OneEusafeTest {
    @get:Rule val tmp = TemporaryFolder()
    private val asked = ArrayList<String>()
    private var stuck = 0; private var cleared = 0; private val said = ArrayList<String>()
    private val ok = JSONObject().put("ok", true)
    private fun run(args: List<String>, claims: () -> OneCopy.Claim?, waitMs: Long = 900, answer: (String) -> JSONObject?) =
        OneEusafe.run(OneEusafe.wish(args.toTypedArray()), claims, { asked += it.getString("op"); answer(it.getString("op")) }, { cleared++ }, { said += it }, { stuck++ }, waitMs, 20)
    private fun mine() = OneCopy.claim("t", File(tmp.newFolder(), "one"))

    @Test fun theFirstRunsAndEveryOtherHandsItsWishOn() {
        assertNotNull(run(emptyList(), ::mine) { null })
        for ((args, op) in listOf(emptyList<String>() to "show", listOf("--fill") to "fill", listOf("--find") to "find", listOf(SafeTray.ARG) to SafeTray.OP, listOf("eu://eusafe/item/abc") to "open", listOf(AtLogin.ARG) to "hello")) {
            asked.clear(); assertNull("$args", run(args, { null }) { ok }); assertEquals("$args", op, asked.single())
        }
        assertTrue("eubrowser's start never says show: that would lock an eusafe that is put away open", OneEusafe.wish(arrayOf("--fill")).op.getString("op") == OneEusafe.FILL)
        asked.clear(); run(listOf(SafeTray.ARG), { null }) { JSONObject().put("ok", true).put("did", "locked") }; assertEquals(listOf("locked"), said)
        assertEquals(0, stuck)
    }

    @Test fun oneThatIsStillStartingOrOnItsWayOutIsWaitedFor() {
        var n = 0
        assertNull("it answers after a while", run(listOf("--fill"), { null }) { if (++n > 6) ok else null }); assertEquals(0, stuck)
        // on its way out it says so and ends: this start is the next eusafe
        var gone = false; var m = 0
        assertNotNull(run(emptyList(), { if (gone) mine() else null }) { if (gone) null else { if (++m > 4) gone = true; JSONObject().put("ok", false).put("error", "ending") } })
    }

    @Test fun oneThatNeverAnswersIsClearedAwayOrSaid() {
        var froze = true
        assertNotNull("frozen in its exit: cleared, and this one runs", OneEusafe.run(OneEusafe.wish(emptyArray()), { if (froze) null else mine() }, { null }, { froze = false; 1 }, {}, { stuck++ }, 900, 20)); assertEquals(0, stuck)
        assertNull(run(emptyList(), { null }) { null }); assertEquals("alive and deaf: the person is told", 1, stuck)
        assertNull(run(listOf(AtLogin.ARG), { null }) { null }); assertEquals("a start at login says nothing", 1, stuck)
    }

    /** One from before the claim holds none: it is asked before this one runs beside it, and in words it knows. */
    @Test fun anOlderEusafeStillRunningIsLeftToIt() {
        assertNull(run(emptyList(), ::mine) { ok })
        asked.clear(); assertNull(run(listOf("--fill"), ::mine) { if (it == "fill") null else ok }); assertEquals(listOf("hello", "fill", "hello", "show"), asked)
    }

    private val ps = ArrayList<Process>()
    @org.junit.After fun end() { ps.forEach { it.destroyForcibly(); it.waitFor(5, java.util.concurrent.TimeUnit.SECONDS) } }
    /** A start of eusafe in a process of its own, with the claim, the family socket and a door as the program has them, and no window. */
    private fun start(home: File, vararg args: String): Pair<Process, java.io.BufferedReader> {
        val b = ProcessBuilder(listOf(File(System.getProperty("java.home"), "bin/java").path, "--add-opens", "java.base/sun.nio.ch=ALL-UNNAMED", "-Duser.home=${home.path}", "-cp", System.getProperty("java.class.path"), "com.eumeter.keys.desktop.OneEusafeProgram") + args)
        b.environment().keys.removeAll { it.startsWith("XDG_") }
        b.environment()["XDG_CONFIG_HOME"] = File(home, "config").path; b.environment()["XDG_RUNTIME_DIR"] = File(home, "run").also { it.mkdirs() }.path
        return b.redirectErrorStream(true).start().also { ps += it }.let { it to it.inputStream.bufferedReader() }
    }
    private fun signal(p: Process, s: String) { assertEquals(0, ProcessBuilder("kill", "-$s", "${p.pid()}").start().waitFor()) }

    @Test(timeout = 120_000) fun realProcessesStartedTogetherAreOneAndEachIsAnswered() {
        val home = tmp.newFolder("together")
        val said = List(8) { start(home, *(if (it % 2 == 0) arrayOf("--fill") else emptyArray())) }.map { (p, r) -> p to r.readLine() }
        assertEquals(said.map { it.second }.toString(), 1, said.count { it.second == "runs" }); assertEquals(7, said.count { it.second == "handed on" })
        said.filter { it.second == "handed on" }.forEach { assertTrue(it.first.waitFor(20, java.util.concurrent.TimeUnit.SECONDS)) }
    }

    /** The one that runs is stopped (SIGSTOP: a machine asleep, a debugger): the second waits, deletes nothing, says so and ends; the first goes on with every door its own. */
    @Test(timeout = 120_000) fun oneThatIsStoppedKeepsItsPlaceAndItsDoors() {
        val home = tmp.newFolder("stopped"); val (first, says) = start(home); assertEquals("runs", says.readLine())
        val doors = listOf(File(home, "run/eu/eusafe.sock"), File(home, "run/eusafe/agent.sock")); val were = doors.map { java.nio.file.Files.getAttribute(it.toPath(), "unix:ino") }
        signal(first, "STOP")
        try {
            val (second, r) = start(home, "--fill"); assertEquals("stuck: eusafe does not answer", r.readLine()); assertEquals("handed on", r.readLine()); assertTrue(second.waitFor(20, java.util.concurrent.TimeUnit.SECONDS))
        } finally { signal(first, "CONT") }
        assertEquals("the same sockets", were, doors.map { java.nio.file.Files.getAttribute(it.toPath(), "unix:ino") })
        val (third, r) = start(home, "--fill"); assertEquals("handed on", r.readLine()); assertTrue(third.waitFor(20, java.util.concurrent.TimeUnit.SECONDS)); assertTrue(first.isAlive)
        // killed, it leaves its sockets and no claim: the next one runs, in its place
        first.destroyForcibly().waitFor(); assertEquals("runs", start(home).second.readLine())
    }

    /** The words for a start that finds its place taken name who has it, and blame eusafe only where it is eusafe (tenth read, 3). */
    @Test(timeout = 60_000) fun aStrangerInItsPlaceIsNamed() {
        val home = tmp.newFolder("stranger"); val f = File(home, "config/eu/eusafe.one").apply { parentFile.mkdirs() }
        val p = ProcessBuilder("python3", "-c", "import fcntl,sys,time; f=open(sys.argv[1],'w'); fcntl.lockf(f, fcntl.LOCK_EX); print('held', flush=True); time.sleep(60)", f.path).start().also { ps += it }
        assertEquals("held", p.inputStream.bufferedReader().readLine())
        val (s, r) = start(home, "--fill"); assertEquals("stuck: eusafe cannot start", r.readLine()); assertEquals("handed on", r.readLine()); assertTrue(s.waitFor(20, java.util.concurrent.TimeUnit.SECONDS))
        val (title, text) = OneEusafe.words(OneCopy.holder("eusafe", listOf(f))); assertEquals("eusafe cannot start", title); assertTrue(text, "python" in text && "process ${p.pid()}" in text && f.path in text)
        assertEquals("eusafe is open somewhere else", OneEusafe.words(null).first)
        for (w in listOf(text, OneEusafe.words(null).second)) assertTrue(w, '\u2014' !in w)
        // nothing could be locked at all: it runs, and says so
        val c = OneCopy.claim("t", tmp.newFolder("a"), tmp.newFolder("b"))!!; assertTrue(OneEusafe.unkept(c)!!.startsWith("eusafe could not make sure that it runs only once"))
        assertNull(OneEusafe.unkept(OneCopy.claim("t", File(home, "one"), File(home, "two"))!!))
    }

    @Test fun nothingIsReadOrMadeBeforeTheClaim() {
        val main = File("src/main/kotlin/com/eumeter/keys/desktop/Main.kt").readText().substringAfter("fun main(args: Array<String>) {")
        val at = main.indexOf("OneEusafe.run("); assertTrue(at > 0)
        assertTrue("a family socket another holds ends this start", main.contains("if (!listens) {"))
        for (later in listOf("OldHome.adoptFor", "Harden.now()", "TrayTold(", "LockModel(", "Bridge(")) assertTrue(later, main.indexOf(later) > at)
    }
}

object OneEusafeProgram {
    @JvmStatic fun main(a: Array<String>) {
        fun say(s: String) { println(s); System.out.flush() }
        val mine = OneEusafe.run(OneEusafe.wish(a), stuck = { say("stuck: " + OneEusafe.words(OneCopy.holder("eusafe")).first) }, clear = { 0 }, waitMs = if ("--fill" in a) 6_000 else 20_000)
        if (mine == null) { say("handed on"); return }
        check(com.eumeter.desk.FamilySocket("eusafe") { op, _ -> if (op in listOf("fill", "show")) com.eumeter.desk.FamilySocket.ok() else null }.start())
        val door = Peer.listen(Bridge.defaultSocket(), "filling"); say("runs"); Thread.sleep(100_000); door.close()
    }
}
