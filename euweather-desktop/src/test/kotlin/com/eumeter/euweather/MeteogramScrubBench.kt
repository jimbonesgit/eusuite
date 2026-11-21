package com.eumeter.euweather

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Density
import com.eumeter.euweather.core.Line
import com.eumeter.euweather.core.ModelLine
import com.eumeter.euweather.core.Meteogram
import com.eumeter.euweather.core.Units
import com.eumeter.euweather.core.parseForecast
import org.junit.Test
import java.time.LocalDateTime
import kotlin.math.PI
import kotlin.math.sin

/**
 * A FINGER DRAGGED ALONG THE FORECAST GRAPH, timed: 60 hour-to-hour cursor
 * moves over the next 48 hours and over all 8 days, every line and strip on
 * and three other models drawn — the graph before its cursor layer (frozen in
 * `old/OldGraph.kt`) against now, at a 360 dp phone's width. `BENCH …` lines.
 */
class MeteogramScrubBench {
    private fun made(): String {
        val n = 192
        fun arr(v: (Int) -> Any?) = (0 until n).joinToString(",", "[", "]") { v(it)?.toString() ?: "null" }
        fun time(i: Int) = "\"" + LocalDateTime.of(2026, 11, 13, 0, 0).plusHours(i.toLong()) + "\""
        fun temp(i: Int) = 7.0 + 5.0 * sin((i % 24 - 9) / 24.0 * 2 * PI) - i / 40.0
        fun rain(i: Int) = if (i % 11 < 3) 0.4 + i % 5 else 0.0
        return """{"timezone":"Europe/Berlin","hourly":{"time":${arr(::time)},
          "temperature_2m":${arr(::temp)},"apparent_temperature":${arr { temp(it) - 2.5 }},
          "precipitation":${arr(::rain)},"precipitation_probability":${arr { 15 + it % 7 * 5 }},
          "weather_code":${arr { 3 }},"wind_speed_10m":${arr { 12 + 8 * sin(it / 9.0) }},"wind_gusts_10m":${arr { 24 + 14 * sin(it / 9.0) }},
          "wind_direction_10m":${arr { 250 }},"cloud_cover":${arr { 50 + 50 * sin(it / 7.0) }},
          "pressure_msl":${arr { 1012 - it / 6.0 }},"relative_humidity_2m":${arr { 75 - 15 * sin(it / 4.0) }},
          "dew_point_2m":${arr { temp(it) - 4 }},"uv_index":${arr { if (it % 24 in 8..16) 1.5 else 0.0 }},
          "is_day":${arr { if (it % 24 in 8..16) 1 else 0 }}}}"""
    }

    private fun time(label: String, count: Int, content: @androidx.compose.runtime.Composable (Int?) -> Unit) {
        val cursor = mutableStateOf<Int?>(null)
        val scene = ImageComposeScene(width = 720, height = 1500, density = Density(2f)) { content(cursor.value) }
        scene.render(0)
        for (i in 0 until 20) { cursor.value = i % count; scene.render((i + 1) * 16_000_000L) }
        var ns = 0L
        for (i in 0 until 60) {
            cursor.value = (i * 7) % count
            val t0 = System.nanoTime(); scene.render((i + 40) * 16_000_000L); ns += System.nanoTime() - t0
        }
        println("BENCH forecast graph scrub · $label: ${"%.1f".format(ns / 1e6 / 60)} ms a frame")
        scene.close()
    }

    @Test fun oldAgainstNew() {
        val f = parseForecast(made(), 0L)
        val n = f.hourly.size
        fun other(k: Int) = FloatArray(n) { f.hourly.temp[it] + k * 0.7f } to FloatArray(n) { f.hourly.rain[it] * (0.6f + k * 0.2f) }
        val c = com.eumeter.euweather.core.GraphColors(Color.White, Color.Gray, Color.Red, Color.Yellow, Color.Blue, Color.Black.copy(alpha = 0.3f), Color.Gray, Color.Green)
        val oc = com.eumeter.euweather.old.GraphColors(Color.White, Color.Gray, Color.Red, Color.Yellow, Color.Blue, Color.Black.copy(alpha = 0.3f), Color.Gray, Color.Green)
        val models = (1..3).map { k -> other(k).let { (t, r) -> ModelLine("M$k", Color.Cyan, t, r) } }
        val oldModels = (1..3).map { k -> other(k).let { (t, r) -> com.eumeter.euweather.old.ModelLine("M$k", Color.Cyan, t, r) } }
        val clock = { t: LocalDateTime -> String.format("%02d:%02d", t.hour, t.minute) }
        val lines = Line.entries.filter { it != Line.AIR && it != Line.SPREAD }.toSet()
        val oldLines = com.eumeter.euweather.old.Line.entries.filter { it.name in lines.map { l -> l.name } }.toSet()
        for (count in listOf(48, n)) {
            time("old, $count hours, every strip", count) { cur ->
                com.eumeter.euweather.old.Meteogram(f, 0, count, 10.5f, cur, {}, oldLines, Units(), { String.format("%02d", it) }, { it.dayOfWeek.name.take(3) }, oc, models = oldModels, clock = clock)
            }
            time("new, $count hours, every strip", count) { cur ->
                Meteogram(f, 0, count, 10.5f, cur, {}, lines, Units(), { String.format("%02d", it) }, { it.dayOfWeek.name.take(3) }, c, models = models, clock = clock)
            }
        }
    }
}
