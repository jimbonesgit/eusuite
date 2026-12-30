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
 * person sends from the other app (unless the app lists it in a notification
 * that is still up — then it is taken as theirs, and the conversation as
 * answered).
 *
 * WHAT A NOTIFICATION GOING OR CHANGING MEANS (the rules are in [Rules]):
 *  · the whole notification taken down by its app, or tapped open: the
 *    conversation was READ there (or on another device) — marked read here;
 *  · swiped away by the person (here, or on a watch: another listener taking
 *    it down looks the same), or taken down by eumessages itself: nothing;
 *    and an app that takes it down only to post the conversation afresh has
 *    read nothing either (Rules.readElsewhere);
 *  · still up, but a message it listed is no longer in it, or stands there
 *    as "this message was deleted": DELETED by its sender — what arrived is
 *    kept and marked, never removed;
 *  · still up, the same message with other words: EDITED — both kept.
 */
class InboxService : NotificationListenerService() {

    private val main = Handler(Looper.getMainLooper())
    private val pendingRead = ConcurrentHashMap<String, Runnable>()
    private val pendingTake = ConcurrentHashMap<String, Runnable>()

    override fun onCreate() { super.onCreate(); Notifier.attach(this) }

    override fun onListenerConnected() {
        connected = true
        instance = java.lang.ref.WeakReference(this)
        // eumeter's bell moved to euhome (2026-11-20): a do-not-disturb eumessages turned on for it is put back
        runCatching { quiet(this, false) }
        Later.arm(this)        // alarms do not outlive a restart of the phone; this service starting again is the moment to set them
        Link.start(this)       // the computer, if the person linked one
        // Whatever is in the shade right now: lands the messages that arrived
        // while eumessages was not running, and gets their reply doors back.
        // (What was held as "up" from before is forgotten first: what went while not listening went unseen, and must
        // not count as still up when a sibling goes — the shade as it is now is taken afresh.)
        runCatching { activeNotifications }.getOrNull()?.let { up -> bySbn.clear(); shown.clear(); callRows.clear(); up.forEach { take(it) } }
        // a call held as ringing or under way whose notification is no longer up ended while nobody listened (after the takes: one queue)
        io.execute { runCatching { Store.get(this).settleCalls(callRows.values.toSet()) } }
    }

    override fun onListenerDisconnected() {
        connected = false
        instance = null
        // The system drops a listener now and then (an update, a doze); ask
        // to be bound again rather than stay deaf until a reboot.
        runCatching { requestRebind(ComponentName(this, InboxService::class.java)) }
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) { if (sbn != null) take(sbn) }

    override fun onNotificationRemoved(sbn: StatusBarNotification?, rankingMap: RankingMap?, reason: Int) {
        sbn ?: return
        // a call's notification went: the call is over (or stays missed) — its row says so; its doors close
        // (on the one queue, after its landing: the row is known by then)
        callTok.remove(sbn.key)?.let { tok ->
            liveCalls.remove(tok)
            io.execute { callRows.remove(sbn.key)?.let { row -> runCatching { Store.get(this).endCall(row) } } }
            return
        }
        pendingTake.remove(sbn.key)?.let { main.removeCallbacks(it) }
        posted.remove(sbn.key)
        val removedAt = System.currentTimeMillis()
        // eumessages' own taking-down is never "read elsewhere", whatever reason the system gives it
        val ours = ourCancels.remove(sbn.key)?.let { removedAt - it < 30_000 } == true
        // A group's summary going: remembered with its reason, because its conversations then go with
        // "the summary went" as theirs — and whether that was the app (read) or a swipe (not) is known only here.
        if (sbn.notification?.let { it.flags and Notification.FLAG_GROUP_SUMMARY != 0 } == true) {
            summaryGone[sbn.groupKey] = (if (ours) Rules.OURS else reason) to removedAt
            return
        }
        val conv = bySbn.remove(sbn.key) ?: return
        val was = shown.remove(sbn.key)
        // Opened there, or the app took it down itself: it was read in the
        // app, or on another device. (A swipe away is not reading.) Apps also
        // take a notification down just to post it afresh — so wait a moment
        // and see; by then the summary's reason, if it matters, has arrived,
        // and a fresh posting of the same conversation (under any key) says nothing was read.
        // A mail app shows each mail as its own notification: one going reads that mail, and what is still up stays unread.
        if (ours || !Rules.removalMayRead(reason)) return
        val group = sbn.groupKey
        val r = Runnable {
            pendingRead.remove(sbn.key)
            val summary = summaryGone[group]?.takeIf { System.currentTimeMillis() - it.second < 10_000 }?.first
            val stillListed = bySbn.entries.filter { it.value == conv }.sumOf { shown[it.key]?.first ?: 1 }
            val posted = lastPost[liveKey(conv.first, conv.second)]
            io.execute {
                val store = Store.get(this)
                Rules.unreadAfterRemoval(store.unread(conv.first, conv.second), reason, false, summary, removedAt, posted, was?.second ?: true, stillListed,
                    newsSince = lastNews[liveKey(conv.first, conv.second)])
                    ?.let { store.leaveUnread(conv.first, conv.second, it) }
            }
        }
        pendingRead.put(sbn.key, r)?.let { main.removeCallbacks(it) }
        main.postDelayed(r, 1500)
    }

