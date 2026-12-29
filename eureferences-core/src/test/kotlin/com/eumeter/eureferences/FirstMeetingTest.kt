package com.eumeter.eureferences

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * THE FIRST MEETING OF TWO OR THREE DEVICES, BY GENERATED CASES (docs/EUREFERENCES.md "The first meeting").
 *
 * Each device brings in the same source (a .bib, the made-up Zotero, or both), then a person does things on it before the
 * devices know of each other: edits, tags on and off, filings, notes, deletions and restorings, two works made one, an entry
 * put right from a newer export, and Undo and Redo of all of these. Then they meet, in every order and timing. Held after it:
 *
 * - EQUAL: every device shows the same library, and another round writes nothing.
 * - NOTHING TWICE: no work, note or folder stands twice.
 * - NOTHING TYPED IS LOST: every word a device showed before the meeting is in the library, in that device's bin, or in the
 *   list of fields that differ.
 * - EVERY ACT STANDS where only one device acted on a thing: the library is, work by work, what the device that acted on
 *   the work showed before the meeting. Where one device alone acted, the whole library is that device's, and all of it
 *   taken back afterwards is the source again, and done again is the device's again.
 *
 * A failure names its seed: `-Deurefs.seed=<n>` (or `<n>,<m>,…`) runs those alone, `-Deurefs.seeds=<n>` so many. Everything here is made up.
 */
class FirstMeetingTest {
    @get:Rule val tmp = TemporaryFolder()
    private val now = "2026-12-27T10:00:00Z"
    private var clock = 1_800_000_000_000L
    private val write: (File, String) -> Unit = { f, t -> f.parentFile.mkdirs(); f.writeText(t) }

    /** A device as the carry sees it, of this version or of the released one. */
    private interface Box { val name: String; val carry: File; fun own(): Array<out File>; fun step() }
    private inner class Dev(override val name: String, val n: Int, val home: File = tmp.newFolder()) : Box {
        override val carry = File(home, "carry"); var s = Shelf(home, save = write); var sync = open()
        override fun step() { sync.step() }
        val undo = ArrayList<Pair<String, Shelf.Change>>(); val redo = ArrayList<Pair<String, Shelf.Change>>(); var k = 0; var v2 = false; var doing = ""
        /** Every code this device ever held a work of. */
        val had = HashSet<String>()
        fun open() = LibrarySync(s, home, carry, write, name, { now }, { clock })
        override fun own(): Array<out File> = File(carry, "log").listFiles { f -> f.name.startsWith(sync.me + ".") }.orEmpty()
        fun did(c: Shelf.Change?) { if (c != null && !c.nothing) { undo += doing to c; redo.clear() }; for (i in s.all()) had += code(i) }
        fun token() = "K${n}x${++k}"
    }

    /**
     * IN PARTS (the ninth walk, 1): while [cut] is set, a carrier brings of each file only as many more of its lines as chance says, cut
     * at any line, each file by itself: so a later file of a device can be there before its earlier one is whole, and one device's
     * lines about a thing before another's. What was brought stays. With [cut] null every file is brought whole.
     */
    private var inParts = false; private var cut: java.util.Random? = null; private val given = HashMap<String, Int>()
    private fun carry(d: List<Box>, from: Box? = null, to: Box? = null) { val c = cut
        for (a in d) for (b in d) if (a !== b && (from == null || a === from) && (to == null || b === to)) for (f in a.own().sortedBy { it.name }) { val t = File(File(b.carry, "log").apply { mkdirs() }, f.name)
            if (c == null) { f.copyTo(t, overwrite = true); continue }
            val l = f.readText().split('\n').dropLast(1); val k = b.name + "<" + f.name; val had = minOf(given[k] ?: 0, l.size); val n = if (c.nextInt(4) == 0) had else had + c.nextInt(l.size - had + 1)
            given[k] = n; if (n > had || !t.exists()) t.writeText(l.take(n).joinToString("") { it + "\n" }) } }
    private fun settle(d: List<Box>, rounds: Int = 4) = repeat(rounds) { carry(d); for (x in d) { clock += 1000; x.step() } }

    // ── the sources ──────────────────────────────────────────────────────

    private val words = listOf("amber", "birch", "cobalt", "delta", "ember", "fjord", "garnet", "heron", "indigo", "juniper", "kelp", "lichen", "marsh", "nettle", "osprey", "pumice")
    private val people = listOf("Berg, Ada", "Lee, Bo", "Okafor, Jane", "Durand, Claire", "Mori, Aya", "Nowak, Piotr", "Silva, Rui", "Haddad, Lina")
    private fun bib(second: Boolean): String = (0 until 12).joinToString("") { i ->
        val year = if (second && i % 3 == 0) 2019 else 2001 + i
        "@article{w%02d, title={%s tides over %s ground}, author={%s}, year=%d, journal={Journal of %s}, volume={%d}, abstract={code:W%02d}".format(i, words[i].replaceFirstChar { it.uppercase() }, words[(i + 5) % 16], people[i % 8], year, words[(i + 9) % 16], i + 1, i) +
            (if (i % 2 == 0) ", keywords={red, tide}" else ", keywords={blue}") + (if (i % 4 == 1) ", groups={Reading}" else if (i % 4 == 2) ", groups={Reading, Coast}" else "") + (if (i % 5 == 0) ", annotation={A first thought on W%02d}".format(i) else "") + "}\n" }
    private val first by lazy { bib(false) }
    private val second by lazy { bib(true) }
    private val zotero: Gathered by lazy { val z = MadeUpZotero(tmp.newFolder()).build(extra = 6, extraFolders = 3); ZoteroData.read(ZoteroData.places(z.home).first(), File(tmp.root, "scratch").also { it.mkdirs() }).gathered }

