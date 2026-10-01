package com.eumeter.app.data.time

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper

/**
 * THE RINGING SOUND LIVES HERE, in a foreground service — the way every
 * alarm clock does it (James, 2026-09-24: "the alarm WOULD NOT TURN OFF …
 * had to turn off my phone").
 *
 * It used to be a Ringtone held in a plain object of whichever process the
 * alarm broadcast happened to run in. Android is free to end that process
 * once the broadcast is done; the Off that came later ran in a NEW process
 * with no handle on the sound, and before its pending rings had been read
 * back — so it returned early and nothing anywhere could stop the ring.
 *
 * Now the service owns the player and keeps the process alive while it
 * rings, its notification IS the alarm notification, and stopping it —
 * which every Off, Snooze and "no response" does FIRST and without
 * conditions — always ends the sound. A ring nobody answers stops by
 * itself after [MAX_RING_MS]; the pending ring stays on the panel.
 */
class AlarmRingService : Service() {

    private var player: MediaPlayer? = null
    private val handler = Handler(Looper.getMainLooper())
    private val timeout = Runnable { stopSound(); stopForegroundCompat(detach = true); stopSelf() }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP || intent == null) {
            stopSound()
            stopForegroundCompat(detach = false)
            stopSelf()
            return START_NOT_STICKY
        }
        val metricId = intent.getLongExtra(EXTRA_METRIC_ID, -1L)
        val notification = buildAlarmNotification(
            this, metricId,
            intent.getStringExtra(EXTRA_NAME) ?: "Alarm",
            intent.getStringExtra(EXTRA_LABEL) ?: "",
            intent.getStringExtra(EXTRA_MESSAGE),
            intent.getIntArrayExtra(EXTRA_SNOOZES)?.toList() ?: emptyList(),
        )
        val id = notificationId(metricId, true)
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(id, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
        } else startForeground(id, notification)
        play(intent.getStringExtra(EXTRA_SOUND_URI))
        handler.removeCallbacks(timeout)
        handler.postDelayed(timeout, MAX_RING_MS)
        return START_NOT_STICKY
    }

    private fun play(soundUri: String?) {
        stopSound()
        val uri = soundUri?.takeIf { it.isNotBlank() }?.let { runCatching { android.net.Uri.parse(it) }.getOrNull() }
            ?: android.media.RingtoneManager.getDefaultUri(android.media.RingtoneManager.TYPE_ALARM)
            ?: return
        player = runCatching {
            MediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ALARM)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build(),
                )
                setDataSource(this@AlarmRingService, uri)
                isLooping = true
                prepare()
                start()
            }
        }.getOrNull()
        // A sound that will not load must not leave a silent "alarm":
        // fall back to the phone's own alarm tone.
        if (player == null && soundUri != null) play(null)
    }

    private fun stopSound() {
        handler.removeCallbacks(timeout)
        runCatching { player?.stop() }
        runCatching { player?.release() }
        player = null
    }

    private fun stopForegroundCompat(detach: Boolean) {
        if (Build.VERSION.SDK_INT >= 24) {
            stopForeground(if (detach) STOP_FOREGROUND_DETACH else STOP_FOREGROUND_REMOVE)
        } else @Suppress("DEPRECATION") stopForeground(!detach)
    }

    override fun onDestroy() {
        stopSound()
        super.onDestroy()
    }

    companion object {
        const val ACTION_STOP = "com.eumeter.app.ALARM_RING_STOP"
        private const val EXTRA_METRIC_ID = "metricId"
        private const val EXTRA_NAME = "name"
        private const val EXTRA_LABEL = "label"
        private const val EXTRA_MESSAGE = "message"
        private const val EXTRA_SNOOZES = "snoozes"
        private const val EXTRA_SOUND_URI = "soundUri"
        /** An unanswered ring falls silent after this. */
        const val MAX_RING_MS = 10 * 60_000L

        /** Start ringing. False when Android refused the foreground start
         *  (the caller then rings the old way, so a ring is never lost). */
        fun start(
            context: Context, metricId: Long, name: String, label: String,
            message: String?, snoozes: List<Int>, soundUri: String?,
        ): Boolean = runCatching {
            val i = Intent(context, AlarmRingService::class.java)
                .putExtra(EXTRA_METRIC_ID, metricId)
                .putExtra(EXTRA_NAME, name)
                .putExtra(EXTRA_LABEL, label)
                .putExtra(EXTRA_MESSAGE, message)
                .putExtra(EXTRA_SNOOZES, snoozes.toIntArray())
                .putExtra(EXTRA_SOUND_URI, soundUri)
            if (Build.VERSION.SDK_INT >= 26) context.startForegroundService(i) else context.startService(i)
            true
        }.getOrDefault(false)

        /** Stop ringing — ALWAYS, whatever state anything else is in. */
        fun stop(context: Context) {
            runCatching { context.stopService(Intent(context, AlarmRingService::class.java)) }
        }
    }
}
