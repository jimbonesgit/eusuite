package com.fsck.k9.activity.compose

import com.fsck.k9.activity.compose.EumailSearchCore.Mail
import com.fsck.k9.activity.compose.EumailSearchCore.Who
import com.fsck.k9.backend.api.Backend
import com.fsck.k9.backend.api.EumailHeader
import com.fsck.k9.backend.api.EumailQuestion
import com.fsck.k9.backend.api.EumailRefused
import com.fsck.k9.mail.Address
import com.fsck.k9.mail.AuthenticationFailedException
import com.fsck.k9.mail.EumailTimes
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * eumail (layer file; docs/EUMAIL.md §27): one search of every account's server at the same time. Each account has three lines
 * of its own, so a slow one holds up no other, and each folder is a job of its own: first who and subject in all of them,
 * then the texts, which many servers look through slowly. What is found is in [found] piece by piece. A job that failed is
 * kept, and asked again by [again]; what was found stays. No Android here: tests/search_bench.sh runs it on a computer.
 */
class EumailFind(private val question: EumailQuestion, private val sources: List<Source>, private val run: EumailTimes.Run? = null, private val changed: () -> Unit) {
    class Source(val account: String, val folders: () -> List<Pair<Long, String>>, val backend: () -> Backend)

    private class Job(val source: Source, val folder: Long, val server: String, val text: Boolean, val number: Int)

    private val mails = ConcurrentHashMap<String, Mail>()
    private val rest = ConcurrentHashMap<Job, List<String>>()
    /** How far back each of those folders was read. */
    private val back = ConcurrentHashMap<Job, Long>()
    private val failed = ConcurrentHashMap<Any, Source>()
    private val left = AtomicInteger(0)
    /** Accounts that cannot be reached now: their other folders are not tried one by one. */
    private val down = ConcurrentHashMap.newKeySet<String>()
    @Volatile private var stopped = false

    val found: Collection<Mail> get() = mails.values
    /** Found on the servers and not read yet (the oldest of very many). */
    val more: Int get() = more(emptySet())
    /** The same, those left out that the phone has itself. */
    fun more(here: Set<String>): Int = rest.entries.flatMapTo(HashSet()) { (job, uids) -> uids.map { EumailSearchCore.key(job.source.account, job.folder, it) } }.count { !mails.containsKey(it) && it !in here }
    /** Every mail from here on is in [found]: older ones are shown once every folder was read that far back, so none is missing between two that are there. */
    val wholeFrom: Long get() = rest.keys.maxOfOrNull { back[it] ?: 0L } ?: 0L
    val asking: Boolean get() = left.get() > 0
    val partly: Boolean get() = failed.isNotEmpty()

    fun start() { for (s in sources) begin(s) }
    fun stop() { stopped = true }

    /** What could not be asked is asked once more. */
    fun again() {
        if (asking || failed.isEmpty()) return
        down.clear()
        for ((what, source) in failed.entries.map { it.key to it.value }) { failed.remove(what); if (what is Job) run(what) else begin(source) }
    }

    /** The next piece of every folder that has more. */
    fun readMore() {
        if (asking) return
        for ((job, uids) in rest.entries.map { it.key to it.value }) {
            rest.remove(job)
            task(job.source, job) {
                try {
                    job.source.backend().eumailRead(job.server, uids.take(MOST), ::live) { add(job, it) }
                    uids.drop(MOST).takeIf { it.isNotEmpty() }?.let { rest[job] = it }
                } catch (e: Exception) { rest[job] = uids; throw e }
            }
        }
    }

    private fun live() = !stopped

    private fun begin(source: Source) = task(source, source) {
        val folders = source.folders()
        if (folders.isEmpty()) { failed[source] = source; return@task } // (its folders were not fetched yet: not "nothing there")
        EumailTimes.step("${folders.size} folders to search")
        folders.forEachIndexed { i, (id, server) -> run(Job(source, id, server, text = false, i + 1)) }
        if (!question.isAddress && question.words.trim().length >= TEXT_FROM) folders.forEachIndexed { i, (id, server) -> run(Job(source, id, server, text = true, i + 1)) }
    }

    private fun run(job: Job) = task(job.source, job) {
        val had = if (job.text) mails.values.filter { it.account == job.source.account && it.folder == job.folder }.mapTo(HashSet()) { it.uid } else emptySet()
        val known = if (job.text) had + rest.filterKeys { it.source === job.source && it.folder == job.folder }.values.flatten() else had
        val over = job.source.backend().eumailFind(job.server, question, job.text, MOST, known, ::live) { add(job, it) }
        if (over.isNotEmpty()) rest[job] = over
    }

    private fun add(job: Job, got: List<EumailHeader>) {
        // (the middle one of the last few: a mail can carry any date)
        if (got.isNotEmpty()) back[job] = got.takeLast(9).map { it.at }.sorted().let { it[it.size / 2] }
        for (h in got) Mail(job.source.account, job.folder, h.uid, who(h.from), who(h.to + h.cc), h.subject, "", h.at, h.read, here = false, size = h.size).let { mails.putIfAbsent(it.key, it) }
        if (got.isNotEmpty() && live()) changed()
    }

    private fun task(source: Source, what: Any, work: () -> Unit) {
        left.incrementAndGet()
        val asked = System.currentTimeMillis()
        val name = "account ${sources.indexOf(source) + 1}" + (if (what is Job) ", folder ${what.number}" + (if (what.text) ", texts" else "") else "")
        lines(source.account).execute { EumailTimes.on(run, name) {
            val waited = System.currentTimeMillis() - asked
            if (waited > 250) EumailTimes.step("waited for its turn", waited)
            try {
                if (live()) if (source.account in down) failed[what] = source else work()
            } catch (e: EumailRefused) {
                failed[what] = source
            } catch (e: Exception) {
                failed[what] = source
                // no way to the server, or it does not let us in: one try is enough, never thirty sign-ins that fail
                if (e is AuthenticationFailedException || !well(source, work, what)) down += source.account
            } finally {
                if (left.decrementAndGet() == 0) EumailTimes.step("every server is done: ${mails.size} mails read, $more more found" + (if (partly) ", not everywhere" else ""), run?.since ?: -1)
                if (live()) changed()
            }
        } }
    }

    /** A line can break between two words: once more, on a new one. */
    private fun well(source: Source, work: () -> Unit, what: Any): Boolean = live() && runCatching { work(); failed.remove(what) }.isSuccess

    companion object {
        /** Headers read of a folder at once; the next as many when the list's end is near. */
        const val MOST = 200
        private const val TEXT_FROM = 3
        private const val LINES = 3
        private val pools = ConcurrentHashMap<String, ThreadPoolExecutor>()

        private fun lines(account: String) = pools.getOrPut(account) {
            ThreadPoolExecutor(LINES, LINES, 30, TimeUnit.SECONDS, LinkedBlockingQueue()) { r -> Thread(r, "eumail-search").apply { isDaemon = true } }.apply { allowCoreThreadTimeOut(true) }
        }

        fun who(a: List<Address>) = a.filter { !it.address.isNullOrBlank() }.map { Who(it.address, it.personal) }
    }
}