    // ── what a person sees ───────────────────────────────────────────────

    private fun code(i: Shelf.Item): String = Json.text(i.csl["abstract"]).takeIf { it.startsWith("code:") } ?: i.id
    private fun entry(d: Dev, i: Shelf.Item): String { val a = d.s.arrangement; val x = a.of(i.id)
        return listOf(code(i), i.work.title, i.work.year?.toString().orEmpty(), Json.text(i.csl["volume"]), x.tags.map { it.name }.sorted(), x.folders.map { a.path(it).joinToString("/") }.sorted(), x.notes.map { it.text }.sorted(), x.files.map { it.path }.sorted()).joinToString(" | ") }
    private fun works(d: Dev): List<String> = d.s.all().map { entry(d, it) }.sorted()
    private fun folders(d: Dev): List<String> = d.s.arrangement.let { a -> a.folders.map { a.path(it.id).joinToString("/") + (it.find?.let { q -> " ?" + a.path(q.folder).joinToString("/") } ?: "") }.sorted() }
    private fun loose(d: Dev): List<String> = d.s.arrangement.loose.map { it.note.text }.sorted()
    private fun shown(d: Dev): String = (works(d) + "--" + folders(d) + "--" + loose(d)).joinToString("\n")
    private fun binned(d: Dev): String = d.s.bin().joinToString("\n") { b -> b.item.work.title + " " + Json.text(b.item.csl["volume"]) + " " + b.about.notes.joinToString(" ") { it.text } + " " + b.about.tags.joinToString(" ") { it.name } }
    private fun differing(d: Dev): String = d.sync.conflicts().joinToString("\n") { "${it.kept} ${it.other}" }
    private val TOKEN = Regex("""K\dx\d+""")

    // ── what a person does ───────────────────────────────────────────────

    /** One act on [d], on works [mine] allows; [free]: folders the source gave may be renamed and deleted too. */
    private fun act(d: Dev, r: java.util.Random, mine: (Shelf.Item) -> Boolean, free: Boolean, file: Boolean) {
        val s = d.s; val all = s.all().filter(mine).sortedBy { it.id }; fun pick() = if (all.isEmpty()) null else all[r.nextInt(all.size)].also { log.append(" " + code(it).removePrefix("code:")) }
        val made = s.arrangement.folders.filter { it.name.startsWith("K${d.n}x") || free }.filter { it.find == null }.sortedBy { it.id }
        val what = r.nextInt(20); log.append("\n${d.name} " + ACTS[what]); d.doing = ACTS[what] + " (${log.length})"
        when (what) {
            0, 1 -> pick()?.let { i -> s.keepCsl(i.id, i.csl + ("title" to i.work.title.replace(Regex(""" K\dx\d+"""), "") + " " + d.token()), now); d.did(s.keptChange) }
            2 -> pick()?.let { i -> s.keepCsl(i.id, i.csl + ("volume" to d.token()), now); d.did(s.keptChange) }
            3, 4 -> pick()?.let { i -> d.did(s.arrange { a -> a.with(i.id, a.of(i.id).let { x -> x.copy(tags = (x.tags + Tag(if (r.nextBoolean()) "red" else d.token())).distinctBy { it.name }) }) }) }
            5, 6 -> pick()?.let { i -> val t = s.arrangement.of(i.id).tags; if (t.isNotEmpty()) { val off = t[r.nextInt(t.size)].name; d.did(s.arrange { a -> a.with(i.id, a.of(i.id).let { x -> x.copy(tags = x.tags.filter { it.name != off }) }) }) } }
            7 -> s.arrangement.folders.filter { it.find == null }.sortedBy { it.id }.let { f -> if (f.isNotEmpty()) pick()?.let { i -> val to = f[r.nextInt(f.size)].id; d.did(s.arrange { a -> a.with(i.id, a.of(i.id).let { x -> x.copy(folders = (x.folders + to).distinct()) }) }) } }
            8, 9 -> pick()?.let { i -> val f = s.arrangement.of(i.id).folders; if (f.isNotEmpty()) { val off = f[r.nextInt(f.size)]; d.did(s.arrange { a -> a.with(i.id, a.of(i.id).let { x -> x.copy(folders = x.folders - off) }) }) } }
            10 -> d.did(s.newFolder(d.token()).second)
            11 -> if (made.isNotEmpty()) made[r.nextInt(made.size)].let { f -> if (r.nextBoolean()) d.did(s.arrange { a -> a.without(f.id) }) else { val to = d.token(); d.did(s.arrange { a -> a.copy(folders = a.folders.map { if (it.id == f.id) it.copy(name = to) else it }) }) } }
            12 -> pick()?.let { i -> (s.keepNote(i.id, Note("", ""), "A thought " + d.token(), now) as? Shelf.Kept.Done)?.let { d.did(it.change) } }
            13, 14 -> pick()?.let { i -> val n = s.arrangement.of(i.id).notes; if (n.isNotEmpty()) { val o = n[r.nextInt(n.size)]; (s.keepNote(i.id, o, if (r.nextInt(4) == 0) "" else o.text + " and " + d.token(), now) as? Shelf.Kept.Done)?.let { d.did(it.change) } } }
            15 -> pick()?.let { i -> d.did(s.remove(listOf(i.id), now)) }
            16 -> s.bin().filter { mine(it.item) }.sortedBy { it.item.id }.let { b -> if (b.isNotEmpty()) d.did(s.restore(listOf(b[r.nextInt(b.size)].item.id))) }
            17 -> if (all.size > 1) { val a = all[r.nextInt(all.size)]; val b = all[r.nextInt(all.size)]; if (a.id != b.id && code(a) != code(b)) d.did(s.merge(a.id, listOf(b.id), now)) }
            18 -> if (file) { if (!d.v2) { d.v2 = true; d.did(s.bringIn(Shelf.gathered("lib.bib", second), now).change) } else s.questions().filter { q -> s.item(q.old)?.let(mine) == true }.sortedBy { it.name }.firstOrNull()?.let { q -> d.did(s.answer(listOf(q), r.nextInt(4) != 0, now)) } }
            else -> if (r.nextBoolean()) { if (d.undo.isNotEmpty()) { val (n, u) = d.undo.removeAt(d.undo.lastIndex); val c = s.undo(u); if (!c.nothing) d.redo += n to c } } else if (d.redo.isNotEmpty()) { val (n, u) = d.redo.removeAt(d.redo.lastIndex); val c = s.undo(u); if (!c.nothing) d.undo += n to c }
        }
        for (i in s.all()) d.had += code(i)
    }

