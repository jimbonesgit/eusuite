package com.eumeter.euweather

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import com.eumeter.euweather.core.Condition
import com.eumeter.euweather.core.MonthBars
import com.eumeter.euweather.core.SLOTS
import com.eumeter.euweather.core.BoxStrip
import com.eumeter.euweather.core.MonthBoxes
import com.eumeter.euweather.core.YearChart
import com.eumeter.euweather.core.YearStat
import com.eumeter.euweather.core.YearsChart
import com.eumeter.euweather.core.aroundDate
import com.eumeter.euweather.core.dist
import com.eumeter.euweather.core.monthDist
import com.eumeter.euweather.core.onThisDay
import com.eumeter.euweather.core.trendPerDecade
import com.eumeter.euweather.core.yearStats
import com.eumeter.euweather.core.YearLine
import com.eumeter.euweather.core.monthly
import com.eumeter.euweather.core.normals
import com.eumeter.euweather.core.parseDaily
import com.eumeter.euweather.core.slot
import com.eumeter.euweather.core.yearOf
import com.eumeter.euweather.core.GraphColors
import com.eumeter.euweather.core.ModelLine
import com.eumeter.euweather.core.Line
import com.eumeter.euweather.core.Meteogram
import com.eumeter.euweather.core.Sky
import com.eumeter.euweather.core.SkyGlyph
import com.eumeter.euweather.core.Units
import com.eumeter.euweather.core.parseForecast
import org.junit.Test
import java.io.File
import java.time.LocalDateTime
import kotlin.math.PI
import kotlin.math.sin

/**
 * A LOOK at the graph and the sky glyphs without a phone: rendered by the
 * desktop's Compose (the :desktop test source set compiles euweather's core
 * for exactly this) into euweather/build/preview. Not an assertion. The
 * forecast is made up here — nothing is fetched.
 *
 *   :desktop:test --tests com.eumeter.euweather.GraphPreviewTest
 */
class GraphPreviewTest {
    private fun made(): String {
        val n = 192
        fun arr(v: (Int) -> Any?) = (0 until n).joinToString(",", "[", "]") { v(it)?.toString() ?: "null" }
        fun time(i: Int) = "\"" + LocalDateTime.of(2026, 11, 13, 0, 0).plusHours(i.toLong()) + "\""
        fun temp(i: Int) = 7.0 + 5.0 * sin((i % 24 - 9) / 24.0 * 2 * PI) - i / 40.0
        fun rain(i: Int) = when (i) { in 14..19 -> 0.2 + (i - 14) * 0.5; in 30..31 -> 6.0; in 40..44 -> 0.3; else -> 0.0 }
        return """{"timezone":"Europe/Berlin","hourly":{"time":${arr(::time)},
          "temperature_2m":${arr(::temp)},"apparent_temperature":${arr { temp(it) - 2.5 }},
          "precipitation":${arr(::rain)},"precipitation_probability":${arr { if (rain(it) > 0) 85 else 15 + it % 7 * 5 }},
          "weather_code":${arr { if (rain(it) > 0) 61 else 3 }},
          "wind_speed_10m":${arr { 12 + 8 * sin(it / 9.0) }},"wind_gusts_10m":${arr { 24 + 14 * sin(it / 9.0) }},
          "wind_direction_10m":${arr { 250 }},"cloud_cover":${arr { 50 + 50 * sin(it / 7.0) }},
          "pressure_msl":${arr { 1012 - it / 6.0 }},"relative_humidity_2m":${arr { 75 - 15 * sin((it % 24 - 9) / 24.0 * 2 * PI) }},
          "dew_point_2m":${arr { temp(it) - 4 }},"uv_index":${arr { if (it % 24 in 8..16) 1.5 * sin((it % 24 - 8) / 8.0 * PI) else 0.0 }},
          "is_day":${arr { if (it % 24 in 8..16) 1 else 0 }}},
          "daily":{"time":${(0 until 8).joinToString(",", "[", "]") { "\"" + java.time.LocalDate.of(2026, 11, 13).plusDays(it.toLong()) + "\"" }},
            "sunrise":${(0 until 8).joinToString(",", "[", "]") { "\"" + java.time.LocalDate.of(2026, 11, 13).plusDays(it.toLong()) + "T07:21\"" }},
            "sunset":${(0 until 8).joinToString(",", "[", "]") { "\"" + java.time.LocalDate.of(2026, 11, 13).plusDays(it.toLong()) + "T16:20\"" }}}}"""
    }

