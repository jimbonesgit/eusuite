package com.eumeter.keys.desktop

import java.io.File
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
 * Now there is one place that asks, and "cannot ask" is always "no". The asking itself is the family's (eu-desk
 * [com.eumeter.desk.FamilyPeer.ask], which every desktop app's family socket uses): eusafe's doors ask through it,
 * and add what a door of a vault needs on top:
 *  - [own] answers false for a connection it cannot ask about;
 *  - [cannot] makes the check for real once, on a socket of its own (this program connecting to itself must be told it
 *    is this account, and, since 2026-12-25, that it is this very process: [Who]), and says in plain words why not; a door does not start where it cannot ([Bridge.start],
 *    [SshAgent.start], [SecretDoor.start]), and eusafe says so when it starts (Main.kt);
 *  - the packed Java is read when the package is built, and the build fails without the module (build.gradle.kts,
 *    `checkPackedJava`).
 */
internal object Peer {
    /** The account at the other end, by name. (A test puts another answer here; nothing else does.) */
    @Volatile internal var ask: (SocketChannel) -> String = { com.eumeter.desk.FamilyPeer.ask(it) }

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
                    // (and WHICH process connected: this one. A door that cannot tell that binds no answer to its asker, [Who])
                    s.accept().use { c -> ask(c) == System.getProperty("user.name") && Who.of(c)?.pid == ProcessHandle.current().pid() }
                }
            }
        } finally { runCatching { Files.deleteIfExists(at) }; runCatching { Files.deleteIfExists(dir) } }
    }

    /** What a door says when it does not start for this. */
    fun refuse() { cannot()?.let { throw IllegalStateException(it) } }

    /**
     * ONE START FOR ALL THREE DOORS (2026-12-24). The bridge looked at who owns its socket's folder before it
     * listened; the SSH agent and the terminal command set the folder's permissions and did not look. Each door now
     * starts here: it can ask who connects ([refuse]); the folder is made, closed, and then LOOKED AT (this account's
     * own, no other account may enter: eu-desk [com.eumeter.desk.FamilyPeer.closed]), and nothing listens in one
     * that is not; a socket left there is taken away; the new one is this account's alone. [what]: the door in
     * words, for the refusal.
     */
    fun listen(socketPath: java.nio.file.Path, what: String): ServerSocketChannel {
        refuse()
        val dir = socketPath.parent.toFile()
        dir.mkdirs()
        runCatching { Files.setPosixFilePermissions(dir.toPath(), java.nio.file.attribute.PosixFilePermissions.fromString("rwx------")) }
        com.eumeter.desk.FamilyPeer.closed(dir)?.let { why -> throw IllegalStateException("$why: $what stays off") }
        mine(socketPath, what)
        Files.deleteIfExists(socketPath)
        val s = ServerSocketChannel.open(StandardProtocolFamily.UNIX)
        try { s.bind(UnixDomainSocketAddress.of(socketPath)) } catch (e: Throwable) { runCatching { s.close() }; throw e }
        synchronized(doors) { doors[socketPath.toAbsolutePath().normalize().toString()] = s }
        runCatching { Files.setPosixFilePermissions(socketPath, java.nio.file.attribute.PosixFilePermissions.fromString("rw-------")) }
        return s
    }

    /**
     * A DOOR IN USE IS NEVER TAKEN AWAY (2026-12-26, the ninth read's finding 1). A second eusafe's start deleted the first
     * one's socket and listened there itself: the first stayed open and could be reached by nobody. One eusafe runs ([OneEusafe]);
     * and whoever listens here holds a lock beside the socket first, for as long as the process lives (the kernel's, so
     * a dead one holds nothing). It is that lock that says whether the socket is a dead one's leftover, and nothing else does:
     * a program that merely answers there is not asked, and is put aside.
     */
    private fun mine(at: java.nio.file.Path, what: String) = synchronized(doors) {
        val key = at.toAbsolutePath().normalize().toString()
        check(doors[key]?.isOpen != true) { "$what is open here already" }
        if (key !in held) held[key] = com.eumeter.desk.OneCopy.claim("eusafe", File(key + ".lock")) ?: throw IllegalStateException("another eusafe has it: $what stays as it is there")
    }
    private val doors = HashMap<String, ServerSocketChannel>()
    private val held = HashMap<String, com.eumeter.desk.OneCopy.Claim>()

    const val MISSING = "This eusafe was put together without the part that asks the computer who is connecting to it. " +
        "Filling in eubrowser, the SSH agent and the terminal command stay off, so that nothing is let in unchecked. Install eusafe again to put this right."
    const val WRONG = "The computer does not tell eusafe that a program of this account is this account's. " +
        "Filling in eubrowser, the SSH agent and the terminal command stay off, so that nothing is let in unchecked."
}
