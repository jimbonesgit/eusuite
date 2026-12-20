package com.eumeter.seam

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import com.eumeter.common.EuApps
import com.eumeter.common.EuLink
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * HOW A FAMILY APP ASKS ANOTHER, on the phone.
 *
 *     EuSeam.call(ctx, EuApps.EUMESSAGES, "use", "2026-11-01..2026-11-07")
 *
 * returns the other app's answer, or **null — which always means "absent"**:
 * the app isn't installed, is signed differently, is older and doesn't know
 * the method, threw, or took longer than [timeoutMs]. A caller never shows an
 * error for it and never waits on it; it carries on without (the pattern of
 * eu-widget-kit's EuFavourites: try eumeter, else your own).
 *
 * Blocking: call it off the main thread.
 */
object EuSeam {
    /** The seam's protocol version. A newer caller must work with an older answerer. */
    const val VERSION = 1

    const val HELLO = "hello"
    const val KEY_VERSION = "version"
    const val KEY_APP = "app"
    const val KEY_OFFERS = "offers"

    /** The provider authority of a family app. */
    fun authority(app: EuApps.App): String = "com.eumeter.${app.name}.family"

    /** How long a seam call may take before it counts as absent. */
    const val DEFAULT_TIMEOUT_MS = 1500L

    private val pool = Executors.newCachedThreadPool { r ->
        Thread(r, "eu-seam").apply { isDaemon = true }
    }

    /** [method] on [app]'s provider; null when absent (see the class note). */
    fun call(
        ctx: Context,
        app: EuApps.App,
        method: String,
        arg: String? = null,
        extras: Bundle? = null,
        timeoutMs: Long = DEFAULT_TIMEOUT_MS,
    ): Bundle? {
        if (app.androidPackage == null) return null
        val uri = Uri.parse("content://" + authority(app))
        val task = pool.submit<Bundle?> {
            runCatching {
                // never ask, nor hand anything to, a door that isn't the family app's own ([isFamilyDoor])
                if (!isFamilyDoor(ctx, app)) return@runCatching null
                val client = ctx.contentResolver.acquireUnstableContentProviderClient(uri) ?: return@runCatching null
                try { client.call(method, arg, extras) } finally { client.close() }
            }.getOrNull()
        }
        return runCatching { task.get(timeoutMs, TimeUnit.MILLISECONDS) }
            .getOrElse { task.cancel(true); null }
    }

    /**
     * IS THE DOOR AT [app]'s AUTHORITY REALLY [app]'s? (fresh review 2026-12-19, docs/EUSAFE_PROTECT.md P4.) Android
     * keeps a provider authority unique, not reserved: while a family app is not installed, any app may register
     * `com.eumeter.<name>.family` (even under the family app's own package name, which then is visible to us), and a
     * call to it would hand that app what the caller meant for the family (eusync's carried files, eusafe's restore
     * stream, the computer's messages). So the provider that answers must be declared by [app]'s package, and that
     * package signed as this app is: [PackageManager.checkSignatures] (which, for the family's v3-rotated signing,
     * matches across the lineage, debug → release; scripts/release/family-sign.sh), never one hard-coded certificate.
     * Every caller that reaches a family app by its authority goes through here ([call], [EuBackup]).
     */
    fun isFamilyDoor(ctx: Context, app: EuApps.App): Boolean {
        val pkg = app.androidPackage ?: return false
        val pm = ctx.packageManager
        return doorIsFamily(
            expected = pkg, self = ctx.packageName,
            holder = runCatching { pm.resolveContentProvider(authority(app), 0)?.packageName }.getOrNull(),
            signedAlike = { p -> runCatching { pm.checkSignatures(ctx.packageName, p) == PackageManager.SIGNATURE_MATCH }.getOrDefault(false) },
        )
    }

    /** The rule of [isFamilyDoor], apart from Android: the door's [holder] is the [expected] package, signed alike (or this app itself). */
    fun doorIsFamily(expected: String?, self: String, holder: String?, signedAlike: (String) -> Boolean): Boolean =
        expected != null && holder == expected && (expected == self || signedAlike(expected))

    /** What [app] offers, or null when it is absent. */
    data class Hello(val app: String, val version: Int, val offers: List<String>)

    fun hello(ctx: Context, app: EuApps.App, timeoutMs: Long = DEFAULT_TIMEOUT_MS): Hello? =
        call(ctx, app, HELLO, timeoutMs = timeoutMs)?.let {
            Hello(it.getString(KEY_APP) ?: app.name, it.getInt(KEY_VERSION, 0), it.getStringArrayList(KEY_OFFERS).orEmpty())
        }

    /** True when [app] answers [method] (it said so in hello). */
    fun offers(ctx: Context, app: EuApps.App, method: String): Boolean =
        hello(ctx, app)?.offers?.contains(method) == true

    /** True when [app] is installed on this phone (whether or not it answers). */
    fun installed(ctx: Context, app: EuApps.App): Boolean = app.androidPackage?.let { pkg ->
        runCatching { ctx.packageManager.getPackageInfo(pkg, 0); true }.getOrDefault(false)
    } ?: false

    /**
     * Opens a family link in the app it names (an ordinary VIEW, sent to that
     * package). False when the app is absent or doesn't take the link; the
     * caller then shows the link's label ghosted, never an error dialog.
     *
     * BACK COMES BACK. A thing of eumeter's or eutime's is opened over the
     * screen it was tapped on, in the same task, and Back (or Save) there
     * returns to that screen. Sent to the other app's own task, Back walked
     * through that app instead, and with eumeter as the phone's home it
     * ended on the grid. eumeter itself still sends its links away: its task
     * is the phone's home while it is the launcher, and nothing may pile up
     * on that; the app opened gives the screen back ([giveBack]).
     */
    fun open(ctx: Context, link: EuLink): Boolean {
        val pkg = link.target?.androidPackage ?: return false
        val front = EuFront.of(ctx)
        if (front != null && ctx.packageName != EuApps.EUMETER.androidPackage) {
            val over = Intent(Intent.ACTION_VIEW, Uri.parse(link.format()))
            val here = when (link.app) {
                // eumeter's link window (FamilyLinkActivity): it takes what opens, never what asks (delete, the navigator's ops)
                EuApps.EUMETER.name -> if (link.kind in OPENS_OVER && link.params["do"] != "delete") over.setClassName(pkg, "$pkg.FamilyLinkActivity") else null
                EuApps.EUTIME.name -> over.setPackage(pkg)
                else -> null
            }
            // an older eumeter without that window: the old way below
            if (here != null && runCatching { front.startActivity(here); true }.getOrDefault(false)) return true
        }
        val i = Intent(Intent.ACTION_VIEW, Uri.parse(link.format()))
            .setPackage(pkg)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return try { ctx.startActivity(i); true } catch (_: ActivityNotFoundException) { false } catch (_: SecurityException) { false }
    }

    /** eumeter's things that only open: a note, a metric (its editor, its reminders, a new one), a page. */
    private val OPENS_OVER = setOf("note", "metric", "page")

    /**
     * The thing a link opened has been left: back to where the link was
     * tapped. Over another app's screen that is ending this one; in a task
     * of its own, putting that task away, which shows the one it was opened from.
     */
    fun giveBack(activity: android.app.Activity) {
        if (activity.isTaskRoot) activity.moveTaskToBack(true) else activity.finish()
    }

    /** The link an incoming VIEW intent carries, when it is a family link for [self]. */
    fun linkOf(intent: Intent?, self: EuApps.App): EuLink? {
        if (intent?.action != Intent.ACTION_VIEW) return null
        val link = EuLink.parse(intent.dataString) ?: return null
        return link.takeIf { it.app == self.name }
    }
}
