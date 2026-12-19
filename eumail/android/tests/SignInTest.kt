// eumail: checks of layer/kotlin/EumailSignInFacts.kt (run by signin_test.sh). Plain Kotlin, nothing asked of any server.
import com.fsck.k9.mail.EumailSignInFacts
import com.fsck.k9.mail.EumailSignInFacts.Provider
import kotlin.system.exitProcess

private var failed = 0
private var passed = 0
private fun check(name: String, ok: Boolean) {
    if (ok) passed++ else failed++
    println((if (ok) "  ok    " else "  FAIL  ") + name)
}

fun main() {
    val f = EumailSignInFacts
    // Which servers do not take the usual password
    check("imap.gmail.com is Google's", f.provider("imap.gmail.com") == Provider.GOOGLE)
    check("smtp.gmail.com is Google's", f.provider("smtp.gmail.com", null) == Provider.GOOGLE)
    check("a Workspace domain is Google's by its host", f.provider("imap.gmail.com", "ann@example.org") == Provider.GOOGLE)
    check("a gmail address with no host yet", f.provider(null, "ann@gmail.com") == Provider.GOOGLE)
    check("googlemail.com too, any case", f.provider(null, "Ann@GoogleMail.com") == Provider.GOOGLE)
    check("notgmail.com is not Google's", f.provider("imap.notgmail.com", "ann@notgmail.com") == null)
    check("gmail.com.example.org is not Google's", f.provider("gmail.com.example.org") == null)
    check("outlook.office365.com is Microsoft's", f.provider("outlook.office365.com") == Provider.MICROSOFT)
    check("a hotmail address", f.provider("", "bob@hotmail.com") == Provider.MICROSOFT)
    check("imap.mail.yahoo.com wants an app password", f.provider("imap.mail.yahoo.com") == Provider.APP_PASSWORD)
    check("imap.mail.me.com (iCloud) wants an app password", f.provider("imap.mail.me.com") == Provider.APP_PASSWORD)
    check("any other server: nothing said", f.provider("mail.example.org", "ann@example.org") == null)
    check("nothing known: nothing said", f.provider(null, null) == null && f.provider("", "") == null)
    check("an address without @ is no domain", f.provider(null, "gmail.com") == null)

    // A sign-in code
    val id = "123456789012-abcdefghij0123456789klmnopqrstuv.apps.googleusercontent.com"
    check("a code as it is", f.googleCode(id) == id)
    check("inside a message, with spaces and a full stop", f.googleCode("Here is your code:\n  $id.\nEnjoy") == id)
    check("the same code twice is one", f.googleCode("$id $id") == id)
    check("two codes are none", f.googleCode("$id 9$id") == null)
    check("nothing, or something else", f.googleCode(null) == null && f.googleCode("abcd efgh ijkl mnop") == null)
    check("another site's address is none", f.googleCode("$id.example.org") == null && f.googleCode("x$id") == null)

    // The words shown
    check("the server's own words win",
        f.words("[ALERT] Application-specific password required", RuntimeException("Command failed")) ==
            "[ALERT] Application-specific password required")
    check("else the innermost cause",
        f.words(null, RuntimeException("outer", IllegalStateException("Unable to resolve host imap.example.org"))) ==
            "Unable to resolve host imap.example.org")
    check("else the outer message", f.words(" ", RuntimeException("outer", RuntimeException())) == "outer")
    check("else the kind of failure", f.words(null, java.net.SocketTimeoutException()) == "SocketTimeoutException")
    check("nothing at all is still something", f.words(null, null) == "?")
    check("one line", f.words("NO [AUTHENTICATIONFAILED]\r\n  Invalid credentials\t(Failure)", null) ==
        "NO [AUTHENTICATIONFAILED] Invalid credentials (Failure)")
    val long = f.words("x".repeat(500), null)
    check("cut at 220 with an ellipsis", long.length == 220 && long.endsWith("…"))

    // What is kept
    val kept = EumailSignInFacts.Record(f.KIND_AUTH, 1765200000000L, "Invalid credentials | really (Failure)")
    check("kept and read back, a | in the words too", f.decode(f.encode(kept)) == kept)
    val bare = EumailSignInFacts.Record(f.KIND_MISSING, 5L, null)
    check("kept without words", f.decode(f.encode(bare)) == bare)
    check("nothing kept reads as nothing", f.decode(null) == null && f.decode("") == null)
    check("a damaged note reads as nothing", f.decode("AUTH|soon|x") == null && f.decode("WHAT|1|x") == null && f.decode("AUTH|1") == null)

    println("$passed passed, $failed failed")
    if (failed > 0) exitProcess(1)
}
