import org.mozilla.fenix.components.menu.compose.EubrowserArchive

var failed = 0
fun <T> check(what: String, got: T, want: T) { if (got != want) { failed++; println("FAILED  $what: got $got, wanted $want") } else println("ok      $what") }

fun main() {
    val w = "https://web.archive.org/web/2/"
    val a = EubrowserArchive::address
    check("an https page, as it is", a("https://example.org/a/b?c=d&e=f#g"), w + "https://example.org/a/b?c=d&e=f#g")
    check("an http page", a("http://example.org/"), w + "http://example.org/")
    check("no path", a("https://example.org"), w + "https://example.org")
    check("a port", a("http://example.org:8080/x"), w + "http://example.org:8080/x")
    check("a name and password are not sent along", a("https://jim:made-up-word@example.org/x"), w + "https://example.org/x")
    check("nor a name alone", a("https://jim@example.org/x?mail=a@b"), w + "https://example.org/x?mail=a@b")
    check("an @ later in the address is the page's own", a("https://example.org/@jim"), w + "https://example.org/@jim")
    check("capitals in the scheme", a("HTTPS://Example.org/A"), w + "https://Example.org/A")
    for (no in listOf("about:config", "about:reader?url=https://example.org/", "file:///sdcard/made/up.html", "data:text/html,hello",
        "javascript:alert(1)", "", "   ", "moz-extension://abc/page.html", "view-source:https://example.org/", "content://media/1",
        "https://", "https:///x", "https://jim@/x", "https://:80/x", "ftp://example.org/", "example.org", "https://exa mple.org/", "https://example.org/a\nb"))
        check("not a web page: '${no.take(40)}'", a(no), null)
    check("nothing", a(null), null)
    check("too long", a("https://example.org/" + "a".repeat(9000)), null)
    println(if (failed == 0) "PASS" else "FAILED: $failed")
    if (failed != 0) kotlin.system.exitProcess(1)
}
