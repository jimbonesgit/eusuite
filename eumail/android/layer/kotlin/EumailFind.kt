package com.fsck.k9.activity.compose

import com.fsck.k9.activity.compose.EumailSearchCore.Mail
import com.fsck.k9.activity.compose.EumailSearchCore.Who
import com.fsck.k9.backend.api.Backend
import com.fsck.k9.backend.api.EumailHeader
import com.fsck.k9.backend.api.EumailQuestion
import com.fsck.k9.backend.api.EumailRefused
import com.fsck.k9.mail.Address
import com.fsck.k9.mail.AuthenticationFailedException
import com.fsck.k9.mail.EumailPatience
import com.fsck.k9.mail.EumailTimes
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.LinkedBlockingDeque
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * eumail (layer file; docs/EUMAIL.md §27, §30): one search of every account's server at the same time. Each account has lines of its
 * own, so a slow one holds up no other, and each folder is a job of its own: three lines ask for who and subject in all of
 * them, two others for the texts, which some servers look through for minutes. A search given up lets go of its lines at once. What is found is in [found] piece by piece. A job that failed is
 * kept, and asked again by [again]; what was found stays. No Android here: tests/search_bench.sh runs it on a computer.
 */
class EumailFind(private val question: EumailQuestion, private val sources: List<Source>, private val run: EumailTimes.Run? = null, private val changed: () -> Unit) {
    class Source(val account: String, val folders: () -> List<Pair<Long, String>>, val backend: () -> Backend)

    private class Job(val source: Source, val folder: Long, val server: String, val text: Boolean, val number: Int)

    private val mails = ConcurrentHashMap<String, Mail>()
    private val rest = ConcurrentHashMap<Job, List<String>>()
    /** How far back each of those folders was read. */
    private val back = ConcurrentHashMap<Job, Long>()
    /** Found and not read yet, while the search goes on: the newest few of every folder come first. */
    private val later = ConcurrentHashMap<Job, List<String>>()
    private val failed = ConcurrentHashMap<Any, Source>()
    private val left = AtomicInteger(0)
    /** Accounts that cannot be reached now: their other folders are not tried one by one. */
    private val down = ConcurrentHashMap.newKeySet<String>()
    /** Accounts whose server let us in during this search. */
    private val well = ConcurrentHashMap.newKeySet<String>()
    @Volatile private var stopped = false

    val found: Collection<Mail> get() = mails.values
    /** Found on the servers and not read yet (the oldest of very many). */
    val more: Int get() = more(emptySet())
    /** The same, those left out that the phone has itself. */
    fun more(here: Set<String>): Int = (rest.entries + later.entries).flatMapTo(HashSet()) { (job, uids) -> uids.map { EumailSearchCore.key(job.source.account, job.folder, it) } }.count { !mails.containsKey(it) && it !in here }
    /** Every mail from here on is in [found]: older ones are shown once every folder was read that far back, so none is missing between two that are there. */
    val wholeFrom: Long get() = rest.keys.maxOfOrNull { back[it] ?: 0L } ?: 0L
    val asking: Boolean get() = left.get() > 0
    val partly: Boolean get() = failed.isNotEmpty()

    fun start() { for (s in sources) begin(s) }
    fun stop() {
        stopped = true
        cut.execute { for (c in cuts.toList()) c() }
        for (p in lines.values) p.shutdown()
    }

    private val cuts: MutableCollection<() -> Unit> = ConcurrentHashMap.newKeySet()

    /** What could not be asked is asked once more. */
    fun again() {
        if (asking || failed.isEmpty()) return
        down.clear()
        for ((what, source) in failed.entries.map { it.key to it.value }) { failed.remove(what); rest.remove(what); if (what is Job) run(what) else begin(source) }
    }

    /** The next piece of every folder that has more. */
    fun readMore() {
        for ((job, uids) in rest.entries.map { it.key to it.value }) {
            rest.remove(job)
            task(job.source, job) {
                try {
                    job.source.backend().eumailRead(job.server, uids, MOST, false, ::live) { add(job, it) }.takeIf { it.isNotEmpty() }?.let { rest[job] = it }
                } catch (e: Exception) { rest[job] = uids; throw e }
            }
        }
    }

    /** Asked between two pieces of headers. A mail someone has tapped has the connection to itself meanwhile. */
    private fun live(): Boolean {
        val t = System.currentTimeMillis()
        while (tapped.get() > 0 && !stopped && System.currentTimeMillis() - t < 15_000) Thread.sleep(40)
        return !stopped
    }

    private fun begin(source: Source) = task(source, source) {
        val folders = source.folders()
        if (folders.isEmpty()) { failed[source] = source; return@task } // (its folders were not fetched yet: not "nothing there")
        EumailTimes.step("${folders.size} folders to search")
        folders.forEachIndexed { i, (id, server) -> run(Job(source, id, server, text = false, i + 1)) }
        if (!question.isAddress && question.words.trim().length >= TEXT_FROM) folders.forEachIndexed { i, (id, server) -> run(Job(source, id, server, text = true, i + 1)) }
    }

    private fun run(job: Job) = task(job.source, job) {
        val had = if (job.text) mails.values.filter { it.account == job.source.account && it.folder == job.folder }.mapTo(HashSet()) { it.uid } else emptySet()
        val known = if (job.text) had + (rest + later).filterKeys { it.source === job.source && it.folder == job.folder }.values.flatten() else had
        val over = job.source.backend().eumailFind(job.server, question, job.text, known, ::live) { add(job, it) }
        if (over.isEmpty()) return@task
        later[job] = over
        task(job.source, job) { // behind the first questions to the account's other folders
            try {
                val left = job.source.backend().eumailRead(job.server, over, MOST - FIRST, true, ::live) { add(job, it) }
                if (left.isNotEmpty()) rest[job] = left
            } catch (e: Exception) { rest[job] = over; throw e } finally { later.remove(job) }
        }
    }

