package com.eumeter.eusync.nearby

import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Looper
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat

/**
 * HOLDS THE LINK WHILE THERE IS ONE. Android puts a background app to sleep
 * within minutes and its connections with it; a foreground service of the
 * "connected device" kind is the way to hold a Bluetooth link without asking
 * for one more permission (docs/DEVICE_LINK.md §6). Its notification is the
 * quietest Android allows and says where the link stands.
 *
 * It runs from the moment a connection is made until the link has been away
 * for [NearbyNews]' grace, and then ends, its notification with it (Jim,
 * 2026-12-25: "only the changes not the state"). What brings the link back
 * with nothing running: the computer's knock ([NearbyReceiver]) and
 * [NearbyRetry]. During the grace it tries the computer again by itself.
 */
class NearbyService : Service() {
    @Volatile private var lastStart = 0
    private val tick = Runnable { look() }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        lastStart = startId
        val ok = runCatching {
            ServiceCompat.startForeground(this, NearbyLink.NOTIF_SERVICE, NearbyLink.serviceNotification(this),
                if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE else 0)
        }.isSuccess
        if (!ok || !NearbyLink.home(this).on) { end(); return START_NOT_STICKY }
        running = true
        me = this
        looks.post(tick)
        return START_STICKY
    }

    /**
     * Held for as long as there is something to hold; looked at often only while the link is away. On a thread of its
     * own: the link's engine may be in the middle of a slow write.
     */
    private fun look() {
        looks.removeCallbacks(tick)
        if (me !== this) return
        val start = lastStart
        when (NearbyLink.hold(this)) {
            NearbyLink.Hold.UP -> looks.postDelayed(tick, 5 * 60_000L)
            NearbyLink.Hold.TRYING -> looks.postDelayed(tick, 20_000L)
            NearbyLink.Hold.AWAY -> { NearbyLink.poke(this); looks.postDelayed(tick, 20_000L) }
            NearbyLink.Hold.NOTHING -> {
                NearbyLink.poke(this)
                // asked to start again since this look began: looked at again, not ended
                main.post { if (me === this) { if (lastStart == start) end() else looks.post(tick) } }
            }
        }
    }

    /** On the main thread, like [refresh] and every start: nothing can put the notification back after it, and a start still on its way wins. */
    private fun end() {
        running = false
        me = null
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf(lastStart)
    }

    override fun onDestroy() {
        looks.removeCallbacks(tick)
        if (me === this) { running = false; me = null }
        super.onDestroy()
    }

    companion object {
        private val main = Handler(Looper.getMainLooper())
        private val looks by lazy { Handler(HandlerThread("eusync-nearby-hold").apply { start() }.looper) }
        @Volatile private var me: NearbyService? = null
        @Volatile var running = false; private set

        fun start(ctx: Context) {
            if (!NearbyLink.home(ctx).on) return
            // from the background Android may refuse (the link then stands for as long as the process lives, and
            // the next knock or try asks again)
            runCatching { ContextCompat.startForegroundService(ctx, Intent(ctx, NearbyService::class.java)) }
        }

        /** Nearby was switched off. One still on its way up sees the switch itself: stopping it before it has shown its notification would be a crash. */
        fun stop(ctx: Context) {
            if (!running) return
            running = false
            runCatching { ctx.stopService(Intent(ctx, NearbyService::class.java)) }
        }

        /** The link changed: looked at now, not at the next turn. */
        fun nudge() { me?.let { looks.post(it.tick) } }

        /** The notification follows the link's line, while there is one. */
        fun refresh(ctx: Context) {
            if (running) main.post {
                if (running) runCatching { ctx.getSystemService(NotificationManager::class.java)?.notify(NearbyLink.NOTIF_SERVICE, NearbyLink.serviceNotification(ctx)) }
            }
        }
    }
}
