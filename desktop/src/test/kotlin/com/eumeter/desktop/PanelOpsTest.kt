package com.eumeter.desktop

import com.eumeter.desktop.store.DesktopStore
import com.eumeter.desktop.store.Ops
import com.eumeter.desktop.store.PanelOps
import com.eumeter.ui.model.MetricForm
import com.eumeter.ui.model.PanelInputType
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * Rearranging the grid.
 *
 * Panels live in this device's own LAYOUT row rather than in a data table,
 * which is what makes editing them safe: a layout is offered to other devices
 * and never imposed, so rearranging here is local by construction. What these
 * pin is that the local act stays local, that links stay portable, and above
 * all that removing a panel never removes data.
 */
class PanelOpsTest {

    private lateinit var folder: File
    private lateinit var store: DesktopStore

    @Before
    fun setUp() {
        folder = Files.createTempDirectory("eumeter-panel-ops").toFile()
        store = DesktopStore(folder, writerId = "desk-1", deviceName = "desk")
        store.load()
        // A device only has a grid once it has adopted one; seed an empty
        // layout the way adoption would.
        store.adoptLayout(
            JSONObject()
                .put("uid", "seed").put("writerId", "phone-1")
                .put("panels", JSONArray()).put("panelMetrics", JSONArray()),
        )
    }

    @After
    fun tearDown() {
        folder.deleteRecursively()
    }

    private fun layout(): JSONObject = store.ownLayout()!!
    private fun panels(): List<JSONObject> = PanelOps.panelsOf(layout())
    private fun links(): List<JSONObject> {
        val arr = layout().optJSONArray("panelMetrics") ?: return emptyList()
        return (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }
    }

    private fun newMetric(name: String): JSONObject =
        Ops.saveMetricForm(store, MetricForm(name = name, inputType = PanelInputType.BOOLEAN))

    private fun place(name: String): Pair<JSONObject, Long> {
        val m = newMetric(name)
        PanelOps.addPanelForMetric(store, m.optString("uid"), m.optLong("id"))
        return m to panels().last().optLong("id")
    }

    // ── Placing ─────────────────────────────────────────────────────────────

    @Test fun `a metric put on the grid gets a panel and a link`() {
        val (metric, panelId) = place("Mood")
        assertEquals(1, panels().size)
        val link = links().single()
        assertEquals(panelId, link.optLong("panelId"))
        assertEquals(metric.optString("uid"), link.optString("metricUid"))
    }

    @Test fun `the link names its metric by uid, not only by id`() {
        val (metric, _) = place("Mood")
        // A numeric metric id means nothing on another device; without the uid
        // a synced panel would show whatever metric happened to hold that id.
        assertEquals(metric.optString("uid"), links().single().optString("metricUid"))
    }

    @Test fun `panels never land on top of each other`() {
        // The invariant is NON-OVERLAP, not "each one below the last". This
        // used to assert distinct rows, which passed only because every
        // panel went to column 0 — the stacking that made an imported
        // cabinet one tall left-hand column instead of a grid. Panels fill
        // the row across now, so the rows repeat by design; what must never
        // repeat is a CELL.
        place("One"); place("Two"); place("Three"); place("Four"); place("Five")
        val cells = panels().flatMap { p ->
            val c0 = p.optInt("gridCol")
            val r0 = p.optInt("gridRow")
            (0 until p.optInt("gridRowSpan", 1)).flatMap { r ->
                (0 until p.optInt("gridColSpan", 1)).map { c -> (c0 + c) to (r0 + r) }
            }
        }
        assertEquals("no two panels may share a cell", cells.size, cells.toSet().size)
    }

    @Test fun `a new kind of thing starts its own row`() {
        // Two panels placed normally sit side by side on row 0; one asked to
        // start a new row goes below them, whatever space is left beside. It
        // is what keeps a cabinet's drawers and its loose notes in bands
        // rather than interleaved.
        place("One"); place("Two")
        val metric = store.newRow(com.eumeter.desktop.model.T.METRICS) {
            put("name", "Three")
            put("inputType", "NOTE")
        }
        com.eumeter.desktop.store.PanelOps.addPanelForMetric(
            store, metric.optString("uid"), metric.optLong("id"), startNewRow = true,
        )
        val third = panels().maxByOrNull { it.optLong("id") }!!
        assertEquals("it begins a fresh row", 2, third.optInt("gridRow"))
        assertEquals("at the left of it", 0, third.optInt("gridCol"))
    }

