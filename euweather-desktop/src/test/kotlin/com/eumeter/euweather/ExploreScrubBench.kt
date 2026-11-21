package com.eumeter.euweather

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Density
import com.eumeter.euweather.core.Across
import com.eumeter.euweather.core.DayTable
import com.eumeter.euweather.core.GraphColors
import com.eumeter.euweather.core.Grain
import com.eumeter.euweather.core.Measure
import com.eumeter.euweather.core.Period
import com.eumeter.euweather.core.PlaceDays
import com.eumeter.euweather.core.PlotCanvas
import com.eumeter.euweather.core.Query
import com.eumeter.euweather.core.Step
import com.eumeter.euweather.core.Units
import com.eumeter.euweather.core.runQuery
import com.eumeter.euweather.core.xRange
import org.junit.Test
import java.time.LocalDate
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * A FINGER DRAGGED ACROSS A PLOT, timed: 60 cursor moves over the line of
 * every day of 1940–2025 (31,412 points), rendered by the desktop's Compose
 * at a 360 dp phone's size — the old plot (frozen in `old/`) against the
 * new. Printed as `BENCH …` lines.
 */
class ExploreScrubBench {
    private val dates = generateSequence(LocalDate.of(1940, 1, 1)) { it.plusDays(1) }.takeWhile { it.year <= 2025 }.toList()
    private val table = run {
        val n = dates.size
        val hi = FloatArray(n) { (14 - 10 * cos((dates[it].dayOfYear - 15) / 365.0 * 2 * PI) + 4 * sin(it / 5.3)).toFloat() }
        DayTable(dates, linkedMapOf(Measure.HIGH to hi, Measure.LOW to FloatArray(n) { hi[it] - 8f }))
    }
    private val colors = GraphColors(Color.White, Color.Gray, Color.Red, Color.Yellow, Color.Blue, Color.Black, Color.Gray, Color.Green)

    private fun scrub(label: String, cursor: androidx.compose.runtime.MutableState<Float?>, lo: Float, hi: Float, content: @androidx.compose.runtime.Composable () -> Unit) {
        val scene = ImageComposeScene(width = 720, height = 480, density = Density(2f)) { content() }
        scene.render(0)
        // Warm up, then time.
        for (i in 0 until 20) { cursor.value = lo + (hi - lo) * i / 20f; scene.render((i + 1) * 16_000_000L) }
        var ns = 0L
        for (i in 0 until 60) {
            cursor.value = lo + (hi - lo) * i / 60f
            val t0 = System.nanoTime(); scene.render((i + 40) * 16_000_000L); ns += System.nanoTime() - t0
        }
        val first = run { val s = ImageComposeScene(width = 720, height = 480, density = Density(2f)) { content() }; val t0 = System.nanoTime(); s.render(0); val t = System.nanoTime() - t0; s.close(); t }
        println("BENCH scrub · $label: ${"%.1f".format(ns / 1e6 / 60)} ms a frame while dragging; first frame ${"%.1f".format(first / 1e6)} ms")
        scene.close()
    }

    @Test fun oldAgainstNew() {
        val all = Period(1940, 2025)
        val oldPanel = com.eumeter.euweather.old.shapePlot(
            com.eumeter.euweather.old.PlotSpec(com.eumeter.euweather.old.Chart.TIME, listOf(Measure.HIGH, Measure.LOW), step = Step.DAY),
            listOf(com.eumeter.euweather.old.PlaceDays("A", table)), all,
        ).panels.first()
        val oldCursor = mutableStateOf<Float?>(null)
        val (a, b) = com.eumeter.euweather.old.xRange(oldPanel)!!
        scrub("old plot, two lines of every day 1940–2025", oldCursor, a, b) {
            com.eumeter.euweather.old.PlotCanvas(oldPanel, { Color.Red }, { Color.Red }, Units(), colors, { "JFMAMJJASOND"[it - 1].toString() }, Modifier.fillMaxSize(), cursor = oldCursor.value)
        }
        val places = listOf(PlaceDays("A", table, lat = 52.0), PlaceDays("B", DayTable(dates, linkedMapOf(Measure.HIGH to table.col(Measure.LOW)))))
        val panel = runQuery(Query(Measure.HIGH, across = Across.TIME, grain = Grain.DAY), places, all).panel!!
        val cursor = mutableStateOf<Float?>(null)
        val (c, d) = xRange(panel)!!
        val seriesColors = listOf(Color.Red, Color.Blue)
        scrub("new plot, two lines of every day 1940–2025", cursor, c, d) {
            PlotCanvas(panel, seriesColors, emptyList(), Units(), colors, { "JFMAMJJASOND"[it - 1].toString() }, Modifier.fillMaxSize(), cursor = cursor.value)
        }
    }
}
