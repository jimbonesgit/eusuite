package com.fsck.k9.backend.api

import com.fsck.k9.mail.Address

/** eumail (layer file; docs/EUMAIL.md §20, §27): a mail as its headers say it, read from the server and kept nowhere. */
data class EumailHeader(
    val uid: String,
    val from: List<Address>,
    val to: List<Address>,
    val cc: List<Address>,
    val subject: String,
    val at: Long,
    val read: Boolean,
    /** The whole mail's size in bytes, 0 where the server did not say. */
    val size: Long = 0L,
)

/** What a server is asked for: [words] as typed, and the [addresses] known to go by them. */
class EumailQuestion(val words: String, val addresses: List<String> = emptyList()) {
    /** One whole address: every mail from it or to it, and nothing that only mentions it. */
    val isAddress: Boolean = ADDRESS.matches(words.trim())
    val each: List<String> = words.trim().split(SPACES).filter { it.isNotEmpty() }

    private companion object {
        val ADDRESS = Regex("[^\\s@\"]+@[^\\s@\"]+\\.[^\\s@\"]+")
        val SPACES = Regex("\\s+")
    }
}

/** The server answered, and said no: to this folder or this question, not to the account. [busy]: not now (one line too many, as Gmail says it). */
class EumailRefused(cause: Throwable, val busy: Boolean = false) : RuntimeException(cause)
