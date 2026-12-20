package com.fsck.k9.backend.imap

import com.fsck.k9.backend.api.EumailHeader
import com.fsck.k9.mail.FetchProfile
import com.fsck.k9.mail.Message
import com.fsck.k9.mail.store.imap.ImapStore
import com.fsck.k9.mail.store.imap.OpenMode
import kotlinx.coroutines.runBlocking
import net.thunderbird.core.common.mail.Flag

/**
 * eumail (layer file; docs/EUMAIL.md §19): the headers of a folder's newest mails, or of the mails the SERVER finds for
 * some words. The phone itself holds the newest 25 mails of a folder, so who you write to and what you search for is
 * mostly not on it. Read only: the folder is opened to look, nothing is marked read, nothing is stored.
 */
internal object EumailHeaders {
    fun read(store: ImapStore, folderServerId: String, query: String?, newest: Int): List<EumailHeader> {
        val folder = store.getFolder(folderServerId)
        try {
            folder.open(OpenMode.READ_ONLY)
            val found = if (query == null) {
                val count = folder.messageCount
                if (count < 1) emptyList() else folder.getMessages(maxOf(1, count - newest + 1), count, null, null)
            } else {
                folder.search(query, null, null, true).sortedByDescending { it.uid.toLongOrNull() ?: 0L }.take(newest)
            }
            if (found.isEmpty()) return emptyList()
            val profile = FetchProfile().apply { add(FetchProfile.Item.FLAGS); add(FetchProfile.Item.ENVELOPE) }
            runBlocking { folder.fetch(found, profile, null, 0) }
            return found.mapNotNull { m ->
                runCatching {
                    EumailHeader(
                        m.uid,
                        m.from.orEmpty().toList(),
                        m.getRecipients(Message.RecipientType.TO).orEmpty().toList(),
                        m.getRecipients(Message.RecipientType.CC).orEmpty().toList(),
                        m.subject.orEmpty(),
                        (m.sentDate ?: m.internalDate)?.time ?: 0L,
                        m.isSet(Flag.SEEN),
                    )
                }.getOrNull() // one broken mail does not lose the others
            }
        } finally {
            folder.close()
        }
    }
}
