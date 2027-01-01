package com.eumeter.euhome

import android.app.AutomaticZenRule
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.service.notification.Condition
import android.service.notification.StatusBarNotification
import android.service.notification.ZenPolicy
import androidx.core.app.NotificationCompat
import com.eumeter.common.AppBlocks
import com.eumeter.common.LetThrough
import com.eumeter.common.NotifBell
import com.eumeter.common.SafeFile
import com.eumeter.eulock.NotifService
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

/**
 * QUIET DURING A BLOCK, WITH CHOSEN PEOPLE LET THROUGH (docs/ROUTINES.md
 * §8.6; Jim, 2026-11-21). Only while a block whose step says "let
 * through" runs; a block without it changes nothing here.
 *
 *  - THE QUIET is euhome's own do-not-disturb rule ("Blocking apps", an
 *    automatic rule beside the person's own; their settings are never
 *    changed). It lets ALARMS, media and reminders sound, lets CALLS from
 *    anyone ring — which calls ring is decided per call by [CallGate] — and
 *    silences every other notification. It is switched off as soon as no
 *    such block runs (a wake at each block's end, Blocks.wakeAtNextEnd),
 *    and the person can always switch it off in the shade: Settings stays
 *    open in every block.
 *  - A MESSAGE from someone let through rings anyway: euhome posts one
 *    notification of its own with the same words, on a channel Android
 *    lets through do-not-disturb (euhome holds do-not-disturb access); a
 *    tap opens the message where it came from. Taken away when the
 *    original goes.
 *  - A MESSAGE from anyone else is HELD: kept in the bell (the same keeping
 *    as "only in the bell", on this phone only), taken off the shade after
 *    a moment, and — when the block ends — said ONCE: "5 messages came
 *    during “Evening”", a tap opens eumeter's bell.
 *
 * Without notification access, nothing is quieted (a let-through message
 * could not be rung again); calls are still screened. Without
 * do-not-disturb access the same. Missed-call notifications are never
 * taken down.
 */
object Quiet {
    private const val PREFS = "quiet"
    private const val K_RULE = "zenRuleId"
    private const val CHANNEL_THROUGH = "let_through"
    private const val CHANNEL_THROUGH_2 = "let_through_2"
    private val CONDITION: Uri = Uri.parse("condition://com.eumeter.euhome/blocks")
    private const val RELEASE_ID = 4712

    private val io = Executors.newSingleThreadExecutor()
    private val lock = Any()
    /** original notification key → euhome's ringing copy's id */
    private val copies = ConcurrentHashMap<String, Int>()
    /** who + words of the last few rung, so one message reaching us twice (an app and eumessages' relay) rings once */
    private val recent = ConcurrentHashMap<String, Long>()

    /** Can euhome quiet the phone (do-not-disturb access, Android 10+ for its own rule)? */
    fun canQuiet(ctx: Context): Boolean = Build.VERSION.SDK_INT >= 29 &&
        ctx.getSystemService(NotificationManager::class.java)?.isNotificationPolicyAccessGranted == true

    // ── The quiet itself ───────────────────────────────────────────────────

    /** Brings euhome's do-not-disturb rule in line with the blocks running now. Cheap; called after every change. */
    fun settle(ctx: Context) {
        val want = Blocks.quieting(ctx).isNotEmpty()
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
        if (Build.VERSION.SDK_INT < 29 || !nm.isNotificationPolicyAccessGranted) return
        val p = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val on = want && NotifService.enabled(ctx)
        if (on) {
            val id = p.getString(K_RULE, null)?.takeIf { runCatching { nm.getAutomaticZenRule(it) }.getOrNull() != null }
                ?: runCatching { nm.addAutomaticZenRule(rule(ctx)) }.getOrNull()?.also { p.edit().putString(K_RULE, it).apply() }
                ?: return
            runCatching { nm.setAutomaticZenRuleState(id, Condition(CONDITION, "Blocking apps", Condition.STATE_TRUE)) }
            throughChannel(ctx)
            // the contacts in hand before the first call or message
            val app = ctx.applicationContext
            io.execute { runCatching { People.directory(app) } }
        } else {
            p.getString(K_RULE, null)?.let { id ->
                runCatching { nm.setAutomaticZenRuleState(id, Condition(CONDITION, "", Condition.STATE_FALSE)) }
            }
        }
    }

