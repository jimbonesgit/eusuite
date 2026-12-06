package com.eumeter.eulock

// THIS CLASS NAME IS WRITTEN INTO ANDROID'S SETTINGS (the accessibility /
// notification-listener grant stores "package/class"), so it keeps the
// old package while the app is euhome everywhere else — the same app,
// renamed (Jim, 2026-10-29). See euhome/build.gradle.kts.

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.provider.Settings
import android.view.accessibility.AccessibilityEvent

/** The one access euhome exists for: two global actions, nothing read. */
class LockService : AccessibilityService() {
    override fun onServiceConnected() { instance = this }
    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit
    override fun onInterrupt() = Unit
    override fun onDestroy() { if (instance === this) instance = null; super.onDestroy() }

    companion object {
        @Volatile var instance: LockService? = null
            private set

        fun enabled(context: Context): Boolean = runCatching {
            val me = "${context.packageName}/${LockService::class.java.name}"
            val list = Settings.Secure.getString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: ""
            list.split(':').any { it.equals(me, ignoreCase = true) }
        }.getOrDefault(false)

        /** On must mean working (BlockWords): switched on in Android's settings AND connected here. */
        fun state(context: Context): com.eumeter.euhome.BlockWords.Service =
            com.eumeter.euhome.BlockWords.service(enabled(context), instance != null, com.eumeter.euhome.BlockService.processAgeMs())

        /** "Turn everything off" (OffPlan): switches itself off in Android's settings; false when not connected. */
        fun switchOff(): Boolean = instance?.let { runCatching { it.disableSelf() }.isSuccess } ?: false

        fun lock(): Boolean = instance?.let { runCatching { it.performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN) }.getOrDefault(false) } ?: false
        fun power(): Boolean = instance?.let { runCatching { it.performGlobalAction(GLOBAL_ACTION_POWER_DIALOG) }.getOrDefault(false) } ?: false
        fun notifications(): Boolean = instance?.let { runCatching { it.performGlobalAction(GLOBAL_ACTION_NOTIFICATIONS) }.getOrDefault(false) } ?: false
        /** The pull taken back in the same press: the shade goes up again (Android 12+). */
        fun closeShade(): Boolean = instance?.let {
            if (android.os.Build.VERSION.SDK_INT < 31) false
            else runCatching { it.performGlobalAction(GLOBAL_ACTION_DISMISS_NOTIFICATION_SHADE) }.getOrDefault(false)
        } ?: false
    }
}
