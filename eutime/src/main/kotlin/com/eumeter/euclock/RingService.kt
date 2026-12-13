package com.eumeter.euclock

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.media.ToneGenerator
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager

/**
 * THE OWN ENGINE'S RING (only where eutime rings alone — OwnEngine). The
 * sound lives in a foreground service, as in eumeter's AlarmRingService and
 * for the same reasons: a receiver's process may be ended the moment it
 * returns, and an Off that runs later must always be able to stop it.
 *
 *  - sounds tried down a chain: the ring's own sound (eumeter's sound model:
 *    random, the phone's default or a chosen one, picked by OwnEngine), the
 *    phone's default alarm, its ringtone, its notification sound, then a
 *    generated tone that needs no file at all;
 *  - an alarm volume turned down to nothing is lifted for the ring, put back after;
 *  - it vibrates on its own as well, unless that is switched off in Settings (Prefs.ringVibrate);
 *  - unanswered, it rings for [MAX_RING_MS] (an hour) and is then written off as missed;
 *  - START_REDELIVER_INTENT: a ring whose process is killed mid-ring is started again;
 *  - [playing] tells the guard and the ring screen whether anything is sounding.
 */
class RingService : Service() {
    private var player: MediaPlayer? = null
    private var tone: ToneGenerator? = null
    private var vibrator: Vibrator? = null
    private var volumeBefore: Int? = null
    private val handler = Handler(Looper.getMainLooper())
    private var ringId: String? = null
    private val timeout = Runnable {
        val id = ringId
        OwnEngine.get(this).log("service: unanswered for ${MAX_RING_MS / 60_000} min — falling silent, written off as missed")
        stopSound(); stopForeground(STOP_FOREGROUND_REMOVE); stopSelf()
        if (id != null) Thread { OwnEngine.get(applicationContext).missed(id) }.start()
    }
    private val toneLoop = object : Runnable {
        override fun run() { runCatching { tone?.startTone(ToneGenerator.TONE_CDMA_ALERT_CALL_GUARD, 700) }; handler.postDelayed(this, 1_200L) }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val log = OwnEngine.get(this)
        if (intent == null || intent.action == ACTION_STOP) {
            stopSound(); stopForeground(STOP_FOREGROUND_REMOVE); stopSelf(); return START_NOT_STICKY
        }
        val id = intent.getStringExtra(EXTRA_ID) ?: run { stopSelf(); return START_NOT_STICKY }
        val name = intent.getStringExtra(EXTRA_NAME) ?: "Alarm"
        val n = notification(this, id, name, intent.getStringExtra(EXTRA_MESSAGE).orEmpty(), intent.getIntArrayExtra(EXTRA_SNOOZES)?.toList().orEmpty())
        runCatching {
            if (Build.VERSION.SDK_INT >= 29) startForeground(NOTIFICATION_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
            else startForeground(NOTIFICATION_ID, n)
        }.onFailure {
            log.log("service: startForeground REFUSED: $it — notification posted plainly, ringing anyway")
            runCatching { getSystemService(NotificationManager::class.java)?.notify(NOTIFICATION_ID, n) }
        }
        ringId = id
        liftVolume()
        // SOUNDING, NOT MERELY STARTED: only a sound that actually plays marks this ring as playing, so
        // the guard (OwnEngine.guard) rings a silent one again instead of trusting a flag set beforehand.
        val sounding = play(intent.getStringExtra(EXTRA_SOUND).orEmpty())
        playingId = if (sounding) id else null
        if (!sounding) log.log("service: NOTHING would play, not even a generated tone — the guard will ring again")
        vibrate()
        handler.removeCallbacks(timeout); handler.postDelayed(timeout, MAX_RING_MS)
        return START_REDELIVER_INTENT
    }

    /**
     * [sound]: the ring's own sound (a URI picked by OwnEngine; "" = the phone's default), tried first, then
     * down the family's ring chain (ui-core RingChain) to a generated tone. An own file (files/sounds) is
     * opened here and handed to the player as a descriptor. True when something is actually sounding.
     */
    private fun play(sound: String): Boolean {
        silence()
        val log = OwnEngine.get(this)
        val attrs = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()
        val chosen = sound.takeIf { it.isNotBlank() }?.let { runCatching { android.net.Uri.parse(it) }.getOrNull() }
        val chain = com.eumeter.ui.time.RingChain.candidates(
            chosen,
            RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM),
            RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE),
            RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION),
        )
        val r = com.eumeter.ui.time.RingChain.play(chain, { uri ->
            val mp = MediaPlayer()
            try {
                mp.setAudioAttributes(attrs)
                if (uri.scheme == "file") java.io.FileInputStream(uri.path!!).use { mp.setDataSource(it.fd) }
                else mp.setDataSource(this@RingService, uri)
                mp.isLooping = true; mp.prepare(); mp.start()
                player = mp; log.log("service: playing $uri"); true
            } catch (e: Exception) {
                log.log("service: $uri failed: $e"); runCatching { mp.release() }; false
            }
        }) {
            log.log("service: every sound failed — generated tone")
            tone = ToneGenerator(AudioManager.STREAM_ALARM, 100)
            handler.post(toneLoop)
            true
        }
        return r.sounding
    }

    private fun liftVolume() = runCatching {
        val am = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val max = am.getStreamMaxVolume(AudioManager.STREAM_ALARM)
        val cur = am.getStreamVolume(AudioManager.STREAM_ALARM)
        val floor = (max * 0.3f).toInt().coerceAtLeast(1)
        if (cur < floor) {
            am.setStreamVolume(AudioManager.STREAM_ALARM, (max / 2).coerceAtLeast(floor), 0)
            if (volumeBefore == null) volumeBefore = cur
        }
    }

    private fun vibrate() = runCatching {
        val v = if (Build.VERSION.SDK_INT >= 31) (getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager).defaultVibrator
            else @Suppress("DEPRECATION") (getSystemService(Context.VIBRATOR_SERVICE) as Vibrator)
        if (!com.eumeter.euclock.core.RingVibration.vibrates(Prefs(this).ringVibrate, v.hasVibrator())) return@runCatching
        vibrator = v
        @Suppress("DEPRECATION")
        v.vibrate(VibrationEffect.createWaveform(com.eumeter.euclock.core.RingVibration.PATTERN, com.eumeter.euclock.core.RingVibration.REPEAT_FROM),
            AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build())
    }

    private fun silence() {
        handler.removeCallbacks(toneLoop)
        runCatching { player?.stop() }; runCatching { player?.release() }; player = null
        runCatching { tone?.release() }; tone = null
        runCatching { vibrator?.cancel() }; vibrator = null
    }

    private fun stopSound() {
        handler.removeCallbacks(timeout)
        silence()
        volumeBefore?.let { v -> runCatching { (getSystemService(Context.AUDIO_SERVICE) as AudioManager).setStreamVolume(AudioManager.STREAM_ALARM, v, 0) } }
        volumeBefore = null
        playingId = null
    }

    override fun onDestroy() { handler.removeCallbacksAndMessages(null); stopSound(); super.onDestroy() }

    companion object {
        const val MAX_RING_MS = com.eumeter.euclock.core.OwnRing.MAX_RING_MS
        const val ACTION_STOP = "com.eumeter.euclock.RING_STOP"
        private const val EXTRA_ID = "id"
        private const val EXTRA_NAME = "name"
        private const val EXTRA_MESSAGE = "message"
        private const val EXTRA_SNOOZES = "snoozes"
        private const val EXTRA_SOUND = "sound"
        private const val NOTIFICATION_ID = 4242
        private const val CHANNEL = "rings"

        @Volatile var playingId: String? = null
            private set
        fun playing(id: String) = playingId == id

        fun start(ctx: Context, id: String, name: String, message: String, snoozes: List<Int>, sound: String = ""): Boolean {
            val i = Intent(ctx, RingService::class.java).putExtra(EXTRA_ID, id).putExtra(EXTRA_NAME, name)
                .putExtra(EXTRA_MESSAGE, message).putExtra(EXTRA_SNOOZES, snoozes.toIntArray()).putExtra(EXTRA_SOUND, sound)
            return runCatching { ctx.startForegroundService(i) }.isSuccess
        }

        /** Stop ringing — always, whatever state anything else is in. */
        fun stop(ctx: Context) {
            runCatching { ctx.stopService(Intent(ctx, RingService::class.java)) }
            playingId = null
            runCatching { ctx.getSystemService(NotificationManager::class.java)?.cancel(NOTIFICATION_ID) }
        }

        /** The ring's notification: full-screen to the ring screen, Off and the first snooze. Its channel is silent: the service plays the sound. */
        fun notification(ctx: Context, id: String, name: String, message: String, snoozes: List<Int>): Notification {
            val nm = ctx.getSystemService(NotificationManager::class.java)
            if (nm?.getNotificationChannel(CHANNEL) == null) nm?.createNotificationChannel(
                NotificationChannel(CHANNEL, "Ringing alarms and timers", NotificationManager.IMPORTANCE_HIGH).apply {
                    setSound(null, null); enableVibration(false); lockscreenVisibility = Notification.VISIBILITY_PUBLIC
                })
            val screen = PendingIntent.getActivity(ctx, 9, Intent(ctx, RingActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            fun act(action: String, code: Int, minutes: Int = 0) = PendingIntent.getBroadcast(ctx, code,
                Intent(ctx, SignalReceiver::class.java).setAction(action).putExtra(SignalReceiver.EXTRA_ID, id).putExtra(SignalReceiver.EXTRA_MINUTES, minutes),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            val b = Notification.Builder(ctx, CHANNEL).setSmallIcon(R.drawable.ic_stat_stopwatch)
                .setContentTitle(name).setContentText(message.ifBlank { "Ringing" })
                .setCategory(Notification.CATEGORY_ALARM).setOngoing(true).setVisibility(Notification.VISIBILITY_PUBLIC)
                .setFullScreenIntent(screen, true).setContentIntent(screen)
                .addAction(Notification.Action.Builder(null, "Off", act(SignalReceiver.OFF, 11)).build())
            snoozes.firstOrNull()?.let { m -> b.addAction(Notification.Action.Builder(null, "Snooze $m min", act(SignalReceiver.SNOOZE, 12, m)).build()) }
            return b.build()
        }
    }
}
