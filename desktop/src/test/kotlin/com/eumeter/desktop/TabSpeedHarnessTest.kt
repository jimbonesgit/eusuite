package com.eumeter.desktop

import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.unit.Density
import com.eumeter.desktop.store.DesktopStore
import com.eumeter.desktop.store.Ops
import com.eumeter.desktop.store.Prefs
import com.eumeter.desktop.ui.EumeterTheme
import com.eumeter.desktop.ui.Hotkeys
import com.eumeter.desktop.ui.MainScaffold
import com.eumeter.desktop.ui.Tab
import com.eumeter.ui.model.PanelInputType
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files

/**
 * GOING BETWEEN TABS IS QUICK (Jim, 2026-12-17: "going between tabs or back home can be weirdly jumpy and slow …
 * the eumeter tab changes especially should be faster"). The real scaffold on a made-up record the size of a lived-in
 * one: each way of moving is timed from the key to the first picture, and how many more pictures it takes until
 * nothing moves (a screen that arrives in pieces is the jumpiness). Numbers are printed; the limit is loose on
 * purpose, since a busy machine must not fail it.
 */
@OptIn(androidx.compose.ui.InternalComposeUiApi::class, androidx.compose.ui.ExperimentalComposeUiApi::class)
class TabSpeedHarnessTest {
    private fun <T> ui(step: () -> T): T {
        if (java.awt.EventQueue.isDispatchThread()) return step()
        var out: Result<T>? = null
        java.awt.EventQueue.invokeAndWait { out = runCatching(step) }
        return out!!.getOrThrow()
    }
    @get:org.junit.Rule
    val limit: org.junit.rules.Timeout = org.junit.rules.Timeout.builder()
        .withTimeout(6, java.util.concurrent.TimeUnit.MINUTES).withLookingForStuckThread(true).build()

    private fun seeded(): DesktopStore {
        val dir = Files.createTempDirectory("tabspeed").toFile()
        val s = DesktopStore(dir, writerId = "desk-1", deviceName = "desk", deferSnapshots = true).also { it.load() }
        val now = System.currentTimeMillis()
        val panels = JSONArray(); val links = JSONArray()
        val metrics = (0 until 80).map { i ->
            val type = listOf("INTEGER", "BOOLEAN", "EVENT", "NOTE", "DECIMAL")[i % 5].takeIf { t -> PanelInputType.entries.any { it.name == t } } ?: "INTEGER"
            Ops.createMetric(s, "Metric %02d".format(i), type)
        }
        s.adoptLayout(JSONObject().put("uid", "seed").put("writerId", "phone-1").put("panels", panels).put("panelMetrics", links))
        metrics.forEach { m -> com.eumeter.desktop.store.PanelOps.addPanelForMetric(s, m.optString("uid"), m.optLong("id")) }
        s.batch(now, metrics)
        return s
    }
    private fun DesktopStore.batch(now: Long, metrics: List<JSONObject>) {
        // straight into the file, as a sync would bring them: 12,000 entries
        val f = java.io.File(folder, "data.json")
        flushSnapshot()
        val root = JSONObject(f.readText())
        // (the record's own name for them: under "entries" they were never read, and every figure here was an empty record's)
        val entries = root.optJSONArray(com.eumeter.desktop.model.T.ENTRIES) ?: JSONArray()
        repeat(12_000) { i ->
            val m = metrics[i % metrics.size]
            val e = JSONObject().put("uid", "e$i").put("writerId", "phone-1").put("updatedAt", now - i * 600_000L).put("id", 100_000L + i)
                .put("metricId", m.optLong("id")).put("metricUid", m.optString("uid")).put("timestamp", now - i * 600_000L)
                .put("isReset", false).put("isSummary", false).put("isBackfill", false)
            when (m.optString("inputType")) {
                "NOTE" -> e.put("valueText", "- [ ] a line of note $i\n".repeat(40))
                "BOOLEAN" -> e.put("valueBool", i % 2 == 0)
                else -> e.put("valueInt", (i % 9).toLong())
            }
            entries.put(e)
        }
        root.put(com.eumeter.desktop.model.T.ENTRIES, entries)
        // (written past the store: a save of its own that had read the file just before lands over it, so it is put there again)
        for (n in 1..5) {
            f.writeText(root.toString()); load()
            if (rows(com.eumeter.desktop.model.T.ENTRIES).size >= 12_000) break
            Thread.sleep(1_000)
        }
        check(rows(com.eumeter.desktop.model.T.ENTRIES).size >= 12_000) { "the made-up entries are not in the record" }
    }
    /** Where the event thread is while a move runs: our own functions, by how often they were seen (EU_TAB_PROFILE=1). */
    private class Sampler {
        val seen = HashMap<String, Int>(); var n = 0; @Volatile var on = false; @Volatile var end = false
        val edt = run { var t: Thread? = null; java.awt.EventQueue.invokeAndWait { t = Thread.currentThread() }; t!! }
        val th = Thread {
            while (!end) {
                if (on) {
                    val st = edt.stackTrace
                    if (st.any { it.methodName == "render" || it.className.contains("TabSpeed") }) {
                        n++
                        // what kind of work it is: the innermost name that tells
                        val kind = st.firstNotNullOfOrNull { f -> KINDS.firstOrNull { (k, _) -> (f.className + "." + f.methodName).contains(k) }?.second } ?: "other"
                        seen["= $kind"] = (seen["= $kind"] ?: 0) + 1
                        st.filter { it.className.startsWith("com.eumeter") && !it.className.contains("TabSpeed") }
                            .map { it.className.substringAfterLast('.') + "." + it.methodName + ":" + it.lineNumber }.distinct().forEach { k -> seen[k] = (seen[k] ?: 0) + 1 }
                    }
                }
                Thread.sleep(1)
            }
        }.apply { isDaemon = true; start() }
        fun said(name: String) {
            println("TABPROF $name samples $n"); seen.entries.sortedByDescending { it.value }.take(45).forEach { println("TABPROF   %4d %s".format(it.value, it.key)) }
            seen.clear(); n = 0
        }
    }
    private companion object { val KINDS = listOf(
        "ParagraphBuilder" to "text", "paragraph.Paragraph" to "text", "TextLayout" to "text", "MultiParagraph" to "text", "org.json" to "json",
        "VectorPainter" to "icon", "ImageVector" to "icon", "dispose" to "dispose", "Dispose" to "dispose", "Recorder" to "draw", "Canvas" to "draw", "skia.Surface" to "draw",
        "Subcompose" to "subcompose", "BoxWithConstraints" to "subcompose", "insertTopDown" to "nodes", "applyChanges" to "apply", "measure" to "measure", "Composer" to "compose",
        "Semantics" to "semantics", "PixelReadback" to "draw", "SnapshotKt" to "snapshot", "DesktopStore" to "store") }
    private val profile = System.getenv("EU_TAB_PROFILE") == "1"

