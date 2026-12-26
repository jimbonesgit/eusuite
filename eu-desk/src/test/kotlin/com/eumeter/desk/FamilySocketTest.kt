package com.eumeter.desk

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.net.StandardProtocolFamily
import java.net.UnixDomainSocketAddress
import java.nio.channels.ServerSocketChannel
import java.nio.channels.SocketChannel

/** The three absences (missing, old, slow) and the single-instance rule (INTEGRATION_BUILD §6). */
class FamilySocketTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun sock(name: String = "t") = tmp.root.resolve("$name.sock")

    @Test fun helloAndOps() {
        val f = sock()
        val s = FamilySocket("eutest", listOf("echo"), f) { op, req ->
            if (op == "echo") FamilySocket.ok().put("said", req.optString("text")) else null
        }
        assertTrue(s.start())
        try {
            val hello = FamilySocket.ask(f, JSONObject().put("op", "hello"))!!
            assertEquals("eutest", hello.getString("app"))
            assertEquals(listOf("echo", "tones"), hello.getJSONArray("offers").toList())
            assertEquals("hi", FamilySocket.ask(f, JSONObject().put("op", "echo").put("text", "hi"))!!.getString("said"))
            // an op it doesn't know reads as absent
            assertNull(FamilySocket.ask(f, JSONObject().put("op", "fly")))
            // status always answers, with the app
            assertEquals("eutest", FamilySocket.ask(f, JSONObject().put("op", "status"))!!.getString("app"))
        } finally { s.stop() }
        assertFalse(f.exists())
    }

    @Test fun missingAppIsAbsentAtOnce() {
        val t0 = System.currentTimeMillis()
        assertNull(FamilySocket.ask(sock("nobody"), JSONObject().put("op", "hello")))
        assertTrue(System.currentTimeMillis() - t0 < 500)
    }

    @Test fun slowAppIsAbsentAfterTheTimeout() {
        val f = sock()
        val s = FamilySocket("eutest", file = f) { _, _ -> Thread.sleep(5_000); FamilySocket.ok() }
        assertTrue(s.start())
        try {
            val t0 = System.currentTimeMillis()
            assertNull(FamilySocket.ask(f, JSONObject().put("op", "slow"), timeoutMs = 300))
            assertTrue(System.currentTimeMillis() - t0 < 2_000)
        } finally { s.stop() }
    }

    @Test fun aSecondCopyStepsAside() {
        val f = sock()
        val first = FamilySocket("eutest", file = f) { _, _ -> null }
        assertTrue(first.start())
        try {
            assertFalse(FamilySocket("eutest", file = f) { _, _ -> null }.start())
        } finally { first.stop() }
    }

    @Test fun aDeadCopysLeftoverSocketIsTaken() {
        val f = sock()
        // a socket file nobody answers on: bound, then the server is gone without cleaning up
        ServerSocketChannel.open(StandardProtocolFamily.UNIX).bind(UnixDomainSocketAddress.of(f.toPath())).close()
        assertTrue(f.exists())
        val s = FamilySocket("eutest", file = f) { _, _ -> null }
        assertTrue(s.start())
        try { assertTrue(FamilySocket.ask(f, JSONObject().put("op", "hello")) != null) } finally { s.stop() }
    }

    @Test fun aClientThatNeverFinishesIsDropped() {
        val f = sock()
        val s = FamilySocket("eutest", file = f) { _, _ -> null }
        assertTrue(s.start())
        try {
            SocketChannel.open(StandardProtocolFamily.UNIX).use { c ->
                c.connect(UnixDomainSocketAddress.of(f.toPath()))
                c.write(java.nio.ByteBuffer.wrap("{\"op\":".toByteArray()))   // and never the rest
                val buf = java.nio.ByteBuffer.allocate(16)
                val t0 = System.currentTimeMillis()
                val n = c.read(buf)       // the server closes on its deadline
                assertEquals(-1, n)
                assertTrue(System.currentTimeMillis() - t0 < FamilySocket.READ_DEADLINE_MS + 2_000)
            }
            // and it still answers others
            assertTrue(FamilySocket.ask(f, JSONObject().put("op", "hello")) != null)
        } finally { s.stop() }
    }

    private fun org.json.JSONArray.toList() = (0 until length()).map { getString(it) }

    /** Asked for by name, a program whose page stands in another app's window is told so (docs/FAMILY_UI.md §22), whichever program it is. */
    @Test fun askedForByNameItsPageComesHome() {
        val f = java.nio.file.Files.createTempDirectory("eu-asked").toFile()
        val s = FamilySocket("eutest", file = java.io.File(f, "a.sock")) { op, _ -> if (op == "open") FamilySocket.err("not-a-link") else FamilySocket.ok() }
        val asked = java.util.concurrent.atomic.AtomicInteger()
        SelfWindow.wanted = { asked.incrementAndGet() }
        try {
            for (op in listOf("show", "open", "status", "tab")) s.answer(org.json.JSONObject().put("op", op))
            java.awt.EventQueue.invokeAndWait {}
            org.junit.Assert.assertEquals("show only: the open was refused, the others ask for nothing", 1, asked.get())
        } finally { SelfWindow.wanted = null; f.deleteRecursively() }
    }
}
