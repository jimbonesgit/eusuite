package com.eumeter.eusync.nearby

import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat

/**
 * KEEPS THE LINK WHILE NEARBY IS ON. Android ends a background app's
 * connection within minutes; a foreground service of the "connected device"
 * kind is the one way to hold a Bluetooth link to the person's computer. Its
 * notification is the quietest Android allows (minimum importance, no sound,
 * folded under the others) and says where the link stands.
 *
 * Started when Nearby is switched on, when eusync opens, when the computer
 * knocks ([NearbyReceiver]) and after a restart; stops itself when Nearby is
 * off. Every five minutes it tries the computer again (the computer's knock
 * usually comes first).
 */
class NearbyService : Service() {
    private val main = Handler(Looper.getMainLooper())
    private val retry = object : Runnable {
        override fun run() {
            NearbyLink.poke(this@NearbyService)
            main.postDelayed(this, 5 * 60_000L)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val ok = runCatching {
            ServiceCompat.startForeground(this, NearbyLink.NOTIF_SERVICE, NearbyLink.serviceNotification(this),
                if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE else 0)
        }.isSuccess
        if (!ok || !NearbyLink.home(this).on) { stopSelf(); return START_NOT_STICKY }
        running = true
        main.removeCallbacks(retry)
        main.post(retry)
        return START_STICKY
    }

    override fun onDestroy() {
        running = false
        main.removeCallbacks(retry)
        super.onDestroy()
    }

    companion object {
        @Volatile var running = false; private set

        fun start(ctx: Context) {
            if (!NearbyLink.home(ctx).on) return
            // from the background Android may refuse (it then connects anyway, for as long as the process lives)
            runCatching { ContextCompat.startForegroundService(ctx, Intent(ctx, NearbyService::class.java)) }
        }

        fun stop(ctx: Context) { runCatching { ctx.stopService(Intent(ctx, NearbyService::class.java)) } }

        /** The notification follows the link's line. */
        fun refresh(ctx: Context) {
            if (!running) return
            runCatching { ctx.getSystemService(NotificationManager::class.java)?.notify(NearbyLink.NOTIF_SERVICE, NearbyLink.serviceNotification(ctx)) }
        }
    }
}
