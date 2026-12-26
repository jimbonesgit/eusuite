package com.eumeter.keys.desktop

import com.eumeter.keys.core.SshWire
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
import java.io.File
import java.net.StandardProtocolFamily
import java.net.UnixDomainSocketAddress
import java.nio.ByteBuffer
import java.nio.channels.SocketChannel
import java.nio.file.Files
import java.nio.file.Path

/**
 * WHO CONNECTS IS ASKED OF THE KERNEL, AND "CANNOT ASK" IS NEVER "YES" (docs/EUSAFE.md §14.35, 2026-12-24). Every
 * installed eusafe until that date was packed with a Java that could not ask; the browser's bridge and the SSH agent
 * took that for yes and said nothing. Here the three doors are run on their real sockets, in folders of the test's
 * own, with a Java that cannot ask stood in for by [Peer.ask].
 */
class PeerTest {
    @get:Rule val tmp = TemporaryFolder()
    private val real = Peer.ask
    private lateinit var model: LockModel
    private val stops = ArrayList<() -> Unit>()

    @After fun end() { Peer.ask = real; Peer.again(); stops.forEach { runCatching(it) }; if (::model.isInitialized) model.closeNow() }

    private fun doors(): Triple<Bridge, SshAgent, SecretDoor> {
        model = LockModel(DesktopPlatform(tmp.newFolder("config"), tmp.newFolder("data")), CoroutineScope(SupervisorJob() + Dispatchers.Default)).also { it.start() }
        val run = tmp.newFolder("run")
        val b = Bridge(model, tmp.newFolder("bridge"), File(run, "eusafe/agent.sock").toPath(), raise = {})
        val a = SshAgent(model, File(run, "eusafe/ssh.sock").toPath()).also { it.unlockMs = 300; it.askMs = 300 }
        val d = SecretDoor(model, File(run, "eusafe/cli.sock").toPath()).also { it.unlockMs = 300; it.askMs = 300 }
        stops += { b.stop() }; stops += { a.stop() }; stops += { d.stop() }
        return Triple(b, a, d)
    }

    /** Something came back before the connection was closed. */
    private fun answers(at: Path, bytes: ByteArray): Boolean = SocketChannel.open(StandardProtocolFamily.UNIX).use { c ->
        c.connect(UnixDomainSocketAddress.of(at))
        runCatching { c.write(ByteBuffer.wrap(bytes)) }
        runCatching { c.read(ByteBuffer.allocate(64)) }.getOrDefault(-1) > 0
    }
    private val hello = "{\"op\":\"hello\"}\n".toByteArray()
    private val list = SshWire.Writer().u32(1).raw(byteArrayOf(11)).done()      // SSH_AGENTC_REQUEST_IDENTITIES
    private val get = "{\"get\":\"nothing\"}\n".toByteArray()

