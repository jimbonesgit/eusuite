package com.eumeter.eumessages

import android.app.ActivityOptions
import android.app.Notification
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.RemoteInput
import androidx.core.graphics.drawable.toBitmap
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

/**
 * THE ONE WAY IN (stage 1, Jim 2026-11-13: "work with the notifs system
 * for now as best available"). Messaging apps post each message as a
 * notification; this listener reads those, lands them in [Store], and keeps
 * hold of each conversation's live notification so a reply can go back out
 * through the notification's OWN reply action — the same door a watch or a
 * car uses. Nothing here talks to any messaging service, and the app has
 * no INTERNET.
 *
 * What this cannot see, by its nature: anything from before the grant,
 * muted conversations, apps set to hide notification content, and what the
 * person sends from the other app.
 */
class InboxService : NotificationListenerService() {

    private val main = Handler(Looper.getMainLooper())
    private val pendingRead = ConcurrentHashMap<String, Runnable>()
    private val pendingTake = ConcurrentHashMap<String, Runnable>()

    override fun onCreate() { super.onCreate(); Notifier.attach(this) }

    override fun onListenerConnected() {
        connected = true
        Later.arm(this)        // alarms do not outlive a restart of the phone; this service starting again is the moment to set them
        Link.start(this)       // the computer, if the person linked one
        // Whatever is in the shade right now: lands the messages that arrived
        // while eumessages was not running, and gets their reply doors back.
        runCatching { activeNotifications }.getOrNull()?.forEach { take(it) }
    }

    override fun onListenerDisconnected() {
        connected = false
        // The system drops a listener now and then (an update, a doze); ask
        // to be bound again rather than stay deaf until a reboot.
        runCatching { requestRebind(ComponentName(this, InboxService::class.java)) }
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) { if (sbn != null) take(sbn) }

    override fun onNotificationRemoved(sbn: StatusBarNotification?, rankingMap: RankingMap?, reason: Int) {
        sbn ?: return
        pendingTake.remove(sbn.key)?.let { main.removeCallbacks(it) }
        val conv = bySbn[sbn.key] ?: return
        // Opened there, or the app took it down itself: it was read in the
        // app. (A swipe away is not reading.) Apps also take a notification
        // down just to post it afresh — so wait a moment and see.
        if (reason != REASON_CLICK && reason != REASON_APP_CANCEL) return
        val r = Runnable {
            pendingRead.remove(sbn.key)
            io.execute { Store.get(this).markRead(conv.first, conv.second) }
        }
        pendingRead.put(sbn.key, r)?.let { main.removeCallbacks(it) }
        main.postDelayed(r, 1500)
    }

    private fun take(sbn: StatusBarNotification) {
        if (sbn.packageName == packageName) return
        val store = Store.get(this)
        if (sbn.packageName in store.excluded()) return
        val label = appLabel(sbn.packageName)
        val parsed = runCatching { parse(sbn, label) }.getOrNull()
        if (parsed == null) {
            if (runCatching { hidesContent(sbn, label) }.getOrDefault(false)) io.execute { store.noteHidden(sbn.packageName, sbn.postTime) }
            return
        }
        pendingRead.remove(sbn.key)?.let { main.removeCallbacks(it) }
        val n = sbn.notification
        bySbn[sbn.key] = sbn.packageName to parsed.key
        val reply = replyAction(n)
        live[liveKey(sbn.packageName, parsed.key)] = Live(reply, n.contentIntent, readAction(n), suggestions(sbn, reply))
        Link.poke()
        val face = face(n, parsed)
        // an app's silent notification (a muted chat it still shows) stays silent when eumessages delivers it
        val quiet = runCatching { Ranking().let { currentRanking?.getRanking(sbn.key, it) == true && it.importance < android.app.NotificationManager.IMPORTANCE_DEFAULT } }.getOrDefault(false)
        io.execute {
            runCatching {
                val withPictures = parsed.copy(messages = parsed.messages.map { m -> m.media?.let { m.copy(media = keepPicture(store, sbn.packageName, parsed.key, m)) } ?: m })
                val landed = store.ingest(sbn.packageName, withPictures)
                keepFace(store, landed.conv, face, sbn.packageName, parsed.key)
                learnNumber(store, landed.conv, parsed)
                if (landed.fresh > 0) Notifier.publish(this, store, landed.conv)
                if (store.deliver && Notifier.allowed(this)) {
                    // Straight through, or held for the next round: a conversation the person marked "always through" is never held.
                    if (landed.fresh > 0) {
                        if (Later.holding(store) && store.conv(landed.conv)?.notify != 2) { Later.hold(store, sbn.packageName + parsed.key); Later.arm(this) }
                        else Notifier.post(this, store, landed.conv, quiet = quiet)
                    }
                    // Taken down only after it has stood a few seconds (Android notes a listener that clears
                    // notifications the instant they change), and after its pictures were read in — they can
                    // be read only while it is up. Its reply and open doors stay in hand.
                    if (store.takeOver) {
                        val r = Runnable { pendingTake.remove(sbn.key); runCatching { cancelNotification(sbn.key) } }
                        pendingTake.put(sbn.key, r)?.let { main.removeCallbacks(it) }
                        main.postDelayed(r, TAKE_AFTER)
                    }
                }
            }
            store.bump()
        }
    }

