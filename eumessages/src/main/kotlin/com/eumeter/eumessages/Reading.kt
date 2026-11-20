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

    /** Several at once (the selection bar, Mark all read): each by its own route. Returns how many were unread. */
    fun markAllRead(context: Context, store: Store, convs: Collection<Conv>): Int {
        val unread = convs.filter { it.unread > 0 }
        for (c in unread) runCatching { markRead(context, store, c) }
        return unread.size
    }
}
