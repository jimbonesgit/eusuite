package com.eumeter.eulock

import android.content.Context
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification

/**
 * NOTIFICATION PRESENCE, and nothing else (Jim, 2026-10-29: "don't even
 * want to read the notifs exactly, only presence/absence of notifs for any
 * given app"). This listener keeps ONE thing: the set of packages that
 * currently have a clearable notification. No titles, no text, no
 * extras are read or kept; ongoing ones (a player, a download) don't
 * count — they are not news. eumeter reads the set through
 * [NotifProvider] over the signature seam and draws a quiet dot.
 */
class NotifService : NotificationListenerService() {

    override fun onListenerConnected() { rebuild() }
    override fun onListenerDisconnected() { publish(emptySet()) }
    override fun onNotificationPosted(sbn: StatusBarNotification?) { rebuild() }
    override fun onNotificationRemoved(sbn: StatusBarNotification?) { rebuild() }

    private fun rebuild() {
        val now = runCatching {
            activeNotifications.orEmpty()
                .filter { !it.isOngoing }
                .map { it.packageName }
                .toSet()
        }.getOrDefault(emptySet())
        publish(now)
    }

    private fun publish(set: Set<String>) {
        if (set == packages) return
        packages = set
        runCatching { contentResolver.notifyChange(NotifProvider.URI, null) }
    }

    companion object {
        /** The packages with a clearable notification right now. */
        @Volatile var packages: Set<String> = emptySet()
            private set

        /** Has the person granted eulock notification access? (world-readable setting) */
        fun enabled(context: Context): Boolean = runCatching {
            val me = "${context.packageName}/${NotifService::class.java.name}"
            val list = Settings.Secure.getString(context.contentResolver, "enabled_notification_listeners") ?: ""
            list.split(':').any { it.equals(me, ignoreCase = true) }
        }.getOrDefault(false)
    }
}
