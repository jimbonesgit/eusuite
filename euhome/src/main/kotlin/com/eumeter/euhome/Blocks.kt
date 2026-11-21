package com.eumeter.euhome

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import com.eumeter.common.AppBlocks
import com.eumeter.common.SafeFile
import java.io.File

/**
 * APP BLOCKING (eu-common AppBlocks; docs/ROUTINES.md §8): the blocks
 * eumeter's routines asked for, KEPT HERE so they hold whatever happens to
 * eumeter — a closed app, a dead process, an uninstall — and end on time.
 *
 * The book lives in one small file (blocks.json, euhome's own storage),
 * written after every change and read back the first time anything here
 * runs: a reboot, a restarted process, the accessibility service being
 * bound again. [reconcile] settles what ended while nothing ran (at each
 * block's own end time) and puts the notification of every block still
 * running back up.
 *
 * Who keeps the apps closed is [com.eumeter.euhome.BlockService]; this is
 * only the book and its notification.
 */
object Blocks {
    private const val CHANNEL = "blocks"
    private const val FILE = "blocks.json"
    private val lock = Any()
    @Volatile private var book: AppBlocks.Book? = null
    /** True while any block runs or waits: the service's cheap first look. */
    @Volatile var anyPending: Boolean = false
        private set

    private fun book(ctx: Context): AppBlocks.Book = book ?: synchronized(lock) {
        book ?: AppBlocks.Book().also { b ->
            b.load(runCatching { File(ctx.filesDir, FILE).readText() }.getOrNull())
            book = b
            anyPending = b.pending(System.currentTimeMillis()).isNotEmpty()
        }
    }

    private fun save(ctx: Context, b: AppBlocks.Book) {
        anyPending = b.pending(System.currentTimeMillis()).isNotEmpty()
        runCatching { SafeFile.writeText(File(ctx.filesDir, FILE), b.toJson(), ownerOnly = true) }
    }

    /** Is the blocking access on (euhome's App blocking service, in Android's Accessibility settings)? */
    fun ready(ctx: Context): Boolean = BlockService.enabled(ctx)

    // ── eumeter's asks (EuhomeOffers) ─────────────────────────────────────

    fun start(ctx: Context, asked: AppBlocks.Block): AppBlocks.Answer = synchronized(lock) {
        val b = book(ctx)
        val now = System.currentTimeMillis()
        b.reconcile(now)
        val apps = appsCount(ctx, asked)
        val a = b.start(asked, now, apps)
        if (a.ok && a.why == null) { save(ctx, b); a.block?.let { notify(ctx, it) } }
        a
    }.also { if (it.ok && it.why == null) changed(ctx, emptyList()) }

    /**
     * Ends block [id] early: a gentle one when asked; a firm one only from
     * euhome's own screen, once its emergency countdown begun at
     * [emergencyAskedAt] has run (AppBlocks.EmergencyWait).
     */
    fun stop(ctx: Context, id: String, emergencyAskedAt: Long? = null): AppBlocks.Answer = synchronized(lock) {
        val b = book(ctx)
        val a = b.stop(id, System.currentTimeMillis(), emergencyAskedAt)
        if (a.ok) { save(ctx, b); cancel(ctx, id) }
        a
    }.also { a -> if (a.ok) changed(ctx, listOfNotNull(a.block)) }

    /** Running or about to (for eumeter's routine line and euhome's page). */
    fun pending(ctx: Context): List<AppBlocks.Block> {
        var ended: List<AppBlocks.Block> = emptyList()
        val out = synchronized(lock) {
            val b = book(ctx); val now = System.currentTimeMillis()
            ended = b.reconcile(now)
            if (ended.isNotEmpty()) save(ctx, b)
            b.pending(now)
        }
        if (ended.isNotEmpty()) changed(ctx, ended)
        return out
    }

    /** Finished blocks that began in [from, to], as eumeter's rows. */
    fun rows(ctx: Context, from: Long, to: Long): List<com.eumeter.common.UseRows.Row> {
        var ended: List<AppBlocks.Block> = emptyList()
        val out = synchronized(lock) {
            val b = book(ctx)
            ended = b.reconcile(System.currentTimeMillis())
            if (ended.isNotEmpty()) save(ctx, b)
            b.rows(from, to)
        }
        if (ended.isNotEmpty()) changed(ctx, ended)
        return out
    }

