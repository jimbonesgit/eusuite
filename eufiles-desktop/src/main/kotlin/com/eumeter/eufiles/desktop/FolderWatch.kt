package com.eumeter.eufiles.desktop

import java.io.File
import java.nio.file.ClosedWatchServiceException
import java.nio.file.FileSystems
import java.nio.file.StandardWatchEventKinds.ENTRY_CREATE
import java.nio.file.StandardWatchEventKinds.ENTRY_DELETE
import java.nio.file.StandardWatchEventKinds.ENTRY_MODIFY
import java.nio.file.WatchKey
import java.nio.file.WatchService

/**
 * FOLDERS FOLLOWED AS GNOME'S FILES FOLLOWS THEM (inotify, through Java's WatchService): a folder in view is told of
 * every file made, gone, renamed or written the moment it happens, and nothing at all is done while nothing changes.
 * It replaced a look at the folder's modified time every two seconds for each folder on screen, which woke the
 * program for as long as it ran and missed a file written in place (its size and time stayed stale until a reload).
 *
 * One service and one sleeping thread for the program, started at the first folder followed; each folder is
 * registered once however many panes show it, and let go when the last of them closes. Network places (gvfs, FUSE)
 * send no such events: [follow] returns null for them and the screen keeps looking now and then.
 */
internal object FolderWatch {
    private val lock = Any()
    private var service: WatchService? = null
    private val keys = HashMap<String, WatchKey>()
    private val listeners = HashMap<WatchKey, MutableList<() -> Unit>>()

    /** True for places whose changes the kernel can't report (a server's files through gvfs, other FUSE mounts). */
    fun unwatchable(path: String): Boolean = path.contains("/gvfs/") || path.startsWith("/run/user/") && path.contains("/doc/")

    fun follow(dir: File, onChange: () -> Unit): AutoCloseable? {
        if (!dir.isDirectory || unwatchable(dir.absolutePath)) return null
        val path = dir.absolutePath
        synchronized(lock) {
            val ws = service ?: runCatching { FileSystems.getDefault().newWatchService() }.getOrNull()?.also { service = it; start(it) } ?: return null
            val key = keys[path]?.takeIf { it.isValid } ?: runCatching { dir.toPath().register(ws, ENTRY_CREATE, ENTRY_DELETE, ENTRY_MODIFY) }.getOrNull()
                ?.also { keys[path] = it } ?: return null
            listeners.getOrPut(key) { mutableListOf() } += onChange
            return AutoCloseable {
                synchronized(lock) {
                    val l = listeners[key] ?: return@synchronized
                    l.remove(onChange)
                    if (l.isEmpty()) { listeners.remove(key); keys.remove(path); key.cancel() }
                }
            }
        }
    }

    private fun start(ws: WatchService) {
        Thread({
            while (true) {
                val key = try { ws.take() } catch (_: ClosedWatchServiceException) { return@Thread } catch (_: InterruptedException) { return@Thread }
                key.pollEvents()
                val valid = key.reset()
                val tell = synchronized(lock) { listeners[key]?.toList().orEmpty() }
                tell.forEach { runCatching { it() } }
                // the folder itself gone: told once more (the screen says so), then forgotten
                if (!valid) synchronized(lock) { listeners.remove(key); keys.values.remove(key) }
            }
        }, "eufiles-watch").apply { isDaemon = true; priority = Thread.MIN_PRIORITY }.start()
    }
}
