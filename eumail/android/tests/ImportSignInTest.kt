// Stand-ins for what EumailImportSignIn.kt reads of the app; ValidatedSettings.kt is upstream's own file.
package com.fsck.k9.preferences

object ServerSettingsDescriptions { const val AUTHENTICATION_TYPE = "authenticationType"; const val HOST = "host"; const val PASSWORD = "password" }

private var bad = 0
private fun check(name: String, ok: Boolean) { println((if (ok) "  ok    " else "  FAIL  ") + name); if (!ok) bad++ }

private fun account(host: String, auth: String, password: String?): ValidatedSettings.Account {
    fun server(h: String) = ValidatedSettings.Server("imap", mapOf("host" to h, "authenticationType" to auth, "password" to password, "port" to 993, "username" to "me"), mapOf("x" to "y"))
    return ValidatedSettings.Account("u", "n", server("imap.$host"), server("smtp.$host"), emptyMap(), emptyList(), emptyList())
}

fun main() {
    val none: (String) -> Boolean = { false }
    val google = EumailImportSignIn.usable(account("gmail.com", "XOAUTH2", null), none)
    check("Gmail, no sign-in code: both servers ask for a password", listOf(google.incoming, google.outgoing).all { it.settings["authenticationType"] == "PLAIN" && it.settings["password"] == null })
    check("the rest of the server is kept", google.incoming.settings["port"] == 993 && google.incoming.settings["username"] == "me" && google.incoming.extras == mapOf("x" to "y"))
    val code = account("gmail.com", "XOAUTH2", null)
    check("Gmail, a sign-in code kept: Google's page, unchanged", EumailImportSignIn.usable(code) { it.endsWith("gmail.com") } == code)
    val plain = account("example.org", "PLAIN", "secret")
    check("an account with its password: unchanged", EumailImportSignIn.usable(plain, none) == plain)
    println(if (bad == 0) "import: passed" else "import: $bad FAILED"); if (bad > 0) kotlin.system.exitProcess(1)
}
