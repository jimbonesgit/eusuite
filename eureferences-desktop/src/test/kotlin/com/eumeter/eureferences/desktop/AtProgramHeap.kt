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
        override fun saveFile(title: String, suggested: File, done: (File?) -> Unit) = done(picked)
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
        try { when (a[0]) { "limit" -> limit(root, said); "speed" -> speed(root, said) } }
        catch (e: Throwable) { e.printStackTrace(); out.writeText(said.joinToString("\n") + "\nFAILED ${e.toString().take(500)}\n"); System.exit(3) }
        out.writeText(said.joinToString("\n") + "\n"); System.exit(0)
    }

    /**
     * OUR OWN EXPORT ALWAYS READS BACK (the fifth walk's 6): twenty thousand made-up works, each with an abstract of 1,500
     * letters and every third with a note, brought in from a file, exported whole by the program's own button, and that file
     * brought into an empty library, all at the program's own memory, with no word of memory; then opened again.
     */
    private fun limit(root: File, said: ArrayList<String>) {
        val words = "tide silt marsh estuary sediment grain storm surge core record memory archive salt river delta bank shoal channel".split(' '); val n = 20_000
        val first = File(root, "first.json"); first.bufferedWriter().use { w -> w.write("[")
            for (i in 0 until n) { fun x(k: Int) = words[(i * 7 + k * 13) % words.size]
                if (i > 0) w.write(",\n")
                w.write("{\"id\":\"j$i\",\"type\":\"article-journal\",\"title\":\"A made-up paper number $i about ${x(1)} and ${x(2)}\",\"author\":[{\"family\":\"Holt${i % 900}\",\"given\":\"Anna\"},{\"family\":\"Okafor\",\"given\":\"Jane A.\"}],\"container-title\":\"Journal of ${x(3)}\",\"volume\":\"${i % 90 + 1}\",\"page\":\"${i % 400}-${i % 400 + 9}\",\"issued\":{\"date-parts\":[[${1990 + i % 30}]]},\"DOI\":\"10.5555/json.$i\",\"abstract\":\"${(0 until 235).joinToString(" ") { x(it) }}.\"" + (if (i % 3 == 0) ",\"custom\":{\"eureferences\":{\"notes\":[{\"id\":\"n$i\",\"text\":\"A note on paper $i, ${x(4)}\"}]}}" else "") + "}") }
            w.write("]") }
        val out = File(root, "references.json"); var t = System.nanoTime()
        fun s() = "%.1f s".format((System.nanoTime() - t) / 1e9).also { t = System.nanoTime() }
        fun held(): Long { val r = Runtime.getRuntime(); System.gc(); return (r.totalMemory() - r.freeMemory()) / 1048576 }
        fun checked(st: Store, what: String) { if (st.problem != null || st.rows.size != n || st.rows.count { it.about.notes.isNotEmpty() } != (n + 2) / 3) throw AssertionError("$what: ${st.rows.size} works, ${st.rows.count { it.about.notes.isNotEmpty() }} notes, ${st.problem}") }
        fun source() { val st = Store(File(root, "source"), Desk(null), now, now, never); st.fromFiles(listOf(first)); checked(st, "the first file"); said += "LIMIT memory ${Runtime.getRuntime().maxMemory() / 1048576} MB; ${first.length() / 1048576} MB of CSL JSON brought in: ${st.rows.size} works in ${s()}, ${held()} MB held"
            picked = out; st.export(null); if (st.problem != null) throw AssertionError("export: ${st.problem}"); said += "LIMIT exported whole: ${out.length() / 1048576} MB in ${s()}" }
        source(); File(root, "source").deleteRecursively()
        fun back() { val st = Store(File(root, "data"), Desk(null), now, now, never); st.fromFiles(listOf(out)); checked(st, "its own export"); said += "LIMIT its own export into an empty library: ${st.rows.size} works in ${s()}, ${held()} MB held" }
        back(); val again = Store(File(root, "data"), Desk(null), now, now, never); checked(again, "opened again"); said += "LIMIT opened again with ${again.rows.size} works in ${s()}"
    }
    private var picked: File? = null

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
