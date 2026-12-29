package com.eumeter.desk

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit

/**
 * The launcher that asks a running program without starting Java (`scripts/desktop-runtime/eu-open`): what it asks is
 * what a second start of the program would have asked ([FamilyOpen.request]), word for word, and everything it does not
 * know goes to the program itself with its arguments untouched.
 */
class EuOpenScriptTest {
    private val script = File("../scripts/desktop-runtime/eu-open").absoluteFile

    private class Stage(script: File) : AutoCloseable {
        // (a short path: a Unix socket's name has 108 bytes at most)
        val dir: File = Files.createTempDirectory(File("/tmp").toPath(), "euo").toFile()
        val asked = CopyOnWriteArrayList<JSONObject>()
        @Volatile var answer: (JSONObject) -> JSONObject? = { FamilySocket.ok() }
        val door = FamilySocket("euthing", file = File(dir, "run/eu/euthing.sock")) { _, req -> asked += JSONObject(req.toString()); answer(req) }
        val started = File(dir, "started.txt")
        val open = File(dir, "bin/euthing-open")
        init {
            File(dir, "bin").mkdirs()
            script.copyTo(open); open.setExecutable(true)
            // the program itself, standing in: it writes down that it was started, and with what
            File(dir, "bin/euthing").apply { writeText("#!/bin/sh\nfor a in \"\$@\"; do printf '%s\\n' \"\$a\"; done > '${started.path}.part'\nmv '${started.path}.part' '${started.path}'\n"); setExecutable(true) }
        }
        /** Runs the launcher; the arguments the program itself was started with, or null when it was not started. */
        fun run(vararg args: String, env: Map<String, String> = emptyMap()): List<String>? {
            started.delete()
            val p = ProcessBuilder(listOf(open.path) + args).redirectErrorStream(true)
            p.environment()["XDG_RUNTIME_DIR"] = File(dir, "run").path
            p.environment().putAll(env)
            val proc = p.start()
            proc.inputStream.readBytes()
            assertTrue("the launcher ended", proc.waitFor(20, TimeUnit.SECONDS))
            return if (started.exists()) started.readLines() else null
        }
        override fun close() { door.stop(); dir.deleteRecursively() }
    }

    private fun python() = runCatching { ProcessBuilder("python3", "-c", "pass").start().waitFor() == 0 }.getOrDefault(false)

    @Test fun `with the program running it asks what a second start would have asked, and the program is not started`() {
        assumeTrue(python() && script.exists())
        Stage(script).use { s ->
            assertTrue(s.door.start())
            val asks = listOf(
                arrayOf(),
                arrayOf("/home/made up/Downloads"),
                arrayOf("/home/made up/Downloads/", "/tmp//two"),
                arrayOf("file:///home/made%20up/Ren%C3%A9e/"),
                arrayOf("a relative/folder"),
                arrayOf("eu://eufiles/folder/abc"),
                arrayOf("--link=eu://eufiles/folder/abc", "/tmp/ignored"),
                arrayOf("/tmp/x", "eu://eufiles/folder/abc"),
                arrayOf("", "  ", "/tmp/y"),
                arrayOf("/tmp/with \"quotes\" and \\ and é"),
            )
            for (a in asks) {
                s.asked.clear()
                assertEquals("not started for ${a.toList()}", null, s.run(*a))
                assertEquals("asked once for ${a.toList()}", 1, s.asked.size)
                assertTrue("for ${a.toList()}: asked ${s.asked[0]}, a second start asks ${FamilyOpen.request(a)}", FamilyOpen.request(a).similar(s.asked[0]))
            }
        }
    }

    @Test fun `anything else goes to the program itself, untouched and unasked`() {
        assumeTrue(python() && script.exists())
        Stage(script).use { s ->
            assertTrue(s.door.start())
            for (a in listOf(arrayOf("--pick", "--multiple"), arrayOf("--file-manager1"), arrayOf("--portal"), arrayOf("--place=fs:/tmp/x"), arrayOf("/tmp/x", "--tabs-wait"),
                arrayOf("file://another-computer/share/x"), arrayOf("-h"))) {
                s.asked.clear()
                assertEquals(a.toList(), s.run(*a))
                assertEquals("never asked for ${a.toList()}", 0, s.asked.size)
            }
            // a development copy that is meant to run beside the installed one
            assertEquals(listOf("/tmp/x"), s.run("/tmp/x", env = mapOf("JAVA_TOOL_OPTIONS" to "-Deu.secondCopy=true")))
            assertEquals(0, s.asked.size)
        }
    }

    @Test fun `no program running, a dead socket, or an answer that is not yes - the program is started as before`() {
        assumeTrue(python() && script.exists())
        Stage(script).use { s ->
            // nothing there
            assertEquals(listOf("/tmp/a folder", "second"), s.run("/tmp/a folder", "second"))
            // it says no, or does not know the ask (an older copy)
            assertTrue(s.door.start())
            s.answer = { FamilySocket.err("not-a-folder") }
            assertEquals(listOf("/tmp/x"), s.run("/tmp/x"))
            s.answer = { null }
            assertEquals(listOf("/tmp/x"), s.run("/tmp/x"))
            // a socket left behind by a copy that is gone
            s.door.stop()
            val dead = java.nio.channels.ServerSocketChannel.open(java.net.StandardProtocolFamily.UNIX)
            dead.bind(java.net.UnixDomainSocketAddress.of(s.door.file.toPath())); dead.close()
            assertTrue(s.door.file.exists())
            val t0 = System.nanoTime()
            assertEquals(emptyList<String>(), s.run())
            assertTrue("at once, not after a wait", (System.nanoTime() - t0) / 1_000_000 < 3_000)
        }
    }
}
