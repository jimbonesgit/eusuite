package com.eumeter.eulock

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.provider.Settings
import android.view.accessibility.AccessibilityEvent

/** The one access eulock exists for: two global actions, nothing read. */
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

        fun lock(): Boolean = instance?.let { runCatching { it.performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN) }.getOrDefault(false) } ?: false
        fun power(): Boolean = instance?.let { runCatching { it.performGlobalAction(GLOBAL_ACTION_POWER_DIALOG) }.getOrDefault(false) } ?: false
        fun notifications(): Boolean = instance?.let { runCatching { it.performGlobalAction(GLOBAL_ACTION_NOTIFICATIONS) }.getOrDefault(false) } ?: false
    }
}