    private fun rule(ctx: Context): AutomaticZenRule {
        val policy = ZenPolicy.Builder()
            .allowAlarms(true).allowMedia(true).allowReminders(true)
            .allowEvents(false).allowSystem(false)
            .allowCalls(ZenPolicy.PEOPLE_TYPE_ANYONE).allowRepeatCallers(true)
            .allowMessages(ZenPolicy.PEOPLE_TYPE_NONE)
            .apply { if (Build.VERSION.SDK_INT >= 30) allowConversations(ZenPolicy.CONVERSATION_SENDERS_NONE) }
            .build()
        return AutomaticZenRule(
            "Blocking apps (eumeter's routines)", null, ComponentName(ctx, MainActivity::class.java),
            CONDITION, policy, NotificationManager.INTERRUPTION_FILTER_PRIORITY, true,
        )
    }

    /**
     * The channel for a let-through message: sound, heads-up, and allowed
     * through do-not-disturb. Android keeps "through do-not-disturb" only
     * for a channel made while the app holds that access, so it is made
     * here (with access), and a second one is made if an earlier one was
     * made without.
     */
    private fun throughChannel(ctx: Context): String? {
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return null
        if (!nm.isNotificationPolicyAccessGranted) return null
        for (id in listOf(CHANNEL_THROUGH, CHANNEL_THROUGH_2)) {
            val c = nm.getNotificationChannel(id)
            if (c == null) {
                runCatching {
                    nm.createNotificationChannel(NotificationChannel(id, "Messages let through a block", NotificationManager.IMPORTANCE_HIGH).apply {
                        setBypassDnd(true)
                        description = "From the people a routine's block lets through, while everyone else's wait."
                    })
                }
                return id
            }
            if (c.canBypassDnd()) return id
        }
        return CHANNEL_THROUGH_2
    }

    // ── Messages ───────────────────────────────────────────────────────────

    /**
     * A notification came while euhome listens. Only a MESSAGE, while a
     * let-through block runs, is anything to do here; decided off the
     * listener's thread.
     */
    fun posted(svc: NotifService, sbn: StatusBarNotification, f: NotifBell.Facts) {
        if (sbn.packageName == svc.packageName || !NotifBell.isMessage(f)) return
        val blocks = Blocks.quieting(svc)
        if (blocks.isEmpty()) return
        val app = svc.applicationContext
        val (uris, names) = senderOf(sbn)
        io.execute {
            runCatching {
                // eumessages' "always through" conversations, only when a block chose that set
                val always = f.through || (blocks.any { LetThrough.EUMESSAGES in it.through!! } && Bell.throughFresh(app, sbn))
                val who = People.directory(app).sender(uris, names)
                when (LetThrough.messageFate(blocks.map { it.through!! }, who, always)) {
                    LetThrough.Fate.THROUGH -> ring(app, sbn, who)
                    LetThrough.Fate.HELD -> {
                        val by = blocks.firstOrNull { !LetThrough.admits(it.through!!, who, always) } ?: blocks.first()
                        hold(svc, sbn, by)
                    }
                    LetThrough.Fate.USUAL -> Unit
                }
            }
        }
    }

    /** The original went (read, answered, cleared): its ringing copy goes too. */
    fun removed(ctx: Context, sbn: StatusBarNotification) {
        copies.remove(sbn.key)?.let { id -> runCatching { ctx.getSystemService(NotificationManager::class.java)?.cancel(id) } }
    }

