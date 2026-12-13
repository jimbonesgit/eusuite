package com.eumeter.ui.model

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The later parts of the tile channels (docs/TILE_COLOUR_CHANNELS.md): a
 * compound tile's own look, a look that follows a metric sitting on no tile,
 * and the fill as the home-screen widget paints it.
 */
class TileCompoundAndOffTileTest {
    private val now = 1_800_000_000_000L
    private val hour = 3_600_000L

    private fun metric(id: Long, name: String = "m$id", goalCount: Int = 4, config: String? = null) = PanelMetric(
        id = id, uid = "u$id", name = name, inputType = PanelInputType.NUMERIC,
        config = config ?: "{\"resetMode\":\"none\",\"goalCount\":$goalCount}",
    )

    private fun entry(id: Long, metricId: Long, v: Double = 1.0, agoHours: Double = 1.0) =
        PanelEntry(id = id, metricId = metricId, timestamp = now - (agoHours * hour).toLong(), valueNumeric = v)

    private fun compound(channels: TileChannels?, vararg metrics: PanelMetric, extra: String = "{\"panelName\":\"Morning\",\"resetMode\":\"none\"}") =
        PanelWithContent(
            PanelBox(id = 7, gridCol = 0, gridRow = 0, displayConfig = if (channels == null) extra else TileChannels.write(extra, channels)),
            metrics.toList(),
        )

    // Metric 1: two of four (0.5). Metric 2: one of four (0.25).
    private val entries = listOf(entry(1, 1), entry(2, 1, agoHours = 2.0), entry(3, 2, v = 6.0, agoHours = 3.0))

    // ── A compound tile's own look ───────────────────────────────────────────

    @Test fun `an untouched compound tile has no look and comes back as the engine made it`() {
        val out = enrichPanels(listOf(compound(null, metric(1), metric(2))), entries, now).single()
        assertNull(out.tileLook)
        assertEquals(0.25f, out.compoundSaturation, 1e-6f)
        // put back to plain, the key is gone from the displayConfig: byte for byte a tile never touched
        val set = TileChannels.write("{\"panelName\":\"Morning\"}", TileChannels(fill = TileChannel(on = true)))
        assertEquals("{\"panelName\":\"Morning\"}", TileChannels.write(set, TileChannels.DEFAULT))
    }

    @Test fun `a compound tile's bar follows its own goal and its colour is left as it was`() {
        val out = enrichPanels(listOf(compound(TileChannels(fill = TileChannel(on = true, from = FillFrom.BOTTOM)), metric(1), metric(2))), entries, now).single()
        val look = out.tileLook!!
        assertNull(look.saturation)                       // the face keeps its own colour rule
        assertEquals(0.25f, look.fill!!.fraction, 1e-6f)  // the tile's goal: the weaker of 0.5 and 0.25
        assertEquals(FillFrom.BOTTOM, look.fill!!.from)
        // its members are not touched by it, nor is whether it counts as done
        assertTrue(out.metricFill.isEmpty())
        assertEquals(0.5f, out.metricSaturation[1L]!!, 1e-6f)
        assertEquals(0.25f, out.compoundSaturation, 1e-6f)
        assertFalse(out.compoundSatisfied)
    }

    @Test fun `every ingredient reads on a compound tile over everything it holds`() {
        fun look(follow: TileSource) = enrichPanels(
            listOf(compound(TileChannels(TileChannel(on = true, follow = follow)), metric(1), metric(2))), entries, now,
        ).single().tileLook!!.saturation!!
        assertEquals(0.75f, look(TileSource.Count(4.0)), 1e-6f)                    // three entries between the two
        assertEquals(0.8f, look(TileSource.Total(10.0)), 1e-6f)                    // 1 + 1 + 6
        assertEquals(0.5f, look(TileSource.Fresh(2.0)), 1e-3f)                     // the newest entry of any member, an hour ago
        assertEquals(1f, look(TileSource.Active), 0f)
        assertEquals(0f, look(TileSource.GoalMet), 0f)
        assertEquals(0.5f, look(TileSource.Of("u1", TileSource.Goal)), 1e-6f)      // one member's progress
        assertEquals(0.75f, look(TileSource.Reversed(TileSource.Goal)), 1e-6f)     // turned round
        assertEquals(0.5f, look(TileSource.AnyOf(listOf(TileSource.Goal, TileSource.Of("u1", TileSource.Goal)))), 1e-6f)
    }

    @Test fun `colour switched off is steady and a built goal is what goal progress means`() {
        val steady = enrichPanels(listOf(compound(TileChannels(TileChannel(on = false), TileChannel(on = true)), metric(1), metric(2))), entries, now).single()
        assertEquals(1f, steady.tileLook!!.saturation!!, 0f)
        // a tile inside a tile carries its own look too
        val inner = compound(TileChannels(fill = TileChannel(on = true, follow = TileSource.Count(2.0))), metric(1))
        val outer = PanelWithContent(PanelBox(id = 8, gridCol = 0, gridRow = 0), listOf(metric(2), metric(3)), childPanels = listOf(inner))
        val out = enrichPanels(listOf(outer), entries, now).single()
        assertNull(out.tileLook)
        assertEquals(1f, out.childPanels.single().tileLook!!.fill!!.fraction, 0f)
    }

