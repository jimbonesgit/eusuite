import org.mozilla.fenix.translations.*

var failed = 0
fun <T> check(what: String, got: T, want: T) { if (got != want) { failed++; println("FAILED  $what: got $got, wanted $want") } else println("ok      $what") }

fun main() {
    val deEn = EuPair("de", "en")
    var disk = mapOf<String, EuKept>()
    var s = EuTranslateSites(disk) { disk = it }
    val de = EuPage("de", true); val en = EuPage("en", true); val fr = EuPage("fr", true); val blank = EuPage(null, false)
    val no = { _: String -> false }
    /** One document as Firefox tells of it: nothing known, then its language, then (if asked) the pair. */
    fun page(id: String, site: String?, url: String, p: EuPage, private: Boolean = false, never: (String) -> Boolean = no): EuPair? {
        s.fresh(id); s.fresh(id)
        val go = s.told(id, site, url, private, p, never)
        check("  said once ($url)", s.told(id, site, url, private, p, never), null)
        if (go != null) s.shown(id, url, go)
        return go
    }
    check("nothing asked, nothing done", page("a", "gasthof.de", "g/1", de), null)
    s.asked("a", "gasthof.de", "g/1", false, deEn)
    check("the site is kept", disk["gasthof.de"], EuKept("de", "en"))
    check("a link within the site", page("a", "gasthof.de", "g/2", de), deEn)
    check("a page that tells nothing", page("a", "gasthof.de", "g/3", blank), deEn)
    check("a page in another language of the site", page("a", "gasthof.de", "g/fr", fr), EuPair("fr", "en"))
    check("a page already in English", page("a", "gasthof.de", "g/en", en), null)
    page("a", "gasthof.de", "g/2", de)
    s.opened("b", "a")
    check("a tab opened behind, same site", page("b", "gasthof.de", "g/4", de), deEn)
    s.opened("c", "a")
    check("a tab opened behind, another site in German", page("c", "nachbar.de", "n/1", de), deEn)
    check("on from there", page("c", "dritter.de", "d/1", de), deEn)
    check("that site is not kept", "nachbar.de" in disk, false)
    s.wentBack("c")
    check("back to it", page("c", "nachbar.de", "n/1", de), deEn)
    s.addressed("c")
    check("an address typed is no link", page("c", "nachbar.de", "n/9", de), null)
    check("nor what follows it", page("c", "nachbar.de", "n/10", de), null)
    page("a", "gasthof.de", "g/2", de)
    check("a link to a French site", page("a", "voisin.fr", "v/1", fr), null)
    check("a new tab, typed, on the kept site", page("d", "gasthof.de", "g/5", de), deEn)
    check("never for this language", page("d", "gasthof.de", "g/6", de) { it == "de" }, null)
    check("not asked for twice means not settled either", s.settled("d"), false)
    page("d", "gasthof.de", "g/7", de); check("no offer while it is done", s.settled("d"), true)

    s = EuTranslateSites(disk) { disk = it }
    check("after a restart", page("e", "gasthof.de", "g/1", de), deEn)
    s.restored("e", "gasthof.de", "g/1", false)
    s.shown("e", "g/1", deEn) // a late word of the translation being taken back
    check("show original ends it", disk.isEmpty(), true)
    check("and the next page stays", page("e", "gasthof.de", "g/2", de), null)

    s.fresh("f"); s.told("f", "falsch.de", "f/1", false, en, no)
    s.asked("f", "falsch.de", "f/1", false, deEn)
    check("a site that names its language wrongly", page("f", "falsch.de", "f/2", en), deEn)

    s.asked("p", "geheim.de", "p/1", true, deEn)
    check("private: not written down", "geheim.de" in disk, false)
    check("private: goes on", page("p", "geheim.de", "p/2", de, private = true), deEn)
    check("private: not outside", page("q", "geheim.de", "p/3", de), null)
    s.closed(listOf("p")); s.forgetPrivate()
    check("private: gone when closed", page("p2", "geheim.de", "p/2", de, private = true), null)
    s.forgetAll()
    check("cleared with the history", disk.isEmpty(), true)
    check("a page that is no site", page("z", null, "about:home", de), null)
    println(if (failed == 0) "all passed" else "$failed FAILED"); if (failed > 0) kotlin.system.exitProcess(1)
}
