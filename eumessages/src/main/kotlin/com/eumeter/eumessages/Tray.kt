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
import com.eumeter.common.HouseRules
import com.eumeter.common.SafeFile
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * THE TRAY (Jim, 2026-11-18): notifications that don't force themselves
 * on the person. While held, each one is taken down as it comes and kept
 * here; nothing pops up, and the person looks when THEY want — eumeter's
 * bell up top in a room, the tray page in eumessages, or the one silent
 * line at the bottom of the shade. "In that room I might never be notified
 * by anything, but if I actively want to check something, there's a little
 * icon at the top."
 *
 * Held when:
 *  · eumeter's room says so (house rule "Hold notifications": messages, or
 *    everything), while "Follow eumeter's rooms" is on here — until the
 *    session ends; then what was held is brought together, or left waiting
 *    under the bell, as the room chose;
 *  · or always, as the person's baseline ("Keep notifications in the tray",
 *    Settings) — the tray as the ordinary way notifications reach them.
 *
 * What it cannot do, and says so: Android lets each notification sound once
 * as it is posted, before any listener sees it — euhome's Quiet (do not
 * disturb) silences that. Calls, alarms, timers, navigation, media and
 * anything still running are never held.
 *
 * Kept in eumessages' private files (tray.json), a week at most. The way
 * back into each one — its app's own "open" — lives only while eumessages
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

    private const val KEEP_MS = 7 * 24 * 3_600_000L
    private const val MAX = 500
    private const val CHANNEL_BRING = "tray_bring"
    private const val CHANNEL_LINE = "tray_line"
    private const val LINE_ID = Int.MAX_VALUE - 11
    private const val BRING_BASE = Int.MAX_VALUE - 400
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

    // ── what is held, and since when ───────────────────────────────────────

    /** What is being held right now. */
    fun mode(store: Store): HouseRules.Hold = when {
        store.trayAlways -> HouseRules.Hold.ALL
        store.followRooms -> store.roomHoldMode
        else -> HouseRules.Hold.NONE
    }

    /** Since when the current holding runs (0 = always / not holding). */
    fun since(store: Store): Long = if (store.trayAlways) 0L else store.traySince

    fun holdsMessages(store: Store) = mode(store) != HouseRules.Hold.NONE
    fun holdsEverything(store: Store) = mode(store) == HouseRules.Hold.ALL

    /** Waiting in the tray, newest first; [from] = only those held since then. */
    fun items(ctx: Context, from: Long = 0L): List<Item> = synchronized(lock) { all(ctx).filter { it.at >= from }.sortedByDescending { it.at } }

    /**
     * Never held, whatever the mode: calls, alarms, timers, navigation, media,
     * anything still running or that wants the whole screen.
     */
    fun eligible(sbn: StatusBarNotification): Boolean {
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
        if (nm.getNotificationChannel(CHANNEL_BRING) == null)
            nm.createNotificationChannel(NotificationChannel(CHANNEL_BRING, "Held notifications, brought together", NotificationManager.IMPORTANCE_DEFAULT))
        if (nm.getNotificationChannel(CHANNEL_LINE) == null)
            nm.createNotificationChannel(NotificationChannel(CHANNEL_LINE, "What's waiting in the tray", NotificationManager.IMPORTANCE_MIN).apply { setShowBadge(false) })
    }

    private fun trayIntent(ctx: Context, code: Int) = PendingIntent.getActivity(
        ctx, code, Intent(ctx, MainActivity::class.java).setAction(Intent.ACTION_VIEW).putExtra(EXTRA_TRAY, true)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    private fun heldIntent(ctx: Context, id: Long, code: Int) = PendingIntent.getActivity(
        ctx, code, Intent(ctx, HeldActivity::class.java).putExtra(HeldActivity.EXTRA_ID, id).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    /**
     * The one quiet line at the bottom of the shade while anything waits and
     * holding runs: no sound, no icon up top — there when pulled down.
     */
    @Suppress("MissingPermission")
    fun line(ctx: Context) {
        val store = Store.get(ctx)
        val nmc = NotificationManagerCompat.from(ctx)
        val waiting = items(ctx, since(store))
        if (mode(store) == HouseRules.Hold.NONE || waiting.isEmpty() || !Notifier.allowed(ctx)) { nmc.cancel(LINE_ID); return }
        channels(ctx)
        val where = store.roomHoldName.takeIf { it.isNotBlank() && !store.trayAlways }
        val b = NotificationCompat.Builder(ctx, CHANNEL_LINE).setSmallIcon(R.drawable.ic_stat_eumessages).setColor(0xFFD4860A.toInt())
            .setContentTitle(if (waiting.size == 1) "1 waiting in the tray" else "${waiting.size} waiting in the tray")
            .setContentText(waiting.take(3).joinToString(" · ") { appLabel(ctx, it.pkg) }.let { if (where != null) "$where · $it" else it })
            .setOngoing(true).setOnlyAlertOnce(true).setSilent(true).setShowWhen(false)
            .setContentIntent(trayIntent(ctx, LINE_ID))
        runCatching { nmc.notify(LINE_ID, b.build()) }
    }

    /**
     * The holding ended and the room asked for what was held to be brought:
     * a few come back one by one (each opens where it came from), many come
     * as one notification listing them, which opens the tray.
     */
    @Suppress("MissingPermission")
    fun bring(ctx: Context, from: Long, where: String) {
        val held = items(ctx, from)
        line(ctx)
        if (held.isEmpty() || !Notifier.allowed(ctx)) return
        channels(ctx)
        val nmc = NotificationManagerCompat.from(ctx)
        val group = "com.eumeter.eumessages.TRAY"
        val heading = if (where.isNotBlank()) "Held while in $where" else "Held for you"
        if (held.size <= 4) for ((i, it) in held.withIndex()) {
            val n = NotificationCompat.Builder(ctx, CHANNEL_BRING).setSmallIcon(R.drawable.ic_stat_eumessages).setColor(0xFFD4860A.toInt())
                .setContentTitle(it.title.ifBlank { appLabel(ctx, it.pkg) }).setContentText(it.text)
                .setStyle(NotificationCompat.BigTextStyle().bigText(it.text)).setSubText(appLabel(ctx, it.pkg))
                .setWhen(it.at).setShowWhen(true).setAutoCancel(true).setGroup(group)
                .setOnlyAlertOnce(true).setSilent(i > 0)
                .setContentIntent(heldIntent(ctx, it.id, BRING_BASE + i))
            runCatching { nmc.notify(BRING_BASE + i, n.build()) }
        } else {
            val style = NotificationCompat.InboxStyle().setBigContentTitle("${held.size} held · $heading")
            held.take(6).forEach { style.addLine("${appLabel(ctx, it.pkg)}: ${it.title.ifBlank { it.text }}") }
            if (held.size > 6) style.setSummaryText("and ${held.size - 6} more")
            val n = NotificationCompat.Builder(ctx, CHANNEL_BRING).setSmallIcon(R.drawable.ic_stat_eumessages).setColor(0xFFD4860A.toInt())
                .setContentTitle("${held.size} notifications held").setContentText(heading).setStyle(style)
                .setAutoCancel(true).setContentIntent(trayIntent(ctx, BRING_BASE))
            runCatching { nmc.notify(BRING_BASE, n.build()) }
        }
    }

    /**
     * eumeter said where the person is: start or stop holding. Called by
     * [Later.follow], which keeps the messages' side of it.
     */
    fun follow(ctx: Context, store: Store, now: com.eumeter.common.FamilyContext) {
        val want = if (store.followRooms) now.holding else HouseRules.Hold.NONE
        val was = store.roomHoldMode
        if (want == was) {
            if (want != HouseRules.Hold.NONE) { store.roomBringAtEnd = now.rules.bringAtEnd; store.roomHoldName = now.roomName.orEmpty() }
            return
        }
        if (want == HouseRules.Hold.NONE) {
            // the session ended (or the room stopped asking, or following was turned off)
            val from = store.traySince
            val where = store.roomHoldName
            store.roomHoldMode = HouseRules.Hold.NONE
            store.roomHoldName = ""
            if (store.roomBringAtEnd) bring(ctx, from, where) else line(ctx)
            return
        }
        // starting, or the room changed what it holds
        if (was == HouseRules.Hold.NONE) store.traySince = now.since.takeIf { it > 0 } ?: System.currentTimeMillis()
        store.roomHoldMode = want
        store.roomHoldName = now.roomName.orEmpty()
        store.roomBringAtEnd = now.rules.bringAtEnd
        line(ctx)
    }

    /** The tray for eumeter's bell (FamilyOffers `tray`): what is held, since when, where. */
    fun answer(ctx: Context, from: Long?): Bundle {
        val store = Store.get(ctx)
        val since = from ?: since(store)
        val list = items(ctx, since)
        return Bundle().apply {
            putString("holding", mode(store).name.lowercase())
            putLong("since", since)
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
