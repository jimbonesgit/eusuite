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
