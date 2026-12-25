package com.eumeter.eureferences.desktop

import com.eumeter.eureferences.shared.*
import com.eumeter.eureferences.MadeUpZotero
import com.eumeter.eureferences.ZoteroFetch
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventType
import java.awt.event.KeyEvent
import java.io.File
import java.util.concurrent.Executor
import java.util.concurrent.TimeUnit

/**
 * THE STAGE IN A PROGRAM OF ITS OWN, WITH THE MEMORY THE REAL ONE HAS (-Xmx384m and its collector, the root build's
 * euDesktopJvmArgs): what a test measures in Gradle's own, larger memory says little about a limit or a press there
 * (the fourth walk, 2026-12-25: a 50 MB file ran a minute and ended in OutOfMemoryError; presses the tests called 40 to
 * 94 ms were 105 to 232). [run] starts it from a test with the test's own classpath and waits for it; it ends with the
 * test. What it found is written to a file, one line a figure.
 */
object AtProgramHeap {
    private val now = Executor { it.run() }
    private class Desk(val zotero: File?) : Side {
        override fun pickFiles(title: String, several: Boolean, done: (List<File>) -> Unit) = done(emptyList())
        override fun saveFile(title: String, suggested: File, done: (File?) -> Unit) = done(null)
        override fun copy(plain: String, html: String?) {}
        override fun open(address: String) {}
        override fun worker(name: String) = now
        override val zoteroHome get() = zotero
    }
    private val never = ZoteroFetch { throw AssertionError("asked $it") }

    /** Runs [what] ("limit", "speed") in a Java of its own with [heap]; returns the lines it wrote. Fails when it does not end well. */
    fun run(what: String, root: File, heap: String = "384m", vararg more: String): List<String> {
        val out = File(root, "$what.out"); val log = File(root, "$what.log")
        val mine = java.lang.management.ManagementFactory.getRuntimeMXBean().inputArguments.filter { it.startsWith("-D") && !it.startsWith("-Dorg.gradle") }
        val cmd = listOf(File(System.getProperty("java.home"), "bin/java").path, "-Xmx$heap", "-XX:+UseG1GC", "-XX:G1PeriodicGCInterval=60000", "-XX:MinHeapFreeRatio=10", "-XX:MaxHeapFreeRatio=30") + mine +
            listOf("-cp", System.getProperty("java.class.path"), "com.eumeter.eureferences.desktop.AtProgramHeap", what, root.path, out.path) + more
        val p = ProcessBuilder(cmd).redirectErrorStream(true).redirectOutput(log).start()
        try { if (!p.waitFor(15, TimeUnit.MINUTES)) throw AssertionError("$what did not end in fifteen minutes: ${log.readText().takeLast(2000)}") } finally { p.destroyForcibly() }
        if (p.exitValue() != 0) throw AssertionError("$what ended with ${p.exitValue()}: ${out.takeIf { it.exists() }?.readText()?.takeLast(1500)}\n${log.readText().take(1500)}")
        return out.readLines()
    }

    @JvmStatic fun main(a: Array<String>) {
        val root = File(a[1]); val out = File(a[2]); val said = ArrayList<String>()
        try { when (a[0]) { "limit" -> limit(root, said, a.getOrNull(3)?.toLong()); "speed" -> speed(root, said) } }
        catch (e: Throwable) { e.printStackTrace(); out.writeText(said.joinToString("\n") + "\nFAILED ${e.toString().take(500)}\n"); System.exit(3) }
        out.writeText(said.joinToString("\n") + "\n"); System.exit(0)
    }

    private fun bib(from: Int, bytes: Long): String { val b = StringBuilder(); var i = from
        while (b.length < bytes) { b.append("@article{big$i, author = {Holt, Anna and Okafor, Jane A.}, title = {A made-up paper number $i about silt and the tide}, journal = {Journal of Silt}, year = {${1990 + i % 30}}, volume = {${i % 90}}, pages = {${i % 400}--${i % 400 + 9}}, doi = {10.5555/big.$i}}\n"); i++ }
        return b.toString() }
    private fun csl(from: Int, bytes: Long): String { val b = StringBuilder("["); var i = from
        while (b.length < bytes) { if (i > from) b.append(",\n"); b.append("{\"id\":\"j$i\",\"type\":\"article-journal\",\"title\":\"A made-up paper number $i about silt, in JSON\",\"author\":[{\"family\":\"Holt\",\"given\":\"Anna\"}],\"container-title\":\"Journal of Silt\",\"issued\":{\"date-parts\":[[${1990 + i % 30}]]},\"DOI\":\"10.5555/json.$i\"}"); i++ }
        return b.append("]").toString() }

