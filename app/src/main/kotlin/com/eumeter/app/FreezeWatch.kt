package com.eumeter.app

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.os.Build
import android.os.Debug
import android.os.Handler
import android.os.Looper
import android.os.Process
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Catches the main thread in the act of freezing — INCLUDING the freeze
 * that ends with the app being killed.
 *
 * The first version of this file wrote one block per stall, after the
 * stall had ended. The freeze it was built for ("leaving a room locks the
 * whole app, it has to be killed") never ends inside the process, so it
 * was never written: the file only ever held the stalls that recovered.
 *
 * Now:
 *  - A stall is written LIVE. The header goes to disk the moment the ping
 *    is 450 ms late, then every stack sample as it is taken, then a
 *    "recovered" line. A block with samples and no "recovered" line is a
 *    stall the process died in — and its last sample is where it died.
 *  - On the next launch the previous process's END is recorded from
 *    Android's own record ([ActivityManager.getHistoricalProcessExitReasons]):
 *    ANR, crash, low-memory kill, user swipe — with the system's ANR trace
 *    of the main thread when there is one. The reason the app died is no
 *    longer a guess.
 *  - Every header carries memory and garbage-collector counters, so a
 *    "slow main thread" can be told apart from a "starved main thread".
 *
 * A daemon thread posts a ping to the main looper every 150 ms; when a ping
 * is not serviced within [STALL_MS] it samples the main thread's stack —
 * fast at first, then slower for as long as the stall lasts. A sample that
 * sits in `MessageQueue.nativePollOnce` was not one blocked call but a
 * flood of queued work; anything else names the call.
 *
 * Cost: one small post per 150 ms and nothing else while the app is
 * responsive. Never throws — forensics must not become a crash.
 */
object FreezeWatch {
    private const val PING_MS = 150L
    private const val STALL_MS = 450L
    private const val MAX_LOG_BYTES = 300_000L
    private const val LOG_NAME = "freeze.log"
    private const val SEEN_NAME = "freeze.exit-seen"
    private const val MB = 1024 * 1024

    private val notes = ArrayDeque<String>()
    private val fmt = SimpleDateFormat("HH:mm:ss.SSS", Locale.ROOT)
    private val dayFmt = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.ROOT)

    private fun stamp(at: Long = System.currentTimeMillis()): String = synchronized(fmt) { fmt.format(Date(at)) }
    private fun dayStamp(at: Long = System.currentTimeMillis()): String = synchronized(dayFmt) { dayFmt.format(Date(at)) }

    /** Remember a UI moment, so a stall can be read next to what preceded it. */
    fun note(what: String) {
        synchronized(notes) {
            notes.addLast("${stamp()} $what")
            while (notes.size > 16) notes.removeFirst()
        }
    }

    @Volatile private var started = false
    @Volatile private var logFile: File? = null

    /** A line of its own in the log (and the mirror) — for an event that is
     *  not a stall but explains one: the display nudge (DisplayWake). */
    fun event(what: String) {
        note(what)
        val log = logFile ?: return
        Thread({ runCatching { append(log, "=== ${dayStamp()} $what\n") } }, "eumeter-freeze-event").apply { isDaemon = true; start() }
    }

    /** A crash, from the crash handler itself: written before it returns, since the process is about to end. The whole
     *  trace is in [crashLog], which is copied beside the mirror. */
    fun crashed(crashLog: File, crash: Throwable) {
        logFile?.let { append(it, "=== ${dayStamp()} CRASHED: $crash (trace in crash.log)\n") }
        runCatching { mirror?.parentFile?.let { crashLog.copyTo(File(it, crashLog.name), overwrite = true) } }
    }

    fun start(context: Context) {
        if (started) return
        started = true
        val app = context.applicationContext
        val main = Handler(Looper.getMainLooper())
        val mainThread = Looper.getMainLooper().thread
        val log = File(app.filesDir, LOG_NAME)
        logFile = log
        Thread({
            startMirror(app, log)
            runCatching {
                append(log, "=== process start ${dayStamp()} pid ${Process.myPid()} build ${BuildConfig.BUILD_TIME}\n")
            }
            runCatching { recordPreviousExits(app, log) }
            watch(app, log, main, mainThread)
        }, "eumeter-freeze-watch").apply { isDaemon = true; start() }
    }

    private fun watch(context: Context, log: File, main: Handler, mainThread: Thread) {
        while (true) {
            runCatching {
                val sentAt = System.currentTimeMillis()
                val done = AtomicBoolean(false)
                main.post { done.set(true) }
                Thread.sleep(STALL_MS)
                if (!done.get()) {
                    val gcAtStart = gcCounters()
                    append(log, buildString {
                        appendLine("=== main thread stalled, began ${stamp(sentAt)} (written live: samples with no \"recovered\" line below = the process died in this stall)")
                        val recent = synchronized(notes) { notes.toList() }
                        if (recent.isNotEmpty()) {
                            appendLine("  recent UI moments:")
                            recent.forEach { appendLine("    $it") }
                        }
                        appendLine("  memory at start: ${memoryLine(context)}")
                    })
                    var n = 0
                    var last: String? = null
                    while (!done.get()) {
                        val s = render(mainThread.stackTrace)
                        val at = System.currentTimeMillis() - sentAt
                        n++
                        append(log, if (s == last) "  sample #$n at +${at}ms: same as above\n"
                                    else "  sample #$n at +${at}ms:\n$s\n")
                        last = s
                        // Fast while the stall is young, slower as it drags
                        // on; a stall that never ends still writes a line a
                        // minute, so the file shows it was still stuck.
                        Thread.sleep(when { n < 10 -> 200L; n < 60 -> 1_000L; else -> 10_000L })
                    }
                    val total = System.currentTimeMillis() - sentAt
                    append(log, buildString {
                        appendLine("  recovered after ${total}ms at ${stamp()}")
                        appendLine("  memory at end:   ${memoryLine(context)}")
                        appendLine("  gc during stall: ${gcDelta(gcAtStart, gcCounters())}")
                        appendLine()
                    })
                    android.util.Log.w("eumeter", "main thread stalled ${total}ms — see freeze.log")
                    trim(log)
                }
                Thread.sleep(PING_MS)
            }.onFailure { runCatching { Thread.sleep(1_000) } }
        }
    }

    private fun render(frames: Array<StackTraceElement>): String {
        if (frames.isEmpty()) return "    (no stack)"
        if (frames.first().methodName == "nativePollOnce") return "    (idle at nativePollOnce: queue busy, not one blocked call)"
        return frames.take(32).joinToString("\n") { "    at $it" }
    }

    // ── Memory and GC ───────────────────────────────────────────────────────

    private data class Gc(val count: Long, val blockingCount: Long, val blockingTimeMs: Long)

    private fun stat(name: String): Long = runCatching {
        Debug.getRuntimeStat(name)?.trim()?.removeSuffix("ms")?.toLongOrNull()
    }.getOrNull() ?: -1L

    private fun gcCounters() = Gc(
        stat("art.gc.gc-count"), stat("art.gc.blocking-gc-count"), stat("art.gc.blocking-gc-time"),
    )

    private fun gcDelta(a: Gc, b: Gc): String =
        "${b.count - a.count} collections, ${b.blockingCount - a.blockingCount} blocking " +
            "(${b.blockingTimeMs - a.blockingTimeMs}ms paused)"

    private fun memoryLine(context: Context): String = runCatching {
        val rt = Runtime.getRuntime()
        val used = (rt.totalMemory() - rt.freeMemory()) / MB
        val max = rt.maxMemory() / MB
        val native = Debug.getNativeHeapAllocatedSize() / MB
        val gc = gcCounters()
        val sys = runCatching {
            val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
            val mi = ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }
            "device free ${mi.availMem / MB}MB${if (mi.lowMemory) " LOW-MEMORY" else ""}"
        }.getOrDefault("device ?")
        "java ${used}MB of ${max}MB, native ${native}MB, $sys; gc total ${gc.count} " +
            "(blocking ${gc.blockingCount}, ${gc.blockingTimeMs}ms)"
    }.getOrDefault("(unavailable)")

    // ── What ended the previous process ─────────────────────────────────────

    private fun recordPreviousExits(context: Context, log: File) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val seenFile = File(context.filesDir, SEEN_NAME)
        val seen = runCatching { seenFile.readText().trim().toLong() }.getOrDefault(0L)
        val fresh = am.getHistoricalProcessExitReasons(context.packageName, 0, 8)
            .filter { it.timestamp > seen && it.processName == context.packageName }
            .sortedBy { it.timestamp }
        if (fresh.isEmpty()) return
        fresh.forEach { info ->
            append(log, buildString {
                appendLine(
                    "=== previous process ended ${dayStamp(info.timestamp)}: ${reasonName(info.reason)}" +
                        ": ${info.description ?: "(no description)"}; importance ${info.importance};" +
                        " pss ${info.pss / 1024}MB rss ${info.rss / 1024}MB; status ${info.status}",
                )
                if (info.reason == ApplicationExitInfo.REASON_ANR) {
                    val trace = runCatching {
                        info.traceInputStream?.bufferedReader()?.use { it.readText() }
                    }.getOrNull()
                    if (trace.isNullOrBlank()) appendLine("  (no ANR trace was attached)")
                    else {
                        appendLine("  ANR trace, main thread:")
                        mainThreadSection(trace).forEach { appendLine("    $it") }
                    }
                }
                appendLine()
            })
        }
        runCatching { seenFile.writeText(fresh.maxOf { it.timestamp }.toString()) }
        trim(log)
    }

    /** The `"main"` thread's section of an ANR trace, capped, plus the trace's first lines. */
    private fun mainThreadSection(trace: String): List<String> {
        val lines = trace.lines()
        val head = lines.take(6)
        val start = lines.indexOfFirst { it.startsWith("\"main\"") }
        if (start < 0) return head + "(main thread section not found; ${lines.size} lines in trace)"
        val end = (start until lines.size).firstOrNull { it > start && lines[it].isBlank() } ?: lines.size
        return head + lines.subList(start, minOf(end, start + 160))
    }

    private fun reasonName(reason: Int): String = when (reason) {
        0 -> "UNKNOWN"
        1 -> "EXIT_SELF"
        2 -> "SIGNALED (killed by signal)"
        3 -> "LOW_MEMORY (killed by the system for memory)"
        4 -> "CRASH (uncaught exception, see crash.log)"
        5 -> "CRASH_NATIVE"
        6 -> "ANR (not responding; the user or the system closed it)"
        7 -> "INITIALIZATION_FAILURE"
        8 -> "PERMISSION_CHANGE"
        9 -> "EXCESSIVE_RESOURCE_USAGE"
        10 -> "USER_REQUESTED (swiped away / force stopped)"
        11 -> "USER_STOPPED"
        12 -> "DEPENDENCY_DIED"
        13 -> "OTHER"
        14 -> "FREEZER"
        15 -> "PACKAGE_STATE_CHANGE"
        16 -> "PACKAGE_UPDATED"
        else -> "reason $reason"
    }

    // ── File ────────────────────────────────────────────────────────────────

    private fun append(log: File, text: String) {
        runCatching { log.appendText(text) }
        runCatching { mirror?.appendText(text) }
    }

    /**
     * A copy in the app's own folder in shared storage
     * (Android/data/com.eumeter.app/files/diagnostics/freeze.log): a
     * release build's filesDir cannot be read over the cable, and the
     * share sheet truncates a long log pasted as text (2026-10-31). No
     * permission — the folder is the app's own. Stall timings and stacks
     * only, never record content.
     */
    @Volatile private var mirror: File? = null

    private fun startMirror(context: Context, log: File) {
        runCatching {
            val dir = context.getExternalFilesDir("diagnostics") ?: return
            dir.mkdirs()
            val m = File(dir, LOG_NAME)
            if (log.exists()) log.copyTo(m, overwrite = true) else m.writeText("")
            mirror = m
        }
    }

    /** Keep the newest half, cut at a block boundary so no block is torn. */
    private fun trim(log: File) {
        runCatching {
            if (log.length() <= MAX_LOG_BYTES) return
            val text = log.readText()
            val cut = text.indexOf("\n=== ", text.length / 2)
            log.writeText(if (cut > 0) text.substring(cut + 1) else text.substring(text.length / 2))
            mirror?.let { m -> runCatching { log.copyTo(m, overwrite = true) } }
        }
    }
}
