package com.fsck.k9.controller

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import app.k9mail.legacy.di.DI
import com.fsck.k9.Preferences
import com.fsck.k9.mail.Message
import java.util.WeakHashMap
import net.thunderbird.core.android.account.LegacyAccountDto
import net.thunderbird.feature.mail.folder.api.OutboxFolderManager
import net.thunderbird.legacy.logging.Log

/**
 * eumail (layer file, laid by eumail/android/apply.py into legacy/core): send later, as in Gmail.
 *
 * The person picks a time in compose ("Send later": tomorrow morning / afternoon, Monday morning, a time of their
 * own). Compose then sends as usual, so every check upstream makes still runs, and the mail is written to the
 * Outbox exactly as a sent mail is. Only the sending waits: the time is kept in this app's own small settings file
 * (the mail's Outbox id → when), and the send pass skips the mail until then. So the mail is on disk all along
 * and never lost: if eumail is closed or the phone restarts it is still in the Outbox, still waiting, and the
 * alarm is set again at start-up (boot) and on every change.
 *
 * At the time, an alarm (exact when Android's "Alarms & reminders" is allowed, the same permission push uses;
 * otherwise Android's inexact one, a few minutes late at most while the phone sleeps) takes the mail off the list
 * and starts upstream's own send pass. Listed and cancelled from the mail list's menu "Scheduled"
 * (EumailScheduledMenu): Send now, or Back to Drafts (upstream's "Move to Drafts", opened in compose).
 */
object EumailSendLater {
    private const val PREFS = "eumail_send_later"
    private val lock = Any()

    // ── compose → controller: which built mail is to wait, and until when ────────────────────────────────────

    private val chosen = WeakHashMap<Any, Long>() // compose screen → time picked, until it is used or dropped
    private val stamped = WeakHashMap<Message, Long>() // built mail → time, handed to the controller with it

    /** "Send later" picked [at] (ms since 1970) in [compose], just before its own Send runs. */
    @JvmStatic
    fun choose(compose: Any, at: Long) = synchronized(lock) { chosen[compose] = at }

    /** Compose's checks stopped the send (no subject, no recipient…): the next Send is an ordinary one. */
    @JvmStatic
    fun drop(compose: Any) = synchronized(lock) { chosen.remove(compose) }

    /** Patch "the checks passed": the send that is now being built is the scheduled one. */
    @JvmStatic
    fun confirm(compose: Any) = synchronized(lock) { confirmed[compose] = true }
    private val confirmed = WeakHashMap<Any, Boolean>()

    @JvmStatic
    fun isConfirmed(compose: Any): Boolean = synchronized(lock) { confirmed.remove(compose) == true }

    /** Patch "a built mail carries its time": in compose's onMessageBuildSuccess, before SendMessageTask. */
    @JvmStatic
    fun stamp(compose: Any, message: Message) = synchronized(lock) {
        chosen.remove(compose)?.let { stamped[message] = it }
    }

    /** In MessagingController.sendMessage (EumailDeleteUndo.holdSend): the time this mail waits for, or 0. */
    @JvmStatic
    fun take(message: Message): Long = synchronized(lock) { stamped.remove(message) ?: 0L }

    // ── the list of waiting mails (accountUuid|uid → time) ────────────────────────────────────────────────────

    data class Entry(val accountUuid: String, val uid: String, val at: Long)

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private fun context(): Context = DI.get(Context::class.java)

    fun all(): List<Entry> = prefs(context()).all.mapNotNull { (key, value) ->
        val parts = key.split('|', limit = 2)
        val at = (value as? Long) ?: return@mapNotNull null
        if (parts.size == 2) Entry(parts[0], parts[1], at) else null
    }.sortedBy { it.at }

    /** Patch "the send pass skips a held mail": waiting for its time? */
    @JvmStatic
    fun isScheduled(accountUuid: String, uid: String): Boolean = prefs(context()).contains("$accountUuid|$uid")

    @JvmStatic
    fun schedule(accountUuid: String, uid: String, at: Long) {
        prefs(context()).edit().putLong("$accountUuid|$uid", at).commit()
        arm(context())
    }

    fun unschedule(accountUuid: String, uid: String) {
        prefs(context()).edit().remove("$accountUuid|$uid").commit()
        arm(context())
    }

