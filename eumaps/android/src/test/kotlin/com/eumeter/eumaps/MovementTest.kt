package com.eumeter.eumaps

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.Random
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sqrt

/**
 * MADE-UP DAYS WITH A KNOWN WAY, replayed through the recorder's own rules ([Movement], [LocationRecorder.Asks]) and
 * through what they were before (T75). What the phone does with a closed app's requests is modelled on Android's own
 * source (LocationProviderManager): the interval of a closed app's request is raised to 30 minutes, its smallest
 * distance holds, and a fix another app causes reaches a passive request whatever that interval.
 * The replayed fixes are left in build/record-tracks.json; copied to tests/fixtures/record/tracks.json they are what
 * tests/trail.test.html draws and measures. Every place is invented.
 */
class MovementTest {
    private val lat0 = 13.75; private val lon0 = 100.5
    private val t0 = 1_798_770_000_000L
    private fun lat(y: Double) = lat0 + y / 111_195.0
    private fun lon(x: Double) = lon0 + x / (111_195.0 * cos(Math.toRadians(lat0)))

    @Test fun `a walk away is movement, a light is not rest, five minutes in a spot is`() {
        fun f(min: Double, x: Double, a: Double? = 8.0) = Movement.Fix(t0 + (min * 60_000).toLong(), lat(0.0), lon(x), a)
        var s = Movement.step(null, f(0.0, 0.0)); assertFalse(s.moving)
        s = Movement.step(s, f(1.0, 20.0)); assertFalse("jitter", s.moving)
        s = Movement.step(s, f(2.0, 600.0, 1500.0)); assertFalse("a mast's wide circle is no movement", s.moving)
        s = Movement.step(s, f(3.0, 90.0)); assertTrue(s.moving)
        s = Movement.step(s, f(6.0, 92.0)); assertTrue("a red light", s.moving)
        s = Movement.step(s, f(8.1, 95.0)); assertFalse(s.moving)
        assertEquals("an old fix arriving late changes nothing", s, Movement.step(s, f(1.0, 900.0)))
    }

    @Test fun `the same fix is kept once, every other as it comes`() {
        val a = Movement.Fix(t0, lat(0.0), lon(0.0), 5.0)
        assertTrue(Movement.news(null, a)); assertFalse(Movement.news(a, a))
        assertFalse(Movement.news(a, a.copy(at = t0 + 1000, lon = lon(20.0))))
        assertFalse("standing", Movement.news(a, a.copy(at = t0 + 10_000, lon = lon(1.0))))
        assertTrue("eight metres on, in five seconds", Movement.news(a, a.copy(at = t0 + 5_000, lon = lon(8.0))))
    }

    // ── the made-up ways ────────────────────────────────────────────────────
    /** A leg to ([x], [y]) at [speed] m/s, or a wait of [waitS] there. [noise] = the satellites' error, metres; 0 = no satellites. */
    private class Leg(val x: Double, val y: Double, val speed: Double, val noise: Double = 4.0, val waitS: Int = 0)
    private class Way(val name: String, val legs: List<Leg>)

    private fun way(name: String, speed: Double, noise: Double, vararg p: Pair<Int, Int>) = Way(name, p.map { Leg(it.first.toDouble(), it.second.toDouble(), speed, noise) })
    private val ways = listOf(
        way("walk", 1.35, 4.0, 0 to 0, 0 to 180, 140 to 200, 150 to 420, 390 to 430, 400 to 610, 610 to 640, 640 to 900, 820 to 880, 840 to 1150, 1100 to 1180),
        way("bike", 4.6, 5.0, 0 to 0, 320 to 30, 360 to 480, 900 to 520, 980 to 1010, 1500 to 1100, 1620 to 1700, 2300 to 1720, 2340 to 2300, 3100 to 2380),
        Way("car", listOf(Leg(0.0, 0.0, 12.0), Leg(600.0, 40.0, 11.0), Leg(600.0, 40.0, 1.0, 4.0, 45), Leg(660.0, 900.0, 13.0), Leg(1900.0, 980.0, 15.0), Leg(1900.0, 980.0, 1.0, 4.0, 60), Leg(2050.0, 2600.0, 16.0), Leg(5200.0, 3300.0, 24.0), Leg(8800.0, 3000.0, 27.0), Leg(9100.0, 4400.0, 14.0), Leg(9900.0, 4450.0, 11.0), Leg(9950.0, 5100.0, 9.0))),
        Way("train with a tunnel", listOf(Leg(0.0, 0.0, 20.0, 7.0), Leg(3000.0, 600.0, 25.0, 7.0), Leg(9000.0, 800.0, 38.0, 7.0), Leg(14000.0, 2800.0, 38.0, 0.0), Leg(22000.0, 3300.0, 40.0, 7.0), Leg(29000.0, 7000.0, 36.0, 7.0), Leg(32000.0, 7400.0, 20.0, 7.0))),
        way("between tall buildings", 1.3, 20.0, 0 to 0, 20 to 260, 240 to 250, 250 to 520, 520 to 500, 530 to 800, 800 to 790),
        Way("a stop in a cafe", listOf(Leg(0.0, 0.0, 1.3), Leg(20.0, 300.0, 1.35), Leg(260.0, 310.0, 1.35), Leg(270.0, 520.0, 1.35), Leg(270.0, 520.0, 1.0, 18.0, 45 * 60), Leg(480.0, 530.0, 1.35), Leg(500.0, 800.0, 1.35))),
        Way("a night beside the bed", listOf(Leg(0.0, 0.0, 1.0, 15.0), Leg(0.0, 0.0, 1.0, 15.0, 8 * 3600))),
    )

