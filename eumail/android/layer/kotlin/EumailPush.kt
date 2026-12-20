package com.fsck.k9.controller.push

import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import net.thunderbird.legacy.logging.Log
import org.koin.core.context.GlobalContext

/**
 * eumail (layer file, laid by eumail/android/apply.py; docs/EUMAIL.md §17.5): push with NO standing notification.
 *
 * Jim, 2026-12-20: "make double extra super sure that the constant … 'waiting for new emails' banner is gone - we
 * cant have that permanently on every persons d*** phone". Upstream keeps its connection from a FOREGROUND service, and
 * Android shows a notification for every one of those for as long as it runs. eumail's is an ordinary service: it has no
 * notification to show, so there is nothing to hide. apply.py takes `startForeground` out of PushService whole.
 *
 * What an ordinary service costs: Android stops it about a minute after the app is left, UNLESS the person has set the
 * app's battery use to "Unrestricted" (this is the one thing that exempts an app; only read here, never asked for by a
 * dialog). So: unrestricted, mail arrives at once; otherwise it arrives by the timed check (every 15 minutes as it
 * comes), and at once while eumail is open. The drawer's "How new mail arrives" says which, and opens the page.
 */
internal object EumailPush {
    // Android lets a service's process slide to "cached" (and may then freeze it) when nothing has started the service
    // for half an hour of waking time; asking again well inside that keeps it. The handler's clock is that same clock.
    private const val AGAIN_MS = 10 * 60 * 1000L
    private const val OLD_CHANNEL = "push"

    private val handler = Handler(Looper.getMainLooper())
    private var again: Runnable? = null

    /** Whether Android leaves eumail be in the background. */
    fun unrestricted(context: Context): Boolean = runCatching {
        context.getSystemService(PowerManager::class.java)?.isIgnoringBatteryOptimizations(context.packageName)
    }.getOrNull() ?: false

    /** The service has been started (or asked again). */
    fun started(service: Service) {
        again?.let(handler::removeCallbacks)
        again = null
        if (!unrestricted(service)) return
        again = Runnable {
            try {
                service.startService(Intent(service, PushService::class.java))
            } catch (e: Exception) {
                Log.w(e, "eumail: the push service could not be asked to stay")
            }
        }.also { handler.postDelayed(it, AGAIN_MS) }
    }

    fun stopped() {
        again?.let(handler::removeCallbacks)
        again = null
    }

    /** After a timed check: the connection again, if Android had ended it (a phone short of memory, an update). */
    fun afterCheck(context: Context) {
        if (!unrestricted(context)) return
        runCatching { GlobalContext.get().get<PushController>().init() }
            .onFailure { Log.w(it, "eumail: push could not be started after a check") }
    }

    /** The old notification's own kind goes from Android's list too, and the notification with it. */
    fun forgetOldNotice(manager: NotificationManager) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        runCatching { manager.deleteNotificationChannel(OLD_CHANNEL) }
            .onFailure { Log.w(it, "eumail: the old push notification's channel stays for now") }
    }
}
