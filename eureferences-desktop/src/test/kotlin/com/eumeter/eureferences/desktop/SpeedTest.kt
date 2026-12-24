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
}
