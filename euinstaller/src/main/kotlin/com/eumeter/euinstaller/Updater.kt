package com.eumeter.euinstaller

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.job.JobInfo
import android.app.job.JobScheduler
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.os.Build
import com.eumeter.common.EuApps
import com.eumeter.euinstaller.core.Asks
import com.eumeter.euinstaller.core.Channel
import com.eumeter.euinstaller.core.Done
import com.eumeter.euinstaller.core.Family
import com.eumeter.euinstaller.core.Family.hex
import com.eumeter.euinstaller.core.FamilyIndex
import com.eumeter.euinstaller.core.IndexReader
import com.eumeter.euinstaller.core.Installed
import com.eumeter.euinstaller.core.Kind
import com.eumeter.euinstaller.core.Nudge
import com.eumeter.euinstaller.core.ONCE_WORDS
import com.eumeter.euinstaller.core.OnTv
import com.eumeter.euinstaller.core.PhoneBuild
import com.eumeter.euinstaller.core.StoreBook
import com.eumeter.euinstaller.core.StoreShelf
import com.eumeter.euinstaller.core.asks
import com.eumeter.euinstaller.core.decide
import com.eumeter.euinstaller.core.everyTimeWhy
import com.eumeter.euinstaller.core.leftForLater
import com.eumeter.euinstaller.core.newPermissions
import com.eumeter.euinstaller.core.offered
import com.eumeter.euinstaller.core.olderThanHere
import com.eumeter.euinstaller.core.signedByFamily
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * EUINSTALLER'S WORK (docs/EUINSTALLER.md): read the family list, say what this phone has of it, and put apps on.
 * One install at a time. Everything it downloads is checked against the signed list before Android sees it.
 */
object Updater {
    data class Row(val build: PhoneBuild, val kind: Kind, val have: Installed?, val name: String, val what: String, val canOpen: Boolean,
        /** Why Android asks at every update of this app here; empty in the ordinary case (core/Asking.kt). */
        val asksNote: String = "",
        /** The app here is an early build that no public one has passed. */
        val onEarly: Boolean = false)

    data class Ui(
        val rows: List<Row> = emptyList(),
        val index: FamilyIndex? = null,
        /** The store's pages, when the list names them and they could be read. */
        val book: StoreBook? = null,
        /** The list is being read. */
        val checking: Boolean = false,
        /** The app being put on now (its package), and the ones that wait their turn. */
        val now: String? = null,
        val queued: List<String> = emptyList(),
        val canStop: Boolean = false,
        /** What is being done now ("Downloading", "Installing"), or null. */
        val doing: String? = null,
        /** Download progress of the app being fetched, 0..1. */
        val progress: Float? = null,
        /** Apps whose install waits for the person to confirm it (Android asks). */
        val waiting: Set<String> = emptySet(),
        /** The last thing that went wrong, said plainly. */
        val trouble: String? = null,
        /** Why Android asked about an update, said once on this phone ([ONCE_WORDS]); null when there is nothing to say. */
        val said: String? = null,
        /** What was put on or updated lately, the newest first. */
        val lately: List<Done> = emptyList(),
        /** "Try early builds" is on; what there is to say of the early list. */
        val early: Boolean = false, val earlySaid: String? = null,
    )

    val ui = MutableStateFlow(Ui())
    /** euinstaller's page is on the screen: Android's confirmation can be shown at once. */
    @Volatile var foreground = false
    private val one = Mutex()
    /** Installs asked for on the page go on when the page turns, or goes: they are not the page's. */
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    /** The package whose download was asked to stop. */
    @Volatile private var stopping: String? = null
    private val results = ConcurrentHashMap<Int, CompletableDeferred<Pair<Int, String?>>>()
    /** Android's confirmation for an install that waits for the person, by package. */
    val confirmations = ConcurrentHashMap<String, Intent>()

    // ------------------------------------------------------------------------------------------------- the list

    private fun kept(ctx: Context, ch: Channel = Channel.PUBLIC) = com.eumeter.euinstaller.core.KeptList(File(ctx.filesDir, "list"), ch)
    /** The early list last believed, while the switch is on. */
    private fun keptEarly(ctx: Context) = if (Store(ctx).early) kept(ctx, Channel.EARLY).read(testHost = testList(ctx) != null) else null

    /** What the last check found, from this phone alone, so the page is never empty while a new one is on its way. */
    suspend fun known(ctx: Context) = withContext(Dispatchers.IO) {
        if (ui.value.index != null) return@withContext
        ui.update { it.copy(early = Store(ctx).early) }
        val ix = offered(kept(ctx).read(testHost = testList(ctx) != null) ?: return@withContext, keptEarly(ctx), Build.VERSION.SDK_INT)
        val rows = rowsFor(ctx, ix)
        val book = StoreShelf(File(ctx.cacheDir, "store")) { _, _ -> throw IOException("not asked") }.book(ix)
        ui.update { if (it.index != null) it else it.copy(index = ix, rows = rows, book = book) }
        remembered(ctx)
    }

