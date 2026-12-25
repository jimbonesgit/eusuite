package com.eumeter.eureferences.desktop

import com.eumeter.eureferences.shared.*

import com.eumeter.eureferences.ZoteroFetch
import androidx.compose.ui.input.pointer.PointerEventType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.concurrent.Executor

/**
 * HOW FAST THE WINDOW IS with five thousand made-up works in three hundred folders (Jim, 2026-12-23: "laggy", not
 * "snappy smooth the way even zotero is"). Each figure is what one act costs from the event to the picture: the store's
 * own work for it, done where the test stands, and the frames that draw it. Printed as lines that start with SPEED;
 * the ceilings asserted are loose, there to catch a list that has become slow again, not to grade a machine.
 * The long form (every figure, more rounds) runs when EUREFERENCES_SPEED is set.
 */
class SpeedTest {
    @get:Rule val tmp = TemporaryFolder()
    private val now = Executor { it.run() }
    private val side = object : Side {
        override fun pickFiles(title: String, several: Boolean, done: (List<File>) -> Unit) = done(emptyList())
        override fun saveFile(title: String, suggested: File, done: (File?) -> Unit) = done(null)
        override fun copy(plain: String, html: String?) {}
        override fun open(address: String) {}
        override fun worker(name: String) = now
    }
    private val never = ZoteroFetch { throw AssertionError("asked $it") }
    private val families = listOf("Okafor", "Tanaka", "Brandt", "Lindqvist", "Marchetti", "Ferreira", "Nowak", "Vries", "Haddad", "Kowalczyk", "Nguyen", "Ibekwe", "Sato", "Holt", "Pereira", "Moreau", "Adeyemi")
    private val nouns = listOf("memory", "sediment", "archive", "ledger", "shore", "estuary", "record", "current", "core", "harbour", "gull", "tide", "silt")
    private val adj = listOf("Slow", "Tidal", "Hidden", "Quiet", "Shifting", "Buried", "Drifting", "Measured", "Borrowed", "Uncounted")
    private val topics = listOf("Sediment", "Tides", "Archives", "Memory", "Estuaries", "Ledgers", "Gulls", "Harbours", "Silt", "Shorelines", "Cores", "Currents")

    private fun bib(n: Int) = (0 until n).joinToString("\n") { i ->
        "@article{w$i, author = {${families[i % families.size]}, A. and ${families[(i * 13 + 5) % families.size]}, B.}, title = {${adj[i % adj.size]} ${nouns[(i / 7) % nouns.size]} of the ${nouns[(i * 3) % nouns.size]}, part $i}, " +
            "journal = {Journal of ${topics[i % topics.size]}}, year = {${1975 + i % 50}}, volume = {${i % 90 + 1}}, pages = {${i % 400 + 1}--${i % 400 + 12}}, doi = {10.5555/made.up.$i}}" }

    private fun median(l: List<Double>) = l.sorted()[l.size / 2]
    private val said = ArrayList<String>()
    private fun say(what: String, l: List<Double>): Double { val m = median(l); said += "SPEED %-44s median %7.1f ms   worst %7.1f ms   (%d times)".format(what, m, l.max(), l.size); return m }

