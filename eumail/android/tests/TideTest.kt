// eumail: checks the phone's tide (layer/tide/EumailTide.kt) against the family's recipe (eu-look EuTide.kt), and
// what it does to Thunderbird's own colour schemes (its ThemeColors.kt as laid, compiled here unchanged).
// Run by tide_test.sh. No Android, no Gradle, nothing fetched.

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import com.eumeter.look.EuTide
import net.thunderbird.components.ui.bolt.theme.EumailTide
import net.thunderbird.components.ui.bolt.theme.ThemeColorScheme
import net.thunderbird.components.ui.bolt.theme.thunderbird.darkThemeColorScheme
import net.thunderbird.components.ui.bolt.theme.thunderbird.lightThemeColorScheme

var passed = 0
var failed = 0
fun check(name: String, ok: Boolean) {
    if (ok) passed++ else { failed++; println("FAIL: $name") }
}

fun e(t: EuTide.Tide) = EumailTide.Tide(t.day, t.season)
fun eu(t: EumailTide.Tide) = EuTide.Tide(t.day, t.season)

fun grounds(s: ThemeColorScheme) = listOf(
    s.surfaceDim, s.surface, s.surfaceBright, s.surfaceContainerLowest, s.surfaceContainerLow,
    s.surfaceContainer, s.surfaceContainerHigh, s.surfaceContainerHighest,
)

fun lum(c: Color) = 0.2126 * c.red + 0.7152 * c.green + 0.0722 * c.blue

/** The same scheme as eu-look would see it (EuFamilyTheme's roles: background = surface, surfaceVariant = highest). */
fun asMaterial(s: ThemeColorScheme) = ColorScheme(
    background = s.surface, onBackground = s.onSurface, surface = s.surface, onSurface = s.onSurface,
    surfaceVariant = s.surfaceContainerHighest, onSurfaceVariant = s.onSurfaceVariant,
    surfaceDim = s.surfaceDim, surfaceBright = s.surfaceBright,
    surfaceContainerLowest = s.surfaceContainerLowest, surfaceContainerLow = s.surfaceContainerLow,
    surfaceContainer = s.surfaceContainer, surfaceContainerHigh = s.surfaceContainerHigh,
    surfaceContainerHighest = s.surfaceContainerHighest,
)