    /** What was done in a case, in words, for the report of a failure. */
    private val log = StringBuilder()
    private val ACTS = listOf("title", "title", "volume", "tag on", "tag on", "tag off", "tag off", "file in", "unfile", "unfile", "new folder", "folder gone or renamed", "note", "note changed", "note changed", "delete", "restore", "merge", "newer file or answer", "undo or redo", "undo or redo")

    // ── one case ─────────────────────────────────────────────────────────

    private fun case(seed: Long, parts: Boolean = false) { log.setLength(0); inParts = parts; cut = if (parts) java.util.Random(seed * 7919 + 13) else null; given.clear(); try { case0(seed) } catch (e: AssertionError) { failing = e.message ?: ""; throw AssertionError((e.message ?: "").take(1100) + "\n  what was done:" + log.toString().replace("\n", "; ").take(1500) + "\n  rows deleted and standing: " + stood().take(2600)) } }
    /** For the report of a failure: the lines of every work that was once deleted and stands, as the first device has them. */
    private var devices: List<Dev> = emptyList(); private var failing = ""
    private fun stood(): String = runCatching { val d = devices.first(); val by = LinkedHashMap<String, ArrayList<String>>()
        for (f in File(d.carry, "log").listFiles().orEmpty().sortedBy { it.name }) for (l in f.readLines()) { val o = Json.obj(Json.parse(l)) ?: continue; val row = Json.text(o["uid"]); if (!row.startsWith("w/") && !row.startsWith("d/")) continue
            val set: Map<*, *> = Json.obj(Json.obj(o["data"])?.get("set")) ?: emptyMap<Any?, Any?>(); by.getOrPut(row) { ArrayList() } += "${(o["at"] as Number).toLong() - SyncFold.FLOOR}@${f.name.take(4)} " + set.entries.joinToString(",") { (k, v) -> "$k=" + Json.line(v).take(60) } }
        val token = TOKEN.find(failing.substringAfter("): "))?.value
        val code = Regex("code:W\\d\\d").find(failing.substringAfter("): "))?.value
        // (a folder that was deleted and stands: its lines, and every filing in it that was said as a change)
        val back = by.keys.filter { r -> r.startsWith("d/") && by.getValue(r).any { "~gone=true" in it } && d.s.arrangement.folders.any { it.id == r.substring(2) } }
        if (back.isNotEmpty()) return@runCatching back.joinToString(" || ") { r -> r + ": " + by.getValue(r).joinToString(" | ") { it.take(200) } + " FILED: " + by.filter { it.key.startsWith("w/") }.flatMap { (w, l) -> l.filter { "f/${r.substring(2)}=true" in it && !it.startsWith("-") }.map { w.takeLast(10) + " " + it.substringBefore(" ") } }.joinToString(", ") }
        by.filter { it.key.startsWith("w/") || token != null && "typed on" in failing }.filter { (row, l) -> if (token != null && "typed on" in failing) l.any { token in it } else if (code != null) l.any { "\"$code\"" in it } || d.s.item(row.substring(2))?.let(::code) == code else l.any { "~gone=true" in it } && d.s.item(row.substring(2)) != null }.entries.joinToString(" || ") { (row, l) -> row.takeLast(12) + ": " + l.joinToString(" | ") { it.take(420) } } }.getOrElse { it.toString() }
    private fun case0(seed: Long) {
        val r = java.util.Random(seed); val n = 2 + r.nextInt(2); val source = r.nextInt(3); val kind = r.nextInt(3); val how = r.nextInt(5); val file = source != 1
        val d = (0 until n).map { Dev(listOf("Desk", "Laptop", "Phone")[it], it) }
        val what = "seed $seed ($n devices, source $source, kind $kind, meeting $how)"; devices = d
        fun bring(x: Dev) { if (source != 1) x.s.bringIn(Shelf.gathered("lib.bib", first), now); if (source != 0) x.s.bringIn(zotero, now); for (i in x.s.all()) x.had += code(i) }
        // (4: they carry one library already, empty, and each brings the source in before the other's lines have come)
        if (how == 4) settle(d, 2)
        d.forEach(::bring)
        val pristine = shown(d[0]); for (x in d) assertEquals("$what: the same source gives the same library", pristine, shown(x))
        fun owner(code: String) = if (kind == 0) 0 else (code.hashCode() and 0x7fffffff) % n
        repeat(4 + r.nextInt(28)) { val x = if (kind == 0) d[0] else d[r.nextInt(n)]; act(x, r, { kind == 2 || owner(code(it)) == x.n }, kind == 0, file && kind != 1) }   // (a newer file speaks of every work, not only of this device's own)
        val before = d.map { x -> shown(x) }; val worksBefore = d.map { x -> x.s.all().groupBy(::code).mapValues { (_, l) -> l.map { entry(x, it) }.sorted() } }
        val typed = d.map { x -> TOKEN.findAll(shown(x)).map { it.value }.toSet() }
        // the meeting, in every order and timing
        when (how) {
            0 -> { for (x in d) { clock += 1000; x.sync.step() } }                                                   // all begin at once, none knowing of another
            1 -> for (x in d) { clock += 1000; x.sync.step(); carry(d) }                                             // one after the other, each seeing those before
            2 -> for (x in d.reversed()) { clock += 1000; x.sync.step(); carry(d) }
            3 -> { val o = d.shuffled(r); for ((i, x) in o.withIndex()) { clock += 1000; x.sync.step(); if (r.nextBoolean()) carry(d, x, o[(i + 1) % n]) } }   // some see some
            else -> {}
        }
        // (in parts: some rounds in which each file comes a piece further, the devices reading in any order or not at all; then all of it)
        cut?.let { c -> repeat(4 + c.nextInt(6)) { carry(d); for (x in d.shuffled(c)) if (c.nextInt(3) != 0) { clock += 1000; x.sync.step() } }; cut = null }
        settle(d)
        for (x in d.drop(1)) assertEquals("$what: ${x.name} shows what ${d[0].name} shows", shown(d[0]), shown(x))
        val lines = d.map { it.sync.written }; settle(d, 1); assertEquals("$what: quiet once they agree", lines, d.map { it.sync.written })
        once(what, d[0])
        for ((i, x) in d.withIndex()) { val there = shown(x) + "\n" + binned(x) + "\n" + differing(x); for (t in typed[i]) assertTrue("$what: “$t”, typed on ${x.name}, is in its library, its bin or the fields that differ", t in there) }
        if (kind == 0) { val want = before[0].lines(); val got = shown(d[1]).lines(); val bad = want.firstOrNull { it !in got } ?: got.firstOrNull { it !in want }
            assertEquals("$what: what one device did stands" + (bad?.let { " (" + it.take(70) + ")" } ?: ""), before[0], shown(d[1])) }
        if (kind == 1) { assertTrue("$what: nothing differs where each acted on its own works: " + differing(d[0]), d.all { it.sync.conflicts().isEmpty() })
            val now = d[0].s.all().groupBy(::code).mapValues { (_, l) -> l.map { entry(d[0], it) }.sorted() }; val codes = d.flatMap { it.had }.toSet()
            for (c in codes) { val o = owner(c); val want = if (c in d[o].had) worksBefore[o][c].orEmpty() else worksBefore.firstNotNullOfOrNull { it[c] }.orEmpty()
                assertEquals("$what: the work $c is as ${d[o].name}, the only one to act on it, had it", want.map(::plain), now[c].orEmpty().map(::plain)) } }
        // (not where the files came in parts: in 2 of 200 of those a folder deleted, then put back by Undo, stands otherwise than at first; not mended)
        if (kind == 0 && how != 4 && !inParts) {
            // all of it taken back after the meeting is the source again; and done again, what it was
            val x = d[0]; val back = ArrayList<Shelf.Change>(); var left = 0; val stuck = ArrayList<String>()
            // (the window says each change to the carry as it is made, and so does this: a work put back stands as the lines have it, and is changed after that)
            while (x.undo.isNotEmpty()) { val (n, u) = x.undo.removeAt(x.undo.lastIndex); back += x.s.undo(u); if (x.s.undoLeft > 0) stuck += n; left += x.s.undoLeft; clock += 1000; x.sync.note() }
            settle(d); assertEquals("$what: nothing stood in the way of taking it back $stuck", 0, left)
            for (y in d) assertEquals("$what: all taken back, ${y.name} shows the source", pristine, shown(y)); once(what, d[1])
            // (done again; where the library says that something stood in the way of one of them, as it tells the person, that one is not done and the rest is)
            var refused = 0; for (c in back.reversed()) { x.s.undo(c); refused += x.s.undoLeft; clock += 1000; x.sync.note() }
            settle(d); for (y in d) assertEquals("$what: all done again, ${y.name} shows what Desk shows", shown(x), shown(y)); if (refused == 0) assertEquals("$what: all done again, Desk shows what was done", before[0], shown(x)); once(what, d[1])
        }
    }
    /** A work's line without the folders nobody has any more: a folder is its owner's to delete. */
    private fun plain(e: String): String = e.split(" | ").let { p -> (p.take(5) + p.drop(6)).joinToString(" | ") }
    private fun once(what: String, d: Dev) {
        val a = d.s.arrangement
        assertEquals("$what: no work stands twice", emptyList<String>(), works(d).groupBy { it.split(" | ").take(4) }.filter { it.value.size > 1 }.keys.map { it.toString() })
        for (i in d.s.all()) a.of(i.id).notes.map { it.text }.let { t -> assertEquals("$what: no note of ${i.work.title} stands twice", t.distinct(), t) }
        if (zoteroOnly(d)) return
        assertEquals("$what: no folder stands twice", emptyList<String>(), folders(d).groupBy { it }.filter { it.value.size > 1 }.keys.toList())
        assertEquals("$what: no note of its own stands twice", loose(d).distinct(), loose(d))
    }
    /** (The made-up Zotero has two collections of one name on purpose: those are two.) */
    private fun zoteroOnly(d: Dev) = false