    /**
     * 2026-12-24: the browser's "Allow this browser?" named only the programs it could see, so a connection held by a
     * program this account cannot see passed as the real eubrowser beside it. One rule for the three doors now.
     */
    @Test fun anAskerTheComputerCannotSeeIsNeverNamedAsAnother() {
        val sock = "/run/user/1000/eusafe/agent.sock"
        val exe = { pid: String -> if (pid == "77") "/opt/eubrowser/eubrowser" else if (pid == "88") "/tmp/other" else null }
        fun server(n: Int, peer: Int) = "u_str ESTAB 0      0      $sock $n            * $peer   users:((\"java\",pid=9,fd=41))"
        fun client(n: Int, peer: Int, users: String) = "u_str ESTAB 0      0      * $n            * $peer   $users".trimEnd()
        val browser = client(5001, 4001, "users:((\"eubrowser\",pid=77,fd=12))")
        // one connection, its other end seen: named
        assertEquals("/opt/eubrowser/eubrowser (process 77)", Peers.named(listOf(server(4001, 5001), browser), sock, exe))
        // two, both seen: both named
        assertEquals("/opt/eubrowser/eubrowser (process 77)\n/tmp/other (process 88)",
            Peers.named(listOf(server(4001, 5001), browser, server(4002, 5002), client(5002, 4002, "users:((\"other\",pid=88,fd=3))")), sock, exe))
        // two, and the other end of one names no process: nobody is named (it was: only eubrowser)
        assertNull(Peers.named(listOf(server(4001, 5001), browser, server(4002, 5002), client(5002, 4002, "")), sock, exe))
        // two, and the other end of one is not in the table at all: nobody is named
        assertNull(Peers.named(listOf(server(4001, 5001), browser, server(4002, 5002)), sock, exe))
        // alone and unseen: nobody
        assertNull(Peers.named(listOf(server(4002, 5002), client(5002, 4002, "")), sock, exe))
        // a process whose file cannot be read is said as that, never left out
        assertEquals("a program whose file could not be read (process 99)", Peers.named(listOf(server(4003, 5003), client(5003, 4003, "users:((\"x\",pid=99,fd=3))")), sock, exe))
        // nobody connected, another socket's connections: nothing
        assertNull(Peers.named(listOf(server(4001, 5001).replace(sock, "/run/user/1000/eusafe/ssh.sock"), browser), sock, exe))
        // and the bridge asks through the same rule (it had a copy of its own without it)
        val (b, _, _) = doors()
        b.update { it.copy(enabled = true) }; b.start()
        SocketChannel.open(StandardProtocolFamily.UNIX).use { c ->
            c.connect(UnixDomainSocketAddress.of(b.socketPath))
            val me = b.peers()
            // (where this machine's ss can be run: this very process, by its own number; where it cannot: nobody)
            if (me != null) assertTrue(me, "(process ${ProcessHandle.current().pid()})" in me)
        }
    }

    /**
     * Finding 2 of the fourth read: the list was cut at four without a word (four well-known programs holding the
     * socket hid a fifth), and a file's name was shown as its owner wrote it, line breaks and all.
     */
    @Test fun everyHolderIsNamedOrCountedAndAFilesNameIsCleaned() {
        val sock = "/run/user/1000/eusafe/agent.sock"
        fun server(n: Int, peer: Int) = "u_str ESTAB 0 0 $sock $n * $peer users:((\"eusafe\",pid=10,fd=9))"
        fun client(n: Int, peer: Int, who: String) = "u_str ESTAB 0 0 * $n * $peer $who"
        fun holders(count: Int) = (1..count).flatMap { i -> listOf(server(4000 + i, 5000 + i), client(5000 + i, 4000 + i, "users:((\"p$i\",pid=${100 + i},fd=3))")) }
        val exe = { pid: String -> "/usr/bin/p$pid" }
        assertEquals((101..104).joinToString("\n") { "/usr/bin/p$it (process $it)" }, Peers.named(holders(4), sock, exe))
        val five = Peers.named(holders(5), sock, exe)!!
        assertEquals((101..104).map { "/usr/bin/p$it (process $it)" } + "and 1 more program, not named here", five.lines())
        assertEquals("and 5 more programs, not named here", Peers.named(holders(9), sock, exe)!!.lines().last())
        // several, or more than are named, is never one program: nothing is ticked or remembered for it
        assertNull(Peers.one(five)); assertNull(Peers.one(Peers.named(holders(2), sock, exe)))
        assertEquals("/usr/bin/p101" to "101", Peers.one(Peers.named(holders(1), sock, exe)))
        // one connection held by several processes at once (a handed-on socket): each is named
        val shared = listOf(server(4001, 5001), client(5001, 4001, "users:((\"a\",pid=7,fd=3),(\"b\",pid=8,fd=3))"))
        assertEquals("/usr/bin/p7 (process 7)\n/usr/bin/p8 (process 8)", Peers.named(shared, sock, exe))

        // a file's name with a line break made to look like a second, well-known program, and signs that turn text round
        val forged = Peers.named(holders(1), sock) { "/tmp/x (process 1)\n/usr/bin/ssh\u202E" }!!
        assertEquals("one line", 1, forged.lines().size)
        assertFalse(forged.contains('\u202E'))
        assertTrue(forged, forged.endsWith("(process 101; its file's name holds signs that are not shown)"))
        assertNull("and it is not a file a person could check: nothing is ticked for it", Peers.one(forged))
        assertEquals("/usr/bin/ssh (process 5)", Peers.line("/usr/bin/ssh", "5"))
        assertTrue(Peers.line("/a/" + "b".repeat(500), "5").length < 280)
    }