    private fun ctrl(k: Key) { ui { Hotkeys.handler?.invoke(KeyEvent(k, KeyEventType.KeyDown, isCtrlPressed = true)) } }

    /**
     * The made-up record as a folder, for the measure of a real start on an invisible desktop
     * (scripts/desktop-runtime/start-time.sh, EU_RECORD): build/eu-play/record. Only when asked for (EU_PLAY_BIG=1).
     */
    @Test fun aMadeUpRecordForThePlay() {
        org.junit.Assume.assumeTrue(System.getenv("EU_PLAY_BIG") == "1")
        val s = seeded(); s.flushSnapshot()
        val out = java.io.File("build/eu-play/record").apply { deleteRecursively(); mkdirs() }
        s.folder.copyRecursively(out, overwrite = true)
        assertTrue(java.io.File(out, "data.json").length() > 1_000_000)
    }

    /**
     * HOME AT REST IS NOT DRAWN AGAIN AND AGAIN (2026-12-29, docs/DESKTOP_START.md): endless animations (the Pulse button's
     * glow, a sync icon's turning that nobody saw) had the whole window drawn at every picture of the screen, some sixty a
     * second, for as long as Home was shown. Only the glow is left, twenty a second.
     */
    @Test fun `home at rest changes no more often than the glow does`() {
        val s = seeded()
        val t0 = System.nanoTime()
        val scene = ui { ImageComposeScene(width = 1200, height = 900, density = Density(1f)) { EumeterTheme { MainScaffold(s, onRelink = {}) } } }
        try {
            // (what is counted is something changing, which is what has a window drawn again)
            val n = java.util.concurrent.atomic.AtomicInteger()
            fun rest(ms: Long) { val end = System.currentTimeMillis() + ms; while (System.currentTimeMillis() < end) { if (ui { scene.hasInvalidations() }) { ui { scene.render(System.nanoTime() - t0).close() } }; Thread.sleep(5) } }
            rest(5_000)
            val count = androidx.compose.runtime.snapshots.Snapshot.registerApplyObserver { _, _ -> n.incrementAndGet() }
            rest(3_000); count.dispose()
            println("HOMEREST ${n.get()} changes in 3 s")
            assertTrue("something of home at rest changed ${n.get()} times in 3 s", n.get() <= 90)
        } finally { ui { scene.close() } }
    }