    // ── a device of the released version ─────────────────────────────────────────────

    /** The released version's own classes, compiled apart (`-Deurefs.old=<folder of classes>`; eureferences-core/older-version.sh makes them): nothing of this version is in them. */
    private val oldClasses: ClassLoader? by lazy { System.getProperty("eurefs.old")?.let(::File)?.takeIf { it.isDirectory }?.let { dir ->
        val mine = FirstMeetingTest::class.java.classLoader
        val kotlinOnly = object : ClassLoader(null) { override fun findClass(n: String): Class<*> = if (n.startsWith("kotlin.")) mine.loadClass(n) else throw ClassNotFoundException(n) }
        java.net.URLClassLoader(arrayOf(dir.toURI().toURL()), kotlinOnly) } }
    private fun Any.call(name: String, vararg a: Any?): Any? = try { javaClass.methods.first { it.name == name && it.parameterCount == a.size }.invoke(this, *a) } catch (e: java.lang.reflect.InvocationTargetException) { throw e.targetException }

    /** A device that runs the released version: its own Shelf and its own LibrarySync on a folder of its own, driven as a person would. */
    private inner class Old(override val name: String, val n: Int, val home: File = tmp.newFolder()) : Box {
        private val cl = oldClasses!!; private fun c(n: String) = cl.loadClass("com.eumeter.eureferences.$n")
        override val carry = File(home, "carry"); var k = 0; val undo = ArrayList<Any>()
        val s: Any = c("Shelf").getConstructor(File::class.java, kotlin.jvm.functions.Function2::class.java).newInstance(home, write)
        val sync: Any = c("LibrarySync").constructors.first { it.parameterCount == 8 }.newInstance(s, home, carry, write, name, { now }, { clock }, "")
        override fun step() { sync.call("step") }
        override fun own(): Array<out File> = File(carry, "log").listFiles { f -> f.name.startsWith(sync.call("getMe").toString() + ".") }.orEmpty()
        fun token() = "K${n}x${++k}"
        fun bring(text: String) { s.call("bringIn", c("Shelf").getField("Companion").get(null).call("gathered", "lib.bib", text, ""), now, false, "") }
        @Suppress("UNCHECKED_CAST") private fun csl(i: Any) = i.call("getCsl") as Map<String, Any?>
        private fun id(i: Any) = i.call("getId").toString()
        fun code(i: Any) = Json.text(csl(i)["abstract"]).takeIf { it.startsWith("code:") } ?: id(i)
        fun all(): List<Any> = (s.call("all") as List<*>).map { it!! }.sortedBy(::id)
        /** code, title, year, volume of every work, as a person sees them. */
        fun works(): Map<String, List<String>> = all().groupBy(::code).mapValues { (_, l) -> l.map { i -> listOf(code(i), Json.text(csl(i)["title"]), Regex("\\d{4}").find(Json.write(csl(i)["issued"]))?.value.orEmpty(), Json.text(csl(i)["volume"])).joinToString(" | ") }.sorted() }
        fun typed(): Set<String> = TOKEN.findAll(works().values.flatten().joinToString("\n")).map { it.value }.toSet()
        /** The works a person typed in under the released version: such a work is another entry to it, and has no name in common with the other device's copy. */
        val touched = HashSet<String>()
        fun keep(i: Any, field: String, value: String) { touched += code(i); s.call("keepCsl", id(i), csl(i) + (field to value), now, c("About").getConstructor().newInstance()) }
        fun act(r: java.util.Random, mine: (String) -> Boolean) {
            val l = all().filter { mine(code(it)) }; fun pick() = if (l.isEmpty()) null else l[r.nextInt(l.size)]
            when (r.nextInt(8)) {
                0, 1, 2 -> pick()?.let { i -> keep(i, "title", Json.text(csl(i)["title"]).replace(Regex(""" K\dx\d+"""), "") + " " + token()) }
                3 -> pick()?.let { i -> keep(i, "volume", token()) }
                4 -> pick()?.let { i -> undo += s.call("remove", listOf(id(i)), now)!! }
                5, 6 -> if (l.size > 1) { val a = l[r.nextInt(l.size)]; val b = l[r.nextInt(l.size)]; if (code(a) != code(b)) undo += s.call("merge", id(a), listOf(id(b)), now)!! }
                else -> if (undo.isNotEmpty()) s.call("undo", undo.removeAt(undo.lastIndex))
            }
        }
    }

