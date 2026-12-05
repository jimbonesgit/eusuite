package com.eumeter.ui.model

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Tile channels (TileChannels.kt): the untouched tile is untouched, every
 * ingredient drives either channel of any kind of metric, and what the
 * person set survives the editor.
 */
class TileChannelsTest {
    private val now = 1_800_000_000_000L
    private val hour = 3_600_000L

    private fun metric(type: PanelInputType, channels: TileChannels? = null, extra: String = "") = PanelMetric(
        id = 1, name = "m", inputType = type,
        config = JSONObject("{\"resetMode\":\"none\"$extra}").also { j -> channels?.let { j.put(TileChannels.KEY, it.toJson()) } }.toString(),
    )

    private fun look(m: PanelMetric, entries: List<PanelEntry>, base: TileGoalBase = TileGoalBase(0.4f, false, true)) =
        tileLook(m, entries, base, now)

    private fun num(v: Double, agoHours: Double = 1.0) =
        PanelEntry(id = (v * 10).toLong(), metricId = 1, timestamp = now - (agoHours * hour).toLong(), valueNumeric = v)

    @Test fun `a metric with no setting takes no path at all`() {
        assertNull(look(metric(PanelInputType.NUMERIC), listOf(num(3.0))))
        assertTrue(TileChannels.of(metric(PanelInputType.NUMERIC).config).isDefault)
    }

    @Test fun `default channels write nothing and remove what was there`() {
        val set = TileChannels.write("{\"a\":1}", TileChannels(fill = TileChannel(on = true)))
        assertTrue(JSONObject(set).has(TileChannels.KEY))
        val back = TileChannels.write(set, TileChannels.DEFAULT)
        assertEquals("{\"a\":1}", back)
        // a fill switched off again is the default too
        assertEquals("{\"a\":1}", TileChannels.write(set, TileChannels(fill = TileChannel(on = false))))
    }

    @Test fun `fill following the goal is the goal's own number and saturation is left alone`() {
        val l = look(metric(PanelInputType.NUMERIC, TileChannels(fill = TileChannel(on = true, from = FillFrom.BOTTOM))), listOf(num(3.0)))!!
        assertNull(l.saturation)
        assertEquals(0.4f, l.fill!!.fraction, 1e-6f)
        assertEquals(FillFrom.BOTTOM, l.fill!!.from)
    }

    @Test fun `saturation off is steady and fill carries the progress`() {
        val l = look(metric(PanelInputType.BOOLEAN, TileChannels(TileChannel(on = false), TileChannel(on = true))), emptyList())!!
        assertEquals(1f, l.saturation!!, 0f)
        assertEquals(0.4f, l.fill!!.fraction, 1e-6f)
    }

    @Test fun `a fill works on every kind of metric the same way`() {
        val ch = TileChannels(fill = TileChannel(on = true, follow = TileSource.Count(4.0)))
        val two = listOf(
            PanelEntry(id = 1, metricId = 1, timestamp = now - hour, valueBool = true),
            PanelEntry(id = 2, metricId = 1, timestamp = now - 2 * hour, valueText = "x"),
        )
        for (t in listOf(PanelInputType.BOOLEAN, PanelInputType.NUMERIC, PanelInputType.INTEGER, PanelInputType.STRING,
            PanelInputType.MULTIPLE_CHOICE, PanelInputType.SURVEY, PanelInputType.DURATION, PanelInputType.TODO)) {
            assertEquals(t.name, 0.5f, look(metric(t, ch), two)!!.fill!!.fraction, 1e-6f)
        }
    }

    @Test fun `freshness fades with the hours since the last entry and can be turned round`() {
        val fresh = TileChannels(saturation = TileChannel(follow = TileSource.Fresh(4.0)),
            fill = TileChannel(on = true, follow = TileSource.Reversed(TileSource.Fresh(4.0))))
        val l = look(metric(PanelInputType.NUMERIC, fresh), listOf(num(3.0, agoHours = 1.0)))!!
        assertEquals(0.75f, l.saturation!!, 1e-4f)
        assertEquals(0.25f, l.fill!!.fraction, 1e-4f)
        // nothing ever logged: not fresh at all
        assertEquals(0f, look(metric(PanelInputType.NUMERIC, fresh), emptyList())!!.saturation!!, 0f)
    }

    @Test fun `value on a scale, total and count`() {
        val entries = listOf(num(2.0, 3.0), num(6.0, 1.0))
        fun fill(s: TileSource) = look(metric(PanelInputType.NUMERIC, TileChannels(fill = TileChannel(on = true, follow = s))), entries)!!.fill!!.fraction
        assertEquals(0.6f, fill(TileSource.Value(0.0, 10.0)), 1e-6f)
        assertEquals(0.5f, fill(TileSource.Value(4.0, 8.0)), 1e-6f)
        assertEquals(0.8f, fill(TileSource.Total(10.0)), 1e-6f)
        assertEquals(1f, fill(TileSource.Total(4.0)), 0f)   // never past full
        assertEquals(0.5f, fill(TileSource.Count(4.0)), 1e-6f)
        assertEquals(1f, fill(TileSource.Active), 0f)
    }

