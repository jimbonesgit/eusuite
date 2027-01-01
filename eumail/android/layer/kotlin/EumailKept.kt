package com.fsck.k9.backend.api

import java.util.concurrent.ConcurrentHashMap

/**
 * eumail (layer file; docs/EUMAIL.md §27): mails put on the phone by a search. Checking a folder takes every mail off the phone
 * that is older than its newest few, so a mail just found and opened went away under the reader; these stay until the
 * search is over (ImapSync, one line).
 */
object EumailKept {
    private val mails = ConcurrentHashMap.newKeySet<String>()
    fun hold(account: String, folder: String, uids: Collection<String>) { for (u in uids) mails += "$account|$folder|$u" }
    fun held(account: String, folder: String, uid: String) = "$account|$folder|$uid" in mails
    fun clear() = mails.clear()
}