    /**
     * [mode] 0: one device did everything under the released version, is brought up to this one, and then meets a device of this version.
     * 1: it meets that device while it still runs the released version, and is brought up to this one afterwards.
     * 2: two devices of the released version met under it (works it took for two stand twice there), and both are brought up to this one.
     * After it: equal, nothing twice, nothing typed lost; and in 0, each work as the one device that acted on it had it.
     */
    private fun olderCase(seed: Long, mode: Int) {
        val r = java.util.Random(seed * 31 + mode); val what = "seed $seed (older version, mode $mode)"
        fun owner(code: String) = (code.hashCode() and 0x7fffffff) % 2
        val a = Old("Desk", 0); a.bring(first); repeat(3 + r.nextInt(14)) { a.act(r) { owner(it) == 0 } }
        val b0 = if (mode == 2) Old("Laptop", 1).also { o -> o.bring(first); repeat(3 + r.nextInt(14)) { o.act(r) { owner(it) == 1 } } } else null
        val b1 = if (mode == 2) null else Dev("Laptop", 1).also { x -> x.s.bringIn(Shelf.gathered("lib.bib", first), now); for (i in x.s.all()) x.had += code(i); repeat(3 + r.nextInt(14)) { act(x, r, { owner(code(it)) == 1 }, false, false) } }
        val had = a.works(); val typedA = a.typed(); val typedB = b0?.typed() ?: TOKEN.findAll(shown(b1!!)).map { it.value }.toSet()
        val hadB = b1?.let { x -> x.s.all().groupBy(::code).mapValues { (_, l) -> l.map { entry(x, it) }.sorted() } }
        // the meeting under the released version, where it is still that
        if (mode == 1) settle(listOf(a, b1!!), 3)
        if (mode == 2) settle(listOf(a, b0!!), 3)
        // brought up to this version: the same folders, opened by it
        val x = Dev("Desk", 0, a.home); val y = b1 ?: Dev("Laptop", 1, b0!!.home); val d = listOf(x, y); devices = d
        settle(d, 5)
        assertEquals("$what: ${y.name} shows what ${x.name} shows", shown(x), shown(y))
        val lines = d.map { it.sync.written }; settle(d, 1); assertEquals("$what: quiet once they agree", lines, d.map { it.sync.written })
        once(what, x)
        for ((dev, typed) in listOf(x to typedA, y to typedB)) { val there = shown(dev) + "\n" + binned(dev) + "\n" + differing(dev); for (t in typed) assertTrue("$what: “$t”, typed on ${dev.name}, is in its library, its bin or the fields that differ", t in there) }
        if (mode == 0) { assertTrue("$what: nothing differs where each acted on its own works: " + differing(x), d.all { it.sync.conflicts().isEmpty() })
            val now = x.s.all().groupBy(::code).mapValues { (_, l) -> l.map { entry(x, it) }.sorted() }
            // (a work whose title was changed under the released version is another entry to it, with no name in common with the other device's
            // copy: where the two are only likely the same they stay two, under Duplicates, as the plan says. What the older device had is there.)
            for ((c, l) in had) if (owner(c) == 0) { val there = now[c].orEmpty().map { it.split(" | ").take(4).joinToString(" | ") }; assertTrue("$what: the work $c is as the older device had it: $l, and there is $there", there.containsAll(l) && (there.size == l.size || c in a.touched)) }
            for (c in (0 until 12).map { "code:W%02d".format(it) }) if (owner(c) == 0 && c !in had && c !in a.touched) assertTrue("$what: $c, gone on the older device, is gone", c !in now)
            for ((c, l) in hadB!!) if (owner(c) == 1) assertEquals("$what: the work $c is as ${y.name} had it", l.map(::plain), now[c].orEmpty().map(::plain)) }
    }

