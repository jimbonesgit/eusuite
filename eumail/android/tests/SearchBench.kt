// eumail: the search of every account, against stand-in servers as slow and as large as real ones (docs/EUMAIL.md §27).
// Run by search_bench.sh. Two ways are timed: NEW is the layer's own code; OLD is how the search box did it until
// 2027-01-01, kept here to compare with. Everyone and everything in the mails is made up.
import com.fsck.k9.activity.compose.EumailFind
import com.fsck.k9.activity.compose.EumailSearchCore
import com.fsck.k9.activity.compose.EumailSearchCore.Mail
import com.fsck.k9.backend.api.*
import com.fsck.k9.backend.imap.EumailHeaders
import com.fsck.k9.mail.*
import com.fsck.k9.mail.ssl.TrustedSocketFactory
import com.fsck.k9.mail.store.imap.*
import java.io.File
import java.lang.reflect.Proxy
import java.net.Socket
import java.util.Collections
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.system.exitProcess
import kotlinx.coroutines.runBlocking
import net.thunderbird.core.logging.Logger

val T0 = System.nanoTime()
fun now() = (System.nanoTime() - T0) / 1_000_000
val WHO = listOf("harbour", "quay", "mill", "fen")
lateinit var stores: Map<String, ImapStore>
var port = 0

fun fresh() { if (::stores.isInitialized) stores.values.forEach { it.closeAllConnections() }; stores = WHO.withIndex().associate { (i, w) ->
    w to ImapStore.create(
        ServerSettings("imap", "127.0.0.1", port + i, ConnectionSecurity.NONE, AuthType.PLAIN, w, "made-up", null),
        object : ImapStoreConfig { override val logLabel = w; override fun isSubscribedFoldersOnly() = false; override fun isExpungeImmediately() = false; override fun clientInfo() = ImapClientInfo("eumail", "0") },
        object : TrustedSocketFactory { override fun createSocket(socket: Socket?, host: String, port: Int, clientCertificateAlias: String?) = socket ?: Socket() }, null) } }

/** The folders worth looking in, as EumailPeople.foldersToSearch has them ([most]: twelve at most until 2027-01-01). */
fun folders(w: String, most: Int = 999): List<Pair<Long, String>> {
    val all = when (w) { "harbour" -> listOf("[Gmail]/All Mail"); "quay" -> listOf("INBOX", "Sent", "Archive") + (1..14).map { "Work $it" }; else -> listOf("INBOX", "Sent") }
    return all.take(most).map { (w.hashCode() * 31L + it.hashCode()) to it }
}

/** The address, or the words on the phone's own index: nothing is on the phone here, only the servers are timed. */
fun question(q: String) = EumailQuestion(q, if (q.startsWith("ann") && '@' !in q) listOf("anna.berg@birch.invalid") else emptyList())

fun asMail(w: String, folder: Long, h: EumailHeader) = Mail(w, folder, h.uid, EumailFind.who(h.from), EumailFind.who(h.to + h.cc), h.subject, "", h.at, h.read, here = false, size = h.size)

class Run(val q: String) {
    val found = Collections.synchronizedMap(LinkedHashMap<String, Mail>())
    @Volatile var first = -1L; @Volatile var done = -1L; @Volatile var more = 0; @Volatile var hers = -1L
    val start = now()
    fun took(all: Collection<Mail>) { for (m in all) found[m.key] = m; if (first < 0 && found.isNotEmpty()) first = now() - start; if (hers < 0 && right() > 0 && missing().isEmpty()) hers = now() - start }
    private fun want() = TRUTH.getValue(q)
    fun ids() = EumailSearchCore.together(emptyList(), synchronized(found) { found.values.toList() }).map { Triple(it.account, it.at / 1000, it.subject) }.toSet()
    fun missing() = ids().let { had -> want().filter { it !in had } }
    fun right() = ids().let { had -> want().count { it in had } }
    fun say(name: String) {
        val gone = missing(); val newestGone = gone.maxOfOrNull { it.second }
        val newerThanOne = newestGone != null && ids().any { it in want() && it.second < newestGone }
        println("%-34s first %6s ms   over %6d ms   %4d of %4d%s".format(name, first, done, right(), want().size, if (gone.isEmpty()) "" else "   MISSING ${gone.size}" + if (newerThanOne) ", some newer than one it found" else ""))
    }
}
lateinit var TRUTH: Map<String, List<Triple<String, Long, String>>>

