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

    // the same table as eumail/desktop/tests/home_rules_test.mjs: the phone and the computer give the same colour to the same address
    val same = listOf(
        "mira@harbour.invalid" to 0xFFA855BC.toInt(),
        "Tomas@Orchard.invalid" to 0xFF2E8F82.toInt(),
        "ana@lantern.invalid" to 0xFF4F8F2B.toInt(),
        "quay@tide.invalid" to 0xFF4F8F2B.toInt(),
        "gull@pier.invalid" to 0xFF4A7DD6.toInt(),
        "kelp@reef.invalid" to 0xFFA855BC.toInt(),
    )
    check("a new account takes the colour its address gives, the same as on the computer", same.all { (a, col) -> c.of(a) == col } && c.of("  MIRA@harbour.invalid ") == c.of("mira@harbour.invalid"), same.map { "%06X".format(c.of(it.first) and 0xFFFFFF) })

    println(if (failed == 0) "PASSED $passed" else "FAILED $failed of ${passed + failed}")
    exitProcess(if (failed == 0) 0 else 1)
}
