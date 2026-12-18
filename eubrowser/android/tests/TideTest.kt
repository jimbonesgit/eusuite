// eubrowser: checks the phone's tide (layer/tide/EubrowserTide.kt) against the family's recipe (eu-look EuTide.kt), and
// what it does to Firefox's own palette (as tide_palette.py reads it from the tree beside the repo).
// Run by tide_test.sh. No Android, no Gradle, nothing fetched.
//
//   TideTestKt <palette file>

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import com.eumeter.look.EuTide
import java.io.File
import org.mozilla.fenix.theme.EubrowserTide

var passed = 0
var failed = 0
fun check(name: String, ok: Boolean) {
    if (ok) passed++ else { failed++; println("FAIL: $name") }
}

fun e(t: EuTide.Tide) = EubrowserTide.Tide(t.day, t.season)
fun eu(t: EubrowserTide.Tide) = EuTide.Tide(t.day, t.season)

fun grounds(s: ColorScheme) = listOf(
    s.background, s.surface, s.surfaceVariant, s.surfaceDim, s.surfaceBright, s.surfaceContainerLowest,
    s.surfaceContainerLow, s.surfaceContainer, s.surfaceContainerHigh, s.surfaceContainerHighest,
)

fun lum(c: Color) = 0.2126 * c.red + 0.7152 * c.green + 0.0722 * c.blue

fun main(args: Array<String>) {
    val pal = palettes(File(args[0]))
    val schemes = listOf(schemeOf(pal.getValue("dark")) to true, schemeOf(pal.getValue("light")) to false)

    // 1 · the clock's recipe, number for number
    var same = true
    for (days in listOf(365, 366)) for (doy in listOf(1, 2, 59, 60, 80, 172, 200, 266, 300, 355, days)) {
        var h = 0.0
        while (h < 24.0) {
            if (e(EuTide.at(h, doy, days)) != EubrowserTide.at(h, doy, days)) { same = false; println("  at($h, $doy, $days) differs") }
            h += 0.25
        }
    }
    check("at() is EuTide.at() through every day of the year, leap or not", same)
    same = true
    val start = 1767225600000L // 2026-01-01 00:00 UTC
    var m = start - 86_400_000L * 400
    while (m < start + 86_400_000L * 800) {
        if (e(EuTide.now(m)) != EubrowserTide.now(m)) { same = false; println("  now($m) differs") }
        m += 3_600_000L * 7 + 60_000L * 13
    }
    check("now() is EuTide.now() hour by hour over three years", same)

    // 2 · every ground of Firefox's two palettes, shaded and kept readable, as EuTide does it
    same = true
    for ((base, dark) in schemes) {
        val texts = listOf(base.onBackground, base.onSurface, base.onSurfaceVariant)
        for (d in -32..32 step 4) for (s in -32..32 step 4) {
            val t = EubrowserTide.Tide(d / 32f, s / 32f)
            for (g in grounds(base)) {
                if (EubrowserTide.shade(g, t, dark) != EuTide.shade(g, eu(t), dark)) same = false
                if (EubrowserTide.shadeReadable(g, texts, t, dark) != EuTide.shadeReadable(g, texts, eu(t), dark)) same = false
            }
            if (EubrowserTide.scheme(base, t, dark) != EuTide.scheme(base, eu(t), dark)) same = false
            if (EubrowserTide.contrast(base.onSurface, base.surface) != EuTide.contrast(base.onSurface, base.surface)) same = false
        }
    }
    check("shade, shadeReadable, scheme and contrast give EuTide's colours on Firefox's palettes", same)

    // 3 · midday and night (a June day): the grounds move, the right way
    val noon = EubrowserTide.at(13.0, 172)
    val night = EubrowserTide.at(1.0, 172)
    for ((base, dark) in schemes) {
        val mode = if (dark) "dark" else "light"
        val n = EubrowserTide.scheme(base, noon, dark)
        val o = EubrowserTide.scheme(base, night, dark)
        check("$mode: the grounds differ at 13:00 and 01:00", grounds(n) != grounds(o))
        check("$mode: the surface is lighter at 13:00 than at 01:00", lum(n.surface) > lum(o.surface))
        check("$mode: warmer at night (red over blue grows)", (o.surface.red - o.surface.blue) > (n.surface.red - n.surface.blue))
        // 4 · nothing but the grounds moved
        for ((label, s) in listOf("13:00" to n, "01:00" to o)) {
            val back = s.copy(
                background = base.background, surface = base.surface, surfaceVariant = base.surfaceVariant,
                surfaceDim = base.surfaceDim, surfaceBright = base.surfaceBright,
                surfaceContainerLowest = base.surfaceContainerLowest, surfaceContainerLow = base.surfaceContainerLow,
                surfaceContainer = base.surfaceContainer, surfaceContainerHigh = base.surfaceContainerHigh,
                surfaceContainerHighest = base.surfaceContainerHighest,
            )
            check("$mode $label: every colour but the grounds unchanged (the texts on them)", back == base)
        }
        // the overlays name grounds only, never a text, an accent or an outline
        val attrs = overlay(pal.getValue(mode), EuTide.Tide(1f, 1f), dark).map { it.first }
        check("$mode: overlays set only grounds", attrs.none { "On" in it || "rimary" in it || "Outline" == it || "ccent" in it || "ext" in it })
    }

    // 5 · the contrast floor, at every step of the day and the year, overlays' extra grounds included
    var floor = true
    for ((base, dark) in schemes) {
        val p = pal.getValue(if (dark) "dark" else "light")
        // each attribute's plain ground, in overlay()'s order: background, the window (surface), then the scheme's
        val plain = overlay(p, EuTide.Tide(0f, 0f), dark).map { it.first }.zip(
            listOf(base.background, base.surface) + grounds(base).drop(1) +
                listOf(p.getValue("surfaceContainerSelected"), p.getValue("sheetOutline"), p.getValue("layer2")),
        ).toMap()
        for (d in -32..32) for (s in -32..32 step 8) {
            val t = EubrowserTide.Tide(d / 32f, s / 32f)
            for ((attr, g) in overlay(p, eu(t), dark)) {
                val g0 = plain.getValue(attr)
                for (text in listOf(base.onBackground, base.onSurface, base.onSurfaceVariant)) {
                    val need = minOf(EuTide.contrast(text, g0), EuTide.MIN_CONTRAST)
                    if (EuTide.contrast(text, g) < need - 1e-9) { floor = false; println("  $attr $text on $g: ${EuTide.contrast(text, g)} < $need") }
                }
            }
        }
    }
    check("text stays at 4.5 : 1 on every ground (or no lower than Firefox's palette had it), all day, all year", floor)

    // 6 · off is off (follow() is a Composable; the stubs let it run here as a plain call)
    val (dark0, _) = schemes[0]
    check("on: follow() gives today's tide", EubrowserTide.follow(dark0, true) == EubrowserTide.scheme(dark0, EubrowserTide.now(), true))
    EubrowserTide.enabled = false
    check("off: follow() gives Firefox's scheme as laid, untouched", EubrowserTide.follow(dark0, true) === dark0)
    EubrowserTide.enabled = true

    println("tide: $passed passed, $failed failed")
    if (failed > 0) kotlin.system.exitProcess(1)
}
