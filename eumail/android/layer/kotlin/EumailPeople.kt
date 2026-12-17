package com.fsck.k9.activity.compose

import app.k9mail.legacy.di.DI
import app.k9mail.legacy.mailstore.MessageListRepository
import app.k9mail.legacy.mailstore.MessageMapper
import com.fsck.k9.Preferences
import com.fsck.k9.mail.Address
import com.fsck.k9.view.RecipientSelectView.Recipient
import net.thunderbird.core.logging.legacy.Log

/**
 * eumail (layer file; docs/EUMAIL.md §13): the people you have exchanged mail with are suggested in To, Cc and Bcc, not only
 * those saved in the phone's contacts (Thunderbird's own). Read from the mail already on this phone, its Spam and Trash
 * left out; nothing is asked of a server and no permission is needed. Kept in memory ten minutes, never written down.
 * Called by RecipientLoader off the main thread.
 */
object EumailPeople {
    private const val NEWEST = 8000
    private const val KEPT_MS = 600_000L
    private var directory: EumailPeopleCore.Directory? = null
    private var readAt = 0L

    /** [recipients] (the contacts found for [query]) and the people of the mails, as one list, best first. */
    @JvmStatic
    fun add(query: String, recipients: MutableList<Recipient>, byAddress: MutableMap<String, Recipient>) {
        try {
            val contacts = recipients.associateBy { it.address.address.orEmpty().lowercase() }
            val found = directory().find(query, contacts.mapValues { it.value.address.personal.orEmpty() }.filterValues { it.isNotEmpty() })
            if (found.isEmpty()) return
            val first = found.map { (address, name) -> contacts[address] ?: Recipient(Address(address, name)) }
            val rest = recipients.filter { r -> first.none { it === r } }
            recipients.clear()
            recipients.addAll(first + rest)
            for (r in first) byAddress.getOrPut(r.address.address) { r }
        } catch (e: Exception) {
            Log.e(e, "eumail: people from the mails") // the contacts stay as they were found
        }
    }

    @Synchronized
    private fun directory(): EumailPeopleCore.Directory {
        directory?.takeIf { System.currentTimeMillis() - readAt < KEPT_MS }?.let { return it }
        val accounts = Preferences.getPreferences().getAccounts()
        val mine = accounts.flatMap { a -> a.identities.mapNotNull { it.email?.lowercase() } }.toSet()
        val made = EumailPeopleCore.Directory(mine)
        val repository = DI.get(MessageListRepository::class.java)
        for (account in accounts) {
            val left = listOfNotNull(account.spamFolderId, account.trashFolderId)
            val where = if (left.isEmpty()) "1" else "messages.folder_id NOT IN (${left.joinToString(",")})"
            repository.getMessages(account.uuid, where, emptyArray(), "messages.date DESC LIMIT $NEWEST", MessageMapper { m ->
                for (a in m.fromAddresses + m.toAddresses + m.ccAddresses) made.met(a.address, a.personal, m.messageDate)
            })
        }
        directory = made
        readAt = System.currentTimeMillis()
        return made
    }
}
