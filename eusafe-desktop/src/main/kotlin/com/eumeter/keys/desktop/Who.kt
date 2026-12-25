package com.eumeter.keys.desktop

import com.eumeter.desk.FamilyProgram
import com.eumeter.desk.FamilyProgram.Place
import java.nio.channels.SocketChannel

/**
 * THE ONE PROGRAM AT THE OTHER END OF ONE CONNECTION, AND WHETHER IT IS STILL THAT PROGRAM (2026-12-25, the fifth
 * read's finding 4; docs/EUSAFE.md §14.49).
 *
 * Until this date a door knew of a connection only that it came from this account ([Peer.own]). Who exactly was
 * asked of `ss`, which lists every program connected to the socket at that moment, slowly, and only for the words of
 * a question; and what a question named was read once. So:
 *  - a browser's token was the whole proof: any program of the account that read it out of the browser's settings
 *    was answered with passwords, no question raised;
 *  - a program could ask to be allowed and then turn into another (exec keeps the process and its connection), and
 *    the question named the other;
 *  - a yes given to what a question named went to whatever the process had become by then.
 *
 * Now the kernel is asked, per connection, which process made it (SO_PEERCRED's process number, which the Java
 * library leaves out: read here through the C library), and a [Who] holds that process's number, the moment it
 * started and the file it runs, all three the kernel's. A process number can be given to another process later, a
 * start time cannot be the same again, so number and start together are one process for good; that is what a held
 * pidfd would say, without holding anything. [still]: the same process still runs the same file. Each door reads a
 * [Who] when a request arrives, names it in its question, and gives nothing unless it is [still] so after the yes.
 * The browser's door also keeps the file with what the person allowed, and a token counts only from that file
 * ([Bridge]).
 *
 * BY THE FILE, NOT BY ITS NAME (2026-12-25, the seventh read's finding 4). What a process runs was read as a path and
 * compared as text, and a program can have any path read there: it makes mounts of its own and binds itself over
 * /opt/eubrowser. A [Who] now carries which file it is (device and inode) and whether the process lives in the same
 * mounts as eusafe, and counts as "the program at that place" only where all of it agrees ([runs]). How, and why that
 * is not fooled the same way, is eu-desk's [FamilyProgram], which the tray asks too.
 *
 * WHAT THIS DOES NOT DO. A file is all the kernel says of a process: the same file started by something else, or
 * with something loaded into it (LD_PRELOAD), or driven from outside (a debugger, where the system allows it), is
 * that file here too. And a program that keeps the connection it was given by another (passed over a socket) is
 * not the one that made it; nor is one that connects, hands the connection to a second process of its own, and then
 * becomes the browser itself (docs/EUSAFE.md §14.50, "Not closed").
 */
class Who(private val seen: FamilyProgram.Seen) {
    /** (the tests: a program under a name, with no file of its own unless one is given) */
    internal constructor(pid: Long, started: String?, exe: String?, file: String? = null, place: Place = Place.HERE) : this(FamilyProgram.Seen(pid, started, exe, file, place))

    val pid: Long get() = seen.pid
    val started: String? get() = seen.started
    val exe: String? get() = seen.exe
    /** It lives in mounts or an account space of its own (a Flatpak, a Snap, a container, or one made to deceive): what it is called there says nothing here. */
    val apart: Boolean get() = seen.place == Place.ELSEWHERE

    /** As a question shows it: the file (cleaned) and the process number ([Peers.line]). A name from somewhere else is never shown as if it were a file here. */
    val line: String get() = if (apart) Peers.elsewhere(exe, pid.toString()) else Peers.line(exe, pid.toString())

    /** It runs the very file that stands at [path] on this computer ([FamilyProgram.Seen.runs]): by the file, not by a name. */
    fun runs(path: String): Boolean = if (this === INSIDE) path.isEmpty() else started != null && path.isNotEmpty() && seen.runs(path)
    /** Its name is no arranged one: the file at that place is what it runs. */
    val named: Boolean get() = this === INSIDE || exe?.let(::runs) == true
    /** The file it was started from is no longer at its place: replaced (an update) or deleted since. (The kernel writes " (deleted)" after its name.) */
    val replaced: String? get() = exe?.takeIf { !apart && it.endsWith(GONE) }?.removeSuffix(GONE)

    /** The same process, running the same file, now. A call from inside this program ([INSIDE]) always is. */
    fun still(): Boolean = this === INSIDE || seen.same(look(pid).seen)

    companion object {
        /** A request made inside this program, not through a door (the tests, and eusafe's own pages). */
        val INSIDE = Who(-1, "", "")

        /** The process that made [c], asked of the kernel. (A test puts another answer here; nothing else does.) */
        @Volatile internal var pidOf: (SocketChannel) -> Long? = ::kernelPid

        /** What the kernel says of process [pid] now. (A test puts another answer here.) */
        @Volatile internal var look: (Long) -> Who = { pid -> Who(FamilyProgram.look(pid)) }

        /** Who made [c]; null where that cannot be asked, or the process is gone. */
        fun of(c: SocketChannel): Who? = runCatching { pidOf(c) }.getOrNull()?.takeIf { it > 0 }?.let { look(it) }?.takeIf { it.started != null }

        private const val GONE = " (deleted)"
        /** What a door says to the person of an asker that is [apart]. */
        const val APART = "It runs in a sandbox or container of its own (a Flatpak, a Snap, or one another program made), where any name can be given to any program, " +
            "so eusafe cannot tell which program it is. It was given nothing."

        private const val SOL_SOCKET = 1
        private const val SO_PEERCRED = 17

        /**
         * getsockopt(SO_PEERCRED): the process, account and group that made the connection, as they were when it was
         * made. The channel's file number is the Java library's own field (`--add-opens java.base/sun.nio.ch`, among
         * the launcher's flags, which the build checks: [Harden.FLAGS]).
         */
        private fun kernelPid(c: SocketChannel): Long? {
            val fd = FD.getInt(c)
            val cred = com.sun.jna.Memory(12)
            val len = com.sun.jna.ptr.IntByReference(12)
            val r = com.sun.jna.Function.getFunction("c", "getsockopt").invokeInt(arrayOf<Any>(fd, SOL_SOCKET, SO_PEERCRED, cred, len))
            return if (r == 0 && len.value >= 12) cred.getInt(0).toLong() else null
        }
        private val FD by lazy { Class.forName("sun.nio.ch.SocketChannelImpl").getDeclaredField("fdVal").apply { isAccessible = true } }
    }
}