// ---- as it was ---------------------------------------------------------------------------------------------

/** UID SEARCH TEXT "…", the newest numbers, all their headers, and only then an answer (upstream's search with the layer's old reading). */
fun oldHeaders(store: ImapStore, server: String, q: String, newest: Int): List<Pair<String, EumailHeader>> {
    val f = store.getFolder(server)
    try {
        f.open(OpenMode.READ_ONLY)
        val found = f.search(q, null, null, true).sortedByDescending { it.uid.toLong() }.take(newest)
        if (found.isEmpty()) return emptyList()
        runBlocking { f.fetch(found, FetchProfile().apply { add(FetchProfile.Item.FLAGS); add(FetchProfile.Item.ENVELOPE) }, null, 0) }
        return found.map { it.uid to EumailHeader(it.uid, it.from.orEmpty().toList(), it.getRecipients(Message.RecipientType.TO).toList(), emptyList(), it.subject.orEmpty(), it.sentDate?.time ?: 0, true) }
    } finally { f.close() }
}

val oldPool = Executors.newFixedThreadPool(3)
@Volatile var oldTurn = 0
fun old(q: String, newest: Int, wait: Boolean = true): Run {
    val run = Run(q); val mine = ++oldTurn; val left = java.util.concurrent.CountDownLatch(WHO.size)
    for (w in WHO) oldPool.execute {
        try { for ((id, server) in folders(w, 12)) { if (mine != oldTurn) return@execute; run.took(oldHeaders(stores.getValue(w), server, q, newest).map { asMail(w, id, it.second) }) } }
        catch (e: Exception) { println("   ($w: $e)") } finally { left.countDown(); if (left.count == 0L) run.done = now() - run.start }
    }
    if (wait) left.await(300, TimeUnit.SECONDS)
    return run
}

// ---- as it is ----------------------------------------------------------------------------------------------

fun backend(store: ImapStore) = Proxy.newProxyInstance(Backend::class.java.classLoader, arrayOf(Backend::class.java)) { _, m, a ->
    try {
        @Suppress("UNCHECKED_CAST")
        when (m.name) {
            "eumailFind" -> EumailHeaders.find(store, a[0] as String, a[1] as EumailQuestion, a[2] as Boolean, a[3] as Set<String>, a[4] as () -> Boolean, a[5] as (List<EumailHeader>) -> Unit)
            "eumailRead" -> EumailHeaders.read(store, a[0] as String, a[1] as List<String>, a[2] as Int, a[3] as Boolean, a[4] as () -> Boolean, a[5] as (List<EumailHeader>) -> Unit)
            else -> error(m.name)
        }
    } catch (e: java.lang.reflect.UndeclaredThrowableException) { throw e.cause!! }
} as Backend

lateinit var times: EumailTimes.Run
fun new(q: String, wait: Boolean = true): Pair<Run, EumailFind> {
    val run = Run(q); lateinit var find: EumailFind
    find = EumailFind(question(q), WHO.map { w -> EumailFind.Source(w, { folders(w) }, { backend(stores.getValue(w)) }) }, EumailTimes.begin("Search").also { times = it }) {
        run.took(find.found); run.more = find.more
        if (!find.asking && run.done < 0) run.done = now() - run.start
    }
    find.start()
    if (wait) { while (find.asking) Thread.sleep(5); Thread.sleep(50); if (find.partly) println("   (partly)") }
    return run to find
}

// ---- a mail tapped -----------------------------------------------------------------------------------------

fun fetch(w: String, server: String, uid: String, vararg rounds: List<FetchProfile.Item>) {
    val f = stores.getValue(w).getFolder(server)
    try { f.open(OpenMode.READ_ONLY); val m = f.getMessage(uid); for (r in rounds) runBlocking { f.fetch(listOf(m), FetchProfile().apply { addAll(r) }, null, 0) } } finally { f.close() }
}
val ENV = listOf(FetchProfile.Item.FLAGS, FetchProfile.Item.ENVELOPE); val STRUCT = listOf(FetchProfile.Item.STRUCTURE); val BODY = listOf(FetchProfile.Item.FLAGS, FetchProfile.Item.BODY)

