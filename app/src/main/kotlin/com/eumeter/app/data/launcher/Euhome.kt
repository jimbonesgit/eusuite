package com.eumeter.app.data.launcher

import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.widget.Toast

/**
 * EUHOME (was eulock; renamed — label, module, seam, authorities — while
 * the applicationId stays com.eumeter.eulock so it is the SAME app to
 * Android; James, 2026-10-29), from eumeter's side. Locking the
 * screen and opening the power menu need an accessibility service, and eumeter will never hold one
 * (James, 2026-10-28: "goes against the whole app"). euhome is the
 * separate, tiny app that does — the only thing it does — and eumeter
 * asks it through the signature-level HOME_SEAM broadcast, the same seam
 * it has with eusync. Nothing here is a permission a person is asked for.
 *
 * Not installed: the widget says so. Installed but its service off:
 * euhome's own screen opens (eumeter is in the foreground, so it may),
 * which is one tap from the system switch.
 */
object Euhome {
    /** The applicationId is still com.eumeter.eulock — the SAME APP, renamed
     *  (James, 2026-10-29), so every access already granted keeps standing;
     *  its two services keep their old class names for the same reason. The
     *  seam's authorities and actions are euhome's. */
    const val PACKAGE = "com.eumeter.eulock"
    private const val AUTHORITY_BASE = "com.eumeter.euhome"
    private const val SERVICE = "$PACKAGE/com.eumeter.eulock.LockService"
    const val ACTION_LOCK = "com.eumeter.euhome.action.LOCK"
    const val ACTION_POWER = "com.eumeter.euhome.action.POWER"
    const val ACTION_NOTIFICATIONS = "com.eumeter.euhome.action.NOTIFICATIONS"

    fun installed(context: Context): Boolean = runCatching {
        context.packageManager.getPackageInfo(PACKAGE, 0); true
    }.getOrDefault(false)

    /** Its accessibility service is switched on (world-readable setting). */
    fun serviceOn(context: Context): Boolean = runCatching {
        val list = Settings.Secure.getString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: ""
        list.split(':').any { it.equals(SERVICE, ignoreCase = true) }
    }.getOrDefault(false)

    /** Open euhome's own screen (install hint or its on/off switch). */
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
    // euhome's provider: which packages have a notification, never what.
    val NOTIFS_URI: android.net.Uri = android.net.Uri.parse("content://$AUTHORITY_BASE.notifs/packages")
    private const val NOTIF_SERVICE = "$PACKAGE/com.eumeter.eulock.NotifService"

    /** Has euhome been granted notification access? (world-readable setting) */
    fun notifAccessOn(context: Context): Boolean = runCatching {
        val list = Settings.Secure.getString(context.contentResolver, "enabled_notification_listeners") ?: ""
        list.split(':').any { it.equals(NOTIF_SERVICE, ignoreCase = true) }
    }.getOrDefault(false)

    /** The packages with a notification right now; empty when euhome is
     *  absent, off, or unreachable. Never throws. */
    fun notifPackages(context: Context, ask: Boolean = true): Set<String> = runCatching {
        // Ask the listener to look again first (or to get itself bound),
        // so a read never trusts a stale set from a dropped listener.
        if (ask) runCatching { context.contentResolver.call(NOTIFS_URI, "refresh", null, null) }
        context.contentResolver.query(NOTIFS_URI, null, null, null, null)?.use { c ->
            val out = HashSet<String>()
            while (c.moveToNext()) c.getString(0)?.let { out += it }
            out
        } ?: emptySet()
    }.getOrDefault(emptySet())
    /** euhome's own account of its listener: granted, bound, and how many
     *  apps it counts — for the Settings row, so a missing dot can be placed
     *  without a debugger. Null when euhome cannot be asked. */
    data class NotifState(val enabled: Boolean, val connected: Boolean, val count: Int)
    fun notifState(context: Context): NotifState? = runCatching {
        val b = context.contentResolver.call(NOTIFS_URI, "refresh", null, null) ?: return null
        NotifState(b.getBoolean("enabled"), b.getBoolean("connected"), b.getInt("count"))
    }.getOrNull()