    @Test fun `five thousand works in three hundred folders, measured`() {
        val long = System.getenv("EUREFERENCES_SPEED") != null; val works = 5000; val dir = File(tmp.root, "data")
        // the library, made once
        run {
            val s = Store(dir, side, now, now, never); s.fromText(bib(works)); assertEquals(works, s.rows.size)
            val ids = s.rows.map { it.id }; val folders = ArrayList<String>()
            for (n in 0 until 300) s.newFolder("${topics[n % topics.size]} ${n / topics.size + 1}", if (n < 12) "" else folders[(n * 7) % minOf(folders.size, n / 3 + 1)]) { folders += it }
            // each folder in one act, as a selection dragged onto it is
            val t = System.nanoTime()
            for ((n, f) in folders.withIndex()) s.file(ids.filterIndexed { i, _ -> i % 5 != 0 && i % folders.size == n }.toSet(), f)
            said += "SPEED %-44s median %7.1f ms".format("works filed into a folder (one drop)", (System.nanoTime() - t) / 1e6 / folders.size)
        }
        // what follows each change away from the window's thread: preprints looked for among all the works (the figure above holds it,
        // the test's worker being the test itself)
        run { val sh = com.eumeter.eureferences.Shelf(dir) { _, _ -> }; say("after a change, aside: preprints looked for", (1..5).map { val t = System.nanoTime(); sh.versionPairs(); (System.nanoTime() - t) / 1e6 }) }
        // opened as the program opens it
        var t = System.nanoTime(); val s = Store(dir, side, now, now, never); val opened = (System.nanoTime() - t) / 1e6
        assertEquals(works, s.rows.size); s.chips.notes.toList().forEach { n -> s.chips.dismiss(n.id) }
        t = System.nanoTime()
        Screen(s, 1440, 900).use {
            val first = frame() + frame(); said += "SPEED %-44s        %7.1f ms   (the library read %.0f ms, the first picture %.0f ms)".format("opening: to the first list", opened + first, opened, first)
            pump(10)
            val table = at("Title").let { it.copy(y = it.y + 200) }
            // the wheel, one notch at a time
            val scroll = (1..(if (long) 300 else 120)).map { wheel(table.x, table.y, 3f); frame() }
            val scrolled = say("scrolling: one notch of the wheel", scroll)
            // a press on a work: selected and shown beside the list
            val rows = words().filter { it.first.contains(", part ") }.map { it.second.center }.distinctBy { it.y }.take(if (long) 20 else 10)
            val pressed = rows.map { p -> val a = System.nanoTime(); send(PointerEventType.Move, p.x, p.y); send(PointerEventType.Press, p.x, p.y, true); frame(); send(PointerEventType.Release, p.x, p.y, false); frame(); frame(); (System.nanoTime() - a) / 1e6 }
            val press = say("a press on a work: selected, shown beside", pressed)
            assertTrue("a press shows the work beside the list", has("In the text"))
            // the arrow keys, down the list
            val keyed = (1..(if (long) 60 else 30)).map { val a = System.nanoTime(); key(java.awt.event.KeyEvent.VK_DOWN); frame(); frame(); (System.nanoTime() - a) / 1e6 }
            say("arrow down: the next work", keyed)
            // a folder at the side
            val names = words().filter { w -> topics.any { w.first.startsWith("$it ") } }.map { it.second.center }.take(if (long) 12 else 6)
            val foldered = names.map { p -> val a = System.nanoTime(); send(PointerEventType.Move, p.x, p.y); send(PointerEventType.Press, p.x, p.y, true); send(PointerEventType.Release, p.x, p.y, false); frame(); frame(); (System.nanoTime() - a) / 1e6 }
            val folder = say("a press on a folder: its works listed", foldered)
            press("All works"); pump(5)
            // sorting by a heading
            val sorted = listOf("Year", "Title", "Creator", "Year", "Title").map { h -> val p = at(h); val a = System.nanoTime(); send(PointerEventType.Move, p.x, p.y); send(PointerEventType.Press, p.x, p.y, true); send(PointerEventType.Release, p.x, p.y, false); frame(); frame(); (System.nanoTime() - a) / 1e6 }
            val sort = say("sorting by a heading", sorted)
            // typing in the search field
            val search = words().first { it.first.startsWith("Any word") }.second.center; click(search.x, search.y)
            val typed = "tidal memory of the shore".map { ch -> val a = System.nanoTime(); type(ch.toString()); frame(); frame(); (System.nanoTime() - a) / 1e6 }
            val type = say("typing in search: each letter", typed)
            for (l in said) println(l)
            System.getenv("EUREFERENCES_SPEED")?.takeIf { it.startsWith("/") }?.let { File(it).writeText(said.joinToString("\n") + "\n") }
            // loose ceilings: a frame's budget many times over, so only a list gone slow again trips them
            assertTrue("scrolling $scrolled ms", scrolled < 50); assertTrue("a press $press ms", press < 250); assertTrue("a folder $folder ms", folder < 400); assertTrue("sorting $sort ms", sort < 400); assertTrue("typing $type ms", type < 400)
        }
    }

    /**
     * THE FOURTH WALK'S TABLE AT THE PROGRAM'S OWN MEMORY (2026-12-25: its presses were 105 to 232 ms where the test below
     * said 40 to 94). The two disagreed because this file measured in Gradle's memory, a fixed two frames after a press, on
     * a library read from a .bib; the walk pressed at -Xmx384m on a library read from a made-up Zotero of 5,000, until what
     * was asked for stood there. [AtProgramHeap] does as the walk did; every press it times must be under a tenth of a
     * second (the two acts on all 5,000 at once are printed, and held under a second).
     */
    @Test fun `the fourth walk's table at the program's own memory, five thousand works from Zotero, every press under a tenth of a second`() {
        val lines = AtProgramHeap.run("speed", tmp.root); for (l in lines) println(l)
        System.getenv("EUREFERENCES_SPEED")?.takeIf { it.startsWith("/") }?.let { File("$it.fourth").writeText(lines.joinToString("\n") + "\n") }
        val ms = Regex("""SPEED (.+?)\s+(\d+) ms""")
        val slow = lines.mapNotNull { ms.find(it) }.filter { m -> val what = m.groupValues[1].trim(); val t = m.groupValues[2].toInt(); if (what.startsWith("Delete of all") || what.startsWith("Put all")) t >= 1000 else t >= 100 }.map { it.value }
        assertTrue("each of these took too long: $slow\n${lines.joinToString("\n")}", slow.isEmpty())
    }

