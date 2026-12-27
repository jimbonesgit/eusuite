package com.eumeter.desk

import java.io.File
import java.nio.channels.FileChannel
import java.nio.channels.FileLock
import java.nio.channels.OverlappingFileLockException
import java.nio.file.Files
import java.nio.file.StandardOpenOption
import java.nio.file.attribute.PosixFilePermissions

/**
 * ONE RUNNING COPY OF A PROGRAM FOR ONE HOME, BY THE KERNEL'S WORD (2026-12-26). On Jim's computer two eusafes were started
 * within a second and both stayed: two tray icons, two password boxes, one unlocked and one locked. Each had looked
 * whether another answers on the socket; neither was listening yet, so each took itself for the only one. A look can
 * always be too early. A LOCK cannot: of any number that start together the kernel gives it to exactly one, it is held
 * for as long as the process lives, and it is gone with the process however that ends.
 *
 * The lock is a file with the home's own settings (`~/.config/eu/<app>.one`), not in the session's runtime folder: what
 * must not be shared is the home's data, and a second session of the same person has the same home. (Not in the
 * app's own folder: that one may still have to be renamed from the app's former name, [OldHome], and must not be there before.)
 * (An advisory record lock: a child process does not inherit it. The file stays; only the lock means anything.)
 */
object OneCopy {
    fun file(app: String): File = File(XdgPaths.config, "eu/$app.one")

    /** The same claim in the session's folder: where the first file cannot be opened, this one still tells two starts apart. */
    fun second(app: String): File = File(XdgPaths.familyRuntime(), "$app.one")

    /** Held until the process ends, or [release] (a start that finds an older program still running). [unlocked]: the places where no lock could be had, with why; empty: both hold. */
    class Claim internal constructor(private val locks: List<Pair<FileChannel, FileLock>>, val unlocked: List<Pair<File, String>>) {
        fun release() = locks.forEach { (c, l) -> runCatching { l.release() }; runCatching { c.close() } }
    }
    private val held = HashMap<String, FileChannel>()   // (never let go by the garbage collector: a closed channel is a lost lock)

    /**
     * This process's for good, or null: another one has it. IN TWO PLACES, AND BOTH MUST BE FREE (2026-12-27, the tenth read's finding 2): in a
     * home where the first file cannot be opened (a folder of that name, a file another account made) every start had "the" claim and none was
     * told; the second place then tells them apart. Where neither knows locks nobody is refused, as before, and [Claim.unlocked] says it.
     */
    @Synchronized fun claim(app: String, at: File = file(app), also: File? = if (at == file(app)) second(app) else null): Claim? {
        val got = ArrayList<Pair<FileChannel, FileLock>>(); val not = ArrayList<Pair<File, String>>()
        for (f in listOfNotNull(at, also)) {
            val c = runCatching {
                f.parentFile.mkdirs(); runCatching { Files.setPosixFilePermissions(f.parentFile.toPath(), PosixFilePermissions.fromString("rwx------")) }
                FileChannel.open(f.toPath(), StandardOpenOption.CREATE, StandardOpenOption.WRITE)
            }.getOrElse { not += f to (it.message ?: it.javaClass.simpleName); null } ?: continue
            val l = try { c.tryLock() } catch (_: OverlappingFileLockException) { null } catch (e: java.io.IOException) { runCatching { c.close() }; not += f to (e.message ?: e.javaClass.simpleName); continue }
            // (closing this channel would let go of a lock THIS process holds on the same file through another: kept open then)
            if (l == null) { if (held[f.path]?.isOpen != true) runCatching { c.close() }; Claim(got, not).release(); return null }
            got += c to l; held[f.path] = c
        }
        return Claim(got, not)
    }

    /** Who has the claim, as far as this computer can tell ([holder]). */
    class Holder(val file: File, val pid: Long, val program: String, val same: Boolean)

    /**
     * The process that holds [app]'s claim, asked of the kernel (`/proc/locks`, by the file's own number; tenth read, 3). Null: a lock is there and no
     * process of this computer has it, as where the home is a folder on the network and the program is open on another computer.
     * [Holder.same]: it runs the very file this program runs.
     */
    fun holder(app: String, files: List<File> = listOf(file(app), second(app)), locks: File = File("/proc/locks")): Holder? {
        val lines = runCatching { locks.readLines() }.getOrDefault(emptyList()).map { it.trim().split(Regex("\\s+")) }
        for (f in files) {
            val ino = runCatching { (Files.getAttribute(f.toPath(), "unix:ino") as Number).toLong() }.getOrNull() ?: continue
            val pid = lines.firstOrNull { l -> l.size > 5 && l[1] != "->" && l[5].substringAfterLast(':') == "$ino" }?.get(4)?.toLongOrNull()?.takeIf { it > 0 } ?: continue
            if (pid == ProcessHandle.current().pid()) continue
            // (a program whose file was replaced by an update while it runs is still that program)
            fun exe(p: String) = runCatching { Files.readSymbolicLink(File("/proc/$p/exe").toPath()).toString().removeSuffix(" (deleted)") }.getOrNull()
            val its = exe("$pid"); return Holder(f, pid, its ?: runCatching { File("/proc/$pid/comm").readText().trim() }.getOrDefault("a program"), its != null && its == exe("self"))
        }
        return null
    }

    /**
     * [act] with no other start of [app] doing the same: the family socket's "does anybody answer? then the file is a dead
     * copy's: take it away and listen" is two steps, and of two programs doing them at once the second took the
     * first one's live socket away. (Waited for fifteen seconds, not for ever: a program stopped in the middle of its start must not keep
     * every later one from starting. Then as it was before.)
     */
    fun <T> starting(app: String, act: () -> T): T {
        val c = runCatching { FileChannel.open(File(XdgPaths.familyRuntime(), "$app.starting").toPath(), StandardOpenOption.CREATE, StandardOpenOption.WRITE) }.getOrNull()
        return synchronized(startingHere) { var l: FileLock? = null; val until = System.nanoTime() + STARTING_MS * 1_000_000
            var can = c != null
            while (can && l == null && System.nanoTime() < until) { runCatching { c?.tryLock() }.fold({ l = it }, { can = false }); if (can && l == null) Thread.sleep(10) }
            try { act() } finally { runCatching { l?.release() }; runCatching { c?.close() } } }
    }
    private val startingHere = Any()
    private const val STARTING_MS = 15_000L
}