    @Test fun `a compound tile's look that follows the clock asks for the slow redraw`() {
        assertTrue(tilesMoveWithTime(listOf(compound(TileChannels(fill = TileChannel(on = true, follow = TileSource.Fresh(6.0))), metric(1), metric(2)))))
        assertFalse(tilesMoveWithTime(listOf(compound(TileChannels(fill = TileChannel(on = true)), metric(1), metric(2)))))
    }

    @Test fun `the composer's live tile for a compound reads the same numbers`() {
        val plain = compound(null, metric(1), metric(2))
        val enriched = listOf(plain).map { it.copy() }.let { enrichPanels(it, entries, now, publishChoices = false) }
        val live = tilePanelLiveOf(enriched, { id -> entries.filter { it.metricId == id } })(7L)!!
        val read = live.reader(now)
        assertEquals(0.25f, read(TileSource.Goal), 1e-6f)
        assertEquals(0.75f, read(TileSource.Count(4.0)), 1e-6f)
        assertEquals(0.75f, live.look(TileChannels(fill = TileChannel(on = true, follow = TileSource.Count(4.0))), now).fill!!.fraction, 1e-6f)
        assertNull(tilePanelLiveOf(enriched, { emptyList() })(99L))
    }

    // ── A metric that is on no tile ──────────────────────────────────────────

    private fun follower(of: String, what: TileSource = TileSource.Goal) = PanelMetric(
        id = 9, uid = "u9", name = "today", inputType = PanelInputType.NUMERIC,
        config = TileChannels.write("{\"resetMode\":\"none\"}", TileChannels(fill = TileChannel(on = true, follow = TileSource.Of(of, what)))),
    )

    @Test fun `a look follows a metric of the record that sits on no tile`() {
        val panels = listOf(PanelWithContent(PanelBox(gridCol = 0, gridRow = 0), listOf(follower("u1"))))
        assertTrue(tilesFollowOffTile(panels))
        // Without the record's other metrics the device cannot see it: empty, as before.
        assertEquals(0f, enrichPanels(panels, entries, now, publishChoices = false).single().metricFill[9L]!!.fraction, 0f)
        // With them, it is judged as a tile of its own would be.
        val out = enrichPanels(panels, entries, now, others = listOf(metric(1), metric(2)), publishChoices = false).single()
        assertEquals(0.5f, out.metricFill[9L]!!.fraction, 1e-6f)
        // any ingredient of it, not only its goal
        val count = listOf(PanelWithContent(PanelBox(gridCol = 0, gridRow = 0), listOf(follower("u2", TileSource.Value(0.0, 12.0)))))
        assertEquals(0.5f, enrichPanels(count, entries, now, others = listOf(metric(1), metric(2)), publishChoices = false).single().metricFill[9L]!!.fraction, 1e-6f)
    }

    @Test fun `a metric on a tile is read as its tile shows it and the others are only judged when read`() {
        var asked = 0
        val on = PanelWithContent(PanelBox(gridCol = 1, gridRow = 0), listOf(metric(1)))
        val panels = enrichPanels(listOf(PanelWithContent(PanelBox(gridCol = 0, gridRow = 0), listOf(follower("u1"))), on), entries, now, publishChoices = false)
        assertFalse(tilesFollowOffTile(panels))
        val others = TileOthers(listOf(metric(1), metric(2))) { asked++; null }
        val out = applyTileLooks(panels, { id -> entries.filter { it.metricId == id } }, now, others = others)
        assertEquals(0.5f, out[0].metricFill[9L]!!.fraction, 1e-6f)
        assertEquals(0, asked)
        // nothing with a look: the list comes back as it went in, and nobody is asked
        val plain = listOf(on)
        assertSame(plain, applyTileLooks(plain, { emptyList() }, now, others = others))
        assertEquals(0, asked)
    }

    @Test fun `a look follows how lately a standing note on no tile was edited`() {
        val at = 1_800_000_000_000L
        val note = PanelMetric(id = 7, uid = "u7", name = "a note", inputType = PanelInputType.NOTE, config = "{\"resetMode\":\"none\"}")
        val panels = listOf(PanelWithContent(PanelBox(gridCol = 0, gridRow = 0), listOf(follower("u7", tileChoiceFirst(note)))))
        // two saved versions, the newer 6 hours ago: a quarter of the day gone
        val versions = listOf(
            PanelEntry(id = 1, metricId = 7, timestamp = at - 30 * 3_600_000L, valueText = "first"),
            PanelEntry(id = 2, metricId = 7, timestamp = at - 6 * 3_600_000L, valueText = "second"),
        )
        val out = enrichPanels(panels, versions, at, others = listOf(note), publishChoices = false).single()
        assertEquals(0.75f, out.metricFill[9L]!!.fraction, 1e-6f)
        // never edited: empty
        assertEquals(0f, enrichPanels(panels, emptyList(), at, others = listOf(note), publishChoices = false).single().metricFill[9L]!!.fraction, 0f)
    }

