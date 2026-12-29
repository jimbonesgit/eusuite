package com.fsck.k9.controller

import android.content.Context
import app.k9mail.legacy.mailstore.MessageStoreManager
import net.thunderbird.core.android.account.LegacyAccountDto
import net.thunderbird.legacy.logging.Log

/**
 * eumail (layer file, laid by eumail/android/apply.py into legacy/core; docs/EUMAIL.md §26): Sent is kept like the
 * Inbox (Jim, 2026-12-28: "eumail phone has no sent message loaded … incapable of telling me what I said 5 minutes ago").
 *
 * Thunderbird for Android checks only the folders whose "sync" switch is on, and turns that on for the Inbox alone:
 * Sent was read from the server only when the person opened it and pulled down or pressed "load more". Here an
 * account's Sent folder gets the switch ONCE (noted per account and folder, so a person who turns it off again in
 * the folder's settings is left alone); from then on every check of the account brings Sent's newest mails too.
 * One hook in MessagingController.checkMailForAccount; a second line there fetches Sent right after a mail went out
 * through a server that files the sent copy itself (Gmail), where the phone keeps no copy of its own.
 */
internal object EumailSent {
    private const val PREFS = "eumail_sent"

    @JvmStatic
    fun kept(context: Context, account: LegacyAccountDto, stores: MessageStoreManager) {
        try {
            val sent = account.sentFolderId ?: return
            val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val key = account.uuid + ":" + sent
            if (prefs.getBoolean(key, false)) return
            stores.getMessageStore(account).setSyncEnabled(sent, true)
            prefs.edit().putBoolean(key, true).apply()
        } catch (e: Exception) { // the check goes on as Thunderbird's own
            Log.e(e, "eumail: Sent could not be set to be checked")
        }
    }
}
