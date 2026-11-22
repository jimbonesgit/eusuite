package com.eumeter.euweather

import com.eumeter.euweather.core.Arrangement
import com.eumeter.euweather.core.GRAPH_ROWS
import com.eumeter.euweather.core.PageTile
import com.eumeter.ui.filesmanager.FolderLayout.Cell
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.util.Locale

/**
 * A place's page as tiles (2026-11-22): the suggested arrangement is the
 * graph-first page, tile for tile; taking a tile off, putting it back,
 * moving, resizing within limits, going back to the suggestion; what is kept
 * and read back. A store on a map in memory; no network.
 */
class ArrangementTest {
    private class MapPrefs(val map: MutableMap<String, Any?> = HashMap()) : StorePrefs {
        override fun getString(key: String, def: String?): String? = map[key] as? String ?: def
        @Suppress("UNCHECKED_CAST") override fun getStringSet(key: String, def: Set<String>?): Set<String>? = map[key] as? Set<String> ?: def
        override fun getInt(key: String, def: Int): Int = map[key] as? Int ?: def
        override fun getBoolean(key: String, def: Boolean): Boolean = map[key] as? Boolean ?: def
        override fun edit(): StorePrefs.Editor = object : StorePrefs.Editor {
            val puts = LinkedHashMap<String, Any?>()
            override fun putString(key: String, value: String?): StorePrefs.Editor { puts[key] = value; return this }
            override fun putStringSet(key: String, value: Set<String>?): StorePrefs.Editor { puts[key] = value; return this }
            override fun putInt(key: String, value: Int): StorePrefs.Editor { puts[key] = value; return this }
            override fun putBoolean(key: String, value: Boolean): StorePrefs.Editor { puts[key] = value; return this }
            override fun apply() { for ((k, v) in puts) if (v == null) map.remove(k) else map[k] = v }
        }
    }

    private class Env(override val prefs: MapPrefs, override val dir: File) : StoreEnv {
        override val carryRoot: File = File(dir, "carry")
        override var carryEnabled = false
        override fun arm() {}
    }

    private fun store(prefs: MapPrefs) = Store(Env(prefs, Files.createTempDirectory("euweather-arr").toFile()), Locale.GERMANY)

    /** The page top to bottom, as drawn [wide] dp wide: each band's tiles, left to right. */
    private fun page(cells: Map<String, Cell>, wide: Float = 360f) = Arrangement.bands(cells, wide).map { band -> band.flatMap { it.tiles } }

    @Test fun theSuggestedArrangementIsTheGraphFirstPage() {
        // the order of the page as restored on 2026-11-22: head, graph, span slider, line chips, models, days, then the folds
        assertEquals(
            listOf("head", "graph", "span", "lines", "models", "days", "explore", "usual", "sun", "best", "radar", "nearby", "source"),
            page(Arrangement.suggested).map { it.single().key },
        )
        // every tile the full width, on a phone and on a wide window alike
        for (w in listOf(320f, 360f, 1400f)) assertTrue(Arrangement.bands(Arrangement.suggested, w).all { it.size == 1 && it[0].col == 0 && it[0].span == 8 })
        // sound as it stands: nothing on anything, no gaps
        assertEquals(Arrangement.suggested, Arrangement.normal(Arrangement.suggested))
        assertEquals(GRAPH_ROWS, Arrangement.suggested.getValue("graph").rowSpan)
    }

    @Test fun aNewStoreHasTheSuggestionAndKeepsNothing() {
        val prefs = MapPrefs()
        val s = store(prefs)
        assertEquals(Arrangement.suggested, s.arrangement)
        assertNull(Arrangement.encode(s.arrangement))
        s.arrange(Arrangement.suggested)
        assertFalse(prefs.map.containsKey("page_arrangement"))
    }

    @Test fun takenOffPutBackAndKeptAcrossARestart() {
        val prefs = MapPrefs()
        val s = store(prefs)
        s.arrange(Arrangement.removed(s.arrangement, "sun"))
        assertFalse("sun" in s.arrangement)
        assertEquals(listOf(PageTile.SUN), Arrangement.off(s.arrangement))
        // what stood under it closed up: still no gaps, the order otherwise as it was
        assertEquals(Arrangement.suggested.keys.filter { it != "sun" }, page(s.arrangement).map { it.single().key })
        assertEquals(s.arrangement, Arrangement.normal(s.arrangement))
        // a restart reads the same page back
        val again = store(prefs)
        assertEquals(s.arrangement, again.arrangement)
        // put back: at the foot, the full width
        again.arrange(Arrangement.added(again.arrangement, "sun"))
        assertTrue(Arrangement.off(again.arrangement).isEmpty())
        assertEquals("sun", page(again.arrangement).last().single().key)
        assertEquals(8, again.arrangement.getValue("sun").colSpan)
        // putting back what is there changes nothing
        assertEquals(again.arrangement, Arrangement.added(again.arrangement, "sun"))
    }