    @Test fun `ingredients put together`() {
        val entries = listOf(num(6.0, 1.0))
        val a = TileSource.Value(0.0, 10.0)   // 0.6
        val b = TileSource.Goal               // 0.4
        fun fill(s: TileSource) = look(metric(PanelInputType.NUMERIC, TileChannels(fill = TileChannel(on = true, follow = s))), entries)!!.fill!!.fraction
        assertEquals(0.4f, fill(TileSource.AllOf(listOf(a, b))), 1e-6f)
        assertEquals(0.6f, fill(TileSource.AnyOf(listOf(a, b))), 1e-6f)
        assertEquals(0.5f, fill(TileSource.Mean(listOf(a, b))), 1e-6f)
        assertEquals(0.24f, fill(TileSource.Times(listOf(a, b))), 1e-6f)
        assertEquals(0.6f, fill(TileSource.Reversed(b)), 1e-6f)
        assertEquals(1f, fill(TileSource.AnyOf(listOf(a, TileSource.Reversed(TileSource.AllOf(listOf(a, b))), TileSource.Full))), 0f)
    }

    @Test fun `time passed runs from the last reset to the next`() {
        val m = metric(PanelInputType.NUMERIC, TileChannels(fill = TileChannel(on = true, follow = TileSource.PeriodPassed)))
        val f = look(m, emptyList())!!.fill!!.fraction
        assertTrue("$f", f in 0f..1f)
        val left = look(metric(PanelInputType.NUMERIC, TileChannels(fill = TileChannel(on = true, follow = TileSource.Reversed(TileSource.PeriodPassed)))), emptyList())!!.fill!!.fraction
        assertEquals(1f, f + left, 1e-4f)
    }

    @Test fun `a goal expression of its own is an ingredient`() {
        val expr = GoalExpr.fromJson(GoalExpr.NumCount(count = 4, period = GoalPeriod.Rolling(24.0)).toJson())!!
        val m = metric(PanelInputType.NUMERIC, TileChannels(fill = TileChannel(on = true, follow = TileSource.Expr(expr))))
        assertEquals(0.5f, look(m, listOf(num(1.0, 1.0), num(2.0, 2.0)))!!.fill!!.fraction, 1e-6f)
    }

    @Test fun `every ingredient survives json and the metric editor`() {
        val all = TileSource.AllOf(listOf(
            TileSource.Goal, TileSource.GoalMet, TileSource.PeriodPassed, TileSource.Fresh(6.0), TileSource.Value(1.0, 9.0),
            TileSource.Total(30.0), TileSource.Count(3.0), TileSource.Active, TileSource.Full,
            TileSource.AnyOf(listOf(TileSource.Mean(listOf(TileSource.Goal, TileSource.Active)), TileSource.Times(listOf(TileSource.Full)))),
            TileSource.Reversed(TileSource.Fresh(2.0)),
        ))
        val ch = TileChannels(TileChannel(on = true, follow = all), TileChannel(on = true, follow = TileSource.Reversed(all), from = FillFrom.TOP))
        assertEquals(ch, TileChannels.fromJson(JSONObject(ch.toJson().toString())))

        val cfg = TileChannels.write("{\"goalValue\":10}", ch)
        val form = metricFormOf("m", PanelInputType.NUMERIC, cfg)
        assertEquals(ch, form.tileChannels)
        assertEquals(ch, TileChannels.of(form.toConfigJson()))
        // put back to plain in the editor: the key is gone, not carried as an unknown one
        assertTrue(!JSONObject(form.copy(tileChannels = TileChannels.DEFAULT).toConfigJson()).has(TileChannels.KEY))
    }

    @Test fun `the engine applies a look to the tile and leaves the goal's own numbers to the compound`() {
        val ch = TileChannels(TileChannel(on = false), TileChannel(on = true, follow = TileSource.Count(2.0)))
        val m = PanelMetric(id = 1, name = "m", inputType = PanelInputType.NUMERIC,
            config = TileChannels.write("{\"resetMode\":\"none\",\"goalCount\":4}", ch))
        val plain = m.copy(id = 2, config = "{\"resetMode\":\"none\",\"goalCount\":4}")
        val entries = listOf(num(1.0), num(2.0).copy(id = 99), num(1.0).copy(id = 5, metricId = 2))
        val out = enrichPanels(listOf(PanelWithContent(PanelBox(gridCol = 0, gridRow = 0), listOf(m, plain))), entries, now).single()
        assertEquals(1f, out.metricSaturation[1L]!!, 0f)          // steady
        assertEquals(1f, out.metricFill[1L]!!.fraction, 0f)       // 2 of 2
        assertEquals(0.25f, out.metricSaturation[2L]!!, 1e-6f)    // the untouched one: goal progress as ever
        assertNull(out.metricFill[2L])
        assertEquals(0.25f, out.compoundSaturation, 1e-6f)        // min of the GOAL saturations (0.5, 0.25), not of the looks
    }

