package com.eumeter.euinstaller

import android.app.Application
import android.app.job.JobParameters
import android.app.job.JobService
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import com.eumeter.euinstaller.core.Nudge
import com.eumeter.seam.EuBackup
import com.eumeter.seam.EuNudge
import com.eumeter.seam.EuOffers
import com.eumeter.seam.EuTriggers
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/** Android's answer about an install session (only Android sends it: not exported). */
class InstallResult : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        if (intent.action != ACTION) return
        val confirm = if (Build.VERSION.SDK_INT >= 33) intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
                      else @Suppress("DEPRECATION") intent.getParcelableExtra(Intent.EXTRA_INTENT)
        Updater.answered(ctx, intent.getIntExtra(PackageInstaller.EXTRA_SESSION_ID, -1), intent.getStringExtra(PKG) ?: return,
            intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE),
            intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE), confirm)
        // an install that finished after the person confirmed it: the page shows it
        if (intent.getIntExtra(PackageInstaller.EXTRA_STATUS, -1) != PackageInstaller.STATUS_PENDING_USER_ACTION) {
            val done = goAsync()
            CoroutineScope(Dispatchers.IO).launch { try { Updater.refresh(ctx) } finally { done.finish() } }
        }
    }

    companion object {
        const val ACTION = "com.eumeter.euinstaller.INSTALL_RESULT"
        const val PKG = "pkg"
    }
}

/**
 * WHICH SOURCE AN INSTALL WAS BUILT FROM, said by install-phone.sh over adb after it installs:
 *   adb shell am broadcast -n com.eumeter.euinstaller/.BuiltFrom --es commit <hash> --es packages <pkg,pkg,…>
 * so a public build made from that same source is not offered over it. Only the shell (adb) and the system can send
 * this: the receiver asks for android.permission.DUMP, which no app is ever given (AndroidManifest.xml).
 */
class BuiltFrom : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        val commit = intent.getStringExtra("commit")?.takeIf { Regex("[0-9a-f]{7,64}").matches(it) } ?: return
        val store = Store(ctx)
        intent.getStringExtra("packages").orEmpty().split(',').map { it.trim() }.filter { com.eumeter.euinstaller.core.Family.isFamilyPackage(it) }.forEach { pkg ->
            val at = runCatching { ctx.packageManager.getPackageInfo(pkg, 0).lastUpdateTime }.getOrNull() ?: return@forEach
            store.setBuiltFrom(pkg, commit, at)
        }
        resultData = "ok"
    }
}

/** The daily check: on an unmetered network, battery not low (Updater.schedule). The same once more when a family app nudged ([NUDGED]). */
class CheckJob : JobService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    override fun onStartJob(params: JobParameters): Boolean {
        works[params.jobId] = scope.launch {
            try {
                if (params.jobId == HOLD) Updater.held(applicationContext)
                else if (params.jobId == NUDGED) Updater.nudgedRun(applicationContext, params.extras.getString(EXCEPT), params.extras.getInt(LEFT, 0))
                else Updater.daily(applicationContext)
            } finally { jobFinished(params, false) }
        }
        return true
    }
    /** Ended by Android before its time: again later. (The hold's own waiting ends with it; the work it stood for is not touched.) */
    override fun onStopJob(params: JobParameters): Boolean { if (params.jobId == HOLD) works[HOLD]?.cancel(); return true }
    private val works = java.util.concurrent.ConcurrentHashMap<Int, kotlinx.coroutines.Job>()

    companion object {
        const val ID = 1
        /** The daily check run once because a family app said so (Updater.nudged), and its later looks. */
        const val NUDGED = 2
        /** Lasts as long as what was pressed on the page is being put on (Updater.holdOn). */
        const val HOLD = 3
        const val EXCEPT = "except"
        const val LEFT = "left"
    }
}

/**
 * What euinstaller offers the family over its door (eu-seam): its settings, to eusafe's sealed backups, and `nudge`
 * (docs/EUINSTALLER.md, "A nudge from the family"): "check, if you have not lately". It takes no argument and nothing
 * of the caller's; it names no app and no file; what follows is the daily check and nothing else.
 */
class FamilyOffers : EuOffers {
    override fun offers(ctx: Context): List<String> = listOf(EuNudge.OP)
    override fun answer(ctx: Context, method: String, arg: String?, extras: android.os.Bundle?): android.os.Bundle? = null
    override fun answer(ctx: Context, method: String, arg: String?, extras: android.os.Bundle?, caller: String?): android.os.Bundle? {
        if (method != EuNudge.OP) return null
        // who asks, as Android names and signs them: the door's FAMILY_SEAM already means the family, this is the second lock
        val family = Nudge.family(caller) { EuTriggers.signedAlike(ctx, it) }
        val says = Updater.nudged(ctx.applicationContext, caller, family)
        if (says == Nudge.Says.STRANGER) return null   // (absent, as every door of the family is to a stranger)
        return android.os.Bundle().apply { putBoolean(EuNudge.KEY_TOOK, says == Nudge.Says.CHECKS); putString(EuNudge.KEY_SAYS, says.name) }
    }
    override fun backup(ctx: Context): EuBackup.Source = EuBackup.Source { out -> EuBackup.writeAppData(ctx, out, skipFiles = { it.endsWith(".tmp") || it.contains("/downloads/") }) }
    override fun restore(ctx: Context): EuBackup.Sink = EuBackup.Sink { input -> EuBackup.stageRestore(ctx, input, "euinstaller") }
}

class InstallerApplication : Application() {
    override fun onCreate() {
        EuBackup.applyPendingRestore(this)
        super.onCreate()
        Updater.schedule(this)
    }
}
