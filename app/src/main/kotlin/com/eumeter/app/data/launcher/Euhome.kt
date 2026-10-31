package com.eumeter.app.data.launcher

import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.widget.Toast

/**
 * EULOCK, from eumeter's side. Locking the screen and opening the power
 * menu need an accessibility service, and eumeter will never hold one
 * (James, 2026-10-28: "goes against the whole app"). eulock is the
 * separate, tiny app that does — the only thing it does — and eumeter
 * asks it through the signature-level LOCK_SEAM broadcast, the same seam
 * it has with eusync. Nothing here is a permission a person is asked for.
 *
 * Not installed: the widget says so. Installed but its service off:
 * eulock's own screen opens (eumeter is in the foreground, so it may),
 * which is one tap from the system switch.
 */
object Eulock {
    const val PACKAGE = "com.eumeter.eulock"
    private const val SERVICE = "$PACKAGE/$PACKAGE.LockService"
    const val ACTION_LOCK = "com.eumeter.eulock.action.LOCK"
    const val ACTION_POWER = "com.eumeter.eulock.action.POWER"
    const val ACTION_NOTIFICATIONS = "com.eumeter.eulock.action.NOTIFICATIONS"

    fun installed(context: Context): Boolean = runCatching {
        context.packageManager.getPackageInfo(PACKAGE, 0); true
    }.getOrDefault(false)

    /** Its accessibility service is switched on (world-readable setting). */
    fun serviceOn(context: Context): Boolean = runCatching {
        val list = Settings.Secure.getString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: ""
        list.split(':').any { it.equals(SERVICE, ignoreCase = true) }
    }.getOrDefault(false)

    /** Open eulock's own screen (install hint or its on/off switch). */
    fun open(context: Context): Boolean = runCatching {
        val launch = context.packageManager.getLaunchIntentForPackage(PACKAGE) ?: return false
        context.startActivity(launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); true
    }.getOrDefault(false)

    fun lock(context: Context): Boolean = ask(context, ACTION_LOCK)

    /** Is eumeter set up as the phone's home screen (the HomeLauncher alias on)? */
    fun launcherMode(context: Context): Boolean = runCatching {
        context.packageManager.getComponentEnabledSetting(
            android.content.ComponentName(context, "com.eumeter.app.HomeLauncher"),
        ) == android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_ENABLED
    }.getOrDefault(false)
    fun power(context: Context): Boolean = ask(context, ACTION_POWER)

    // ── NOTIFICATION PRESENCE (James, 2026-10-29) — read over the seam from
    // eulock's provider: which packages have a notification, never what.
    val NOTIFS_URI: android.net.Uri = android.net.Uri.parse("content://$PACKAGE.notifs/packages")
    private const val NOTIF_SERVICE = "$PACKAGE/$PACKAGE.NotifService"

    /** Has eulock been granted notification access? (world-readable setting) */
    fun notifAccessOn(context: Context): Boolean = runCatching {
        val list = Settings.Secure.getString(context.contentResolver, "enabled_notification_listeners") ?: ""
        list.split(':').any { it.equals(NOTIF_SERVICE, ignoreCase = true) }
    }.getOrDefault(false)

    /** The packages with a notification right now; empty when eulock is
     *  absent, off, or unreachable. Never throws. */
    fun notifPackages(context: Context): Set<String> = runCatching {
        context.contentResolver.query(NOTIFS_URI, null, null, null, null)?.use { c ->
            val out = HashSet<String>()
            while (c.moveToNext()) c.getString(0)?.let { out += it }
            out
        } ?: emptySet()
    }.getOrDefault(emptySet())
    /** The notification shade — a launcher's swipe-down (James, 2026-10-28). */
    fun notifications(context: Context): Boolean = ask(context, ACTION_NOTIFICATIONS)

    private fun ask(context: Context, action: String): Boolean {
        if (!installed(context)) {
            Toast.makeText(context, "This needs eulock — the small separate app that can lock the screen", Toast.LENGTH_LONG).show()
            return false
        }
        if (!serviceOn(context)) {
            Toast.makeText(context, "Switch eulock on first", Toast.LENGTH_SHORT).show()
            open(context)
            return false
        }
        return runCatching {
            context.sendBroadcast(
                Intent(action).setPackage(PACKAGE).addFlags(Intent.FLAG_INCLUDE_STOPPED_PACKAGES),
            )
            true
        }.getOrDefault(false)
    }
}
