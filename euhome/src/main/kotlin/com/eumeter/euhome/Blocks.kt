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

    /**
     * Will something keep blocked apps closed: euhome's App blocking service
     * switched on in Android's Accessibility settings AND running (BlockWords;
     * a moment after a process start counts, Android is still connecting it).
     */
    fun ready(ctx: Context): Boolean = BlockWords.working(BlockService.state(ctx))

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
            // euhome's own test of blocking is not a routine's block: never a row in eumeter's record
            b.rows(from, to).filterNot(BlockTrial::isTrialRow)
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

    // ── eumeter's "Hide the clock" (docs/ROUTINES.md §11.4) ───────────────
    // While eumeter says the clock is hidden (a room's rule in force, or a
    // routine's step: FamilyContext.hideClockNow), euhome's own words name
    // no time of day: "until its time is up", never "until 18:30". How long
    // is left still shows — that is a duration, not the clock.

    private const val CLOCK_PREFS = "family-clock"
    const val TIME_UP = "its time is up"

    fun clockHidden(ctx: Context): Boolean = ctx.getSharedPreferences(CLOCK_PREFS, Context.MODE_PRIVATE).getBoolean("hidden", false)

    /** eumeter's word (Bell.follow): kept, and every running block's notification worded again when it changed. */
    fun followClock(ctx: Context, hidden: Boolean) {
        if (hidden == clockHidden(ctx)) return
        ctx.getSharedPreferences(CLOCK_PREFS, Context.MODE_PRIVATE).edit().putBoolean("hidden", hidden).apply()
        runCatching { pending(ctx).forEach { notify(ctx, it) } }
    }

    /** When a block ends, for a sentence after "until": "18:30", or [TIME_UP] while the clock is hidden. */
    fun endWord(ctx: Context, at: Long): String = if (clockHidden(ctx)) TIME_UP else hhmm(at)

    /** "at 18:30" / "when its time is up". */
    fun atEnd(word: String): String = if (word == TIME_UP) "when $word" else "at $word"

    /**
     * The block's notification: what and until when, a countdown, gone by
     * itself at the end (setTimeoutAfter — nothing has to wake for it). A
     * tap opens euhome's page on the running blocks (U107); a gentle block
     * has End, which opens the same place and asks there (U48: it was one
     * tap round the pause).
     *
     * IT SAYS THE TRUTH (U44): while nothing keeps the apps closed — App
     * blocking switched off, or on with its service not running — the same
     * notification says "Not blocking: …" instead of "Blocking 12 apps". It
     * is posted again whenever that changes ([serviceChanged]).
     */
    fun notify(ctx: Context, b: AppBlocks.Block) {
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
        val now = System.currentTimeMillis()
        if (b.finished || b.endAt <= now) return
        prepareChannel(ctx)
        val state = BlockService.state(ctx)
        // just started: Android connects the service in a moment; look again before saying it isn't running
        if (state == BlockWords.Service.STARTING) lookAgainSoon(ctx)
        val bad = BlockWords.unenforced(state, b.routineName, endWord(ctx, b.endAt))
        fun page(code: Int, end: Boolean) = PendingIntent.getActivity(
            ctx, code,
            Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                // told apart by action: extras alone don't make two PendingIntents different
                .setAction(if (end) "com.eumeter.euhome.action.BLOCK_END_ASK" else "com.eumeter.euhome.action.BLOCK_SHOW")
                .setData(android.net.Uri.fromParts("euhome-block", b.id, null))
                .putExtra(MainActivity.EXTRA_ASK, "blocks")
                .apply { if (end) putExtra(MainActivity.EXTRA_END, b.id) },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val text = bad?.second ?: (b.routineName + if (b.firm) " · firm" else " · gentle")
        val n = Notification.Builder(ctx, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_bell).setColor(0xFFD4860A.toInt())
            .setContentTitle(bad?.first ?: AppBlocks.line(b, endWord(ctx, b.endAt)))
            .setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(text))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(true).setWhen(b.endAt).setUsesChronometer(true).setChronometerCountDown(true)
            .setTimeoutAfter(b.endAt - now)
            .setContentIntent(page(notifId(b.id), end = false))
            .setCategory(Notification.CATEGORY_STATUS)
        if (!b.firm) n.addAction(Notification.Action.Builder(null, "End…", page(notifId(b.id) xor 0x08000000, end = true)).build())
        runCatching { nm.notify(notifId(b.id), n.build()) }
    }

    /**
     * App blocking was switched on or off, connected or dropped — or the
     * page was opened: every running block's notification is put up again
     * in the words that are true now ([notify]).
     */
    fun serviceChanged(ctx: Context) {
        runCatching { pending(ctx).forEach { notify(ctx, it) } }
        // the settings string and the connection change a moment apart: one more look once both have settled
        lookAgainSoon(ctx)
    }

    private val main = android.os.Handler(android.os.Looper.getMainLooper())
    @Volatile private var lookingAgain = false

    private fun lookAgainSoon(ctx: Context) {
        if (lookingAgain) return
        lookingAgain = true
        val app = ctx.applicationContext
        main.postDelayed({
            lookingAgain = false
            runCatching { pending(app).forEach { notify(app, it) } }
        }, BlockWords.SETTLE_MS + 1_000L)
    }

    // ── The test of blocking (BlockTrial) ─────────────────────────────────

    /** An app the test can run on: its package and the name the phone shows. */
    class TrialApp(val pkg: String, val name: String)

    /**
     * The apps a test can block, as the phone lists them (those with an icon
     * of their own, but for the essentials and the family), and the sample
     * it runs on unless another is chosen: a calculator, a calendar, a
     * gallery or a music app where the phone names one. Not on the main thread.
     */
    fun trialApps(ctx: Context): Pair<List<TrialApp>, TrialApp?> {
        val pm = ctx.packageManager
        val ess = essentials(ctx)
        val launchable = runCatching {
            pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0).map { it.activityInfo.packageName }.distinct()
        }.getOrDefault(emptyList())
        val apps = launchable.filter { BlockTrial.sample(listOf(it), emptyList(), ess) != null }.mapNotNull { p ->
            runCatching { TrialApp(p, pm.getApplicationLabel(pm.getApplicationInfo(p, 0)).toString()) }.getOrNull()
        }
        val preferred = listOf(Intent.CATEGORY_APP_CALCULATOR, Intent.CATEGORY_APP_CALENDAR, Intent.CATEGORY_APP_GALLERY, Intent.CATEGORY_APP_MUSIC).flatMap { c ->
            runCatching { pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(c), 0).map { it.activityInfo.packageName } }.getOrDefault(emptyList())
        }
        val sample = BlockTrial.sample(apps.map { it.pkg }, preferred, ess)
        return apps to apps.firstOrNull { it.pkg == sample }
    }

    // ── What still opens (the block screen, U108) ─────────────────────────

    /** [allowed]: the apps an "allow only" block names; [essentials]: what always opens; [everythingElse]: a list is blocked, the rest opens. */
    class StillOpen(val allowed: List<String>, val essentials: List<String>, val everythingElse: Boolean)

    /**
     * What a person can still open under [b], by the names their phone
     * shows: only apps with an icon of their own (the keyboard and the
     * system's own surfaces always work and aren't "opened"). The family
     * first, then as the phone lists them. Not on the main thread.
     */
    fun stillOpen(ctx: Context, b: AppBlocks.Block): StillOpen {
        val pm = ctx.packageManager
        fun names(pkgs: Collection<String>): List<String> = pkgs.asSequence()
            .filter { it != ctx.packageName && runCatching { pm.getLaunchIntentForPackage(it) }.getOrNull() != null }
            .sortedBy { !it.startsWith("com.eumeter.") }
            .mapNotNull { p -> runCatching { pm.getApplicationLabel(pm.getApplicationInfo(p, 0)).toString() }.getOrNull() }
            .distinct().toList()
        val ess = names(AppBlocks.ALWAYS_OPEN + essentials(ctx))
        return when (b.what) {
            AppBlocks.What.BLOCK -> StillOpen(emptyList(), ess, everythingElse = true)
            AppBlocks.What.ALLOW -> StillOpen(names(b.packages).filter { it !in ess }, ess, everythingElse = false)
            AppBlocks.What.ESSENTIALS -> StillOpen(emptyList(), ess, everythingElse = false)
        }
    }

    fun cancel(ctx: Context, id: String) {
        runCatching { ctx.getSystemService(NotificationManager::class.java)?.cancel(notifId(id)) }
    }
}
