package com.eumeter.eubooks

import androidx.compose.material3.ColorScheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily

/**
 * HOW A BOOK'S PAGE IS SET AND WHAT STANDS ROUND IT (Jim, 2026-12-23: "need way more choice about how reading
 * surfaces presented"). Everything here is the person's choice, kept in eubooks' settings on this device, the same for
 * every book that is set as text (a PDF's own pages and a comic are pictures: only the paper round them, the turn and
 * what is shown while reading reach those). The text size, room between lines, margins, straight right edge and the
 * page turn were there before and stay in [Store]; the rest is here. Nothing is asked for: every choice has a plain
 * default, and the page is laid out again, keeping the place, the moment one changes.
 */

/** A typeface offered for the book's text: the three every device has, and those this device has besides (the host says). */
data class Face(val key: String, val label: String, val family: FontFamily)

val FACES = listOf(Face("serif", "Serif", FontFamily.Serif), Face("sans", "Sans serif", FontFamily.SansSerif), Face("mono", "Typewriter", FontFamily.Monospace))

enum class Weight(val key: String, val label: String, val weight: Int) {
    LIGHT("light", "Light", 300), NORMAL("normal", "Normal", 400), MEDIUM("medium", "Medium", 500), BOLD("bold", "Bold", 700);
    companion object { fun of(k: String?) = entries.firstOrNull { it.key == k } ?: NORMAL }
}

/** The room between paragraphs, as a share of the usual. */
enum class ParaGap(val key: String, val label: String, val times: Float) {
    NONE("none", "None", 0f), SMALL("small", "Small", 0.5f), NORMAL("normal", "Normal", 1f), WIDE("wide", "Wide", 1.7f);
    companion object { fun of(k: String?) = entries.firstOrNull { it.key == k } ?: NORMAL }
}

/** How far a paragraph's first line is set in, in letters' widths. */
enum class Indent(val key: String, val label: String, val em: Float) {
    NONE("none", "None", 0f), SMALL("small", "Small", 1f), LARGE("large", "Large", 2f);
    companion object { fun of(k: String?) = entries.firstOrNull { it.key == k } ?: NONE }
}

/**
 * How long a line may be on a wide window or a tablet: the text keeps to the middle, the margins take the rest.
 * [BOOK], the one eubooks starts with: about 65 letters a line whatever the text's size, as a printed book's page has
 * (the whole width of a wide window gave lines of 95 and more, which the eye loses its place in). On a phone's width
 * every choice is the whole width.
 */
enum class Measure(val key: String, val label: String, val dp: Int) {
    BOOK("book", "As a book", -1), FULL("full", "The whole width", 0), LONG("long", "Long", 820), MEDIUM("medium", "Medium", 660), SHORT("short", "Short", 520);
    /** The widest the text may be, in pixels; 0: as wide as the page. */
    fun px(textSizeSp: Float, density: Float): Float = if (this == BOOK) textSizeSp * density * LETTERS * LETTER_EM else dp * density
    companion object {
        /** Letters to a line "as a book", and how wide a letter of running text is on average, in the text's size. */
        const val LETTERS = 65; const val LETTER_EM = 0.47f
        fun of(k: String?) = entries.firstOrNull { it.key == k } ?: BOOK
    }
}

/** The paper and ink of the page. [APP]: eubooks' own theme (dark unless chosen otherwise). [OWN]: the person's two colours. */
enum class Paper(val key: String, val label: String, val paper: Long, val ink: Long) {
    APP("app", "As eubooks", 0, 0), BLACK("black", "Black", 0xFF000000, 0xFFB8B8B8), DARK("dark", "Dark", 0xFF14110F, 0xFFE4DDD4),
    SEPIA("sepia", "Sepia", 0xFFF1E7D0, 0xFF3B2F20), LIGHT("light", "Light", 0xFFFFFFFF, 0xFF1B1B1B), OWN("own", "My colours", 0, 0);
    companion object { fun of(k: String?) = entries.firstOrNull { it.key == k } ?: APP }
}

/** The papers and inks offered for "My colours": quiet ones, light to dark. Any paper goes with any ink. */
/** The light of a lamp, laid over the page by "Warmth": a colour of the page the person reads, not of the app. */
val WARM_LIGHT = Color(0xFFFF9A2E)

val OWN_PAPERS = listOf(0xFFFFFFFF, 0xFFF7F3EA, 0xFFF1E7D0, 0xFFE3EDE2, 0xFFDDE6EE, 0xFFCFCFCF, 0xFF3A342E, 0xFF22262B, 0xFF14110F, 0xFF000000)
val OWN_INKS = listOf(0xFF000000, 0xFF1B1B1B, 0xFF3B2F20, 0xFF2B3A4A, 0xFF5A5A5A, 0xFF9A9A9A, 0xFFB8B8B8, 0xFFE4DDD4, 0xFFF1E7D0, 0xFFFFFFFF)

