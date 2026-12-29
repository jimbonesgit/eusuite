package com.eumeter.eumessages

import android.content.Context

/**
 * THE CONVERSATIONS EUMESSAGES CARRIES ITSELF, not through another app's
 * notification: text messages while it is the phone's SMS app ([Sms]), and
 * a Signal account linked to it as a device ([com.eumeter.eumessages.signal.SignalLink]).
 *
 * Every send path in the app (the thread, a notification's Reply, a
 * message going later, the computer link) asks InboxService.canReply /
 * reply; those ask here first, so a conversation eumessages carries itself
 * sends through its own route and everything else through the notification.
 *
 * The dedupe rule (docs/EUMESSAGES_CLIENTS.md §3): once eumessages carries
 * an app's conversations itself, that app's notifications for what it
 * carries are no longer taken in — the same message would otherwise land
 * twice ([supersedes]). For a linked Signal that is every person, and every
 * group it knows; a group Signal couldn't be asked about yet still comes
 * from its notifications (signal/SignalRule, InboxService.take).
 */
object OwnRoutes {

    /** True when [pkg]/[key] is a conversation eumessages carries itself. */
    fun owns(pkg: String, key: String): Boolean = pkg == Sms.PKG || com.eumeter.eumessages.signal.SignalLink.owns(pkg, key)

    @Volatile private var app: Context? = null
    fun attach(context: Context) { if (app == null) app = context.applicationContext; com.eumeter.eumessages.web.WaWeb.attach(context.applicationContext) }

    fun canSend(pkg: String, key: String): Boolean {
        val c = app ?: return false
        return when {
            pkg == Sms.PKG -> Sms.canSend(c)
            else -> com.eumeter.eumessages.signal.SignalLink.canSend(c, key)
        }
    }

    /**
     * Sends [text]; true = handed to the route, which then reports how it went on the message's row [row]
     * (Store.sendResult: the bubble says "Not sent · Retry" if it didn't go — Sending).
     */
    fun send(context: Context, pkg: String, key: String, text: String, row: Long = -1): Boolean = when {
        pkg == Sms.PKG -> Sms.send(context, key, text, row)
        else -> com.eumeter.eumessages.signal.SignalLink.send(context, key, text, row)
    }

    /** Read here = read: eumessages IS the app for these, so the reading is written where the app keeps it. */
    fun markRead(context: Context, conv: Conv) {
        if (conv.pkg == Sms.PKG) Sms.markRead(context, conv.key)
        else if (com.eumeter.eumessages.signal.SignalLink.owns(conv.pkg, conv.key)) com.eumeter.eumessages.signal.SignalLink.markRead(context, conv)
    }

    /**
     * The dedupe rule: a notification from [pkg] is NOT taken in when
     * eumessages carries that app's conversations itself — the phone's
     * former SMS app while eumessages holds the SMS role, Signal while a
     * Signal account is linked here.
     */
    fun supersedes(context: Context, pkg: String): Boolean =
        (Sms.isDefault(context) && pkg == Sms.formerApp(context)) || com.eumeter.eumessages.signal.SignalLink.supersedes(context, pkg)
}
