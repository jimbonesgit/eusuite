package org.mozilla.fenix.settings.logins

/**
 * eubrowser (layer file, laid by eubrowser/android/apply.py): WHO KEEPS THE PASSWORDS ON THE PHONE, as a rule on
 * plain values (tests/own_logins_test.sh runs it on the computer).
 *
 * Jim, 2026-12-14: "when eusafe is being used, we dont need eubrowsers own password manager … they conflict, ofc
 * not all users will be eusafe users". 2026-12-23, on his phone: a password "not in eusafe" was filled in by itself
 * and Firefox's own suggestions sat in the way, with eusafe set up.
 *
 *  - The person's own choice (the switch on Settings › Passwords) wins, whatever it is, for good.
 *  - Without one: Firefox's own saving, filling, suggestions and password generation are OFF where eusafe is the
 *    service the phone fills with (Android's "Autofill service"), and as Firefox ships them everywhere else.
 * The choice is a setting of ours, which no eubrowser before this one wrote: so on an update nobody is taken to have
 * chosen "on" only because Firefox's own switches stood at their defaults.
 */
object EubrowserOwnLoginsRule {
    const val EUSAFE = "com.eumeter.keys"

    /** [choice]: what the person set (null: never). [filler]: the app id of the phone's autofill service (null: none, or not told). */
    fun on(choice: Boolean?, filler: String?): Boolean = choice ?: (filler != EUSAFE)

    /** One line of the file Firefox's own export writes, which eusafe's "Bring in passwords" reads. */
    fun line(values: List<String>): String = values.joinToString(",") { "\"" + it.replace("\"", "\"\"") + "\"" }

    /**
     * The store gave every password it holds: what it counted ([counted]; the count fails aloud when the store does)
     * against what it listed ([listed]; the list answers "none" when the store fails, without a word). A failing
     * store used to read as "nothing kept", and an export then wrote a file with a heading only and said
     * "0 passwords written" (2026-12-24).
     */
    fun whole(counted: Long, listed: Int): Boolean = counted == listed.toLong()

    val HEADER = listOf("url", "username", "password", "httpRealm", "formActionOrigin", "guid", "timeCreated", "timeLastUsed", "timePasswordChanged")
}
