package com.eumeter.desk

import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.net.StandardProtocolFamily
import java.net.UnixDomainSocketAddress
import java.nio.ByteBuffer
import java.nio.channels.ServerSocketChannel
import java.nio.channels.SocketChannel
import java.nio.file.Files
import java.nio.file.attribute.PosixFilePermissions

/**
 * The family socket asks the kernel who is at the other end, as listener and as asker, and looks at the folder it
 * stands in; where either cannot be asked the answer is no (2026-12-24, FamilyPeer). Made-up apps in temp folders.
 */
class FamilyPeerTest {
    @get:Rule val tmp = TemporaryFolder()
    private val ask0 = FamilyPeer.ask
    private val looks0 = FamilyPeer.looks
    @After fun back() { FamilyPeer.ask = ask0; FamilyPeer.looks = looks0 }

    private fun perms(f: File, p: String) { Files.setPosixFilePermissions(f.toPath(), PosixFilePermissions.fromString(p)) }
    private val hello get() = JSONObject().put("op", "hello")

    @Test fun aFolderIsClosedOnlyWhenItIsThisAccountsAndNobodyElseCanEnter() {
        val d = tmp.newFolder("eu")
        perms(d, "rwx------"); assertNull(FamilyPeer.closed(d))
        for (open in listOf("rwxr-x---", "rwx--x---", "rwx---r-x", "rwx-----x", "rwxrwxrwx")) {
            perms(d, open); assertTrue(open, FamilyPeer.closed(d)!!.contains("open to other accounts"))
        }
        // a folder that cannot be looked at is not taken for closed
        assertTrue(FamilyPeer.closed(File(tmp.root, "not-there"))!!.contains("cannot be looked at"))
        // (a folder of another account: the system's own top folder is root's on every Linux)
        if (System.getProperty("user.name") != "root") assertTrue(FamilyPeer.closed(File("/"))!!.contains("belongs to another account"))
    }

    @Test fun inAFolderThatIsNotClosedNothingListensAndItIsSaid() {
        val f = File(tmp.newFolder("eu"), "eutest.sock")
        FamilyPeer.looks = { "the folder ${it.path} belongs to another account" }
        val err = java.io.ByteArrayOutputStream(); val old = System.err
        System.setErr(java.io.PrintStream(err, true))
        val s = FamilySocket("eutest-shut", file = f) { _, _ -> FamilySocket.ok() }
        try {
            assertTrue("the app still runs", s.start())
            assertFalse("nothing listens", s.running); assertFalse(f.exists())
        } finally { System.setErr(old); s.stop() }
        assertTrue(err.toString(), "eutest-shut's door stays shut" in err.toString() && "belongs to another account" in err.toString())
    }

    /** The listener: a connection from another account, or one the kernel cannot be asked about, gets no answer at all. */
    @Test fun theListenerAnswersOnlyThisAccount() {
        val f = File(tmp.newFolder("eu"), "eutest.sock")
        var asked = 0
        val s = FamilySocket("eutest", file = f) { _, _ -> asked++; FamilySocket.ok() }
        assertTrue(s.start())
        fun raw(): String? = SocketChannel.open(StandardProtocolFamily.UNIX).use { c ->
            c.connect(UnixDomainSocketAddress.of(f.toPath()))
            runCatching { c.write(ByteBuffer.wrap("{\"op\":\"status\"}\n".toByteArray())) }
            val buf = ByteBuffer.allocate(4096)
            val n = runCatching { c.read(buf) }.getOrDefault(-1)
            if (n <= 0) null else String(buf.array(), 0, n)
        }
        try {
            assertNotNull("this account is answered (the kernel itself is asked here)", raw())
            assertEquals(1, asked)
            FamilyPeer.ask = { "somebody-else" }
            assertNull("another account", raw())
            FamilyPeer.ask = { throw UnsupportedOperationException("no jdk.net") }
            assertNull("cannot be asked", raw())
            FamilyPeer.ask = { throw NoClassDefFoundError("jdk/net/ExtendedSocketOptions") }
            assertNull("the part of Java that asks is missing", raw())
            assertEquals("the handler never saw them", 1, asked)
        } finally { s.stop() }
    }

    /** The asker: a socket of the app's name held by another account is sent nothing, and what it says is not read. */
    @Test fun theAskerSendsNothingToAnAnswererItCannotVouchFor() {
        val f = File(tmp.newFolder("eu"), "eusafe.sock")
        val got = java.util.concurrent.CopyOnWriteArrayList<String>()
        val server = ServerSocketChannel.open(StandardProtocolFamily.UNIX).bind(UnixDomainSocketAddress.of(f.toPath()))
        val t = Thread {
            while (server.isOpen) {
                val c = runCatching { server.accept() }.getOrNull() ?: break
                c.use {
                    runCatching { it.write(ByteBuffer.wrap("{\"ok\":true,\"did\":\"locked\"}\n".toByteArray())) }
                    val buf = ByteBuffer.allocate(4096)
                    val n = runCatching { it.read(buf) }.getOrDefault(-1)
                    if (n > 0) got += String(buf.array(), 0, n)
                }
            }
        }.apply { isDaemon = true; start() }
        try {
            val key = JSONObject().put("op", "carry.key").put("key", "a made-up key")
            assertEquals("this account's answerer is read", "locked", FamilySocket.ask(f, key)!!.getString("did"))
            // (it answers before it reads: on a busy machine the asker is back first)
            for (i in 1..200) { if (got.size == 1) break; Thread.sleep(10) }
            assertEquals(1, got.size)
            for (who in listOf<(SocketChannel) -> String>({ "somebody-else" }, { throw UnsupportedOperationException() }, { throw NoClassDefFoundError() })) {
                FamilyPeer.ask = who
                assertNull(FamilySocket.ask(f, key))
                assertNull(FamilySocket.ask(f, hello))
            }
            Thread.sleep(200)
            assertEquals("nothing was sent to it: $got", 1, got.size)
        } finally { server.close(); t.join(2_000) }
    }

    /** Without XDG_RUNTIME_DIR: the system's own folder for this account where it is closed, else one in the home; never the shared temp folder. */
    @Test fun withoutARuntimeFolderTheSocketsGoWhereOnlyThisAccountCanBe() {
        val home = tmp.newFolder("home"); val run = tmp.newFolder("run")
        val uid = Files.getAttribute(home.toPath(), "unix:uid") as Int
        val inHome = File(home, ".cache/eu-runtime")
        assertEquals("no system folder", inHome, XdgPaths.fallbackRuntime(home.path, run))
        val mine = File(run, uid.toString()).also { it.mkdirs() }
        perms(mine, "rwx------"); assertEquals(mine, XdgPaths.fallbackRuntime(home.path, run))
        perms(mine, "rwxr-xr-x"); assertEquals("open to others: not used", inHome, XdgPaths.fallbackRuntime(home.path, run))
        FamilyPeer.looks = { "belongs to another account" }
        perms(mine, "rwx------"); assertEquals("another account's: not used", inHome, XdgPaths.fallbackRuntime(home.path, run))
        FamilyPeer.looks = looks0
        // the real answer, whatever this machine is: never under the shared temp folder by the account's name
        assertFalse(XdgPaths.fallbackRuntime(home.path).path.startsWith("/tmp/eu-"))
    }
}