    /**
     * A library of some 4,000 is open; a .bib and then a CSL-JSON file of exactly the size the program says it reads
     * ([Store.mostBytes], or [bytes]) are brought in. Both must come in whole, with no word of memory.
     */
    private fun limit(root: File, said: ArrayList<String>, bytes: Long?) {
        var st = Store(File(root, "data"), Desk(null), now, now, never); st.fromText(bib(0, 900_000)); val base = st.rows.size
        if (bytes != null) st.most = bytes
        val most = bytes ?: st.mostBytes()
        said += "LIMIT memory ${Runtime.getRuntime().maxMemory() / 1048576} MB, the limit ${most / 1048576.0} MB, the library before $base works"
        for ((name, text) in listOf("at-the-limit.bib" to bib(1_000_000, most - 300), "at-the-limit.json" to csl(2_000_000, most - 300))) {
            // (each into a library of its own of some 4,000: the limit is one file's size, not what a library may grow to)
            if (name.endsWith(".json")) { File(root, "data").deleteRecursively(); st = Store(File(root, "data"), Desk(null), now, now, never); st.most = bytes; st.fromText(bib(0, 900_000)) }
            val f = File(root, name).apply { writeText(text) }; val before = st.rows.size; val t = System.nanoTime()
            st.fromFiles(listOf(f)); val s = (System.nanoTime() - t) / 1e9
            val rt = Runtime.getRuntime(); System.gc()
            said += "LIMIT $name ${f.length()} bytes: ${st.rows.size - before} works in %.1f s, %d MB held after, problem: %s".format(s, (rt.totalMemory() - rt.freeMemory()) / 1048576, st.problem)
            if (st.problem != null || st.rows.size == before) throw AssertionError("$name did not come in: ${st.problem}")
            f.delete()
        }
        // and it opens again, as the program will next time
        val again = Store(File(root, "data"), Desk(null), now, now, never); said += "LIMIT opened again with ${again.rows.size} works"
        if (again.rows.size != st.rows.size) throw AssertionError("opened again with ${again.rows.size} of ${st.rows.size}")
    }