    /** Who a message is from, as its notification says: contact links and numbers, then names. */
    private fun senderOf(sbn: StatusBarNotification): Pair<List<String>, List<String?>> {
        val n = sbn.notification ?: return emptyList<String>() to emptyList()
        val ex = n.extras
        val uris = ArrayList<String>()
        val names = ArrayList<String?>()
        val style = runCatching { NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(n) }.getOrNull()
        val group = style?.isGroupConversation == true
        style?.messages?.lastOrNull { it.person != null }?.person?.let { p -> p.uri?.let(uris::add); names += p.name?.toString() }
        if (!group) {
            @Suppress("DEPRECATION")
            runCatching { ex?.getParcelableArrayList<android.app.Person>(Notification.EXTRA_PEOPLE_LIST) }.getOrNull()
                ?.forEach { p -> p.uri?.let(uris::add) }
            names += ex?.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE)?.toString()
            names += ex?.getCharSequence(Notification.EXTRA_TITLE)?.toString()
        }
        return uris to names
    }

    private fun ring(ctx: Context, sbn: StatusBarNotification, who: LetThrough.Known?) {
        // a let-through message only needs ringing while the quiet holds it back
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
        if (nm.currentInterruptionFilter == NotificationManager.INTERRUPTION_FILTER_ALL) return
        val channel = throughChannel(ctx) ?: return
        val n = sbn.notification ?: return
        val ex = n.extras
        val title = ex?.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val text = (ex?.getCharSequence(Notification.EXTRA_BIG_TEXT) ?: ex?.getCharSequence(Notification.EXTRA_TEXT))?.toString().orEmpty()
        val now = System.currentTimeMillis()
        val dedupe = (who?.key ?: sbn.packageName + title) + "\u0000" + text
        recent.entries.removeAll { now - it.value > 15_000L }
        if (recent.putIfAbsent(dedupe, now) != null) return
        val id = (sbn.key.hashCode() and 0x0FFFFFFF) or 0x40000000
        val appName = runCatching { ctx.packageManager.getApplicationLabel(ctx.packageManager.getApplicationInfo(sbn.packageName, 0)).toString() }.getOrDefault("")
        val b = Notification.Builder(ctx, channel)
            .setSmallIcon(R.drawable.ic_stat_bell).setColor(0xFFD4860A.toInt())
            .setContentTitle(title.ifBlank { who?.name ?: appName })
            .setContentText(text)
            .setSubText(appName)
            .setCategory(Notification.CATEGORY_MESSAGE)
            .setAutoCancel(true)
        n.contentIntent?.let { b.setContentIntent(it) }
        copies[sbn.key] = id
        runCatching { nm.notify(id, b.build()) }
    }

    private fun hold(svc: NotifService, sbn: StatusBarNotification, by: AppBlocks.Block) {
        val n = sbn.notification ?: return
        val ex = n.extras
        val title = ex?.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val text = (ex?.getCharSequence(Notification.EXTRA_BIG_TEXT) ?: ex?.getCharSequence(Notification.EXTRA_TEXT))?.toString().orEmpty()
        Bell.keepHeld(svc.applicationContext, sbn.packageName, title, text, sbn.postTime, n.contentIntent, sbn.key)
        val first = synchronized(lock) {
            val h = held(svc)
            val before = h.all().size
            h.add(by.id, sbn.packageName, title.ifBlank { text }, sbn.postTime)
            saveHeld(svc, h)
            h.all().size > before
        }
        if (first) runCatching { Blocks.heldOne(svc, by.id) }
        Bell.holdDown(svc, sbn)
    }

    // ── Released when the block ends ───────────────────────────────────────

    private fun heldFile(ctx: Context) = File(ctx.filesDir, "held.json")
    private fun held(ctx: Context) = LetThrough.Held().also { it.load(runCatching { heldFile(ctx).readText() }.getOrNull()) }
    private fun saveHeld(ctx: Context, h: LetThrough.Held) {
        runCatching { SafeFile.writeText(heldFile(ctx), h.toJson(), ownerOnly = true) }
    }

    /** Is anything held for a block still running? (The bell's take-down asks before taking one away.) */
    fun holding(ctx: Context): Boolean = Blocks.quieting(ctx).isNotEmpty()

    /**
     * Blocks [ended]: what they held is said once — one notification, the
     * first few listed, a tap opens eumeter's bell where they all are.
     */
    fun release(ctx: Context, ended: List<AppBlocks.Block>) {
        val live = Blocks.quieting(ctx).map { it.id }.toSet()
        val out = synchronized(lock) {
            val h = held(ctx)
            if (h.all().isEmpty()) return
            h.release(live).also { saveHeld(ctx, h) }
        }
        if (out.isEmpty()) return
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
        Bell.prepareChannel(ctx)
        val names = out.map { it.blockId }.distinct().mapNotNull { id -> ended.firstOrNull { it.id == id }?.routineName ?: Blocks.get(ctx, id)?.routineName }
        val title = LetThrough.Held.title(out.size, names.singleOrNull().orEmpty())
        fun label(pkg: String) = runCatching { ctx.packageManager.getApplicationLabel(ctx.packageManager.getApplicationInfo(pkg, 0)).toString() }.getOrDefault(pkg)
        val style = Notification.InboxStyle().setBigContentTitle(title)
        out.takeLast(5).forEach { style.addLine("${label(it.pkg)}: ${it.title}") }
        if (out.size > 5) style.setSummaryText("and ${out.size - 5} more, in the bell")
        val summary = out.groupBy { label(it.pkg) }.entries.sortedByDescending { it.value.size }.take(4)
            .joinToString(" · ") { (a, l) -> if (l.size > 1) "$a ${l.size}" else a }
        val open = ctx.packageManager.getLaunchIntentForPackage(com.eumeter.common.EuApps.EUMETER.androidPackage!!)
            ?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)?.putExtra(Bell.EXTRA_OPEN_BELL, true)
        val n = Notification.Builder(ctx, Bell.CHANNEL_AFTER).setSmallIcon(R.drawable.ic_stat_bell).setColor(0xFFD4860A.toInt())
            .setContentTitle(title).setContentText(summary).setStyle(style).setAutoCancel(true)
            .apply { if (open != null) setContentIntent(PendingIntent.getActivity(ctx, RELEASE_ID, open, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)) }
        runCatching { nm.notify(RELEASE_ID, n.build()) }
    }
}