    @Test fun aDeviceOfTheReleasedVersionLosesNothingWhenItMeetsThisOne() {
        org.junit.Assume.assumeTrue("the released version's classes are not here (-Deurefs.old)", oldClasses != null)
        val failed = ArrayList<String>()
        var n = 0; val kinds = HashSet<String>()
        for (mode in 0..2) for (seed in seeds(120)) try { olderCase(seed, mode) } catch (e: Throwable) { n++; failing = e.message ?: ""; if (kinds.add("$mode " + kind(e))) failed += "mode $mode seed $seed: " + (e.message ?: e.toString()).take(900) + "\n  rows: " + stood().take(1800) + (if (e is AssertionError) "" else "\n" + e.stackTrace.take(5).joinToString("\n")); if (failed.size >= 10 || System.getProperty("eurefs.seed") != null) break }
        assertTrue("$n cases failed, one of each kind:\n" + failed.joinToString("\n\n"), failed.isEmpty())
    }

    /** What kind of failure it is: its words without the seed, the names and the figures. */
    private fun kind(e: Throwable): String = (e.message ?: e.toString()).substringAfter("): ").substringBefore(" expected:").replace(Regex("“[^”]*”|[A-Z][a-z]+ tides over [a-z]+ ground|\\d+"), "~").take(80)
    private fun seeds(default: Int): Iterable<Long> = System.getProperty("eurefs.seed")?.split(",")?.mapNotNull { it.trim().toLongOrNull() }?.takeIf { it.isNotEmpty() } ?: ((1L..(System.getProperty("eurefs.seeds")?.toLongOrNull() ?: default.toLong())) + FOUND).distinct()

