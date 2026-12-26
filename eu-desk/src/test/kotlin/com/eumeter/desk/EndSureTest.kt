package com.eumeter.desk

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.concurrent.TimeUnit

/** A program of the test's own, started as one: it leaves as the family's do. */
object EndSureProgram {
    @JvmStatic fun main(args: Array<String>) {
        EndSure.arm()
        val saved = File(args[1])
        when (args[0]) {
            // leaving work longer than the exit itself may take (a big record, a slow disk): it is finished
            "slow" -> { Runtime.getRuntime().addShutdownHook(Thread { Thread.sleep(EndSure.EXIT_S * 1000L + 4_000); saved.writeText("whole") }); System.exit(3) }
            // a Quit of which a step never ends, with saving in a hook
            "stuck" -> { Runtime.getRuntime().addShutdownHook(Thread { saved.writeText("whole") }); EndSure.leaving(500); Thread.sleep(600_000) }
        }
    }
}

class EndSureTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun run(way: String, seconds: Long, vararg jvm: String): Pair<Int?, File> {
        val saved = File(tmp.root, "saved-$way")
        val p = ProcessBuilder(listOf(System.getProperty("java.home") + "/bin/java") + jvm + listOf("-cp", System.getProperty("java.class.path"), "com.eumeter.desk.EndSureProgram", way, saved.path))
            .redirectOutput(ProcessBuilder.Redirect.DISCARD).redirectError(ProcessBuilder.Redirect.DISCARD).start()
        val over = p.waitFor(seconds, TimeUnit.SECONDS)
        if (!over) p.destroyForcibly().waitFor()
        return (if (over) p.exitValue() else null) to saved
    }

    @Test fun leavingWorkIsNeverCutOff() {
        for (jvm in listOf(arrayOf("--add-opens=java.base/java.lang=ALL-UNNAMED"), emptyArray())) {
            val (code, saved) = run("slow", 60, *jvm)
            assertEquals("ended by itself, not by the alarm", 3, code); assertEquals("whole", saved.readText()); saved.delete()
        }
    }

    @Test fun aQuitThatNeverEndsLeavesThroughJavasExit() {
        val (code, saved) = run("stuck", 30)
        assertEquals(0, code); assertEquals("whole", saved.readText())
    }

    @Test fun theAlarmIsPutOffOnlyWhileLeavingWorkRunsAndNotForEver() {
        assertTrue(EndSure.Leaving.next(EndSure.EXIT_S * 3_000L, hooks = true))
        assertFalse(EndSure.Leaving.next(1_000, hooks = false))
        assertFalse(EndSure.Leaving.next(EndSure.HOOKS_MS, hooks = true))
        assertFalse("no hook runs in a program at work", EndSure.Leaving.hooksRunning())
    }

    private val leftover = setOf("VM Thread", "AWT-XAWT", "AWT-EventQueue-", "euinstaller", "G1 Conc#0")
    private fun proc(threads: Set<String> = leftover, own: Boolean = true, exe: String = "/opt/eutest/bin/eutest", began: String = "7") = EndSure.Proc(42, exe, began, own, threads)

    private fun clear(vararg looks: EndSure.Proc?, folder: File? = File("/opt")): List<Long> {
        val ended = ArrayList<Long>(); val left = looks.toMutableList()
        EndSure.clearLeftovers("eutest", 1, folder, pids = { listOf(42L, ProcessHandle.current().pid()) }, look = { left.removeFirst() }, end = { ended += it; true })
        return ended
    }

    @Test fun onlyWhatIsFrozenInItsExitIsEnded() {
        assertEquals("a leftover, seen twice", listOf(42L), clear(proc(), proc()))
        assertEquals("its file replaced meanwhile", listOf(42L), clear(proc(exe = "/opt/eutest/bin/eutest (deleted)"), proc(exe = "/opt/eutest/bin/eutest (deleted)")))
        assertTrue("one at work, or still doing its leaving work: Java's timer thread is there", clear(proc(leftover + "VM Periodic Tas")).isEmpty())
        assertTrue(clear(proc(leftover + "G1 Service")).isEmpty())
        assertTrue("not Java at all, or not begun", clear(proc(setOf("eutest"))).isEmpty())
        assertTrue("another account's", clear(proc(own = false)).isEmpty())
        assertTrue("another program", clear(proc(exe = "/opt/euother/bin/euother")).isEmpty())
        assertTrue("it moved on meanwhile", clear(proc(), proc(leftover + "VM Periodic Tas")).isEmpty())
        assertTrue("gone meanwhile", clear(proc(), null).isEmpty())
        assertTrue("another program under the same number", clear(proc(), proc(began = "8")).isEmpty())
        assertTrue("a run that is not an installed package ends nothing", clear(folder = null).isEmpty())
    }

    @Test fun thisVeryProgramIsReadAsAtWork() {
        val me = EndSure.read(ProcessHandle.current().pid())!!
        assertTrue(me.own); assertTrue("VM Periodic Tas" in me.threads); assertTrue("VM Thread" in me.threads); assertFalse(EndSure.frozen(me, me.exe))
        assertNull(EndSure.read(1L shl 40))
    }
}
