package com.fsck.k9.backend.api

import com.fsck.k9.mail.Address

/** eumail (layer file; docs/EUMAIL.md §19): a mail as its headers say it, read from the server and kept nowhere. */
data class EumailHeader(
    val uid: String,
    val from: List<Address>,
    val to: List<Address>,
    val cc: List<Address>,
    val subject: String,
    val at: Long,
    val read: Boolean,
)
