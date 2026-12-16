package com.eumeter.eumessages

import android.content.Context

/**
 * HOW A MESSAGE WRITTEN HERE WENT, kept with its row (docs/USABILITY_2026-11-21.md
 * U8: "failed sends look sent"). Before, every bubble was drawn as sent the
 * moment Send was pressed, and a text that never left the phone was told
 * only in a notification — which is not shown at all when notifications are
 * refused.
 *
 *  - [SENT]: the route said so. For a reply through another app's
 *    notification that is the app taking the words (its reply door reports
 *    nothing more, ever); for a text, the phone's own report; for a linked
 *    Signal, the server's answer; through WhatsApp's own page, the page's
 *    box emptying as it does when a message goes.
 *  - [SENDING]: handed to eumessages' own route, no word back yet.
 *  - [FAILED]: the route said no. The bubble says "Not sent" and offers
 *    Retry; the words are never dropped.
 *  - [HANDED]: the words were put in the conversation's own app for the
 *    person to send there. eumessages cannot see whether they pressed send,
 *    so it does not say "sent": the line says "Handed to WhatsApp". When the
 *    app later lists the person's own message in a notification, the row
 *    becomes sent (Store.ingest).
 *
 * Every door a message leaves by goes through [send]: the thread, a
 * notification's Reply, a message going later, the computer's link, the
 * call screen's "reply with a message".
 */
object Sending {
    const val SENT = 0
    const val SENDING = 1
    const val FAILED = 2
    const val HANDED = 3

    /**
     * Sends [text] in [conv] and writes its row down with how it stands. False = there is no way out from here
     * right now (nothing written: the caller keeps the words — as the draft, or waiting — and says so).
     */
    fun send(context: Context, store: Store, conv: Conv, text: String, now: Long = System.currentTimeMillis()): Boolean {
        if (text.isBlank()) return false
        if (OwnRoutes.owns(conv.pkg, conv.key)) {
            if (!OwnRoutes.canSend(conv.pkg, conv.key)) return false
            // the row first, as "sending": the route's word may come back before this line returns
            val row = store.addOutgoing(conv.id, text, now, SENDING)
            if (!OwnRoutes.send(context, conv.pkg, conv.key, text, row)) store.sendResult(row, false)
            return true
        }
        if (InboxService.reply(context, conv.pkg, conv.key, text)) { store.addOutgoing(conv.id, text, now); return true }
        // no notification to answer: through WhatsApp's own page, where the person linked it (web/WaWeb)
        if (!com.eumeter.eumessages.web.WaWeb.canSend(conv.pkg)) return false
        val row = store.addOutgoing(conv.id, text, now, SENDING)
        if (!com.eumeter.eumessages.web.WaWeb.send(context, row)) store.sendResult(row, false)
        return true
    }

    /** A message that did not go, tried again by the same route, in the same row. False = that route is closed now. */
    fun retry(context: Context, store: Store, conv: Conv, m: Msg): Boolean {
        if (!OwnRoutes.owns(conv.pkg, conv.key)) {
            if (!com.eumeter.eumessages.web.WaWeb.canSend(conv.pkg)) return false
            store.setSendState(m.id, SENDING)
            if (!com.eumeter.eumessages.web.WaWeb.send(context, m.id)) store.sendResult(m.id, false)
            return true
        }
        if (!OwnRoutes.canSend(conv.pkg, conv.key)) return false
        store.setSendState(m.id, SENDING)
        if (!OwnRoutes.send(context, conv.pkg, conv.key, m.text, m.id)) store.sendResult(m.id, false)
        return true
    }

    /** The words were put in [conv]'s own app for the person to send there: a line that says so, never a "sent" bubble. */
    fun handed(store: Store, conv: Long, text: String) { store.addOutgoing(conv, text, System.currentTimeMillis(), HANDED) }

    /** The small line under a bubble for [state]; null = nothing to say (it went). [app] = the conversation's app, by name. */
    fun line(state: Int, app: String): String? = when (state) {
        SENDING -> "Sending…"
        FAILED -> "Not sent"
        HANDED -> "Handed to $app"
        else -> null
    }
}