    /**
     * THE FOURTH WALK'S TABLE, pressed as a person presses it: a made-up Zotero of 5,000 works in 300 collections, each
     * press timed from the press until what it asks for is on the screen (the frames it took, not a fixed two), five times,
     * the median of the last three.
     */
    private fun speed(root: File, said: ArrayList<String>) {
        val home = File(root, "home"); MadeUpZotero(home).build(extra = 5000, extraFolders = 300, extraFiles = 300)
        val st = Store(File(root, "data"), Desk(home), now, now, never); st.readZotero(); st.brought = null; st.place = Place.All
        fun quiet() = st.chips.notes.toList().forEach { st.chips.dismiss(it.id) }
        quiet(); said += "SPEED the library: ${st.rows.size} works, ${st.arrangement.folders.size} folders, memory ${Runtime.getRuntime().maxMemory() / 1048576} MB"
        Screen(st, 1440, 900).use {
            pump(20)
            fun tap(p: Offset) { send(PointerEventType.Move, p.x, p.y); send(PointerEventType.Press, p.x, p.y, true); send(PointerEventType.Release, p.x, p.y, false) }
            /** [act], then frames until [there]; the time is the act and the frames, not the looking. */
            fun once(act: () -> Unit, there: () -> Boolean): Double { var ns = 0L; var t = System.nanoTime(); act(); ns += System.nanoTime() - t
                for (i in 0 until 120) { t = System.nanoTime(); frame(); ns += System.nanoTime() - t; if (there()) break }
                return ns / 1e6 }
            fun timed(what: String, undo: () -> Unit, there: () -> Boolean, act: () -> Unit) {
                val l = (1..5).map { val ms = once(act, there); undo(); pump(6); ms }
                val m = l.takeLast(3).sorted()[1]
                said += "SPEED %-46s %6.0f ms   (each: %s)".format(what, m, l.joinToString(" ") { "%.0f".format(it) })
            }
            val back = { backs.back(); Unit }; var before = 0
            for (h in listOf("Title", "Creator", "Year")) timed("sort by $h", {}, { true }) { tap(at(h)) }
            timed("Recently added", {}, { st.place == Place.Recent }) { tap(at("Recently added")) }
            timed("All works", {}, { st.place == Place.All }) { tap(at("All works")) }
            val rows = { words().filter { it.second.top > 150 && it.first.contains(", part ") && it.second.left > 240 && it.second.left < 900 }.map { it.second.center } }
            var n = 0; timed("a press on a work", {}, { true }) { tap(rows()[n++ % 8]) }
            tap(rows()[1]); pump(10)
            val change = if (has("Change")) "Change" else "Put in a folder"
            timed("a work's folders: $change", back, { has("Folders of this work") }) { tap(at(change)) }
            timed("on a work: Add (a tag)", back, { has("Tags of this work") }) { tap(at("Add", 0)) }
            timed("on a work: Add (a note)", back, { words().any { it.first.startsWith("Keep") } }) { tap(at("Add", 1)) }
            timed("New saved search", back, { has("New saved search") && has("With all of these words") }) { tap(words().first { it.first == "New saved search" }.second.center) }
            tap(words().first { it.first == "New saved search" }.second.center); pump(10); tap(at("With all of these words")); pump(4)
            said += "SPEED %-46s %6.0f ms".format("a letter in New saved search", (1..8).map { once({ type("e") }, { true }) }.sorted()[4]); back(); pump(6)
            timed("Bring in, opened", back, { has("From a file") }) { tap(at("Bring in from Zotero or a file")) }
            tap(at("Bring in from Zotero or a file")); pump(8); timed("Back from a page", { tap(at("Bring in from Zotero or a file")); pump(8) }, { !has("From a file") }) { backs.back() }; back(); pump(6)
            timed("Quick settings", { if (!com.eumeter.look.EuOpenMenus.closeNewest()) back(); pump(6) }, { has("Include subfolders") }) { tap(at("Quick settings")) }
            // twenty selected
            val twenty = { tap(rows()[0]); pump(4); repeat(19) { key(KeyEvent.VK_DOWN, shift = true); pump(1) }; pump(6) }; twenty()
            said += "SPEED selected: ${words().map { it.first }.filter { it.contains("selected") || it.endsWith("…") }}"
            for ((word, sign) in listOf("Tags…" to "Tags of", "Folders…" to "Folders of", "Delete…" to "Delete ")) if (has(word)) timed("twenty selected: $word", { back(); pump(6); if (!has(word)) { said += "SPEED (after $word the twenty were selected again)"; twenty() } }, { words().any { it.first.startsWith(sign) } }) { tap(at(word)) }
            // all 5,000: deleted, and put back
            val all = st.rows.map { it.id }.toSet()
            said += "SPEED %-46s %6.0f ms".format("Delete of all ${all.size}, confirmed", once({ st.remove(all) }, { true }))
            pump(6); quiet(); tap(at("Bin")); pump(10)
            val put = words().firstOrNull { it.first.startsWith("Put all ") }
            if (put != null) said += "SPEED %-46s %6.0f ms".format(put.first, once({ tap(put.second.center) }, { st.bin.isEmpty() }))
            pump(6); quiet(); tap(at("All works")); pump(6)
            // the side list with every folder open, pushed by the wheel
            if (has("Expand all folders")) { tap(at("Expand all folders")); pump(10) }
            val frames = (1..60).map { wheel(100f, 500f, 3f); frame() }
            said += "SPEED %-46s %6.1f ms a frame (worst %.0f, %d of 60 over 16 ms)".format("the side list, every folder open, the wheel", frames.sorted()[30], frames.max(), frames.count { it > 16 })
        }
    }
}