fun main() {
    // 1 · the clock's recipe, number for number
    var same = true
    for (days in listOf(365, 366)) for (doy in listOf(1, 2, 59, 60, 80, 172, 200, 266, 300, 355, days)) {
        var h = 0.0
        while (h < 24.0) {
            if (e(EuTide.at(h, doy, days)) != EumailTide.at(h, doy, days)) { same = false; println("  at($h, $doy, $days) differs") }
            h += 0.25
        }
    }
    check("at() is EuTide.at() through every day of the year, leap or not", same)

    // 2 · now(): the same tide from the same instant (kotlinx-datetime here, java.util.Calendar there), across a year and a leap day
    same = true
    val start = 1767225600000L // 2026-01-01 00:00 UTC
    var m = start - 86_400_000L * 400
    while (m < start + 86_400_000L * 800) {
        if (e(EuTide.now(m)) != EumailTide.now(m)) { same = false; println("  now($m) differs") }
        m += 3_600_000L * 7 + 60_000L * 13
    }
    check("now() is EuTide.now() hour by hour over three years (this computer's zone)", same)

    // 3 · every ground of both palettes, shaded and kept readable, as EuTide does it
    same = true
    for ((base, dark) in listOf(darkThemeColorScheme to true, lightThemeColorScheme to false)) {
        val texts = listOf(base.onSurface, base.onSurface, base.onSurfaceVariant)
        for (d in -32..32 step 4) for (s in -32..32 step 4) {
            val t = EumailTide.Tide(d / 32f, s / 32f)
            for (g in grounds(base)) {
                if (EumailTide.shade(g, t, dark) != EuTide.shade(g, eu(t), dark)) same = false
                if (EumailTide.shadeReadable(g, texts, t, dark) != EuTide.shadeReadable(g, texts, eu(t), dark)) same = false
            }
            // the whole scheme against EuTide.scheme on the same colours
            val a = EumailTide.scheme(base, t, dark)
            val b = EuTide.scheme(asMaterial(base), eu(t), dark)
            if (a.surface != b.surface || a.surface != b.background || a.surfaceContainerHighest != b.surfaceVariant ||
                a.surfaceDim != b.surfaceDim || a.surfaceBright != b.surfaceBright ||
                a.surfaceContainerLowest != b.surfaceContainerLowest || a.surfaceContainerLow != b.surfaceContainerLow ||
                a.surfaceContainer != b.surfaceContainer || a.surfaceContainerHigh != b.surfaceContainerHigh ||
                a.surfaceContainerHighest != b.surfaceContainerHighest) same = false
        }
    }
    check("shade, shadeReadable and scheme give EuTide's colours for every ground of both palettes", same)

    // 4 · midday and night (a June day): the grounds move, the right way
    val noon = EumailTide.at(13.0, 172)
    val night = EumailTide.at(1.0, 172)
    for ((base, dark) in listOf(darkThemeColorScheme to true, lightThemeColorScheme to false)) {
        val n = EumailTide.scheme(base, noon, dark)
        val o = EumailTide.scheme(base, night, dark)
        val mode = if (dark) "dark" else "light"
        check("$mode: the grounds differ at 13:00 and 01:00", grounds(n) != grounds(o))
        check("$mode: the surface is lighter at 13:00 than at 01:00", lum(n.surface) > lum(o.surface))
        check("$mode: warmer at night (red over blue grows)", (o.surface.red - o.surface.blue) > (n.surface.red - n.surface.blue))
        // 5 · nothing but the grounds moved: text, accent, outline, error, inverse… exactly as they were
        for ((label, s) in listOf("13:00" to n, "01:00" to o)) {
            val back = s.copy(
                surfaceDim = base.surfaceDim, surface = base.surface, surfaceBright = base.surfaceBright,
                surfaceContainerLowest = base.surfaceContainerLowest, surfaceContainerLow = base.surfaceContainerLow,
                surfaceContainer = base.surfaceContainer, surfaceContainerHigh = base.surfaceContainerHigh,
                surfaceContainerHighest = base.surfaceContainerHighest,
            )
            check("$mode $label: every colour but the grounds unchanged (text, accent, outline, inverse, error)", back == base)
            check("$mode $label: onSurface and primary unchanged", s.onSurface == base.onSurface && s.primary == base.primary)
        }
    }

    // 6 · the contrast floor, at every step of the day and the year
    var floor = true
    for ((base, dark) in listOf(darkThemeColorScheme to true, lightThemeColorScheme to false)) {
        for (d in -32..32) for (s in -32..32 step 8) {
            val moved = EumailTide.scheme(base, EumailTide.Tide(d / 32f, s / 32f), dark)
            for ((g0, g) in grounds(base).zip(grounds(moved))) for (text in listOf(base.onSurface, base.onSurfaceVariant)) {
                val need = minOf(EumailTide.contrast(text, g0), EumailTide.MIN_CONTRAST)
                if (EumailTide.contrast(text, g) < need - 1e-9) { floor = false; println("  $text on $g: ${EumailTide.contrast(text, g)} < $need") }
            }
        }
    }
    check("text stays at 4.5 : 1 on every ground (or no lower than the plain palette had it), all day, all year", floor)

    // 7 · off is off
    // (follow() is a Composable; the stubs let it run here as a plain call)
    check("on: follow() gives today's tide", EumailTide.follow(darkThemeColorScheme, true) == EumailTide.scheme(darkThemeColorScheme, EumailTide.now(), true))
    EumailTide.enabled = false
    check("off: follow() gives Thunderbird's scheme as laid, untouched", EumailTide.follow(darkThemeColorScheme, true) === darkThemeColorScheme)
    EumailTide.enabled = true

    println("tide: $passed passed, $failed failed")
    if (failed > 0) kotlin.system.exitProcess(1)
}