    // ── PHONE USE (James, 2026-10-29) — Android's usage access lives in
    // euhome; eumeter asks its provider for closed stretches and unlocks.
    val USAGE_URI: android.net.Uri = android.net.Uri.parse("content://$AUTHORITY_BASE.usage/stretches")

    /** Has euhome been granted usage access? False when it cannot be asked. */
    fun usageAccessOn(context: Context): Boolean = runCatching {
        context.contentResolver.call(USAGE_URI, "state", null, null)?.getBoolean("usage") ?: false
    }.getOrDefault(false)

    /** One closed stretch (or an unlock: start == end), as euhome read it. */
    data class Stretch(val kind: String, val pkg: String, val start: Long, val end: Long)

    /** The stretches and unlocks between [from] and [to]; empty when euhome
     *  is absent, its access off, or unreachable. Never throws. */
    fun usage(context: Context, from: Long, to: Long): List<Stretch> = runCatching {
        val uri = USAGE_URI.buildUpon().appendQueryParameter("from", from.toString()).appendQueryParameter("to", to.toString()).build()
        context.contentResolver.query(uri, null, null, null, null)?.use { c ->
            val out = ArrayList<Stretch>(c.count)
            while (c.moveToNext()) out += Stretch(c.getString(0), c.getString(1) ?: "", c.getLong(2), c.getLong(3))
            out
        } ?: emptyList()
    }.getOrDefault(emptyList())

    // ── OTHER APPS' WIDGETS (James, 2026-10-30) — euhome hosts them and
    // hands back a live surface; eumeter holds no widget access itself.
    private val WIDGETS_URI: android.net.Uri = android.net.Uri.parse("content://$AUTHORITY_BASE.widgets")

    /** euhome's widget picker; its result carries the widget for a panel. */
    fun widgetPickIntent(): Intent = Intent().setClassName(PACKAGE, "com.eumeter.euhome.WidgetPickActivity")
    const val EXTRA_WIDGET_ID = "com.eumeter.euhome.widget.ID"
    const val EXTRA_WIDGET_PROVIDER = "com.eumeter.euhome.widget.PROVIDER"
    const val EXTRA_WIDGET_PACKAGE = "com.eumeter.euhome.widget.PACKAGE"
    const val EXTRA_WIDGET_LABEL = "com.eumeter.euhome.widget.LABEL"

    /** Asks euhome for widget [id]'s live surface at [w]×[h] px, embedded
     *  under [hostToken] on [displayId]. Off the main thread. Null + reason
     *  when it cannot be had. */
    fun attachWidget(context: Context, id: Int, w: Int, h: Int, displayId: Int, hostToken: android.os.IBinder?, density: Float): Pair<android.os.Parcelable?, String?> =
        runCatching {
            val out = context.contentResolver.call(WIDGETS_URI, "attach", null, android.os.Bundle().apply {
                putInt("id", id); putInt("width", w); putInt("height", h)
                putInt("display", displayId); putBinder("token", hostToken); putFloat("density", density)
            })
            @Suppress("DEPRECATION")
            (out?.getParcelable<android.os.Parcelable>("surface")) to out?.getString("error")
        }.getOrElse { null to (it.message ?: "euhome could not be reached") }

    fun resizeWidget(context: Context, id: Int, w: Int, h: Int) {
        runCatching { context.contentResolver.call(WIDGETS_URI, "resize", null, android.os.Bundle().apply { putInt("id", id); putInt("width", w); putInt("height", h) }) }
    }

    fun detachWidget(context: Context, id: Int) {
        runCatching { context.contentResolver.call(WIDGETS_URI, "detach", null, android.os.Bundle().apply { putInt("id", id) }) }
    }

    /** The notification shade — a launcher's swipe-down (James, 2026-10-28). */
    fun notifications(context: Context): Boolean = ask(context, ACTION_NOTIFICATIONS)

    private fun ask(context: Context, action: String): Boolean {
        if (!installed(context)) {
            Toast.makeText(context, "This needs euhome — the small separate app that holds the home-screen accesses", Toast.LENGTH_LONG).show()
            return false
        }
        if (!serviceOn(context)) {
            Toast.makeText(context, "Switch euhome on first", Toast.LENGTH_SHORT).show()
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
