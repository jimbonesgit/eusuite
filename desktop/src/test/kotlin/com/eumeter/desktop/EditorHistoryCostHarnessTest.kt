package com.eumeter.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.unit.Density
import androidx.compose.ui.ImageComposeScene
import com.eumeter.desktop.store.DesktopStore
import com.eumeter.desktop.store.Ops
import com.eumeter.desktop.ui.StandingNotesScreen
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * HISTORY MUST NOT BURDEN USAGE (Jim, 2026-10-09: "the editor doesn't
 * need to know every history of a note, it's supposed to be basically the
 * same load as any other note of the same size"). The same note, the same
 * text, opened and typed into with 5 versions behind it and with 1500: the
 * open and the keystroke must cost about the same. Timings go to
 * $TIMING_OUT when set, so a regression can be read, not guessed.
 */
class EditorHistoryCostHarnessTest {

    private fun body(lines: Int): String = buildString {
        for (i in 1..lines) append("- bullet line number $i with some words to wrap around the edge of the page\n")
    }

    /** [openMs, perKeyMs, perKeyAfterSaveMs] */
    private fun measure(versions: Int, text: String, otherEntries: Int = 0): Triple<Long, Long, Long> {
        val dir = Files.createTempDirectory("histcost").toFile()
        // deferSnapshots as the app runs it (App.kt), so the snapshot cost
        // lands where it lands for Jim: on the background thread, under
        // the store lock.
        val s = DesktopStore(dir, "writer-A", deferSnapshots = true).also { it.load() }
        // A RECORD BEHIND THE NOTE: other metrics with many entries, the
        // shape of a real data.json — so costs that scale with the record
        // (indexes, snapshots) show up under the keystrokes.
        if (otherEntries > 0) {
            val others = (1..40).map { Ops.createMetric(s, "metric $it", "NUMERIC") }
            s.bulk {
                for (i in 0 until otherEntries) {
                    val m = others[i % others.size]
                    s.newRow(com.eumeter.desktop.model.T.ENTRIES) {
                        put("metricId", m.optLong("id")); put("metricUid", m.optString("uid"))
                        put("timestamp", 1_700_000_000_000L + i * 60_000L); put("valueNumeric", (i % 97).toDouble())
                        put("isSummary", false); put("isReset", false); put("isBackfill", false)
                    }
                }
            }
        }
        val a = Ops.createMetric(s, "journal", "NOTE")
        var parent: String? = null
        for (i in 1 until versions) {
            val v = Ops.appendStandingVersion(s, a, "$text\nrevision $i", parents = listOfNotNull(parent))
            parent = v.optString("uid")
        }
        Ops.appendStandingVersion(s, a, text, parents = listOfNotNull(parent))
        val scene = ImageComposeScene(width = 900, height = 600, density = Density(1f)) {
            MaterialTheme {
                Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
                    StandingNotesScreen(s, initialUid = a.optString("uid"), onConsumedInitial = {})
                }
            }
        }
        var now = 0L
        fun frames(ms: Long) { var t = 0L; while (t < ms) { t += 16; scene.render((now + t) * 1_000_000L).close() }; now += ms }
        val toCompose = Class.forName("androidx.compose.ui.input.key.KeyEvent_desktopKt")
            .getMethod("toComposeEvent", java.awt.event.KeyEvent::class.java)
        val comp = java.awt.Canvas()
        fun type(ch: Char) {
            fun awt(id: Int, c: Int, chr: Char) = androidx.compose.ui.input.key.KeyEvent(
                toCompose.invoke(null, java.awt.event.KeyEvent(comp, id, now, 0, c, chr))!!,
            )
            val code = java.awt.event.KeyEvent.getExtendedKeyCodeForChar(ch.code)
            scene.sendKeyEvent(awt(java.awt.event.KeyEvent.KEY_PRESSED, code, ch))
            scene.sendKeyEvent(awt(java.awt.event.KeyEvent.KEY_TYPED, java.awt.event.KeyEvent.VK_UNDEFINED, ch))
            scene.sendKeyEvent(awt(java.awt.event.KeyEvent.KEY_RELEASED, code, ch))
            frames(16)
        }
        try {
            val t0 = System.nanoTime()
            frames(300)
            val openMs = (System.nanoTime() - t0) / 1_000_000
            scene.sendPointerEvent(PointerEventType.Press, Offset(300f, 110f), timeMillis = now); frames(16)
            scene.sendPointerEvent(PointerEventType.Release, Offset(300f, 110f), timeMillis = now); frames(50)
            // Warm up, then time 20 keys — within the 2 s autosave window.
            for (ch in "ab") type(ch)
            val t1 = System.nanoTime()
            for (ch in "the quick brown fox j") type(ch)
            val perKeyMs = (System.nanoTime() - t1) / 1_000_000 / 21
            // Let the 2 s autosave fire, then type again: what a save costs
            // the next keystrokes (index rebuilds, snapshot, revision).
            frames(2_600)
            val t2 = System.nanoTime()
            for (ch in "umps over the lazy dog") type(ch)
            val perKeyAfterSaveMs = (System.nanoTime() - t2) / 1_000_000 / 22
            return Triple(openMs, perKeyMs, perKeyAfterSaveMs)
        } finally { scene.close() }
    }

    @Test
    fun `a long history costs the editor nothing it would not pay for a short one`() {
        val text = body(60)
        val (openFew, keyFew, afterFew) = measure(5, text)
        val (openMany, keyMany, afterMany) = measure(1500, text)
        val (openBig, keyBig, afterBig) = measure(5, text, otherEntries = 60_000)
        val report = "open: 5 versions ${openFew}ms, 1500 versions ${openMany}ms, big record ${openBig}ms; " +
            "per key: 5 → ${keyFew}ms, 1500 → ${keyMany}ms, big record → ${keyBig}ms; " +
            "per key after a save: 5 → ${afterFew}ms, 1500 → ${afterMany}ms, big record → ${afterBig}ms"
        System.getenv("TIMING_OUT")?.let { File(it).appendText(report + "\n") }
        println(report)
        // Generous bounds: the point is the ratio, and the harness is a
        // software renderer on whatever machine runs the tests.
        assertTrue(report, keyMany <= keyFew * 3 + 40)
        assertTrue(report, openMany <= openFew * 3 + 1500)
    }
}