    @Test fun `panels fill the row before starting a new one`() {
        // Four 2x2 panels fit across an 8-column grid: they belong on ONE
        // row, the way the phone places them.
        place("One"); place("Two"); place("Three"); place("Four")
        assertEquals("all four sit on the first row", setOf(0), panels().map { it.optInt("gridRow") }.toSet())
        assertEquals(
            "and across the columns",
            setOf(0, 2, 4, 6),
            panels().map { it.optInt("gridCol") }.toSet(),
        )
    }

    @Test fun `each panel gets its own id`() {
        place("One"); place("Two"); place("Three")
        val ids = panels().map { it.optLong("id") }
        assertEquals(3, ids.toSet().size)
    }

    // ── Geometry ────────────────────────────────────────────────────────────

    @Test fun `resizing changes only the panel asked for`() {
        val (_, first) = place("One")
        place("Two")
        PanelOps.resize(store, first, colSpan = 4, rowSpan = 3)

        val byId = panels().associateBy { it.optLong("id") }
        assertEquals(4, byId.getValue(first).optInt("gridColSpan"))
        assertEquals(3, byId.getValue(first).optInt("gridRowSpan"))
        val other = byId.keys.first { it != first }
        assertEquals("the other panel is untouched", 2, byId.getValue(other).optInt("gridColSpan"))
    }

    @Test fun `a panel cannot be resized off the grid`() {
        val (_, id) = place("One")
        PanelOps.resize(store, id, colSpan = 99, rowSpan = 0)
        val p = panels().single { it.optLong("id") == id }
        assertTrue("column span is clamped to the grid", p.optInt("gridColSpan") in 1..4)
        assertTrue("a panel always occupies at least one row", p.optInt("gridRowSpan") >= 1)
    }

    @Test fun `moving a panel sets its cell and page`() {
        val (_, id) = place("One")
        PanelOps.move(store, id, col = 2, row = 5, page = 1)
        val p = panels().single { it.optLong("id") == id }
        assertEquals(2, p.optInt("gridCol"))
        assertEquals(5, p.optInt("gridRow"))
        assertEquals(1, p.optInt("gridPage"))
    }

    @Test fun `display config round-trips`() {
        val (_, id) = place("One")
        PanelOps.setDisplayConfig(store, id, """{"showValue":false}""")
        val cfg = JSONObject(panels().single { it.optLong("id") == id }.optString("displayConfig"))
        assertFalse(cfg.getBoolean("showValue"))
    }

    // ── Which metrics a panel shows ─────────────────────────────────────────

    @Test fun `setting a panel's metrics keeps them in order`() {
        val (_, panelId) = place("First")
        val b = newMetric("Second")
        val c = newMetric("Third")
        PanelOps.setMetrics(
            store, panelId,
            metricUidsInOrder = listOf(c.optString("uid"), b.optString("uid")),
            idOfUid = mapOf(c.optString("uid") to c.optLong("id"), b.optString("uid") to b.optLong("id")),
        )
        val mine = links().filter { it.optLong("panelId") == panelId }.sortedBy { it.optInt("position") }
        assertEquals(listOf(c.optString("uid"), b.optString("uid")), mine.map { it.optString("metricUid") })
    }

    @Test fun `setting one panel's metrics leaves other panels alone`() {
        val (_, first) = place("One")
        val (metricTwo, second) = place("Two")
        PanelOps.setMetrics(store, first, emptyList(), emptyMap())

        val stillThere = links().filter { it.optLong("panelId") == second }
        assertEquals(1, stillThere.size)
        assertEquals(metricTwo.optString("uid"), stillThere.single().optString("metricUid"))
    }

    // ── Removing ────────────────────────────────────────────────────────────

    @Test fun `removing a panel does NOT remove the metric or its history`() {
        val (metric, panelId) = place("Sleep")
        Ops.logEntry(store, metric, valueBool = true)

        PanelOps.removePanel(store, panelId)

        assertTrue("the panel is gone", panels().none { it.optLong("id") == panelId })
        assertNotNull("the metric stays", store.row("metrics", metric.optString("uid")))
        assertEquals("and so does everything it recorded", 1,
            store.rows("metricEntries").count { !it.has("deletedAt") })
    }

    @Test fun `removing a panel takes its links with it`() {
        val (_, panelId) = place("One")
        PanelOps.removePanel(store, panelId)
        assertTrue(links().none { it.optLong("panelId") == panelId })
    }

    @Test fun `removing a compound panel removes its children too`() {
        val (_, parent) = place("Parent")
        val (_, child) = place("Child")
        // Nest the child, as a compound panel does.
        store.editOwnLayout {
            val updated = PanelOps.panelsOf(this).map { p ->
                if (p.optLong("id") == child) JSONObject(p.toString()).put("parentPanelId", parent)
                else p
            }
            put("panels", JSONArray().also { arr -> updated.forEach(arr::put) })
        }

        PanelOps.removePanel(store, parent)

        assertTrue("a child with no parent has nowhere to be drawn",
            panels().none { it.optLong("id") == child })
    }

