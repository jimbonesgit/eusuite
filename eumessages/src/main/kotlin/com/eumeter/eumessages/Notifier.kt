package com.eumeter.eumessages

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.Person
import androidx.core.app.RemoteInput
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import java.util.concurrent.Executors

/**
 * EUMESSAGES DELIVERS (Jim, 2026-11-13: "eumessages intercepts and
 * delivers its own … integrated"). Off unless switched on. When on, each new
 * message gets ONE notification from eumessages — the same look whichever
 * app it came through, a tap lands in the eumessages thread, and its Reply
 * and Mark-read buttons press the source app's own (the reply still leaves
 * through WhatsApp, Signal…, never through eumessages itself). With "take
 * over" as well, the app's own notification is taken down once read in, so
 * a message shows once.
 *
 * Each conversation is published as a long-lived shortcut: that is what
 * lets Android file these under "Conversations" like any chat app's.
 */
object Notifier {
    private const val CHANNEL = "messages"
    private const val QUIET_CHANNEL = "messages_quiet"
    const val EXTRA_CONV = "conv"
    private const val KEY_REPLY = "reply"
    private const val ACTION_REPLY = "com.eumeter.eumessages.REPLY"
    private const val ACTION_READ = "com.eumeter.eumessages.READ"
    private val io = Executors.newSingleThreadExecutor()

    /** Has Android been told eumessages may show notifications? */
    fun allowed(context: Context) = NotificationManagerCompat.from(context).areNotificationsEnabled()

    /** A conversation that becomes read, by any route, loses its notification. */
    fun attach(context: Context) {
        val app = context.applicationContext
        Store.get(app).onRead = { conv -> cancel(app, conv) }
    }

    fun cancel(context: Context, conv: Long) = NotificationManagerCompat.from(context).cancel(conv.toInt())