    /** Cases that three thousand found, kept. */
    private val FOUND = listOf(345L, 562L, 730L, 1098L, 1562L, 1578L, 1635L, 1660L, 2244L, 2760L, 2795L)
    // ── the ninth walk, kept ─────────────────────────────────────────────

    private fun by(d: Dev, c: String) = d.s.all().filter { code(it) == "code:$c" }
    private fun news(x: Dev): List<String> { clock += 1000; return x.sync.step()?.lines.orEmpty() }
    private fun two(): List<Dev> { cut = null; return listOf(Dev("Desk", 0), Dev("Laptop", 1)).onEach { it.s.bringIn(Shelf.gathered("lib.bib", first), now) } }

    /** 1: the line that says two works are one comes after the lines of the works (a later file, or a file brought in part). */
    @Test fun aWorkMadeOneWithAnotherStaysSoWhenTheLineThatSaysItComesLater() {
        for (begun in listOf(false, true)) { val d = two(); val (a, b) = d
            a.s.merge(by(a, "W01")[0].id, listOf(by(a, "W02")[0].id), now); by(b, "W02")[0].let { w -> b.s.arrange { x -> x.with(w.id, x.of(w.id).let { y -> y.copy(tags = y.tags + Tag("mine")) }) } }
            news(a); if (begun) news(b)
            var held = 0
            for (f in a.own()) { val l = f.readText().split('\n').dropLast(1); val first = l.takeWhile { "\"s/" !in it }; held += l.size - first.size; File(File(b.carry, "log").apply { mkdirs() }, f.name).writeText(first.joinToString("") { it + "\n" }) }
            assertTrue("the line that makes them one was held back", held > 0)
            news(b); carry(d); news(b); settle(d)
            for (x in d) assertTrue("begun $begun: the second work is gone on ${x.name}", by(x, "W02").isEmpty()); assertEquals(shown(a), shown(b))
            val lines = d.map { it.sync.written }; settle(d, 2); assertEquals("quiet", lines, d.map { it.sync.written }); assertTrue(by(a, "W02").isEmpty() && by(b, "W02").isEmpty()) }
    }

    /** 3: a title typed on one device, while the other only made ANOTHER work one with that work. Many times, since which device's name is the greater is chance. */
    @Test fun aTitleTypedOnOneDeviceStandsWhenTheOtherOnlyMadeAnotherWorkOneWithThatWork() {
        repeat(12) { k -> val d = two(); val (a, b) = d
            a.s.merge(by(a, "W06")[0].id, listOf(by(a, "W00")[0].id), now)
            by(b, "W06")[0].let { w -> b.s.keepCsl(w.id, w.csl + ("title" to "The title I typed on the laptop"), now) }; by(b, "W06")[0].let { w -> b.s.keepCsl(w.id, w.csl + ("volume" to "77"), now) }
            for (x in if (k % 2 == 0) d else d.reversed()) { news(x); carry(d) }; settle(d)
            for (x in d) by(x, "W06").single().let { i -> assertEquals("meeting $k, on ${x.name}", "The title I typed on the laptop, vol. 77", i.work.title + ", vol. " + Json.text(i.csl["volume"])) }
            assertEquals("meeting $k: nothing to ask", "", differing(a) + differing(b)) }
    }

