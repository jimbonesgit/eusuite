package com.fsck.k9.ui.messagelist

import android.content.res.Resources
import android.os.SystemClock
import app.k9mail.legacy.di.DI
import com.fsck.k9.activity.MessageHomeActivity
import com.fsck.k9.controller.MessagingController
import java.util.concurrent.ConcurrentHashMap
import com.fsck.k9.ui.R
import net.thunderbird.core.android.account.LegacyAccount
import net.thunderbird.core.android.account.LegacyAccountDtoManager
import net.thunderbird.feature.navigation.drawer.api.NavigationDrawer
import net.thunderbird.feature.navigation.drawer.dropdown.domain.entity.UnifiedDisplayAccount
import net.thunderbird.feature.navigation.drawer.dropdown.ui.folder.EumailUnifiedDoor
import net.thunderbird.feature.search.legacy.EumailAccountFolders
import net.thunderbird.feature.search.legacy.EumailUnified
import net.thunderbird.feature.search.legacy.EumailUnifiedKind
import net.thunderbird.feature.search.legacy.LocalMessageSearch
import net.thunderbird.feature.search.legacy.SearchConditionTreeNode

/**
 * eumail (layer file, laid by eumail/android/apply.py beside the mail list; docs/EUMAIL.md §25): the mail screen's
 * side of "Starred, Drafts, Sent, Archive, Spam and Trash of every account together". The lists themselves are
 * Thunderbird's own mail list over several accounts, as its Unified Inbox is: every row knows its account, so
 * opening, replying, starring, moving and deleting act in the mail's OWN account, and a draft opens in the composer
 * of the account it was written in. What is added here:
 *  - what is asked of each account for a kind (MessageListLoader, one line): the folder THAT account names for it;
 *  - the list's title (the kind) and the line under it ("Every account"), one line each in the two list screens;
 *  - the drawer's row for the list shown, and what a press on a row opens (MessageHomeActivity, one line);
 *  - the mail of those folders is fetched when the list is opened and when it is pulled down (one line in each
 *    list screen). Thunderbird fetches only the inboxes by itself, so every account's Sent together would hold
 *    only what this phone sent. Starred is a mark and no folder: it shows the starred mail the phone has.
 */
object EumailUnifiedList {
    /** The conditions for one account: Thunderbird's own for any other search. */
    @JvmStatic
    fun conditions(search: LocalMessageSearch, account: LegacyAccount): SearchConditionTreeNode {
        val kind = EumailUnified.kindOf(search.id) ?: return search.conditions
        val folders = EumailAccountFolders(
            drafts = account.draftsFolderId,
            sent = account.sentFolderId,
            archive = account.archiveFolderId,
            spam = account.spamFolderId,
            trash = account.trashFolderId,
        )
        return EumailUnified.forAccount(kind, account.uuid, folders).conditions
    }

    /** The list's title when it is one of ours, else null (Thunderbird's own stands). */
    @JvmStatic
    fun title(search: LocalMessageSearch, resources: Resources): String? {
        val kind = EumailUnified.kindOf(search.id) ?: return null
        return resources.getString(
            when (kind) {
                EumailUnifiedKind.STARRED -> R.string.eumail_unified_starred
                EumailUnifiedKind.DRAFTS -> R.string.eumail_unified_drafts
                EumailUnifiedKind.SENT -> R.string.eumail_unified_sent
                EumailUnifiedKind.ARCHIVE -> R.string.eumail_unified_archive
                EumailUnifiedKind.SPAM -> R.string.eumail_unified_spam
                EumailUnifiedKind.TRASH -> R.string.eumail_unified_trash
            },
        )
    }

    /** The line under the title: whose mail this is. Without it Thunderbird would name the default account. */
    @JvmStatic
    fun subtitle(search: LocalMessageSearch, resources: Resources): String? {
        EumailUnified.kindOf(search.id) ?: return null
        return resources.getString(R.string.eumail_unified_every_account)
    }

    /**
     * Called where the mail screen tells the drawer which row is shown. Marks the kind's row under the Unified
     * Account when the list is one of ours (true), and makes sure a press on such a row has something to open.
     */
    @JvmStatic
    fun select(search: LocalMessageSearch, drawer: NavigationDrawer): Boolean {
        if (EumailUnifiedDoor.open == null) {
            EumailUnifiedDoor.open = { context, kind ->
                MessageHomeActivity.actionDisplaySearch(context, EumailUnified.search(kind), false, false)
            }
        }
        val kind = EumailUnified.kindOf(search.id) ?: return false
        drawer.selectFolder(UnifiedDisplayAccount.UNIFIED_ACCOUNT_ID, EumailUnified.rowNumber(kind))
        fetch(kind, opened = true)
        return true
    }

    /** The list was pulled down. True when the kind's folders are being fetched (else Thunderbird's own check runs). */
    @JvmStatic
    fun refresh(search: LocalMessageSearch): Boolean {
        val kind = EumailUnified.kindOf(search.id) ?: return false
        return fetch(kind, opened = false)
    }

    private const val OPENED_GAP_MS = 30_000L
    private val fetched = ConcurrentHashMap<EumailUnifiedKind, Long>()

    // Each account's folder of the kind is fetched by Thunderbird's own controller, as opening that folder does.
    // The mail screen tells the drawer its row more than once in a row: an opening asks again only after a while.
    @Suppress("TooGenericExceptionCaught")
    private fun fetch(kind: EumailUnifiedKind, opened: Boolean): Boolean {
        val now = SystemClock.elapsedRealtime()
        val last = fetched[kind]
        if (opened && last != null && now - last < OPENED_GAP_MS) return false
        var asked = false
        try {
            val controller = DI.get(MessagingController::class.java)
            for (account in DI.get(LegacyAccountDtoManager::class.java).getAccounts()) {
                val folders = EumailAccountFolders(
                    drafts = account.draftsFolderId,
                    sent = account.sentFolderId,
                    archive = account.archiveFolderId,
                    spam = account.spamFolderId,
                    trash = account.trashFolderId,
                )
                val folderId = EumailUnified.folderOf(kind, folders) ?: continue
                controller.synchronizeMailbox(account, folderId, false, null)
                asked = true
            }
        } catch (e: Exception) {
            return false // nothing could be asked: Thunderbird's own check stands
        }
        if (asked) fetched[kind] = now
        return asked
    }
}