    /**
     * Finding 10 of the fourth read: the bridge looked at who owns its socket's folder before listening; the SSH agent
     * and the terminal command did not. One start for all three: in a folder that is another account's, or open to
     * others, none listens, and each says which door stays off.
     */
    @Test fun noDoorListensInAFolderThatIsNotThisAccountsAlone() {
        val was = com.eumeter.desk.FamilyPeer.looks
        try {
            val (b, a, d) = doors()
            for (why in listOf("belongs to another account", "is open to other accounts")) {
                com.eumeter.desk.FamilyPeer.looks = { dir -> "the folder ${dir.path} $why" }
                for ((name, start, at) in listOf(Triple("filling in eubrowser", { b.start() }, b.socketPath), Triple("the SSH agent", { a.start() }, a.socketPath), Triple("the terminal command", { d.start() }, d.socketPath))) {
                    val e = runCatching(start).exceptionOrNull()
                    assertTrue("$name: ${e?.message}", e is IllegalStateException && e.message!!.endsWith("$why: $name stays off"))
                    assertFalse("$name: nothing listens", Files.exists(at))
                }
            }
            assertFalse(a.running); assertFalse(d.running)
            // the real look, at a folder really left open to others: refused too
            com.eumeter.desk.FamilyPeer.looks = was
            val open = tmp.newFolder("open-run")
            val at = File(open, "door/s.sock").toPath()
            Files.createDirectories(at.parent)
            // (the start closes the folder itself; one it cannot close is what is refused: here the look is made to see it as it was)
            com.eumeter.desk.FamilyPeer.looks = { dir -> Files.setPosixFilePermissions(dir.toPath(), java.nio.file.attribute.PosixFilePermissions.fromString("rwxr-xr-x")); was(dir) }
            val e = runCatching { Peer.listen(at, "a door") }.exceptionOrNull()
            assertTrue(e?.message, e?.message!!.endsWith("is open to other accounts: a door stays off")); assertFalse(Files.exists(at))
            com.eumeter.desk.FamilyPeer.looks = was
            val one = Peer.listen(at, "a door")
            // a door in use is never taken away, and closed it opens again (the ninth read's finding 1)
            val ino = Files.getAttribute(at, "unix:ino")
            assertEquals("a door is open here already", runCatching { Peer.listen(at, "a door") }.exceptionOrNull()?.message); assertEquals(ino, Files.getAttribute(at, "unix:ino")); assertTrue(one.isOpen)
            one.close(); Peer.listen(at, "a door").close()
            assertEquals("rwx------", java.nio.file.attribute.PosixFilePermissions.toString(Files.getPosixFilePermissions(at.parent)))
        } finally { com.eumeter.desk.FamilyPeer.looks = was }
    }

