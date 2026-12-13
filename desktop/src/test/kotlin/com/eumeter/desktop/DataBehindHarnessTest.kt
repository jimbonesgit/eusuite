package com.eumeter.desktop

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerButton
import androidx.compose.ui.input.pointer.PointerButtons
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.eumeter.desktop.ui.EumeterTheme
import com.eumeter.ui.data.DataAgg
import com.eumeter.ui.data.DataBehindInput
import com.eumeter.ui.data.DataBehindPage
import com.eumeter.ui.data.DataFigure
import com.eumeter.ui.data.DataGrouping
import com.eumeter.ui.data.DataView
import com.eumeter.ui.data.FigureKind
import com.eumeter.ui.data.GoalInfo
import com.eumeter.ui.data.MetricDataView
import com.eumeter.ui.data.buildBuckets
import com.eumeter.ui.data.dataBehind
import com.eumeter.ui.data.numberOf
import com.eumeter.ui.model.PanelEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/**
 * A metric's data view and the entries behind its figures, drawn off screen
 * and driven with real pointer events: a stat, a bar and a week square are
 * clicked, and what opens is checked against the entries that should be
 * there, down to the list's first row opening the host's entry editor for the
 * right entry. Pictures under build/icon-preview/data-behind-*.png. Invented
 * entries only: nothing here reads a record.
 */
class DataBehindHarnessTest {
    private val hour = 3_600_000L
    private val day = 24 * hour
    /** Noon, local, on a Monday. */
    private val t0 = Calendar.getInstance().apply { clear(); set(2026, Calendar.NOVEMBER, 2, 12, 0) }.timeInMillis
    /** Fourteen amounts, three a day from noon, Monday to Friday; handed over newest first as the hosts do. */
    private val amounts = (0 until 14).map { i ->
        PanelEntry(id = 100L + i, metricId = 1, timestamp = t0 + (i / 3) * day + (i % 3) * hour, valueNumeric = (i % 5 + 1).toDouble(),
            note = if (i == 11) "after the long walk" else null, tags = if (i == 10) "outdoors" else null)
    }
    private val W = 520
    private val H = 900
    private val gutter = 16f

    private inner class Stage(val input: DataBehindInput) {
        var figure by mutableStateOf<DataFigure?>(null)
        var opened: PanelEntry? = null
        private val fmt = SimpleDateFormat("MMM d, HH:mm", Locale.US)
        private val buckets = buildBuckets(input.entries, input.grouping, now = input.now)
        val scene = ImageComposeScene(width = W, height = H, density = Density(1f)) {
            EumeterTheme {
                Surface(Modifier.fillMaxSize()) {
                    val f = figure
                    if (f != null) DataBehindPage(
                        behind = dataBehind(f, input), duration = false, alarm = false, onBack = { figure = null },
                        whenText = { fmt.format(Date(it.timestamp)) }, modifier = Modifier.padding(horizontal = 16.dp),
                        onOpenEntry = { opened = it },
                    ) else Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
                        MetricDataView(input.view, input.entries, buckets, input.agg, input.goal, "ml", false, onFigure = { figure = it })
                    }
                }
            }
        }
        private var ms = 0L
        fun frames(n: Int = 4) = repeat(n) { ms += 16; scene.render(ms * 1_000_000L).close() }

        fun click(x: Float, y: Float) {
            val at = Offset(x, y)
            scene.sendPointerEvent(PointerEventType.Move, at, timeMillis = ms, type = PointerType.Mouse); frames(1)
            scene.sendPointerEvent(PointerEventType.Press, at, timeMillis = ms, type = PointerType.Mouse,
                buttons = PointerButtons(isPrimaryPressed = true), button = PointerButton.Primary); frames(2)
            scene.sendPointerEvent(PointerEventType.Release, at, timeMillis = ms, type = PointerType.Mouse,
                buttons = PointerButtons(), button = PointerButton.Primary); frames(4)
        }

        /** Clicks down the column at [x] until something of [kind] opens; anything else that opens is closed again. */
        fun clickDown(x: Float, kind: FigureKind, from: Int = 4): Pair<DataFigure, Float> {
            var y = from
            while (y < H) {
                click(x, y.toFloat())
                figure?.let { f -> if (f.kind == kind) return f to y.toFloat(); figure = null; frames() }
                y += 5
            }
            throw AssertionError("nothing of $kind under x=$x")
        }

