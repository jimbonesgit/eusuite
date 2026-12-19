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
import com.eumeter.euinstaller.core.Family
import com.eumeter.euinstaller.core.Family.hex
import com.eumeter.euinstaller.core.FamilyIndex
import com.eumeter.euinstaller.core.IndexReader
import com.eumeter.euinstaller.core.Installed
import com.eumeter.euinstaller.core.Kind
import com.eumeter.euinstaller.core.OnTv
import com.eumeter.euinstaller.core.PhoneBuild
import com.eumeter.euinstaller.core.decide
import com.eumeter.euinstaller.core.signedByFamily
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * EUINSTALLER'S WORK (docs/EUINSTALLER.md): read the family list, say what this phone has of it, and put apps on.
 * One install at a time. Everything it downloads is checked against the signed list before Android sees it.
 */
object Updater {
    data class Row(val build: PhoneBuild, val kind: Kind, val installedVersion: String?, val name: String, val what: String)

    data class Ui(
        val rows: List<Row> = emptyList(),
        val index: FamilyIndex? = null,
        /** What is being done now ("Reading the list", "Downloading eumusic"), or null. */
        val doing: String? = null,
        /** Download progress of the app being fetched, 0..1. */
        val progress: Float? = null,
        /** Apps whose install waits for the person to confirm it (Android asks). */
        val waiting: Set<String> = emptySet(),
        /** The last thing that went wrong, said plainly. */
        val trouble: String? = null,
    )

    val ui = MutableStateFlow(Ui())
    /** euinstaller's page is on the screen: Android's confirmation can be shown at once. */
    @Volatile var foreground = false
    private val one = Mutex()
    private val results = ConcurrentHashMap<Int, CompletableDeferred<Pair<Int, String?>>>()
    /** Android's confirmation for an install that waits for the person, by package. */
    val confirmations = ConcurrentHashMap<String, Intent>()

    // ------------------------------------------------------------------------------------------------- the list

    /** Reads the newest list; on success the page's rows follow it. */
    suspend fun check(ctx: Context): Result<FamilyIndex> = withContext(Dispatchers.IO) {
        val store = Store(ctx)
        ui.update { it.copy(doing = "Reading the list of the family's apps", trouble = null) }
        val r = runCatching {
            val test = testList(ctx)
            val url = test ?: Family.INDEX_URL
            // No list at the address: no release has been published yet (or it was taken down). Said as that,
            // not as a fault: the apps on the phone are untouched and nothing is wrong with them.
            val json = try { fetchSmall(ctx, url) } catch (e: NotFound) { throw NotPublished() }
            val sig = fetchSmall(ctx, "$url.sig")
            IndexReader.read(json, sig, store.lastPublished, testHost = test != null).getOrThrow()
        }
        store.lastCheck = System.currentTimeMillis()
        r.onSuccess { ix ->
            store.lastPublished = ix.published
            store.lastResult = "The list of ${ix.release} (${ix.phone.size} apps)"
            ui.update { it.copy(index = ix, rows = rowsFor(ctx, ix), doing = null) }
        }.onFailure { e ->
            val words = if (e is NotPublished) NOT_PUBLISHED else "The list could not be read: ${say(e)}"
            store.lastResult = words
            ui.update { it.copy(doing = null, trouble = words) }
        }
        r
    }

    /** The rows again from the list already read (after an install, or back on the page). */
    suspend fun refresh(ctx: Context) = withContext(Dispatchers.IO) {
        val ix = ui.value.index ?: return@withContext
        ui.update { it.copy(rows = rowsFor(ctx, ix), waiting = it.waiting.filter { p -> confirmations.containsKey(p) }.toSet()) }
    }

    private fun rowsFor(ctx: Context, ix: FamilyIndex): List<Row> {
        val order = EuApps.ALL.mapNotNull { it.androidPackage }
        val tv = isTv(ctx)
        return ix.phone.mapNotNull { b ->
            val app = EuApps.ALL.firstOrNull { it.androidPackage == b.pkg }
            val have = installed(ctx, b.pkg)
            if (!OnTv.shows(b, tv, have != null)) return@mapNotNull null
            Row(b, decide(b, have, ix.commit, Build.VERSION.SDK_INT), have?.versionName, app?.name ?: b.app,
                app?.what ?: if (b.pkg == OnTv.EUTUBE) OnTv.EUTUBE_WHAT else "")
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
            fromList = sum != null && sum == store.publicFile(pkg))
    }

