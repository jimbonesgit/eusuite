package com.eumeter.euhome

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.view.accessibility.AccessibilityEvent

/**
 * KEEPS BLOCKED APPS CLOSED (docs/ROUTINES.md §8): Android tells this
 * service which app has just come to the front — the package name of a
 * window change, nothing else: no window content, no text, no touches
 * (block_service.xml). When a block in the book ([Blocks]) names that app,
 * it goes home and the calm block screen ([BlockedActivity]) comes up.
 *
 * WHY THIS AND NOT USAGE-STATS POLLING + AN OVERLAY (written down for
 * Jim, docs/ROUTINES.md §8.3): it is told at once instead of asking every
 * second (no polling loop, no foreground service, no battery cost while no
 * block runs); Android keeps it bound — through process death and reboot —
 * for as long as the person leaves it on; and an accessibility service may
 * open a screen from the background, so no "display over other apps"
 * access is needed as well. It is a SEPARATE service from the lock service,
 * so the person turns blocking on by itself, and the lock service keeps
 * reading nothing at all.
 *
 * NO FEEDBACK TYPE, on purpose (as LockService): Android lists a service in
 * getEnabledAccessibilityServiceList only when it has one, and Compose then
 * switches every app onto its slow accessibility path (2026-10-28). Events
 * are delivered by event type, so none is needed. To check on the phone.
 */
class BlockService : AccessibilityService() {
    private var lastPkg = ""
    private var lastAt = 0L

    override fun onServiceConnected() {
        instance = this
        // bound again (a reboot, an update, the person switching it back on): settle the book
        runCatching { Blocks.reconcile(this) }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event?.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val pkg = event.packageName?.toString() ?: return
        if (pkg == packageName) return
        val block = runCatching { Blocks.blockerOf(this, pkg) }.getOrNull() ?: return
        val now = System.currentTimeMillis()
        // One open is one attempt: an app's several windows coming up count once.
        if (pkg != lastPkg || now - lastAt > 2_000L) runCatching { Blocks.attempt(this, block.id) }
        lastPkg = pkg; lastAt = now
        // Home first, so the app is behind; then the block screen over it.
        runCatching { performGlobalAction(GLOBAL_ACTION_HOME) }
        showBlocked(block.id, pkg)
        // GOING HOME ANSWERS BEFORE IT HAS HAPPENED: the launcher may land a few
        // milliseconds after the block screen started and cover it, so the app
        // just vanished with no word (seen 2026-12-20 on Android 16). Looked at
        // again, and brought back, if it isn't what is in front.
        main.removeCallbacksAndMessages(null)
        for (after in longArrayOf(350L, 1_000L)) {
            main.postDelayed({ if (!BlockedActivity.inFront) showBlocked(block.id, pkg) }, after)
        }
    }

    private val main = android.os.Handler(android.os.Looper.getMainLooper())

    private fun showBlocked(id: String, pkg: String) {
        runCatching {
            startActivity(
                Intent(this, BlockedActivity::class.java)
                    .putExtra(BlockedActivity.EXTRA_ID, id)
                    .putExtra(BlockedActivity.EXTRA_PKG, pkg)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION),
            )
        }
    }

    override fun onInterrupt() = Unit
    // SWITCHED OFF, OR DROPPED BY ANDROID, WHILE A BLOCK RUNS: the block's
    // notification must stop saying "Blocking…" at once (Blocks.serviceChanged).
    override fun onUnbind(intent: Intent?): Boolean { gone(); return super.onUnbind(intent) }
    override fun onDestroy() { gone(); super.onDestroy() }
    private fun gone() {
        main.removeCallbacksAndMessages(null)
        if (instance !== this) return
        instance = null
        runCatching { Blocks.serviceChanged(applicationContext) }
    }

    companion object {
        @Volatile var instance: BlockService? = null
            private set

        /** Is it switched on under Accessibility? (The string eumeter reads too: Euhome.blockingOn.) */
        fun enabled(context: Context): Boolean = runCatching {
            val me = "${context.packageName}/${BlockService::class.java.name}"
            val list = Settings.Secure.getString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: ""
            list.split(':').any { it.equals(me, ignoreCase = true) }
        }.getOrDefault(false)

        /**
         * ON MUST MEAN WORKING (BlockWords): switched on in Android's settings
         * AND connected here. The settings string alone showed "Switched on"
         * for a service Android had dropped, while nothing was blocked.
         */
        fun state(context: Context): BlockWords.Service = BlockWords.service(enabled(context), instance != null, processAgeMs())

        /**
         * "Turn everything off" (OffPlan): a connected accessibility service may switch ITSELF off —
         * its switch in Android's settings goes off, and it is on again only when the person turns it on there.
         * False when it isn't connected: then only Android's settings can.
         */
        fun switchOff(): Boolean = instance?.let { runCatching { it.disableSelf() }.isSuccess } ?: false

        /** How long this process has lived: Android connects an enabled service a moment after a start. */
        fun processAgeMs(): Long = android.os.SystemClock.elapsedRealtime() - android.os.Process.getStartElapsedRealtime()
    }
}
