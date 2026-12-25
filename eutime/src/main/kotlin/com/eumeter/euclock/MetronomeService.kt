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
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import com.eumeter.euclock.core.Beat
import com.eumeter.euclock.core.MetronomeState
import com.eumeter.euclock.core.Quietening
import com.eumeter.euclock.core.TickStream
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * THE PHONE'S METRONOME (shared [Metronome]; Jim, 2026-11-23). One for the
 * app: the page, the service and the notification's Stop all talk to this.
 * The interval and the volume last used are kept in eutime's settings on
 * this phone; nothing else is kept anywhere.
 */
class PhoneMetronome private constructor(private val app: Context) : Metronome {
    private val prefs = Prefs(app)
    private val _state = MutableStateFlow(MetronomeState(micros = prefs.metronomeMicros, volume = prefs.metronomeVolume, quieten = prefs.metronomeQuieten, sound = com.eumeter.euclock.core.TickSound.of(prefs.metronomeSound)))
    override val state: StateFlow<MetronomeState> = _state
    /** The sound being written while it runs (the service's). */
    @Volatile internal var stream: TickStream? = null

    override fun start() {
        if (_state.value.running) return
        _state.value = _state.value.copy(running = true, problem = null)
        runCatching { app.startForegroundService(Intent(app, MetronomeService::class.java)) }
            .onFailure { stopped("It couldn't start here.") }
    }

    override fun stop() {
        // asked of the service itself, in turn after its start: a service stopped from outside before it has
        // shown its notification is an error to Android
        if (_state.value.running) runCatching { app.startService(Intent(app, MetronomeService::class.java).setAction(MetronomeService.ACTION_STOP)) }
            .onFailure { runCatching { app.stopService(Intent(app, MetronomeService::class.java)) } }
        stopped(null)
    }

    /** The service has ended (Stop, or the sound couldn't be opened: [problem]). */
    internal fun stopped(problem: String?) { _state.value = _state.value.copy(running = false, problem = problem) }

    override fun setInterval(micros: Long) {
        if (!Beat.inRange(micros)) return
        _state.value = _state.value.copy(micros = micros); prefs.metronomeMicros = micros
        stream?.setInterval(micros)
    }

    override fun setVolume(volume: Float) {
        val v = volume.coerceIn(0f, 1f)
        _state.value = _state.value.copy(volume = v); prefs.metronomeVolume = v
        stream?.setVolume(v)
    }

    override val canQuieten: Boolean get() = true

    override fun setSound(sound: com.eumeter.euclock.core.TickSound) {
        _state.value = _state.value.copy(sound = sound); prefs.metronomeSound = sound.key
        stream?.setSound(sound)
    }

    override fun setQuieten(on: Boolean) {
        _state.value = _state.value.copy(quieten = on); prefs.metronomeQuieten = on
        if (stream != null) duck(on)
    }

    private var ducking: android.media.AudioFocusRequest? = null
    private val quietening = Quietening()
    private val hand = android.os.Handler(android.os.Looper.getMainLooper())
    private val askAgain = Runnable { if (stream != null && _state.value.quieten) duck(true) }

