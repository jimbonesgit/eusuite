package net.thunderbird.feature.navigation.drawer.dropdown.ui.folder

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import app.k9mail.legacy.message.controller.MessageCountsProvider
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import net.thunderbird.components.ui.bolt.atom.icon.Icons
import net.thunderbird.core.android.account.LegacyAccountDto
import net.thunderbird.core.android.account.LegacyAccountDtoManager
import net.thunderbird.feature.mail.folder.api.FolderPathDelimiter
import net.thunderbird.feature.navigation.drawer.dropdown.R
import net.thunderbird.feature.navigation.drawer.dropdown.domain.DomainContract.UseCase
import net.thunderbird.feature.navigation.drawer.dropdown.domain.entity.DisplayFolder
import net.thunderbird.feature.navigation.drawer.dropdown.domain.entity.DisplayTreeFolder
import net.thunderbird.feature.navigation.drawer.dropdown.domain.entity.UnifiedDisplayAccount
import net.thunderbird.feature.navigation.drawer.dropdown.domain.entity.createMailDisplayAccountFolderId
import net.thunderbird.feature.search.legacy.EumailAccountFolders
import net.thunderbird.feature.search.legacy.EumailUnified
import net.thunderbird.feature.search.legacy.EumailUnifiedKind

/**
 * eumail (layer file, laid by eumail/android/apply.py into the drawer module; docs/EUMAIL.md §25; Jim, 2026-12-27:
 * "eumail unified inbox should have unified of all the normal things like starred sent drafts etc"). Under the
 * Unified Account, below Thunderbird's own Inbox row: one row "Other folders" that folds, and under it Starred,
 * Drafts, Sent, Archive, Spam and Trash, each every account's mail of that kind together. The rules (which kinds,
 * their order, what is asked of each account, one account: nothing) are EumailUnified's, plain Kotlin and tested.
 *
 * Thunderbird's own code is touched in two places: its two use cases are wrapped where they are made
 * (NavigationDrawerModule), and FolderListItem asks here for a row's name, icon and what a press does.
 */
internal data class EumailUnifiedFolder(
    val kind: EumailUnifiedKind,
    override val unreadMessageCount: Int,
) : DisplayFolder {
    // the drawer's own form for a selected row (account + number), so that Thunderbird's selectFolder can name it
    override val id: String =
        createMailDisplayAccountFolderId(UnifiedDisplayAccount.UNIFIED_ACCOUNT_ID, EumailUnified.rowNumber(kind))
    override val starredMessageCount: Int = 0
    override val pathDelimiter: FolderPathDelimiter = "/"
}

internal data object EumailUnifiedGroup : DisplayFolder {
    override val id: String = EumailUnified.GROUP_ID
    override val unreadMessageCount: Int = 0 // folded, the row says no figure: nothing under it is news
    override val starredMessageCount: Int = 0
    override val pathDelimiter: FolderPathDelimiter = "/"
}

/** What a press on one of the rows opens. Set by the mail screen (EumailUnifiedOpen, legacy/ui/legacy). */
object EumailUnifiedDoor {
    @Volatile
    var open: ((Context, EumailUnifiedKind) -> Unit)? = null
}