    /**
     * Finding 6 of the fourth read: a browser's "show" (no token needed), the family socket's "show" and "open", and a
     * second start of eusafe put an OPEN vault on the screen at a moment of another program's choosing.
     */
    @Test fun aWindowAskedForFromOutsideWhileOutOfSightComesUpLocked() {
        model = LockModel(DesktopPlatform(tmp.newFolder("config"), tmp.newFolder("data")), CoroutineScope(SupervisorJob() + Dispatchers.Default)).also { it.start() }
        fun waitFor(what: String, cond: () -> Boolean) { val until = System.currentTimeMillis() + 20_000; while (!cond()) { check(System.currentTimeMillis() < until) { what }; Thread.sleep(10) } }
        waitFor("welcome") { model.screen == LockModel.Screen.Welcome }
        // nothing set up: nothing to lock, nothing happens
        SafeStay.askedFor(model, showing = false); assertEquals(LockModel.Screen.Welcome, model.screen)
        model.begin(null)
        val p = (model.screen as LockModel.Screen.Start).phrase
        model.establish(p, tmp.newFolder("Sync").path, "Sync")
        waitFor("quick") { model.screen is LockModel.Screen.Quick }
        model.enrolQuick(p, "computer pass".toCharArray())
        waitFor("open") { model.screen == LockModel.Screen.Open }
        // showing: it only comes forward, as it is
        SafeStay.askedFor(model, showing = true)
        assertEquals(LockModel.Screen.Open, model.screen); assertTrue(model.keyHeld)
        // out of sight (put away to the tray, or down in the bar): locked first, and it says why
        SafeStay.askedFor(model, showing = false)
        waitFor("locked") { model.screen == LockModel.Screen.Locked && !model.keyHeld }
        assertNull(model.openState())
        // every way in from outside goes through it: the bridge's "show", the family socket's "show" and "open"
        val main = File("src/main/kotlin/com/eumeter/keys/desktop/Main.kt").readText()
        assertEquals("show (bridge), show and open (family socket), Open in the tray pressed by another program", 4, Regex("SafeStay\\.askedFor\\(model, showing = visible && !minimized\\)").findAll(main).count())
        // and quick find asked for over the family socket (the key's command, which any program can run): 2026-12-25
        assertTrue("find", "if (op == \"find\") { SafeStay.askedFor(model, showing = (visible && !minimized) || finding); findWanted = true" in main)
        assertTrue("the tray's Open from outside", "onOpenOutside = { javax.swing.SwingUtilities.invokeLater { SafeStay.askedFor(model, showing = visible && !minimized)" in main)
        assertFalse("no way in from outside shows the window without it", Regex("\"show\"\\) \\{ awayAfter").containsMatchIn(main))
    }

    @Test fun thisJavaCanAskAndTheDoorsAnswerThisAccount() {
        assertNull("the Java the tests run on can ask who connects", Peer.cannot())
        val (b, a, d) = doors()
        b.start(); a.start(); d.start()
        assertTrue("the bridge answers this account", answers(b.socketPath, hello))
        assertTrue("the agent answers this account", answers(a.socketPath, list))
        assertTrue("the terminal's door answers this account", answers(d.socketPath, get))
    }

    @Test fun aJavaThatCannotAskStartsNoDoorAndSaysWhy() {
        Peer.ask = { throw NoClassDefFoundError("jdk/net/ExtendedSocketOptions") }; Peer.again()
        assertEquals(Peer.MISSING, Peer.cannot())
        val (b, a, d) = doors()
        for ((name, start, at) in listOf(Triple("the bridge", { b.start() }, b.socketPath), Triple("the agent", { a.start() }, a.socketPath), Triple("the terminal's door", { d.start() }, d.socketPath))) {
            val e = runCatching(start).exceptionOrNull()
            assertEquals("$name does not start, and says why in words for the person", Peer.MISSING, e?.message)
            assertFalse("$name: nothing listens", Files.exists(at))
        }
        assertFalse(a.running); assertFalse(d.running)
    }

    @Test fun aComputerThatSaysAnotherAccountStartsNoDoor() {
        Peer.ask = { "somebody-else" }; Peer.again()
        assertEquals(Peer.WRONG, Peer.cannot())
        val (b, _, _) = doors()
        assertEquals(Peer.WRONG, runCatching { b.start() }.exceptionOrNull()?.message)
    }

    @Test fun aConnectionThatCannotBeAskedAboutIsShutWithoutAnAnswer() {
        val (b, a, d) = doors()
        b.start(); a.start(); d.start()
        // (the doors run; from here on the question fails, as it did for every connection in a Java packed without it)
        for (broken in listOf<(SocketChannel) -> String>({ throw NoClassDefFoundError("jdk/net/ExtendedSocketOptions") }, { throw UnsupportedOperationException("'SO_PEERCRED' not supported") }, { "somebody-else" })) {
            Peer.ask = broken
            assertFalse("the bridge says nothing to a connection it cannot ask about", answers(b.socketPath, hello))
            assertFalse("nor the agent", answers(a.socketPath, list))
            assertFalse("nor the terminal's door", answers(d.socketPath, get))
        }
        Peer.ask = real
        assertTrue("and answers again once it can ask", answers(b.socketPath, hello))
    }
}