    private fun take(sbn: StatusBarNotification) {
        if (sbn.packageName == packageName) return
        // eumail's mail reaches eumessages through its seam alone (MailView), never its notifications
        if (sbn.packageName == MailView.EUMAIL_PACKAGE) return
        val store = Store.get(this)
        if (sbn.packageName in store.excluded()) return
        // A CALL (shared/Calls.kt): routed, never carried. Shown in its conversation as one row per call; never taken
        // down, never delivered again by eumessages (the app rings for itself).
        if (takeCall(sbn, store)) return
        // the dedupe rule: an app whose conversations eumessages now carries itself (OwnRoutes.supersedes)
        // …except a linked Signal's: its notifications are still read, and stand in for the link where it does not get there (signal/SignalRule).
        // And a notification from Signal means something is waiting on the link too: fetched now, not in 15 minutes.
        val linkedSignal = sbn.packageName == SIGNAL && com.eumeter.eumessages.signal.SignalLink.linked(this)
        if (!linkedSignal && OwnRoutes.supersedes(this, sbn.packageName)) return
        val label = appLabel(sbn.packageName)
        val parsed = runCatching { parse(sbn, label) }.getOrNull()
        if (parsed == null) {
            if (linkedSignal) com.eumeter.eumessages.signal.SignalLink.nudge(this)
            if (runCatching { hidesContent(sbn, label) }.getOrDefault(false)) io.execute { store.noteHidden(sbn.packageName, sbn.postTime) }
            // looked like a message and was not taken as one: how it described itself is kept for the person to see
            runCatching { passedOver(sbn, label) }.getOrNull()?.let { why -> val what = describe(sbn); io.execute { runCatching { store.noteSkipped(sbn.packageName, why, what) } } }
            return
        }
        // A category that is switched off is not recorded at all: nothing of this notification reaches the store,
        // its app's own notification is left alone, and only how it described itself (no message text) is noted.
        if (!Rules.taken(parsed.kind, store.showMessages, store.showEmails)) {
            val what = runCatching { describe(sbn) }.getOrDefault("")
            io.execute { runCatching { store.noteSkipped(sbn.packageName, Rules.offReason(parsed.kind), what) } }
            return
        }
        // What this posting says about the messages the last posting of the same notification listed.
        val now = parsed.messages.map { Rules.Sig(it.time, it.sender, it.text, it.out) }
        val before = if (parsed.styled) posted.put(sbn.key, now) else null
        // (of a linked Signal, only the link says what was taken back or edited)
        val change = if (linkedSignal) null else before?.let { Rules.compare(it, now) }?.takeIf { !it.nothing }
        pendingRead.remove(sbn.key)?.let { main.removeCallbacks(it) }
        val n = sbn.notification
        bySbn[sbn.key] = sbn.packageName to parsed.key
        shown[sbn.key] = parsed.messages.count { !it.out } to parsed.styled
        val postedAt = System.currentTimeMillis()
        lastPost[liveKey(sbn.packageName, parsed.key)] = postedAt
        // a picture the notification shows as its big picture, when no message carried one of its own
        val bigPicture = if (parsed.messages.none { it.media != null }) runCatching { bigPicture(n) }.getOrNull() else null
        val reply = replyAction(n)
        live[liveKey(sbn.packageName, parsed.key)] = Live(reply, n.contentIntent, readAction(n), suggestions(sbn, reply), reactActions(n))
        Link.poke()
        val face = face(n, parsed)
        val senderFaces = if (parsed.group && parsed.styled) runCatching { senderIcons(n) }.getOrDefault(emptyList()) else emptyList()
        // an app's silent notification (a muted chat it still shows) stays silent when eumessages delivers it
        val quiet = runCatching { Ranking().let { currentRanking?.getRanking(sbn.key, it) == true && it.importance < android.app.NotificationManager.IMPORTANCE_DEFAULT } }.getOrDefault(false)
        io.execute {
            runCatching {
                // several pictures alike (sent together, in one second) are kept as several files (Landing.nth)
                val alike = parsed.messages.map { Rules.Sig(it.time, it.sender, it.text, it.out) }
                var withPictures = parsed.copy(messages = parsed.messages.mapIndexed { i, m -> m.media?.let { m.copy(media = keepPicture(store, sbn.packageName, parsed.key, m, Landing.nth(alike, i))) } ?: m })
                if (bigPicture != null) withPictures.messages.withIndex().filter { !it.value.out }.maxByOrNull { it.value.time }?.let { (i, last) ->
                    val kept = keepBitmap(store, sbn.packageName, parsed.key, last, bigPicture, Landing.nth(alike, i))
                    if (kept != null) withPictures = withPictures.copy(messages = withPictures.messages.map { if (it === last) it.copy(media = kept) else it })
                }
                val shownAs = { landed: Landed ->
                    if (reply != null) store.noteAnswers(sbn.packageName)       // "Reply here" on the app's place
                    if (landed.fresh > 0) lastNews[liveKey(sbn.packageName, parsed.key)] = postedAt
                    keepFace(store, landed.conv, face, sbn.packageName, parsed.key)
                    keepSenderFaces(store, landed.conv, senderFaces)
                    learnNumber(store, landed.conv, parsed)
                    if (landed.fresh > 0) Notifier.publish(this, store, landed.conv)
                    // a one-time code just arrived: offered to the computer's login fill, when eusync's Nearby carries codes (Codes)
                    if (landed.fresh > 0) Codes.offer(this, landed.conv, label, withPictures)
                    // (eumeter's bell and "only in the bell" are euhome's since 2026-11-20, every switch in eumeter.)
                    if (store.deliver && Notifier.allowed(this)) {
                        // Straight through, or held for the next round: a conversation the person marked "always through" is never held.
                        if (landed.fresh > 0) {
                            if (Later.holding(store) && store.conv(landed.conv)?.notify != 2) { Later.hold(store, sbn.packageName + parsed.key); Later.arm(this) }
                            else Notifier.post(this, store, landed.conv, quiet = quiet)
                        }
                        // Taken down only after it has stood a few seconds (Android notes a listener that clears
                        // notifications the instant they change), and after its pictures were read in — they can
                        // be read only while it is up. Its reply and open doors stay in hand.
                        if (store.takeOver) takeDown(sbn)
                    }
                }
                if (linkedSignal) com.eumeter.eumessages.signal.SignalLink.heard(this, withPictures, shownAs)
                else shownAs(store.ingest(sbn.packageName, withPictures, change))
            }
            store.bump()
        }
    }

