package net.thunderbird.feature.search.legacy

import net.thunderbird.feature.search.legacy.api.MessageSearchField
import net.thunderbird.feature.search.legacy.api.SearchAttribute

/**
 * eumail (layer file, laid by eumail/android/apply.py beside SearchAccount.kt; docs/EUMAIL.md §25; Jim, 2026-12-27:
 * "eumail unified inbox should have unified of all the normal things like starred sent drafts etc"). The rules of
 * the folders that hold every account's mail of one kind together, plain Kotlin so that they can be tested on a
 * computer (eumail/android/tests/unified_test.sh).
 *
 * Thunderbird's own Unified Inbox is one search over every account ("folders switched into it"). These are the same
 * thing for the other ordinary kinds. A kind is the ACCOUNT's own choice: the folder its settings name as Drafts,
 * Sent, Archive, Spam or Trash (what the drawer draws with that icon), never a folder's name and never what the
 * server calls it. Folder numbers mean something only inside one account, so the one search that is handed around
 * ([search]) only carries the kind in its id; what is asked of each account is made for that account ([forAccount]).
 */
enum class EumailUnifiedKind(val id: String) {
    // The order they are listed in: by use, never by name.
    STARRED("eumail_unified_starred"),
    DRAFTS("eumail_unified_drafts"),
    SENT("eumail_unified_sent"),
    ARCHIVE("eumail_unified_archive"),
    SPAM("eumail_unified_spam"),
    TRASH("eumail_unified_trash"),
}

/** The folders one account names for each kind (null: the account has none). */
data class EumailAccountFolders(
    val drafts: Long?,
    val sent: Long?,
    val archive: Long?,
    val spam: Long?,
    val trash: Long?,
)

object EumailUnified {
    /** The row the kinds are folded under, in the Unified Account's folder list. */
    const val GROUP_ID = "eumail_unified_group"

    /** The plain case stays plain: with one account there is nothing to bring together. */
    fun shown(accounts: Int): Boolean = accounts >= 2

    /**
     * The group starts folded (sleek until asked: two rows, Inbox and Other folders), and open when the list in front
     * is one of its own, so the row that is selected is never out of sight. `true` starts it open always.
     */
    const val STARTS_OPEN = false

    val order: List<EumailUnifiedKind> = EumailUnifiedKind.entries.toList()

    fun kindOf(searchId: String?): EumailUnifiedKind? = order.firstOrNull { it.id == searchId }

    /**
     * A figure is shown beside the kind: the unread mail in those folders, as each account's own row says it, summed.
     * Always plain figures (EumailQuietBadge): none of these is news. Starred has no folder of an account to sum.
     */
    fun counted(kind: EumailUnifiedKind): Boolean = kind != EumailUnifiedKind.STARRED

    /** The number of the kind's row, for the drawer's own way of naming a selected row (account + number). */
    fun rowNumber(kind: EumailUnifiedKind): Long = -(kind.ordinal + 1L)

    /**
     * The search that is handed around: every account, and the kind in its id. By itself it finds nothing (a place
     * that does not know these folders shows an empty list, never every mail).
     */
    fun search(kind: EumailUnifiedKind): LocalMessageSearch = LocalMessageSearch().apply {
        id = kind.id
        nothing()
    }

    /** What is asked of ONE account for the kind: the mail of the folder that account names for it, and no other. */
    fun forAccount(kind: EumailUnifiedKind, accountUuid: String, folders: EumailAccountFolders): LocalMessageSearch {
        val search = LocalMessageSearch()
        search.id = kind.id
        search.addAccountUuid(accountUuid)
        when (kind) {
            EumailUnifiedKind.STARRED -> {
                search.and(MessageSearchField.FLAGGED, "1", SearchAttribute.EQUALS)
                // a starred mail that was binned or is spam is not among the starred
                for (aside in listOfNotNull(folders.trash, folders.spam)) {
                    search.and(MessageSearchField.FOLDER, aside.toString(), SearchAttribute.NOT_EQUALS)
                }
            }
            else -> search.folder(folderOf(kind, folders))
        }
        return search
    }

    /** The one folder an account names for the kind (Starred has none: it is a mark, in whatever folder). */
    fun folderOf(kind: EumailUnifiedKind, folders: EumailAccountFolders): Long? = when (kind) {
        EumailUnifiedKind.STARRED -> null
        EumailUnifiedKind.DRAFTS -> folders.drafts
        EumailUnifiedKind.SENT -> folders.sent
        EumailUnifiedKind.ARCHIVE -> folders.archive
        EumailUnifiedKind.SPAM -> folders.spam
        EumailUnifiedKind.TRASH -> folders.trash
    }

    private fun LocalMessageSearch.folder(folderId: Long?) {
        if (folderId == null) nothing() else and(MessageSearchField.FOLDER, folderId.toString(), SearchAttribute.EQUALS)
    }

    // Every list leaves deleted mail out already, so this is true of no mail shown.
    private fun LocalMessageSearch.nothing() {
        and(MessageSearchField.DELETED, "1", SearchAttribute.EQUALS)
    }
}