    private class Sec(val x: Double, val y: Double, val noise: Double)
    /** Where the person truly is, second by second. */
    private fun seconds(w: Way): List<Sec> {
        val out = ArrayList<Sec>(); var x = w.legs[0].x; var y = w.legs[0].y
        for (l in w.legs) {
            if (l.waitS > 0) { repeat(l.waitS) { out += Sec(x, y, l.noise) }; continue }
            val d = hypot(l.x - x, l.y - y); val n = (d / l.speed).toInt()
            for (i in 1..n) out += Sec(x + (l.x - x) * i / n, y + (l.y - y) * i / n, l.noise)
            x = l.x; y = l.y
        }
        return out
    }

    /** What the satellites say each second: an error that drifts (a wall's echo lasts), now and then far off; null = nothing. */
    private fun satellites(s: List<Sec>, seed: Long): List<Movement.Fix?> {
        val r = Random(seed); var ex = 0.0; var ey = 0.0; val keep = 0.96; val add = sqrt(1 - keep * keep)
        return s.mapIndexed { i, p ->
            val sd = p.noise / 1.5
            ex = keep * ex + add * r.nextGaussian() * sd; ey = keep * ey + add * r.nextGaussian() * sd
            if (p.noise == 0.0) return@mapIndexed null
            val off = if (p.noise > 15 && r.nextInt(70) == 0) 90 + r.nextDouble() * 120 else 0.0; val a = r.nextDouble() * 6.283
            Movement.Fix(t0 + i * 1000L, lat(p.y + ey + off * kotlin.math.sin(a)), lon(p.x + ex + off * cos(a)), (p.noise * (0.9 + r.nextDouble() * 0.4)))
        }
    }

    private fun metres(a: Movement.Fix, b: Movement.Fix) = com.eumeter.common.PlaceWatch.distanceM(a.lat, a.lon, b.lat, b.lon)

    private class Kept(val fixes: List<Movement.Fix>, val satelliteRounds: Int)

    /**
     * The phone with eumaps closed. [beside]: another app (a map, a run) has the satellites on all the way.
     * [after]: today's rules; else those before (own request by Wi-Fi and masts, 75 m; passive every 2 min and 50 m).
     */
    private fun replay(s: List<Sec>, sat: List<Movement.Fix?>, beside: Boolean, after: Boolean, seed: Long): Kept {
        val r = Random(seed + 7); val kept = ArrayList<Movement.Fix>()
        var state: Movement.State? = null; var rounds = 0
        var ownAt = -1_000_000L; var ownLast: Movement.Fix? = null; var passLast: Movement.Fix? = null
        fun offer(f: Movement.Fix) {
            val last = kept.lastOrNull()
            val news = if (after) Movement.news(last, f) else last == null || (f.at != last.at && !(f.at - last.at < 30_000 && metres(last, f) < 10))
            if (!news) return
            kept += f; state = Movement.step(state, f)
        }
        for (i in s.indices) {
            val ask = if (after) LocationRecorder.Asks.own(state?.moving == true) else LocationRecorder.Ask(false, 5 * 60_000L, 75f)
            if (i * 1000L - ownAt >= maxOf(ask.intervalMs, 30 * 60_000L)) { // Android: a closed app's own request, at most this often
                ownAt = i * 1000L
                val fine = if (ask.fine) { rounds++; sat[i] } else null
                val f = fine ?: Movement.Fix(t0 + i * 1000L, lat(s[i].y + r.nextGaussian() * 30), lon(s[i].x + r.nextGaussian() * 30), 45.0)
                if (ownLast == null || metres(ownLast!!, f) > ask.minM) { ownLast = f; offer(f) }
            }
            if (beside) sat[i]?.let { f ->
                val minMs = if (after) LocationRecorder.Asks.PASSIVE_MIN_MS else 120_000L; val minM = if (after) LocationRecorder.Asks.passiveM(state?.moving == true) else 50f
                val p = passLast
                if (p == null || (f.at - p.at >= minMs - 30_000 && metres(p, f) > minM)) { passLast = f; offer(f) }
            }
        }
        return Kept(kept, rounds)
    }

    @Test fun `made-up days, before and now`() {
        val out = JSONArray()
        for ((n, w) in ways.withIndex()) {
            val s = seconds(w); val sat = satellites(s, 100L + n); val hours = s.size / 3600.0
            val o = JSONObject().put("name", w.name).put("seconds", s.size)
                .put("way", JSONArray(w.legs.map { JSONArray(listOf(lon(it.x), lat(it.y))) }))
            for (beside in listOf(false, true)) for (after in listOf(false, true)) {
                val k = replay(s, sat, beside, after, 500L + n)
                val name = (if (beside) "beside" else "alone") + (if (after) "Now" else "Before")
                o.put(name, k.fixes.joinToString(" ") { "${(it.at - t0) / 1000},${Math.round((it.lat - lat0) * 1e6)},${Math.round((it.lon - lon0) * 1e6)},${Math.round(it.accuracy!!)}" })
                o.put(name + "Rounds", k.satelliteRounds)
                println("%-26s %-13s %6.1f fixes an hour, %d rounds of satellites of its own".format(w.name, name, k.fixes.size / hours, k.satelliteRounds))
                if (after && beside && w.name in listOf("walk", "bike", "car")) assertTrue("${w.name}: dense beside a map app", k.fixes.size > s.size / 12)
                if (after && w.name.startsWith("a night")) assertTrue("rest costs nothing: ${k.fixes.size} fixes, ${k.satelliteRounds} rounds", k.satelliteRounds == 0)
            }
            out.put(o)
        }
        File("build/record-tracks.json").apply { parentFile?.mkdirs() }.writeText(out.toString())
    }
}