// ---- when things go wrong (search_bench.sh bad; docs/EUMAIL.md §30) -------------------------------------------------

/** What eumail does by itself meanwhile: each account's folders looked at for new mail, over and over, on lines of its own. */
fun <T> checking(work: () -> T): T {
    val on = java.util.concurrent.atomic.AtomicBoolean(true); val mine = stores
    val all = WHO.map { w -> Thread { while (on.get()) runCatching { for ((_, server) in folders(w)) { if (!on.get()) break
        val x = mine.getValue(w).getFolder(server)
        try { x.open(OpenMode.READ_ONLY); if (x.messageCount > 0) runBlocking { x.fetch(x.getMessages(maxOf(1, x.messageCount - 24), x.messageCount, null, null), FetchProfile().apply { add(FetchProfile.Item.FLAGS); add(FetchProfile.Item.ENVELOPE) }, null, 0) } } finally { x.close() }
    } } }.apply { isDaemon = true; start() } }
    try { return work() } finally { on.set(false); all.forEach { it.join(200) } }
}

/** When every mail of [who] that answers was there, in ms from the start; -1: never. */
class Watch(val q: String, val of: List<String>) {
    val at: MutableMap<String, Long> = java.util.concurrent.ConcurrentHashMap(); val start = now()
    private val want = of.associateWith { w -> TRUTH.getValue(q).filter { it.first == w } }
    fun look(f: EumailFind) { val had = EumailSearchCore.together(emptyList(), f.found.toList()).map { Triple(it.account, it.at / 1000, it.subject) }.toSet()
        for (w in of) if (w !in at && want.getValue(w).let { l -> l.isNotEmpty() && l.all { it in had } }) at[w] = now() - start
        if (had.isNotEmpty()) at.putIfAbsent("first", now() - start) }
    fun say(name: String) = println("%-44s first %6s ms   %s".format(name, at["first"] ?: "-", of.joinToString("   ") { "$it ${at[it] ?: "-"}" }))
}
fun watched(q: String, most: Long, until: (Watch) -> Boolean = { false }, during: (EumailFind) -> Unit = {}): Pair<Watch, EumailFind> {
    val watch = Watch(q, WHO); lateinit var f: EumailFind
    f = EumailFind(question(q), WHO.map { w -> EumailFind.Source(w, { folders(w) }, { backend(stores.getValue(w)) }) }, EumailTimes.begin("Search").also { times = it }) { watch.look(f) }
    f.start(); during(f)
    while (f.asking && !until(watch) && now() - watch.start < most) Thread.sleep(20)
    watch.look(f); watch.at["over"] = now() - watch.start
    return watch to f
}