    /** Takes every mail whose time has come off the list and starts upstream's send pass for its account. */
    fun sendDue(context: Context) {
        val now = System.currentTimeMillis()
        val due = all().filter { it.at <= now }
        if (due.isNotEmpty()) {
            val editor = prefs(context).edit()
            due.forEach { editor.remove("${it.accountUuid}|${it.uid}") }
            editor.commit()
            val waited = waited(context).edit()
            due.forEach { waited.putLong("${it.accountUuid}|${it.uid}", now) }
            waited.commit()
            val controller = DI.get(MessagingController::class.java)
            val preferences = Preferences.getPreferences()
            due.map { it.accountUuid }.distinct().forEach { uuid ->
                preferences.getAccount(uuid)?.let { controller.sendPendingMessages(it, null) }
            }
        }
        arm(context)
    }

    // ── the date a mail that waited is sent with ──────────────────────────────────────────────────────────────
    // The mail was built, Date header and all, when the person pressed Send later. Sent hours or days after
    // with that date it would be filed in the past in the receiver's list, and spam filters count a date long
    // before the receiving time against a mail. So a mail that waited goes out dated when it is sent, as
    // Gmail's scheduled mails are. Only the copy handed to the server is changed (in memory).

    private const val WAITED = "eumail_send_later_waited"
    private fun waited(context: Context) = context.getSharedPreferences(WAITED, Context.MODE_PRIVATE)

    /** Patch "a mail that waited is dated when it goes": in the send pass, once the mail is read whole. */
    @JvmStatic
    fun freshDate(accountUuid: String, message: Message) {
        try {
            val store = waited(context())
            val key = "$accountUuid|${message.uid}"
            if (store.contains(key)) message.setSentDate(java.util.Date(), wasUtc(message))
            // marks of mails long gone (sent, moved to Drafts) are dropped; one still waiting on a retry stays
            val old = System.currentTimeMillis() - 30L * 24 * 3600 * 1000
            val gone = store.all.filter { (it.value as? Long ?: 0L) < old }.keys
            if (gone.isNotEmpty()) store.edit().apply { gone.forEach { remove(it) } }.apply()
        } catch (e: Exception) {
            Log.w(e, "eumail: send later, the date was left as written")
        }
    }

    /** The person's "hide the time zone" choice, read off the date the mail was built with. */
    internal fun wasUtc(message: Message): Boolean =
        message.getHeader("Date").firstOrNull()?.trim()?.endsWith("+0000") == true &&
            java.util.TimeZone.getDefault().getOffset(System.currentTimeMillis()) != 0

    /** Mails gone from the Outbox some other way (moved, deleted) leave the list. */
    fun forgetMissing(isInOutbox: (Entry) -> Boolean) {
        val gone = all().filterNot(isInOutbox)
        if (gone.isEmpty()) return
        val editor = prefs(context()).edit()
        gone.forEach { editor.remove("${it.accountUuid}|${it.uid}") }
        editor.commit()
        arm(context())
    }

    fun outboxFolderId(account: LegacyAccountDto): Long =
        DI.get(OutboxFolderManager::class.java).getOutboxFolderIdSync(account.id, true)

    fun canBeOnTime(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return true
        return context.getSystemService(AlarmManager::class.java)?.canScheduleExactAlarms() ?: false
    }

    /** One alarm, at the earliest waiting time (none when nothing waits). */
    fun arm(context: Context) {
        val alarmManager = context.getSystemService(AlarmManager::class.java) ?: return
        val intent = PendingIntent.getBroadcast(
            context,
            0,
            Intent(context, EumailSendLaterReceiver::class.java).setAction(ACTION_DUE),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val next = all().minOfOrNull { it.at }
        if (next == null) {
            alarmManager.cancel(intent)
            return
        }
        try {
            if (canBeOnTime(context)) {
                alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next, intent)
            } else {
                alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next, intent)
            }
        } catch (e: SecurityException) {
            Log.e(e, "eumail: send later could not set its alarm exactly; set inexactly")
            alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next, intent)
        }
    }

    const val ACTION_DUE = "com.eumeter.eumail.SEND_LATER_DUE"
}

/** The alarm, and the phone starting again (alarms do not survive a restart). Declared in the app's manifest. */
class EumailSendLaterReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val pending = goAsync()
        Thread {
            try {
                EumailSendLater.sendDue(context.applicationContext)
            } catch (e: Exception) {
                Log.e(e, "eumail: send later failed to start the send pass; the mails stay in the Outbox")
            } finally {
                pending.finish()
            }
        }.start()
    }
}
