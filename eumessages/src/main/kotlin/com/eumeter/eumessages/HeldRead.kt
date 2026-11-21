package com.eumeter.eumessages

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * MARK ALL READ ON THE PHONE, held for the chip's life ([HeldReads] has the
 * rule). Read here at once; the world outside is told [HeldReads.HOLD_MS]
 * later unless Undo came first: each conversation by its own route
 * ([Reading.route] — the SMS store, Signal's receipt and read sync, an app's
 * "mark as read"), eumail's threads through its seam.
 */
object HeldRead {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    fun of(context: Context): HeldReads {
        val prefs = context.applicationContext.getSharedPreferences("prefs", Context.MODE_PRIVATE)
        // commit, not apply: a batch is on disk before the person sees "marked read"
        return HeldReads({ prefs.getString("heldReads", null) }, { prefs.edit().putString("heldReads", it).commit() })
    }

    /** What a Mark all read did: the batch to undo by, and whether eumail's mail was in it or had to stay unread. */
    class Marked(val batch: HeldReads.Batch, val mailLeft: Boolean)

    /** Reads [convs] and eumail's [threads] here now and holds telling anyone else. Off the main thread. */
    fun markAllRead(context: Context, store: Store, convs: Collection<Conv>, threads: List<MailView.Thread>): Marked {
        val app = context.applicationContext
        val unreadMail = threads.filter { it.unread > 0 }.map { it.id }
        val canMail = unreadMail.isNotEmpty() && Eumail.canMarkRead(app)
        val snap = ReadSnapshot.of(convs.map { it.id to it.unread })
        val batch = of(app).hold(snap.counts, if (canMail) unreadMail else emptyList(), System.currentTimeMillis())
        for (id in snap.counts.keys) runCatching { store.markRead(id) }   // here only: the routes wait
        store.bump()
        schedule(app, batch)
        return Marked(batch, mailLeft = unreadMail.isNotEmpty() && !canMail)
    }

    /**
     * Undo: the batch taken back before it went — each conversation to the count it had (and what came
     * since on top), eumail's threads as they are (they were never told). Already gone (its time came
     * first): put back here, a text's newest text unread in the SMS store again, as Mark unread does.
     */
    fun undo(context: Context, store: Store, batch: HeldReads.Batch) {
        val app = context.applicationContext
        val held = of(app).take(batch.id) != null
        val now = batch.counts.keys.mapNotNull { store.conv(it) }
        val back = batch.snapshot.toRestore(now.associate { it.id to it.unread })
        if (!held) for (c in now) if (c.id in back && c.unread == 0 && c.pkg == Sms.PKG) runCatching { Sms.markUnread(app, c.key) }
        store.restoreUnread(back)
    }

    /** At start: every batch still written down goes when its time comes (at once when it is past). */
    fun resume(context: Context) {
        val app = context.applicationContext
        for (b in of(app).all()) schedule(app, b)
    }

    private fun schedule(app: Context, batch: HeldReads.Batch) {
        scope.launch {
            delay((batch.due - System.currentTimeMillis()).coerceAtLeast(0))
            send(app, batch.id)
        }
    }

    /** Tells the world about batch [id] — only when this call is the one that took it out of the list. */
    private fun send(app: Context, id: Long) {
        val batch = of(app).take(id) ?: return
        val store = Store.get(app)
        for ((convId, before) in batch.counts) {
            val c = store.conv(convId) ?: continue
            // the count it had: Signal's receipt names the messages that were unread then
            val was = c.copy(unread = before)
            runCatching {
                when (Reading.route(c.pkg, c.key, Sms.isDefault(app), com.eumeter.eumessages.signal.SignalLink.owns(c.pkg, c.key),
                    store.markReadThere, InboxService.canMarkReadThere(c.pkg, c.key))) {
                    Reading.Route.SMS, Reading.Route.SIGNAL -> OwnRoutes.markRead(app, was)
                    Reading.Route.APP_BUTTON -> InboxService.markReadThere(app, c.pkg, c.key)
                    Reading.Route.HERE_ONLY -> {}
                }
            }
        }
        if (batch.mail.isNotEmpty()) runCatching { Eumail.markRead(app, batch.mail) }
        store.bump()
    }
}
