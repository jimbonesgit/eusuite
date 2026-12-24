package com.eumeter.keys.desktop

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/** The vault's key and the disk (docs/EUSAFE.md §2, §14.35, finding 3 of the fourth read). */
class HardenTest {
    /** This test's own Java machine: the limit the kernel then says is one byte, soft and hard, by each of the two ways. */
    @Test fun aCrashWritesNoFileOfThisProgramsMemory() {
        assumeTrue("Linux's /proc", File("/proc/self/limits").isFile)
        assertTrue("through the C library", Harden.noCore())
        assertTrue(Harden.limitIsOne())
        assertTrue("and through the system's tool, where the library cannot be called", File("/usr/bin/prlimit").canExecute().let { !it || Harden.noCoreByTool() })
        assertTrue(Harden.now()); assertTrue(Harden.core)
        // a child started from here has it too (the kernel's rule): nothing eusafe starts dumps for it
        val p = ProcessBuilder("/bin/sh", "-c", "ulimit -c; ulimit -Hc").redirectErrorStream(true).start()
        val said = p.inputStream.bufferedReader().readText().trim().lines(); p.waitFor()
        // (the shell counts in blocks: one byte is less than a block, said as 0)
        assertEquals(listOf("0", "0"), said)
    }

    @Test fun theKernelsWordIsReadAsItIs() {
        fun limits(soft: String, hard: String) = "Limit                     Soft Limit           Hard Limit           Units     \n" +
            "Max cpu time              unlimited            unlimited            seconds   \nMax core file size        $soft                    $hard            bytes     \nMax resident set          unlimited            unlimited            bytes     \n"
        assertTrue(Harden.limitIsOne(limits("1", "1")))
        assertFalse("zero is not it: a collector the dump is piped to ignores zero", Harden.limitIsOne(limits("0", "0")))
        assertFalse(Harden.limitIsOne(limits("0", "unlimited"))); assertFalse(Harden.limitIsOne(limits("1", "unlimited"))); assertFalse(Harden.limitIsOne(limits("unlimited", "unlimited")))
        assertFalse(Harden.limitIsOne("")); assertFalse(Harden.limitIsOne("Max core file size"))
    }

    @Test fun javaOptionsFromOutsideAreSaid() {
        assertNull(Harden.envSays { null }); assertNull(Harden.envSays { " " })
        val said = Harden.envSays { if (it == "_JAVA_OPTIONS") "-XX:-DisableAttachMechanism" else null }
        assertNotNull(said); assertTrue(said!!, "_JAVA_OPTIONS" in said && "JAVA_TOOL_OPTIONS" !in said && "cannot check" in said)
        assertTrue("JAVA_TOOL_OPTIONS" in Harden.envSays { if (it == "JAVA_TOOL_OPTIONS") "-agentlib:x" else null }!!)
    }

    /** The flags the program names are the ones the build starts it with and checks the packed launcher for. */
    @Test fun theBuildStartsEusafeWithTheFlagsAndChecksThePackedLauncher() {
        val build = File("build.gradle.kts").readText()
        assertEquals(listOf("-XX:+DisableAttachMechanism", "-XX:-CreateCoredumpOnCrash"), Harden.FLAGS)
        assertTrue("the build's list is the program's", "val hardenFlags = listOf(${Harden.FLAGS.joinToString(", ") { "\"$it\"" }})" in build)
        assertTrue("the launcher is given them", "jvmArgs += hardenFlags" in build)
        assertTrue("no package without them", "tasks.matching { it.name == \"packageDeb\" }.configureEach { dependsOn(checkPackedFlags) }" in build)
        // the start itself sets the limit, before anything of a vault is read
        val main = File("src/main/kotlin/com/eumeter/keys/desktop/Main.kt").readText()
        assertTrue("Harden.now()" in main)
    }

    /** A Java started with the flag has no door for jcmd or jmap: tried on a Java of this test's own, never on a running eusafe. */
    @Test fun aJavaStartedWithTheFlagCannotBeAttachedTo() {
        val home = File(System.getProperty("java.home"))
        val javaBin = File(home, "bin/java"); val jcmd = File(home, "bin/jcmd")
        assumeTrue("this Java carries jcmd", javaBin.canExecute() && jcmd.canExecute())
        fun dumpOf(flags: List<String>): Pair<Int, String> {
            val dir = java.nio.file.Files.createTempDirectory("eusafe-attach").toFile()
            File(dir, "Wait.java").writeText("public class Wait { public static void main(String[] a) throws Exception { System.out.println(\"up\"); System.in.read(); } }")
            val p = ProcessBuilder(listOf(javaBin.path) + flags + listOf("-Xshare:off", File(dir, "Wait.java").path)).redirectErrorStream(true).start()
            try {
                assertEquals("up", p.inputStream.bufferedReader().readLine())
                val out = File(dir, "heap.hprof")
                val j = ProcessBuilder(jcmd.path, p.pid().toString(), "GC.heap_dump", out.path).redirectErrorStream(true).start()
                val text = j.inputStream.bufferedReader().readText()
                if (!j.waitFor(30, java.util.concurrent.TimeUnit.SECONDS)) j.destroyForcibly()
                return (if (out.isFile && out.length() > 0) 1 else 0) to text
            } finally { p.outputStream.close(); if (!p.waitFor(5, java.util.concurrent.TimeUnit.SECONDS)) p.destroyForcibly(); dir.deleteRecursively() }
        }
        val open = dumpOf(emptyList())
        assumeTrue("on this computer a Java can be attached to at all: ${open.second}", open.first == 1)
        val closed = dumpOf(Harden.FLAGS)
        assertEquals("with eusafe's flags no dump of its memory is written: ${closed.second}", 0, closed.first)
    }
}
