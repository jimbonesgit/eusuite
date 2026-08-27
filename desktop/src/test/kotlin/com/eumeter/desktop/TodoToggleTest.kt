package com.eumeter.desktop

import com.eumeter.desktop.store.DesktopStore
import com.eumeter.desktop.store.Ops
import com.eumeter.ui.note.toggleTaskLine
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * Ticking a task from a to-do PANEL (not the editor).
 *
 * This is the one part of the panel wiring with real semantics rather than
 * plumbing: a tick is an EDIT of the document, so it must append a new
 * version carrying the previous one as its parent. Skipping the parent would
 * make every tick a chain root, and a chain root cannot merge — two devices
 * ticking different boxes would silently keep only one of the ticks.
 */
class TodoToggleTest {

    private lateinit var folder: File
    private lateinit var store: DesktopStore

    @Before
    fun setUp() {
        folder = Files.createTempDirectory("eumeter-todo-toggle").toFile()
        store = DesktopStore(folder, writerId = "desk-1", deviceName = "desk")
        store.load()
    }

    @After
    fun tearDown() {
        folder.deleteRecursively()
    }

    /** The panel's toggle, as HomeScreen performs it. */
    private fun toggle(metric: org.json.JSONObject, latestText: String, latestUid: String?, line: Int): String? {
        val lines = latestText.lines().toMutableList()
        val flipped = lines.getOrNull(line)?.let { toggleTaskLine(it) } ?: return null
        lines[line] = flipped
        val text = lines.joinToString("\n")
        Ops.appendStandingVersion(store, metric, text, parents = listOfNotNull(latestUid))
        return text
    }

    private fun todoMetric(): org.json.JSONObject =
        Ops.createMetric(store, name = "Today", inputType = "TODO")

    // ── The pure rule ───────────────────────────────────────────────────────

    @Test fun `toggling flips only the addressed line`() {
        val doc = "- [ ] one\n- [ ] two\n- [ ] three"
        val metric = todoMetric()
        val out = toggle(metric, doc, null, 1)
        assertEquals("- [ ] one\n- [x] two\n- [ ] three", out)
    }

    @Test fun `toggling is symmetric`() {
        assertEquals("- [ ] a", toggleTaskLine("- [x] a"))
        assertEquals("- [x] a", toggleTaskLine("- [ ] a"))
    }

    @Test fun `a non-task line is not a task and is left alone`() {
        assertNull(toggleTaskLine("just a note"))
        assertNull(toggleTaskLine("- a bullet, not a task"))
    }

    @Test fun `indentation is preserved`() {
        assertEquals("  - [x] nested", toggleTaskLine("  - [ ] nested"))
    }

    // ── The record it writes ────────────────────────────────────────────────

    @Test fun `a tick appends a version rather than rewriting history`() {
        val metric = todoMetric()
        val first = Ops.appendStandingVersion(store, metric, "- [ ] one")
        val before = store.rows("metricEntries").count { !it.optBoolean("isDeleted") }

        toggle(metric, "- [ ] one", first.optString("uid"), 0)

        val entries = store.rows("metricEntries").filter { !it.optBoolean("isDeleted") }
        assertEquals("the tick ADDS a version", before + 1, entries.size)
        // The original text is still in the record, untouched.
        assertTrue(entries.any { it.optString("valueText") == "- [ ] one" })
        assertTrue(entries.any { it.optString("valueText") == "- [x] one" })
    }

    @Test fun `a tick descends from the version it ticked`() {
        val metric = todoMetric()
        val first = Ops.appendStandingVersion(store, metric, "- [ ] one")
        val parentUid = first.optString("uid")
        assertTrue(parentUid.isNotBlank())

        toggle(metric, "- [ ] one", parentUid, 0)

        val ticked = store.rows("metricEntries")
            .first { it.optString("valueText") == "- [x] one" }
        val basedOn = ticked.optString("basedOnUids")
        assertNotNull(basedOn)
        assertTrue(
            "the ticked version must name the version it came from",
            basedOn.contains(parentUid),
        )
    }

    @Test fun `a tick survives a reload from the folder`() {
        val metric = todoMetric()
        val first = Ops.appendStandingVersion(store, metric, "- [ ] one\n- [ ] two")
        toggle(metric, "- [ ] one\n- [ ] two", first.optString("uid"), 1)
        store.save()

        val reopened = DesktopStore(folder, writerId = "desk-1", deviceName = "desk")
        reopened.load()
        assertTrue(
            reopened.rows("metricEntries")
                .any { it.optString("valueText") == "- [ ] one\n- [x] two" },
        )
    }
}
