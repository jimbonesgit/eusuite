package com.eumeter.desktop

import com.eumeter.desktop.model.T
import com.eumeter.desktop.store.BrowserBookmarks
import com.eumeter.desktop.store.CabinetOps
import com.eumeter.desktop.store.DesktopStore
import com.eumeter.desktop.store.PanelOps
import com.eumeter.ui.widget.WidgetKind
import com.eumeter.ui.widget.WidgetSpec
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files

/** Bookmarks into a cabinet (Jim, 2026-11-14). */
class BrowserBookmarksTest {
    private fun store() = DesktopStore(Files.createTempDirectory("bm").toFile(), "desk").also {
        it.load()
        // A device only has a grid once it has adopted one; seed an empty layout the way adoption would.
        it.adoptLayout(JSONObject().put("uid", "seed").put("writerId", "phone-1").put("panels", org.json.JSONArray()).put("panelMetrics", org.json.JSONArray()))
    }

    // The shape eubrowser/desktop/eumeter_outbox.py --bookmarks prints.
    private val json = """{"folders":[
        {"path":["Bookmarks toolbar"],"links":[{"title":"Zebra","url":"https://z.example/"},{"title":"Apple","url":"https://a.example/"}]},
        {"path":["Bookmarks toolbar","Work"],"links":[{"title":"","url":"https://w.example/x"}]},
        {"path":["Other bookmarks"],"links":[]}
    ]}"""

    @Test fun `folders and links read in the person's own order`() {
        val f = BrowserBookmarks.parse(json)
        assertEquals(listOf("Bookmarks toolbar", "Bookmarks toolbar › Work"), f.map { it.label })     // a folder with no links is not offered
        assertEquals(listOf("Zebra", "Apple"), f[0].links.map { it.title })                           // theirs, not the alphabet's
        assertEquals("https://w.example/x", f[1].links[0].title)                                      // an untitled bookmark shows its address
        assertTrue(BrowserBookmarks.parse("not json").isEmpty())
    }

    @Test fun `each bookmark becomes a website tile in its folder's drawer, once`() {
        val s = store()
        val folders = BrowserBookmarks.parse(json)
        val first = BrowserBookmarks.import(s, folders)
        assertEquals(3, first.tiles); assertEquals(3, first.drawers)                                  // cabinet + toolbar + Work

        val drawers = CabinetOps.drawersLive(s)
        val cabinet = drawers.single { it.isNull("parentUid") }
        assertEquals("Bookmarks", cabinet.optString("name"))
        val toolbar = drawers.single { it.optString("name") == "Bookmarks toolbar" }
        val work = drawers.single { it.optString("name") == "Work" }
        assertEquals(cabinet.optString("uid"), toolbar.optString("parentUid"))
        assertEquals(toolbar.optString("uid"), work.optString("parentUid"))

        val tiles = s.rows(T.METRICS).filter { it.optString("inputType") == "WIDGET" }
        assertEquals(3, tiles.size)
        val zebra = tiles.single { it.optString("name") == "Zebra" }
        val spec = WidgetSpec.parse(zebra.optString("config"))
        assertNotNull(spec); assertEquals(WidgetKind.WEB, spec!!.kind); assertEquals("https://z.example/", spec.url)
        assertEquals(toolbar.optString("uid"), CabinetOps.drawerUidOf(zebra))

        // panels: a door on home for the cabinet, doors for the two folders in their parents, a tile for each link where it is filed
        val panels = PanelOps.panelsOf(s.ownLayoutOrRoom())
        fun doorFor(uid: String) = panels.singleOrNull { JSONObject(it.optString("displayConfig", "{}")).optString("drawerDoorFor") == uid }
            ?: error("no door for $uid among: " + panels.joinToString(" | ") { it.optString("displayConfig") + "@" + it.optString("drawerUid", "home") })
        assertEquals("", doorFor(cabinet.optString("uid")).optString("drawerUid", ""))
        assertEquals(cabinet.optString("uid"), doorFor(toolbar.optString("uid")).optString("drawerUid"))
        assertEquals(toolbar.optString("uid"), doorFor(work.optString("uid")).optString("drawerUid"))
        assertEquals(6, panels.size)

        // again: nothing new. A new bookmark later: only that one.
        assertEquals(BrowserBookmarks.Result(0, 0), BrowserBookmarks.import(s, folders))
        val more = BrowserBookmarks.parse(json.replace("""{"title":"Apple"""", """{"title":"New","url":"https://n.example/"},{"title":"Apple""""))
        assertEquals(BrowserBookmarks.Result(1, 0), BrowserBookmarks.import(s, more))
        assertEquals(7, PanelOps.panelsOf(s.ownLayoutOrRoom()).size)
    }
}