    /** What this phone remembers beside the list: what went on lately, and the one line that is said once. */
    private fun remembered(ctx: Context) {
        val store = Store(ctx)
        val lately = store.lately(); val once = store.once == 1
        ui.update { it.copy(lately = lately, said = if (saidOver) null else if (once) ONCE_WORDS else it.said) }
        if (foreground && ui.value.said != null) saidShown = true
    }

    /** The line said once has been on the screen with the page in front; it has been left since, and is not said again. */
    @Volatile private var saidShown = false
    @Volatile private var saidOver = false

    /** The page is in front again. */
    fun resumed() {
        foreground = true
        if (saidOver) ui.update { it.copy(said = null) } else if (ui.value.said != null) saidShown = true
    }

    /** The page is left. (Android's own question covers the page too: that is not leaving, the line has not been read yet.) */
    fun paused(ctx: Context) {
        foreground = false
        if (saidShown && confirmations.isEmpty()) { Store(ctx).let { if (it.once == 1) it.once = 2 }; saidOver = true }
    }

    /** Reads the newest list; on success the page's rows follow it. */
    suspend fun check(ctx: Context): Result<FamilyIndex> = withContext(Dispatchers.IO) {
        val store = Store(ctx)
        ui.update { it.copy(checking = true, trouble = null, early = store.early) }
        var earlySaid: String? = null
        val r = runCatching {
            // No list at the address: no release has been published yet (or it was taken down). Said as that,
            // not as a fault: the apps on the phone are untouched and nothing is wrong with them.
            val public = try { readList(ctx, Channel.PUBLIC, store.lastPublished) } catch (e: NotFound) { throw NotPublished() }
            store.lastPublished = public.published
            earlySaid = if (store.early) lookEarly(ctx, store) else null
            // (the switch as it is now: it may have been pressed while the lists were on their way)
            offered(public, keptEarly(ctx), Build.VERSION.SDK_INT)
        }
        r.onSuccess { ix ->
            store.lastCheck = System.currentTimeMillis()
            store.lastResult = "The list of ${ix.release} (${ix.phone.size} apps)"
            // the apps first; their pages may still be on the way (and an older book is better than none meanwhile)
            ui.update { it.copy(index = ix, rows = rowsFor(ctx, ix), early = store.early, earlySaid = earlySaid.takeIf { store.early }) }
            val book = shelf(ctx).book(ix)
            ui.update { it.copy(book = book ?: it.book, checking = false) }
        }.onFailure { e ->
            val words = if (e is NotPublished) NOT_PUBLISHED else "The list of apps could not be read: ${say(e)}."
            store.lastResult = words
            ui.update { it.copy(checking = false, trouble = words) }
        }
        r
    }

    private fun readList(ctx: Context, ch: Channel, last: String?): FamilyIndex {
        val test = testList(ctx)
        val url = if (test == null) ch.url else test.substringBeforeLast('/') + "/" + ch.file
        val json = fetchSmall(ctx, url); val sig = fetchSmall(ctx, "$url.sig")
        return IndexReader.read(json, sig, last, testHost = test != null, channel = ch).getOrThrow().also { kept(ctx, ch).keep(json, sig) }
    }

    /**
     * The early list, kept when it is believed. It never stands in the public one's way: none out is no fault, and one that
     * cannot be read leaves the last one believed. Returns what there is to say of it.
     */
    private fun lookEarly(ctx: Context, store: Store): String? = try {
        store.earlyPublished = readList(ctx, Channel.EARLY, store.earlyPublished).published
        null
    } catch (e: NotFound) { kept(ctx, Channel.EARLY).drop(); com.eumeter.euinstaller.shared.EARLY_NONE }
    catch (e: Exception) { "The early builds could not be read: ${say(e)}. The public ones are not affected." }

    /**
     * "Try early builds", from the switch in Settings and from nowhere else. Off: what was queued or waits for a yes is let
     * go (it may be an early build; an update that is still one comes back with the next look). Nothing installed is touched.
     */
    fun tryEarly(ctx: Context, on: Boolean) {
        val app = ctx.applicationContext
        scope.launch {
            Store(app).early = on
            if (!on) {
                ui.value.now?.let { stop(app, it) }
                confirmations.clear()
                val pi = app.packageManager.packageInstaller
                pi.mySessions.forEach { s -> if (!results.containsKey(s.sessionId)) runCatching { pi.abandonSession(s.sessionId) } }
                ui.update { it.copy(queued = emptyList(), waiting = emptySet(), earlySaid = null) }
                Store(app).wanted = emptyList()
            }
            ui.update { it.copy(early = on) }
            kept(app).read(testHost = testList(app) != null)?.let { p -> offered(p, keptEarly(app), Build.VERSION.SDK_INT) }?.let { ix ->
                ui.update { it.copy(index = ix, rows = rowsFor(app, ix)) }
            }
            check(app)
        }
    }