class ReadingView(private val store: Store) {
    private fun flag(k: String, default: Boolean) = store.pref(k)?.let { it == "true" } ?: default

    // ── the text ────────────────────────────────────────────────────────────
    /** The typeface's key ([Face.key]); one this device does not have reads as the serif. Until this the choice was only serif or sans ([Store.sans]). */
    var face by mutableStateOf(store.pref("face") ?: if (store.sans) "sans" else "serif"); private set
    var weight by mutableStateOf(Weight.of(store.pref("weight"))); private set
    var paraGap by mutableStateOf(ParaGap.of(store.pref("paraGap"))); private set
    var indent by mutableStateOf(Indent.of(store.pref("indent"))); private set
    var measure by mutableStateOf(Measure.of(store.pref("measure"))); private set
    /** Long words broken at the line's end, where the device can (the host says). On from the start: with a straight right edge and no breaks, a phone's narrow page is set with rivers of space. */
    var hyphens by mutableStateOf(flag("hyphens", true)); private set

    // ── the paper ───────────────────────────────────────────────────────────
    var paper by mutableStateOf(Paper.of(store.pref("paper"))); private set
    var ownPaper by mutableStateOf(store.pref("ownPaper")?.toLongOrNull() ?: OWN_PAPERS[2]); private set
    var ownInk by mutableStateOf(store.pref("ownInk")?.toLongOrNull() ?: OWN_INKS[2]); private set
    /** The page made darker than the screen's least, and warmer: drawn over the page by eubooks itself, with no leave asked of the device. */
    var dim by mutableStateOf(store.pref("dim")?.toFloatOrNull()?.coerceIn(0f, 0.8f) ?: 0f); private set
    var warmth by mutableStateOf(store.pref("warmth")?.toFloatOrNull()?.coerceIn(0f, 0.6f) ?: 0f); private set
    /** The screen's own brightness while a book is open (phone): 0.01..1, or below zero for the phone's own. */
    var brightness by mutableStateOf(store.pref("brightness")?.toFloatOrNull() ?: -1f); private set
    var keepAwake by mutableStateOf(flag("keepAwake", false)); private set
    /** The phone's volume keys turn the pages while a book is open (the lower key onward). On unless switched off. */
    var volumeTurns by mutableStateOf(flag("volumeTurns", true)); private set

    // ── shown while reading, small, in the page's margins ───────────────────
    var showClock by mutableStateOf(flag("showClock", false)); private set
    var showBattery by mutableStateOf(flag("showBattery", false)); private set
    var showChapter by mutableStateOf(flag("showChapter", false)); private set
    var showPrinted by mutableStateOf(flag("showPrinted", true)); private set
    var showPercent by mutableStateOf(flag("showPercent", true)); private set
    var showPageOf by mutableStateOf(flag("showPageOf", false)); private set
    var showTimeLeft by mutableStateOf(flag("showTimeLeft", false)); private set

    fun chooseFace(k: String) { face = k; store.choose("face", k); store.chooseSans(k == "sans") }
    fun chooseWeight(w: Weight) { weight = w; store.choose("weight", w.key) }
    fun chooseParaGap(g: ParaGap) { paraGap = g; store.choose("paraGap", g.key) }
    fun chooseIndent(i: Indent) { indent = i; store.choose("indent", i.key) }
    fun chooseMeasure(m: Measure) { measure = m; store.choose("measure", m.key) }
    fun chooseHyphens(on: Boolean) { hyphens = on; store.choose("hyphens", on.toString()) }
    fun choosePaper(p: Paper) { paper = p; store.choose("paper", p.key) }
    fun chooseOwn(paperColour: Long, ink: Long) { ownPaper = paperColour; ownInk = ink; store.choose("ownPaper", paperColour.toString()); store.choose("ownInk", ink.toString()) }
    fun chooseDim(v: Float) { dim = v.coerceIn(0f, 0.8f); store.choose("dim", dim.toString()) }
    fun chooseWarmth(v: Float) { warmth = v.coerceIn(0f, 0.6f); store.choose("warmth", warmth.toString()) }
    fun chooseBrightness(v: Float) { brightness = if (v < 0f) -1f else v.coerceIn(0.01f, 1f); store.choose("brightness", brightness.toString()) }
    fun chooseVolumeTurns(on: Boolean) { volumeTurns = on; store.choose("volumeTurns", on.toString()) }
    fun chooseKeepAwake(on: Boolean) { keepAwake = on; store.choose("keepAwake", on.toString()) }
    fun chooseShow(key: String, on: Boolean) {
        when (key) { "showClock" -> showClock = on; "showBattery" -> showBattery = on; "showChapter" -> showChapter = on; "showPrinted" -> showPrinted = on
            "showPercent" -> showPercent = on; "showPageOf" -> showPageOf = on; "showTimeLeft" -> showTimeLeft = on; else -> return }
        store.choose(key, on.toString())
    }