    /** The let-through blocks running now: their choices (Quiet; LetThrough.admitsAll). */
    fun quieting(ctx: Context): List<AppBlocks.Block> {
        if (!anyPending && book != null) return emptyList()
        var ended: List<AppBlocks.Block> = emptyList()
        val out = synchronized(lock) {
            val b = book(ctx); val now = System.currentTimeMillis()
            ended = b.reconcile(now)
            if (ended.isNotEmpty()) save(ctx, b)
            b.quieting(now)
        }
        if (ended.isNotEmpty()) changed(ctx, ended)
        return out
    }

    /** Let through: one call or message block [id] held quietly. */
    fun heldOne(ctx: Context, id: String) = synchronized(lock) { val b = book(ctx); b.heldOne(id); save(ctx, b) }

    /**
     * After a block began or ended: calls and messages quieted or let go
     * (Quiet), what a finished block held said once, and a wake set for the
     * next end — so a block's quiet never outlasts it, with nothing running.
     */
    private fun changed(ctx: Context, ended: List<AppBlocks.Block>) {
        runCatching { Quiet.settle(ctx) }
        if (ended.isNotEmpty()) runCatching { Quiet.release(ctx, ended) }
        runCatching { wakeAtNextEnd(ctx) }
    }

    private fun wakeAtNextEnd(ctx: Context) {
        val am = ctx.getSystemService(android.app.AlarmManager::class.java) ?: return
        val pi = PendingIntent.getBroadcast(
            ctx, 0x30EE0001, Intent(ctx, BlockActionReceiver::class.java).setAction(BlockActionReceiver.ACTION_SETTLE),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val next = synchronized(lock) { book(ctx).nextEnd(System.currentTimeMillis()) }
        if (next == null) { am.cancel(pi); return }
        // a second after the end; exact where Android lets euhome (it targets 32: granted at install), else as near as it allows
        val at = next + 1_000L
        val exact = android.os.Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms()
        runCatching {
            if (exact) am.setExactAndAllowWhileIdle(android.app.AlarmManager.RTC_WAKEUP, at, pi)
            else am.setAndAllowWhileIdle(android.app.AlarmManager.RTC_WAKEUP, at, pi)
        }.onFailure { runCatching { am.setAndAllowWhileIdle(android.app.AlarmManager.RTC_WAKEUP, at, pi) } }
    }

    // ── The service's questions ───────────────────────────────────────────

    /** The block that keeps [pkg] closed now, if one does. */
    fun blockerOf(ctx: Context, pkg: String): AppBlocks.Block? {
        if (!anyPending && book != null) return null
        var ended: List<AppBlocks.Block> = emptyList()
        val out = synchronized(lock) {
            val b = book(ctx); val now = System.currentTimeMillis()
            ended = b.reconcile(now)
            if (ended.isNotEmpty()) save(ctx, b)
            b.blockerOf(pkg, now, essentials(ctx))
        }
        if (ended.isNotEmpty()) changed(ctx, ended)
        return out
    }

    fun attempt(ctx: Context, id: String) = synchronized(lock) { val b = book(ctx); b.attempt(id); save(ctx, b) }

    /** Gentle: [pkg] may open for a few minutes. */
    fun openAnyway(ctx: Context, id: String, pkg: String): Boolean = synchronized(lock) {
        val b = book(ctx)
        b.openAnyway(id, pkg, System.currentTimeMillis()).also { if (it) save(ctx, b) }
    }

    fun get(ctx: Context, id: String): AppBlocks.Block? = synchronized(lock) { book(ctx).get(id) }

    /**
     * After a reboot, an update, the service bound again: settle the book
     * and put each running block's notification back (a reboot clears them).
     */
    fun reconcile(ctx: Context) {
        var ended: List<AppBlocks.Block> = emptyList()
        val running = synchronized(lock) {
            val b = book(ctx); val now = System.currentTimeMillis()
            ended = b.reconcile(now)
            save(ctx, b)
            ended.forEach { cancel(ctx, it.id) }
            b.pending(now)
        }
        running.forEach { notify(ctx, it) }
        changed(ctx, ended)
    }

    // ── This phone's own essentials ───────────────────────────────────────

    @Volatile private var essentialsAt = 0L
    @Volatile private var essentialsCache: Set<String> = emptySet()

    /**
     * What this phone adds to AppBlocks.ALWAYS_OPEN: its default dialer and
     * SMS app, every home screen, every keyboard, the clock app that sets
     * alarms. Looked up again every ten minutes (a new default takes effect).
     */
    fun essentials(ctx: Context): Set<String> {
        val now = System.currentTimeMillis()
        if (now - essentialsAt < 10 * 60_000L && essentialsCache.isNotEmpty()) return essentialsCache
        val pm = ctx.packageManager
        val out = HashSet<String>()
        out += ctx.packageName
        fun resolvers(i: Intent) = runCatching { pm.queryIntentActivities(i, PackageManager.MATCH_DEFAULT_ONLY).map { it.activityInfo.packageName } }.getOrDefault(emptyList())
        out += resolvers(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME))
        out += resolvers(Intent(android.provider.AlarmClock.ACTION_SET_ALARM))
        out += resolvers(Intent(android.provider.AlarmClock.ACTION_SHOW_ALARMS))
        out += resolvers(Intent(Intent.ACTION_DIAL))
        // Android's Settings, always open (Jim, 2026-11-21), whatever this phone calls it
        out += resolvers(Intent(android.provider.Settings.ACTION_SETTINGS))
        runCatching { ctx.getSystemService(android.telecom.TelecomManager::class.java)?.let { t -> t.defaultDialerPackage?.let(out::add); t.systemDialerPackage?.let(out::add) } }
        runCatching { android.provider.Telephony.Sms.getDefaultSmsPackage(ctx)?.let(out::add) }
        runCatching {
            ctx.getSystemService(android.view.inputmethod.InputMethodManager::class.java)?.enabledInputMethodList?.forEach { out += it.packageName }
        }
        essentialsCache = out; essentialsAt = now
        return out
    }

