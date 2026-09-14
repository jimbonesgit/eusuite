package com.eumeter.eusync.desktop

import java.io.File
import java.io.FileOutputStream
import java.io.PrintStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * EVIDENCE FOR THE NEXT WEDGE.
 *
 * eusync is launched by eumeter with its stdio discarded and by the desktop
 * with it going nowhere useful, so when it stopped carrying for 22 hours
 * (2026-09-14: an upgrade installed over the running tray, then nothing)
 * there was not one line to read afterwards. Everything the process prints
 * — stack traces included — now lands in `<config>/eusync.log`, rotated at
 * [MAX_BYTES] (the previous log kept as `.1`), and a watchdog writes every
 * thread's stack there when a carry has been "running" for longer than any
 * carry should, so a stuck run names the frame it is stuck in.
 */
object Forensics {
    private const val MAX_BYTES = 2_000_000L
    private const val STALL_MS = 30 * 60_000L

    private val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.ROOT)
    @Volatile private var log: File? = null

    fun install(configDir: File) {
        val file = File(configDir, "eusync.log")
        log = file
        runCatching {
            if (file.length() > MAX_BYTES) {
                File(configDir, "eusync.log.1").delete()
                file.renameTo(File(configDir, "eusync.log.1"))
            }
            val out = PrintStream(FileOutputStream(file, true), true)
            System.setOut(out)
            System.setErr(out)
        }
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            runCatching { System.err.println("${fmt.format(Date())} UNCAUGHT on ${t.name}: ${e.stackTraceToString()}") }
            previous?.uncaughtException(t, e)
        }
        println("${fmt.format(Date())} eusync ${System.getProperty("jpackage.app-version") ?: "dev"} started")
        Thread({
            var stalledSince = 0L
            var dumped = false
            while (true) {
                runCatching { Thread.sleep(60_000) }
                if (!carryingNow) { stalledSince = 0L; dumped = false; continue }
                if (stalledSince == 0L) stalledSince = System.currentTimeMillis()
                if (!dumped && System.currentTimeMillis() - stalledSince > STALL_MS) {
                    dumped = true
                    dumpThreads("a carry has been running for over ${STALL_MS / 60_000} minutes")
                }
            }
        }, "eusync-stall-watch").apply { isDaemon = true; start() }
    }

    fun note(line: String) { println("${fmt.format(Date())} $line") }

    fun dumpThreads(why: String) {
        runCatching {
            val sb = StringBuilder("${fmt.format(Date())} THREAD DUMP — $why\n")
            Thread.getAllStackTraces().toSortedMap(compareBy { it.name }).forEach { (t, frames) ->
                sb.append("  \"${t.name}\" ${t.state}\n")
                frames.take(24).forEach { sb.append("      at $it\n") }
            }
            println(sb)
        }
    }
}