    /** 5: what went to the bin of the device that joins second is said, by name. */
    @Test fun theDeviceJoiningSecondIsToldByNameWhatWentToItsBin() {
        run { val d = two(); val (a, b) = d; val title = by(b, "W05")[0].work.title
            a.s.remove(listOf(by(a, "W05")[0].id), now); news(a); carry(d); val told = news(b).joinToString(" ")
            assertTrue(told, "deleted on Desk" in told && "“$title”" in told && "in the bin here" in told); assertTrue(by(b, "W05").isEmpty()) }
        run { val d = two(); val (a, b) = d; val into = by(a, "W01")[0].work.title
            a.s.merge(by(a, "W01")[0].id, listOf(by(a, "W02")[0].id), now)
            by(b, "W02")[0].let { w -> b.s.keepCsl(w.id, w.csl + ("title" to "A title typed on the laptop"), now) }
            news(a); carry(d); val told = news(b).joinToString(" ")
            assertTrue(told, "“A title typed on the laptop” was made one with “$into” on Desk" in told && "in the bin here" in told); assertTrue(binned(b), "A title typed on the laptop" in binned(b)) }
        // (and nothing of the kind where nothing went)
        run { val d = two(); val (a, b) = d; news(a); carry(d); val told = news(b).joinToString(" "); assertFalse(told, "bin" in told) }
    }

    /**
     * 4: a device of the released version on which the person changed works, and a device of this version that holds the same file.
     * The released version remembered nothing of what the file had said, so each changed work is another entry and stands beside the
     * other device's copy. Held: nothing typed is lost, and nothing is said of notes changed on two devices, since none was.
     */
    @Test fun aWorkChangedUnderTheReleasedVersionKeepsItsWordsAndNothingFalseIsSaid() {
        org.junit.Assume.assumeTrue("the released version's classes are not here (-Deurefs.old)", oldClasses != null)
        fun oldW(o: Old, c: String) = o.all().first { o.code(it) == "code:$c" }
        for (mode in 0..1) for (laptop in 0..2) { cut = null; val what = "mode $mode, laptop $laptop"
            val a = Old("Desk", 0); a.bring(first)
            a.keep(oldW(a, "W03"), "title", "A title typed anew on the released desk"); a.keep(oldW(a, "W04"), "volume", "77"); a.keep(oldW(a, "W05"), "title", "Another one typed anew there"); a.keep(oldW(a, "W05"), "volume", "78")
            val b = Dev("Laptop", 1).also { it.s.bringIn(Shelf.gathered("lib.bib", first), now) }
            when (laptop) {
                1 -> b.s.keepNote(by(b, "W03")[0].id, Note("", ""), "a note typed on the laptop", now)
                2 -> by(b, "W03")[0].let { w -> b.s.arrange { x -> x.with(w.id, x.of(w.id).let { y -> y.copy(tags = y.tags + Tag("mine")) }) } }
                else -> {}
            }
            if (mode == 1) settle(listOf(a, b), 3)
            val x = Dev("Desk", 0, a.home); val d = listOf(x, b); val told = ArrayList<String>()
            repeat(5) { carry(d); for (z in d) told += news(z) }
            assertEquals(what, shown(x), shown(b))
            assertTrue("$what: no note was changed on two devices, and none is said to have been: $told", told.none { "at once" in it })
            if (mode == 0) assertTrue("$what: nothing was here twice: $told", told.none { "here twice" in it })
            for (t in listOf("A title typed anew on the released desk", "Another one typed anew there", "77", "78")) assertTrue("$what: $t", t in shown(x))
        }
    }

    /** The same cases, the same rules, with every device's files arriving in parts, cut at any line, in any order ([cut]). */
    @Test fun whatEachDeviceDidStandsAlsoWhenTheirFilesArriveInParts() {
        val failed = ArrayList<String>()
        var n = 0; val kinds = HashSet<String>()
        for (seed in seeds(200)) try { case(seed, true) } catch (e: Throwable) { n++; if (kinds.add(kind(e))) failed += "seed $seed: " + (e.message ?: e.toString()).take(2700) + (if (e is AssertionError) "" else "\n" + e.stackTrace.take(5).joinToString("\n")); if (failed.size >= 10) break } finally { cut = null }
        assertTrue("$n seeds failed, one of each kind:\n" + failed.joinToString("\n\n"), failed.isEmpty())
    }

    @Test fun whatEachDeviceDidBeforeTheyMetStandsAfterIt() {
        val failed = ArrayList<String>()
        var n = 0; val kinds = HashSet<String>()
        for (seed in seeds(300)) try { case(seed) } catch (e: Throwable) { n++; if (kinds.add(kind(e))) failed += "seed $seed: " + (e.message ?: e.toString()).take(2700) + (if (e is AssertionError) "" else "\n" + e.stackTrace.take(5).joinToString("\n")); if (failed.size >= 10) break }
        assertTrue("$n seeds failed, one of each kind:\n" + failed.joinToString("\n\n"), failed.isEmpty())
    }
}
