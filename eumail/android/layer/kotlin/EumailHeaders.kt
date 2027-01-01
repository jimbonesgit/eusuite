package com.fsck.k9.backend.imap

import com.fsck.k9.backend.api.BackendStorage
import com.fsck.k9.backend.api.EumailHeader
import com.fsck.k9.backend.api.EumailQuestion
import com.fsck.k9.backend.api.EumailRefused
import com.fsck.k9.mail.EumailTimes
import com.fsck.k9.mail.FetchProfile
import com.fsck.k9.mail.Message
import com.fsck.k9.mail.MessageDownloadState
import com.fsck.k9.mail.store.imap.EumailImapAsk
import com.fsck.k9.mail.store.imap.ImapFolder
import com.fsck.k9.mail.store.imap.ImapMessage
import com.fsck.k9.mail.store.imap.ImapStore
import com.fsck.k9.mail.store.imap.OpenMode
import kotlinx.coroutines.runBlocking
import net.thunderbird.core.common.exception.MessagingException
import net.thunderbird.core.common.mail.Flag

/**
 * eumail (layer file; docs/EUMAIL.md §20, §27): the headers of a folder's newest mails, or of the mails the SERVER finds
 * for some words. The phone itself holds the newest 25 mails of a folder, so who you write to and what you search for is
 * mostly not on it. Read only: the folder is opened to look, nothing is marked read.
 */
internal object EumailHeaders {
    /** The newest [newest] mails, oldest first (the people of the mails are learnt from them). */
    fun read(store: ImapStore, folderServerId: String, newest: Int): List<EumailHeader> = opened(store, folderServerId) { folder ->
        val count = folder.messageCount
        if (count < 1) emptyList() else fetched(folder, folder.getMessages(maxOf(1, count - newest + 1), count, null, null))
    }

    /**
     * Every mail of the folder that answers [question], newest first. Their headers are handed to [got] in pieces, the
     * newest at once, until [most] are read; the numbers of the rest come back. [text]: look in the mails' texts too, which
     * many servers do slowly, so it is asked on its own; nothing is asked where the first question covered it.
     */
    fun find(
        store: ImapStore, folderServerId: String, question: EumailQuestion, text: Boolean, most: Int, had: Set<String>,
        live: () -> Boolean, got: (List<EumailHeader>) -> Unit,
    ): List<String> = opened(store, folderServerId) { folder ->
        val numbers = (EumailTimes.timed("the server searched", { n: List<Long>? -> if (n == null) " (covered already)" else ", ${n.size} found" }) { EumailImapAsk.find(folder, question.each, question.isAddress, question.addresses, text) } ?: return@opened emptyList()).map { it.toString() }.filter { it !in had }
        if (numbers.isEmpty() || !live()) return@opened emptyList()
        // the newest numbers first, at once; a folder that took in older mail has them out of order, so the rest goes by date
        val first = numbers.take(FIRST)
        got(fetched(folder, first.map(folder::getMessage)))
        val rest = numbers.drop(FIRST)
        if (rest.isEmpty() || !live()) return@opened rest
        val ordered = EumailTimes.timed("dates of ${rest.size} read") { EumailImapAsk.newestFirst(folder, rest.map { it.toLong() }).map { it.toString() } }
        read(folder, ordered.take(most - FIRST), live, got)
        ordered.drop(most - FIRST)
    }

    /** The headers of [uids], in pieces as they come. */
    fun read(store: ImapStore, folderServerId: String, uids: List<String>, live: () -> Boolean, got: (List<EumailHeader>) -> Unit) =
        opened(store, folderServerId) { read(it, uids, live, got) }

    private fun read(folder: ImapFolder, uids: List<String>, live: () -> Boolean, got: (List<EumailHeader>) -> Unit) {
        for (piece in uids.chunked(PIECE)) { if (!live()) return; got(fetched(folder, piece.map(folder::getMessage))) }
    }

    /** Puts [uids] on the phone as a folder's own list has them (no text), so that they can be selected, moved and deleted. */
    fun keep(store: ImapStore, storage: BackendStorage, folderServerId: String, uids: List<String>) = opened(store, folderServerId) { folder ->
        val to = storage.getFolder(folderServerId)
        for (piece in uids.chunked(PIECE)) {
            val mails = piece.map(folder::getMessage)
            fetched(folder, mails)
            runBlocking {
                folder.fetch(mails, FetchProfile().apply { add(FetchProfile.Item.STRUCTURE) }, null, 0)
                for (m in mails) if (!to.isMessagePresent(m.uid)) to.saveMessage(m, MessageDownloadState.ENVELOPE)
            }
        }
    }

    private fun <T> opened(store: ImapStore, folderServerId: String, use: (ImapFolder) -> T): T {
        val folder = store.getFolder(folderServerId)
        try {
            EumailTimes.timed("folder opened", { ", ${folder.messageCount} mails" }) { folder.open(OpenMode.READ_ONLY) }
            return use(folder)
        } catch (e: MessagingException) {
            throw if (EumailImapAsk.refused(e)) EumailRefused(e) else e
        } finally {
            folder.close()
        }
    }

    private fun fetched(folder: ImapFolder, mails: List<ImapMessage>): List<EumailHeader> {
        if (mails.isEmpty()) return emptyList()
        val profile = FetchProfile().apply { add(FetchProfile.Item.FLAGS); add(FetchProfile.Item.ENVELOPE) }
        EumailTimes.timed("headers of ${mails.size} read") { runBlocking { folder.fetch(mails, profile, null, 0) } }
        return mails.mapNotNull { m ->
            runCatching {
                EumailHeader(
                    m.uid,
                    m.from.orEmpty().toList(),
                    m.getRecipients(Message.RecipientType.TO).orEmpty().toList(),
                    m.getRecipients(Message.RecipientType.CC).orEmpty().toList(),
                    m.subject.orEmpty(),
                    (m.sentDate ?: m.internalDate)?.time ?: 0L,
                    m.isSet(Flag.SEEN),
                    m.size,
                )
            }.getOrNull() // one broken mail does not lose the others
        }
    }

    private const val FIRST = 25
    private const val PIECE = 100
}
