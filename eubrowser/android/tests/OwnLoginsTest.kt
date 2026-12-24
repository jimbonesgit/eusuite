import org.mozilla.fenix.settings.logins.EubrowserOwnLoginsRule as R

// eubrowser: who keeps the passwords on the phone (layer/logins/EubrowserOwnLoginsRule.kt). Run by own_logins_test.sh.
fun check(what: String, ok: Boolean) { if (!ok) { System.err.println("FAILED: $what"); kotlin.system.exitProcess(1) } }

fun main() {
    // nobody chose: off exactly where eusafe is the phone's autofill service
    check("eusafe fills, never chosen: off", !R.on(null, "com.eumeter.keys"))
    check("no autofill service, never chosen: as Firefox ships it", R.on(null, null))
    check("another manager fills, never chosen: as Firefox ships it", R.on(null, "com.example.manager"))
    check("a look-alike id is not eusafe", R.on(null, "com.eumeter.keys.evil") && R.on(null, "com.eumeter.key"))
    // the person's own choice wins both ways, whoever fills
    check("chosen on stays on beside eusafe", R.on(true, "com.eumeter.keys"))
    check("chosen off stays off without eusafe", !R.on(false, null))
    // the export is the file eusafe's 'Bring in passwords' knows as Firefox's
    check("the store gave all it holds", R.whole(3, 3) && R.whole(0, 0))
    check("a list shorter than the count is a failing store, not an empty one", !R.whole(3, 0) && !R.whole(2, 3))
    check("header", R.line(R.HEADER) == "\"url\",\"username\",\"password\",\"httpRealm\",\"formActionOrigin\",\"guid\",\"timeCreated\",\"timeLastUsed\",\"timePasswordChanged\"")
    check("quotes are doubled, commas and line breaks stay inside", R.line(listOf("a\"b", "c,d", "e\nf")) == "\"a\"\"b\",\"c,d\",\"e\nf\"")
    println("own logins rule: 10 checks passed")
}