    private val labels = ConcurrentHashMap<String, String>()
    private fun appLabel(pkg: String): String = labels.getOrPut(pkg) {
        runCatching { packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString() }.getOrDefault("")
    }

    /** The app's own offered answers plus the system's suggestions for this notification — at most three, shown as chips. */
    private fun suggestions(sbn: StatusBarNotification, reply: NotificationCompat.Action?): List<String> {
        val own = reply?.remoteInputs?.firstNotNullOfOrNull { it.choices }?.map { it.toString() }.orEmpty()
        val smart = if (Build.VERSION.SDK_INT >= 29) runCatching {
            val r = Ranking()
            if (currentRanking?.getRanking(sbn.key, r) == true) r.smartReplies.map { it.toString() } else emptyList()
        }.getOrDefault(emptyList()) else emptyList()
        return (own + smart).map { it.trim() }.filter { it.isNotEmpty() }.distinct().take(3)
    }

    /** The conversation's face as its app shows it: the sender's picture in a one-to-one chat, else the notification's large icon. */
    private fun face(n: Notification, p: Parsed): android.graphics.drawable.Icon? = runCatching {
        val person = if (p.styled && !p.group) NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(n)
            ?.messages?.lastOrNull { it.person?.icon != null && it.person?.name?.toString() == p.title }?.person?.icon?.toIcon(this) else null
        person ?: n.getLargeIcon()
    }.getOrNull()

    private val namesTried = ConcurrentHashMap.newKeySet<String>()
    /** With contacts access: a one-to-one conversation with no number yet takes the number of the contact of the same name. */
    private fun learnNumber(store: Store, conv: Long, p: Parsed) {
        if (p.group || p.addr.isNotEmpty() || !Contacts.allowed(this) || !namesTried.add(p.title)) return
        if (store.conv(conv)?.addr?.isEmpty() != true) return
        Contacts.numberFor(this, p.title)?.let { store.setAddr(conv, it) }
    }

