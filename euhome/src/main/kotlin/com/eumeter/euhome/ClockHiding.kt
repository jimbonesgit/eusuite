package com.eumeter.euhome

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import com.eumeter.common.EuApps
import com.eumeter.common.FamilyContext

/**
 * EUMETER'S "HIDE THE CLOCK … AND IN OTHER APPS", as euhome keeps it
 * (docs/ROUTINES.md §11.4): whether eumeter asks for it right now, until
 * when, and whether the person brought the clock back from here. The
 * drawing is [ClockCoverService]'s; the rules are [ClockCover]'s.
 *
 * NEVER A TRAP: while a cover is asked for, euhome's own notification has
 * "Show the clock". It lifts the cover at once, here, without waiting for
 * anyone ([showAgain]), and tells eumeter, whose own screens then show the
 * time again too. A routine's step also carries its end, so the cover goes
 * on time even if eumeter is not running to say so.
 */
object ClockHiding {
    private const val PREFS = "clock-cover"
    private const val CHANNEL = "clock"
    private const val NOTIF_ID = 0x30C10C4
    const val ACTION_SHOW = "com.eumeter.euhome.action.CLOCK_SHOW"
    /** eumeter's door for it (EumeterOffers.OP_SHOW_CLOCK). */
    private const val OP_SHOW_CLOCK = "show-clock"

    private fun prefs(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** eumeter asks for the clock to be covered in other apps (its last word). */
    fun asked(ctx: Context): Boolean = prefs(ctx).getBoolean("asked", false)
    private fun lifted(ctx: Context): Boolean = prefs(ctx).getBoolean("lifted", false)
    /** When the cover ends by itself (a routine's step); 0 = when eumeter says (a room's session). */
    fun until(ctx: Context): Long = prefs(ctx).getLong("until", 0L)

    /** Is the clock to be covered right now ([ClockCover.active])? */
    fun active(ctx: Context, now: Long = System.currentTimeMillis()): Boolean =
        ClockCover.active(asked(ctx), lifted(ctx), until(ctx), now)

    /** eumeter's word (Bell.follow). A new ask after a by-hand "show" covers again: that is the next session or run. */
    fun follow(ctx: Context, now: FamilyContext) {
        val want = now.hideClockOutsideNow
        val until = if (want) now.hideClockOutsideUntil else 0L
        val p = prefs(ctx)
        if (want == p.getBoolean("asked", false) && until == p.getLong("until", 0L)) return
        p.edit().putBoolean("asked", want).putLong("until", until).apply { if (!want) putBoolean("lifted", false) }.apply()
        changed(ctx)
    }

    /** "Show the clock", pressed on euhome's notification or page: the cover is gone at once, and eumeter is told. */
    fun showAgain(ctx: Context) {
        prefs(ctx).edit().putBoolean("lifted", true).apply()
        changed(ctx)
        val app = ctx.applicationContext
        Thread { runCatching { com.eumeter.seam.EuSeam.call(app, EuApps.EUMETER, OP_SHOW_CLOCK) } }.start()
    }

    /**
     * Does eumeter still ask? Looked up when the service is bound again with
     * an ask left standing (a reboot ends a session's word reaching here).
     * eumeter gone from the phone: nothing asks any more.
     */
    fun confirm(ctx: Context) {
        val app = ctx.applicationContext
        Thread {
            runCatching {
                val reply = com.eumeter.seam.EuSeam.call(app, EuApps.EUMETER, "context")
                if (reply != null) Bell.follow(app, FamilyContext.parse(reply.getString(FamilyContext.EXTRA_JSON)))
                else if (!com.eumeter.seam.EuSeam.installed(app, EuApps.EUMETER)) follow(app, FamilyContext.NONE)
            }
        }.start()
    }

    /** After any change (eumeter's word, by hand, the access switched, the end reached): the service and the notification brought in line. */
    fun changed(ctx: Context) {
        ClockCoverService.settle()
        notify(ctx)
    }

    // ── Placing by hand, and what this phone has named (euhome's page) ────

    fun hand(ctx: Context): ClockCover.ByHand = prefs(ctx).let {
        ClockCover.ByHand(ClockCover.Side.of(it.getString("side", null)), it.getInt("width", ClockCover.DEFAULT_WIDTH_DP), it.getBoolean("icons", true))
    }

    fun setHand(ctx: Context, hand: ClockCover.ByHand) {
        prefs(ctx).edit().putString("side", hand.side.key).putInt("width", hand.widthDp).putBoolean("icons", hand.icons).apply()
        ClockCoverService.settle()
    }

    fun looked(ctx: Context): Boolean = prefs(ctx).getBoolean("looked", false)
    fun foundBar(ctx: Context): Boolean = prefs(ctx).getBoolean("foundBar", false)
    fun foundLock(ctx: Context): Boolean = prefs(ctx).getBoolean("foundLock", false)

    /** The service looked: whether the system bar named a clock in the bar or on the lock screen (kept once true). */
    fun sawClocks(ctx: Context, bar: Boolean, lock: Boolean) {
        val p = prefs(ctx)
        if (p.getBoolean("looked", false) && (!bar || p.getBoolean("foundBar", false)) && (!lock || p.getBoolean("foundLock", false))) return
        p.edit().putBoolean("looked", true).apply {
            if (bar) putBoolean("foundBar", true)
            if (lock) putBoolean("foundLock", true)
        }.apply()
    }

    // ── The notification: the way back, wherever the person is ────────────

    fun prepareChannel(ctx: Context) {
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
        if (nm.getNotificationChannel(CHANNEL) == null) runCatching {
            nm.createNotificationChannel(NotificationChannel(CHANNEL, "Clock hidden in other apps", NotificationManager.IMPORTANCE_LOW))
        }
    }

    /** Up while a cover is asked for and the access is on; gone otherwise. It carries no time of its own. */
    fun notify(ctx: Context) {
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
        val now = System.currentTimeMillis()
        val words = ClockCover.notice(active(ctx, now), ClockCoverService.state(ctx))
        if (words == null) { runCatching { nm.cancel(NOTIF_ID) }; return }
        prepareChannel(ctx)
        val page = PendingIntent.getActivity(
            ctx, NOTIF_ID,
            Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                .setAction("com.eumeter.euhome.action.CLOCK_PAGE").putExtra(MainActivity.EXTRA_ASK, "clock"),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val show = PendingIntent.getBroadcast(
            ctx, NOTIF_ID, Intent(ctx, ClockShowReceiver::class.java).setAction(ACTION_SHOW),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val n = Notification.Builder(ctx, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_bell).setColor(0xFFD4860A.toInt())
            .setContentTitle(words.first)
            .setContentText(words.second)
            .setStyle(Notification.BigTextStyle().bigText(words.second))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            // no time of day on the notification that hides the time
            .setShowWhen(false)
            .setContentIntent(page)
            .setCategory(Notification.CATEGORY_STATUS)
            .addAction(Notification.Action.Builder(null, "Show the clock", show).build())
        until(ctx).takeIf { it > now }?.let { n.setTimeoutAfter(it - now) }
        runCatching { nm.notify(NOTIF_ID, n.build()) }
    }
}