    /** The largest library file the program says it reads ([Store.mostBytes]) does come in at the program's own memory, as .bib and as CSL-JSON, into a library of thousands. */
    @Test fun `a file of the size the program says it reads comes in whole at the program's own memory`() {
        val lines = ArrayList(AtProgramHeap.run("limit", tmp.root)); for (l in lines) println(l)
        // (asked for by name: how much more would still come in, a size at a time, each in a program of its own)
        if (System.getenv("EUREFERENCES_SPEED") != null) for (div in listOf(32, 24, 16)) { val root = File(tmp.root, "sweep$div").apply { mkdirs() }
            lines += "SWEEP 1/$div of 384 MB: " + runCatching { AtProgramHeap.run("limit", root, "384m", (384L * 1024 * 1024 / div).toString()).filter { it.contains("works in") }.joinToString("; ") }.getOrElse { "did NOT come in (${it.message?.lineSequence()?.firstOrNull { l -> l.contains("did not come in") || l.contains("OutOfMemory") }?.take(160)})" } }
        System.getenv("EUREFERENCES_SPEED")?.takeIf { it.startsWith("/") }?.let { File("$it.limit").writeText(lines.joinToString("\n") + "\n") }
        assertTrue(lines.toString(), lines.any { it.startsWith("LIMIT opened again") })
    }

    /** A made-up library as the third walk's: [n] works, each with four of [tags] tags. */
    private fun tagged(n: Int, tags: Int) = (0 until n).joinToString("\n") { i ->
        "@article{w$i, author = {${families[i % families.size]}, A. and ${families[(i * 13 + 5) % families.size]}, B.}, title = {${adj[i % adj.size]} ${nouns[(i / 7) % nouns.size]} of the ${nouns[(i * 3) % nouns.size]}, part $i}, " +
            "journal = {Journal of ${topics[i % topics.size]}}, year = {${1975 + i % 50}}, volume = {${i % 90 + 1}}, keywords = {${(0 until 4).joinToString(", ") { k -> "${nouns[(i + k) % nouns.size]} ${topics[(i * 3 + k) % topics.size].lowercase()} ${(i * 4 + k * 1753) % tags}" }}}}" }

