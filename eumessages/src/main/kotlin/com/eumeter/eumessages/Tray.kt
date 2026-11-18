package com.eumeter.eumessages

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
import android.service.notification.StatusBarNotification
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.eumeter.common.SafeFile
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * EUMETER'S BELL, kept here (Jim, 2026-11-18). Two settings, apart:
 *
 *  1. KEEPING — the bell holds a history of notifications, clearable:
 *     off / messages (emails only if the person says so) / everything,
 *     calls and alarms included. Not tied to rooms: it is eumeter's bell
 *     across the whole phone. Keeping takes nothing away — a notification
 *     still arrives as it always does, and is ALSO in the bell.
 *
 *  2. ONLY IN THE BELL — whether notifications show anywhere else. On
 *     (always, or while a room that asks runs its session): each is taken
 *     down as it comes, kept in the bell, and the phone is kept quiet
 *     (do-not-disturb, asked by eumessages' own notification listener), so
 *     nothing pops up or sounds. Calls and alarms ring as the phone's own
 *     do-not-disturb allows; anything ongoing (media, navigation, timers)
 *     stays. When it ends, nothing is re-posted: it is all in the bell.
 *
 * eumeter shows the bell; eumessages does the keeping, because only it has
 * notification access. eumeter asks every few seconds while in front and
 * hears whether eumessages is listening; asking wakes a listener that the
 * system let go (InboxService.wake).
 *
 * Kept in eumessages' private files (tray.json), two weeks at most. The
 * way back into each one — its app's own "open" — lives while eumessages
 * runs; after that, opening one opens its app.
 */
object Tray {
    data class Item(
        val id: Long,
        val pkg: String,
        val title: String,
        val text: String,
        val at: Long,
        /** eumessages' conversation, for a message (-1 = any other notification). */
        val conv: Long = -1,
    ) {
        fun json(): JSONObject = JSONObject().put("id", id).put("pkg", pkg).put("title", title).put("text", text).put("at", at).put("conv", conv)
        companion object {
            fun of(o: JSONObject) = Item(o.optLong("id"), o.optString("pkg"), o.optString("title"), o.optString("text"), o.optLong("at"), o.optLong("conv", -1))
        }
    }

    private const val KEEP_MS = 14 * 24 * 3_600_000L
    private const val MAX = 1000
    private const val CHANNEL_LINE = "tray_line"
    private const val LINE_ID = Int.MAX_VALUE - 11
    private const val CHANNEL_AFTER = "tray_after"
    private const val AFTER_ID = Int.MAX_VALUE - 12
    const val EXTRA_TRAY = "tray"

    private val lock = Any()
    private val opens = ConcurrentHashMap<Long, PendingIntent>()
    @Volatile private var cache: MutableList<Item>? = null

    private fun file(ctx: Context) = File(ctx.filesDir, "tray.json")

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
        Store.get(ctx).bump()
    }

    // ── the two settings, as they stand now ───────────────────────────────

    /** Notifications only in the bell right now: always, or a followed room's session asks. */
    fun onlyInBell(store: Store): Boolean = store.bellOnly || (store.followRooms && store.roomOnlyInBell)

    /** Is a message (or, [email], an email) kept in the bell? Always while only-in-the-bell, so nothing vanishes. */
    fun keepsMessage(store: Store, email: Boolean): Boolean = onlyInBell(store) || when (store.bellKeep) {
        "all" -> true
        "messages" -> !email || store.bellEmails
        else -> false
    }

    /** Is any other notification kept in the bell? */
    fun keepsOther(store: Store): Boolean = onlyInBell(store) || store.bellKeep == "all"

    /** The bell is in use at all (eumeter shows it). */
    fun inUse(store: Store): Boolean = store.bellKeep != "off" || store.bellOnly || store.followRooms

    /** Since when the room's rule runs (0 = no room rule now). */
    fun since(store: Store): Long = if (store.followRooms && store.roomOnlyInBell) store.traySince else 0L

    /** In the bell, newest first; [from] = only those since then. */
    fun items(ctx: Context, from: Long = 0L): List<Item> = synchronized(lock) { all(ctx).filter { it.at >= from }.sortedByDescending { it.at } }

    /**
     * Worth keeping in the bell: anything that says something once — calls
     * and alarms included — but not what merely runs (media, navigation,
     * progress, a service's standing notification) or a group's summary.
     */
    fun keepable(sbn: StatusBarNotification): Boolean {
        val n = sbn.notification ?: return false
        if (n.flags and Notification.FLAG_GROUP_SUMMARY != 0) return false
        if (n.category in TELLS) return true
        if (sbn.isOngoing || n.flags and Notification.FLAG_FOREGROUND_SERVICE != 0) return false
        if (n.category in RUNS) return false
        if (n.extras?.containsKey(Notification.EXTRA_MEDIA_SESSION) == true) return false
        return true
    }
    private val TELLS = setOf(Notification.CATEGORY_CALL, "missed_call", Notification.CATEGORY_ALARM, Notification.CATEGORY_REMINDER, Notification.CATEGORY_EVENT)
    private val RUNS = setOf(
        Notification.CATEGORY_NAVIGATION, Notification.CATEGORY_TRANSPORT, Notification.CATEGORY_PROGRESS,
        Notification.CATEGORY_SERVICE, Notification.CATEGORY_SYSTEM, Notification.CATEGORY_STOPWATCH, Notification.CATEGORY_LOCATION_SHARING,
    )

    /**
     * May be taken down while only-in-the-bell: never calls, alarms, timers,
     * navigation, media, anything still running or wanting the whole screen.
     */
    fun takeable(sbn: StatusBarNotification): Boolean {
        val n = sbn.notification ?: return false
        if (sbn.isOngoing || !sbn.isClearable) return false
        if (n.flags and (Notification.FLAG_FOREGROUND_SERVICE or Notification.FLAG_GROUP_SUMMARY) != 0) return false
        if (n.fullScreenIntent != null) return false
        if (n.category in NEVER) return false
        if (n.extras?.containsKey(Notification.EXTRA_MEDIA_SESSION) == true) return false
        return true
    }
    private val NEVER = setOf(
        Notification.CATEGORY_CALL, Notification.CATEGORY_ALARM, Notification.CATEGORY_NAVIGATION,
        Notification.CATEGORY_TRANSPORT, Notification.CATEGORY_PROGRESS, Notification.CATEGORY_SERVICE,
        Notification.CATEGORY_SYSTEM, Notification.CATEGORY_STOPWATCH, Notification.CATEGORY_LOCATION_SHARING,
        "missed_call",
    )

    /** Keeps an app's notification (anything that isn't a message eumessages took in). */
    fun take(ctx: Context, sbn: StatusBarNotification) {
        val ex = sbn.notification?.extras ?: return
        val title = ex.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val text = (ex.getCharSequence(Notification.EXTRA_BIG_TEXT) ?: ex.getCharSequence(Notification.EXTRA_TEXT))?.toString().orEmpty()
        if (title.isBlank() && text.isBlank()) return
        add(ctx, sbn.packageName, title, text, sbn.postTime, -1, sbn.notification.contentIntent)
    }

    /** Keeps a message eumessages took in: opening it opens its conversation here. */
    fun takeMessage(ctx: Context, pkg: String, conv: Long, title: String, text: String, at: Long) = add(ctx, pkg, title, text, at, conv, null)

    private fun add(ctx: Context, pkg: String, title: String, text: String, at: Long, conv: Long, open: PendingIntent?) {
        synchronized(lock) {
            val items = all(ctx)
            // an app posting the same thing again (an update of one notification) keeps one row
            items.removeAll { it.pkg == pkg && it.title == title && (it.text == text || (conv >= 0 && it.conv == conv && it.text == text)) }
            val id = maxOf(System.currentTimeMillis(), (items.maxOfOrNull { it.id } ?: 0) + 1)
            items.add(Item(id, pkg, title.take(200), text.take(600), at, conv))
            open?.let { opens[id] = it }
            save(ctx, items)
        }
        line(ctx)
    }

    fun remove(ctx: Context, ids: Collection<Long>) {
        synchronized(lock) { val items = all(ctx); items.removeAll { it.id in ids }; save(ctx, items) }
        ids.forEach { opens.remove(it) }
        line(ctx)
    }

    fun clear(ctx: Context, from: Long = 0L) = remove(ctx, items(ctx, from).map { it.id })

    /**
     * Opens one where it came from — its app's own "open" while that is still
     * in hand, its conversation here for a message, else its app — and lets
     * it go from the tray. Call from an activity in front (Android lets only
     * that start another app's screen).
     */
    fun open(activity: Activity, id: Long): Boolean {
        val item = synchronized(lock) { all(activity).firstOrNull { it.id == id } } ?: return false
        remove(activity, listOf(id))
        opens.remove(id)?.let { pi ->
            try {
                val opts = if (Build.VERSION.SDK_INT >= 34) ActivityOptions.makeBasic()
                    .setPendingIntentBackgroundActivityStartMode(ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED).toBundle() else null
                pi.send(activity, 0, null, null, null, null, opts)
                return true
            } catch (_: PendingIntent.CanceledException) { }
        }
        if (item.conv >= 0) {
            activity.startActivity(Intent(activity, MainActivity::class.java).setAction(Intent.ACTION_VIEW)
                .putExtra(Notifier.EXTRA_CONV, item.conv).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP))
            return true
        }
        val launch = activity.packageManager.getLaunchIntentForPackage(item.pkg) ?: return false
        return runCatching { activity.startActivity(launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess
    }

    // ── telling the person ────────────────────────────────────────────────

    private fun channels(ctx: Context) {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL_LINE) == null)
            nm.createNotificationChannel(NotificationChannel(CHANNEL_LINE, "What's in the bell", NotificationManager.IMPORTANCE_MIN).apply { setShowBadge(false) })
    }

    private fun trayIntent(ctx: Context, code: Int) = PendingIntent.getActivity(
        ctx, code, Intent(ctx, MainActivity::class.java).setAction(Intent.ACTION_VIEW).putExtra(EXTRA_TRAY, true)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    /**
     * While only-in-the-bell runs and something is waiting: one silent line
     * at the bottom of the shade, no icon up top — the way to the bell for
     * someone who isn't on eumeter's home.
     */
    @Suppress("MissingPermission")
    fun line(ctx: Context) {
        val store = Store.get(ctx)
        val nmc = NotificationManagerCompat.from(ctx)
        val from = since(store).takeIf { !store.bellOnly } ?: 0L
        val waiting = items(ctx, from)
        if (!onlyInBell(store) || waiting.isEmpty() || !Notifier.allowed(ctx)) { nmc.cancel(LINE_ID); return }
        channels(ctx)
        val where = store.roomHoldName.takeIf { it.isNotBlank() && !store.bellOnly }
        val b = NotificationCompat.Builder(ctx, CHANNEL_LINE).setSmallIcon(R.drawable.ic_stat_eumessages).setColor(0xFFD4860A.toInt())
            .setContentTitle(if (waiting.size == 1) "1 in the bell" else "${waiting.size} in the bell")
            .setContentText(waiting.take(3).joinToString(" · ") { appLabel(ctx, it.pkg) }.let { if (where != null) "$where · $it" else it })
            .setOngoing(true).setOnlyAlertOnce(true).setSilent(true).setShowWhen(false)
            .setContentIntent(trayIntent(ctx, LINE_ID))
        runCatching { nmc.notify(LINE_ID, b.build()) }
    }

    /**
     * eumeter said where the person is: a followed room's "only in the bell"
     * starts or stops. Nothing is re-posted at the end — it is all in the bell.
     */
    fun follow(ctx: Context, store: Store, now: com.eumeter.common.FamilyContext) {
        val want = store.followRooms && now.onlyInBellNow
        if (want) store.roomHoldName = now.roomName.orEmpty()
        if (want != store.roomOnlyInBell) {
            if (want) store.traySince = now.since.takeIf { it > 0 } ?: System.currentTimeMillis()
            val from = store.traySince
            val where = store.roomHoldName
            store.roomOnlyInBell = want
            if (!want) { store.roomHoldName = ""; afterward(ctx, from, where) }
        }
        settle(ctx)
    }

    /**
     * WHAT WENT BY (Jim, 2026-11-18): when "only in the bell" ends — a
     * room's session over, or the switch turned off — and anything came in
     * meanwhile, ONE notification says so, gently but so it isn't missed:
     * "7 came while you were in Work", the first few listed, a tap opens the
     * bell's page. One sound at most (its channel, which the person can tune);
     * nothing if nothing came. The notifications themselves aren't re-posted:
     * their apps' own may be long gone, and seven pops at once is the opposite
     * of gentle.
     */
    @Suppress("MissingPermission")
    fun afterward(ctx: Context, from: Long, where: String) {
        val came = items(ctx, from)
        val nmc = NotificationManagerCompat.from(ctx)
        nmc.cancel(LINE_ID)
        if (came.isEmpty() || !Notifier.allowed(ctx)) return
        val nm = ctx.getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL_AFTER) == null)
            nm.createNotificationChannel(NotificationChannel(CHANNEL_AFTER, "What came while notifications were in the bell", NotificationManager.IMPORTANCE_DEFAULT))
        val title = (if (came.size == 1) "1 notification came" else "${came.size} notifications came") +
            (if (where.isNotBlank()) " while you were in $where" else " while they showed only in the bell")
        val byApp = came.groupBy { appLabel(ctx, it.pkg) }.entries.sortedByDescending { it.value.size }
        val summary = byApp.take(4).joinToString(" · ") { (app, list) -> if (list.size > 1) "$app ${list.size}" else app }
        val style = NotificationCompat.InboxStyle().setBigContentTitle(title)
        came.take(5).forEach { style.addLine("${appLabel(ctx, it.pkg)}: ${it.title.ifBlank { it.text }}") }
        if (came.size > 5) style.setSummaryText("and ${came.size - 5} more, in the bell")
        val n = NotificationCompat.Builder(ctx, CHANNEL_AFTER).setSmallIcon(R.drawable.ic_stat_eumessages).setColor(0xFFD4860A.toInt())
            .setContentTitle(title).setContentText(summary).setStyle(style)
            .setOnlyAlertOnce(true).setAutoCancel(true).setContentIntent(trayIntent(ctx, AFTER_ID))
        runCatching { nmc.notify(AFTER_ID, n.build()) }
    }

    /** After any change of the settings: the phone's quiet and the shade's line brought in line. */
    fun settle(ctx: Context) {
        InboxService.quiet(ctx, onlyInBell(Store.get(ctx)))
        line(ctx)
    }

    /** The bell for eumeter (FamilyOffers `tray`): what is kept, how the settings stand, whether eumessages hears anything. */
    fun answer(ctx: Context, from: Long?): Bundle {
        val store = Store.get(ctx)
        val listening = InboxService.connected
        if (!listening) InboxService.wake(ctx)      // eumeter asking is the watchdog: a listener let go is asked back
        val list = items(ctx, from ?: 0L)
        return Bundle().apply {
            putString("keep", store.bellKeep)
            putBoolean("onlyInBell", onlyInBell(store))
            putBoolean("listening", listening || InboxService.connected)
            putBoolean("granted", InboxService.enabled(ctx))
            putLong("since", since(store))
            putString("room", store.roomHoldName)
            putString("items", JSONArray().apply {
                list.forEach { put(it.json().put("app", appLabel(ctx, it.pkg))) }
            }.toString())
        }
    }
}

/**
 * Opens one held notification where it came from, then goes. No screen of
 * its own. Started by eumessages' own notifications and tray page, and by
 * eumeter's bell (signed-alike apps only: FAMILY_SEAM, manifest).
 */
class HeldActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val id = intent?.getLongExtra(EXTRA_ID, -1L) ?: -1L
        if (id >= 0 && !Tray.open(this, id)) {
            startActivity(Intent(this, MainActivity::class.java).setAction(Intent.ACTION_VIEW).putExtra(Tray.EXTRA_TRAY, true).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
        if (id < 0 && intent?.getBooleanExtra(Tray.EXTRA_TRAY, false) == true) {
            startActivity(Intent(this, MainActivity::class.java).setAction(Intent.ACTION_VIEW).putExtra(Tray.EXTRA_TRAY, true).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
        finish()
    }

    companion object { const val EXTRA_ID = "id" }
}