    private fun add(job: Job, got: List<EumailHeader>) {
        // (the middle one of the last few: a mail can carry any date)
        if (got.isNotEmpty()) back[job] = got.takeLast(9).map { it.at }.sorted().let { it[it.size / 2] }
        for (h in got) Mail(job.source.account, job.folder, h.uid, who(h.from), who(h.to + h.cc), h.subject, "", h.at, h.read, here = false, size = h.size).let { mails.putIfAbsent(it.key, it) }
        if (got.isNotEmpty() && !stopped) changed()
    }

    private fun task(source: Source, what: Any, once: Int = 0, work: () -> Unit) {
        left.incrementAndGet()
        val asked = System.currentTimeMillis()
        val name = "account ${sources.indexOf(source) + 1}" + (if (what is Job) ", folder ${what.number}" + (if (what.text) ", texts" else "") else "")
        if (stopped) { left.decrementAndGet(); return }
        val pool = source.account + (if ((what as? Job)?.text == true) " texts" else "")
        val whole = Runnable { EumailPatience.cutBy(cuts) { EumailTimes.on(run, name) {
            val waited = System.currentTimeMillis() - asked
            if (waited > 250) EumailTimes.step("waited for its turn", waited)
            try {
                if (!stopped) if (source.account in down) failed[what] = source else if (what is Job) {
                    val at = atWork(source.account)
                    at.incrementAndGet()
                    try { work(); well += source.account; ended(source.account).incrementAndGet() } finally { at.decrementAndGet() }
                } else work()
            } catch (e: EumailRefused) {
                failed[what] = source
                if (e.busy && fewer(source.account, pool, once)) { failed.remove(what); task(source, what, once + 1, work) }
            } catch (e: Exception) {
                failed[what] = source
                when {
                    // one line more than the server allows (the check of new mail has some too): the others go on, this folder waits for one
                    e is AuthenticationFailedException && fewer(source.account, pool, once) -> { failed.remove(what); task(source, what, once + 1, work) }
                    // no way in: one try is enough, never thirty sign-ins that fail
                    e is AuthenticationFailedException -> down += source.account
                    // too long over the texts: asked again it would take as long again, and who and subject are answered
                    silent(e) && what is Job && what.text -> Unit
                    !again(work, what) -> if (source.account !in well || !silent(e)) down += source.account
                }
            } finally {
                if (left.decrementAndGet() == 0 && !stopped) EumailTimes.step("every server is done: ${mails.size} mails read, $more more found" + (if (partly) ", not everywhere" else ""), run?.since ?: -1)
                if (!stopped) changed()
            }
        } } }
        // (one that was refused a line is the next to have one)
        runCatching { lines(pool).let { if (once > 0 && !it.isShutdown && it.activeCount > 0) (it.queue as LinkedBlockingDeque<Runnable>).addFirst(whole) else it.execute(whole) } }.onFailure { left.decrementAndGet() } // (given up meanwhile)
    }

    private val work = ConcurrentHashMap<String, AtomicInteger>()
    private fun atWork(account: String) = work.getOrPut(account) { AtomicInteger() }
    private fun ended(account: String) = work.getOrPut("$account ended") { AtomicInteger() }

    /**
     * A line was refused. Is it one too many (others of the account are let in)? Then the account goes on with one line less, whose
     * next work this is: true. Else there is no way in.
     */
    private fun fewer(account: String, name: String, once: Int): Boolean {
        fun others() = !stopped && atWork(account).get() > 0
        while (others() && account !in well) Thread.sleep(50)
        if (stopped || account !in well || once >= 60) return false
        val pool = lines(name)
        synchronized(pool) {
            if (others() && pool.corePoolSize > 1) {
                pool.corePoolSize -= 1
                pool.maximumPoolSize = pool.corePoolSize
                return true
            }
        }
        val had = ended(account).get()
        while (others() && ended(account).get() == had) Thread.sleep(50)
        if (!others()) Thread.sleep(500) // (the look for new mail has them all)
        return !stopped
    }

    /** A line can break between two words: once more, on a new one. */
    private fun again(work: () -> Unit, what: Any): Boolean = !stopped && runCatching { work(); failed.remove(what) }.isSuccess

    private val lines = ConcurrentHashMap<String, ThreadPoolExecutor>()
    private fun lines(of: String) = lines.getOrPut(of) {
        (if (of.endsWith(" texts")) 2 else 3).let { n -> ThreadPoolExecutor(n, n, 30, TimeUnit.SECONDS, LinkedBlockingDeque<Runnable>()) { r -> Thread(r, "eumail-search").apply { isDaemon = true } } }.apply { allowCoreThreadTimeOut(true) }
    }

    private fun silent(e: Throwable) = generateSequence(e) { it.cause }.take(6).any { it is java.net.SocketTimeoutException }

    companion object {
        /** Mails someone has tapped and that are being fetched. */
        val tapped = AtomicInteger(0)
        private const val FIRST = 25
        /** Headers read of a folder at once; the next as many when the list's end is near. */
        const val MOST = 200
        private const val TEXT_FROM = 3
        private val cut = Executors.newCachedThreadPool { Thread(it, "eumail-search-end").apply { isDaemon = true } }

        fun who(a: List<Address>) = a.filter { !it.address.isNullOrBlank() }.map { Who(it.address, it.personal) }
    }
}
