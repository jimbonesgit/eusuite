// eumail: checks of layer/kotlin/EumailAsideCore.kt and EumailAccountColours.kt (run by aside_test.sh). Plain Kotlin,
// no phone, nothing asked of any server. args[0]: the computer's rules (EumailHomeRules.sys.mjs), read for its words.
import com.fsck.k9.mail.EumailAccountColours
import com.fsck.k9.mail.EumailAsideCore
import java.io.File
import kotlin.math.abs
import kotlin.math.pow
import kotlin.system.exitProcess

private var failed = 0
private var passed = 0
private fun check(name: String, ok: Boolean, got: Any? = null) {
    if (ok) passed++ else failed++
    println((if (ok) "  ok    " else "  FAIL  ") + name + (if (!ok && got != null) "   got: $got" else ""))
}

private fun rgb(c: Int) = listOf((c shr 16) and 0xFF, (c shr 8) and 0xFF, c and 0xFF).map { it / 255.0 }
private fun lum(c: Int): Double {
    val (r, g, b) = rgb(c).map { if (it <= 0.03928) it / 12.92 else ((it + 0.055) / 1.055).pow(2.4) }
    return 0.2126 * r + 0.7152 * g + 0.0722 * b
}
private fun contrast(a: Int, b: Int): Double { val (x, y) = listOf(lum(a), lum(b)).sortedDescending(); return (x + 0.05) / (y + 0.05) }
private fun hue(c: Int): Double {
    val (r, g, b) = rgb(c); val max = maxOf(r, g, b); val d = max - minOf(r, g, b)
    if (d == 0.0) return 0.0
    val h = when (max) { r -> ((g - b) / d) % 6; g -> (b - r) / d + 2; else -> (r - g) / d + 4 }
    return (h * 60 + 360) % 360
}
private fun apart(a: Int, b: Int): Double { val d = abs(hue(a) - hue(b)) % 360; return if (d > 180) 360 - d else d }

