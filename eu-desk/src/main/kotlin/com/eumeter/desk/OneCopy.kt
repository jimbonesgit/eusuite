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

    /** Held until the process ends, or [release] (a start that finds an older program still running). */
    class Claim internal constructor(private val channel: FileChannel?, private val lock: FileLock?) {
        fun release() { runCatching { lock?.release() }; runCatching { channel?.close() } }
    }
    private val held = HashMap<String, Claim>()   // (never let go by the garbage collector: a closed channel is a lost lock)

    /** This process's for good, or null: another one has it. Where the disk knows no locks nobody is refused (the program runs, as before). */
    @Synchronized fun claim(app: String, at: File = file(app)): Claim? {
        val c = runCatching {
            at.parentFile.mkdirs(); runCatching { Files.setPosixFilePermissions(at.parentFile.toPath(), PosixFilePermissions.fromString("rwx------")) }
            FileChannel.open(at.toPath(), StandardOpenOption.CREATE, StandardOpenOption.WRITE)
        }.getOrElse { return Claim(null, null) }
        val l = try { c.tryLock() } catch (_: OverlappingFileLockException) { null } catch (_: java.io.IOException) { runCatching { c.close() }; return Claim(null, null) }
        // (closing this channel would let go of a lock THIS process holds on the same file through another: kept open then)
        if (l == null) { if (at.path !in held) runCatching { c.close() }; return null }
        return Claim(c, l).also { held[at.path] = it }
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
