package com.fsck.k9.controller

import app.k9mail.legacy.mailstore.MessageStoreManager
import com.fsck.k9.mail.EumailAsideCore
import net.thunderbird.core.android.account.LegacyAccountDto
import net.thunderbird.feature.search.legacy.LocalMessageSearch
import net.thunderbird.feature.search.legacy.api.MessageSearchField
import net.thunderbird.feature.search.legacy.api.SearchAttribute

/**
 * eumail (layer file; docs/EUMAIL.md §24): an account's unread figure (its row in the drawer, the sum for all
 * accounts, the widget's) also leaves out a folder that is spam by its name, or of a kind that is never news, when
 * the account's own settings do not name it. Called by DefaultMessageCountsProvider right after upstream's own
 * `excludeSpecialFolders` (one line there). The rule itself is EumailAsideCore's (plain Kotlin, tested).
 */
internal object EumailAsideCounts {
    @Suppress("TooGenericExceptionCaught")
    fun exclude(search: LocalMessageSearch, account: LegacyAccountDto, stores: MessageStoreManager) {
        val ids = try {
            stores.getMessageStore(account).getFolders(excludeLocalOnly = false) { f ->
                if (EumailAsideCore.aside(f.type.name, f.name)) f.id else -1L
            }
        } catch (e: Exception) {
            emptyList() // the folders cannot be read: upstream's own figure stands
        }
        for (id in ids) {
            if (id < 0 || id == account.inboxFolderId) continue
            search.and(MessageSearchField.FOLDER, id.toString(), SearchAttribute.NOT_EQUALS)
        }
    }
}
