package com.eumeter.keys.desktop

import java.net.StandardProtocolFamily
import java.net.UnixDomainSocketAddress
import java.nio.channels.ServerSocketChannel
import java.nio.channels.SocketChannel
import java.nio.file.Files

/**
 * WHO IS AT THE OTHER END OF A SOCKET, ASKED OF THE KERNEL, AND NEVER SKIPPED (2026-12-24).
 *
 * eusafe's three doors on the computer (the browser's bridge, the SSH agent, the terminal command) let in only a
 * program that runs as this account. The folder's permissions say so once; the kernel's own answer (SO_PEERCRED) says
 * it a second time, for each connection. Until this date every installed eusafe was packed with a Java that could not
 * ask (module jdk.net was not in it), and the bridge and the agent took "cannot ask" for "yes": they ran on the
 * folder's permissions alone, and nothing said so. The terminal command took it for "no" and let nobody in, which is
 * how it was found.
 *
 * Now there is one place that asks, and "cannot ask" is always "no":
 *  - [own] answers false for a connection it cannot ask about;
 *  - [cannot] makes the check for real once, on a socket of its own (this program connecting to itself must be told it
 *    is this account), and says in plain words why not; a door does not start where it cannot ([Bridge.start],
 *    [SshAgent.start], [SecretDoor.start]), and eusafe says so when it starts (Main.kt);
 *  - the packed Java is read when the package is built, and the build fails without the module (build.gradle.kts,
 *    `checkPackedJava`).
 */
internal object Peer {
    /** The account at the other end, by name. (A test puts another answer here; nothing else does.) */
    @Volatile internal var ask: (SocketChannel) -> String = { it.getOption(jdk.net.ExtendedSocketOptions.SO_PEERCRED).user.name }

    /** The other end runs as this account. Where that cannot be asked: no. */
    fun own(c: SocketChannel): Boolean = try { ask(c) == System.getProperty("user.name") } catch (_: Throwable) { false }

    private var checked: Pair<Boolean, String?>? = null

    /**
     * Null: this eusafe can ask the computer who connects, seen on a connection of its own. Otherwise why not, in
     * words for the person. Made once; [again] makes it afresh (tests).
     */
    @Synchronized fun cannot(): String? {
        checked?.let { return it.second }
        val why = try { if (selfCheck()) null else WRONG } catch (e: Throwable) { MISSING }
        checked = true to why
        return why
    }
    @Synchronized internal fun again() { checked = null }

    /** A socket in a folder of its own, this program connecting to it: the kernel must say it is this account. */
    private fun selfCheck(): Boolean {
        val dir = Files.createTempDirectory("eusafe-who")
        val at = dir.resolve("s")
        try {
            return ServerSocketChannel.open(StandardProtocolFamily.UNIX).use { s ->
                s.bind(UnixDomainSocketAddress.of(at))
                SocketChannel.open(StandardProtocolFamily.UNIX).use { out ->
                    out.connect(UnixDomainSocketAddress.of(at))
                    s.accept().use { c -> ask(c) == System.getProperty("user.name") }
                }
            }
        } finally { runCatching { Files.deleteIfExists(at) }; runCatching { Files.deleteIfExists(dir) } }
    }

    /** What a door says when it does not start for this. */
    fun refuse() { cannot()?.let { throw IllegalStateException(it) } }

    const val MISSING = "This eusafe was put together without the part that asks the computer who is connecting to it. " +
        "Filling in eubrowser, the SSH agent and the terminal command stay off, so that nothing is let in unchecked. Install eusafe again to put this right."
    const val WRONG = "The computer does not tell eusafe that a program of this account is this account's. " +
        "Filling in eubrowser, the SSH agent and the terminal command stay off, so that nothing is let in unchecked."
}