fun bad(mode: File, her: String, check: (String, Boolean) -> Unit) {
    fun Watch.by(w: String, ms: Long) = (at[w] ?: Long.MAX_VALUE) <= ms
    val others = listOf("harbour", "mill", "fen")
    fun before() {
    println("== a poor line, all of it shared, 4 in 100 answers held up 1 to 5 s, and eumail looking for new mail at the same time")
    mode.writeText("loss=0.04 one=1"); fresh()
    checking { old(her, 1000).say("old") }; fresh()
    val (a, fa) = checking { watched(her, 240_000) }; a.say("new"); println("   over after ${a.at["over"]} ms")
    check("something within 10 s, every mail of hers in a minute, nothing given up", a.by("first", 10_000) && WHO.all { a.by(it, 60_000) } && !fa.partly)

    println("== one server takes 20 s over every question"); mode.writeText("loss=0.04 one=1 slow=quay:20"); fresh()
    val (b, fb) = watched(her, 300_000); b.say("new"); println("   over after ${b.at["over"]} ms")
    check("the others do not wait for it", others.all { b.by(it, 40_000) }); check("and it is heard to the end", b.at["quay"] != null && !fb.partly)

    println("== one server lets connect and never says a word"); mode.writeText("loss=0.04 one=1 dead=mill"); fresh()
    val (c, fc) = watched(her, 300_000); c.say("new"); println("   over after ${c.at["over"]} ms")
    check("the others do not wait for it", listOf("harbour", "quay", "fen").all { c.by(it, 60_000) }); check("it is given up within a minute, and said", c.by("over", 60_000) && fc.partly)
    mode.writeText("loss=0.04 one=1"); var t = now(); fc.again(); while (fc.asking) Thread.sleep(20); c.look(fc); println("   asked again once it answers: ${now() - t} ms"); check("and all is there", c.at["mill"] != null && !fc.partly)
    }
    if (System.getenv("EUMAIL_BENCH_ONLY") == null) before() // (any word: from here on, a minute)
    var t = now()
    println("== one server lets no more than two connections in, and the look for new mail has one of them"); mode.writeText("one=1 most=quay:2"); fresh()
    val (d, fd) = checking { watched(her, 240_000) }; d.say("new"); println("   over after ${d.at["over"]} ms"); if (fd.partly) println(EumailTimes.text().lines().take(60).joinToString("\n") { "   $it" }); check("every mail of hers, nothing given up", WHO.all { d.at[it] != null } && !fd.partly)

    println("== typed, and each word given up for the next: nothing of the old ones goes on"); mode.writeText("one=1 slow=quay:20"); fresh()
    for (q in listOf("anna", "invoice", "anna")) watched(q, 700).second.stop()
    val (e, fe) = watched(her, 60_000, { w -> others.all { it in w.at } }); e.say("new"); check("the last one has the lines", others.all { e.by(it, 30_000) }); fe.stop()

    println("== a mail tapped two seconds into a search for a word in very many mails"); mode.writeText("one=1"); fresh()
    var took = 0L
    val (_, fg) = checking { watched("invoice", 60_000, { took > 0 }) { Thread.sleep(2000); EumailFind.tapped.incrementAndGet(); t = now(); fetch("quay", "INBOX", "40", BODY); took = now() - t; EumailFind.tapped.decrementAndGet() } }
    println("   its text after $took ms"); check("within eight seconds", took < 8_000); fg.stop()
}