    private fun keepFace(store: Store, conv: Long, icon: android.graphics.drawable.Icon?, pkg: String, key: String) {
        val f = store.avatarFile(conv)
        // faces change rarely; look again at most twice a day
        if (f.exists() && System.currentTimeMillis() - f.lastModified() < 12 * 3600_000L) return
        // the notification's own picture, else (eumeter as home app) the picture on the chat's shortcut
        val bmp = icon?.loadDrawable(this)?.toBitmap(160, 160) ?: (if (key.startsWith("t:")) null else Launcher.icon(this, pkg, key)) ?: return
        val tmp = java.io.File(f.parentFile, f.name + ".tmp")
        tmp.outputStream().use { bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        tmp.renameTo(f)
    }

    /**
     * A picture that came with a message: the notification carries it as a
     * content address the system lets a listener read while the
     * notification lives — so it is copied in now, or never. Returns the
     * kept file's name, or null when it could not be read.
     */
    private fun keepPicture(store: Store, pkg: String, key: String, m: Incoming): String? = runCatching {
        val name = java.security.MessageDigest.getInstance("SHA-1").digest("$pkg|$key|${m.time}|${m.sender}".toByteArray())
            .joinToString("") { "%02x".format(it) }
        val f = java.io.File(store.mediaDir, name)
        if (f.exists()) return@runCatching name
        val tmp = java.io.File(store.mediaDir, "$name.tmp")
        val ok = contentResolver.openInputStream(android.net.Uri.parse(m.media))?.use { input ->
            tmp.outputStream().use { out ->
                val buf = ByteArray(64 * 1024); var total = 0L
                while (true) {
                    val r = input.read(buf); if (r < 0) break
                    total += r; if (total > MAX_PICTURE) return@use false
                    out.write(buf, 0, r)
                }
                true
            }
        } ?: false
        if (ok && tmp.renameTo(f)) name else { tmp.delete(); null }
    }.getOrNull()

    /** A conversation's live notification: its reply door, the intent that opens the thread, its mark-as-read action, offered answers. */
    private class Live(val reply: NotificationCompat.Action?, val open: PendingIntent?, val read: NotificationCompat.Action?, val suggestions: List<String>)

    companion object {
        private const val MAX_PICTURE = 12L * 1024 * 1024
        private const val TAKE_AFTER = 6000L
        private val io = Executors.newSingleThreadExecutor()
        private val live = ConcurrentHashMap<String, Live>()
        private val bySbn = ConcurrentHashMap<String, Pair<String, String>>()
        private fun liveKey(pkg: String, key: String) = "$pkg\u0000$key"

        /** Whether the system currently has the listener bound. */
        @Volatile var connected: Boolean = false
            private set

        /** Has the person granted eumessages notification access? */
        fun enabled(context: Context): Boolean =
            NotificationManagerCompat.getEnabledListenerPackages(context).contains(context.packageName)

        /** Ask the system to bind the listener when it is granted but not bound. */
        fun wake(context: Context) {
            if (!connected && enabled(context)) runCatching { requestRebind(ComponentName(context, InboxService::class.java)) }
        }

        fun canReply(pkg: String, key: String): Boolean = live[liveKey(pkg, key)]?.reply != null

        fun suggestions(pkg: String, key: String): List<String> = live[liveKey(pkg, key)]?.suggestions.orEmpty()

        fun canMarkReadThere(pkg: String, key: String): Boolean = live[liveKey(pkg, key)]?.read != null

        /** Presses the notification's own "mark as read": the app records it read and takes its notification down. */
        fun markReadThere(context: Context, pkg: String, key: String): Boolean {
            val action = live[liveKey(pkg, key)]?.read ?: return false
            return runCatching { action.actionIntent?.send(context, 0, Intent()) != null }.getOrDefault(false)
        }

        /** Sends [text] through the conversation's own notification reply action. False = the door is gone. */
        fun reply(context: Context, pkg: String, key: String, text: String): Boolean {
            val action = live[liveKey(pkg, key)]?.reply ?: return false
            val inputs = action.remoteInputs ?: return false
            return try {
                val intent = Intent()
                val results = Bundle()
                for (ri in inputs) results.putCharSequence(ri.resultKey, text)
                RemoteInput.addResultsToIntent(inputs, intent, results)
                action.actionIntent?.send(context, 0, intent) ?: return false
                true
            } catch (_: PendingIntent.CanceledException) {
                live.remove(liveKey(pkg, key)); false
            }
        }

        /** Opens the conversation in its own app (the thread itself while its notification lives, otherwise the app). */
        fun open(context: Context, pkg: String, key: String): Boolean {
            val pi = live[liveKey(pkg, key)]?.open
            if (pi != null) {
                try {
                    val opts = if (Build.VERSION.SDK_INT >= 34) ActivityOptions.makeBasic()
                        .setPendingIntentBackgroundActivityStartMode(ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED).toBundle() else null
                    pi.send(context, 0, null, null, null, null, opts)
                    return true
                } catch (_: PendingIntent.CanceledException) { }
            }
            // No live notification to open it by. Next best, in order: the home app opens the chat's own shortcut;
            // the person's contact entry for that app opens their chat; and failing both, the app itself.
            if (key.isNotEmpty() && !key.startsWith("t:") && Launcher.start(context, pkg, key)) return true
            val number = runCatching { Store.get(context).convByKey(pkg, key)?.addr }.getOrNull().orEmpty()
            if (number.isNotEmpty() && Contacts.openChat(context, pkg, number)) return true
            val launch = context.packageManager.getLaunchIntentForPackage(pkg) ?: return false
            return runCatching { context.startActivity(launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess
        }

        /** The action that takes typed text: marked as a reply where the app says so, else the first that accepts free text. */
        private fun replyAction(n: Notification): NotificationCompat.Action? {
            val all = buildList {
                for (i in 0 until NotificationCompat.getActionCount(n)) NotificationCompat.getAction(n, i)?.let { add(it) }
                addAll(NotificationCompat.WearableExtender(n).actions)
            }.filter { a -> a.actionIntent != null && a.remoteInputs?.any { it.allowFreeFormInput } == true }
            return all.firstOrNull { it.semanticAction == NotificationCompat.Action.SEMANTIC_ACTION_REPLY } ?: all.firstOrNull()
        }

        /** The action the app itself marks as "mark as read" (the one a car's screen presses). */
        private fun readAction(n: Notification): NotificationCompat.Action? = buildList {
            for (i in 0 until NotificationCompat.getActionCount(n)) NotificationCompat.getAction(n, i)?.let { add(it) }
            addAll(NotificationCompat.WearableExtender(n).actions)
            addAll(NotificationCompat.getInvisibleActions(n))
        }.firstOrNull { it.actionIntent != null && it.semanticAction == NotificationCompat.Action.SEMANTIC_ACTION_MARK_AS_READ }

        /**
         * A message notification with nobody's name on it — the app's own
         * name where the sender's would be. That is what a locked chat, or
         * an app set to keep names and content out of notifications, posts.
         */
        fun hidesContent(sbn: StatusBarNotification, appLabel: String): Boolean {
            val n = sbn.notification ?: return false
            if (sbn.isOngoing || n.flags and Notification.FLAG_GROUP_SUMMARY != 0 || n.category != Notification.CATEGORY_MESSAGE) return false
            val title = n.extras?.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty()
            return title.isEmpty() || (appLabel.isNotEmpty() && title.equals(appLabel, ignoreCase = true))
        }

        /**
         * Hands [text] to the app's own composer for this conversation: an
         * ordinary share, addressed with the conversation's sharing-shortcut
         * id (the id its notification carried). The app opens on that chat
         * with the text ready and the person presses send there. An app that
         * does not take the address shows its own chat chooser instead.
         * With nothing to hand over, just opens the conversation.
         */
        fun handOff(context: Context, pkg: String, key: String, text: String): Boolean {
            if (text.isBlank()) return open(context, pkg, key)
            val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text).setPackage(pkg)
            if (!key.startsWith("t:")) send.putExtra(Intent.EXTRA_SHORTCUT_ID, key)
            return runCatching { context.startActivity(send) }.isSuccess
        }

        private val skipCategories = setOf(
            Notification.CATEGORY_CALL, Notification.CATEGORY_TRANSPORT, Notification.CATEGORY_PROGRESS,
            Notification.CATEGORY_SERVICE, Notification.CATEGORY_ALARM, Notification.CATEGORY_MISSED_CALL,
        )
        private val phoneLike = Regex("""[+(]?[\d\s().-]{6,}""")
        private val waNumber = Regex("""(\d{6,15})@s\.whatsapp\.net""")
        private val countSuffix = Regex("""\s*\(\d+ [^)]+\)$""")

        /**
         * A notification is a message when the app says so: it uses the
         * system's messaging layout (every chat app does), or files itself
         * under "message" or "email". Group summaries ("5 new messages")
         * and ongoing ones (a call, a sync) are not messages.
         */
        fun parse(sbn: StatusBarNotification, appLabel: String = ""): Parsed? {
            val n = sbn.notification ?: return null
            if (sbn.isOngoing || n.flags and Notification.FLAG_GROUP_SUMMARY != 0) return null
            if (n.category in skipCategories) return null
            val x = n.extras ?: return null
            val plainTitle = x.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty()
            val shortcut = NotificationCompat.getShortcutId(n)
            val subText = x.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString()?.trim().orEmpty()
            // The notification's own description of itself, kept so the person can see (and copy) how an app
            // names a community, a channel, an account. Names of fields only; the messages are not repeated here.
            val described = buildString {
                fun line(k: String, v: Any?) { val t = v?.toString()?.trim(); if (!t.isNullOrEmpty()) append(k).append(": ").append(t).append('\n') }
                line("title", x.getCharSequence(Notification.EXTRA_TITLE))
                line("conversation title", x.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE))
                line("is group", if (x.containsKey(Notification.EXTRA_IS_GROUP_CONVERSATION)) x.getBoolean(Notification.EXTRA_IS_GROUP_CONVERSATION) else null)
                line("sub text", subText)
                line("summary text", x.getCharSequence(Notification.EXTRA_SUMMARY_TEXT))
                line("info text", x.getCharSequence(Notification.EXTRA_INFO_TEXT))
                line("shortcut id", shortcut)
                line("group", n.group)
                line("category", n.category)
                line("channel", n.channelId)
                line("tag", sbn.tag)
                line("layout", x.getString(Notification.EXTRA_TEMPLATE)?.substringAfterLast('$'))
            }
            val style = runCatching { NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(n) }.getOrNull()

            if (style != null) {
                val me = style.user.name?.toString()
                val convTitle = style.conversationTitle?.toString()?.trim()?.replace(countSuffix, "")?.takeIf { it.isNotEmpty() }
                val raw = style.historicMessages + style.messages
                val other = raw.lastOrNull { it.person?.name != null && it.person?.name?.toString() != me }?.person?.name?.toString()
                val title = convTitle ?: other ?: plainTitle.replace(countSuffix, "")
                if (title.isEmpty()) return null
                // A group when the app says so, or when more than one other person speaks in it. (A conversation
                // title alone does not make a group: some apps title one-to-one chats too.)
                val group = style.isGroupConversation || raw.mapNotNull { it.person?.name?.toString() }.filter { it != me }.distinct().size > 1
                // The other side's address, where the notification gives it away: WhatsApp names a one-to-one
                // chat by its number, and a sender may carry a tel: or mailto: address.
                val addr = if (group) "" else waNumber.matchEntire(shortcut.orEmpty())?.let { "+" + it.groupValues[1] }
                    ?: raw.lastOrNull { it.person?.name?.toString() != me && it.person?.uri != null }?.person?.uri?.let { u ->
                        when {
                            u.startsWith("tel:") -> u.removePrefix("tel:").filter { it.isDigit() || it == '+' }
                            u.startsWith("mailto:") -> u.removePrefix("mailto:")
                            else -> null
                        }
                    }
                    // a text-message app names an unsaved sender by the number itself
                    ?: title.takeIf { t -> phoneLike.matches(t) && t.count { it.isDigit() } >= 6 }?.filter { it.isDigit() || it == '+' }
                    ?: ""
                val messages = raw.mapNotNull { m ->
                    val who = m.person?.name?.toString()
                    val out = m.person == null || (me != null && who == me)
                    val picture = m.dataUri?.takeIf { m.dataMimeType?.startsWith("image/") == true }?.toString()
                    val text = m.text?.toString()?.takeIf { it.isNotBlank() } ?: when {
                        m.dataMimeType?.startsWith("image/") == true -> "[picture]"
                        m.dataMimeType?.startsWith("audio/") == true -> "[audio]"
                        m.dataMimeType?.startsWith("video/") == true -> "[video]"
                        m.dataMimeType != null -> "[attachment]"
                        else -> return@mapNotNull null
                    }
                    // [media] leaves here as the picture's content address; the listener swaps it for the kept file's name
                    Incoming(sender = if (out) "" else who ?: title, text = text, time = m.timestamp, out = out, media = picture)
                }
                if (messages.isEmpty()) return null
                return Parsed(key = shortcut ?: "t:$title", title = title, group = group, styled = true, messages = messages, addr = addr, context = subText, raw = described)
            }

            if (n.category != Notification.CATEGORY_MESSAGE && n.category != Notification.CATEGORY_EMAIL) return null
            val text = (x.getCharSequence(Notification.EXTRA_BIG_TEXT) ?: x.getCharSequence(Notification.EXTRA_TEXT))?.toString()?.trim().orEmpty()
            if (plainTitle.isEmpty() || text.isEmpty()) return null
            if (appLabel.isNotEmpty() && plainTitle.equals(appLabel, ignoreCase = true)) return null     // "WhatsApp: 1 new message" — nobody's words
            val time = if (n.`when` > 0) n.`when` else sbn.postTime
            return Parsed(key = shortcut ?: "t:$plainTitle", title = plainTitle, group = false, styled = false,
                messages = listOf(Incoming(sender = plainTitle, text = text, time = time, out = false)), context = subText, raw = described)
        }
    }
}
