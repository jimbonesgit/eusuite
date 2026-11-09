package com.eumeter.app.data.audio

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat

/**
 * Microphone foreground service anchoring an [AudioRecorderController]
 * session. Without it, the OS cuts mic access the moment the screen locks and
 * a recording silently captures nothing from then on. Runs for the whole
 * session (recording AND paused, so resume keeps working after screen-off);
 * the controller starts/stops it around the recorder's lifetime.
 */
class RecordingService : Service() {

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(
                CHANNEL_ID, "Audio recording", NotificationManager.IMPORTANCE_LOW,
            ).apply { description = "Shown while a recording is in progress" },
        )
        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(com.eumeter.app.R.drawable.ic_stat_eumeter).setColor(0xFFF6B73C.toInt())
            .setContentTitle("Recording")
            .setContentText("eumeter is capturing audio — it keeps going with the screen off")
            .setOngoing(true)
            .build()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
        return START_NOT_STICKY
    }

    companion object {
        private const val CHANNEL_ID      = "recording"
        private const val NOTIFICATION_ID = 41

        fun start(context: Context) {
            ContextCompat.startForegroundService(
                context, Intent(context, RecordingService::class.java),
            )
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, RecordingService::class.java))
        }
    }
}
