package com.eumeter.eutube.phone.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TilesTest {
    private val grid = TileGrid(columns = 2, tileWidth = 100, tileHeight = 60, gap = 10)

    @Test fun tilesSitRowByRow() {
        assertEquals(listOf(0 to 0, 110 to 0, 0 to 70, 110 to 70, 0 to 140), (0..4).map { grid.x(it) to grid.y(it) })
        assertEquals(210, grid.width)
        assertEquals(0, grid.height(0)); assertEquals(60, grid.height(2)); assertEquals(200, grid.height(5))
    }

    @Test fun aPointIsOverTheCellItIsIn() {
        assertEquals(0, grid.placeAt(5, 5, 5))
        assertEquals(1, grid.placeAt(150, 30, 5))
        assertEquals(2, grid.placeAt(99, 75, 5))
        assertEquals(3, grid.placeAt(111, 129, 5))
        assertEquals(0, grid.placeAt(105, 65, 5))                        // in the gaps: the cell before
    }

    @Test fun pastTheEdgesItIsTheNearestPlaceAndNeverOneThatDoesNotExist() {
        assertEquals(0, grid.placeAt(-50, -50, 5))
        assertEquals(1, grid.placeAt(9_999, 0, 5))
        assertEquals(4, grid.placeAt(0, 9_999, 5))
        assertEquals(4, grid.placeAt(150, 150, 5))                       // the empty cell after the last tile is the last tile's
        assertEquals(0, grid.placeAt(10, 10, 0))
        assertEquals(0, grid.placeAt(500, 500, 1))
    }

    @Test fun asManyColumnsAsFit() {
        assertEquals(1, TileGrid.fit(150, 160, 60, 10).columns)
        assertEquals(2, TileGrid.fit(330, 160, 60, 10).columns)
        assertEquals(160, TileGrid.fit(330, 160, 60, 10).tileWidth)
        assertEquals(3, TileGrid.fit(600, 160, 60, 10).columns)
        assertEquals(600, TileGrid.fit(600, 160, 60, 10).width.let { it + (600 - it) })   // never wider than the room
        assertTrue(TileGrid.fit(600, 160, 60, 10).width <= 600)
    }

    @Test fun nearAnEndTheListScrollsFasterTheNearer() {
        fun at(y: Int) = TileGrid.edgeScroll(y, top = 100, bottom = 900, edge = 80, most = 24)
        assertEquals(0, at(500)); assertEquals(0, at(180)); assertEquals(0, at(820))
        assertTrue(at(170) < 0 && at(170) > at(120))                     // slower farther from the edge
        assertEquals(-24, at(100)); assertEquals(-24, at(20))            // at and past the top: as fast as it goes
        assertTrue(at(830) > 0 && at(830) < at(880))
        assertEquals(24, at(900)); assertEquals(24, at(2_000))
        assertEquals(-1, at(179))                                        // just inside: it moves at all
        assertEquals(0, TileGrid.edgeScroll(50, 0, 100, 80, 24))         // a window too short to have a middle does not scroll
    }

    @Test fun theOthersStepAsideWhileATileIsDragged() {
        val drag = TileDrag(listOf("a", "b", "c", "d"), "b")
        assertFalse(drag.over(1))                                        // still where it was
        assertTrue(drag.over(3))
        assertEquals(listOf("a", "c", "d", "b"), drag.order)
        assertFalse(drag.over(3))
        assertTrue(drag.over(0))
        assertEquals(listOf("b", "a", "c", "d"), drag.order)
        assertTrue(drag.over(99))                                        // past the end is the end
        assertEquals(listOf("a", "c", "d", "b"), drag.order)
        assertEquals(3, drag.drop())
    }

    @Test fun letGoWhereItBeganNothingIsKept() {
        val drag = TileDrag(listOf("a", "b", "c"), "a")
        drag.over(2); drag.over(0)
        assertNull(drag.drop())
    }

    @Test fun aDragCalledOffIsTheOrderBefore() {
        val drag = TileDrag(listOf("a", "b", "c"), "c")
        drag.over(0)
        assertEquals(listOf("a", "b", "c"), drag.cancel())
        assertEquals(listOf("a", "b", "c"), drag.order)
        assertNull(drag.drop())
    }

    @Test fun aDroppedTileIsKeptInTheArrangementAmongHiddenOnesToo() {
        val store = FakeStore()
        val sources = Sources(store)
        val mine = sources.add("Mine", "example.org/feed", SourceKind.FEED).source!!
        val a = Arrangement(store)
        val before = a.places(sources.list).map { it.key }
        a.hide(sources.list, before[1], true)
        val drag = TileDrag(before, Arrangement.key(mine))
        drag.over(1)
        a.moveTo(sources.list, drag.key, drag.drop()!!)
        assertEquals(drag.order, a.places(sources.list).map { it.key })
        assertTrue(a.places(sources.list)[2].hidden)                     // the hidden place kept its state, one place on
        a.moveTo(sources.list, "s:nothing", 0)                           // a tile that is not there moves nothing
        assertEquals(drag.order, a.places(sources.list).map { it.key })
    }
}