fun main(args: Array<String>) {
    val a = EumailAsideCore
    // The 475: a folder only NAMED spam, which no setting of the account names
    check("a folder named Spam with no kind is put aside", a.aside("REGULAR", "Spam"))
    check("Junk, Bulk Mail, Junk E-mail too, any case, spaces around", listOf("Junk", "BULK MAIL", " Junk E-mail ", "junk").all { a.aside("REGULAR", it) })
    check("under another folder, by its last part", a.aside("REGULAR", "INBOX/Spam") && a.aside("REGULAR", "[Gmail]/Spam"))
    check("in French, German, Japanese, Russian", listOf("Courrier indésirable", "Spamverdacht", "迷惑メール", "Спам").all { a.aside("REGULAR", it) })
    check("an accent written as two characters is the same word", a.spamName("Courrier inde\u0301sirable"))
    check("the person's own folder that only speaks of spam is not", !a.aside("REGULAR", "Spam reports from the choir") && !a.aside("REGULAR", "Not spam") && !a.aside("REGULAR", "Junkyard"))
    check("an ordinary folder and an archive are not", !a.aside("REGULAR", "Choir") && !a.aside("ARCHIVE", "Archive") && !a.aside("REGULAR", null) && !a.aside("REGULAR", ""))
    check("an inbox never is, whatever it is named", !a.aside("INBOX", "Spam") && !a.aside("INBOX", "Inbox"))
    check("spam, bin, drafts, sent and outbox by their kind, whatever their name", listOf("SPAM", "TRASH", "DRAFTS", "SENT", "OUTBOX").all { a.aside(it, "Anything") })
    // the same words as the computer's
    val js = File(args[0]).readText()
    val block = Regex("const SPAM_NAMES = new Set\\(\\[(.*?)\\]\\)", RegexOption.DOT_MATCHES_ALL).find(js)?.groupValues?.get(1).orEmpty()
    val theirs = Regex("\"([^\"]+)\"").findAll(block).map { it.groupValues[1] }.toSet()
    check("the words are the computer's, all of them (${theirs.size})", theirs.size > 20 && theirs == a.SPAM_NAMES, (theirs - a.SPAM_NAMES) + (a.SPAM_NAMES - theirs))

    // The colours
    val c = EumailAccountColours
    val amber = listOf(0xFFD4860A.toInt(), 0xFF8A5500.toInt()) // the family's, dark side and light
    val dark = 0xFF0D0A08.toInt(); val light = 0xFFEDE5D8.toInt(); val red = 0xFFCF4A35.toInt()
    check("eight colours, no two the same", c.PALETTE.size == 8 && c.PALETTE.toSet().size == 8)
    check("each far from the amber around the colour wheel (60 degrees or more)", c.PALETTE.all { p -> amber.all { apart(p, it) >= 60 } }, c.PALETTE.map { p -> amber.minOf { apart(p, it) }.toInt() })
    check("each far from the red of errors (35 degrees or more)", c.PALETTE.all { apart(it, red) >= 35 }, c.PALETTE.map { apart(it, red).toInt() })
    check("each 3 : 1 or more on the dark ground and on the light", c.PALETTE.all { contrast(it, dark) >= 3.0 && contrast(it, light) >= 3.0 }, c.PALETTE.map { "%.2f/%.2f".format(contrast(it, dark), contrast(it, light)) })
    check("neighbours in the list can be told apart (25 degrees or more)", c.PALETTE.zipWithNext().all { (x, y) -> apart(x, y) >= 25 }, c.PALETTE.zipWithNext().map { (x, y) -> apart(x, y).toInt() })
    check("upstream's amber, orange and deep orange read as amber; its red, teal and the default blue do not",
        c.LIKE_AMBER == setOf(0xFFFFB300.toInt(), 0xFFFB8C00.toInt(), 0xFFF4511E.toInt()))
    // What an install that already has accounts keeps
    val teal = c.PALETTE[0]; val blue = c.PALETTE[1]; val own = 0xFF123456.toInt(); val upstreamGreen = 0xFF388E3C.toInt()
    check("an amber account takes the first colour", c.moved(listOf(0xFFFFB300.toInt())) == listOf(teal), c.moved(listOf(0xFFFFB300.toInt())))
    check("two amber-like accounts take two different colours", c.moved(listOf(0xFFFFB300.toInt(), 0xFFFB8C00.toInt())) == listOf(teal, blue))
    check("a colour already worn is not given again while others are free", c.moved(listOf(teal, 0xFFF4511E.toInt())) == listOf(teal, blue))
    check("every other colour stays: the person's own, upstream's green, red, the default", c.moved(listOf(own, upstreamGreen, 0xFFE53935.toInt(), 0x0099CC)) == listOf(own, upstreamGreen, 0xFFE53935.toInt(), 0x0099CC))
    check("a colour kept without its alpha is known too", c.moved(listOf(0x00FFB300)) == listOf(teal))
    check("nothing to move, nothing moves; no accounts, no fault", c.moved(listOf(teal, blue)) == listOf(teal, blue) && c.moved(emptyList()).isEmpty())
    check("moved twice is moved once", c.moved(c.moved(listOf(0xFFFFB300.toInt(), own, 0xFFFB8C00.toInt()))) == c.moved(listOf(0xFFFFB300.toInt(), own, 0xFFFB8C00.toInt())))

    // a chosen colour is drawn where it can be seen; the figures are the computer's own (home_rules_test.mjs)
    fun hex(v: Int) = "#%06X".format(v and 0xFFFFFF)
    val gd = c.GROUND_DARK; val gl = c.GROUND_LIGHT
    check("a colour that stands out is drawn exactly as chosen", c.drawn(teal, gd) == teal && c.drawn(own, gl) == own && c.drawn(0x00123456, gl) == own)
    val onDark = listOf(0x123456 to "#46617B", 0x000000 to "#616161", 0x0D0A08 to "#5F5D5C", 0x200000 to "#705C5C", 0x001A00 to "#526352")
    check("too dark on the dark ground: drawn lighter, as the computer draws it", onDark.all { (v, want) -> hex(c.drawn(v, gd)) == want }, onDark.map { hex(c.drawn(it.first, gd)) })
    val onLight = listOf(0xFFF7C0 to "#858064", 0xFFFFFF to "#7F7F7F", 0xEDE5D8 to "#858079", 0xC8F0E0 to "#70867D")
    check("too light on the light ground: drawn darker, as the computer draws it", onLight.all { (v, want) -> hex(c.drawn(v, gl)) == want }, onLight.map { hex(c.drawn(it.first, gl)) })
    check("what is drawn can be seen (3 : 1 or more) and is no further off than it takes (under 3.6)",
        (onDark.map { c.contrast(c.drawn(it.first, gd), gd) } + onLight.map { c.contrast(c.drawn(it.first, gl), gl) }).all { it >= 3.0 && it < 3.6 })
    check("it stays the colour it was around the colour wheel", apart(c.drawn(own, gd), own) < 12, apart(c.drawn(own, gd), own))

    println(if (failed == 0) "PASSED $passed" else "FAILED $failed of ${passed + failed}")
    exitProcess(if (failed == 0) 0 else 1)
}