fun main(args: Array<String>) {
    port = args[0].toInt()
    com.fsck.k9.mail.internet.BinaryTempFileBody.setTempDirectory(File(args[1]).parentFile)
    val nothing = Proxy.newProxyInstance(Logger::class.java.classLoader, arrayOf(Logger::class.java)) { _, _, _ -> null } as Logger
    net.thunderbird.legacy.logging.Log.logger = nothing
    TRUTH = File(args[1]).readLines().map { it.split('\t') }.groupBy({ it[0] }) { Triple(it[1], it[2].toLong(), it[3]) }
    var bad = 0
    fun check(name: String, ok: Boolean) { println((if (ok) "  ok    " else "  FAIL  ") + name); if (!ok) bad++ }
    val her = "anna.berg@birch.invalid"
    if (args.getOrNull(2) == "bad") { bad(File(args[1] + ".mode"), her, ::check); println(if (bad == 0) "PASSED" else "FAILED: $bad"); exitProcess(if (bad == 0) 0 else 1) }

    println("== one person, by address (${TRUTH.getValue(her).size} mails in four accounts); no line open yet")
    fresh(); old(her, 1000).say("old")
    fresh(); val (a, fa) = new(her); a.say("new"); check("every mail of hers, none else", a.missing().isEmpty() && a.ids().size == TRUTH.getValue(her).size && fa.more == 0)
    println("== the same again, lines open")
    old(her, 1000).say("old"); val (b, _) = new(her); b.say("new")
    println("== her name, two words"); fresh(); old("anna berg", 1000).say("old, entered"); fresh(); val (c, fc) = new("anna berg"); c.say("new"); check("every mail of hers", c.missing().isEmpty())
    println("== typed: ann, anna, anna berg, a pause after each (0.7 s; the old way waited 0.6 s of it, the new one 0.35)")
    fresh(); old("anna", 60, wait = false); Thread.sleep(700); old("anna", 60, wait = false); Thread.sleep(700); old("anna berg", 60).say("old, as one types")
    fresh(); new("anna", wait = false).second.let { Thread.sleep(700); it.stop() }; new("anna", wait = false).second.let { Thread.sleep(700); it.stop() }; val (d, _) = new("anna berg"); d.say("new"); check("all of them", d.missing().isEmpty())
    println("== a word in very many mails: invoice (${TRUTH.getValue("invoice").size})")
    fresh(); old("invoice", 1000).say("old"); fresh(); val (e, fe) = new("invoice"); e.say("new, its first pieces"); val n = e.ids().size + fe.more; check("the figure shown is true ($n)", n == TRUTH.getValue("invoice").size)
    val newest = TRUTH.getValue("invoice").map { it.second }.sortedDescending().take(200); check("the newest 200 are there", e.ids().map { it.second }.toSet().containsAll(newest))
    val shown = e.found.values.filter { it.at >= fe.wholeFrom }.map { Triple(it.account, it.at / 1000, it.subject) }.toSet(); val end = shown.minOf { it.second }
    check("the list shown (${shown.size}) has no gap", shown.size >= 200 && TRUTH.getValue("invoice").filter { it.second > end }.all { it in shown })
    while (fe.more > 0) { fe.readMore(); while (fe.asking) Thread.sleep(5) }; e.took(fe.found); check("and the rest as the list goes on", e.missing().isEmpty())

    println("== a mail found in quay is tapped while the search goes on (1.5 s in)")
    val uid = "40"
    fresh(); old("anna", 1000, wait = false); Thread.sleep(1500); var t = now()
    oldPool.submit { fetch("quay", "INBOX", uid, ENV, STRUCT) }.get(); val got = now() - t
    // then its text, through the one queue of everything eumail asks servers: here one ordinary check of each account's Inbox and Sent is under way
    for (w in WHO) for (f in listOf("INBOX", if (w == "harbour") "[Gmail]/Sent Mail" else "Sent")) stores.getValue(w).getFolder(f).let { x -> x.open(OpenMode.READ_ONLY); if (x.messageCount > 0) { val m = x.getMessages(maxOf(1, x.messageCount - 24), x.messageCount, null, null); runBlocking { x.fetch(m, FetchProfile().apply { add(FetchProfile.Item.FLAGS) }, null, 0) } }; x.close() }
    val queue = now() - t - got; fetch("quay", "INBOX", uid, ENV, BODY)
    println("old: on the phone after $got ms, waited $queue ms in the queue, its text after ${now() - t} ms")
    oldTurn++; fresh(); val (_, fg) = new("anna", wait = false); Thread.sleep(1500); t = now(); fetch("quay", "INBOX", uid, BODY); val quick = now() - t
    println("new: its text after $quick ms"); check("under a second and a half", quick < 1500); while (fg.asking) Thread.sleep(20)
    t = now(); fetch("quay", "INBOX", "41", BODY); println("new, once the search is over: ${now() - t} ms")

    println("== every open line is dead (another network)")
    File(args[1] + ".freeze").writeText(""); File(args[1] + ".freeze").setLastModified(System.currentTimeMillis())
    val (h, fh) = new(her); h.say("new"); check("all of them", h.missing().isEmpty() && !fh.partly)
    println("== the same, and the phone slept for an hour")
    for (st in stores.values) { val f = st.javaClass.getDeclaredField("eumailRested"); f.isAccessible = true; @Suppress("UNCHECKED_CAST") (f.get(st) as MutableMap<Any, Long>).let { m -> for (k in m.keys.toList()) m[k] = System.currentTimeMillis() - 3_600_000 } }
    File(args[1] + ".freeze").setLastModified(System.currentTimeMillis())
    val (k, fk) = new(her); k.say("new"); check("all of them", k.missing().isEmpty() && !fk.partly)
    println("== what the page of times would say of the last one (docs/EUMAIL.md §29)")
    val page = EumailTimes.text(); println(page.substringBefore("\n\n").lines().take(24).joinToString("\n") { "   $it" })
    check("no address, name, folder, server or word searched for in any of it", listOf("@", "anna", "berg", "birch", "invoice", "inbox", "sent", "quay", "harbour", "127.0", "localhost").none { it in page.lowercase() } && "folder opened" in page && "signed in" in page)
    println(if (bad == 0) "PASSED" else "FAILED: $bad"); exitProcess(if (bad == 0) 0 else 1)
}
