package com.eumeter.app.data.time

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
 * conditions — always ends the sound.
 *
 * AN ARMED ALARM RINGS (James, 2026-10-27: one put its screen up and never
 * made a sound). So this service never gives up quietly:
 *  - the sound is tried down a chain — the chosen sound, the phone's
 *    default alarm, its default ringtone, its default notification sound,
 *    and finally a generated tone that needs no file at all;
 *  - the alarm volume is lifted for the ring when it is turned down to
 *    nothing, and put back after;
 *  - it vibrates as well, on its own, not only through the channel;
 *  - a ring nobody answers goes on for [MAX_RING_MS] (an hour), not ten
 *    minutes; the pending ring stays on the panel after;
 *  - it reports itself ([playing]) so the engine's guard signal and the
 *    alarm screen can see whether anything is actually sounding, and start
 *    it again if not — every step written to AlarmLog.
 */
class AlarmRingService : Service() {

    private var player: MediaPlayer? = null
    private var tone: ToneGenerator? = null
    private val handler = Handler(Looper.getMainLooper())
    private val timeout = Runnable {
        AlarmLog.append(this, "service: ring reached ${MAX_RING_MS / 60_000} min unanswered — falling silent, ring stays pending")
        stopSound(); stopForegroundCompat(detach = true); stopSelf()
    }
    private val toneLoop = object : Runnable {
        override fun run() {
            runCatching { tone?.startTone(ToneGenerator.TONE_CDMA_ALERT_CALL_GUARD, 700) }
            handler.postDelayed(this, 1_200L)
        }
    }
    /** The alarm volume before this ring lifted it; null = untouched. */
    private var volumeBefore: Int? = null
    private var vibrator: Vibrator? = null

    /** The name of what is ringing, for the "still ringing" notice. */
    private var ringName: String = "Alarm"
    private var watchingScreen = false