    @Test fun `an information tile follows other tiles named by uid, wherever they sit`() {
        // Two ordinary metrics with goals on their own tiles, and a tile that only shows.
        val a = PanelMetric(id = 1, uid = "ua", name = "steps", inputType = PanelInputType.NUMERIC, config = "{\"resetMode\":\"none\",\"goalCount\":4}")
        val b = PanelMetric(id = 2, uid = "ub", name = "water", inputType = PanelInputType.NUMERIC, config = "{\"resetMode\":\"none\",\"goalCount\":4}")
        val follow = TileSource.AllOf(listOf(TileSource.Of("ua", TileSource.Goal), TileSource.Of("ub", TileSource.Goal)))
        val ch = TileChannels(TileChannel(on = true, follow = TileSource.Of("ua", TileSource.Count(1.0))), TileChannel(on = true, follow = follow))
        assertEquals(ch, TileChannels.fromJson(JSONObject(ch.toJson().toString())))
        val info = PanelMetric(id = 3, uid = "ui", name = "today", inputType = PanelInputType.WIDGET,
            config = TileChannels.write(com.eumeter.ui.widget.WidgetSpec(com.eumeter.ui.widget.WidgetKind.INFO).toConfig(), ch))
        assertEquals(com.eumeter.ui.widget.WidgetKind.INFO, com.eumeter.ui.widget.WidgetSpec.parse(info.config)!!.kind)
        // the widget's own settings never drop the look
        assertEquals(ch, TileChannels.of(com.eumeter.ui.widget.WidgetSpec.parse(info.config)!!.toConfig(info.config)))

        val entries = listOf(num(1.0), num(2.0).copy(id = 99), num(1.0).copy(id = 5, metricId = 2))
        val panels = listOf(
            PanelWithContent(PanelBox(gridCol = 0, gridRow = 0), listOf(info)),            // drawn before the tiles it follows
            PanelWithContent(PanelBox(gridCol = 1, gridRow = 0), listOf(a)),
            PanelWithContent(PanelBox(gridCol = 0, gridRow = 1, gridPage = 1), listOf(b)),
        )
        val out = enrichPanels(panels, entries, now)
        assertEquals(0.25f, out[0].metricFill[3L]!!.fraction, 1e-6f)   // the weaker of 0.5 and 0.25
        assertEquals(1f, out[0].metricSaturation[3L]!!, 0f)            // steps has an entry
        assertEquals(0.5f, out[1].metricSaturation[1L]!!, 1e-6f)       // the followed tiles are untouched
        // a tile that is gone reads as empty, never a crash
        val lost = info.copy(config = TileChannels.write(info.config, TileChannels(fill = TileChannel(on = true, follow = TileSource.Of("nope", TileSource.Goal)))))
        assertEquals(0f, enrichPanels(listOf(PanelWithContent(PanelBox(gridCol = 0, gridRow = 0), listOf(lost))), entries, now)[0].metricFill[3L]!!.fraction, 0f)
    }

    @Test fun `other tiles are offered in place order and say their names`() {
        fun m(id: Long, n: String, t: PanelInputType = PanelInputType.NUMERIC) = PanelMetric(id = id, uid = "u$id", name = n, inputType = t)
        val panels = listOf(
            PanelWithContent(PanelBox(gridCol = 0, gridRow = 0, drawerUid = "d"), listOf(m(4, "alpha"))),
            PanelWithContent(PanelBox(gridCol = 1, gridRow = 0, gridPage = 1), listOf(m(3, "beta"))),
            PanelWithContent(PanelBox(gridCol = 1, gridRow = 0), listOf(m(2, "zeta"), m(9, "torch", PanelInputType.WIDGET))),
            PanelWithContent(PanelBox(gridCol = 0, gridRow = 0), listOf(m(1, "yak"))),
        )
        assertEquals(listOf("yak", "zeta", "beta", "alpha"), tileChoicesOf(panels).map { it.name })
        val names = tileChoicesOf(panels).associate { it.uid to it.name }
        assertEquals("zeta: goal progress", TileSource.Of("u2", TileSource.Goal).describe(null) { names[it] })
    }
}
