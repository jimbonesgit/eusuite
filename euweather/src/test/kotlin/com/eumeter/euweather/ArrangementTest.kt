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
 * and read back; one arrangement for every place or a place's own. A store
 * on a map in memory; no network.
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

    /** The page in reading order, as the grid draws it [wide] dp wide. */
    private fun page(cells: Map<String, Cell>, wide: Float = 360f) = drawnTiles(cells, wide).keys.toList()
    private fun drawnTiles(cells: Map<String, Cell>, wide: Float) = Arrangement.drawn(cells, wide).mapKeys { Arrangement.tileOf(it.key)!! }

    /** No two tiles of [cells] on one cell. */
    private fun assertNoOverlap(cells: Collection<Cell>) {
        val taken = HashSet<Pair<Int, Int>>()
        for (cell in cells) for (r in 0 until cell.rowSpan) for (col in 0 until cell.colSpan) assertTrue(taken.add((cell.col + col) to (cell.row + r)))
    }

    @Test fun theSuggestedArrangementIsTheGraphFirstPage() {
        // the order of the page as restored on 2026-11-22: head, graph, span slider, line chips, models, days, then the folds
        assertEquals(
            listOf("head", "graph", "span", "lines", "models", "days", "explore", "usual", "sun", "best", "radar", "nearby", "source"),
            page(Arrangement.suggested).map { it.key },
        )
        // drawn as it is — every tile the full width, one under another — on a phone and on a wide window alike
        for (w in listOf(320f, 360f, 1400f)) assertEquals(Arrangement.suggested, Arrangement.drawn(Arrangement.suggested, w))
        assertTrue(Arrangement.suggested.values.all { it.col == 0 && it.colSpan == 8 })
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
        assertEquals(Arrangement.suggested.keys.filter { it != "sun" }, page(s.arrangement).map { it.key })
        assertEquals(s.arrangement, Arrangement.normal(s.arrangement))
        // a restart reads the same page back
        val again = store(prefs)
        assertEquals(s.arrangement, again.arrangement)
        // put back: at the foot, the full width
        again.arrange(Arrangement.added(again.arrangement, "sun"))
        assertTrue(Arrangement.off(again.arrangement).isEmpty())
        assertEquals("sun", page(again.arrangement).last().key)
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
        assertEquals("days", page(c).first().key)
        assertEquals(Arrangement.suggested.keys, c.keys)
        assertEquals(c, Arrangement.normal(c))
        assertNoOverlap(c.values)
        // a tile dropped far below everything comes up to the foot: a gap means nothing here
        val far = Arrangement.moved(Arrangement.suggested, "head", 0, 400)
        assertEquals("head", page(far).last().key)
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
        // any other tile is never lower than suggested, and may be made up to six rows taller
        assertEquals(PageTile.LINES.rows, Arrangement.resized(Arrangement.suggested, "lines", 8, 1, 336f).getValue("lines").rowSpan)
        assertEquals(PageTile.LINES.rows + 6, Arrangement.resized(Arrangement.suggested, "lines", 8, 40, 336f).getValue("lines").rowSpan)
    }

    @Test fun aTileMadeARowTallerShiftsEverythingBelowDownAndChangesNothingElse() {
        // Jim, 2026-11-23: "give the lines their figures an extra row of grid and shift everything else down no other change"
        val before = Arrangement.suggested
        val after = Arrangement.resized(before, "lines", 8, PageTile.LINES.rows + 1, 336f)
        assertEquals(1, Arrangement.extraRows(after, "lines"))
        assertEquals(page(before), page(after))                                     // the same order
        assertNoOverlap(after.values)
        val at = before.getValue("lines").row
        for ((k, c) in before) {
            val now = after.getValue(k)
            assertEquals(c.col to c.colSpan, now.col to now.colSpan)
            if (k != "lines") assertEquals(c.rowSpan, now.rowSpan)
            assertEquals(k, if (c.row > at) c.row + 1 else c.row, now.row)          // below it: one row down; above it: where it was
        }
        // and back: the page as it was — nothing is kept for the suggested arrangement
        assertEquals(before, Arrangement.resized(after, "lines", 8, PageTile.LINES.rows, 336f))
        // the graph's rows are its plot's height, not room beside it
        assertEquals(0, Arrangement.extraRows(Arrangement.resized(before, "graph", 8, 9, 336f), "graph"))
    }

    @Test fun chipsGoOntoAsManyLinesAsTheirTileHasRoomFor() {
        val chips = List(10) { 100 }
        // one line: everything on it, the strip as wide as they are (it scrolls)
        assertEquals(10 * 100 + 9 * 8 to List(10) { 0 }, com.eumeter.euweather.core.chipLines(chips, 8, 320, 1))
        // room for four lines in 320: three a line (3 × 100 + 2 × 8 = 316), nothing scrolls
        val (w4, l4) = com.eumeter.euweather.core.chipLines(chips, 8, 320, 4)
        assertEquals(320, w4)
        assertEquals(listOf(0, 0, 0, 1, 1, 1, 2, 2, 2, 3), l4)
        // two lines only: five a line, in the narrowest strip that takes them
        val (w2, l2) = com.eumeter.euweather.core.chipLines(chips, 8, 320, 2)
        assertEquals(5 * 100 + 4 * 8, w2)
        assertEquals(listOf(0, 0, 0, 0, 0, 1, 1, 1, 1, 1), l2)
        // a wide tile takes them all on one line though it was given two
        assertEquals(List(10) { 0 }, com.eumeter.euweather.core.chipLines(chips, 8, 1200, 2).second)
        // a chip wider than the tile is not squeezed
        assertEquals(400, com.eumeter.euweather.core.chipLines(listOf(400, 50), 8, 320, 2).first)
        assertEquals(320 to emptyList<Int>(), com.eumeter.euweather.core.chipLines(emptyList(), 8, 320, 2))
    }

    @Test fun theChipsOrderIsThePersonsAndIsKept() {
        val prefs = MapPrefs()
        val s = store(prefs)
        val lines = com.eumeter.euweather.core.Line.entries
        assertEquals(lines, s.lineOrder)
        s.moveLine(lines.lastIndex, 0)                                               // the last chip dragged to the front
        assertEquals(lines.last(), s.lineOrder.first())
        assertEquals(lines.dropLast(1), s.lineOrder.drop(1))
        assertEquals(s.lineOrder, store(prefs).lineOrder)                            // read back
        s.moveLine(0, lines.lastIndex)                                               // and back: nothing is kept for the app's own order
        assertFalse(prefs.map.containsKey("line_order"))
        val models = com.eumeter.euweather.core.Model.entries
        s.moveModel(0, 2)
        assertEquals(listOf(models[1], models[2], models[0]), store(prefs).modelOrder.take(3))
        // a line the kept order does not name (added to the app since) comes after those it does; an unknown name is passed over
        assertEquals(listOf("c", "a", "b"), com.eumeter.euweather.core.orderOf("c,zz,a", listOf("a", "b", "c")) { it })
    }

    @Test fun besideEachOtherOnAWideWindowUnderEachOtherOnANarrowOne() {
        // the days made half as wide and set beside the graph (which is made half as wide too)
        var c = Arrangement.resized(Arrangement.suggested, "graph", 4, GRAPH_ROWS, 1000f)
        c = Arrangement.resized(c, "days", 4, 4, 1000f)
        c = Arrangement.moved(c, "days", 4, c.getValue("graph").row)
        // wide enough: drawn in the cells as arranged, the days beside the graph
        assertEquals(c, Arrangement.drawn(c, 1000f))
        val wide = drawnTiles(c, 1000f)
        assertEquals(wide.getValue(PageTile.GRAPH).row, wide.getValue(PageTile.DAYS).row)
        assertEquals(0 to 4, wide.getValue(PageTile.GRAPH).let { it.col to it.colSpan })
        assertEquals(4 to 4, wide.getValue(PageTile.DAYS).let { it.col to it.colSpan })
        // the same arrangement in a window made narrow: nothing is squeezed, every tile the full width, in reading
        // order, none on another and no rows left empty — and what is kept has not changed
        val narrow = drawnTiles(c, 400f)
        assertEquals(PageTile.entries.toSet(), narrow.keys)
        assertTrue(narrow.values.all { it.col == 0 && it.colSpan == 8 })
        assertNoOverlap(narrow.values)
        assertEquals(narrow.values.sumOf { it.rowSpan }, narrow.values.maxOf { it.row + it.rowSpan })
        assertEquals(narrow.values.map { it.row }.sorted(), narrow.values.map { it.row })
        assertTrue(page(c, 400f).indexOf(PageTile.GRAPH) < page(c, 400f).indexOf(PageTile.DAYS))
        // a band taken apart pushes down what is under it, a band left alone keeps its tiles side by side
        var two = Arrangement.resized(c, "sun", 4, 2, 1000f)
        two = Arrangement.resized(two, "best", 4, 2, 1000f)
        two = Arrangement.moved(two, "best", 4, two.getValue("sun").row)
        val mixed = drawnTiles(two, 500f)                 // 4 of 8 columns of 500 dp = 250 dp: enough for a fold (240), not for the graph (300)
        assertEquals(8, mixed.getValue(PageTile.GRAPH).colSpan)
        assertEquals(4, mixed.getValue(PageTile.SUN).colSpan)
        assertEquals(mixed.getValue(PageTile.SUN).row, mixed.getValue(PageTile.BEST).row)
        assertNoOverlap(mixed.values)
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

    // ── One arrangement for every place, or a place's own (Jim, 2026-11-22) ──

    private val lyon = com.eumeter.euweather.core.Place("Lyon", "France", 45.76, 4.84)
    private val kyoto = com.eumeter.euweather.core.Place("Kyoto", "Japan", 35.01, 135.77)

    @Test fun everyPlaceIsArrangedAlikeUntilOneIsGivenItsOwn() {
        val prefs = MapPrefs()
        val s = store(prefs)
        s.add(lyon); s.add(kyoto)
        val all = Arrangement.removed(s.arrangement, "sun")
        s.arrange(all)
        assertEquals(all, s.arrangementOf(lyon.page))
        assertEquals(all, s.arrangementOf(kyoto.page))
        assertFalse(s.hasOwnArrangement(lyon.page))
        assertFalse(prefs.map.containsKey("page_arrangements"))
        assertFalse(prefs.map.containsKey("page_arrangement_own"))
    }

    @Test fun onlyThisPlaceForksTheArrangementAndTheOthersDoNotMove() {
        val prefs = MapPrefs()
        val s = store(prefs)
        s.add(lyon); s.add(kyoto)
        val all = Arrangement.removed(s.arrangement, "sun")
        s.arrange(all)
        // choosing "only Lyon" moves nothing: its own begins as the arrangement it had
        s.useOwnArrangement(lyon.page, true)
        assertTrue(s.hasOwnArrangement(lyon.page))
        assertEquals(all, s.arrangementOf(lyon.page))
        // a change to Lyon's is Lyon's alone
        val lyons = Arrangement.moved(Arrangement.removed(all, "radar"), "days", 0, 0)
        s.arrange(lyons, lyon.page)
        assertEquals(lyons, s.arrangementOf(lyon.page))
        assertEquals(all, s.arrangement)
        assertEquals(all, s.arrangementOf(kyoto.page))
        // and a change to every place's does not reach Lyon
        val all2 = Arrangement.removed(all, "source")
        s.arrange(all2)
        assertEquals(all2, s.arrangementOf(kyoto.page))
        assertEquals(lyons, s.arrangementOf(lyon.page))
        // a restart reads both back
        val again = store(prefs)
        assertTrue(again.hasOwnArrangement(lyon.page))
        assertFalse(again.hasOwnArrangement(kyoto.page))
        assertEquals(lyons, again.arrangementOf(lyon.page))
        assertEquals(all2, again.arrangementOf(kyoto.page))
    }

    @Test fun backToEveryPlaceThrowsNothingAway() {
        val prefs = MapPrefs()
        val s = store(prefs)
        s.add(lyon)
        s.useOwnArrangement(lyon.page, true)
        val lyons = Arrangement.removed(s.arrangementOf(lyon.page), "nearby")
        s.arrange(lyons, lyon.page)
        // "every place" again: Lyon is shown as every place is…
        s.useOwnArrangement(lyon.page, false)
        assertFalse(s.hasOwnArrangement(lyon.page))
        assertEquals(Arrangement.suggested, s.arrangementOf(lyon.page))
        // …its own is kept (across a restart too), and "only Lyon" comes back to it, not to a fresh copy
        val again = store(prefs)
        assertFalse(again.hasOwnArrangement(lyon.page))
        assertEquals(lyons, again.ownArrangements[lyon.page])
        again.arrange(Arrangement.removed(again.arrangement, "head"))
        again.useOwnArrangement(lyon.page, true)
        assertEquals(lyons, again.arrangementOf(lyon.page))
        // choosing what is already chosen changes nothing
        again.useOwnArrangement(lyon.page, true)
        assertEquals(lyons, again.arrangementOf(lyon.page))
    }

    @Test fun aPlacesOwnMayBeTheSuggestedOneWhileEveryPlaceIsNot() {
        val prefs = MapPrefs()
        val s = store(prefs)
        s.add(lyon); s.add(kyoto)
        s.arrange(Arrangement.removed(s.arrangement, "sun"))
        s.useOwnArrangement(kyoto.page, true)
        s.arrange(Arrangement.suggested, kyoto.page)                  // "Back to the suggested arrangement", for Kyoto only
        val again = store(prefs)
        assertEquals(Arrangement.suggested, again.arrangementOf(kyoto.page))
        assertFalse("sun" in again.arrangementOf(lyon.page))
        // and one with every tile taken off is an empty page, not the suggestion
        var none = again.arrangementOf(kyoto.page)
        for (t in PageTile.entries) none = Arrangement.removed(none, t.key)
        again.arrange(none, kyoto.page)
        assertTrue(store(prefs).arrangementOf(kyoto.page).isEmpty())
    }

    @Test fun keptByThePageNotByTheSpot() {
        // "Here" is its own page even on a saved place's spot: each may have its own arrangement
        val prefs = MapPrefs()
        val s = store(prefs)
        s.add(lyon)
        val here = s.moveHere(lyon.lat, lyon.lon)
        assertEquals(lyon.key, here.key)
        s.useOwnArrangement(here.page, true)
        val heres = Arrangement.removed(s.arrangementOf(here.page), "explore")
        s.arrange(heres, here.page)
        assertEquals(heres, s.arrangementOf("here"))
        assertEquals(Arrangement.suggested, s.arrangementOf(lyon.page))
        // "here" moving with the phone keeps its page, and so its arrangement
        val moved = s.moveHere(35.01, 135.77)
        assertEquals(heres, store(prefs).arrangementOf(moved.page))
        // any page id is taken as it is: nothing assumes one page per place
        s.arrange(Arrangement.removed(Arrangement.suggested, "days"), "${lyon.page}#2")
        s.useOwnArrangement("${lyon.page}#2", true)
        assertFalse("days" in store(prefs).arrangementOf("${lyon.page}#2"))
        assertTrue("days" in store(prefs).arrangementOf(lyon.page))
    }

    @Test fun aRemovedPlaceTakesItsOwnArrangementWithIt() {
        val prefs = MapPrefs()
        val s = store(prefs)
        s.add(lyon); s.add(kyoto)
        s.useOwnArrangement(lyon.page, true)
        s.arrange(Arrangement.removed(s.arrangementOf(lyon.page), "sun"), lyon.page)
        s.remove(lyon)
        assertFalse(prefs.map.containsKey("page_arrangements"))
        assertFalse(prefs.map.containsKey("page_arrangement_own"))
        // added again, it is arranged as every place
        val again = store(prefs)
        again.add(lyon)
        assertFalse(again.hasOwnArrangement(lyon.page))
        assertEquals(Arrangement.suggested, again.arrangementOf(lyon.page))
    }

    @Test fun whatIsKeptPerPageIsReadBackSoundWhateverItSays() {
        // not JSON at all: no page has its own; a page named as using its own with nothing kept is as every place
        val broken = MapPrefs(hashMapOf<String, Any?>("page_arrangements" to "{not json", "page_arrangement_own" to setOf(lyon.page)))
        val s = store(broken)
        assertFalse(s.hasOwnArrangement(lyon.page))
        assertEquals(Arrangement.suggested, s.arrangementOf(lyon.page))
        // and choosing "only Lyon" there still gives it its own
        s.useOwnArrangement(lyon.page, true)
        assertTrue(s.hasOwnArrangement(lyon.page))
    }

    // ── Every tile has its place (Jim, 2026-12-03: "each tile to be for its own location") ──

    @Test fun anArrangementMadeBeforeIsEveryTileOfThePagesOwnPlace() {
        // kept by an earlier euweather: the very same lines, every tile the page's own place, nothing migrated
        val prefs = MapPrefs(hashMapOf<String, Any?>("page_arrangement" to "0,0,8,5\tgraph\n0,5,4,3\thead"))
        val s = store(prefs)
        assertEquals(setOf("graph", "head"), s.arrangement.keys)
        assertTrue(s.arrangement.keys.all { Arrangement.placeOf(it) == null })
        assertEquals(PageTile.GRAPH, Arrangement.tileOf("graph"))
    }

    @Test fun tilesOfSeveralPlacesStandOnOnePageAndAreKept() {
        val prefs = MapPrefs()
        val s = store(prefs)
        s.add(lyon); s.add(kyoto)
        // here's graph big at the top, Kyoto's now beside Lyon's now under it
        var c = Arrangement.added(Arrangement.suggested, Arrangement.keyOf(PageTile.HEAD, kyoto.page))
        assertEquals("head@${kyoto.page}", Arrangement.keyOf(PageTile.HEAD, kyoto.page))
        assertEquals(kyoto.page, Arrangement.placeOf("head@${kyoto.page}"))
        assertEquals(PageTile.HEAD, Arrangement.tileOf("head@${kyoto.page}"))
        // the same kind may stand once per place: the page's own head and Kyoto's both
        assertTrue("head" in c && "head@${kyoto.page}" in c)
        c = Arrangement.resized(c, "head@${kyoto.page}", 4, PageTile.HEAD.rows, 1000f)
        s.arrange(c)
        val again = store(prefs)
        assertEquals(c, again.arrangement)
        assertEquals(4, again.arrangement.getValue("head@${kyoto.page}").colSpan)
        // drawn by key; the kinds of another place are listed apart from the page's own
        assertTrue("head@${kyoto.page}" in Arrangement.drawn(c, 1000f))
        assertTrue(PageTile.HEAD !in Arrangement.offFor(c, kyoto.page))
        assertTrue(PageTile.GRAPH in Arrangement.offFor(c, kyoto.page))
        assertTrue(Arrangement.off(c).isEmpty())
    }

    @Test fun aTileChangesItsPlaceWhereItStands() {
        val c = Arrangement.suggested
        val graphAt = c.getValue("graph")
        val toKyoto = Arrangement.retargeted(c, "graph", kyoto.page)
        assertEquals(graphAt, toKyoto.getValue("graph@${kyoto.page}"))
        assertFalse("graph" in toKyoto)
        assertEquals(PageTile.GRAPH, Arrangement.off(toKyoto).single())
        // and back to the page's own place, as it was
        assertEquals(c, Arrangement.retargeted(toKyoto, "graph@${kyoto.page}", null))
        // never onto a place that already has that kind here
        val both = Arrangement.added(toKyoto, "graph")
        assertEquals(both, Arrangement.retargeted(both, "graph", kyoto.page))
    }

    @Test fun aRemovedPlaceTakesItsTilesOffEveryArrangement() {
        val prefs = MapPrefs()
        val s = store(prefs)
        s.add(lyon); s.add(kyoto)
        s.arrange(Arrangement.added(Arrangement.suggested, "head@${kyoto.page}"))
        s.useOwnArrangement(lyon.page, true)
        s.arrange(Arrangement.added(s.arrangementOf(lyon.page), "days@${kyoto.page}"), lyon.page)
        s.remove(kyoto)
        assertEquals(Arrangement.suggested, s.arrangement)
        assertEquals(Arrangement.suggested, s.arrangementOf(lyon.page))
        assertEquals(Arrangement.suggested, store(prefs).arrangement)
    }
}