    /**
     * THE ALARM SCREEN COMES BACK. Someone who left it while the alarm
     * sounds (Home, another app, then the screen off) finds it again when
     * the screen comes on: started directly where Android allows, and
     * otherwise through a fresh full-screen notification (over the lock
     * screen that opens it; in use it is a heads-up to tap). Nothing here
     * touches the sound, this service's foreground state or the ring's own
     * notification.
     */
    private val screenWatch = object : android.content.BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action != Intent.ACTION_SCREEN_ON) return
            if (playingMetricId == null || com.eumeter.app.AlarmRingActivity.inFront) return
            com.eumeter.app.AlarmRingActivity.show(context)
            // Left on top, the screen is back by itself within a moment;
            // only if it is not does the notice go up.
            handler.postDelayed({
                val id = playingMetricId
                if (id != null && !com.eumeter.app.AlarmRingActivity.inFront) {
                    AlarmLog.append(this@AlarmRingService, "service: screen on with the alarm screen not in front — posting the way back")
                    postRingReturnNotification(this@AlarmRingService, id, ringName)
                }
            }, 700L)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP || intent == null) {
            AlarmLog.append(this, "service: stop")
            stopSound()
            stopForegroundCompat(detach = false)
            stopSelf()
            return START_NOT_STICKY
        }
        val metricId = intent.getLongExtra(EXTRA_METRIC_ID, -1L)
        if (flags and START_FLAG_REDELIVERY != 0) {
            AlarmLog.append(this, "service: the process was killed mid-ring — the system has started the ring for metric=$metricId again")
        }
        val notification = buildAlarmNotification(
            this, metricId,
            intent.getStringExtra(EXTRA_NAME) ?: "Alarm",
            intent.getStringExtra(EXTRA_LABEL) ?: "",
            intent.getStringExtra(EXTRA_MESSAGE),
            intent.getIntArrayExtra(EXTRA_SNOOZES)?.toList() ?: emptyList(),
        )
        ringName = intent.getStringExtra(EXTRA_NAME) ?: "Alarm"
        if (!watchingScreen) {
            runCatching {
                androidx.core.content.ContextCompat.registerReceiver(
                    this, screenWatch, android.content.IntentFilter(Intent.ACTION_SCREEN_ON),
                    androidx.core.content.ContextCompat.RECEIVER_NOT_EXPORTED,
                )
                watchingScreen = true
            }
        }
        val id = notificationId(metricId, true)
        // The foreground promotion can be refused (Android 14+ types and
        // states). A refusal is logged and the ring goes on regardless —
        // the process may not live as long, but it is not silent.
        val fg = runCatching {
            if (Build.VERSION.SDK_INT >= 29) {
                startForeground(id, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
            } else startForeground(id, notification)
        }
        fg.onFailure { e ->
            AlarmLog.append(this, "service: startForeground REFUSED: $e — posting the notification plainly and ringing anyway")
            runCatching { androidx.core.app.NotificationManagerCompat.from(this).notify(id, notification) }
        }
        AlarmLog.append(this, "service: ringing metric=$metricId (${AlarmLog.audioState(this)})")
        liftVolume()
        play(intent.getStringExtra(EXTRA_SOUND_URI))
        vibrate()
        playingMetricId = metricId
        playingSince = System.currentTimeMillis()
        // Only a ring that MADE A SOUND counts as playing for the guard and
        // the alarm screen. It was "playing" whatever happened, so a ring no
        // sound could be started for was never tried again (eutime's engine
        // always retried).
        soundingNow = sounding
        if (sounding) reportSounding(metricId)
        handler.removeCallbacks(timeout)
        handler.postDelayed(timeout, MAX_RING_MS)
        // REDELIVER: a ring whose process is killed while it sounds (it
        // happens — a phone short of memory takes even a foreground
        // service) is started again by the system with this same ring.
        // A ring that was stopped is not: stopping the service ends that.
        return START_REDELIVER_INTENT
    }

    /** The sounds to try, in order; the first that plays wins. */
    private fun candidates(soundUri: String?): List<Pair<String, android.net.Uri?>> = buildList {
        soundUri?.takeIf { it.isNotBlank() }?.let { s ->
            runCatching { android.net.Uri.parse(s) }.getOrNull()?.let { add("chosen $s" to it) }
        }
        add("default alarm" to RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM))
        add("default ringtone" to RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE))
        add("default notification" to RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION))
    }

    private fun play(soundUri: String?) {
        // The sound only — NOT stopSound(): that also puts the alarm volume
        // back, which undid the lift made one line earlier, every ring. An
        // alarm turned down low stayed low (found 2026-11-17).
        silence()
        val attrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ALARM)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()
        for ((name, uri) in candidates(soundUri)) {
            if (uri == null) { AlarmLog.append(this, "service: $name — no uri"); continue }
            val p = runCatching {
                MediaPlayer().apply {
                    setAudioAttributes(attrs)
                    setOnErrorListener { _, what, extra ->
                        // A sound that dies after it started is a silent ring
                        // too: said, so the guard starts the ring again.
                        AlarmLog.append(this@AlarmRingService, "service: player error $what/$extra — no longer sounding")
                        soundingNow = false
                        false
                    }
                    setDataSource(this@AlarmRingService, uri)
                    isLooping = true
                    prepare()
                    start()
                }
            }
            p.onFailure { e -> AlarmLog.append(this, "service: $name failed: $e") }
            val ok = p.getOrNull()
            if (ok != null) {
                player = ok
                AlarmLog.append(this, "service: playing $name (${AlarmLog.audioState(this)})")
                sounding = true
                return
            }
        }
        // NOTHING ON THIS PHONE WOULD PLAY. A generated tone needs no file,
        // no permission and no media service: it is the sound of last resort.
        AlarmLog.append(this, "service: every sound failed — generated tone")
        tone = runCatching { ToneGenerator(AudioManager.STREAM_ALARM, 100) }.getOrNull()
        handler.removeCallbacks(toneLoop)
        handler.post(toneLoop)
        sounding = tone != null
        if (tone == null) AlarmLog.append(this, "service: NOT EVEN THE GENERATED TONE could be made — this ring is silent")
    }

    /** Did [play] get a sound going? Only then is the ring reported heard. */
    private var sounding = false

    /** An alarm turned down to nothing is still an alarm: lift it for the ring. */
    private fun liftVolume() {
        runCatching {
            val am = getSystemService(Context.AUDIO_SERVICE) as AudioManager
            val max = am.getStreamMaxVolume(AudioManager.STREAM_ALARM)
            val cur = am.getStreamVolume(AudioManager.STREAM_ALARM)
            val floor = (max * 0.3f).toInt().coerceAtLeast(1)
            if (cur < floor) {
                val target = (max / 2).coerceAtLeast(floor)
                am.setStreamVolume(AudioManager.STREAM_ALARM, target, 0)
                // Kept from the FIRST lift when a ring is started twice.
                if (volumeBefore == null) volumeBefore = cur
                AlarmLog.append(this, "service: alarm volume $cur/$max lifted to $target for the ring")
            }
        }.onFailure { AlarmLog.append(this, "service: could not read/lift alarm volume: $it") }
    }

    private fun restoreVolume() {
        val before = volumeBefore ?: return
        volumeBefore = null
        runCatching {
            (getSystemService(Context.AUDIO_SERVICE) as AudioManager)
                .setStreamVolume(AudioManager.STREAM_ALARM, before, 0)
        }
    }

    private fun vibrate() {
        runCatching {
            val v = if (Build.VERSION.SDK_INT >= 31)
                (getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager).defaultVibrator
            else @Suppress("DEPRECATION") (getSystemService(Context.VIBRATOR_SERVICE) as Vibrator)
            if (!v.hasVibrator()) return
            vibrator = v
            val effect = VibrationEffect.createWaveform(longArrayOf(0, 700, 500, 700, 1_200), 0)
            val attrs = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build()
            @Suppress("DEPRECATION") v.vibrate(effect, attrs)
        }
    }

    /** Ends whatever is sounding, and nothing else. */
    private fun silence() {
        handler.removeCallbacks(toneLoop)
        runCatching { player?.stop() }
        runCatching { player?.release() }
        player = null
        runCatching { tone?.release() }
        tone = null
        runCatching { vibrator?.cancel() }
        vibrator = null
        sounding = false
        soundingNow = false
    }

    /** The ring is over: silence, the timeout, the volume put back. */
    private fun stopSound() {
        handler.removeCallbacks(timeout)
        silence()
        restoreVolume()
        playingMetricId = null
    }

    private fun stopForegroundCompat(detach: Boolean) {
        if (Build.VERSION.SDK_INT >= 24) {
            stopForeground(if (detach) STOP_FOREGROUND_DETACH else STOP_FOREGROUND_REMOVE)
        } else @Suppress("DEPRECATION") stopForeground(!detach)
    }

    override fun onDestroy() {
        if (watchingScreen) { runCatching { unregisterReceiver(screenWatch) }; watchingScreen = false }
        handler.removeCallbacksAndMessages(null)
        cancelRingReturnNotification(this)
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
        /** An unanswered ring falls silent after this — an hour, not ten
         *  minutes (James, 2026-10-27). */
        const val MAX_RING_MS = 60 * 60_000L

        /** What is sounding right now, in this process — for the guard and
         *  the alarm screen. Null = nothing (or the service is not alive). */
        @Volatile var playingMetricId: Long? = null
            private set
        @Volatile var playingSince: Long = 0L
            private set
        /** A sound is going right now (see [playing]). */
        @Volatile private var soundingNow = false
        fun playing(metricId: Long): Boolean = playingMetricId == metricId && soundingNow

        /** (metric, when) of the last ring whose SOUND actually started in
         *  this process — the engine writes it onto the pending ring, so
         *  the record can tell a ring nobody answered from one that never
         *  made a sound. */
        @Volatile var lastSounded: Pair<Long, Long>? = null
            private set
        @Volatile var soundingListener: ((metricId: Long, at: Long) -> Unit)? = null

        fun reportSounding(metricId: Long) {
            val at = System.currentTimeMillis()
            lastSounded = metricId to at
            soundingListener?.invoke(metricId, at)
        }

        /** Start ringing. False when Android refused the foreground start
         *  (the caller then rings the old way, so a ring is never lost). */
        fun start(
            context: Context, metricId: Long, name: String, label: String,
            message: String?, snoozes: List<Int>, soundUri: String?,
        ): Boolean {
            val i = Intent(context, AlarmRingService::class.java)
                .putExtra(EXTRA_METRIC_ID, metricId)
                .putExtra(EXTRA_NAME, name)
                .putExtra(EXTRA_LABEL, label)
                .putExtra(EXTRA_MESSAGE, message)
                .putExtra(EXTRA_SNOOZES, snoozes.toIntArray())
                .putExtra(EXTRA_SOUND_URI, soundUri)
            val r = runCatching {
                if (Build.VERSION.SDK_INT >= 26) context.startForegroundService(i) else context.startService(i)
            }
            r.onFailure { AlarmLog.append(context, "ring: Android refused the ring service: $it") }
            return r.isSuccess
        }

        /** Stop ringing — ALWAYS, whatever state anything else is in. */
        fun stop(context: Context) {
            runCatching { context.stopService(Intent(context, AlarmRingService::class.java)) }
            playingMetricId = null
        }
    }
}