    @Test fun `every way of moving between tabs`() {
        val s = seeded()
        val note = s.rows(com.eumeter.desktop.model.T.METRICS).first { it.optString("inputType") == "NOTE" }.optString("uid")
        Prefs.setWorkspacesJson(JSONArray()
            .put(JSONObject().put("tab", "HOME").put("active", true))
            .put(JSONObject().put("tab", "STANDING").put("note", note))
            .put(JSONObject().put("tab", "LOG")).toString())
        val t0 = System.nanoTime()
        val scene = ui { ImageComposeScene(width = 1200, height = 900, density = Density(1f)) { EumeterTheme { MainScaffold(s, onRelink = {}) } } }
        fun frame(): Pair<Double, Int> {
            val a = System.nanoTime()
            val img = ui { scene.render(System.nanoTime() - t0) }
            val ms = (System.nanoTime() - a) / 1e6
            val bmp = org.jetbrains.skia.Bitmap.makeFromImage(img)
            var h = 17
            for (y in 160 until 800 step 2) for (x in 100 until 1200 step 2) h = h * 31 + bmp.getColor(x, y)
            img.close(); bmp.close()
            return ms to h
        }
        fun settle(ms: Long) { val end = System.currentTimeMillis() + ms; while (System.currentTimeMillis() < end) { frame(); Thread.sleep(8) } }
        val slow = ArrayList<String>()
        /** What still moves after the first picture: the pictures themselves, for a look (build/tabspeed). */
        fun pieces(name: String, there: () -> Unit, back: () -> Unit) {
            there(); settle(700); back()
            val dir = java.io.File("build/tabspeed").apply { mkdirs() }
            var last: ByteArray? = null; var n = 0
            val a = System.nanoTime()
            while (System.nanoTime() - a < 900_000_000L && n < 6) {
                val img = ui { scene.render(System.nanoTime() - t0) }
                val png = img.encodeToData(org.jetbrains.skia.EncodedImageFormat.PNG)!!.bytes; img.close()
                if (last == null || !last.contentEquals(png)) java.io.File(dir, "$name-${n++}-${(System.nanoTime() - a) / 1_000_000}ms.png").writeBytes(png)
                last = png
            }
        }
        try {
            settle(4_000)
            fun move(name: String, act: () -> Unit, back: () -> Unit) {
                val first = ArrayList<Double>(); val all = ArrayList<Double>(); val changes = ArrayList<Int>(); val settled = ArrayList<Double>()
                val prof = if (profile) Sampler() else null
                repeat(if (profile) 12 else 6) { round ->
                    act()                                   // there, and then the way that is timed
                    settle(500)
                    prof?.on = true
                    val a = System.nanoTime()
                    back()
                    val act0 = (System.nanoTime() - a) / 1e6
                    val (ms, h0) = frame()
                    prof?.on = false
                    var last = h0; var n = 0; var total = act0 + ms; var lastChange = act0 + ms
                    val end = System.currentTimeMillis() + 900
                    while (System.currentTimeMillis() < end) {
                        val (_, h) = frame()
                        if (h != last) { n++; last = h; lastChange = (System.nanoTime() - a) / 1e6 }
                        Thread.sleep(8)
                    }
                    if (round > 0) { first += act0 + ms; all += total; changes += n; settled += lastChange }
                }
                prof?.let { it.end = true; it.said(name) }
                first.sort(); settled.sort(); changes.sort()
                println("TABSPEED %-26s first picture %6.1f ms (worst %6.1f), then %d more, still after %6.0f ms".format(name, first[first.size / 2], first.last(), changes[changes.size / 2], settled[settled.size / 2]))
                if (first[first.size / 2] > 400) slow += name
            }
            val digits = listOf(Key.One, Key.Two, Key.Three, Key.Four, Key.Five, Key.Six, Key.Seven, Key.Eight, Key.Nine, Key.Zero)
            pieces("tags-home", { ctrl(digits[Tab.TAGS.ordinal]) }) { ctrl(digits[0]) }
            pieces("note-home", { ctrl(digits[Tab.STANDING.ordinal]) }) { ctrl(digits[0]) }
            pieces("home-note", { ctrl(digits[0]) }) { ctrl(digits[Tab.STANDING.ordinal]) }
            pieces("home-metrics", { ctrl(digits[0]) }) { ctrl(digits[Tab.METRICS.ordinal]) }
            ctrl(digits[0]); settle(300)
            for (t in if (profile) listOf(Tab.TAGS) else Tab.entries.take(10)) {
                if (t == Tab.HOME) continue
                move("home -> ${t.name}", { ctrl(digits[0]) }) { ctrl(digits[t.ordinal]) }
                move("${t.name} -> home", { ctrl(digits[t.ordinal]) }) { ctrl(digits[0]) }
                ctrl(digits[0]); settle(300)
            }
            // the strip: home, a note, the log, round and round
            move("strip: log -> home", { ctrl(Key.Tab); settle(300); ctrl(Key.Tab) }) { ctrl(Key.Tab) }
            ctrl(Key.Tab); settle(300)
            move("strip: home -> note", { ctrl(Key.Tab); settle(300); ctrl(Key.Tab) }) { ctrl(Key.Tab) }
        } finally { ui { scene.close() } }
        assertTrue("slow: $slow", slow.isEmpty())
    }
}
