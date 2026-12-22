// eumail: checks the phone's "the quote at a mail's end starts closed" (layer/kotlin/EumailQuoteFoldCore.kt) on this
// computer, against the same made-up mails as the computer's test (eumail/desktop/tests/quotes): each mail goes
// through upstream's OWN steps first (plain text → EmailTextToHtml, then the sanitiser, HtmlProcessor), exactly
// what the message view is handed, then through the fold. What a person would see closed is the page's text
// without the pieces that carry the attribute; open, all of it. Run by quotes_test.sh.
import app.k9mail.html.cleaner.HtmlHeadProvider
import app.k9mail.html.cleaner.HtmlProcessor
import com.fsck.k9.message.html.EmailTextToHtml
import com.fsck.k9.message.html.EumailQuoteFoldCore
import java.io.File
import org.jsoup.Jsoup
import kotlin.system.exitProcess

var failed = 0
fun check(name: String, ok: Boolean, got: Any? = null) {
    println((if (ok) "ok   " else "FAIL ") + name + (if (ok) "" else "   got: $got"))
    if (!ok) failed++
}
fun flat(s: String) = s.replace(Regex("[\\s\\u00a0]+"), " ").trim()

fun main(args: Array<String>) {
    val dir = File(args[0])
    val words = EumailQuoteFoldCore.Words("Show quoted text", "Hide quoted text", "Show forwarded mail", "Hide forwarded mail")
    val processor = HtmlProcessor(setOf("eu-root", "eu-main"), object : HtmlHeadProvider { override val headHtml = "<meta name=\"viewport\" content=\"width=device-width\"/>" })
    val cases = dir.listFiles { f -> f.name.endsWith(".expect") }!!.sortedBy { it.name }
    check("the made-up mails are there", cases.size >= 20, cases.size)
    for (expect in cases) {
        val name = expect.name.removeSuffix(".expect")
        val body = dir.listFiles { f -> f.name.startsWith("$name.") && !f.name.endsWith(".expect") }!!.single()
        val want = expect.readLines().filter { it.contains(": ") }.map { it.substringBefore(": ") to it.substringAfter(": ") }
        val fold = want.first { it.first == "fold" }.second == "yes"
        val label = want.firstOrNull { it.first == "label" }?.second
        val shown = want.filter { it.first == "shown" }.map { flat(it.second) }
        val hidden = want.filter { it.first == "hidden" }.map { flat(it.second) }
        val raw = body.readText().replace("@REMOTE@", "http://127.0.0.1:9/pixel.png")
        // (format=flowed: upstream joins soft line ends before this; these mails have none, their lines only end in a space)
        val page = if (body.extension == "html") processor.processForDisplay(raw)
        else processor.processForDisplay(EmailTextToHtml.convert(raw.lines().joinToString("\n") { if (body.extension == "flowed") it.trimEnd() else it }))
        val out = EumailQuoteFoldCore.fold(page, words)
        val doc = Jsoup.parse(out)
        val open = flat(doc.body().text())
        val closedDoc = Jsoup.parse(out); closedDoc.select("[eumail-quoted]").remove(); closedDoc.select(".eumail-hide").remove()
        val closed = flat(closedDoc.body().text())
        if (!fold) {
            check("$name: left whole, no control", out === page && shown.all { it in open }, closed)
            continue
        }
        val startsOpen = want.any { it.first == "starts" && it.second == "open" }
        val show = if (label == "forward") words.showForward else words.showQuote
        val boxes = doc.select("input.eumail-quote-box#${EumailQuoteFoldCore.BOX}")
        val labels = doc.select("label.eumail-quote-toggle[for=${EumailQuoteFoldCore.BOX}]")
        check("$name: one control, “$show”, " + (if (startsOpen) "ticked: a forward under a note starts open" else "unticked: it starts closed"),
            boxes.size == 1 && boxes[0].hasAttr("checked") == startsOpen && labels.size == 1 && labels[0].selectFirst(".eumail-show")?.text() == show
            && boxes[0].nextElementSibling() === labels[0], out.takeLast(600))
        check("$name: closed, the writer's own words stay and the quote is away", shown.all { it in closed } && hidden.none { it in closed }, closed)
        check("$name: open, all of it is there", (shown + hidden).all { it in open }, open)
        check("$name: the control stands before the first closed piece, outside it", labels.isNotEmpty() && labels[0].parents().none { it.hasAttr("eumail-quoted") }
            && doc.select("[eumail-quoted]").first()?.previousElementSibling() === labels[0], null)
        check("$name: the style is in the head, once, and nothing is fetched or run for it", doc.head().select("style").count { it.data().contains("eumail-quoted") } == 1
            && doc.select("script").isEmpty(), null)
        // nothing of the mail went: every word of the page before is in the page after
        check("$name: no word of the mail is lost", flat(Jsoup.parse(page).body().text()).split(" ").all { it in open }, null)
        check("$name: a second pass changes nothing more", Jsoup.parse(EumailQuoteFoldCore.fold(out, words)).select("input.eumail-quote-box").size == 1, null)
    }
    // remote pictures: the fold adds no address and takes none away
    val tracker = processor.processForDisplay(File(dir, "tracker_after.html").readText().replace("@REMOTE@", "http://127.0.0.1:9/pixel.png"))
    val srcs = { h: String -> Jsoup.parse(h).select("[src], [href], [background]").map { it.attr("src") + it.attr("href") + it.attr("background") } }
    check("the fold adds no address to fetch and takes none away", srcs(tracker) == srcs(EumailQuoteFoldCore.fold(tracker, words)), srcs(EumailQuoteFoldCore.fold(tracker, words)))
    check("a status line (no mail) is left as it is", EumailQuoteFoldCore.fold("<html><head></head><body><div style=\"text-align:center; color: grey;\">No text</div></body></html>", words).contains("eumail-quote").not())
    check("the words are put in as text, never as markup", EumailQuoteFoldCore.fold(processor.processForDisplay(File(dir, "gmail_reply.html").readText()),
        EumailQuoteFoldCore.Words("<b>x</b>", "y", "z", "w")).contains("&lt;b&gt;x&lt;/b&gt;"))
    println(if (failed == 0) "PASSED" else "FAILED: $failed")
    exitProcess(if (failed == 0) 0 else 1)
}
