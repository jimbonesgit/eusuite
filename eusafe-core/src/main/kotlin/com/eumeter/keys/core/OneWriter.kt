package com.eumeter.keys.core

import java.io.File
import java.io.IOException
import java.nio.channels.FileChannel
import java.nio.channels.OverlappingFileLockException
import java.nio.file.StandardOpenOption
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.locks.ReentrantLock

/**
 * ONE WRITER AT A TIME BETWEEN PROCESSES (2026-12-26, docs/EUSAFE.md §14.54). Two eusafes on one computer read this
 * device's own file, joined what the folder had and wrote the whole of it back: a line the other had saved in between was
 * gone, and its save had said it was kept. So whatever reads a file of this device's copy and writes it again does both
 * inside [held], and so does every save.
 *
 * The lock is the system's own, on an empty file beside the vault that says nothing and is never replaced: it goes with the
 * process that holds it, however that ends, so nothing left behind can keep a person out. It is NEVER WAITED FOR WITHOUT
 * END: after [WAIT_MS] the work goes on and is told so (false). A save then puts its line in A FILE OF ITS OWN beside this device's
 * ([asideOf]): the holder may have read that file long ago, stand still, and yet write it over, so nothing added to it would be safe,
 * however late the holder looked again. Whoever has the turn next brings the line home and takes that file away. What would
 * write the whole of a file is left for the next look. Where no file can be locked, or none be made (a full device),
 * there is no lock and the answer is true, as before there was one.
 */
internal object OneWriter {
    const val WAIT_MS = 5_000L
    /** One that let us wait in vain once is not waited for as long the next time. */
    private const val AGAIN_MS = 200L

    private class Turn { val lock = ReentrantLock(); var sure = true; @Volatile var hung = false }
    // (one process may not lock a file twice, and loses the lock when ANY of its handles on that file is closed: so one of these a path, and one handle)
    private val turns = ConcurrentHashMap<String, Turn>()

    fun <T> held(file: File, wait: Long = WAIT_MS, f: (sure: Boolean) -> T): T {
        val t = turns.getOrPut(runCatching { file.canonicalPath }.getOrDefault(file.absolutePath)) { Turn() }
        val until = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(if (t.hung) minOf(wait, AGAIN_MS) else wait)
        val mine = try { t.lock.tryLock(maxOf(0, until - System.nanoTime()), TimeUnit.NANOSECONDS) } catch (e: InterruptedException) { Thread.currentThread().interrupt(); false }
        if (!mine) return f(false)
        try {
            if (t.lock.holdCount > 1) return f(t.sure)
            val ch = try { file.absoluteFile.parentFile?.mkdirs(); FileChannel.open(file.toPath(), StandardOpenOption.CREATE, StandardOpenOption.WRITE) }
                catch (e: IOException) { null } catch (e: UnsupportedOperationException) { null } catch (e: SecurityException) { null }
            try { t.sure = ch == null || locked(ch, until); t.hung = !t.sure; return f(t.sure) } finally { runCatching { ch?.close() } }
        } finally { t.lock.unlock() }
    }

    private fun locked(ch: FileChannel, until: Long): Boolean {
        while (true) {
            try { if (ch.tryLock() != null) return true } catch (e: OverlappingFileLockException) {} catch (e: java.nio.channels.ClosedChannelException) { return false }
                catch (e: IOException) { return true } catch (e: UnsupportedOperationException) { return true }
            if (System.nanoTime() >= until) return false
            try { Thread.sleep(10) } catch (e: InterruptedException) { Thread.currentThread().interrupt(); return false }
        }
    }

    /** A file's name for one save that had no turn: this device's own, told by a number nobody else draws. Read like any other file of the vault, also by an eusafe that knows nothing of it. */
    fun asideOf(own: String, ext: String): String = own.removeSuffix(ext) + "-" + java.util.UUID.randomUUID().toString().replace("-", "") + ext
    fun isAside(name: String, own: String, ext: String): Boolean = name.length == own.length + 33 && name.startsWith(own.removeSuffix(ext) + "-") && name.endsWith(ext) &&
        name.substring(own.length - ext.length + 1, name.length - ext.length).all { it in '0'..'9' || it in 'a'..'f' }

    /** What would write the whole of a file while another eusafe holds the turn is not done, and said with this. */
    class Busy : IOException("another eusafe on this device is writing to it")
}