class TvPlayerTest {
    private val engine = FakeEngine()
    private var now = 1_000L
    private val model = PlayerModel(engine, { now }) { }
    private val ui get() = model.ui
    private fun playing(at: Long = 0) { engine.positionMs = at; model.onPlaying(); model.tick() }

    @Test fun okPlaysAndPausesAndBringsTheControlsUp() {
        playing()
        now += PlayerModel.HIDE_MS; model.tick()
        assertFalse(ui.controls)
        assertTrue(model.tvKey(TvKey.OK))
        assertEquals(listOf("pause"), engine.did)
        assertTrue(ui.controls)
        model.onPaused()
        model.tvKey(TvKey.OK, repeat = 3)                                // OK held does not flicker between the two
        assertEquals(listOf("pause"), engine.did)
        model.tvKey(TvKey.PLAY_PAUSE)
        assertEquals(listOf("pause", "play"), engine.did)
    }

    @Test fun theMediaKeysDoWhatTheySayAndNoMore() {
        playing()
        model.tvKey(TvKey.PLAY)
        assertTrue(engine.did.isEmpty())                                 // already playing
        model.tvKey(TvKey.PAUSE)
        assertEquals(listOf("pause"), engine.did)
        model.onPaused()
        model.tvKey(TvKey.PAUSE)
        assertEquals(listOf("pause"), engine.did)
        model.tvKey(TvKey.PLAY)
        assertEquals(listOf("pause", "play"), engine.did)
    }

    @Test fun aPressOfRightSkipsTenSecondsWhenItIsLetGo() {
        playing(60_000)
        model.tvKey(TvKey.RIGHT)
        assertEquals(70_000L, ui.shownMs)
        assertTrue(engine.did.isEmpty())                                 // the bar shows where; playback has not moved yet
        model.holdEnd()
        assertEquals(listOf("seek:70000"), engine.did)
        assertNull(ui.scrubMs)
    }

    @Test fun heldTheStepsGrowAndPlaybackMovesOnce() {
        playing(0)
        var expected = 0L
        for (repeat in 0..20) { model.tvKey(TvKey.RIGHT, repeat); expected += PlayerModel.holdStep(repeat) * 1000L }
        assertEquals(5 * 10 + 10 * 30 + 6 * 60, (expected / 1000).toInt())
        assertEquals(minOf(expected, engine.durationMs), ui.shownMs)
        assertTrue(engine.did.isEmpty())
        model.holdEnd()
        assertEquals(1, engine.did.size)
        assertEquals(120, PlayerModel.holdStep(40))
    }

    @Test fun holdingStopsAtTheEndsAndLeftGoesBack() {
        playing(20_000)
        for (repeat in 0..9) model.tvKey(TvKey.LEFT, repeat)
        assertEquals(0L, ui.shownMs)
        model.holdEnd()
        assertEquals(listOf("seek:0"), engine.did)
        engine.positionMs = engine.durationMs - 5_000
        model.tvKey(TvKey.RIGHT)
        assertEquals(engine.durationMs, ui.shownMs)
    }

    @Test fun beforeAnythingCanBeSoughtLeftAndRightOnlyShowTheControls() {
        model.tvKey(TvKey.RIGHT)                                         // still loading
        assertNull(ui.scrubMs)
        model.holdEnd()
        assertTrue(engine.did.isEmpty())
    }

    @Test fun theControlsStayWhileAKeyIsHeldAndLeaveAfterwards() {
        playing(0)
        model.tvKey(TvKey.RIGHT)
        now += PlayerModel.HIDE_MS * 2; model.tick()
        assertTrue(ui.controls)
        model.holdEnd()
        now += PlayerModel.HIDE_MS; model.tick()
        assertFalse(ui.controls)
        model.tvKey(TvKey.OTHER)                                         // any other key brings them back
        assertTrue(ui.controls)
    }

    @Test fun backIsTheScreensToAnswer() {
        playing()
        assertFalse(model.tvKey(TvKey.BACK))
        assertTrue(engine.did.isEmpty())
    }
}
