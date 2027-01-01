package com.fsck.k9.backend.imap

import com.fsck.k9.backend.api.BackendStorage
import com.fsck.k9.backend.api.EumailHeader
import com.fsck.k9.backend.api.EumailQuestion
import com.fsck.k9.backend.api.EumailRefused
import com.fsck.k9.mail.EumailPatience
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
     * Every mail of the folder that answers [question]: the headers of the newest few are handed to [got], the numbers of
     * the rest come back, for [read] once every folder has shown its newest. [text]: look in the mails' texts too, which
     * many servers do slowly, so it is asked on its own; nothing is asked where the first question covered it.
     */
    fun find(
        store: ImapStore, folderServerId: String, question: EumailQuestion, text: Boolean, had: Set<String>,
        live: () -> Boolean, got: (List<EumailHeader>) -> Unit,
    ): List<String> = opened(store, folderServerId) { folder ->
        EumailImapAsk.wait(folder, if (text) TEXTS_MS else SEARCH_MS)
        val numbers = (EumailTimes.timed("the server searched", { n: List<Long>? -> if (n == null) " (covered already)" else ", ${n.size} found" }) { EumailImapAsk.find(folder, question.each, question.isAddress, question.addresses, text) } ?: return@opened emptyList()).map { it.toString() }.filter { it !in had }
        if (numbers.isEmpty() || !live()) return@opened emptyList()
        EumailImapAsk.wait(folder, READ_MS)
        // the newest numbers, at once; a folder that took in older mail has them out of order, so the rest goes by date
        got(fetched(folder, numbers.take(FIRST).map(folder::getMessage)))
        numbers.drop(FIRST)
    }

    /** The headers of the first [most] of [uids], in pieces as they come; what is left comes back. [dated]: by date first. */
    fun read(
        store: ImapStore, folderServerId: String, uids: List<String>, most: Int, dated: Boolean,
        live: () -> Boolean, got: (List<EumailHeader>) -> Unit,
    ): List<String> = opened(store, folderServerId) { folder ->
        val ordered = if (!dated) uids else EumailTimes.timed("dates of ${uids.size} read") { EumailImapAsk.newestFirst(folder, uids.map { it.toLong() }).map { it.toString() } }
        for (piece in ordered.take(most).chunked(PIECE)) { if (!live()) break; got(fetched(folder, piece.map(folder::getMessage))) }
        ordered.drop(most)
    }

    /** One mail whole on the phone, text and all. */
    fun whole(store: ImapStore, storage: BackendStorage, folderServerId: String, uid: String) = opened(store, folderServerId, OPEN_NOW_MS) { folder ->
        EumailImapAsk.wait(folder, READ_NOW_MS)
        val mail = folder.getMessage(uid)
        EumailTimes.timed("its text read") { runBlocking { folder.fetch(listOf(mail), FetchProfile().apply { add(FetchProfile.Item.FLAGS); add(FetchProfile.Item.BODY) }, null, 0) } }
        EumailTimes.timed("put on the phone") { runBlocking { storage.getFolder(folderServerId).saveMessage(mail, MessageDownloadState.FULL) } }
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

    private fun <T> opened(store: ImapStore, folderServerId: String, wait: Int = OPEN_MS, use: (ImapFolder) -> T): T {
        val folder = store.getFolder(folderServerId)
        try {
            EumailTimes.timed("folder opened", { ", ${folder.messageCount} mails" }) { EumailPatience.of(wait) { folder.open(OpenMode.READ_ONLY) } }
            return EumailPatience.line({ EumailImapAsk.cut(folder) }) { use(folder) }
        } catch (e: MessagingException) {
            throw if (EumailImapAsk.refused(e)) EumailRefused(e, EumailImapAsk.busy(e)) else e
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
    private const val PIECE = 50

    // how long a server may say nothing: while a line is opened, a folder searched by who and subject, by its texts (some
    // look through every mail), and while a mail someone has tapped is read
    private const val OPEN_MS = 12_000
    private const val SEARCH_MS = 60_000
    private const val TEXTS_MS = 180_000
    private const val READ_MS = 30_000
    private const val OPEN_NOW_MS = 12_000
    private const val READ_NOW_MS = 15_000
}