    // ── Locality and durability ─────────────────────────────────────────────

    @Test fun `rearranging writes to this device's own row, under its own identity`() {
        val (_, id) = place("One")
        PanelOps.resize(store, id, 3, 3)

        val ours = store.ownLayout()!!
        // Adoption copies another device's row; from that moment it is OURS,
        // stamped with our writerId, and the device it came from is unaffected.
        assertEquals("desk-1", ours.optString("writerId"))
        assertEquals(3, PanelOps.panelsOf(ours).single { it.optLong("id") == id }.optInt("gridColSpan"))
    }

    @Test fun `an arrangement survives a reload from the folder`() {
        val (_, id) = place("Kept")
        PanelOps.resize(store, id, colSpan = 4, rowSpan = 1)
        store.save()

        val reopened = DesktopStore(folder, writerId = "desk-1", deviceName = "desk").also { it.load() }
        val panel = PanelOps.panelsOf(reopened.ownLayout()).single { it.optLong("id") == id }
        assertEquals(4, panel.optInt("gridColSpan"))
    }

    @Test fun `editing without a layout does nothing rather than crashing`() {
        val bare = DesktopStore(
            Files.createTempDirectory("eumeter-no-layout").toFile(),
            writerId = "desk-2", deviceName = "d",
        ).also { it.load() }
        assertNull(bare.ownLayout())
        assertFalse("no grid to rearrange", PanelOps.resize(bare, 1, 2, 2))
    }

    // ── The phone's anchored undos (FAMILY_UI §13) ───────────────────────────

    @Test fun `an undone flat merge puts both tiles and their links back`() {
        val (a, aId) = place("Mood")
        val (b, bId) = place("Sleep")
        val before = PanelOps.rowsSnapshot(store, listOf(aId, bId))
        assertTrue(PanelOps.mergePanelInto(store, aId, bId))
        assertEquals(1, panels().size)
        PanelOps.restoreRows(store, before)
        assertEquals(setOf(aId, bId), panels().map { it.optLong("id") }.toSet())
        assertEquals(a.optString("uid"), links().single { it.optLong("panelId") == aId }.optString("metricUid"))
        assertEquals(b.optString("uid"), links().single { it.optLong("panelId") == bId }.optString("metricUid"))
        assertFalse(com.eumeter.ui.model.DrawerPanel.isDrawer(panels().first { it.optLong("id") == bId }.optString("displayConfig")))
    }

    @Test fun `an undone new drawer takes the drawer apart and leaves the two as they were`() {
        val (_, aId) = place("Mood")
        val (_, bId) = place("Sleep")
        val before = PanelOps.rowsSnapshot(store, listOf(aId, bId))
        val drawer = PanelOps.newDrawerWith(store, listOf(aId, bId))!!
        PanelOps.restoreRows(store, before, drop = setOf(drawer))
        assertEquals(setOf(aId, bId), panels().map { it.optLong("id") }.toSet())
        assertTrue(panels().none { it.opt("parentPanelId") is Number })
        assertEquals(2, links().size)
    }

    // ── Organise (ui-core's sheet; the desktop's writes) ─────────────────────

    @Test fun `organise moves a loose thing into a new drawer and takes it off again`() {
        val (m, pid) = place("Mood")
        val ops = com.eumeter.desktop.store.OrganiseOps(store, { id -> if (id == m.optLong("id")) m.optString("uid") else null }, null, 0)
        val item = com.eumeter.ui.organise.OrgItem("m:1", "Mood", com.eumeter.ui.organise.OrgKind.METRIC,
            listOf(com.eumeter.ui.organise.OrgPlace(pid, m.optLong("id"), true, "")))
        ops.put(listOf(item), com.eumeter.ui.organise.OrgTarget.NewDrawer("Box"), move = true)
        val drawer = panels().single()
        assertTrue(com.eumeter.ui.model.DrawerPanel.isDrawer(drawer.optString("displayConfig")))
        assertEquals(drawer.optLong("id"), links().single().optLong("panelId"))
        // off the layer: the drawer stays, empty; the metric is untouched
        ops.remove(listOf(item.copy(places = listOf(com.eumeter.ui.organise.OrgPlace(drawer.optLong("id"), m.optLong("id"), false, "Box")))))
        assertTrue(links().isEmpty())
        assertEquals(1, panels().size)
        assertNotNull(store.rows(com.eumeter.desktop.model.T.METRICS).firstOrNull { it.optString("uid") == m.optString("uid") && !it.optBoolean("isArchived") })
    }
}
