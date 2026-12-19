package com.fsck.k9.mail

/**
 * eumail (layer file, laid by eumail/android/apply.py into mail/common; docs/EUMAIL.md §17): the plain facts
 * behind "Couldn't sign in to <account>" (EumailSignIn, EumailSignInNotice) and the line under a password field
 * (EumailAppPasswordHint). Plain Kotlin, no Android: checked on this computer by tests/signin_test.sh.
 */
object EumailSignInFacts {
    /** Providers that do not take the account's usual password from a mail app. */
    enum class Provider { GOOGLE, MICROSOFT, APP_PASSWORD }

    private val GOOGLE = listOf("gmail.com", "googlemail.com")
    private val MICROSOFT = listOf(
        "outlook.com", "hotmail.com", "live.com", "msn.com", "office365.com", "outlook.office365.com",
    )
    private val APP_PASSWORD = listOf(
        "yahoo.com", "ymail.com", "rocketmail.com", "aol.com", "icloud.com", "me.com", "mac.com", "fastmail.com",
    )

    /**
     * Which provider the server [host] (imap.gmail.com, smtp.mail.yahoo.com…) or, with no host known yet, the
     * [address]'s own domain belongs to; null for every other server (they take the password as it is).
     * A Google Workspace domain is known only by its host.
     */
    @JvmStatic
    fun provider(host: String?, address: String? = null): Provider? {
        val names = listOfNotNull(
            host?.trim()?.lowercase()?.takeIf { it.isNotEmpty() },
            address?.substringAfterLast('@', "")?.trim()?.lowercase()?.takeIf { it.isNotEmpty() },
        )
        fun of(list: List<String>) = names.any { name -> list.any { name == it || name.endsWith(".$it") } }
        return when {
            of(GOOGLE) -> Provider.GOOGLE
            of(MICROSOFT) -> Provider.MICROSOFT
            of(APP_PASSWORD) -> Provider.APP_PASSWORD
            else -> null
        }
    }

    /**
     * A SIGN-IN CODE (docs/EUMAIL.md §10.1): the id of a Google client, pasted in by someone who was given one or who
     * registered their own (type iOS, bundle id com.eumeter.eumail). No eumail anyone can download carries one, since
     * Google lets at most 100 accounts sign in through an unverified client. Found anywhere in what was pasted, so
     * the whole message it came in may be pasted; null when there is none, or more than one.
     */
    @JvmStatic
    fun googleCode(pasted: String?): String? =
        Regex("(?<![0-9a-z-])[0-9]{6,20}-[0-9a-z]{16,64}\\.apps\\.googleusercontent\\.com(?![0-9a-z-]|\\.[0-9a-z])")
            .findAll(pasted.orEmpty().lowercase()).map { it.value }.distinct().toList().singleOrNull()

    /** Where Google sends the person back for such a client: eumail's own app id, which its manifest answers. */
    const val GOOGLE_RETURN = "com.eumeter.eumail:/oauth2redirect"

    /** The code is kept on this phone, in these preferences. */
    const val CODE_PREFS = "eumail-signin-code"
    const val CODE_GOOGLE = "google"

    private const val MAX_WORDS = 220

    /**
     * The words to show for a failure: the server's own when it gave any ([fromServer]), else the innermost
     * cause's message, else its class name; one line, cut at [MAX_WORDS]. Never empty.
     */
    @JvmStatic
    fun words(fromServer: String?, failure: Throwable?): String {
        var cause = failure
        var steps = 0
        while (cause?.cause != null && cause.cause !== cause && steps < 12) {
            cause = cause.cause
            steps++
        }
        val raw = fromServer?.takeIf { it.isNotBlank() }
            ?: cause?.message?.takeIf { it.isNotBlank() }
            ?: failure?.message?.takeIf { it.isNotBlank() }
            ?: cause?.javaClass?.simpleName
            ?: "?"
        val line = raw.replace(Regex("\\s+"), " ").trim()
        return if (line.length > MAX_WORDS) line.take(MAX_WORDS - 1).trimEnd() + "…" else line
    }

    /** What is kept per account: the kind of trouble, when, and the words. */
    data class Record(val kind: String, val at: Long, val words: String?)

    const val KIND_AUTH = "AUTH" // the server refused the name or password
    const val KIND_MISSING = "MISSING" // nothing to sign in with (no password kept, or a provider sign-in never done)
    const val KIND_OTHER = "OTHER" // the folder list could not be fetched for another reason (no network, server down…)

    @JvmStatic
    fun encode(record: Record): String = "${record.kind}|${record.at}|${record.words.orEmpty()}"

    @JvmStatic
    fun decode(text: String?): Record? {
        val parts = text?.split('|', limit = 3) ?: return null
        if (parts.size != 3) return null
        val kind = parts[0].takeIf { it == KIND_AUTH || it == KIND_MISSING || it == KIND_OTHER } ?: return null
        val at = parts[1].toLongOrNull() ?: return null
        return Record(kind, at, parts[2].takeIf { it.isNotEmpty() })
    }
}