    /**
     * A call or a voice channel in this notification: landed as its row, with the notification's own doors (answer,
     * decline, back to the call) kept while it is up. False = not a call; the notification goes on as before.
     */
    private fun takeCall(sbn: StatusBarNotification, store: Store): Boolean {
        if (sbn.packageName.startsWith("com.eumeter.")) return false        // the family's own (eutime's alarms, eumeter's timers) are not calls
        val n = sbn.notification ?: return false
        if (n.flags and Notification.FLAG_GROUP_SUMMARY != 0) return false
        val label = appLabel(sbn.packageName)
        val seen = runCatching { callSeen(sbn) }.getOrNull() ?: return false
        val call = Calls.read(seen, label) ?: return false
        // calls follow the messages switch: off = not recorded
        if (!store.showMessages) return true
        val x = n.extras
        val shortcut = NotificationCompat.getShortcutId(n)
        val group = x?.getBoolean(Notification.EXTRA_IS_GROUP_CONVERSATION) == true
        val title = if (call.isRoom) listOf(call.place, call.room).firstOrNull { it.isNotBlank() } ?: label else call.who
        val key = when {
            call.isRoom -> "voice:" + listOf(call.place, call.room).joinToString("/")
            shortcut != null -> shortcut
            else -> null
        }
        val addr = Calls.number(seen, call).ifBlank { waNumber.matchEntire(shortcut.orEmpty())?.let { "+" + it.groupValues[1] }.orEmpty() }
        @Suppress("DEPRECATION")
        fun pi(k: String) = x?.get(k) as? PendingIntent
        val acts = allActions(n)
        fun act(words: Set<String>) = acts.firstOrNull { it.title?.toString()?.trim()?.lowercase() in words }?.actionIntent
        liveCalls[call.tok] = LiveCall(
            answer = pi("android.answerIntent") ?: act(setOf("answer", "accept", "join", "pick up")),
            decline = pi("android.declineIntent") ?: act(setOf("decline", "reject", "dismiss call", "ignore")),
            hangUp = pi("android.hangUpIntent") ?: act(setOf("hang up", "end call", "leave", "disconnect")),
            open = n.contentIntent,
            back = act(setOf("call back", "callback", "call")),
        )
        callTok.put(sbn.key, call.tok)?.takeIf { it != call.tok }?.let { liveCalls.remove(it) }
        val at = seen.begin
        io.execute {
            runCatching {
                val row = store.ingestCall(sbn.packageName, key, title, addr, group || call.isRoom, call, at)
                if (row >= 0) callRows[sbn.key] = row
            }
        }
        return true
    }