        /** On the entries page: the first row's edit button, found from the top. */
        fun openFirstRow(): PanelEntry {
            opened = null
            var y = 60
            while (y < H && opened == null) { click(W - gutter - 17f, y.toFloat()); y += 5 }
            return assertNotNull("a row that opens its entry", opened).let { opened!! }
        }

        fun back() { click(gutter + 24f, 24f); assertNull("back closes the entries", figure) }

        fun save(name: String) {
            frames(6)
            val dir = File("build/icon-preview").apply { mkdirs() }
            File(dir, name).writeBytes(scene.render((ms + 16) * 1_000_000L).encodeToData(org.jetbrains.skia.EncodedImageFormat.PNG)!!.bytes)
        }
    }

    private fun stage(input: DataBehindInput, act: Stage.() -> Unit) {
        val s = Stage(input)
        try { s.frames(12); s.act() } finally { s.scene.close() }
    }

    @Test fun `a stat and a week square open the entries behind them`() {
        stage(DataBehindInput(DataView.EVENT_RAW, amounts.reversed())) {
            save("data-behind-view.png")
            // The first stat, at the row's start: every numbered entry, newest first.
            val (entries, statY) = clickDown(gutter + 6f, FigureKind.EVENT_ENTRIES)
            assertEquals(DataFigure(FigureKind.EVENT_ENTRIES), entries)
            assertEquals(14, dataBehind(entries, input).rows.size)
            save("data-behind-stat.png")
            assertEquals(amounts.last(), openFirstRow())
            back()
            // Along the row of stats, each opens its own figure, in the order they stand.
            val seen = mutableListOf<FigureKind>()
            var x = gutter + 6f
            while (x < W - gutter) {
                click(x, statY)
                figure?.let { if (seen.lastOrNull() != it.kind) seen += it.kind; figure = null; frames() }
                x += 8f
            }
            assertEquals(listOf(FigureKind.EVENT_ENTRIES, FigureKind.EVENT_TOTAL, FigureKind.EVENT_LARGEST, FigureKind.EVENT_AVG), seen)
            // The week drawing: the hour from noon, first on Monday's row. One entry fell there, of 1.
            val hourWidth = (W - 2 * gutter - 38f) / 24f
            val (square, _) = clickDown(gutter + 38f + 12.5f * hourWidth, FigureKind.EVENT_WEEK_HOUR, from = statY.toInt())
            assertEquals(DataFigure(FigureKind.EVENT_WEEK_HOUR, day = 0, hour = 12), square)
            val behind = dataBehind(square, input)
            assertEquals("Mondays, 12:00 to 13:00", behind.title)
            assertEquals(listOf(amounts[0]), behind.rows.map { it.entry })
            save("data-behind-square.png")
            assertEquals(amounts[0], openFirstRow())
            back()
            // The line: the entries it draws.
            click(W / 2f, statY + 80f)
            assertEquals(DataFigure(FigureKind.EVENT_RUNNING), figure)
        }
    }

    @Test fun `a bar opens its own period's entries`() {
        val input = DataBehindInput(DataView.NUMERIC_BUCKETS, amounts.reversed(), grouping = DataGrouping.DAY, agg = DataAgg.SUM,
            goal = GoalInfo("≥ 6", threshold = 6.0, over = true), now = amounts.maxOf { it.timestamp })
        // the periods run to "now": cut at the newest entry, so the five days logged are the five bars
        val buckets = buildBuckets(input.entries, DataGrouping.DAY, now = input.now)
        assertEquals(5, buckets.size)
        stage(input) {
            save("data-behind-bars.png")
            // Five bars across the chart; the fourth is Thursday's: entries 9, 10 and 11.
            val barWidth = (W - 2 * gutter) / 5f
            val (bar, _) = clickDown(gutter + 3.5f * barWidth, FigureKind.BUCKET_BAR)
            assertEquals(buckets[3].startMs, bar.bucketStart)
            val behind = dataBehind(bar, input)
            assertEquals(listOf(amounts[11], amounts[10], amounts[9]), behind.rows.map { it.entry })
            assertEquals(buckets[3].values.sum(), behind.rows.sumOf { numberOf(it.entry)!! }, 1e-9)
            save("data-behind-bar.png")
            assertEquals(amounts[11], openFirstRow())
            back()
            // "met goal": every period, each marked.
            val (met, _) = clickDown(W - gutter - 6f, FigureKind.BUCKET_MET)
            assertEquals(5, dataBehind(met, input).groups.size)
            save("data-behind-met-goal.png")
        }
    }
}
