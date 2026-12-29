package com.eumeter.euhome

import android.app.Activity
import android.app.ActivityOptions
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.service.notification.StatusBarNotification
import com.eumeter.common.FamilyContext
import com.eumeter.common.NotifBell
import com.eumeter.common.SafeFile
import com.eumeter.eulock.NotifService
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

/**
 * EUMETER'S BELL, kept by euhome's notification listener (Jim, 2026-11-20:
 * "why do we even need eumessages for the bell and notification blocking?
 * euhome also has notif control … eumeter can simply block notifs, and save
 * their content to the bell screen"). One listener, one owner: euhome does
 * the keeping and the taking down; EVERY SWITCH is in eumeter's Settings
 * (pushed here over HOME_SEAM: [NotifProvider] `bellSettings`, and again
 * on every read of the bell, so euhome acts on them while eumeter sleeps).
 *
 * The two axes (eu-common's [NotifBell] holds the rules):
 *  1. KEEPING — a history, two weeks, clearable: off / messages (emails if
 *     the person says so) / everything, calls included. Keeping takes
 *     nothing away.
 *  2. ONLY IN THE BELL — always, or while a room that asks runs its
 *     session (eumeter's FamilyContext broadcast; only sessions started on
 *     this phone count — eumeter's OwnSessions decides before it tells).
 *     What may go is taken down after it stood a moment, and the phone is
 *     kept on do-not-disturb (priority), put back only if euhome set it.
 *     When it ends and anything came: ONE gentle notification, "7 came
 *     while you were in Work", a tap opens eumeter's bell.
 *     A conversation set "always through" in eumessages overrides it
 *     (Jim, 2026-11-20): never taken down, still kept in the bell like
 *     everything else that passes ([NotifBell.Through]; the list is asked
 *     of eumessages' family seam, at most every [THROUGH_FRESH_MS]).
 *
 * WHAT IS READ: nothing while the bell keeps nothing and nothing is only in
 * the bell — the listener is then presence-only, as it always was. Kept in
 * euhome's private files (bell.json, owner-only); eumeter shows it as a
 * window and keeps none of it. The way back into each one — its app's own
 * "open" — lives while euhome runs; after that, opening one opens its app.
 */
object Bell {
    data class Item(val id: Long, val pkg: String, val title: String, val text: String, val at: Long) {
        fun json(): JSONObject = JSONObject().put("id", id).put("pkg", pkg).put("title", title).put("text", text).put("at", at)
        companion object {
            fun of(o: JSONObject) = Item(o.optLong("id"), o.optString("pkg"), o.optString("title"), o.optString("text"), o.optLong("at"))
        }
    }

    private const val KEEP_MS = 14 * 24 * 3_600_000L
    private const val MAX = 1000
    /** A notification stands this long before it is taken down (Android notes a listener that clears them the instant they come). */
    private const val TAKE_AFTER = 6000L
    internal const val CHANNEL_AFTER = "bell_after"
    private const val AFTER_ID = 4711

    private const val PREFS = "bell"
    private const val K_SETTINGS = "settings"
    private const val K_ALWAYS_SINCE = "alwaysSince"
    private const val K_ROOM = "roomOnly"
    private const val K_ROOM_SINCE = "roomSince"
    private const val K_ROOM_NAME = "roomName"
    private const val K_QUIET_OURS = "quietOurs"

    private val lock = Any()
    private val opens = ConcurrentHashMap<Long, PendingIntent>()
    private val main = Handler(Looper.getMainLooper())
    private val io = Executors.newSingleThreadExecutor()
    private val pendingTake = ConcurrentHashMap<String, Runnable>()
    @Volatile private var cache: MutableList<Item>? = null

    // "always through" conversations, as eumessages last said them (NotifBell.Through ids)
    private const val THROUGH_FRESH_MS = 30_000L
    @Volatile private var through: Set<String> = emptySet()
    @Volatile private var throughAt = 0L

    /** The always-through list, asked of eumessages again when older than [THROUGH_FRESH_MS]. Blocking: off the main thread. */
    private fun throughNow(ctx: Context): Set<String> {
        val now = System.currentTimeMillis()
        if (now - throughAt > THROUGH_FRESH_MS) {
            val reply = com.eumeter.seam.EuSeam.call(ctx, com.eumeter.common.EuApps.EUMESSAGES, NotifBell.Through.METHOD)
            when {
                reply != null -> through = NotifBell.Through.parse(reply.getString(NotifBell.Through.KEY_KEYS))
                !com.eumeter.seam.EuSeam.installed(ctx, com.eumeter.common.EuApps.EUMESSAGES) -> through = emptySet()
                // otherwise (a slow answer) the last list stands
            }
            throughAt = now
        }
        return through
    }