    /** The typeface chosen, among those this device offers. */
    fun family(faces: List<Face>): FontFamily = (faces.firstOrNull { it.key == face } ?: faces.first()).family

    /** The page's paper, ink and quiet ink: the chosen ones, or eubooks' own theme's. */
    fun look(colors: ColorScheme): PageLook = when (paper) {
        Paper.APP -> PageLook(colors.background, colors.onBackground, colors.onSurfaceVariant)
        Paper.OWN -> look(ownPaper, ownInk)
        else -> look(paper.paper, paper.ink)
    }
    private fun look(p: Long, i: Long): PageLook { val paperC = Color(p); val ink = Color(i)
        // the quiet ink: three parts ink, one part paper
        return PageLook(paperC, ink, Color(ink.red * 0.7f + paperC.red * 0.3f, ink.green * 0.7f + paperC.green * 0.3f, ink.blue * 0.7f + paperC.blue * 0.3f)) }

    // ── named sets of all of it ─────────────────────────────────────────────

    /** The names of the sets the person saved, in the order they were made. */
    var presets by mutableStateOf(store.pref("presets").orEmpty().split('\n').filter { it.isNotBlank() }); private set

    private val keys = listOf("textSize", "face", "weight", "leading", "paraGap", "indent", "sides", "measure", "justify", "hyphens", "paper", "ownPaper", "ownInk", "turn")

    /** Everything about the page as it is now, under [name] (one of the same name is replaced). */
    fun savePreset(name: String) {
        val n = name.replace(Regex("\\s+"), " ").trim().take(40); if (n.isEmpty()) return
        // what Store keeps under other names is written as it stands
        val now = mapOf("textSize" to store.textSize.toString(), "face" to face, "weight" to weight.key, "leading" to store.leading.key, "paraGap" to paraGap.key, "indent" to indent.key,
            "sides" to store.sides.key, "measure" to measure.key, "justify" to store.justify.toString(), "hyphens" to hyphens.toString(), "paper" to paper.key,
            "ownPaper" to ownPaper.toString(), "ownInk" to ownInk.toString(), "turn" to store.turn.key)
        store.choose("preset.$n", keys.joinToString(";") { "$it=${now[it]}" })
        if (n !in presets) { presets = presets + n; store.choose("presets", presets.joinToString("\n")) }
    }

    fun usePreset(name: String) {
        val m = store.pref("preset.$name").orEmpty().split(';').mapNotNull { it.split('=', limit = 2).takeIf { p -> p.size == 2 }?.let { p -> p[0] to p[1] } }.toMap()
        if (m.isEmpty()) return
        m["textSize"]?.toFloatOrNull()?.let { store.chooseTextSize(it) }
        m["face"]?.let { chooseFace(it) }; chooseWeight(Weight.of(m["weight"])); store.chooseLeading(Leading.of(m["leading"])); chooseParaGap(ParaGap.of(m["paraGap"]))
        chooseIndent(Indent.of(m["indent"])); store.chooseSides(Sides.of(m["sides"])); chooseMeasure(Measure.of(m["measure"])); store.chooseJustify(m["justify"] != "false")
        chooseHyphens(m["hyphens"] == "true"); choosePaper(Paper.of(m["paper"]))
        chooseOwn(m["ownPaper"]?.toLongOrNull() ?: ownPaper, m["ownInk"]?.toLongOrNull() ?: ownInk); store.chooseTurn(TurnStyle.of(m["turn"]))
    }

    fun removePreset(name: String) { presets = presets - name; store.choose("presets", presets.joinToString("\n")); store.choose("preset.$name", "") }

    /** Whether the page now is exactly the set saved as [name]. */
    fun isPreset(name: String): Boolean {
        val m = store.pref("preset.$name").orEmpty()
        return m.isNotEmpty() && m == listOf("textSize=${store.textSize}", "face=$face", "weight=${weight.key}", "leading=${store.leading.key}", "paraGap=${paraGap.key}", "indent=${indent.key}",
            "sides=${store.sides.key}", "measure=${measure.key}", "justify=${store.justify}", "hyphens=$hyphens", "paper=${paper.key}", "ownPaper=$ownPaper", "ownInk=$ownInk", "turn=${store.turn.key}").joinToString(";")
    }
}
