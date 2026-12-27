package com.eumeter.desk

import java.io.File
import java.net.StandardProtocolFamily
import java.net.UnixDomainSocketAddress
import java.nio.channels.SocketChannel
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.atomic.AtomicBoolean

/**
 * "CHECK, IF YOU HAVE NOT LATELY": what a family app on the computer says to the update helper as it starts
 * (docs/EUINSTALLER.md, "A nudge from the family"; Jim, 2026-12-27: "apps can even ping euinstaller to check for
 * updates and trigger it if it wasn't for any reason"). The phone's side is eu-seam `EuNudge`.
 *
 * The helper looks once a day by a timer (`eu-updates-fetch.timer`), which waits up to an hour after the computer
 * starts: a computer used for less than that each day may never be looked for. So an app that starts connects to
 * the helper's socket (`eu-updates-nudge.socket`, systemd's) and says nothing. That is all:
 *  - nothing is fetched or read by the app, and nothing is sent: the helper decides from its own times (a look that
 *    went well within the day: nothing; fetching switched off: nothing), and what it then does is the daily look;
 *  - no password can be asked: no program is started by the app, as root or otherwise;
 *  - no helper on this computer (euinstaller is not installed, or is an older one): no socket, and nothing happens.
 *
 * ONLY AN INSTALLED PROGRAM NUDGES ([installed]: it runs from /opt, where the family's packages are): a test, or an
 * app run from its source, never reaches the computer's real helper, which would look on the internet.
 *
 * WHAT IT COSTS. [atStart] is called from [FamilySocket.start], the one place every app passes. It starts one
 * sleeping thread and returns; [DELAY_MS] later: one file's time ([EVERY_MS], kept for all of this person's apps
 * together), then one connection, closed at once.
 */
object DeskNudge {
    /** systemd's socket for the helper's `nudge` (scripts/desktop-updates/eu-updates-nudge.socket). */
    val SOCKET = File("/run/eu-updates-nudge.sock")
    /** This long after the program started: its own start is over by then. */
    const val DELAY_MS = 10_000L
    /** This person's apps nudge no more often than this between them, however many start. */
    const val EVERY_MS = 6 * 60 * 60_000L

    private val started = AtomicBoolean(false)

    /** Where the time of the last nudge is kept: one file for all of this person's apps. */
    fun mark(): File = File(XdgPaths.state, "eu/nudged")

    /** From [FamilySocket.start]. Returns at once. */
    fun atStart() {
        if (!installed() || !started.compareAndSet(false, true)) return
        later(DELAY_MS) { nudge(SOCKET, mark()) }
    }

    /** Is this an installed program of the family ([exe]: the file this process runs, as the kernel names it)? */
    fun installed(exe: String? = runCatching { Files.readSymbolicLink(Path.of("/proc/self/exe")).toString() }.getOrNull()): Boolean =
        exe != null && exe.startsWith("/opt/eu")

    /** Is it time to nudge again? [last]: when one of this person's apps last did (0: never; a time ahead of [now] counts for nothing). */
    fun due(now: Long, last: Long): Boolean = last !in 1..now || now - last >= EVERY_MS

    /** [work] on a thread of its own, [delayMs] from now; the caller goes on at once. Nothing [work] throws reaches anyone. */
    fun later(delayMs: Long, work: () -> Unit): Thread = Thread({
        runCatching { if (delayMs > 0) Thread.sleep(delayMs); work() }
    }, "eu-nudge").apply { isDaemon = true; priority = Thread.MIN_PRIORITY; start() }

    /** The nudge itself: a connection to [socket] that says nothing. True when one was made. Blocking. */
    fun nudge(socket: File, mark: File, now: Long = System.currentTimeMillis()): Boolean {
        // no helper here: nothing is kept, said or tried
        if (!socket.exists()) return false
        if (!due(now, mark.lastModified())) return false
        runCatching { mark.parentFile?.mkdirs(); if (!mark.exists()) mark.createNewFile(); mark.setLastModified(now) }
        return runCatching {
            SocketChannel.open(StandardProtocolFamily.UNIX).use { it.connect(UnixDomainSocketAddress.of(socket.toPath())) }
        }.getOrDefault(false)
    }
}