    /** The rows again from the list already read (after an install, or back on the page). */
    suspend fun refresh(ctx: Context) = withContext(Dispatchers.IO) {
        val ix = ui.value.index ?: return@withContext
        ui.update { it.copy(rows = rowsFor(ctx, ix), waiting = it.waiting.filter { p -> confirmations.containsKey(p) }.toSet()) }
        remembered(ctx)
    }

    private fun rowsFor(ctx: Context, ix: FamilyIndex): List<Row> {
        val order = EuApps.ALL.mapNotNull { it.androidPackage }
        val tv = isTv(ctx)
        return ix.phone.mapNotNull { b ->
            val app = EuApps.ALL.firstOrNull { it.androidPackage == b.pkg }
            val have = installed(ctx, b.pkg)
            if (!OnTv.shows(b, tv, have != null)) return@mapNotNull null
            val kind = decide(b, have, ix.commitOf(b), Build.VERSION.SDK_INT)
            // found the same by its source: the list's builds are followed from here on, whatever the next list's commit
            if (kind == Kind.UP_TO_DATE && have != null && have.sha256 != b.sha256) Store(ctx).setSameAs(b.pkg, have.lastUpdate, b.sha256)
            val name = app?.name ?: b.app
            // made for an Android too old for this one to update unasked (euhome, on purpose): said on its page, once, not at every update
            val why = if (have == null) "" else runCatching { ctx.packageManager.getApplicationInfo(b.pkg, 0).targetSdkVersion }.getOrNull()
                ?.let { everyTimeWhy(Build.VERSION.SDK_INT, it, name) }.orEmpty()
            // (a file that is also the public list's own is no early build any more)
            val onEarly = have?.sha256 != null && have.sha256 in Store(ctx).earlyFiles(b.pkg) && !(b.early == null && b.sha256 == have.sha256)
            Row(b, kind, have, name, app?.what ?: "", front(ctx, b.pkg) != null, why, onEarly)
        }.sortedBy { r -> order.indexOf(r.build.pkg).let { if (it < 0) Int.MAX_VALUE else it } }   // the family's own order, never alphabetical
    }

