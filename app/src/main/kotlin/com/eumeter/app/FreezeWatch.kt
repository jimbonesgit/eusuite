package com.eumeter.app

import android.content.Context
import android.os.Handler
import android.os.Looper
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Catches the main thread in the act of freezing.
 *
 * "Leaving a room freezes the app" has been reported for months and every
 * fix so far was reasoned from the code, not observed on the phone. This
 * records the observation: a daemon thread posts a ping to the main looper
 * every 150 ms, and when a ping is not serviced within [STALL_MS] it samples
 * the main thread's stack until the ping lands, then writes one block to
 * `filesDir/freeze.log` — how long the stall was, the last few UI moments
 * ([note]: entering or leaving a room), and the frames the main thread was
 * in. A stall whose samples all sit in `MessageQueue.nativePollOnce` was
 * not one blocked call but a flood of queued work; anything else names the
 * call.
 *
 * Cost: one small post per 150 ms and nothing else while the app is
 * responsive. Never throws — forensics must not become a crash.
 */
object FreezeWatch {
    private const val PING_MS = 150L
    private const val STALL_MS = 450L
    private const val MAX_SAMPLES = 8
    private const val MAX_LOG_BYTES = 200_000L

    private val notes = ArrayDeque<String>()
    private val fmt = SimpleDateFormat("HH:mm:ss.SSS", Locale.ROOT)

    /** Remember a UI moment, so a stall can be read next to what preceded it. */
    fun note(what: String) {
        synchronized(notes) {
            notes.addLast("${fmt.format(Date())} $what")
            while (notes.size > 12) notes.removeFirst()
        }
    }

    @Volatile private var started = false

    fun start(context: Context) {
        if (started) return
        started = true
        val main = Handler(Looper.getMainLooper())
        val mainThread = Looper.getMainLooper().thread
        val log = File(context.filesDir, "freeze.log")
        Thread({
            while (true) {
                runCatching {
                    val sentAt = System.currentTimeMillis()
                    val done = AtomicBoolean(false)
                    main.post { done.set(true) }
                    Thread.sleep(STALL_MS)
                    if (!done.get()) {
                        val samples = ArrayList<String>()
                        while (!done.get() && samples.size < MAX_SAMPLES) {
                            samples += render(mainThread.stackTrace)
                            Thread.sleep(200)
                        }
                        while (!done.get()) Thread.sleep(50)
                        val total = System.currentTimeMillis() - sentAt
                        write(log, total, samples)
                    }
                    Thread.sleep(PING_MS)
                }.onFailure { runCatching { Thread.sleep(1_000) } }
            }
        }, "eumeter-freeze-watch").apply { isDaemon = true; start() }
    }

    private fun render(frames: Array<StackTraceElement>): String {
        if (frames.isEmpty()) return "(no stack)"
        if (frames.first().methodName == "nativePollOnce") return "(idle at nativePollOnce — queue busy, not one blocked call)"
        return frames.take(28).joinToString("\n") { "    at $it" }
    }

    private fun write(log: File, totalMs: Long, samples: List<String>) {
        runCatching {
            val block = buildString {
                appendLine("=== main thread stalled ${totalMs}ms at ${fmt.format(Date())}")
                val recent = synchronized(notes) { notes.toList() }
                if (recent.isNotEmpty()) {
                    appendLine("  recent UI moments:")
                    recent.forEach { appendLine("    $it") }
                }
                // Consecutive identical samples fold: the frame that repeats
                // is the one that was stuck.
                var last: String? = null
                var repeats = 0
                fun flush() {
                    last?.let {
                        appendLine("  sample x$repeats:")
                        appendLine(it)
                    }
                }
                samples.forEach { s ->
                    if (s == last) repeats++ else { flush(); last = s; repeats = 1 }
                }
                flush()
                appendLine()
            }
            log.appendText(block)
            if (log.length() > MAX_LOG_BYTES) {
                val text = log.readText()
                log.writeText(text.substring(text.length / 2))
            }
            android.util.Log.w("eumeter", "main thread stalled ${totalMs}ms — see freeze.log")
        }
    }
}