    /**
     * Asks the other players to go quieter ([on]) or gives the sound back.
     * Only ever with the person's switch on: the plain metronome asks for
     * nothing and leaves other sound as it is. "May duck" is the gentlest ask
     * Android has; a player that cannot go quieter pauses instead. A player
     * started later takes the sound and so ends the ask: it is asked again
     * ([Quietening]). A call or a spoken direction takes it only for a while,
     * and Android gives it back by itself.
     */
    @Synchronized internal fun duck(on: Boolean) {
        val am = app.getSystemService(Context.AUDIO_SERVICE) as? android.media.AudioManager ?: return
        hand.removeCallbacks(askAgain)
        ducking?.let { runCatching { am.abandonAudioFocusRequest(it) } }; ducking = null
        if (!on) return
        val req = android.media.AudioFocusRequest.Builder(android.media.AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
            // losing it never stops the ticks: they carry on, as they always did
            .setOnAudioFocusChangeListener({ if (it == android.media.AudioManager.AUDIOFOCUS_LOSS) taken() }, hand)
            .build()
        if (runCatching { am.requestAudioFocus(req) }.getOrNull() == android.media.AudioManager.AUDIOFOCUS_REQUEST_GRANTED) ducking = req else taken()
    }

    private fun taken() { hand.removeCallbacks(askAgain); hand.postDelayed(askAgain, quietening.again(android.os.SystemClock.elapsedRealtime())) }

    companion object {
        @Volatile private var it: PhoneMetronome? = null
        fun get(ctx: Context): PhoneMetronome = it ?: synchronized(this) { it ?: PhoneMetronome(ctx.applicationContext).also { m -> it = m } }
    }
}

/**
 * WHERE THE TICKS ARE PLAYED. A foreground service, as the ring is
 * ([RingService]), so it ticks on with the screen off and eutime in the
 * background; its quiet notification says it is running and has **Stop**.
 *
 *  - NO DRIFT: the ticks are samples written into one continuous sound
 *    stream at their own frames (core [TickStream]); the silence between
 *    them is written too. Nothing is timed by delays.
 *  - OVER OTHER SOUND: it plays as ordinary media and, unless the person
 *    switched on "Lower other sound while it ticks", never asks for the
 *    audio focus, so music, a podcast or a video carries on untouched and the
 *    ticks are mixed over it. Its volume (the page's slider) is its loudness
 *    beside them; the phone's media volume moves both together.
 *  - A partial wake lock is held only while it runs, so the phone's processor
 *    keeps feeding the stream when the screen is off.
 */
class MetronomeService : Service() {
    @Volatile private var running = false
    private var thread: Thread? = null
    private var wake: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val m = PhoneMetronome.get(this)
        if (intent?.action == ACTION_STOP) { end(null); return START_NOT_STICKY }
        val n = notification()
        runCatching {
            if (Build.VERSION.SDK_INT >= 29) startForeground(NOTIFICATION_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
            else startForeground(NOTIFICATION_ID, n)
        }
        if (running) return START_NOT_STICKY
        running = true
        // started again by Android with nothing asked (it never is: not sticky) would still read the page's own state
        val s = m.state.value
        val stream = TickStream(Beat.RATE, s.micros, s.volume, s.sound)
        m.stream = stream
        if (s.quieten) m.duck(true)
        wake = runCatching {
            (getSystemService(Context.POWER_SERVICE) as PowerManager).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "eutime:metronome")
                .apply { setReferenceCounted(false); acquire() }
        }.getOrNull()
        thread = Thread({ play(stream) }, "eutime-metronome").apply { priority = Thread.MAX_PRIORITY; start() }
        return START_NOT_STICKY
    }

    private fun play(stream: TickStream) {
        var track: AudioTrack? = null
        try {
            val format = AudioFormat.Builder().setSampleRate(Beat.RATE).setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build()
            val min = AudioTrack.getMinBufferSize(Beat.RATE, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT)
            track = AudioTrack.Builder()
                // media, not an alarm: mixed with whatever plays, at the media volume. No audio focus is asked for.
                .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
                .setAudioFormat(format)
                .setBufferSizeInBytes(maxOf(min, Beat.RATE / 10 * 2))      // about a tenth of a second: a change is heard at once
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()
            track.play()
            val buf = ShortArray(Beat.RATE / 50)
            while (running) {
                stream.fill(buf)
                if (track.write(buf, 0, buf.size) < 0) throw IllegalStateException("the sound output closed")
            }
        } catch (e: Exception) {
            if (running) android.os.Handler(mainLooper).post { end("The sound couldn't be played here.") }
        } finally {
            runCatching { track?.pause(); track?.flush() }
            runCatching { track?.release() }
        }
    }

    private fun end(problem: String?) {
        running = false
        PhoneMetronome.get(this).let { it.stream = null; it.duck(false); it.stopped(problem) }
        runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }
        stopSelf()
    }

    override fun onDestroy() {
        running = false
        PhoneMetronome.get(this).let { it.stream = null; it.duck(false); if (it.state.value.running) it.stopped(null) }
        runCatching { wake?.release() }; wake = null
        super.onDestroy()
    }

    private fun notification(): Notification {
        val nm = getSystemService(NotificationManager::class.java)
        if (nm?.getNotificationChannel(CHANNEL) == null) nm?.createNotificationChannel(
            NotificationChannel(CHANNEL, "Metronome", NotificationManager.IMPORTANCE_LOW).apply {
                description = "Shown while the metronome is ticking, with Stop"
                setShowBadge(false); setSound(null, null); enableVibration(false)
            })
        val open = PendingIntent.getActivity(this, 21, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP).putExtra(MainActivity.EXTRA_TAB, "metronome"),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val stop = PendingIntent.getService(this, 22, Intent(this, MetronomeService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        return Notification.Builder(this, CHANNEL).setSmallIcon(R.drawable.ic_stat_stopwatch)
            .setContentTitle("Metronome").setContentText("Ticking")
            .setOngoing(true).setOnlyAlertOnce(true).setContentIntent(open)
            .addAction(Notification.Action.Builder(null, "Stop", stop).build())
            .build()
    }

    companion object {
        const val ACTION_STOP = "com.eumeter.euclock.METRONOME_STOP"
        private const val NOTIFICATION_ID = 4343
        private const val CHANNEL = "metronome"
    }
}
