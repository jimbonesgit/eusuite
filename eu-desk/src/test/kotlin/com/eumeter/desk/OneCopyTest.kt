package com.eumeter.desk

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.concurrent.TimeUnit

/** One running copy for one home, whatever starts at the same moment (2026-12-26): real processes, as many as a hurried person never starts. */
class OneCopyTest {
    @get:Rule val tmp = TemporaryFolder()
    private val ps = ArrayList<Process>()
    @After fun end() { ps.forEach { it.destroyForcibly(); it.waitFor(5, TimeUnit.SECONDS) } }

    private fun start(what: String, home: File): Process {
        val b = ProcessBuilder(File(System.getProperty("java.home"), "bin/java").path, "-Duser.home=${home.path}", "-cp", System.getProperty("java.class.path"), "com.eumeter.desk.OneCopyProgram", what)
        b.environment().keys.removeAll { it.startsWith("XDG_") }
        b.environment()["XDG_CONFIG_HOME"] = File(home, "config").path; b.environment()["XDG_RUNTIME_DIR"] = File(home, "run").path
        return b.redirectErrorStream(true).start().also { ps += it }
    }
    /** What each says once it knows; they all wait for one file, so that they go at the same moment. */
    private fun together(what: String, n: Int, home: File): Map<Process, String> {
        File(home, "run").mkdirs()
        val all = List(n) { start(what, home) }
        all.forEach { assertEquals("ready", it.inputStream.bufferedReader().let { r -> readers[it] = r; r.readLine() }) }
        File(home, "go").writeText("")
        return all.associateWith { readers[it]!!.readLine() }
    }
    private val readers = HashMap<Process, java.io.BufferedReader>()

    @Test fun ofTwentyThatClaimAtOnceOneHasIt() {
        val home = tmp.newFolder("home")
        val said = together("claim", 20, home)
        assertEquals(said.values.toString(), 1, said.values.count { it == "mine" }); assertEquals(19, said.values.count { it == "another's" })
        // it ends, however: the next one has it
        said.entries.first { it.value == "mine" }.key.let { it.destroyForcibly(); it.waitFor() }
        val next = start("claim", home); val r = next.inputStream.bufferedReader(); r.readLine(); assertEquals("mine", r.readLine())
    }

    @Test fun ofTwentyThatOpenTheFamilySocketAtOnceOneListens() {
        val home = tmp.newFolder("home2")
        // (with a dead copy's leftover in the way: what the second of two took for one was the first one's fresh socket)
        File(home, "run/eu").mkdirs(); java.nio.channels.ServerSocketChannel.open(java.net.StandardProtocolFamily.UNIX).use { it.bind(java.net.UnixDomainSocketAddress.of(File(home, "run/eu/eutest.sock").toPath())) }
        val said = together("socket", 20, home)
        assertEquals(said.values.toString(), 1, said.values.count { it == "listens" })
    }

    /** The tenth read's finding 2: the first place cannot be opened (a folder of that name), and one start has it all the same. */
    @Test fun whereThePlaceCannotBeOpenedTheSessionsOwnTellsThemApart() {
        val home = tmp.newFolder("home3"); File(home, "config/eu/eutest.one").mkdirs()
        val said = together("claim", 8, home); assertEquals(said.values.toString(), 1, said.values.count { it == "mine" })
        // and where neither can be: nobody is refused, and it is known
        val both = OneCopy.claim("t", File(home, "config/eu/eutest.one"), File(home, "config/eu"))!!; assertEquals(2, both.unlocked.size)
        assertEquals(1, OneCopy.claim("t", File(home, "config/eu/eutest.one"), File(home, "x/two"))!!.unlocked.size)
    }

    /** The tenth read's finding 3: who has it, by the kernel's word: this very program, another one, or none of this computer's. */
    @Test fun whoHoldsItIsToldByTheKernel() {
        val home = tmp.newFolder("home4"); File(home, "run").mkdirs(); File(home, "go").writeText("")
        val a = start("claim", home); val r = a.inputStream.bufferedReader(); r.readLine(); assertEquals("mine", r.readLine())
        val f = File(home, "config/eu/eutest.one"); val h = OneCopy.holder("eutest", listOf(f))!!
        assertEquals(a.pid(), h.pid); assertEquals(true, h.same)
        val other = File(home, "other.one").apply { writeText("") }
        val p = ProcessBuilder("python3", "-c", "import fcntl,sys,time; f=open(sys.argv[1],'w'); fcntl.lockf(f, fcntl.LOCK_EX); print('held', flush=True); time.sleep(60)", other.path).start().also { ps += it }
        assertEquals("held", p.inputStream.bufferedReader().readLine()); val o = OneCopy.holder("eutest", listOf(other))!!
        assertEquals(p.pid(), o.pid); assertEquals(false, o.same); assertEquals(o.program, true, "python" in o.program)
        assertNull("a lock no process here holds", OneCopy.holder("eutest", listOf(f), File(home, "go")))
    }

    @Test fun aClaimLetGoIsFreeAndOneFileIsClaimedOnceInAProcess() {
        val f = File(tmp.root, "x/one"); val a = OneCopy.claim("t", f)!!
        assertNull(OneCopy.claim("t", f)); a.release(); assertNotNull(OneCopy.claim("t", f))
    }
}

object OneCopyProgram {
    @JvmStatic fun main(a: Array<String>) {
        val home = File(System.getProperty("user.home")); FamilySocket.ok()   // (the classes are there before the start)
        println("ready"); System.out.flush()
        while (!File(home, "go").exists()) Thread.sleep(2)
        val s = FamilySocket("eutest") { _, _ -> null }
        println(if (a[0] == "claim") (if (OneCopy.claim("eutest") != null) "mine" else "another's") else (if (s.start()) "listens" else "another listens")); System.out.flush()
        if (a[0] == "socket" && !s.running) return
        Thread.sleep(60_000)
    }
}