    /** A TV, a projector or a box: worked with a remote, no touch screen. */
    fun isTv(ctx: Context): Boolean =
        (ctx.getSystemService(Context.UI_MODE_SERVICE) as? android.app.UiModeManager)?.currentModeType == android.content.res.Configuration.UI_MODE_TYPE_TELEVISION ||
            ctx.packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK)

    private fun installed(ctx: Context, pkg: String): Installed? {
        val info: PackageInfo = runCatching { ctx.packageManager.getPackageInfo(pkg, 0) }.getOrNull() ?: return null
        val store = Store(ctx)
        val path = info.applicationInfo?.sourceDir
        val sum = path?.let { p ->
            store.cachedHash(pkg, p, info.lastUpdateTime) ?: runCatching { fileSha(File(p)) }.getOrNull()?.also { store.putHash(pkg, p, info.lastUpdateTime, it) }
        }
        val from = store.builtFrom(pkg)
        return Installed(info.versionName, info.lastUpdateTime, sum, from?.first, from?.second,
            fromList = sum != null && sum == store.publicFile(pkg), sameAs = store.sameAs(pkg, info.lastUpdateTime), versionCode = code(info))
    }

    // ------------------------------------------------------------------------------------------------- installing

    enum class Outcome { INSTALLED, WAITS_FOR_YOU, FAILED, STOPPED }
    private class Stopped : IOException("stopped")

    /** From the page: [pkgs] one after another, euinstaller itself last (its own update ends it). */
    fun enqueue(ctx: Context, pkgs: List<String>) {
        val app = ctx.applicationContext
        val fresh = pkgs.filter { p -> ui.value.let { it.now != p && p !in it.queued } }.sortedBy { it == app.packageName }
        ui.update { it.copy(queued = (it.queued + fresh).sortedBy { p -> p == app.packageName }) }
        if (fresh.isNotEmpty()) holdOn(app)
        fresh.forEach { _ -> scope.launch {
            one.withLock {
                val u = ui.value
                val pkg = u.queued.firstOrNull() ?: return@launch
                // (one step: never a moment with neither, or [held] would take the work for done)
                ui.update { it.copy(queued = it.queued - pkg, now = pkg) }
                val ix = u.index ?: return@launch ui.update { it.copy(now = null) }
                ix.phone.firstOrNull { it.pkg == pkg }?.let { put(app, it, ix, quiet = false) } ?: ui.update { it.copy(now = null) }
                keepWanted(app)
            }
        } }
    }

    // GOING ON WITH THE SCREEN LOCKED (Jim, 2026-12-30: "seems to stop when the screen locks"). An app without its page on
    // the screen is soon stopped by Android and its network with it. So a press on Install or Update also asks Android
    // for a job ([CheckJob.HOLD]) that does nothing but last as long as the work: while it runs, Android lets the work
    // go on. No permission and no notice. A job Android ends early is started again by itself, and what was still
    // wanted is kept, so it goes on even in a new process.
    private val holdLock = Any()
    private var holding = false

    private fun keepWanted(ctx: Context) { Store(ctx).wanted = ui.value.let { listOfNotNull(it.now) + it.queued } }

    private fun holdOn(ctx: Context) = synchronized(holdLock) {
        keepWanted(ctx)
        if (holding) return@synchronized
        val js = ctx.getSystemService(JobScheduler::class.java) ?: return@synchronized
        fun job() = JobInfo.Builder(CheckJob.HOLD, ComponentName(ctx, CheckJob::class.java))
            .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY).setBackoffCriteria(10_000L, JobInfo.BACKOFF_POLICY_LINEAR)
        runCatching {
            // at once, where Android has that; its share of those used up, an ordinary one
            val now = Build.VERSION.SDK_INT >= 31 && js.schedule(job().setExpedited(true).build()) == JobScheduler.RESULT_SUCCESS
            if (!now) js.schedule(job().build())
        }.onFailure { android.util.Log.w("euinstaller", "the job that lasts as long as the work could not be set", it) }
    }

    /** The job itself: lasts until nothing is being put on and nothing waits its turn. */
    suspend fun held(ctx: Context) {
        val left = synchronized(holdLock) { holding = true; Store(ctx).wanted }
        try {
            if (ui.value.now == null && ui.value.queued.isEmpty() && left.isNotEmpty()) {
                // a new process: what was wanted and is still newer than what is here
                known(ctx)
                enqueue(ctx, ui.value.rows.filter { it.build.pkg in left && (it.kind == Kind.UPDATE || it.have == null) }.map { it.build.pkg })
            }
            while (true) {
                ui.first { it.now == null && it.queued.isEmpty() }
                synchronized(holdLock) {
                    if (ui.value.let { it.now == null && it.queued.isEmpty() }) { holding = false; Store(ctx).wanted = emptyList(); return }
                }
            }
        } finally { synchronized(holdLock) { holding = false } }
    }

    /** Out of the queue, or its download ended. Once Android has the file it is Android's. */
    fun stop(ctx: Context, pkg: String) {
        ui.update { it.copy(queued = it.queued - pkg) }
        Store(ctx).let { it.wanted -= pkg }
        if (ui.value.now == pkg) stopping = pkg
    }

    /** What opens [pkg]: its front on a phone, or a TV's. */
    fun front(ctx: Context, pkg: String): Intent? = ctx.packageManager.run { if (isTv(ctx)) getLeanbackLaunchIntentForPackage(pkg) ?: getLaunchIntentForPackage(pkg) else getLaunchIntentForPackage(pkg) }

    fun shelf(ctx: Context) = StoreShelf(File(ctx.cacheDir, "store")) { url, most -> fetchSmall(ctx, url, most) }

    /**
     * Downloads [b], checks it is the list's file and signed by the family, and hands it to Android. [quiet]: from the
     * daily check; an install that needs the person is then left waiting on the page (and told, if asked) instead of
     * being put on the screen.
     */
    suspend fun install(ctx: Context, b: PhoneBuild, ix: FamilyIndex, quiet: Boolean = false): Outcome = one.withLock { put(ctx, b, ix, quiet) }

    private suspend fun put(ctx: Context, b: PhoneBuild, ix: FamilyIndex, quiet: Boolean): Outcome =
        withContext(Dispatchers.IO) {
            val name = EuApps.ALL.firstOrNull { it.androidPackage == b.pkg }?.name ?: b.app
            val dir = File(ctx.noBackupFilesDir, "downloads").apply { mkdirs() }
            dir.listFiles()?.forEach { it.delete() }   // what an earlier, cut-off run left
            val file = File(dir, b.file)
            try {
                stopping = null
                ui.update { it.copy(now = b.pkg, canStop = true, doing = "Downloading", progress = 0f, trouble = null) }
                download(ctx, ix.urlOf(b), file, b.size) { f -> if (stopping == b.pkg) throw Stopped(); ui.update { it.copy(progress = f) } }
                ui.update { it.copy(canStop = false, doing = "Checking", progress = null) }
                if (file.length() != b.size || fileSha(file) != b.sha256) throw IOException("the download is not the file the list names")
                val archive = checkArchive(ctx, file, b.pkg)
                val here = runCatching { ctx.packageManager.getPackageInfo(b.pkg, PackageManager.GET_PERMISSIONS) }.getOrNull()
                // never an older build over a newer one: said here, before Android is handed anything
                olderThanHere(b.versionCode, code(archive), here?.let(::code))?.let { throw IOException(it) }
                ui.update { it.copy(doing = "Installing") }
                // (written before: an install the person confirms later is this file too; it counts only while the app IS this file)
                Store(ctx).setPublicFile(b.pkg, b.sha256)
                if (b.early != null) {
                    if (!Store(ctx).early) throw Stopped()   // (switched off while it was coming down)
                    Store(ctx).addEarlyFile(b.pkg, b.sha256)
                }
                val (installer, owner) = cameBy(ctx, b.pkg)
                val what = Done(b.pkg, name, System.currentTimeMillis(), archive.versionName ?: b.versionName, byItself = quiet, fresh = here == null,
                    newPermissions = if (here == null) emptyList() else newPermissions(here.requestedPermissions.orEmpty().toList(), archive.requestedPermissions.orEmpty().toList()))
                val (status, message) = commit(ctx, file, b.pkg, what)
                when (status) {
                    PackageInstaller.STATUS_SUCCESS -> Outcome.INSTALLED
                    PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                        // why Android asked, said once on this phone: the app came another way, and after this it will not ask
                        if (here != null && asks(Build.VERSION.SDK_INT, b.pkg, installer, owner, archive.applicationInfo?.targetSdkVersion ?: 0, ctx.packageName) == Asks.THIS_ONCE)
                            Store(ctx).let { if (it.once == 0) it.once = 1 }
                        ui.update { it.copy(waiting = it.waiting + b.pkg) }
                        if (quiet) tellWaiting(ctx, name)
                        Outcome.WAITS_FOR_YOU
                    }
                    else -> { ui.update { it.copy(trouble = "$name was not installed: ${said(status, message)}") }; Outcome.FAILED }
                }
            } catch (e: Stopped) {
                Outcome.STOPPED
            } catch (e: Exception) {
                ui.update { it.copy(trouble = "$name was not installed: ${say(e)}") }
                Outcome.FAILED
            } finally {
                file.delete()
                // the rows before the app stops being "now", or it would say Update again for a moment
                refresh(ctx)
                ui.update { it.copy(now = null, canStop = false, doing = null, progress = null) }
            }
        }

    /** Android's version number of an app, installed or in a file. */
    private fun code(info: PackageInfo): Long = if (Build.VERSION.SDK_INT >= 28) info.longVersionCode else @Suppress("DEPRECATION") info.versionCode.toLong()

    /** The app's installer of record and, from Android 14, the app that owns its updates. */
    private fun cameBy(ctx: Context, pkg: String): Pair<String?, String?> = runCatching {
        val pm = ctx.packageManager
        if (Build.VERSION.SDK_INT >= 30) pm.getInstallSourceInfo(pkg).let { it.installingPackageName to (if (Build.VERSION.SDK_INT >= 34) it.updateOwnerPackageName else null) }
        else @Suppress("DEPRECATION") (pm.getInstallerPackageName(pkg) to null)
    }.getOrDefault(null to null)

    /**
     * Is [pkg] being used right now (on the screen, playing, ringing, recording)? Android 14 on says so to an app's
     * installer of record. An update ends the app it replaces, so the daily check leaves such an app for the next
     * day: an alarm that is ringing is never cut off by an update nobody asked for.
     * Before Android 14, and where Android cannot say, an app that plays sound is left while sound plays on the device
     * (core/Asking.kt, [leftForLater]): a film on a TV is not ended by an update nobody asked for. Other apps update.
     */
    private suspend fun inUse(ctx: Context, pkg: String): Boolean {
        if (pkg == ctx.packageName) return false
        // (Android 12 and 13 have no such question to ask: there, sound playing on the device is what can be heard)
        val sound = runCatching { (ctx.getSystemService(Context.AUDIO_SERVICE) as android.media.AudioManager).isMusicActive }.getOrDefault(false)
        var gentle: Boolean? = null
        if (Build.VERSION.SDK_INT >= 34) {
            val said = CompletableDeferred<Boolean>()
            try {
                ctx.packageManager.packageInstaller.checkInstallConstraints(listOf(pkg), PackageInstaller.InstallConstraints.GENTLE_UPDATE, { it.run() }) {
                    said.complete(!it.areAllConstraintsSatisfied())
                }
                gentle = withTimeoutOrNull(10_000L) { said.await() }
            } catch (e: Exception) { }   // (not its installer of record: Android will ask the person anyway)
        }
        return leftForLater(Build.VERSION.SDK_INT, gentle, sound, plays(ctx, pkg))
    }

    /** Is [pkg] an app that plays sound: one with a service for playing in the background (its manifest says so)? Unreadable: taken as yes. */
    private fun plays(ctx: Context, pkg: String): Boolean = runCatching {
        @Suppress("DEPRECATION")
        ctx.packageManager.getPackageInfo(pkg, PackageManager.GET_SERVICES).services.orEmpty()
            .any { Build.VERSION.SDK_INT >= 29 && it.foregroundServiceType and android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK != 0 }
    }.getOrDefault(true)

    /** The archive's package must be the list's, and its signer the family's. Returns what Android reads of it. */
    private fun checkArchive(ctx: Context, file: File, pkg: String): PackageInfo {
        val pm = ctx.packageManager
        @Suppress("DEPRECATION")
        val flags = PackageManager.GET_PERMISSIONS or (if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES else PackageManager.GET_SIGNATURES)
        val info = (if (Build.VERSION.SDK_INT >= 33) pm.getPackageArchiveInfo(file.path, PackageManager.PackageInfoFlags.of(flags.toLong()))
                    else @Suppress("DEPRECATION") pm.getPackageArchiveInfo(file.path, flags))
            ?: throw IOException("Android cannot read the download as an app")
        if (info.packageName != pkg) throw IOException("the download is ${info.packageName}, not $pkg")
        @Suppress("DEPRECATION")
        val certs = (if (Build.VERSION.SDK_INT >= 28) info.signingInfo?.apkContentsSigners else info.signatures).orEmpty()
        val sums = certs.map { MessageDigest.getInstance("SHA-256").digest(it.toByteArray()).hex() }
        if (!signedByFamily(sums, Build.VERSION.SDK_INT)) throw IOException("the download is not signed with the family's key")
        return info
    }

    /**
     * Hands the checked file to Android in a session of euinstaller's own, which makes euinstaller the app's installer
     * of record. Everything that is ours to say is said (core/Asking.kt has Android's rules):
     *   - no question, where Android allows that (12 on: an update of an app euinstaller installed, or of itself);
     *   - the file comes from a store (13 on): Android keeps that with the install, and Play Protect treats a file
     *     opened from a browser, a chat or a file manager more harshly than one a store put on;
     *   - the person asked for it (the reason kept with the install).
     * Nothing here, and nothing an app may set, answers Play Protect's own question for the person.
     */
    private suspend fun commit(ctx: Context, file: File, pkg: String, what: Done): Pair<Int, String?> {
        val pi = ctx.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(pkg)
            setSize(file.length())
            setInstallReason(PackageManager.INSTALL_REASON_USER)
            // an update of an app euinstaller put on goes on without asking (Android 12 on); anything else Android asks about
            if (Build.VERSION.SDK_INT >= 31) setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
            if (Build.VERSION.SDK_INT >= 33) setPackageSource(PackageInstaller.PACKAGE_SOURCE_STORE)
        }
        val id = pi.createSession(params)
        Store(ctx).setGoing(id, what)   // (kept on the phone: euinstaller's own update ends it before Android answers)
        val done = CompletableDeferred<Pair<Int, String?>>()
        results[id] = done
        try {
            pi.openSession(id).use { s ->
                s.openWrite("base.apk", 0, file.length()).use { out -> file.inputStream().use { it.copyTo(out, 1 shl 16) }; s.fsync(out) }
                val intent = Intent(ctx, InstallResult::class.java).setAction(InstallResult.ACTION).putExtra(InstallResult.PKG, pkg)
                val flags = PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
                s.commit(PendingIntent.getBroadcast(ctx, id, intent, flags).intentSender)
            }
            return withTimeoutOrNull(10 * 60_000L) { done.await() } ?: (PackageInstaller.STATUS_FAILURE to "Android did not answer")
        } catch (e: Exception) {
            runCatching { pi.abandonSession(id) }
            Store(ctx).endGoing(id)
            throw e
        } finally { results.remove(id) }
    }

    /** From [InstallResult]: Android's answer about a session. */
    fun answered(ctx: Context, session: Int, pkg: String, status: Int, message: String?, confirm: Intent?) {
        if (status == PackageInstaller.STATUS_PENDING_USER_ACTION && confirm != null) {
            confirmations[pkg] = confirm
            // (the person is asked: whatever started it, it will not have gone on by itself)
            Store(ctx).let { st -> st.going(session)?.takeIf { it.byItself }?.let { st.setGoing(session, it.copy(byItself = false)) } }
            if (foreground) confirm(ctx, pkg)
        } else {
            confirmations.remove(pkg)
            ui.update { it.copy(waiting = it.waiting - pkg) }
            // it went on: the quiet line under Updates, with the time it did
            val store = Store(ctx)
            if (status == PackageInstaller.STATUS_SUCCESS) store.going(session)?.let { store.addLately(it.copy(at = System.currentTimeMillis())) }
            store.endGoing(session)
            remembered(ctx)
        }
        val waited = results[session]
        if (waited != null) { waited.complete(status to message); return }
        // the answer to Android's question, long after the install was handed over: a no from Android is said here, or
        // nowhere (found 2026-12-20: Install was pressed and the page only said Get again). The person's own Cancel is no fault.
        if (status !in listOf(PackageInstaller.STATUS_SUCCESS, PackageInstaller.STATUS_PENDING_USER_ACTION, PackageInstaller.STATUS_FAILURE_ABORTED))
            ui.update { u -> u.copy(trouble = "${u.rows.firstOrNull { it.build.pkg == pkg }?.name ?: pkg} was not installed: ${said(status, message)}") }
    }

    /** Puts Android's confirmation for [pkg] on the screen. */
    fun confirm(ctx: Context, pkg: String) {
        val i = confirmations[pkg] ?: return
        runCatching { ctx.startActivity(Intent(i).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }

    // ------------------------------------------------------------------------------------------------- once a day

    /**
     * The daily check ([CheckJob]): read the list, and put on every update that can go on. New apps are never put on unasked.
     * [except]: the app whose start brought this run about ([nudged]); it is in the person's hands this minute, and an
     * update ends the app it replaces. True when an update was left because its app is in use.
     */
    suspend fun daily(ctx: Context, except: String? = null): Boolean {
        val ix = check(ctx).getOrNull() ?: return false
        Store(ctx).lastDaily = System.currentTimeMillis()   // (only a check that read its list: a failed one is not a fresh one)
        if (!Store(ctx).auto || !ctx.packageManager.canRequestPackageInstalls()) return false
        val due = ui.value.rows.filter { it.kind == Kind.UPDATE }
        var left = false
        // euinstaller itself last: its own update ends this run
        for (r in due.sortedBy { it.build.pkg == ctx.packageName }) {
            if (r.build.pkg == except || inUse(ctx, r.build.pkg)) { left = true; continue }   // (in use now: later, tomorrow, or when Update is pressed)
            install(ctx, r.build, ix, quiet = true)
        }
        return left
    }

    /**
     * A FAMILY APP SAID "CHECK, IF YOU HAVE NOT LATELY" (eu-seam EuNudge; the rules are core/Nudge.kt). [family]: the
     * caller is the family's, as Android names and signs it. Taken: the daily check is set again if Android had
     * dropped it, and run once as a job under the daily check's own conditions, so a nudge never reads the list on
     * a metered network or a low battery, and never does what the daily check would not.
     */
    fun nudged(ctx: Context, caller: String?, family: Boolean, now: Long = System.currentTimeMillis()): Nudge.Says {
        val store = Store(ctx)
        val says = Nudge.says(now, family, store.auto, store.lastDaily, store.lastNudge)
        if (says != Nudge.Says.CHECKS) return says
        store.lastNudge = now
        schedule(ctx)
        once(ctx, caller, Nudge.LATER_TIMES, 0)
        return says
    }

    /** The daily check once more, as a job of its own ([CheckJob.NUDGED]): [wait] from now, then when its conditions are met. */
    private fun once(ctx: Context, except: String?, left: Int, wait: Long) {
        val js = ctx.getSystemService(JobScheduler::class.java) ?: return
        val extras = android.os.PersistableBundle().apply { if (except != null) putString(CheckJob.EXCEPT, except); putInt(CheckJob.LEFT, left) }
        runCatching { js.schedule(conditions(JobInfo.Builder(CheckJob.NUDGED, ComponentName(ctx, CheckJob::class.java)))
            .apply { if (wait > 0) setMinimumLatency(wait) }
            .setExtras(extras).build()) }.onFailure { android.util.Log.w("euinstaller", "the nudged check could not be set", it) }
    }

    /**
     * The run a nudge brought about. An update left because its app was in use (the app that nudged always is) is
     * looked at again [Nudge.LATER_MS] later, [left] times at most: on a TV the app that is opened every evening
     * would otherwise never be the one that is updated.
     */
    suspend fun nudgedRun(ctx: Context, except: String?, left: Int) {
        if (daily(ctx, except) && Store(ctx).auto) Nudge.again(left)?.let { more -> once(ctx, null, more, Nudge.LATER_MS) }
    }

    /** What the daily check waits for, and so everything that stands in for it: Wi-Fi or another unmetered network, battery not low; kept across a restart. */
    private fun conditions(b: JobInfo.Builder): JobInfo.Builder = b
        .setRequiredNetworkType(JobInfo.NETWORK_TYPE_UNMETERED)
        .setRequiresBatteryNotLow(true)
        .setPersisted(true)   // (kept across a restart: the one reason for RECEIVE_BOOT_COMPLETED)

    fun schedule(ctx: Context) {
        val js = ctx.getSystemService(JobScheduler::class.java) ?: return
        if (!Store(ctx).auto) { js.cancel(CheckJob.ID); js.cancel(CheckJob.NUDGED); return }
        if (js.getPendingJob(CheckJob.ID) != null) return
        // never fatal: without the daily check the page still works (2026-12-18, the emulator test: a missing
        // permission here ended the app as it started)
        runCatching { js.schedule(conditions(JobInfo.Builder(CheckJob.ID, ComponentName(ctx, CheckJob::class.java)))
            .setPeriodic(24 * 60 * 60_000L)
            .build()) }.onFailure { android.util.Log.w("euinstaller", "the daily check could not be set", it) }
    }

    // ------------------------------------------------------------------------------------------------- helpers

    private const val CHANNEL = "waiting"

    private fun tellWaiting(ctx: Context, name: String) {
        if (!Store(ctx).tell) return
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
        if (Build.VERSION.SDK_INT >= 33 && !nm.areNotificationsEnabled()) return
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "Updates that need you", NotificationManager.IMPORTANCE_DEFAULT))
        val open = PendingIntent.getActivity(ctx, 0, Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE)
        nm.notify(1, android.app.Notification.Builder(ctx, CHANNEL)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle("An update needs you")
            .setContentText("$name is ready; Android asks you to allow it.")
            .setContentIntent(open).setAutoCancel(true).build())
    }

    private fun debuggable(ctx: Context) = ctx.applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE != 0

    /** A debug build only: the list the tests serve to the emulator (set over adb by src/debug's TestList). */
    private fun testList(ctx: Context): String? = if (!debuggable(ctx)) null else Store(ctx).testList?.takeIf(Family::isTest)

    private fun connect(ctx: Context, url: String): HttpURLConnection {
        if (!url.startsWith("https://") && !(Family.isTest(url) && testList(ctx) != null)) throw IOException("not an https address: $url")
        return (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 30_000; readTimeout = 60_000; instanceFollowRedirects = true
            setRequestProperty("User-Agent", "euinstaller")
        }
    }

    private class NotFound : IOException("the server answered 404")
    private class NotPublished : IOException("no release published yet")

    private fun fetchSmall(ctx: Context, url: String, most: Long = 4L shl 20): ByteArray {
        val c = connect(ctx, url)
        try {
            if (c.responseCode == 404) throw NotFound()
            if (c.responseCode != 200) throw IOException("the server answered ${c.responseCode}")
            return c.inputStream.use { s ->
                val out = java.io.ByteArrayOutputStream(); val buf = ByteArray(1 shl 14)
                while (true) { val n = s.read(buf); if (n < 0) break; out.write(buf, 0, n); if (out.size() > most) throw IOException("$url is too large") }
                out.toByteArray()
            }
        } finally { c.disconnect() }
    }

    private fun download(ctx: Context, url: String, to: File, size: Long, progress: (Float) -> Unit) =
        com.eumeter.euinstaller.core.Download.whole(to, size, { connect(ctx, url) }, ends = { it is Stopped }, progress = progress)

    private fun fileSha(f: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        f.inputStream().use { s -> val buf = ByteArray(1 shl 16); while (true) { val n = s.read(buf); if (n < 0) break; md.update(buf, 0, n) } }
        return md.digest().hex()
    }

    /** Android's reasons in plain words, with what to do; its own words where there are none better. */
    private fun said(status: Int, message: String?): String = com.eumeter.euinstaller.core.refusal(message)
        ?: if (status == PackageInstaller.STATUS_FAILURE_BLOCKED) "this phone held it back. Play Protect, or whoever manages the phone, may have said no."
        else message ?: "Android said no ($status)."

    private fun say(e: Throwable): String = when (e) {
        is java.net.UnknownHostException -> "no connection to the internet"
        is java.net.SocketTimeoutException -> "the connection timed out"
        is java.net.ConnectException, is java.net.NoRouteToHostException -> "the place they come from did not answer"
        else -> e.message ?: e.javaClass.simpleName
    }
}

/** What the page says while no release has been published at the list's address. */
const val NOT_PUBLISHED = "No release has been published yet. Your apps stay as they are; this page fills in once one is."