    @Test fun backToTheSuggestedArrangementAndItsUndo() {
        val prefs = MapPrefs()
        val s = store(prefs)
        s.arrange(Arrangement.removed(Arrangement.removed(s.arrangement, "radar"), "head"))
        val mine = s.arrangement
        assertTrue(prefs.map.containsKey("page_arrangement"))
        s.arrange(Arrangement.suggested)
        assertEquals(Arrangement.suggested, s.arrangement)
        assertFalse(prefs.map.containsKey("page_arrangement"))       // the suggestion is never written down
        s.arrange(mine)                                               // the undo: the page as it was arranged
        assertEquals(mine, store(prefs).arrangement)
    }

    @Test fun everythingTakenOffIsAnEmptyPageNotTheSuggestion() {
        val prefs = MapPrefs()
        val s = store(prefs)
        var c = s.arrangement
        for (t in PageTile.entries) c = Arrangement.removed(c, t.key)
        s.arrange(c)
        assertTrue(store(prefs).arrangement.isEmpty())
        assertEquals(PageTile.entries, Arrangement.off(store(prefs).arrangement))
    }

    @Test fun movedTilesBumpAndLeaveNoGaps() {
        // the days dragged to the top: they are first, everything is still on the page once, nothing overlaps
        val c = Arrangement.moved(Arrangement.suggested, "days", 0, 0)
        assertEquals("days", page(c).first().single().key)
        assertEquals(Arrangement.suggested.keys, c.keys)
        assertEquals(c, Arrangement.normal(c))
        val taken = HashSet<Pair<Int, Int>>()
        for (cell in c.values) for (r in 0 until cell.rowSpan) for (col in 0 until cell.colSpan) assertTrue(taken.add((cell.col + col) to (cell.row + r)))
        // a tile dropped far below everything comes up to the foot: a gap means nothing here
        val far = Arrangement.moved(Arrangement.suggested, "head", 0, 400)
        assertEquals("head", page(far).last().single().key)
        assertEquals(far.values.sumOf { it.rowSpan }, far.values.maxOf { it.row + it.rowSpan })
    }

    @Test fun resizedWithinLimits() {
        // on a phone (336 dp of grid) the graph cannot be made narrower than the page; on a wide window it can, down to its least width
        assertEquals(8, Arrangement.resized(Arrangement.suggested, "graph", 2, GRAPH_ROWS, 336f).getValue("graph").colSpan)
        assertEquals(3, Arrangement.minCols(PageTile.GRAPH, 1000f))
        assertEquals(Arrangement.minCols(PageTile.GRAPH, 1000f), Arrangement.resized(Arrangement.suggested, "graph", 1, GRAPH_ROWS, 1000f).getValue("graph").colSpan)
        // the graph may be made taller or lower, within limits; a row of chips is as tall as it is
        assertEquals(10, Arrangement.resized(Arrangement.suggested, "graph", 8, 40, 336f).getValue("graph").rowSpan)
        assertEquals(3, Arrangement.resized(Arrangement.suggested, "graph", 8, 1, 336f).getValue("graph").rowSpan)
        assertEquals(PageTile.LINES.rows, Arrangement.resized(Arrangement.suggested, "lines", 8, 9, 336f).getValue("lines").rowSpan)
    }

    @Test fun besideEachOtherOnAWideWindowUnderEachOtherOnANarrowOne() {
        // the days made half as wide and set beside the graph (which is made half as wide too)
        var c = Arrangement.resized(Arrangement.suggested, "graph", 4, GRAPH_ROWS, 1000f)
        c = Arrangement.resized(c, "days", 4, 4, 1000f)
        c = Arrangement.moved(c, "days", 4, c.getValue("graph").row)
        val wide = Arrangement.bands(c, 1000f)
        val band = wide.first { b -> b.any { PageTile.GRAPH in it.tiles } }
        assertEquals(listOf(0, 4), band.map { it.col })
        assertEquals(listOf(4, 4), band.map { it.span })
        assertTrue(band[1].tiles.contains(PageTile.DAYS))
        // the same arrangement in a window made narrow: nothing is squeezed, every tile the full width, in reading order
        val narrow = Arrangement.bands(c, 400f)
        assertTrue(narrow.all { it.size == 1 && it[0].span == 8 && it[0].tiles.size == 1 })
        assertEquals(PageTile.entries.size, narrow.size)
        val order = narrow.map { it[0].tiles[0] }
        assertTrue(order.indexOf(PageTile.GRAPH) < order.indexOf(PageTile.DAYS))
    }

    @Test fun whatIsKeptIsReadBackSoundWhateverItSays() {
        // an unknown tile is dropped, an overlap is undone, a tile outside the grid is brought in
        val c = Arrangement.decode("0,0,8,3\thead\n0,1,8,5\tgraph\n6,9,8,2\tsun\n0,0,2,2\tno-such-tile")
        assertEquals(setOf("head", "graph", "sun"), c.keys)
        assertEquals(c, Arrangement.normal(c))
        assertEquals(0, c.getValue("sun").col)
        assertEquals(Arrangement.suggested, Arrangement.decode(null))
        assertEquals(Arrangement.suggested, Arrangement.decode(""))
        assertEquals(c, Arrangement.decode(Arrangement.encode(c)))
    }
}
