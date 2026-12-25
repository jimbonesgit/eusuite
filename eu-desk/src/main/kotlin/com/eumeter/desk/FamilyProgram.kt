package com.eumeter.desk

import java.nio.file.Files
import java.nio.file.Path

/**
 * WHICH PROGRAM A PROCESS RUNS, IN A WAY THAT A NAME CANNOT ANSWER (2026-12-25, the seventh read's finding 4;
 * docs/EUSAFE.md §14.50). One place for every door that must know: eusafe's three ([com.eumeter.keys.desktop.Who] in
 * eusafe-desktop), the tray's "who pressed" ([FamilyTray.pressedByTray]); eubrowser's layer asks the same three
 * questions in its own language (EulockFill.sys.mjs `listener`).
 *
 * WHAT WAS WRONG. `/proc/<pid>/exe` was read as a link and its text compared. That text is made for the reader from
 * the mounts the process itself lives in, and any program of the account may give itself mounts of its own (`unshare
 * -Urm`, no administrator): it binds its own file over the path of a well-known program, starts that path, and the
 * link says "/usr/bin/plasmashell" of a Python.
 *
 * WHAT IS ASKED INSTEAD, all of the kernel:
 *  - [Seen.file]: device and inode of what the process RUNS. `stat` of `/proc/<pid>/exe` does not walk the text of
 *    the link: the kernel goes straight to the file the process was started from. The other side of the comparison,
 *    the file that should be there ([idOf]), is found by walking its path in THIS program's own mounts, which the
 *    other cannot touch. So a file bound over a path in there is compared with the real file at that path out here,
 *    and the numbers differ ([runs]);
 *  - [Seen.place]: whether the process lives in the same mount and user namespace as this program. The numbers are
 *    the kernel's (`/proc/<pid>/ns/mnt`, `ns/user`) and cannot be ours while we live. It is needed BESIDE the inode,
 *    not instead of it: inside a user namespace of its own a program is its own administrator, and an administrator
 *    may also change which file the kernel holds as "what it runs" (`prctl(PR_SET_MM_EXE_FILE)`), to the real one.
 *    So nothing said of a process that lives elsewhere is believed;
 *  - [Seen.started]: with the number, one process for good; read before and after the rest, so that all of it is of
 *    one process.
 *
 * A Flatpak, a Snap (all but the "classic" ones) and a container live in namespaces of their own by design: they are
 * [Place.ELSEWHERE], and are told so, never taken for the program they are called in there.
 *
 * WHAT IT CANNOT SAY: the right file with something loaded into it (LD_PRELOAD), driven by a debugger, or started by
 * someone else for their own ends is still that file; and a program that made a connection and then became the right
 * one, leaving the connection with a second process, is the right one from then on. docs/EUSAFE.md §14.50, "Not closed".
 */
object FamilyProgram {
    enum class Place {
        /** The same mounts and the same account space as this program. */
        HERE,
        /** A mount or user namespace of its own: a sandbox, a container, or one made to deceive. */
        ELSEWHERE,
        /** The kernel does not let this account look (or the process is gone). */
        UNKNOWN,
    }

    /** What the kernel says of one process at one moment. [exe]: the name of its file, for showing; [file]: which file that is, "device:inode". */
    class Seen(val pid: Long, val started: String?, val exe: String?, val file: String?, val place: Place) {
        /** It lives here and runs the very file that stands at [path] here. The name must be that too (a second name of the same file is not it). */
        fun runs(path: String): Boolean = place == Place.HERE && exe == path && file != null && file == idOf(path)
        /** [exe] is no arranged name: the file at that place here is the one it runs. False where the file was replaced since it started. */
        val named: Boolean get() = exe != null && runs(exe)
        /** Another look at the same process: the same one, still running the same file, still where it was. */
        fun same(other: Seen): Boolean = started != null && file != null && pid == other.pid && started == other.started && file == other.file && exe == other.exe && place == other.place
    }

    /** Which file stands at [path] for this program: "device:inode", links followed; null: none, or not to be looked at. */
    fun idOf(path: String): String? = id(Path.of(path))

    fun look(pid: Long): Seen {
        val before = startOf(pid)
        val exe = runCatching { Files.readSymbolicLink(Path.of("/proc/$pid/exe")).toString() }.getOrNull()
        val file = id(Path.of("/proc/$pid/exe"))
        // (where it lives is read LAST: a program that has left these namespaces cannot come back into them, so one that is
        // here now was here while its file was read)
        val place = placeOf(pid)
        // (the same number and another start: the process went and another got its number while it was looked at)
        return Seen(pid, before.takeIf { it != null && it == startOf(pid) }, exe, file, place)
    }

    /** Where [pid] lives, by the kernel's own numbers for its two namespaces. */
    private fun placeOf(pid: Long): Place {
        for (ns in listOf("mnt", "user")) {
            val mine = nsOf("self", ns) ?: return Place.UNKNOWN
            val its = nsOf(pid.toString(), ns) ?: return Place.UNKNOWN
            if (mine != its) return Place.ELSEWHERE
        }
        return Place.HERE
    }
    /** ("mnt:[4026531832]": written by the kernel itself, not made of any path) */
    private fun nsOf(pid: String, ns: String): String? = runCatching { Files.readSymbolicLink(Path.of("/proc/$pid/ns/$ns")).toString() }.getOrNull()

    private fun id(p: Path): String? = runCatching { Files.readAttributes(p, "unix:dev,ino").let { "${it["dev"]}:${it["ino"]}" } }.getOrNull()

    /** When the process started, in the kernel's own count (the 22nd figure of `/proc/<pid>/stat`). */
    private fun startOf(pid: Long): String? = runCatching {
        // (the name in the second place may hold spaces and brackets: counted from the LAST closing one)
        Files.readString(Path.of("/proc/$pid/stat")).substringAfterLast(')').trim().split(' ').getOrNull(19)
    }.getOrNull()
}