    /**
     * THE THIRD WALK'S LIBRARY, MEASURED PRESS BY PRESS (2026-12-25): 4,500 works in 611 folders with about 7,000 tags, where
     * "Show all" tags took 3.3 seconds, a letter in "Find a tag" 0.4, a work's folders 0.17. Each press here is the time from
     * the press to the window having drawn what it asked for, and each must be under a tenth of a second (the median of
     * several; the worst is printed beside it).
     */
    @Test fun `forty-five hundred works, six hundred folders and seven thousand tags, every press under a tenth of a second`() {
        val works = 4500; val dir = File(tmp.root, "data3"); val tooSlow = ArrayList<String>()
        run {
            val s = Store(dir, side, now, now, never); s.fromText(tagged(works, 7000)); assertEquals(works, s.rows.size); assertTrue("${s.uses.size} tags", s.uses.size > 6000)
            val ids = s.rows.map { it.id }; val folders = ArrayList<String>()
            for (n in 0 until 611) s.newFolder("${topics[n % topics.size]} ${n / topics.size + 1}", if (n < 12) "" else folders[(n * 7) % minOf(folders.size, n / 3 + 1)]) { folders += it }
            val each = ArrayList<Double>()
            for ((n, f) in folders.withIndex()) { val t = System.nanoTime(); s.file(ids.filterIndexed { i, _ -> i % 5 != 0 && i % folders.size == n }.toSet(), f); each += (System.nanoTime() - t) / 1e6 }
            say("works filed into a folder (one drop)", each.drop(20)).let { if (it >= 100.0) tooSlow += "one drop into a folder: %.0f ms".format(it) }
            // (the same library for the real window: window_play.sh takes it with "library" in its play.json)
            System.getenv("EUREFERENCES_SPEED")?.takeIf { it.startsWith("/") }?.let { dir.copyRecursively(File("$it.library"), overwrite = true) }
        }
        val s = Store(dir, side, now, now, never); s.place = Place.All; s.chips.notes.toList().forEach { n -> s.chips.dismiss(n.id) }
        val slow = tooSlow
        fun Screen.timed(what: String, times: Int = 5, warm: Int = 1, undo: (Screen.() -> Unit)? = null, act: Screen.() -> Unit) {
            val l = ArrayList<Double>()
            val parts = DoubleArray(3)
            repeat(times + warm) { n -> val a = System.nanoTime(); act(); val b = System.nanoTime(); frame(); val c = System.nanoTime(); frame(); val d = System.nanoTime(); val ms = (d - a) / 1e6
                if (n >= warm) { l += ms; parts[0] += (b - a) / 1e6; parts[1] += (c - b) / 1e6; parts[2] += (d - c) / 1e6 }; undo?.invoke(this); pump(3) }
            val m = say(what, l); if (m >= 100.0) slow += "$what: %.0f ms".format(m)
            // (where it went, on average: the press itself, the first picture after it, the second)
            said[said.size - 1] = said.last() + "   press %.0f, first picture %.0f, second %.0f".format(parts[0] / times, parts[1] / times, parts[2] / times)
        }
        fun Screen.tap(p: androidx.compose.ui.geometry.Offset) { send(PointerEventType.Move, p.x, p.y); send(PointerEventType.Press, p.x, p.y, true); send(PointerEventType.Release, p.x, p.y, false) }
        Screen(s, 1440, 900).use { try {
            pump(10)
            // the headings
            for (h in listOf("Title", "Year", "Creator")) timed("sorting by $h") { tap(at(h)) }
            // a work, and its folders and tags
            val row = words().first { it.first.contains(", part ") }.second.center; tap(row); pump(6)
            timed("a small dialog: New folder", undo = { backs.back() }) { tap(at("New folder")) }
            timed("a work's folders: Change", undo = { backs.back() }) { tap(at("Change")) }
            tap(at("Change")); pump(6); timed("the folder chooser: each letter", times = 8) { type("s") }; backs.back(); pump(2); backs.back(); pump(6)
            timed("a work's tags: Add", undo = { backs.back() }) { tap(at("Add")) }
            tap(at("Add")); pump(6); timed("adding a tag: each letter", times = 8) { type("e") }; backs.back(); pump(6)
            // the side list's tags: all of them shown, the list pushed down through them, and one found by typing
            var n = 0; while (words().none { it.first.startsWith("Show all ") } && n < 600) { wheel(100f, 500f, 6f); pump(1); n++ }
            val all = words().first { it.first.startsWith("Show all ") }.second.center
            timed("Show all tags", times = 1, warm = 0) { tap(all) }
            say("the side list pushed down through all the tags", (1..60).map { wheel(100f, 500f, 3f); frame() }).let { if (it >= 100.0) slow += "side scroll: %.0f ms".format(it) }
            n = 0; while (!has("Find a tag") && n < 400) { wheel(100f, 500f, -12f); pump(1); n++ }
            tap(at("Find a tag")); pump(4); timed("Find a tag: each letter", times = 10) { type("e") }
            repeat(11) { key(java.awt.event.KeyEvent.VK_BACK_SPACE) }; pump(4)
            // other pages and back
            timed("Bring in, opened", undo = { backs.back() }) { tap(at("Bring in from Zotero or a file")) }
            tap(at("Bring in from Zotero or a file")); pump(6); timed("Back from Bring in", undo = { tap(at("Bring in from Zotero or a file")); pump(6) }) { backs.back() }; backs.back(); pump(6)
            timed("Quick settings", undo = { backs.back() }) { tap(at("Quick settings")) }
            } finally { for (l in said) println(l) } }
        // the same library on a phone's screen: Bring in (the walk: 317 ms, a drop-down of every folder being laid out with it)
        val phone = object : Side by side { override val phone = true }
        Screen(Store(dir, phone, now, now, never), 400, 820, 2f).use { try {
            pump(10); val bring = words().firstOrNull { it.first.startsWith("Bring in") }?.first ?: "Bring in from Zotero or a file"
            timed("phone: Bring in, opened", undo = { backs.back() }) { tap(at(bring)) }
            } finally { println(said.last()) }
            System.getenv("EUREFERENCES_SPEED")?.takeIf { it.startsWith("/") }?.let { File(it + ".third").writeText(said.joinToString("\n") + "\n") }
            assertTrue("each of these took a tenth of a second or more: $slow", slow.isEmpty())
        }
    }
}
