import org.mozilla.fenix.home.eubrowser.EubrowserNewTabRule as R

// eubrowser: a new tab left in front is what comes back (layer/home/EubrowserNewTabRule.kt). Run by new_tab_test.sh.
fun check(what: String, ok: Boolean) { if (!ok) { System.err.println("FAILED: $what"); kotlin.system.exitProcess(1) } }

fun main() {
    check("the new tab page was in front last: it comes back", R.onNewTabPage(lastHome = 200, lastPage = 100, firefoxSays = false))
    check("a page was in front last: the page comes back", !R.onNewTabPage(lastHome = 100, lastPage = 200, firefoxSays = false))
    check("never used: as Firefox says", !R.onNewTabPage(0, 0, false) && R.onNewTabPage(0, 0, true))
    check("Firefox's own setting (always, or after four hours) still holds", R.onNewTabPage(lastHome = 100, lastPage = 200, firefoxSays = true))
    println("new tab rule: 4 checks passed")
}
