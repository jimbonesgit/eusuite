package com.fsck.k9.mail

import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * eumail (layer file; docs/EUMAIL.md §29): how long each step of the last searches, found mails and translations took on
 * THIS phone. Jim, 2027-01-01: both took minutes on his phone, and no computer can say where they went. Kept in one plain
 * file of eumail's own, read on a page under its settings, sent nowhere. What is written here are counts, sizes, times,
 * the kind of network and accounts as 1, 2, 3: never an address, a name, a subject, a word searched for, a server's name
 * or a line of any mail. A caller hands over such words only.
 */
object EumailTimes {
    private const val RUNS = 24
    private const val STEPS = 400
    /** More than the clipboard takes would end the app at Copy. */
    private const val LETTERS = 150_000
    private const val SHORT_MS = 30L
    private const val WRITE_MS = 2_000L

    /** One search, one mail opened, one translation. */
    class Run internal constructor(val what: String, private val at: Long) {
        private val steps = ArrayList<String>()
        private var left = 0
        private var around = ""
        private var last = at
        private var counted = System.nanoTime()

        val since: Long get() = System.currentTimeMillis() - at

        /** [step] is over now, and took [ms] (or only happened, where that is not known). */
        fun say(step: String, ms: Long = -1) {
            val now = System.currentTimeMillis()
            val lines = ArrayList<String>()
            val ran = System.nanoTime()
            synchronized(this) {
                // the one clock stands still while the phone sleeps, the other goes on
                val slept = (now - last) - (ran - counted) / 1_000_000
                if (last > 0 && slept > 1_000) lines += "the phone slept ${seconds(slept)}"
                last = now; counted = ran
                val place = state()
                if (place.isNotEmpty() && place != around) { lines += (if (around.isEmpty()) "" else "now ") + place; around = place }
                lines += if (ms < 0) step else "$step: ${seconds(ms)}"
                for (l in lines) if (steps.size < STEPS) steps += "${seconds(now - at).padStart(8)}  $l" else left++
            }
            write()
        }

        internal fun text(): String = synchronized(this) {
            (listOf("${SimpleDateFormat("yyyy/MM/dd HH:mm:ss", Locale.ROOT).format(Date(at))}  $what") + steps + (if (left > 0) listOf("          … $left more steps") else emptyList())).joinToString("\n")
        }
    }

    /** The network and whether eumail is in front, in words; asked again at each step. Set by the app. */
    @Volatile var state: () -> String = { "" }
    @Volatile private var file: File? = null
    private var before: List<String> = emptyList()
    private val runs = ArrayList<Run>()
    private val here = ThreadLocal<Pair<Run, String>>()
    private var writing = false
    private val writer by lazy { java.util.concurrent.Executors.newSingleThreadScheduledExecutor { Thread(it, "eumail-times").apply { isDaemon = true } } }

    /** Where they are kept, and what was kept there by an earlier start of the app. */
    fun keepIn(f: File) = synchronized(this) {
        if (file != null) return@synchronized
        before = runCatching { f.readText().split("\n\n").filter { it.isNotBlank() } }.getOrDefault(emptyList())
        file = f
    }

    fun begin(what: String): Run = Run(what, System.currentTimeMillis()).also { r ->
        synchronized(this) { runs += r; while (runs.size > RUNS) runs.removeAt(0) }
    }

    /** A search given up before anything was asked (another letter was typed) is not one of the last ones. */
    fun forget(r: Run?) { if (r != null && r.since < 1_500) synchronized(this) { runs.remove(r) } }

    /** All of them, the newest first. */
    fun text(): String {
        val (now, old) = synchronized(this) { runs.toList() to before }
        var letters = 0
        return (now.reversed().map { it.text() } + old).take(RUNS).takeWhile { letters += it.length + 2; letters <= LETTERS }.joinToString("\n\n")
    }

    /** What [work] does on this thread is part of [run]; [who]: "account 2, folder 3". */
    fun <T> on(run: Run?, who: String, work: () -> T): T {
        if (run == null) return work()
        val had = here.get()
        here.set(run to who)
        try { return work() } finally { if (had == null) here.remove() else here.set(had) }
    }

    /** A step deep in the mail code, for the run this thread works for; nothing where there is none, or where it took no time. */
    @JvmStatic fun step(what: String, ms: Long = -1) { if (ms !in 0 until SHORT_MS) here.get()?.let { (r, who) -> r.say(if (who.isEmpty()) what else "$who: $what", ms) } }

    /** [work], and how long it took; where it failed, by what kind of failure (its words may name a server). [more] is asked of what came back. */
    fun <T> timed(what: String, more: (T) -> String = { "" }, work: () -> T): T {
        if (here.get() == null) return work()
        val t = System.currentTimeMillis()
        try {
            return work().also { step(what + more(it), System.currentTimeMillis() - t) }
        } catch (e: Throwable) {
            here.get()?.let { (r, who) -> r.say("$who: $what FAILED (${e.javaClass.simpleName})", System.currentTimeMillis() - t) }
            throw e
        }
    }

    private fun seconds(ms: Long): String = String.format(Locale.ROOT, if (ms < 100_000) "%.2f s" else "%.0f s", ms / 1000.0)

    private fun write() {
        if (file == null) return
        synchronized(this) { if (writing) return; writing = true }
        writer.schedule({
            synchronized(this) { writing = false }
            runCatching {
                val f = file!!
                val part = File(f.path + ".part")
                part.writeText(text())
                part.renameTo(f)
            }
        }, WRITE_MS, java.util.concurrent.TimeUnit.MILLISECONDS)
    }
}