    @Test fun render() {
        val dir = File("../euweather/build/preview").apply { mkdirs() }
        val f = parseForecast(made(), 0L)
        val colors = GraphColors(
            text = Color(0xFFE4DACD), muted = Color(0xFFB0A090), warmA = Color(0xFFEC7A3C), warmB = Color(0xFFF5C451), accent = Color(0xFFD4860A),
            rain = Color(0xFF6FA8FF), night = Color.Black.copy(alpha = 0.28f), grid = Color(0xFFB8AC9F).copy(alpha = 0.22f), good = Color(0xFF8FD46A),
        )
        val run = Condition("r", "Run", tempMin = 4f, tempMax = 18f, dry = true, daylight = true, minHours = 2)
        val warm = Condition("w", "Sit outside", tempMin = 9f, dry = true)
        val other = listOf(
            ModelLine("ECMWF", Color(0xFFB48CFF), FloatArray(f.hourly.size) { f.hourly.temp[it] + 1.2f * sin(it / 11.0).toFloat() - it / 60f }, FloatArray(f.hourly.size) { f.hourly.rain[(it + 2).coerceAtMost(f.hourly.size - 1)] * 0.7f }),
            ModelLine("ICON", Color(0xFF3CCFC0), FloatArray(f.hourly.size) { f.hourly.temp[it] - 0.8f + it / 45f }, FloatArray(f.hourly.size) { f.hourly.rain[it] * 1.3f }, strong = true),
            ModelLine("GFS", Color(0xFFFF6B9A), FloatArray(f.hourly.size) { f.hourly.temp[it] + 0.6f }, FloatArray(f.hourly.size) { 0f }, dim = true),
        )
        val clock = { t: LocalDateTime -> String.format("%02d:%02d", t.hour, t.minute) }
        val scene = ImageComposeScene(width = 2 * 412, height = 2 * 1400, density = Density(2f)) {
            Column(Modifier.fillMaxSize().background(Color(0xFF0D0A08)).padding(12.dp)) {
                // The plain case, from "now" at 10:30 with the finger on 17:00.
                Meteogram(f, 9, 48, 10.5f, 17, {}, emptySet(), Units(), { String.format("%02d", it) }, { it.dayOfWeek.name.take(3).lowercase().replaceFirstChar(Char::uppercase) }, colors, conditions = listOf(run, warm), models = other, usual = { 3f to 9f }, clock = clock)
                // One day, as a day row opens into it.
                Meteogram(f, 24, 24, Float.NaN, null, {}, emptySet(), Units(), { String.format("%02d", it) }, { it.dayOfWeek.name.take(3).lowercase().replaceFirstChar(Char::uppercase) }, colors, Modifier.padding(top = 16.dp), models = other.take(2), clock = clock)
                // Everything on.
                Meteogram(f, 24, 48, Float.NaN, 40, {}, Line.entries.toSet(), Units(), { String.format("%02d", it) }, { it.dayOfWeek.name.take(3).lowercase().replaceFirstChar(Char::uppercase) }, colors, Modifier.padding(top = 16.dp))
                // The icons (the top bar's, the Now pill's, the map's) and the wind arrow through the compass.
                Row(Modifier.padding(top = 16.dp)) {
                    for (g in com.eumeter.euweather.core.Glyph.entries) com.eumeter.euweather.core.GlyphIcon(g, colors.text, Modifier.padding(end = 10.dp).size(22.dp))
                    for (d in listOf(0f, 45f, 90f, 225f, 270f)) com.eumeter.euweather.core.WindArrow(d, colors.text, Modifier.padding(end = 6.dp).size(18.dp))
                }
                Row(Modifier.padding(top = 16.dp)) {
                    for (s in Sky.entries) SkyGlyph(s, colors.warmA, colors.warmB, colors.rain, Modifier.size(42.dp))
                }
                // A day's trace marks (one drop, one flake) beside the rain proper they must not be taken for — at the day row's size.
                Row(Modifier.padding(top = 8.dp)) {
                    for ((s, t) in listOf(Sky.PARTLY to Sky.RAIN, Sky.CLOUD to Sky.RAIN, Sky.CLOUD to Sky.SNOW, Sky.DRIZZLE to null, Sky.RAIN to null, Sky.PARTLY to null, Sky.CLOUD to null))
                        SkyGlyph(s, colors.warmA, colors.warmB, colors.rain, Modifier.padding(end = 10.dp).size(28.dp), trace = t)
                }
            }
        }
        File(dir, "graph.png").writeBytes(scene.render().encodeToData(org.jetbrains.skia.EncodedImageFormat.PNG)!!.bytes)
        scene.close()

        // ── Climate: made-up data again. ──
        val days = generateSequence(java.time.LocalDate.of(1996, 1, 1)) { it.plusDays(1) }.takeWhile { it.year <= 2025 }.toList()
        fun season(d: java.time.LocalDate) = 10 - 10 * kotlin.math.cos((d.dayOfYear - 15) / 365.0 * 2 * PI)
        fun wobble(d: java.time.LocalDate) = 4 * sin(d.toEpochDay() / 5.3) + 2.5 * sin(d.toEpochDay() / 1.7) + 1.5 * sin(d.toEpochDay() / 0.37)
        fun daily(ds: List<java.time.LocalDate>, warm: Double) = """{"daily":{"time":${ds.joinToString(",", "[", "]") { "\"$it\"" }},
            "temperature_2m_max":${ds.joinToString(",", "[", "]") { (season(it) + 4 + wobble(it) + warm).toString() }},
            "temperature_2m_min":${ds.joinToString(",", "[", "]") { (season(it) - 4 + wobble(it) + warm).toString() }},
            "precipitation_sum":${ds.joinToString(",", "[", "]") { (if (it.toEpochDay() % 3 == 0L) 4.5 else 0.0).toString() }}}}"""
        val past = parseDaily(daily(days, 0.0))
        val usual = normals(past)!!
        val thisYear = parseDaily(daily(generateSequence(java.time.LocalDate.of(2026, 1, 1)) { it.plusDays(1) }.takeWhile { it < java.time.LocalDate.of(2026, 11, 8) }.toList(), 1.5))
        val (mx, mn) = yearOf(thisYear, 2026)
        val fallen = FloatArray(SLOTS) { Float.NaN }.also { for (i in 0 until thisYear.size) it[slot(thisYear.dates[i])] = thisYear.rain[i] * 0.7f }
        val scene2 = ImageComposeScene(width = 2 * 412, height = 2 * 1260, density = Density(2f)) {
            Column(Modifier.fillMaxSize().background(Color(0xFF0D0A08)).padding(12.dp)) {
                val k = slot(java.time.LocalDate.of(2026, 11, 13))
                val near = aroundDate(past, k, usual.halfWindow)
                val rows = onThisDay(past, 11, 13)
                BoxStrip(dist(near.first)!!, rows.map { it.max }, 17.5f, "forecast 18°", colors.warmA, Units(), colors, Modifier.fillMaxWidth().height(106.dp))
                BoxStrip(dist(near.second)!!, rows.map { it.min }, 6f, "forecast 6°", colors.rain, Units(), colors, Modifier.fillMaxWidth().height(106.dp))
                YearChart(
                    usual.highQ, listOf(YearLine(Color(0xFFB48CFF), yearOf(past, 2022).first, width = 1f), YearLine(colors.warmA, mx)),
                    k, Units(), colors, { "JFMAMJJASOND"[it - 1].toString() }, Modifier.padding(top = 10.dp).fillMaxWidth().height(230.dp), cursor = 200,
                )
                // Rain since 1 January: this year's running total against the whole years' spread.
                val by = com.eumeter.euweather.core.cumulativeRain(past)
                YearChart(
                    com.eumeter.euweather.core.cumulativeQuantiles(by.values.mapIndexed { i, a -> FloatArray(SLOTS) { a[it] * (0.8f + i % 7 * 0.07f) } }),
                    listOf(YearLine(colors.rain, com.eumeter.euweather.core.cumulativeRain(thisYear).getValue(2026).let { a -> FloatArray(SLOTS) { a[it] * 1.15f } }, width = 2f)),
                    k, Units(), colors, { "JFMAMJJASOND"[it - 1].toString() }, Modifier.padding(top = 10.dp).fillMaxWidth().height(210.dp), cursor = 200, rain = true,
                )
                val boxes = (1..12).map { monthDist(past, it) }
                MonthBoxes(boxes.map { it.first }, boxes.map { it.second }, Units(), colors, { "JFMAMJJASOND"[it - 1].toString() }, Modifier.padding(top = 12.dp).fillMaxWidth().height(200.dp))
                val stats = yearStats(past).mapIndexed { i, y -> YearStat(y.year, y.meanTemp + i * 0.06f + (if (i % 3 == 0) 0.4f else -0.2f), y.rain) }
                YearsChart(stats, trendPerDecade(stats), Units(), colors, Modifier.padding(top = 12.dp).fillMaxWidth().height(170.dp))
                MonthBars(monthly(usual.rain), monthly(fallen), colors, { "JFMAMJJASOND"[it - 1].toString() }, Modifier.padding(top = 12.dp).fillMaxWidth().height(130.dp))
            }
        }
        File(dir, "views.png").writeBytes(scene2.render().encodeToData(org.jetbrains.skia.EncodedImageFormat.PNG)!!.bytes)
        scene2.close()
    }
}