    private fun channels(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL) == null)
            nm.createNotificationChannel(NotificationChannel(CHANNEL, "Messages", NotificationManager.IMPORTANCE_HIGH))
        if (nm.getNotificationChannel(QUIET_CHANNEL) == null)
            nm.createNotificationChannel(NotificationChannel(QUIET_CHANNEL, "Messages that arrived silently", NotificationManager.IMPORTANCE_LOW))
    }

    private fun openIntent(context: Context, conv: Long) =
        Intent(context, MainActivity::class.java).setAction(Intent.ACTION_VIEW).putExtra(EXTRA_CONV, conv).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)

    private fun face(store: Store, conv: Long): Bitmap? = store.avatarFile(conv).takeIf { it.exists() }?.let { BitmapFactory.decodeFile(it.path) }

    fun shortcutId(conv: Long) = "conv_$conv"
    /** The conversation a share addressed to one of eumessages' shortcuts is meant for, or -1. */
    fun convOfShortcut(id: String?): Long = id?.removePrefix("conv_")?.takeIf { it != id }?.toLongOrNull() ?: -1

    /**
     * Publishes the conversation as a long-lived shortcut: Android files
     * eumessages' notification for it under "Conversations", and the share
     * sheet can offer the conversation itself as a place to send text.
     */
    fun publish(context: Context, store: Store, convId: Long) {
        val conv = store.conv(convId) ?: return
        val icon = face(store, convId)?.let { IconCompat.createWithBitmap(it) }
        runCatching {
            ShortcutManagerCompat.pushDynamicShortcut(context, ShortcutInfoCompat.Builder(context, shortcutId(convId))
                .setShortLabel(conv.title.ifBlank { "Conversation" }).setLongLived(true).setIntent(openIntent(context, convId))
                .setIcon(icon ?: IconCompat.createWithResource(context, R.mipmap.ic_launcher))
                .setCategories(setOf("com.eumeter.eumessages.CONVERSATION"))
                .setLocusId(androidx.core.content.LocusIdCompat(shortcutId(convId)))
                .apply { if (!conv.group) setPerson(Person.Builder().setName(conv.title).setIcon(icon).setKey(shortcutId(convId)).build()) }.build())
        }
    }

    /** Call off the main thread. [note] replaces the messages with one line from eumessages itself (a reply that did not go). */
    @Suppress("MissingPermission")
    fun post(context: Context, store: Store, convId: Long, quiet: Boolean, note: String? = null) {
        if (!allowed(context)) return
        val conv = store.conv(convId) ?: return
        channels(context)
        val face = face(store, convId)
        val icon = face?.let { IconCompat.createWithBitmap(it) }
        val shortcutId = shortcutId(convId)
        val other = Person.Builder().setName(conv.title).setIcon(icon).setKey(shortcutId).build()
        publish(context, store, convId)
        val style = NotificationCompat.MessagingStyle(Person.Builder().setName("You").build())
        if (conv.group) { style.setConversationTitle(conv.title); style.setGroupConversation(true) }
        if (note != null) style.addMessage(note, System.currentTimeMillis(), other)
        else for (m in store.unreadMessages(convId)) style.addMessage(
            m.text, m.time, if (conv.group) Person.Builder().setName(m.sender.ifBlank { conv.title }).build() else other,
        )
        val flags = PendingIntent.FLAG_UPDATE_CURRENT
        val b = NotificationCompat.Builder(context, if (quiet) QUIET_CHANNEL else CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_eumessages).setColor(0xFFD4860A.toInt())
            .setStyle(style).setShortcutId(shortcutId).setLocusId(androidx.core.content.LocusIdCompat(shortcutId)).setCategory(NotificationCompat.CATEGORY_MESSAGE)
            // "always through": euhome's "only in the bell" leaves it up (NotifBell.Through)
            .apply { if (conv.notify == 2) addExtras(android.os.Bundle().apply { putBoolean(com.eumeter.common.NotifBell.Through.EXTRA, true) }) }
            .setSubText(appLabel(context, conv.pkg)).setLargeIcon(face).setWhen(conv.lastTime).setShowWhen(true).setAutoCancel(true)
            .setContentIntent(PendingIntent.getActivity(context, convId.toInt(), openIntent(context, convId), flags or PendingIntent.FLAG_IMMUTABLE))
        fun action(a: String) = Intent(context, NotifyActions::class.java).setAction(a).putExtra(EXTRA_CONV, convId)
        if (InboxService.canReply(conv.pkg, conv.key)) b.addAction(
            NotificationCompat.Action.Builder(R.drawable.ic_stat_eumessages, "Reply",
                PendingIntent.getBroadcast(context, convId.toInt(), action(ACTION_REPLY), flags or PendingIntent.FLAG_MUTABLE))
                .addRemoteInput(RemoteInput.Builder(KEY_REPLY).setLabel("Reply through ${appLabel(context, conv.pkg)}").build())
                .setSemanticAction(NotificationCompat.Action.SEMANTIC_ACTION_REPLY).setShowsUserInterface(false).build()
        )
        b.addAction(
            NotificationCompat.Action.Builder(R.drawable.ic_stat_eumessages, "Mark read",
                PendingIntent.getBroadcast(context, convId.toInt(), action(ACTION_READ), flags or PendingIntent.FLAG_IMMUTABLE))
                .setSemanticAction(NotificationCompat.Action.SEMANTIC_ACTION_MARK_AS_READ).setShowsUserInterface(false).build()
        )
        runCatching { NotificationManagerCompat.from(context).notify(convId.toInt(), b.build()) }
    }

    /** One line from eumessages itself about a conversation (a reminder come due, a message that could not go). Always quiet-channel. */
    fun note(context: Context, store: Store, convId: Long, text: String) = post(context, store, convId, quiet = false, note = text)

    private const val ROUND_ID = Int.MAX_VALUE - 7
    const val EXTRA_ROUND = "round"
    /** A round: what was held since the last one, told once. A tap opens the inbox on what is unread. */
    @Suppress("MissingPermission")
    fun round(context: Context, messages: Int, people: Int) {
        if (!allowed(context)) return
        channels(context)
        val open = Intent(context, MainActivity::class.java).setAction(Intent.ACTION_VIEW).putExtra(EXTRA_ROUND, true).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        val b = NotificationCompat.Builder(context, CHANNEL).setSmallIcon(R.drawable.ic_stat_eumessages).setColor(0xFFD4860A.toInt())
            .setContentTitle(if (messages == 1) "1 message" else "$messages messages")
            .setContentText(if (people == 1) "from one conversation, held for this round" else "from $people conversations, held for this round")
            .setCategory(NotificationCompat.CATEGORY_MESSAGE).setAutoCancel(true)
            .setContentIntent(PendingIntent.getActivity(context, ROUND_ID, open, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
        runCatching { NotificationManagerCompat.from(context).notify(ROUND_ID, b.build()) }
    }

    /** What the Reply and Mark-read buttons do. */
    fun act(context: Context, intent: Intent, done: () -> Unit) {
        val convId = intent.getLongExtra(EXTRA_CONV, -1)
        val typed = RemoteInput.getResultsFromIntent(intent)?.getCharSequence(KEY_REPLY)?.toString()?.trim()
        io.execute {
            try {
                val store = Store.get(context)
                val conv = store.conv(convId) ?: return@execute
                when (intent.action) {
                    ACTION_REPLY -> if (!typed.isNullOrEmpty()) {
                        if (InboxService.reply(context, conv.pkg, conv.key, typed)) store.addOutgoing(convId, typed, System.currentTimeMillis())
                        else {
                            // never drop typed words: they wait in the thread as its draft
                            store.setDraft(convId, typed); store.bump()
                            post(context, store, convId, quiet = true, note = "Not sent from here. Your reply is kept as a draft: tap to open.")
                        }
                    }
                    ACTION_READ -> {
                        // "read" on eumessages' own notification means read in the app too, where it offers that
                        InboxService.markReadThere(context, conv.pkg, conv.key)
                        store.markRead(convId)
                    }
                }
            } finally { done() }
        }
    }
}

class NotifyActions : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val pending = goAsync()
        Notifier.act(context.applicationContext, intent) { pending.finish() }
    }
}