    /** How many of this phone's apps [b] keeps closed (the notification's number). */
    private fun appsCount(ctx: Context, b: AppBlocks.Block): Int {
        if (b.what == AppBlocks.What.BLOCK) return b.packages.count { !AppBlocks.isEssential(it, essentials(ctx)) }
        val launchable = runCatching {
            ctx.packageManager.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
                .map { it.activityInfo.packageName }.toSet()
        }.getOrDefault(emptySet())
        val ess = essentials(ctx)
        return launchable.count { !AppBlocks.isEssential(it, ess) && (b.what == AppBlocks.What.ESSENTIALS || it !in b.packages) }
    }

    // ── The notification: "Blocking 12 apps until 18:30" ──────────────────

    fun prepareChannel(ctx: Context) {
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
        if (nm.getNotificationChannel(CHANNEL) == null) runCatching {
            nm.createNotificationChannel(NotificationChannel(CHANNEL, "App blocks from eumeter's routines", NotificationManager.IMPORTANCE_LOW))
        }
    }

    private fun notifId(id: String) = (id.hashCode() and 0x0FFFFFFF) or 0x30000000

    fun hhmm(at: Long): String = java.time.Instant.ofEpochMilli(at).atZone(java.time.ZoneId.systemDefault()).let { "%02d:%02d".format(it.hour, it.minute) }

    /**
     * The block's notification: what and until when, a countdown, gone by
     * itself at the end (setTimeoutAfter — nothing has to wake for it). A
     * tap opens euhome's page; a gentle block has End.
     */
    fun notify(ctx: Context, b: AppBlocks.Block) {
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
        val now = System.currentTimeMillis()
        if (b.finished || b.endAt <= now) return
        prepareChannel(ctx)
        val open = PendingIntent.getActivity(
            ctx, notifId(b.id), Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val n = Notification.Builder(ctx, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_bell).setColor(0xFFD4860A.toInt())
            .setContentTitle(AppBlocks.line(b, hhmm(b.endAt)))
            .setContentText(b.routineName + if (b.firm) " · firm" else " · gentle")
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(true).setWhen(b.endAt).setUsesChronometer(true).setChronometerCountDown(true)
            .setTimeoutAfter(b.endAt - now)
            .setContentIntent(open)
            .setCategory(Notification.CATEGORY_STATUS)
        if (!b.firm) {
            val end = PendingIntent.getBroadcast(
                ctx, notifId(b.id), Intent(ctx, BlockActionReceiver::class.java).setAction(BlockActionReceiver.ACTION_END).putExtra(BlockActionReceiver.EXTRA_ID, b.id),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            n.addAction(Notification.Action.Builder(null, "End", end).build())
        }
        runCatching { nm.notify(notifId(b.id), n.build()) }
    }

    fun cancel(ctx: Context, id: String) {
        runCatching { ctx.getSystemService(NotificationManager::class.java)?.cancel(notifId(id)) }
    }
}