/** Thunderbird's folder list for the Unified Account, with the kinds after its Inbox. Other accounts: untouched. */
internal class EumailUnifiedFoldersForAccount(
    private val upstream: UseCase.GetDisplayFoldersForAccount,
    private val accountManager: LegacyAccountDtoManager,
    private val messageCountsProvider: MessageCountsProvider,
) : UseCase.GetDisplayFoldersForAccount {
    override fun invoke(accountId: String): Flow<List<DisplayFolder>> {
        val theirs = upstream(accountId)
        if (accountId != UnifiedDisplayAccount.UNIFIED_ACCOUNT_ID) return theirs
        return combine(theirs, ours()) { a, b -> a + b }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    private fun ours(): Flow<List<DisplayFolder>> = accountManager.getAccountsFlow().flatMapLatest { accounts ->
        if (!EumailUnified.shown(accounts.size)) {
            flowOf(emptyList<DisplayFolder>())
        } else {
            combine(EumailUnified.order.map { kind -> row(kind, accounts) }) { it.toList() }
        }
    }

    private fun row(kind: EumailUnifiedKind, accounts: List<LegacyAccountDto>): Flow<DisplayFolder> {
        if (!EumailUnified.counted(kind)) return flowOf(EumailUnifiedFolder(kind, 0))
        val perAccount = accounts.map { account ->
            messageCountsProvider.getMessageCountsFlow(EumailUnified.forAccount(kind, account.uuid, foldersOf(account)))
        }
        return combine(perAccount) { counts -> EumailUnifiedFolder(kind, counts.sumOf { it.unread }) }
    }

    private fun foldersOf(account: LegacyAccountDto) = EumailAccountFolders(
        drafts = account.draftsFolderId,
        sent = account.sentFolderId,
        archive = account.archiveFolderId,
        spam = account.spamFolderId,
        trash = account.trashFolderId,
    )
}

/** Thunderbird's tree of the list, with the kinds gathered under the one row that folds. */
internal class EumailUnifiedTree(
    private val upstream: UseCase.GetDisplayTreeFolder,
) : UseCase.GetDisplayTreeFolder {
    override fun invoke(folders: List<DisplayFolder>, maxDepth: Int): DisplayTreeFolder {
        val tree = upstream(folders, maxDepth)
        val ours = folders.filterIsInstance<EumailUnifiedFolder>()
        if (ours.isEmpty()) return tree
        val group = DisplayTreeFolder(
            displayFolder = EumailUnifiedGroup,
            displayName = EumailUnifiedGroup.id,
            totalUnreadCount = 0,
            totalStarredCount = 0,
            children = ours.map {
                DisplayTreeFolder(
                    displayFolder = it,
                    displayName = it.id,
                    totalUnreadCount = it.unreadMessageCount,
                    totalStarredCount = 0,
                    children = persistentListOf(),
                )
            }.toImmutableList(),
        )
        return tree.copy(children = (tree.children + group).toImmutableList())
    }
}

internal fun eumailUnifiedIsOurs(folder: DisplayFolder): Boolean =
    folder is EumailUnifiedFolder || folder is EumailUnifiedGroup

internal fun eumailUnifiedStartsOpen(folder: DisplayFolder, selectedFolderId: String?): Boolean =
    folder is EumailUnifiedGroup && (
        EumailUnified.STARTS_OPEN ||
            EumailUnifiedKind.entries.any { EumailUnifiedFolder(it, 0).id == selectedFolderId }
        )

@Composable
internal fun eumailUnifiedName(folder: DisplayFolder): String? = when (folder) {
    is EumailUnifiedGroup -> stringResource(R.string.navigation_drawer_dropdown_eumail_unified_group)
    is EumailUnifiedFolder -> stringResource(
        when (folder.kind) {
            EumailUnifiedKind.STARRED -> R.string.navigation_drawer_dropdown_eumail_unified_starred
            EumailUnifiedKind.DRAFTS -> R.string.navigation_drawer_dropdown_eumail_unified_drafts
            EumailUnifiedKind.SENT -> R.string.navigation_drawer_dropdown_eumail_unified_sent
            EumailUnifiedKind.ARCHIVE -> R.string.navigation_drawer_dropdown_eumail_unified_archive
            EumailUnifiedKind.SPAM -> R.string.navigation_drawer_dropdown_eumail_unified_spam
            EumailUnifiedKind.TRASH -> R.string.navigation_drawer_dropdown_eumail_unified_trash
        },
    )
    else -> null
}

// Thunderbird's own icon for a folder of that kind; the group wears the plain folder.
internal fun eumailUnifiedIcon(folder: DisplayFolder): ImageVector? = when (folder) {
    is EumailUnifiedGroup -> Icons.Outlined.Folder
    is EumailUnifiedFolder -> when (folder.kind) {
        EumailUnifiedKind.STARRED -> Icons.Outlined.Star
        EumailUnifiedKind.DRAFTS -> Icons.Outlined.Drafts
        EumailUnifiedKind.SENT -> Icons.Outlined.Send
        EumailUnifiedKind.ARCHIVE -> Icons.Outlined.Archive
        EumailUnifiedKind.SPAM -> Icons.Outlined.Report
        EumailUnifiedKind.TRASH -> Icons.Outlined.Delete
    }
    else -> null
}

/** What opens a kind's list from a row: the mail screen's own way (EumailUnifiedDoor), with this screen's context. */
@Composable
internal fun eumailUnifiedOpener(): (EumailUnifiedKind) -> Unit {
    val context = LocalContext.current
    return { kind -> EumailUnifiedDoor.open?.invoke(context, kind) }
}

/**
 * A press on a row of ours. The group folds and unfolds. A kind is marked as the row shown (Thunderbird's own
 * `onClick`, which also closes the drawer) and its list is opened. Any other row: false, Thunderbird goes on.
 */
internal fun eumailUnifiedClick(
    folder: DisplayFolder,
    expanded: MutableState<Boolean>,
    onClick: (DisplayFolder) -> Unit,
    open: (EumailUnifiedKind) -> Unit,
): Boolean = when (folder) {
    is EumailUnifiedGroup -> {
        expanded.value = !expanded.value
        true
    }
    is EumailUnifiedFolder -> {
        onClick(folder)
        open(folder.kind)
        true
    }
    else -> false
}
