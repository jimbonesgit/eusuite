import com.fsck.k9.mail.EumailTimes
import java.io.File

private var bad = 0
private fun check(what: String, ok: Boolean) { println((if (ok) "  ok    " else "  FAIL  ") + what); if (!ok) bad++ }

/** The page of times (docs/EUMAIL.md §29): what it keeps, and that a failure's own words never reach it. */
fun main() {
    val f = File.createTempFile("times", ".txt").apply { writeText("2026/12/31 10:00:00  Search: an earlier one") }
    EumailTimes.keepIn(f)
    var place = "Wi-Fi, eumail in front"
    EumailTimes.state = { place }
    val run = EumailTimes.begin("Search: 1 words, 4 letters")
    EumailTimes.step("no run on this thread") // dropped
    EumailTimes.on(run, "account 2, folder 1") {
        EumailTimes.timed("the server searched", { n: Int -> ", $n found" }) { Thread.sleep(60); 12 }
        place = "mobile data, eumail behind"
        EumailTimes.step("a short one", 3)
        runCatching { EumailTimes.timed("connected") { throw java.net.UnknownHostException("imap.private.invalid") } }
    }
    val t = EumailTimes.text()
    check("a step is kept with its account and its time", Regex("account 2, folder 1: the server searched, 12 found: 0\\.\\d\\d s").containsMatchIn(t))
    check("a failure is kept by its kind, not its words", "connected FAILED (UnknownHostException)" in t && "private" !in t)
    check("what took no time is left out", "a short one" !in t)
    check("another network is said once", "Wi-Fi, eumail in front" in t && t.split("now mobile data, eumail behind").size == 2)
    check("a step of no run is nowhere", "no run" !in t)
    check("the earlier ones come after", t.indexOf("an earlier one") > t.indexOf("12 found"))
    Thread.sleep(2600)
    check("it is in the file", f.readText() == EumailTimes.text())
    repeat(30) { EumailTimes.begin("Search: number $it").say("x") }
    check("the last 24 are kept", EumailTimes.text().split("\n\n").size == 24 && "number 29" in EumailTimes.text().substringBefore("\n"))
    EumailTimes.begin("long").let { l -> repeat(900) { l.say("word ".repeat(100)) } }
    check("never more than the clipboard takes", EumailTimes.text().length <= 150_000)
    val typed = EumailTimes.begin("typed on"); EumailTimes.forget(typed)
    check("a search typed over is forgotten", "typed on" !in EumailTimes.text())
    f.delete()
    println(if (bad == 0) "PASSED" else "$bad FAILED"); System.exit(if (bad == 0) 0 else 1)
}
