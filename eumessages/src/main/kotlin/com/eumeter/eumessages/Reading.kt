package com.eumeter.eumessages

import android.content.Context

/**
 * READ, BY ONE PATH (Jim, 2026-11-20: "mark all as read button available";
 * "multiselect from long press"). Opening a thread, the row's menu, the
 * selection bar, Mark all read, eumessages' own notification and the
 * computer link all mark a conversation read HERE, and each source is told
 * the way it can be:
 *
 * - **Text messages**, while eumessages is the SMS app: read and seen are
 *   written into the phone's message store ([Sms.markRead]); marking unread
 *   puts the newest text back to unread there ([Sms.markUnread]).
 * - **Signal**, linked here: a read receipt to the sender (when the account
 *   sends them) and a read sync to the person's other devices
 *   ([com.eumeter.eumessages.signal.SignalLink.markRead]). Groups: here only
 *   (S1 keeps no sender ids to sync group reads by). Unread: here only
 *   (Signal has no "unread" to tell).
 * - **A conversation taken from another app's notification**: here, and —
 *   when "Reading here marks it read there" is on, or the press means the app
 *   too (eumessages' own notification's Mark read) — the app's own "mark as
 *   read" button on its notification is pressed, which records it read there
 *   and takes the notification down. An app whose notification has no such
 *   button (or whose notification is gone) is not told.
 * - **eumail's threads** are not eumessages' to mark: eumail's family seam is
 *   read-only (docs/EUMAIL.md M0), so mail shown through it stays as eumail
 *   has it until eumail itself is read.
 *
 * Everything here touches the database and the network: call it off the
 * main thread.
 */
object Reading {

    /** Where a read of one conversation goes, besides eumessages' own count. */
    enum class Route { SMS, SIGNAL, APP_BUTTON, HERE_ONLY }

    /** The route for a conversation (plain, so the rule is tested without a phone). */
    fun route(pkg: String, key: String, smsApp: Boolean, signalOwns: Boolean, tellApp: Boolean, appHasButton: Boolean): Route = when {
        pkg == Sms.PKG -> if (smsApp) Route.SMS else Route.HERE_ONLY
        signalOwns -> if (key.startsWith("aci:")) Route.SIGNAL else Route.HERE_ONLY
        tellApp && appHasButton -> Route.APP_BUTTON
        else -> Route.HERE_ONLY
    }

    /** Marks [conv] read here and where it came from. [tellApp] = also press a notification's own "mark as read". */
    fun markRead(context: Context, store: Store, conv: Conv, tellApp: Boolean = store.markReadThere) {
        if (conv.unread <= 0) return
        // the source first: Signal reads which messages were unread before the count here goes to 0
        when (route(conv.pkg, conv.key, Sms.isDefault(context), com.eumeter.eumessages.signal.SignalLink.owns(conv.pkg, conv.key), tellApp,
            InboxService.canMarkReadThere(conv.pkg, conv.key))) {
            Route.SMS, Route.SIGNAL -> OwnRoutes.markRead(context, conv)
            Route.APP_BUTTON -> InboxService.markReadThere(context, conv.pkg, conv.key)
            Route.HERE_ONLY -> {}
        }
        store.markRead(conv.id)
    }

    fun markRead(context: Context, store: Store, id: Long, tellApp: Boolean = store.markReadThere) {
        store.conv(id)?.let { markRead(context, store, it, tellApp) }
    }

    /** Back to unread here; a text message also in the phone's store, so the next SMS app agrees. */
    fun markUnread(context: Context, store: Store, conv: Conv) {
        if (conv.unread > 0) return
        if (conv.pkg == Sms.PKG) Sms.markUnread(context, conv.key)
        store.markUnread(conv.id)
    }

    /** Several at once (the selection bar, Mark all read): each by its own route. Returns what was unread, to undo by. */
    fun markAllRead(context: Context, store: Store, convs: Collection<Conv>): ReadSnapshot {
        val before = ReadSnapshot.of(convs.map { it.id to it.unread })
        for (c in convs) if (c.unread > 0) runCatching { markRead(context, store, c) }
        return before
    }

    /**
     * UNDO (Jim, 2026-11-21: mark all read "has no undo"): each conversation
     * back to the unread count it had, here; a text message's newest text
     * back to unread in the phone's message store too (as Mark unread does).
     * Signal has no "unread" to tell, and an app's notification once its
     * "mark as read" was pressed is the app's: those are put back here only.
     * What arrived since is added on top (it was never read).
     */
    fun restore(context: Context, store: Store, snapshot: ReadSnapshot) {
        val now = snapshot.counts.keys.mapNotNull { store.conv(it) }
        val back = snapshot.toRestore(now.associate { it.id to it.unread })
        for (c in now) if (c.id in back && c.unread == 0 && c.pkg == Sms.PKG) runCatching { Sms.markUnread(context, c.key) }
        store.restoreUnread(back)
    }
}