    /** From an always-through conversation, against eumessages' list asked afresh when stale. Blocking: off the main thread. */
    internal fun throughFresh(ctx: Context, sbn: StatusBarNotification): Boolean = isThrough(sbn, runCatching { throughNow(ctx) }.getOrDefault(through))

    /** From an always-through conversation: eumessages' own notification says so; an app's is matched against eumessages' list. */
    private fun isThrough(sbn: StatusBarNotification, list: Set<String>): Boolean {
        val n = sbn.notification ?: return false
        val ex = n.extras
        if (sbn.packageName == com.eumeter.common.EuApps.EUMESSAGES.androidPackage && ex?.getBoolean(NotifBell.Through.EXTRA, false) == true) return true
        return NotifBell.Through.matches(list, sbn.packageName, n.shortcutId,
            ex?.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE)?.toString(), ex?.getCharSequence(Notification.EXTRA_TITLE)?.toString())
    }

    private fun prefs(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private fun file(ctx: Context) = File(ctx.filesDir, "bell.json")

    // ── the settings, as eumeter last said them ────────────────────────────

    fun settings(ctx: Context): NotifBell.Settings = NotifBell.Settings.parse(prefs(ctx).getString(K_SETTINGS, null))

    /**
     * eumeter's switches arrived. Idempotent (sent on every read of the
     * bell): only a change does anything. "Always" turned off with nothing
     * else holding: what came meanwhile is said once.
     */
    fun setSettings(ctx: Context, now: NotifBell.Settings) {
        val was = settings(ctx)
        if (was == now) return
        val p = prefs(ctx)
        val alwaysSince = p.getLong(K_ALWAYS_SINCE, 0L)
        p.edit().putString(K_SETTINGS, now.format()).apply {
            if (now.always && !was.always) putLong(K_ALWAYS_SINCE, System.currentTimeMillis())
        }.apply()
        if (was.always && !now.always && !roomAsks(ctx)) afterward(ctx, alwaysSince, "")
        settle(ctx)
    }

    fun roomAsks(ctx: Context): Boolean = prefs(ctx).getBoolean(K_ROOM, false)

    /** Notifications only in the bell right now. */
    fun onlyInBell(ctx: Context): Boolean = NotifBell.onlyInBell(settings(ctx), roomAsks(ctx))

    /** Since when they show only here (0 = they don't). */
    fun since(ctx: Context): Long {
        val p = prefs(ctx)
        return when {
            roomAsks(ctx) -> p.getLong(K_ROOM_SINCE, 0L)
            settings(ctx).always -> p.getLong(K_ALWAYS_SINCE, 0L)
            else -> 0L
        }
    }

    /**
     * eumeter said where the person is (FamilyContext, from its broadcast or
     * asked for when the listener starts). The room's own "only in the bell"
     * is the consent: there is no second switch here.
     */
    fun follow(ctx: Context, now: FamilyContext) {
        // eumeter's "Hide the clock" travels with the same word (docs/ROUTINES.md §11.4)
        runCatching { Blocks.followClock(ctx, now.hideClockNow) }
        // "…and in other apps": euhome's cover over the system's clock (ClockHiding), behind its own access
        runCatching { ClockHiding.follow(ctx, now) }
        val p = prefs(ctx)
        val want = now.onlyInBellNow
        val had = p.getBoolean(K_ROOM, false)
        if (want) p.edit().putString(K_ROOM_NAME, now.roomName.orEmpty()).apply()
        if (want != had) {
            if (want) {
                p.edit().putBoolean(K_ROOM, true).putLong(K_ROOM_SINCE, now.since.takeIf { it > 0 } ?: System.currentTimeMillis()).apply()
                prepareChannel(ctx)
            } else {
                val from = p.getLong(K_ROOM_SINCE, 0L)
                val where = p.getString(K_ROOM_NAME, "").orEmpty()
                p.edit().putBoolean(K_ROOM, false).putString(K_ROOM_NAME, "").apply()
                if (!settings(ctx).always) afterward(ctx, from, where)
            }
        }
        settle(ctx)
    }

    /** Asks eumeter where the person is now (the listener starting, euhome updated). Off the main thread. */
    fun askEumeter(ctx: Context) {
        val app = ctx.applicationContext
        io.execute {
            val reply = com.eumeter.seam.EuSeam.call(app, com.eumeter.common.EuApps.EUMETER, "context") ?: return@execute
            runCatching { follow(app, FamilyContext.parse(reply.getString(FamilyContext.EXTRA_JSON))) }
        }
    }

    /** After any change: the phone's do-not-disturb brought in line. */
    fun settle(ctx: Context) {
        if (onlyInBell(ctx)) {
            prepareChannel(ctx)
            val app = ctx.applicationContext
            io.execute { runCatching { throughNow(app) } } // the always-through list in hand before the first notification
        }
        quiet(ctx, onlyInBell(ctx))
    }

    // ── the listener's part ────────────────────────────────────────────────

    /** What the rules read of one notification. */
    fun facts(sbn: StatusBarNotification): NotifBell.Facts? {
        val n = sbn.notification ?: return null
        return NotifBell.Facts(
            pkg = sbn.packageName,
            category = n.category,
            ongoing = sbn.isOngoing,
            clearable = sbn.isClearable,
            foreground = n.flags and Notification.FLAG_FOREGROUND_SERVICE != 0,
            groupSummary = n.flags and Notification.FLAG_GROUP_SUMMARY != 0,
            fullScreen = n.fullScreenIntent != null,
            mediaSession = n.extras?.containsKey(Notification.EXTRA_MEDIA_SESSION) == true,
            messagingStyle = n.extras?.getString(Notification.EXTRA_TEMPLATE) == "android.app.Notification\$MessagingStyle",
            through = isThrough(sbn, through),
        )
    }

    /** A notification came (or changed): kept, and taken down, as the settings say. */
    fun posted(svc: NotifService, sbn: StatusBarNotification) {
        if (sbn.packageName == svc.packageName) return
        // a block letting chosen people through (Quiet): their messages ring, everyone else's wait
        facts(sbn)?.let { f -> runCatching { Quiet.posted(svc, sbn, f) } }
        val s = settings(svc)
        val only = NotifBell.onlyInBell(s, roomAsks(svc))
        if (!NotifBell.reads(s, only)) return        // the bell is off: presence only, nothing read
        val f = facts(sbn) ?: return
        // eumessages' own delivery of a message the bell already kept from its app: kept once
        val relay = sbn.packageName == com.eumeter.common.EuApps.EUMESSAGES.androidPackage && NotifBell.isMessage(f)
        if (!relay && NotifBell.keeps(s, only, f)) {
            val n = sbn.notification
            val ex = n.extras
            val title = ex?.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
            val text = (ex?.getCharSequence(Notification.EXTRA_BIG_TEXT) ?: ex?.getCharSequence(Notification.EXTRA_TEXT))?.toString().orEmpty()
            if (title.isNotBlank() || text.isNotBlank()) {
                val app = svc.applicationContext
                io.execute { runCatching { add(app, sbn.packageName, title, text, sbn.postTime, n.contentIntent) } }
            }
        }
        if (only && NotifBell.takeable(f)) takeDown(svc, sbn)
    }

    /** It went (its app, the person, or euhome): no longer waiting to be taken down; a let-through copy goes with it. */
    fun removed(ctx: Context, sbn: StatusBarNotification) {
        pendingTake.remove(sbn.key)?.let { main.removeCallbacks(it) }
        Quiet.removed(ctx, sbn)
    }

    /** A message a block held (Quiet): kept here like any kept notification. Off the main thread. */
    internal fun keepHeld(ctx: Context, pkg: String, title: String, text: String, at: Long, open: PendingIntent?) {
        if (title.isNotBlank() || text.isNotBlank()) runCatching { add(ctx, pkg, title, text, at, open) }
    }

    /** A message a block held: taken off the shade after its moment, if a let-through block still runs then. */
    internal fun holdDown(svc: NotifService, sbn: StatusBarNotification) {
        val key = sbn.key
        val r = Runnable {
            pendingTake.remove(key)
            io.execute { if (Quiet.holding(svc)) runCatching { svc.cancelNotification(key) } }
        }
        pendingTake.put(key, r)?.let { main.removeCallbacks(it) }
        main.postDelayed(r, TAKE_AFTER)
    }

    private fun takeDown(svc: NotifService, sbn: StatusBarNotification) {
        val key = sbn.key
        val r = Runnable {
            pendingTake.remove(key)
            // still only in the bell when its moment comes (a session may have ended meanwhile), and the
            // conversation not set "always through" since (eumessages' list asked afresh, off the main thread)
            io.execute {
                if (onlyInBell(svc) && !isThrough(sbn, runCatching { throughNow(svc.applicationContext) }.getOrDefault(through)))
                    runCatching { svc.cancelNotification(key) }
            }
        }
        pendingTake.put(key, r)?.let { main.removeCallbacks(it) }
        main.postDelayed(r, TAKE_AFTER)
    }

    /**
     * ONLY IN THE BELL keeps the phone quiet: do-not-disturb (priority),
     * asked by the listener itself, put back only if euhome turned it on and
     * the person hasn't changed it since. Calls and alarms ring as the
     * phone's own do-not-disturb allows. No listener bound = done when it
     * binds (NotifService.onListenerConnected).
     */
    private fun quiet(ctx: Context, want: Boolean) {
        val svc = NotifService.bound() ?: return
        val p = prefs(ctx)
        runCatching {
            val cur = svc.currentInterruptionFilter
            val ours = p.getBoolean(K_QUIET_OURS, false)
            if (want && !ours) {
                if (cur == android.service.notification.NotificationListenerService.INTERRUPTION_FILTER_ALL) {
                    svc.requestInterruptionFilter(android.service.notification.NotificationListenerService.INTERRUPTION_FILTER_PRIORITY)
                    p.edit().putBoolean(K_QUIET_OURS, true).apply()
                }
            } else if (!want && ours) {
                if (cur == android.service.notification.NotificationListenerService.INTERRUPTION_FILTER_PRIORITY) svc.requestInterruptionFilter(android.service.notification.NotificationListenerService.INTERRUPTION_FILTER_ALL)
                p.edit().putBoolean(K_QUIET_OURS, false).apply()
            }
        }
    }

    /**
     * Once, on the first run of this euhome: a do-not-disturb the earlier
     * room rule (FamilyContextReceiver's "family" prefs) turned on is handed
     * to this one, so it is put back when nothing holds.
     */
    fun adoptEarlierQuiet(ctx: Context) {
        val old = ctx.getSharedPreferences("family", Context.MODE_PRIVATE)
        if (old.getBoolean("quietOurs", false)) {
            prefs(ctx).edit().putBoolean(K_QUIET_OURS, true).apply()
            old.edit().putBoolean("quietOurs", false).apply()
        }
    }

    // ── the history ────────────────────────────────────────────────────────

    private fun all(ctx: Context): MutableList<Item> = cache ?: synchronized(lock) {
        cache ?: runCatching {
            val a = JSONArray(file(ctx).readText())
            MutableList(a.length()) { Item.of(a.getJSONObject(it)) }
        }.getOrDefault(mutableListOf()).also { cache = it }
    }

    private fun save(ctx: Context, items: MutableList<Item>) {
        val now = System.currentTimeMillis()
        items.removeAll { now - it.at > KEEP_MS }
        while (items.size > MAX) items.removeAt(0)
        cache = items
        runCatching { SafeFile.writeText(file(ctx), JSONArray().apply { items.forEach { put(it.json()) } }.toString(), ownerOnly = true) }
    }

    /** In the bell, newest first; [from] = only those since then. */
    fun items(ctx: Context, from: Long = 0L): List<Item> = synchronized(lock) { all(ctx).filter { it.at >= from }.sortedByDescending { it.at } }

    private fun add(ctx: Context, pkg: String, title: String, text: String, at: Long, open: PendingIntent?) {
        synchronized(lock) {
            val items = all(ctx)
            // an app posting the same thing again (an update of one notification) keeps one row
            items.filter { it.pkg == pkg && it.title == title && it.text == text }.forEach { opens.remove(it.id) }
            items.removeAll { it.pkg == pkg && it.title == title && it.text == text }
            val id = maxOf(System.currentTimeMillis(), (items.maxOfOrNull { it.id } ?: 0) + 1)
            items.add(Item(id, pkg, title.take(200), text.take(600), at))
            open?.let { opens[id] = it }
            save(ctx, items)
        }
    }

    fun remove(ctx: Context, ids: Collection<Long>) {
        synchronized(lock) { val items = all(ctx); items.removeAll { it.id in ids }; save(ctx, items) }
        ids.forEach { opens.remove(it) }
    }

    fun clear(ctx: Context, from: Long = 0L) = remove(ctx, items(ctx, from).map { it.id })

    /**
     * Opens one where it came from — its app's own "open" while that is still
     * in hand, else its app — and lets it go from the bell. Call from an
     * activity in front (Android lets only that start another app's screen).
     */
    fun open(activity: Activity, id: Long): Boolean {
        val item = synchronized(lock) { all(activity).firstOrNull { it.id == id } } ?: return false
        val pi = opens.remove(id)
        remove(activity, listOf(id))
        // its own notification from "what went by", if it has one, goes with it
        runCatching { activity.getSystemService(NotificationManager::class.java)?.cancel(TAG_ONE + id, AFTER_ID) }
        if (pi != null) try {
            val opts = if (Build.VERSION.SDK_INT >= 34) ActivityOptions.makeBasic()
                .setPendingIntentBackgroundActivityStartMode(ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED).toBundle() else null
            pi.send(activity, 0, null, null, null, null, opts)
            return true
        } catch (_: PendingIntent.CanceledException) { }
        val launch = activity.packageManager.getLaunchIntentForPackage(item.pkg) ?: return false
        return runCatching { activity.startActivity(launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess
    }

    // ── telling the person ─────────────────────────────────────────────────

    /**
     * The one channel euhome posts on, made as soon as "only in the bell"
     * is in use, so Android can ask the person (once, on euhome's own
     * screen) whether euhome may post it.
     */
    fun prepareChannel(ctx: Context) {
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
        if (nm.getNotificationChannel(CHANNEL_AFTER) == null) runCatching {
            nm.createNotificationChannel(NotificationChannel(CHANNEL_AFTER, "What came while notifications were in the bell", NotificationManager.IMPORTANCE_DEFAULT))
        }
    }

    /** May euhome post its one notification? */
    fun canTell(ctx: Context): Boolean = ctx.getSystemService(NotificationManager::class.java)?.areNotificationsEnabled() == true

    private fun label(ctx: Context, pkg: String): String = runCatching {
        ctx.packageManager.getApplicationLabel(ctx.packageManager.getApplicationInfo(pkg, 0)).toString()
    }.getOrDefault(pkg)

    /**
     * WHAT WENT BY (Jim, 2026-11-18; one by one and only what is new since 2026-12-21, [BellAfter]): when "only in
     * the bell" ends, what came meanwhile and was NOT seen since (its app opened, eumeter's bell looked over) comes
     * back ONE BY ONE, each its own notification that opens where it came from and leaves the bell, under one short
     * summary that opens eumeter's bell. Every one of them comes back, as far as Android shows them
     * ([BellAfter.ANDROID_MOST]); what was already seen is counted in the summary and stays in the bell. Nothing if nothing is new.
     */
    fun afterward(ctx: Context, from: Long, where: String) {
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
        if (from <= 0L) return
        val came = items(ctx, from)
        if (came.isEmpty()) return
        prepareChannel(ctx)
        if (!nm.areNotificationsEnabled()) return
        // the last time's ones go first: a new summary never stands beside an old one's leftovers
        runCatching { nm.activeNotifications.filter { it.tag?.startsWith(TAG_ONE) == true || it.id == AFTER_ID }.forEach { nm.cancel(it.tag, it.id) } }
        val fresh = BellAfter.unseen(came, prefs(ctx).getLong(K_SEEN_UP_TO, 0L), resumedSince(ctx, from))
        if (fresh.isEmpty()) return
        val each = fresh.takeLast(BellAfter.ANDROID_MOST)
        val title = BellAfter.title(fresh.size, where)
        val line = BellAfter.line(came.size - fresh.size, fresh.size - each.size)
        val style = Notification.InboxStyle().setBigContentTitle(title)
        fresh.takeLast(5).reversed().forEach { style.addLine("${label(ctx, it.pkg)}: ${it.title.ifBlank { it.text }}") }
        style.setSummaryText(line)
        val open = ctx.packageManager.getLaunchIntentForPackage(com.eumeter.common.EuApps.EUMETER.androidPackage!!)
            ?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)?.putExtra(EXTRA_OPEN_BELL, true)
        val summary = Notification.Builder(ctx, CHANNEL_AFTER).setSmallIcon(R.drawable.ic_stat_bell).setColor(0xFFD4860A.toInt())
            .setContentTitle(title).setContentText(line).setStyle(style).setAutoCancel(true)
            .setGroup(GROUP_AFTER).setGroupSummary(true).setGroupAlertBehavior(Notification.GROUP_ALERT_SUMMARY)
            .apply { if (open != null) setContentIntent(PendingIntent.getActivity(ctx, AFTER_ID, open, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)) }
        // one by one: oldest first, so the newest stands on top; only the summary makes a sound
        for (it in each) {
            val tap = Intent(ctx, BellOpenActivity::class.java).putExtra(BellOpenActivity.EXTRA_ID, it.id)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            val one = Notification.Builder(ctx, CHANNEL_AFTER).setSmallIcon(R.drawable.ic_stat_bell).setColor(0xFFD4860A.toInt())
                .setContentTitle(it.title.ifBlank { label(ctx, it.pkg) })
                .setContentText(it.text).setStyle(Notification.BigTextStyle().bigText(it.text))
                .setSubText(label(ctx, it.pkg)).setWhen(it.at).setShowWhen(true).setAutoCancel(true)
                .setGroup(GROUP_AFTER).setGroupAlertBehavior(Notification.GROUP_ALERT_SUMMARY)
                .setContentIntent(PendingIntent.getActivity(ctx, (it.id and 0x7fffffff).toInt(), tap, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
            runCatching { nm.notify(TAG_ONE + it.id, AFTER_ID, one.build()) }
        }
        runCatching { nm.notify(AFTER_ID, summary.build()) }
    }

    /** Which apps came to the front since [from], and when (usage access; none without it). Only package names and times are read. */
    private fun resumedSince(ctx: Context, from: Long): Map<String, List<Long>> = runCatching {
        if (!UsageProvider.hasAccess(ctx)) return emptyMap()
        val usm = ctx.getSystemService(Context.USAGE_STATS_SERVICE) as android.app.usage.UsageStatsManager
        val events = usm.queryEvents(from, System.currentTimeMillis())
        val e = android.app.usage.UsageEvents.Event()
        val out = HashMap<String, MutableList<Long>>()
        while (events.hasNextEvent()) {
            events.getNextEvent(e)
            if (e.eventType == android.app.usage.UsageEvents.Event.ACTIVITY_RESUMED) e.packageName?.let { out.getOrPut(it) { mutableListOf() } += e.timeStamp }
        }
        out
    }.getOrDefault(emptyMap())

    /** eumeter's bell was looked over (NotifProvider `bellSeen`): what came before now is seen. */
    fun seen(ctx: Context, at: Long) {
        prefs(ctx).edit().putLong(K_SEEN_UP_TO, maxOf(at, prefs(ctx).getLong(K_SEEN_UP_TO, 0L))).apply()
    }

    private const val TAG_ONE = "bell-after-"
    private const val GROUP_AFTER = "com.eumeter.euhome.bell_after"
    private const val K_SEEN_UP_TO = "seenUpTo"

    /** eumeter's MainActivity opens its bell's drop-down when launched with this. */
    const val EXTRA_OPEN_BELL = "com.eumeter.app.OPEN_BELL"

    /** The bell for eumeter ([NotifProvider] `bell`): what is kept, how things stand, whether the listener hears. */
    fun answer(ctx: Context): Bundle {
        val s = settings(ctx)
        val listening = NotifService.connected
        if (!listening) NotifService.refreshNow(ctx)      // eumeter asking is the watchdog: a listener let go is asked back
        return Bundle().apply {
            putString("keep", s.keep)
            putBoolean("emails", s.emails)
            putBoolean("always", s.always)
            putBoolean("onlyInBell", onlyInBell(ctx))
            putBoolean("listening", listening || NotifService.connected)
            putBoolean("granted", NotifService.enabled(ctx))
            putBoolean("canTell", canTell(ctx))
            putLong("since", since(ctx))
            putString("room", if (roomAsks(ctx)) prefs(ctx).getString(K_ROOM_NAME, "").orEmpty() else "")
            putString("items", JSONArray().apply { items(ctx).forEach { put(it.json()) } }.toString())
        }
    }
}

/**
 * Opens one notification from eumeter's bell where it came from, then goes.
 * No screen of its own. Started by eumeter only (HOME_SEAM, manifest).
 */
class BellOpenActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val id = intent?.getLongExtra(EXTRA_ID, -1L) ?: -1L
        if (id >= 0) Bell.open(this, id)
        finish()
    }

    companion object { const val EXTRA_ID = "id" }
}