    /**
     * Takes an app's notification down once it has stood a moment (Android
     * notes a listener that clears notifications the instant they change).
     */
    private fun takeDown(sbn: StatusBarNotification) {
        val r = Runnable { pendingTake.remove(sbn.key); ourCancels[sbn.key] = System.currentTimeMillis(); runCatching { cancelNotification(sbn.key) } }
        pendingTake.put(sbn.key, r)?.let { main.removeCallbacks(it) }
        main.postDelayed(r, TAKE_AFTER)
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

    /** In a group: each sender's picture, as the notification gives it with their messages (GroupFaces). */
    private fun senderIcons(n: Notification): List<Pair<String, androidx.core.graphics.drawable.IconCompat>> {
        val style = NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(n) ?: return emptyList()
        val user = sender(style.user)
        val raw = style.historicMessages + style.messages
        val names = raw.map { m -> sender(m.person).takeIf { !Rules.isSelf(it, user) }?.name }
        return GroupFaces.wanted(names, raw.map { it.person?.icon != null }).mapNotNull { (name, i) -> raw[i].person?.icon?.let { name to it } }
    }

    /** Keeps each group sender's face, small; refreshed at most twice a day; at most GroupFaces.PER_CONV per conversation. */
    private fun keepSenderFaces(store: Store, conv: Long, icons: List<Pair<String, androidx.core.graphics.drawable.IconCompat>>) {
        if (icons.isEmpty()) return
        val now = System.currentTimeMillis()
        for ((name, icon) in icons) runCatching {
            val f = store.senderFace(conv, name)
            if (f.exists() && now - f.lastModified() < GroupFaces.FRESH_MS) return@runCatching
            val bmp = icon.loadDrawable(this)?.toBitmap(96, 96) ?: return@runCatching
            val tmp = java.io.File(f.parentFile, f.name + ".tmp")
            tmp.outputStream().use { bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
            if (!tmp.renameTo(f)) tmp.delete()
        }
        val kept = store.senderFaces(conv).associate { it.name to it.lastModified() }
        for (gone in GroupFaces.overflow(kept)) java.io.File(store.senderDir, gone).delete()
    }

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

    /** The picture a notification shows large (the big-picture layout): the bitmap itself travels in the notification. */
    private fun bigPicture(n: Notification): android.graphics.Bitmap? {
        val x = n.extras ?: return null
        @Suppress("DEPRECATION")
        (x.getParcelable(Notification.EXTRA_PICTURE) as? android.graphics.Bitmap)?.let { return it }
        if (Build.VERSION.SDK_INT >= 31) @Suppress("DEPRECATION") (x.getParcelable(Notification.EXTRA_PICTURE_ICON) as? android.graphics.drawable.Icon)
            ?.loadDrawable(this)?.let { d -> if (d.intrinsicWidth > 0 && d.intrinsicHeight > 0) return d.toBitmap() }
        return null
    }

    private fun pictureName(pkg: String, key: String, m: Incoming, nth: Int) = pictureName(pkg, key, m.time, m.sender, nth)

    /** Keeps a picture that came as a bitmap. Returns the kept file's name. */
    private fun keepBitmap(store: Store, pkg: String, key: String, m: Incoming, bmp: android.graphics.Bitmap, nth: Int): String? = runCatching {
        val name = pictureName(pkg, key, m, nth)
        val f = java.io.File(store.mediaDir, name)
        if (f.exists()) return@runCatching name
        val tmp = java.io.File(store.mediaDir, "$name.tmp")
        tmp.outputStream().use { bmp.compress(android.graphics.Bitmap.CompressFormat.JPEG, 92, it) }
        if (tmp.renameTo(f)) name else { tmp.delete(); null }
    }.getOrNull()

    /**
     * A picture that came with a message: the notification carries it as a
     * content address the system lets a listener read while the
     * notification lives — so it is copied in now, or never. Returns the
     * kept file's name, or null when it could not be read.
     */
    private fun keepPicture(store: Store, pkg: String, key: String, m: Incoming, nth: Int): String? = runCatching {
        val name = pictureName(pkg, key, m, nth)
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
    private class Live(
        val reply: NotificationCompat.Action?, val open: PendingIntent?, val read: NotificationCompat.Action?, val suggestions: List<String>,
        /** The notification's own reaction buttons, if it has any (label → button). */
        val reacts: List<Pair<String, NotificationCompat.Action>> = emptyList(),
    )

    companion object {
        /** The file a message's picture is kept under. [nth] = which of several alike (photos sent together in one second): 0 keeps the name pictures always had. */
        internal fun pictureName(pkg: String, key: String, time: Long, sender: String, nth: Int = 0) =
            java.security.MessageDigest.getInstance("SHA-1").digest(("$pkg|$key|$time|$sender" + if (nth > 0) "|$nth" else "").toByteArray()).joinToString("") { "%02x".format(it) }

        /** What [pkg]'s notifications that are up list, by conversation. */
        fun listed(pkg: String): List<Parsed> = posted.entries.mapNotNull { (sbn, sigs) ->
            bySbn[sbn]?.takeIf { it.first == pkg }?.let { (_, key) -> Parsed(key, "", group = false, styled = true, messages = sigs.map { Incoming(it.sender, it.text, it.time, it.out) }) }
        }

        private const val MAX_PICTURE = 12L * 1024 * 1024
        private const val TAKE_AFTER = 6000L
        private val io = Executors.newSingleThreadExecutor()
        private val live = ConcurrentHashMap<String, Live>()
        private val bySbn = ConcurrentHashMap<String, Pair<String, String>>()
        /** Each message notification that is up (its key): how many messages from others it lists, and whether in the messaging layout. */
        private val shown = ConcurrentHashMap<String, Pair<Int, Boolean>>()
        /** The messages each notification that is up listed when it was last posted (its key → the list). */
        private val posted = ConcurrentHashMap<String, List<Rules.Sig>>()
        /** Group summaries that went: the group's key → (why, when). */
        private val summaryGone = ConcurrentHashMap<String, Pair<Int, Long>>()
        /** Notifications eumessages itself just took down (key → when): their going is never "read elsewhere". */
        private val ourCancels = ConcurrentHashMap<String, Long>()
        /** When each conversation (liveKey) was last posted by its app: a posting after a removal voids "read there". */
        private val lastPost = ConcurrentHashMap<String, Long>()
        /** When each conversation last brought news (a message not seen before): news after a removal = the app replaced its notification, nothing was read. */
        private val lastNews = ConcurrentHashMap<String, Long>()
        private fun liveKey(pkg: String, key: String) = "$pkg\u0000$key"

        /** A call's notification's own doors, while it is up (by the call's token). */
        private class LiveCall(val answer: PendingIntent?, val decline: PendingIntent?, val hangUp: PendingIntent?, val open: PendingIntent?, val back: PendingIntent?)
        private val liveCalls = ConcurrentHashMap<String, LiveCall>()
        /** Each call notification that is up (its key): the call's token, and the row it landed as. */
        private val callTok = ConcurrentHashMap<String, String>()
        private val callRows = ConcurrentHashMap<String, Long>()

        /** Which of a call's own doors are open now: answer, decline, hang up, back to it, call back (in that order). */
        fun callDoors(tok: String): List<Boolean> = liveCalls[tok].let { listOf(it?.answer != null, it?.decline != null, it?.hangUp != null, it?.open != null, it?.back != null) }
        const val ANSWER = 0; const val DECLINE = 1; const val HANG_UP = 2; const val OPEN = 3; const val BACK = 4

        /** Presses one of the call notification's own doors: the app does the rest, in itself. False = the door has gone. */
        fun pressCall(context: Context, tok: String, which: Int): Boolean {
            val l = liveCalls[tok] ?: return false
            val pi = when (which) { ANSWER -> l.answer; DECLINE -> l.decline; HANG_UP -> l.hangUp; OPEN -> l.open; else -> l.back } ?: return false
            return try {
                val opts = if (Build.VERSION.SDK_INT >= 34) ActivityOptions.makeBasic()
                    .setPendingIntentBackgroundActivityStartMode(ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED).toBundle() else null
                pi.send(context, 0, null, null, null, null, opts); true
            } catch (_: PendingIntent.CanceledException) { false }
        }

        private fun allActions(n: Notification): List<NotificationCompat.Action> = buildList {
            for (i in 0 until NotificationCompat.getActionCount(n)) NotificationCompat.getAction(n, i)?.let { add(it) }
            addAll(NotificationCompat.WearableExtender(n).actions)
        }

        /** The notification's fields as Calls reads them (plain values: the rules live in shared/Calls.kt). */
        fun callSeen(sbn: StatusBarNotification): Calls.Seen? {
            val n = sbn.notification ?: return null
            val x = n.extras ?: return null
            @Suppress("DEPRECATION")
            val person = x.get("android.callPerson")
            val (pName, pUri) = when {
                Build.VERSION.SDK_INT >= 28 && person is android.app.Person -> person.name?.toString() to person.uri
                person is Bundle -> person.getCharSequence("name")?.toString() to person.getString("uri")
                else -> null to null
            }
            fun t(k: String) = x.getCharSequence(k)?.toString()?.trim().orEmpty()
            return Calls.Seen(
                pkg = sbn.packageName, category = n.category, template = x.getString(Notification.EXTRA_TEMPLATE), callType = x.getInt("android.callType", 0),
                ongoing = sbn.isOngoing, title = t(Notification.EXTRA_TITLE), text = t(Notification.EXTRA_TEXT), subText = t(Notification.EXTRA_SUB_TEXT),
                person = pName, personUri = pUri, actions = allActions(n).mapNotNull { it.title?.toString() },
                hasAnswer = x.containsKey("android.answerIntent"), hasHangUp = x.containsKey("android.hangUpIntent"),
                chronometer = x.getBoolean(Notification.EXTRA_SHOW_CHRONOMETER), channel = n.channelId,
                more = listOfNotNull(sbn.tag, NotificationCompat.getShortcutId(n), n.group, t(Notification.EXTRA_BIG_TEXT), t(Notification.EXTRA_INFO_TEXT), t(Notification.EXTRA_SUMMARY_TEXT)),
                key = sbn.key, begin = if (n.`when` > 0) n.`when` else sbn.postTime,
            )
        }

        /** Whether the system currently has the listener bound. */
        @Volatile var connected: Boolean = false
            private set
        @Volatile private var instance: java.lang.ref.WeakReference<InboxService>? = null

        /**
         * Do-not-disturb that this listener asked for, put back only if
         * eumessages turned it on and the person hasn't changed it since. Once
         * eumeter's "only in the bell" (2026-11-18..20); since the bell moved to
         * euhome only ever called with false, so a phone left quiet by the
         * earlier eumessages is released when the listener binds.
         */
        fun quiet(ctx: Context, want: Boolean) {
            val svc = instance?.get() ?: return
            val store = Store.get(ctx)
            runCatching {
                val cur = svc.currentInterruptionFilter
                if (want && !store.quietOurs) {
                    if (cur == INTERRUPTION_FILTER_ALL) { svc.requestInterruptionFilter(INTERRUPTION_FILTER_PRIORITY); store.quietOurs = true }
                } else if (!want && store.quietOurs) {
                    if (cur == INTERRUPTION_FILTER_PRIORITY) svc.requestInterruptionFilter(INTERRUPTION_FILTER_ALL)
                    store.quietOurs = false
                }
            }
        }

        /** Has the person granted eumessages notification access? */
        fun enabled(context: Context): Boolean =
            NotificationManagerCompat.getEnabledListenerPackages(context).contains(context.packageName)

        /** Ask the system to bind the listener when it is granted but not bound. */
        fun wake(context: Context) {
            if (!connected && enabled(context)) runCatching { requestRebind(ComponentName(context, InboxService::class.java)) }
        }

        fun canReply(pkg: String, key: String): Boolean =
            if (OwnRoutes.owns(pkg, key)) OwnRoutes.canSend(pkg, key) else canAnswer(pkg, key) || com.eumeter.eumessages.web.WaWeb.canSend(pkg)

        /** Whether the conversation has a notification up that takes an answer. */
        fun canAnswer(pkg: String, key: String): Boolean = live[liveKey(pkg, key)]?.reply != null

        fun suggestions(pkg: String, key: String): List<String> = live[liveKey(pkg, key)]?.suggestions.orEmpty()

        /** The labels of the conversation's notification's own reaction buttons (most apps have none). */
        fun reactButtons(pkg: String, key: String): List<String> = live[liveKey(pkg, key)]?.reacts?.map { it.first }.orEmpty()

        /**
         * Presses the notification's own reaction button [label]. What it reacts to is the app's choice (in
         * practice the message the notification is showing). False = the button is gone.
         */
        fun pressReaction(context: Context, pkg: String, key: String, label: String): Boolean {
            val action = live[liveKey(pkg, key)]?.reacts?.firstOrNull { it.first == label }?.second ?: return false
            return try { action.actionIntent?.send(context, 0, Intent()) != null } catch (_: PendingIntent.CanceledException) { false }
        }

        fun canMarkReadThere(pkg: String, key: String): Boolean = live[liveKey(pkg, key)]?.read != null

        /** Presses the notification's own "mark as read": the app records it read and takes its notification down. */
        fun markReadThere(context: Context, pkg: String, key: String): Boolean {
            val action = live[liveKey(pkg, key)]?.read ?: return false
            return runCatching { action.actionIntent?.send(context, 0, Intent()) != null }.getOrDefault(false)
        }

        /** Sends [text] through the conversation's own notification reply action. False = the door is gone. */
        fun reply(context: Context, pkg: String, key: String, text: String): Boolean {
            // a conversation eumessages carries itself (text messages as the SMS app, a linked Signal) goes its own way
            if (OwnRoutes.owns(pkg, key)) return OwnRoutes.send(context, pkg, key, text)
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
            if (openChat(context, pkg, key)) return true
            val launch = context.packageManager.getLaunchIntentForPackage(pkg) ?: return false
            return runCatching { context.startActivity(launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess
        }

        /** Opens THAT VERY CHAT in its own app; false = the app can't be opened at it from here (it may still open at its front page: [open]). */
        fun openChat(context: Context, pkg: String, key: String): Boolean {
            if (pkg == Sms.PKG) return handOff(context, pkg, key, "")      // no such package: the phone's SMS app, at this number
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
            return number.isNotEmpty() && Contacts.openChat(context, pkg, number)
        }

        /** The action that takes typed text: marked as a reply where the app says so, else the first that accepts free text. */
        private fun replyAction(n: Notification): NotificationCompat.Action? {
            val all = buildList {
                for (i in 0 until NotificationCompat.getActionCount(n)) NotificationCompat.getAction(n, i)?.let { add(it) }
                addAll(NotificationCompat.WearableExtender(n).actions)
            }.filter { a -> a.actionIntent != null && a.remoteInputs?.any { it.allowFreeFormInput } == true }
            return all.firstOrNull { it.semanticAction == NotificationCompat.Action.SEMANTIC_ACTION_REPLY } ?: all.firstOrNull()
        }

        /** The notification's own buttons that react (a 👍, an action marked "thumbs up"): [Rules.reactionButton] decides. */
        private fun reactActions(n: Notification): List<Pair<String, NotificationCompat.Action>> = buildList {
            for (i in 0 until NotificationCompat.getActionCount(n)) NotificationCompat.getAction(n, i)?.let { add(it) }
            addAll(NotificationCompat.WearableExtender(n).actions)
            addAll(NotificationCompat.getInvisibleActions(n))
        }.mapNotNull { a ->
            if (a.actionIntent == null) return@mapNotNull null
            Rules.reactionButton(a.title?.toString(), a.semanticAction, a.remoteInputs?.isNotEmpty() == true)?.let { it to a }
        }.distinctBy { it.first }

        /** The action the app itself marks as "mark as read" (the one a car's screen presses). */
        private fun readAction(n: Notification): NotificationCompat.Action? = buildList {
            for (i in 0 until NotificationCompat.getActionCount(n)) NotificationCompat.getAction(n, i)?.let { add(it) }
            addAll(NotificationCompat.WearableExtender(n).actions)
            addAll(NotificationCompat.getInvisibleActions(n))
        }.firstOrNull { it.actionIntent != null && Rules.readButton(it.title?.toString(), it.semanticAction, it.remoteInputs?.isNotEmpty() == true) }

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
            // Texts brought in while another app is the phone's SMS app are filed under eumessages' own name for
            // them (Sms.PKG), which is no package: the words go to the phone's SMS app, addressed to the number.
            if (pkg == Sms.PKG) {
                val addr = runCatching { Store.get(context).convByKey(pkg, key)?.addr }.getOrNull().orEmpty()
                if (addr.isBlank()) return false
                val send = Intent(Intent.ACTION_SENDTO, android.net.Uri.fromParts("smsto", addr, null))
                    .putExtra("sms_body", text).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                val theirs = runCatching { android.provider.Telephony.Sms.getDefaultSmsPackage(context) }.getOrNull()
                if (theirs != null && theirs != context.packageName) send.setPackage(theirs)
                return runCatching { context.startActivity(send) }.isSuccess
            }
            // A conversation started here (under New) that its app has not yet named: the app's own link to that number's chat.
            if (key.startsWith("t:")) {
                val addr = runCatching { Store.get(context).convByKey(pkg, key)?.addr }.getOrNull().orEmpty()
                if (addr.isNotEmpty() && startChat(context, pkg, addr, text)) return true
            }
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
            val kind = Rules.kind(sbn.packageName, n.category)
            val style = runCatching { NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(n) }.getOrNull()

            if (style != null) {
                val user = sender(style.user)
                val convTitle = style.conversationTitle?.toString()?.trim()?.replace(countSuffix, "")?.takeIf { it.isNotEmpty() }
                val raw = style.historicMessages + style.messages
                val senders = raw.map { sender(it.person) }
                // Whose each message is. In a one-to-one chat anyone speaking who is not the other side is the person
                // themselves, whatever name the app gave them there.
                val named = senders.filter { it.hasPerson && !Rules.isSelf(it, user) }.mapNotNull { it.name }
                val with = Rules.oneToOneWith(style.isGroupConversation, convTitle, plainTitle.replace(countSuffix, ""), named)
                val self = senders.map { Rules.isSelf(it, user, with) }
                val others = raw.indices.filter { !self[it] }.mapNotNull { senders[it].name }
                val title = convTitle ?: others.lastOrNull() ?: plainTitle.replace(countSuffix, "")
                if (title.isEmpty()) return null
                // A group when the app says so, or when more than one other person speaks in it. (A conversation
                // title alone does not make a group: some apps title one-to-one chats too.)
                val group = style.isGroupConversation || others.distinct().size > 1
                // The other side's address, where the notification gives it away: WhatsApp names a one-to-one
                // chat by its number, and a sender may carry a tel: or mailto: address.
                val addr = if (group) "" else waNumber.matchEntire(shortcut.orEmpty())?.let { "+" + it.groupValues[1] }
                    ?: raw.indices.lastOrNull { !self[it] && raw[it].person?.uri != null }?.let { raw[it].person?.uri }?.let { u ->
                        when {
                            u.startsWith("tel:") -> u.removePrefix("tel:").filter { it.isDigit() || it == '+' }
                            u.startsWith("mailto:") -> u.removePrefix("mailto:")
                            else -> null
                        }
                    }
                    // a text-message app names an unsaved sender by the number itself
                    ?: title.takeIf { t -> phoneLike.matches(t) && t.count { it.isDigit() } >= 6 }?.filter { it.isDigit() || it == '+' }
                    ?: ""
                val messages = raw.mapIndexedNotNull { i, m ->
                    val out = self[i]
                    val picture = m.dataUri?.takeIf { m.dataMimeType?.startsWith("image/") == true }?.toString()
                    val text = m.text?.toString()?.takeIf { it.isNotBlank() } ?: when {
                        m.dataMimeType?.startsWith("image/") == true -> "[picture]"
                        m.dataMimeType?.startsWith("audio/") == true -> "[audio]"
                        m.dataMimeType?.startsWith("video/") == true -> "[video]"
                        m.dataMimeType != null -> "[attachment]"
                        else -> return@mapIndexedNotNull null
                    }
                    // [media] leaves here as the picture's content address; the listener swaps it for the kept file's name
                    Incoming(sender = if (out) "" else senders[i].name ?: title, text = text, time = m.timestamp, out = out, media = picture)
                }
                if (messages.isEmpty()) return null
                // what stands under the title, from whichever of its fields holds it: for a group it may be its community
                val under = if (!group) subText else Communities.line(title, subText, x.getCharSequence(Notification.EXTRA_SUMMARY_TEXT)?.toString().orEmpty(),
                    // (a title made of the group and who speaks, "Choir: Tom", never reads as one: its second part is not this group)
                    plainTitle.takeIf { convTitle != null }.orEmpty(), appLabel, senders.mapNotNull { it.name })
                return Parsed(key = shortcut ?: "t:$title", title = title, group = group, styled = true, messages = messages, addr = addr, context = under, raw = describe(sbn), kind = kind)
            }

            if (n.category != Notification.CATEGORY_MESSAGE && n.category != Notification.CATEGORY_EMAIL) return null
            val text = (x.getCharSequence(Notification.EXTRA_BIG_TEXT) ?: x.getCharSequence(Notification.EXTRA_TEXT))?.toString()?.trim().orEmpty()
            if (plainTitle.isEmpty() || text.isEmpty()) return null
            if (Rules.isDigest(plainTitle, x.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)?.isNotEmpty() == true)) return null   // "3 new messages": a digest, nobody's words
            if (appLabel.isNotEmpty() && plainTitle.equals(appLabel, ignoreCase = true)) return null     // "WhatsApp: 1 new message" — nobody's words
            // the time the app wrote on it when that could be true, else when it was posted (MailTime: a mail app may
            // write the mail's own date there, and a mail's date is whatever its sender claimed)
            val time = MailTime.shown(n.`when`, sbn.postTime, System.currentTimeMillis())
            return Parsed(key = shortcut ?: "t:$plainTitle", title = plainTitle, group = false, styled = false,
                messages = listOf(Incoming(sender = plainTitle, text = text, time = time, out = false)), context = subText, raw = describe(sbn), kind = kind)
        }

        private fun sender(p: androidx.core.app.Person?) = Rules.Sender(p != null, p?.name?.toString(), p?.key, p?.uri)

        /**
         * The notification's own description of itself, kept so the person
         * can see (and copy) how an app names a community, a channel, an
         * account, and who it says is speaking. Names of fields and people
         * only; the messages are not repeated here.
         */
        fun describe(sbn: StatusBarNotification): String = buildString {
            val n = sbn.notification ?: return@buildString
            val x = n.extras ?: return@buildString
            fun line(k: String, v: Any?) { val t = v?.toString()?.trim(); if (!t.isNullOrEmpty()) append(k).append(": ").append(t).append('\n') }
            line("title", x.getCharSequence(Notification.EXTRA_TITLE))
            line("conversation title", x.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE))
            line("is group", if (x.containsKey(Notification.EXTRA_IS_GROUP_CONVERSATION)) x.getBoolean(Notification.EXTRA_IS_GROUP_CONVERSATION) else null)
            line("sub text", x.getCharSequence(Notification.EXTRA_SUB_TEXT))
            line("summary text", x.getCharSequence(Notification.EXTRA_SUMMARY_TEXT))
            line("info text", x.getCharSequence(Notification.EXTRA_INFO_TEXT))
            line("shortcut id", NotificationCompat.getShortcutId(n))
            line("group", n.group)
            line("category", n.category)
            line("channel", n.channelId)
            line("tag", sbn.tag)
            line("layout", x.getString(Notification.EXTRA_TEMPLATE)?.substringAfterLast('$'))
            if (n.flags and Notification.FLAG_GROUP_SUMMARY != 0) line("group summary", true)
            runCatching { NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(n) }.getOrNull()?.let { style ->
                line("user (you)", style.user.name ?: "(no name)")
                val all = style.historicMessages + style.messages
                line("speakers", all.map { it.person?.name?.toString() ?: "(nobody: you)" }.distinct().joinToString(" | "))
                line("messages listed", all.size)
            }
        }

        /** Apps that are certainly for messages: one of their notifications that is not taken as a message is worth a look. */
        private val chatApps = setOf("com.whatsapp", "com.whatsapp.w4b", "org.thoughtcrime.securesms", "org.telegram.messenger", "com.google.android.apps.messaging")

        /**
         * Why a notification that looked like a message was not taken as
         * one, or null when it plainly is not a message (a call, a sync, a
         * group's "5 new messages" summary).
         */
        fun passedOver(sbn: StatusBarNotification, appLabel: String): String? {
            val n = sbn.notification ?: return null
            if (sbn.isOngoing || n.flags and Notification.FLAG_GROUP_SUMMARY != 0 || n.category in skipCategories) return null
            val x = n.extras ?: return null
            val styled = x.getString(Notification.EXTRA_TEMPLATE)?.endsWith("MessagingStyle") == true
            val filed = n.category == Notification.CATEGORY_MESSAGE || n.category == Notification.CATEGORY_EMAIL
            if (!styled && !filed && sbn.packageName !in chatApps) return null
            val title = x.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty()
            return when {
                styled -> "It uses the messaging layout, but lists no message with words or a title to file it under."
                !filed -> "It is not in the messaging layout and does not file itself under “message”."
                title.isEmpty() -> "It has no title."
                Rules.isDigest(title, x.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)?.isNotEmpty() == true) -> "It is a digest of several messages (“$title”), not one message."
                appLabel.isNotEmpty() && title.equals(appLabel, ignoreCase = true) -> "Its title is the app's own name: nobody's words."
                else -> "It carries no text."
            }
        }
    }
}
