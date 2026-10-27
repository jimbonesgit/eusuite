package com.eumeter.app.data.launcher

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import android.view.accessibility.AccessibilityEvent
import android.widget.Toast

/**
 * THE POWER BUTTON, FOR A HOME SCREEN (James, 2026-10-27: a screen-off
 * widget, and double-tap on dead space to lock when eumeter is the
 * launcher). Android lets an app lock the screen only through an
 * accessibility service (the way every launcher does it — the device-
 * admin route disables fingerprint unlock after) — so this is one: it
 * listens to nothing, reads nothing, and does one thing when asked:
 * [performGlobalAction] LOCK_SCREEN, exactly as the power button. The
 * person switches it on once in Accessibility settings; until then a
 * lock request opens that page.
 */
class LockScreenService : AccessibilityService() {
    override fun onServiceConnected() { instance = this }
    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit
    override fun onInterrupt() = Unit
    override fun onDestroy() { if (instance === this) instance = null; super.onDestroy() }

    companion object {
        @Volatile private var instance: LockScreenService? = null

        /** Is eumeter's lock service switched on in Accessibility settings? */
        fun enabled(context: Context): Boolean = runCatching {
            val me = "${context.packageName}/${LockScreenService::class.java.name}"
            val list = Settings.Secure.getString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: ""
            list.split(':').any { it.equals(me, ignoreCase = true) }
        }.getOrDefault(false)

        /** Lock now. False when the service is not on (or Android is too old): the settings page is opened instead. */
        fun lock(context: Context): Boolean {
            val svc = instance
            if (Build.VERSION.SDK_INT >= 28 && svc != null) {
                return runCatching { svc.performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN) }.getOrDefault(false)
            }
            Toast.makeText(context, "Turn on “eumeter screen lock” to lock the screen from here", Toast.LENGTH_LONG).show()
            openSettings(context)
            return false
        }

        fun openSettings(context: Context) {
            runCatching {
                context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
        }
    }
}
