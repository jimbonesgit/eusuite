package com.eumeter.eulock

// THIS CLASS NAME IS WRITTEN INTO ANDROID'S SETTINGS (the accessibility /
// notification-listener grant stores "package/class"), so it keeps the
// old package while the app is euhome everywhere else — the same app,
// renamed (Jim, 2026-10-29). See euhome/build.gradle.kts.

import com.eumeter.euhome.Bell
import com.eumeter.euhome.NotifProvider
import android.content.ComponentName
import android.content.Context
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification

/**
 * NOTIFICATION PRESENCE (Jim, 2026-10-29: "don't even want to read the
 * notifs exactly, only presence/absence of notifs for any given app"): the
 * set of packages that currently have a clearable notification; ongoing
 * ones (a player, a download) don't count — they are not news. eumeter
 * reads the set through [NotifProvider] over the signature seam and draws
 * a quiet dot.
 *
 * AND EUMETER'S BELL (Jim, 2026-11-20), but only once the person turns it
 * on in eumeter's Settings: then this one listener also keeps what the bell
 * keeps and takes down what shows "only in the bell" ([Bell]). With the
 * bell off nothing but presence is read, as before.
 */
class NotifService : NotificationListenerService() {

    override fun onListenerConnected() {
        live = this; connected = true; rebuild()
        // the bell: a do-not-disturb owed since before, and where eumeter's person is now
        runCatching { Bell.adoptEarlierQuiet(this); Bell.settle(this) }
        Bell.askEumeter(this)
    }
    override fun onListenerDisconnected() {
        connected = false
        if (live === this) live = null
        // The last known set STAYS: publishing an empty one here blanked every
        // dot until the rebind, then lit them again — the flashing (2026-10-30).
        // The system drops a listener now and then (an update, a doze);
        // ask to be bound again rather than stay silent until a reboot.
        runCatching { requestRebind(ComponentName(this, NotifService::class.java)) }
    }
    override fun onDestroy() { if (live === this) live = null; super.onDestroy() }
    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        rebuild()
        if (sbn != null) runCatching { Bell.posted(this, sbn) }
    }
    override fun onNotificationRemoved(sbn: StatusBarNotification?, rankingMap: RankingMap?, reason: Int) {
        rebuild()
        if (sbn != null) Bell.removed(this, sbn, reason)
    }

    private fun rebuild() {
        // A failed read (the listener mid-unbind returns null or throws) is
        // NOT "no notifications" — keep what we had.
        val now = runCatching {
            activeNotifications?.filter { !it.isOngoing }?.map { it.packageName }?.toSet()
        }.getOrNull() ?: return
        publish(now)
    }

    /** The set is WRITTEN DOWN, not just held in memory: the provider may
     *  be asked in a fresh process where this service has not (yet) been
     *  bound, and must still answer with the last known truth. Change is
     *  announced ONLY when the set changed: eumeter re-reads on every
     *  announcement, and an announcement per read was a loop. */
    private fun publish(set: Set<String>) {
        if (set == packages(this)) return
        store(this, set)
        runCatching { contentResolver.notifyChange(NotifProvider.URI, null) }
    }

    companion object {
        private const val PREFS = "notifs"
        private const val KEY_PACKAGES = "packages"
        private const val KEY_STAMP = "stamp"

        /** The bound service, while there is one. */
        @Volatile private var live: NotifService? = null
        /** The bound listener, for what only it may do (do-not-disturb, taking down). */
        fun bound(): NotifService? = live

        /** Whether the system currently has the listener bound. */
        @Volatile var connected: Boolean = false
            private set

        /** The packages with a clearable notification, as last seen. */
        fun packages(context: Context): Set<String> =
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getStringSet(KEY_PACKAGES, null)?.toSet() ?: emptySet()

        private fun store(context: Context, set: Set<String>) {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putStringSet(KEY_PACKAGES, set).putLong(KEY_STAMP, System.currentTimeMillis()).apply()
        }

        /** Asked by the provider (and so by eumeter): rebuild from the live
         *  listener, or ask the system to bind it when it is not. */
        fun refreshNow(context: Context) {
            val svc = live
            if (svc != null) svc.rebuild()
            else if (enabled(context)) runCatching {
                requestRebind(ComponentName(context, NotifService::class.java))
            }
        }

        /** Has the person granted euhome notification access? (world-readable setting) */
        fun enabled(context: Context): Boolean = runCatching {
            val me = "${context.packageName}/${NotifService::class.java.name}"
            val list = Settings.Secure.getString(context.contentResolver, "enabled_notification_listeners") ?: ""
            list.split(':').any { it.equals(me, ignoreCase = true) }
        }.getOrDefault(false)
    }
}