    @Test fun `the chooser lists tiles in place order and then the metrics on no tile, never by name`() {
        fun m(id: Long, n: String, t: PanelInputType = PanelInputType.NUMERIC, archived: Boolean = false) =
            PanelMetric(id = id, uid = "u$id", name = n, inputType = t, isArchived = archived)
        val panels = listOf(
            PanelWithContent(PanelBox(gridCol = 1, gridRow = 0, gridPage = 1), listOf(m(3, "beta"))),
            PanelWithContent(PanelBox(gridCol = 0, gridRow = 0), listOf(m(1, "yak"))),
        )
        val record = listOf(
            m(8, "zulu"), m(1, "yak"), m(5, "apple"), m(6, "old", archived = true),
            m(7, "a note", PanelInputType.NOTE), m(4, "door", PanelInputType.ROOM), m(3, "beta"),
        )
        val choices = tileChoicesOf(panels, record)
        // a standing note on no tile is offered too, after the metrics; archived ones and doors still are not
        assertEquals(listOf("yak", "beta", "zulu", "apple", "a note"), choices.map { it.name })
        assertEquals(listOf(true, true, false, false, false), choices.map { it.onTile })
        assertEquals(TILE_PLACE_NONE, choices[4].place)
        assertEquals("Note", choices[4].what)
        // a note starts on how lately it was edited; a metric on its goal, as before
        assertEquals(TileSource.Fresh(NOTE_FRESH_HOURS), choices[4].first)
        assertEquals(TileSource.Goal, choices[2].first)
        assertEquals("", choices[2].what)
        assertEquals(TILE_PLACE_NONE, choices[2].place)
        assertEquals("Page 2", choices[1].place)
        // with no record handed over, only the tiles (as before)
        assertEquals(listOf("yak", "beta"), tileChoicesOf(panels).map { it.name })
    }

    @Test fun `the uids a look follows are found however deep`() {
        val deep = TileSource.AllOf(listOf(
            TileSource.Reversed(TileSource.Of("a", TileSource.Of("b", TileSource.Goal))),
            TileSource.Mean(listOf(TileSource.Times(listOf(TileSource.Of("c", TileSource.Active))), TileSource.Full)),
        ))
        val into = HashSet<String>()
        TileChannels.followed(TileChannels(TileChannel(follow = deep), TileChannel(on = false, follow = TileSource.Of("off", TileSource.Goal))), into)
        assertEquals(setOf("a", "b", "c"), into)   // a channel that is off follows nothing
    }

    @Test fun `the home's pass says what the editor offers and another pass leaves it alone`() {
        val home = listOf(PanelWithContent(PanelBox(gridCol = 0, gridRow = 0), listOf(metric(1, "steps"))))
        enrichPanels(home, entries, now, others = listOf(metric(1, "steps"), metric(2, "water")))
        val mine = TileChoices.source
        assertNotNull(mine)
        enrichPanels(listOf(PanelWithContent(PanelBox(gridCol = 0, gridRow = 0), listOf(metric(5, "other")))), entries, now, publishChoices = false)
        assertSame(mine, TileChoices.source)
        val offered = kotlinx.coroutines.runBlocking { mine!!.invoke() }
        assertEquals(listOf("steps", "water"), offered.map { it.name })
    }

    // ── The fill as the home-screen widget paints it ─────────────────────────

    @Test fun `a fill as a strip of cells starts at the edge it grows from`() {
        fun strip(f: Float, from: FillFrom) = tileFillStrip(TileFill(f, from), 10).joinToString("") { if (it) "#" else "." }
        assertEquals("###.......", strip(0.3f, FillFrom.LEFT))
        assertEquals(".......###", strip(0.3f, FillFrom.RIGHT))
        assertEquals("###.......", strip(0.3f, FillFrom.TOP))      // cell 0 is the top
        assertEquals(".......###", strip(0.3f, FillFrom.BOTTOM))
        assertEquals("..........", strip(0f, FillFrom.LEFT))
        assertEquals("##########", strip(1f, FillFrom.RIGHT))
        assertEquals("##########", strip(7f, FillFrom.LEFT))       // out of range is held to the body
        assertEquals("..........", strip(Float.NaN, FillFrom.BOTTOM))
        assertTrue(FillFrom.LEFT.isHorizontal && FillFrom.RIGHT.isHorizontal)
        assertFalse(FillFrom.TOP.isHorizontal || FillFrom.BOTTOM.isHorizontal)
        assertEquals(400, tileFillStrip(TileFill(0.5f)).count { it } * 2)
    }

    @Test fun `a carried ingredient still to be built is carried like any other`() {
        // What is still to be built stands in as an ordinary ingredient until it lands (TileCarried.New.toBuild).
        val carried = TileCarried.New(TileSource.Goal, "A goal of its own", toBuild = true)
        val board = TileChannels(fill = TileChannel(on = true, follow = TileSource.Active))
        assertEquals(TileSource.Goal, TileTree.root(TileTree.drop(board, carried, TileDrop.Wire(TileTree.BAR)), TileTree.BAR))
        assertFalse(TileCarried.New(TileSource.Goal, "Goal progress").toBuild)
    }
}