    // ------------------------------------------------------------------------------------------------- installing

    enum class Outcome { INSTALLED, WAITS_FOR_YOU, FAILED }

    /**
     * Downloads [b], checks it is the list's file and signed by the family, and hands it to Android. [quiet]: from the
     * daily check; an install that needs the person is then left waiting on the page (and told, if asked) instead of
     * being put on the screen.
     */
    suspend fun install(ctx: Context, b: PhoneBuild, ix: FamilyIndex, quiet: Boolean = false): Outcome = one.withLock {
        withContext(Dispatchers.IO) {
            val name = EuApps.ALL.firstOrNull { it.androidPackage == b.pkg }?.name ?: b.app
            val dir = File(ctx.noBackupFilesDir, "downloads").apply { mkdirs() }
            dir.listFiles()?.forEach { it.delete() }   // what an earlier, cut-off run left
            val file = File(dir, b.file)
            try {
                ui.update { it.copy(doing = "Downloading $name", progress = 0f, trouble = null) }
                download(ctx, ix.urlOf(b), file, b.size) { f -> ui.update { it.copy(progress = f) } }
                ui.update { it.copy(doing = "Checking $name", progress = null) }
                if (file.length() != b.size || fileSha(file) != b.sha256) throw IOException("the download is not the file the list names")
                checkArchive(ctx, file, b.pkg)
                ui.update { it.copy(doing = "Installing $name") }
                // (written before: an install the person confirms later is this file too; it counts only while the app IS this file)
                Store(ctx).setPublicFile(b.pkg, b.sha256)
                val (status, message) = commit(ctx, file, b.pkg)
                when (status) {
                    PackageInstaller.STATUS_SUCCESS -> Outcome.INSTALLED
                    PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                        ui.update { it.copy(waiting = it.waiting + b.pkg) }
                        if (quiet) tellWaiting(ctx, name)
                        Outcome.WAITS_FOR_YOU
                    }
                    else -> { ui.update { it.copy(trouble = "$name was not installed: ${message ?: "Android said no ($status)"}") }; Outcome.FAILED }
                }
            } catch (e: Exception) {
                ui.update { it.copy(trouble = "$name was not installed: ${say(e)}") }
                Outcome.FAILED
            } finally {
                file.delete()
                ui.update { it.copy(doing = null, progress = null) }
                refresh(ctx)
            }
        }
    }

    /** The archive's package must be the list's, and its signer the family's. */
    private fun checkArchive(ctx: Context, file: File, pkg: String) {
        val pm = ctx.packageManager
        @Suppress("DEPRECATION")
        val flags = if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES else PackageManager.GET_SIGNATURES
        val info = (if (Build.VERSION.SDK_INT >= 33) pm.getPackageArchiveInfo(file.path, PackageManager.PackageInfoFlags.of(flags.toLong()))
                    else @Suppress("DEPRECATION") pm.getPackageArchiveInfo(file.path, flags))
            ?: throw IOException("Android cannot read the download as an app")
        if (info.packageName != pkg) throw IOException("the download is ${info.packageName}, not $pkg")
        @Suppress("DEPRECATION")
        val certs = (if (Build.VERSION.SDK_INT >= 28) info.signingInfo?.apkContentsSigners else info.signatures).orEmpty()
        val sums = certs.map { MessageDigest.getInstance("SHA-256").digest(it.toByteArray()).hex() }
        if (!signedByFamily(sums, Build.VERSION.SDK_INT)) throw IOException("the download is not signed with the family's key")
    }

    private suspend fun commit(ctx: Context, file: File, pkg: String): Pair<Int, String?> {
        val pi = ctx.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(pkg)
            setSize(file.length())
            setInstallReason(PackageManager.INSTALL_REASON_USER)
            // an update of an app euinstaller put on goes on without asking (Android 12 on); anything else Android asks about
            if (Build.VERSION.SDK_INT >= 31) setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
        }
        val id = pi.createSession(params)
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
            throw e
        } finally { results.remove(id) }
    }

    /** From [InstallResult]: Android's answer about a session. */
    fun answered(ctx: Context, session: Int, pkg: String, status: Int, message: String?, confirm: Intent?) {
        if (status == PackageInstaller.STATUS_PENDING_USER_ACTION && confirm != null) {
            confirmations[pkg] = confirm
            if (foreground) confirm(ctx, pkg)
        } else {
            confirmations.remove(pkg)
            ui.update { it.copy(waiting = it.waiting - pkg) }
        }
        results[session]?.complete(status to message)
    }

    /** Puts Android's confirmation for [pkg] on the screen. */
    fun confirm(ctx: Context, pkg: String) {
        val i = confirmations[pkg] ?: return
        runCatching { ctx.startActivity(Intent(i).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }

    // ------------------------------------------------------------------------------------------------- once a day

    /** The daily check ([CheckJob]): read the list, and put on every update that can go on. New apps are never put on unasked. */
    suspend fun daily(ctx: Context) {
        val ix = check(ctx).getOrNull() ?: return
        if (!Store(ctx).auto || !ctx.packageManager.canRequestPackageInstalls()) return
        val due = ui.value.rows.filter { it.kind == Kind.UPDATE }
        // euinstaller itself last: its own update ends this run
        for (r in due.sortedBy { it.build.pkg == ctx.packageName }) install(ctx, r.build, ix, quiet = true)
    }

    fun schedule(ctx: Context) {
        val js = ctx.getSystemService(JobScheduler::class.java) ?: return
        if (!Store(ctx).auto) { js.cancel(CheckJob.ID); return }
        if (js.getPendingJob(CheckJob.ID) != null) return
        // never fatal: without the daily check the page still works (2026-12-18, the emulator test: a missing
        // permission here ended the app as it started)
        runCatching { js.schedule(JobInfo.Builder(CheckJob.ID, ComponentName(ctx, CheckJob::class.java))
            .setRequiredNetworkType(JobInfo.NETWORK_TYPE_UNMETERED)
            .setRequiresBatteryNotLow(true)
            .setPeriodic(24 * 60 * 60_000L)
            .setPersisted(true)   // (kept across a restart: the one reason for RECEIVE_BOOT_COMPLETED)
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
    private fun testList(ctx: Context): String? = if (!debuggable(ctx)) null else Store(ctx).testList?.takeIf { it.startsWith(Family.TEST_HOST) }

    private fun connect(ctx: Context, url: String): HttpURLConnection {
        if (!url.startsWith("https://") && !(url.startsWith(Family.TEST_HOST) && testList(ctx) != null)) throw IOException("not an https address: $url")
        return (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 30_000; readTimeout = 60_000; instanceFollowRedirects = true
            setRequestProperty("User-Agent", "euinstaller")
        }
    }

    private class NotFound : IOException("the server answered 404")
    private class NotPublished : IOException("no release published yet")

    private fun fetchSmall(ctx: Context, url: String): ByteArray {
        val c = connect(ctx, url)
        try {
            if (c.responseCode == 404) throw NotFound()
            if (c.responseCode != 200) throw IOException("the server answered ${c.responseCode}")
            return c.inputStream.use { s ->
                val out = java.io.ByteArrayOutputStream(); val buf = ByteArray(1 shl 14)
                while (true) { val n = s.read(buf); if (n < 0) break; out.write(buf, 0, n); if (out.size() > 4 shl 20) throw IOException("the list is too large") }
                out.toByteArray()
            }
        } finally { c.disconnect() }
    }

    private fun download(ctx: Context, url: String, to: File, size: Long, progress: (Float) -> Unit) {
        val c = connect(ctx, url)
        try {
            if (c.responseCode != 200) throw IOException("the server answered ${c.responseCode}")
            var got = 0L; var shown = -1
            c.inputStream.use { s -> to.outputStream().use { out ->
                val buf = ByteArray(1 shl 16)
                while (true) {
                    val n = s.read(buf); if (n < 0) break
                    got += n; if (got > size) throw IOException("the download is larger than the list says")
                    out.write(buf, 0, n)
                    val pc = (got * 100 / size.coerceAtLeast(1)).toInt(); if (pc != shown) { shown = pc; progress(pc / 100f) }
                }
            } }
        } finally { c.disconnect() }
    }

    private fun fileSha(f: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        f.inputStream().use { s -> val buf = ByteArray(1 shl 16); while (true) { val n = s.read(buf); if (n < 0) break; md.update(buf, 0, n) } }
        return md.digest().hex()
    }

    private fun say(e: Throwable): String = when (e) {
        is java.net.UnknownHostException -> "no connection to the internet"
        is java.net.SocketTimeoutException -> "the connection timed out"
        else -> e.message ?: e.javaClass.simpleName
    }
}

/** What the page says while no release has been published at the list's address. */
const val NOT_PUBLISHED = "No release has been published yet. Your apps stay as they are; this page fills in once one is."
