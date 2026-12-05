package com.eumeter.eutube.phone.ui

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.GestureDetector
import android.view.Gravity
import android.view.MotionEvent
import android.view.SurfaceView
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import com.eumeter.eutube.phone.R
import com.eumeter.eutube.phone.core.Card
import com.eumeter.eutube.phone.core.Phase
import com.eumeter.eutube.phone.core.PlayerModel
import com.eumeter.eutube.phone.core.PlayerUi
import com.eumeter.eutube.phone.data.PhonePlayback
import com.eumeter.eutube.phone.ui.Look.show

/**
 * The touch player. Upright: the picture across the top at its own shape, what is playing below.
 * Turned (or the full-screen button): the picture alone, edge to edge. Tap for the controls, drag
 * the bar to seek, double tap a side to skip ten seconds, double tap the middle to play or pause.
 * The rules are core/PlayerModel; the engine is SmartTube's (data/PhonePlayback).
 */
class PhonePlayerActivity : Activity(), PhonePlayback.Listener {
    private lateinit var model: PlayerModel
    private lateinit var playback: PhonePlayback
    private lateinit var stage: FrameLayout
    private lateinit var surface: SurfaceView
    private lateinit var controls: FrameLayout
    private lateinit var playPause: ImageButton
    private lateinit var spinner: ProgressBar
    private lateinit var bar: SeekBar
    private lateinit var position: TextView
    private lateinit var duration: TextView
    private lateinit var skipBack: TextView
    private lateinit var skipForward: TextView
    private lateinit var error: TextView
    private lateinit var about: ScrollView
    private lateinit var title: TextView
    private lateinit var author: TextView
    private lateinit var description: TextView
    private val clock = Handler(Looper.getMainLooper())
    private val tick = object : Runnable { override fun run() { model.tick(); clock.postDelayed(this, 250) } }
    private var videoWidth = 16
    private var videoHeight = 9
    private var resumeOnStart = false
    private lateinit var card: Card
    private lateinit var tvTitle: TextView
    private val touchOnly = ArrayList<View>()
    /** A TV, or anything else without a touch screen: the remote's keys are the controls. */
    private val onTv: Boolean by lazy {
        (getSystemService(Context.UI_MODE_SERVICE) as? android.app.UiModeManager)?.currentModeType == Configuration.UI_MODE_TYPE_TELEVISION || !packageManager.hasSystemFeature("android.hardware.touchscreen")
    }

    override fun onCreate(saved: Bundle?) {
        super.onCreate(saved)
        val videoId = intent.getStringExtra(EXTRA_ID)
        if (videoId.isNullOrEmpty()) { finish(); return }
        // A thing from one of the person's own sources plays from the address its feed gave; YouTube's by id.
        val mediaUrl = intent.getStringExtra(EXTRA_URL)
        val link = intent.getStringExtra(EXTRA_LINK)
        val fromSource = intent.getBooleanExtra(EXTRA_FROM_SOURCE, false)
        card = Card(videoId = videoId, title = intent.getStringExtra(EXTRA_TITLE).orEmpty(), subtitle = intent.getStringExtra(EXTRA_SUBTITLE).orEmpty(),
            mediaUrl = mediaUrl, link = link, description = intent.getStringExtra(EXTRA_DESCRIPTION).orEmpty(), fromSource = fromSource)
        if (fromSource && mediaUrl.isNullOrEmpty()) { finish(); return }
        setContentView(build())
        title.text = intent.getStringExtra(EXTRA_TITLE)
        author.text = intent.getStringExtra(EXTRA_SUBTITLE)
        description.text = card.description
        playback = PhonePlayback(this, surface, this, getString(R.string.eutubephone_cannot_play))
        model = PlayerModel(playback, SystemClock::elapsedRealtime, ::draw)
        if (onTv) {
            // A TV: the title on the picture, play/pause takes the remote's focus, and what only a finger can use leaves.
            tvTitle.text = card.title
            playPause.isFocusable = true
            playPause.background = Look.rounded(0x33FFFFFF, Look.dp(this, 32).toFloat(), Look.dp(this, 2), Look.color(this, R.color.eutubephone_amber))
            bar.isFocusable = false
            touchOnly.forEach { it.show(false) }
            playPause.requestFocus()
        }
        tvTitle.show(onTv)
        draw(model.ui)
        arrange(resources.configuration)
        showing = this
        if (fromSource) playback.openUrl(mediaUrl!!, card.title) else playback.open(videoId, card.title)
    }

    private fun build(): View {
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(Look.color(context, R.color.eutubephone_ground)) }

        stage = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        surface = SurfaceView(this)
        stage.addView(surface, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT, Gravity.CENTER))
        stage.addOnLayoutChangeListener { _, l, t, r, b, ol, ot, or, ob -> if (r - l != or - ol || b - t != ob - ot) fitPicture() }

        skipBack = flash(Gravity.START); skipForward = flash(Gravity.END)
        stage.addView(skipBack); stage.addView(skipForward)
        spinner = ProgressBar(this)
        stage.addView(spinner, FrameLayout.LayoutParams(Look.dp(this, 48), Look.dp(this, 48), Gravity.CENTER))

        controls = FrameLayout(this).apply { setBackgroundColor(Look.color(context, R.color.eutubephone_scrim)) }
        controls.addView(Look.icon(this, R.drawable.eutubephone_back, R.string.eutubephone_back, android.R.color.white) { leave() }.also { touchOnly += it },
            FrameLayout.LayoutParams(Look.dp(this, 48), Look.dp(this, 48), Gravity.TOP or Gravity.START).apply { setMargins(Look.dp(this@PhonePlayerActivity, 4), Look.dp(this@PhonePlayerActivity, 4), 0, 0) })
        tvTitle = Look.text(this, 22f, lines = 2).apply { setTextColor(Color.WHITE); typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD) }
        controls.addView(tvTitle, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP).apply { setMargins(Look.dp(this@PhonePlayerActivity, 48), Look.dp(this@PhonePlayerActivity, 27), Look.dp(this@PhonePlayerActivity, 48), 0) })
        playPause = Look.icon(this, R.drawable.eutubephone_pause, R.string.eutubephone_pause, android.R.color.white) { model.playPause() }
        playPause.scaleX = 1.6f; playPause.scaleY = 1.6f
        controls.addView(playPause, FrameLayout.LayoutParams(Look.dp(this, 64), Look.dp(this, 64), Gravity.CENTER))
        error = Look.text(this, 15f).apply { gravity = Gravity.CENTER; setTextColor(Color.WHITE); setTextIsSelectable(true); setPadding(Look.dp(context, 24), 0, Look.dp(context, 24), 0) }
        controls.addView(error, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER))

        val foot = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(Look.dp(context, 12), 0, Look.dp(context, 4), 0) }
        position = Look.text(this, 13f).apply { setTextColor(Color.WHITE) }
        duration = Look.text(this, 13f).apply { setTextColor(Color.WHITE) }
        bar = SeekBar(this).apply {
            max = BAR_STEPS
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onStartTrackingTouch(seekBar: SeekBar) = model.scrubStart()
                override fun onProgressChanged(seekBar: SeekBar, progress: Int, fromUser: Boolean) { if (fromUser) model.scrubTo(progress / BAR_STEPS.toFloat()) }
                override fun onStopTrackingTouch(seekBar: SeekBar) = model.scrubEnd()
            })
        }
        foot.addView(position)
        foot.addView(bar, LinearLayout.LayoutParams(0, Look.dp(this, 48), 1f))
        foot.addView(duration)
        foot.addView(Look.icon(this, R.drawable.eutubephone_fullscreen, R.string.eutubephone_fullscreen, android.R.color.white) { toggleFullScreen() }.also { touchOnly += it })
        controls.addView(foot, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Look.dp(this, 48), Gravity.BOTTOM))
        stage.addView(controls, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        // Taps anywhere on the picture that no control took. The controls' own buttons and the bar take theirs first.
        val taps = GestureDetector(this, object : GestureDetector.SimpleOnGestureListener() {
            override fun onDown(e: MotionEvent): Boolean = true
            override fun onSingleTapConfirmed(e: MotionEvent): Boolean { model.tap(); return true }
            override fun onDoubleTap(e: MotionEvent): Boolean { model.doubleTap(e.x, stage.width.toFloat()); return true }
        })
        val onPicture = View.OnTouchListener { _, event -> taps.onTouchEvent(event) }
        stage.setOnTouchListener(onPicture)
        controls.setOnTouchListener(onPicture)
        root.addView(stage, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0))

        about = ScrollView(this)
        val words = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(Look.dp(context, 16), Look.dp(context, 14), Look.dp(context, 16), Look.dp(context, 24)) }
        title = Look.text(this, 18f).apply { typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD); setTextIsSelectable(true) }
        author = Look.text(this, 14f, R.color.eutubephone_text_muted).apply { setTextIsSelectable(true) }
        description = Look.text(this, 14f).apply { setTextIsSelectable(true); setLineSpacing(0f, 1.15f) }
        words.addView(title)
        words.addView(author, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = Look.dp(this@PhonePlayerActivity, 6) })
        // What else can be done with it: on a TV (YouTube's videos), and its page in the person's browser.
        val acts = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        if (com.eumeter.eutube.phone.data.RemoteHub.model(this).offers(card)) acts.addView(Look.button(this, getString(R.string.eutubephone_play_on_tv)) { playback.pause(); PhoneRemoteActivity.playOn(this, card, queue = false) },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginEnd = Look.dp(this@PhonePlayerActivity, 8) })
        card.link?.let { link -> acts.addView(Look.button(this, getString(R.string.eutubephone_open_in_browser)) { playback.pause(); Look.openOutside(this, link) }) }
        if (acts.childCount > 0) words.addView(android.widget.HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(acts) },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = Look.dp(this@PhonePlayerActivity, 14) })
        words.addView(description, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = Look.dp(this@PhonePlayerActivity, 16) })
        about.addView(words)
        root.addView(about, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        return root
    }

    private fun flash(side: Int): TextView = Look.text(this, 16f).apply {
        setTextColor(Color.WHITE)
        setPadding(Look.dp(context, 14), Look.dp(context, 8), Look.dp(context, 14), Look.dp(context, 8))
        background = Look.rounded(0x99000000.toInt(), Look.dp(context, 20).toFloat())
        visibility = View.GONE
        layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER_VERTICAL or side).apply { marginStart = Look.dp(context, 32); marginEnd = Look.dp(context, 32) }
    }

    // ── drawing the model's state ──
    private fun draw(ui: PlayerUi) {
        controls.show(ui.controls)
        spinner.show(ui.spinner)
        playPause.show(ui.phase != Phase.LOADING && ui.phase != Phase.FAILED && !ui.spinner)
        playPause.setImageResource(if (ui.offersPause) R.drawable.eutubephone_pause else R.drawable.eutubephone_play)
        playPause.contentDescription = getString(if (ui.offersPause) R.string.eutubephone_pause else R.string.eutubephone_play)
        error.show(ui.phase == Phase.FAILED)
        error.text = ui.error
        bar.isEnabled = ui.canSeek
        if (ui.durationMs > 0) {
            if (ui.scrubMs == null) bar.progress = (ui.positionMs * BAR_STEPS / ui.durationMs).toInt()
            bar.secondaryProgress = (ui.bufferedMs * BAR_STEPS / ui.durationMs).toInt()
        } else { bar.progress = 0; bar.secondaryProgress = 0 }
        position.text = PlayerModel.clock(ui.shownMs)
        duration.text = if (ui.durationMs > 0) PlayerModel.clock(ui.durationMs) else ""
        skipBack.show(ui.skipped < 0); skipForward.show(ui.skipped > 0)
        if (ui.skipped != 0) (if (ui.skipped < 0) skipBack else skipForward).text = PlayerModel.skipLabel(ui.skipped)
        // The screen stays awake while something is playing, and only then.
        if (ui.phase == Phase.PLAYING || ui.phase == Phase.BUFFERING) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    // ── upright and turned ──
    private fun arrange(config: Configuration) {
        val wide = onTv || config.orientation == Configuration.ORIENTATION_LANDSCAPE
        about.show(!wide)
        stage.layoutParams = if (wide) LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        else LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, uprightHeight(config))
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = if (wide) View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or
            View.SYSTEM_UI_FLAG_LAYOUT_STABLE or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION else View.SYSTEM_UI_FLAG_LAYOUT_STABLE
        stage.post { fitPicture() }
    }

    /** Upright, the picture takes the width at the video's own shape, but never more than 60% of the height (an upright video). */
    private fun uprightHeight(config: Configuration): Int {
        val width = Look.dp(this, config.screenWidthDp)
        val most = Look.dp(this, config.screenHeightDp) * 6 / 10
        return (width.toLong() * videoHeight / videoWidth).toInt().coerceIn(width * 9 / 16, most.coerceAtLeast(width * 9 / 16))
    }

    /** The picture as large as fits inside the stage without changing its shape. */
    private fun fitPicture() {
        val w = stage.width; val h = stage.height
        if (w == 0 || h == 0) return
        val params = surface.layoutParams as FrameLayout.LayoutParams
        if (w.toLong() * videoHeight <= h.toLong() * videoWidth) { params.width = w; params.height = (w.toLong() * videoHeight / videoWidth).toInt() }
        else { params.height = h; params.width = (h.toLong() * videoWidth / videoHeight).toInt() }
        params.gravity = Gravity.CENTER
        surface.layoutParams = params
    }

    private fun toggleFullScreen() {
        val wide = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        // The button turns the screen; after that the phone's own turning decides again once it agrees.
        requestedOrientation = if (wide) ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT else ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
    }

    override fun onConfigurationChanged(config: Configuration) {
        super.onConfigurationChanged(config)
        arrange(config)
    }

    @Suppress("OVERRIDE_DEPRECATION")
    override fun onBackPressed() = leave()

    /** Back from full screen made by the button goes upright first; otherwise it leaves. */
    private fun leave() {
        if (!onTv && requestedOrientation == ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE) requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
        else finish()
    }

    // ── what the engine says ──
    override fun playing() = model.onPlaying()
    override fun paused() = model.onPaused()
    override fun buffering() = model.onBuffering()
    override fun ended() = model.onEnded()
    override fun failed(message: String) = model.onFailed(message)
    override fun videoSize(width: Int, height: Int) {
        if (width <= 0 || height <= 0) return
        videoWidth = width; videoHeight = height
        arrange(resources.configuration)
    }
    override fun about(title: String?, author: String?, description: String?) {
        if (!title.isNullOrBlank()) this.title.text = title
        if (!author.isNullOrBlank()) this.author.text = author
        if (!description.isNullOrBlank()) this.description.text = description
    }

    // ── coming and going. Stage 1 has no background play: off screen, it pauses. ──
    override fun onStart() {
        super.onStart()
        if (!::model.isInitialized) return
        clock.post(tick)
        if (resumeOnStart) { resumeOnStart = false; playback.play() }
    }

    override fun onStop() {
        if (::model.isInitialized) {
            clock.removeCallbacks(tick)
            resumeOnStart = model.ui.offersPause
            playback.pause()
        }
        super.onStop()
    }

    // ── for the TV's carrier (tv/TvCarrier): this player told what a paired remote asked, and asked what it plays ──
    fun remotePlay(play: Boolean) { if (::model.isInitialized && play != model.ui.offersPause) model.playPause() }
    fun remoteSeek(positionMs: Long) { if (::model.isInitialized && model.ui.canSeek) playback.seekTo(positionMs.coerceIn(0, model.ui.durationMs)) }
    fun remoteUi(): PlayerUi = model.ui
    fun remoteCard(): Card = card

    /**
     * A remote's keys (a TV's own, a keyboard's, a headset's), before any view sees them: OK plays
     * or pauses; left and right move along the bar, farther the longer they are held, and playback
     * goes there when the key is let go; the media keys do what they say; Back and Stop close.
     * What each key does is the model's (PlayerModel.tvKey); this only names the keys.
     */
    override fun dispatchKeyEvent(event: android.view.KeyEvent): Boolean {
        if (!::model.isInitialized) return super.dispatchKeyEvent(event)
        val key = when (event.keyCode) {
            android.view.KeyEvent.KEYCODE_DPAD_CENTER, android.view.KeyEvent.KEYCODE_ENTER, android.view.KeyEvent.KEYCODE_NUMPAD_ENTER, android.view.KeyEvent.KEYCODE_SPACE -> com.eumeter.eutube.phone.core.TvKey.OK
            android.view.KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> com.eumeter.eutube.phone.core.TvKey.PLAY_PAUSE
            android.view.KeyEvent.KEYCODE_MEDIA_PLAY -> com.eumeter.eutube.phone.core.TvKey.PLAY
            android.view.KeyEvent.KEYCODE_MEDIA_PAUSE -> com.eumeter.eutube.phone.core.TvKey.PAUSE
            android.view.KeyEvent.KEYCODE_DPAD_LEFT, android.view.KeyEvent.KEYCODE_MEDIA_REWIND -> com.eumeter.eutube.phone.core.TvKey.LEFT
            android.view.KeyEvent.KEYCODE_DPAD_RIGHT, android.view.KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> com.eumeter.eutube.phone.core.TvKey.RIGHT
            android.view.KeyEvent.KEYCODE_DPAD_UP, android.view.KeyEvent.KEYCODE_DPAD_DOWN -> com.eumeter.eutube.phone.core.TvKey.OTHER
            android.view.KeyEvent.KEYCODE_MEDIA_STOP -> { if (event.action == android.view.KeyEvent.ACTION_UP) finish(); return true }
            else -> return super.dispatchKeyEvent(event)      // Back among them: it closes, which stops
        }
        val seeks = key == com.eumeter.eutube.phone.core.TvKey.LEFT || key == com.eumeter.eutube.phone.core.TvKey.RIGHT
        if (event.action == android.view.KeyEvent.ACTION_DOWN) model.tvKey(key, event.repeatCount)
        else if (event.action == android.view.KeyEvent.ACTION_UP && seeks) model.holdEnd()
        return true
    }

    override fun onDestroy() {
        if (showing === this) showing = null
        if (::playback.isInitialized) playback.release()
        super.onDestroy()
    }

    companion object {
        /** The player on screen now, if any (main thread only). */
        var showing: PhonePlayerActivity? = null
            private set

        private const val EXTRA_ID = "eutube.videoId"
        private const val EXTRA_TITLE = "eutube.title"
        private const val EXTRA_SUBTITLE = "eutube.subtitle"
        private const val BAR_STEPS = 1000

        private const val EXTRA_URL = "eutube.mediaUrl"
        private const val EXTRA_LINK = "eutube.link"
        private const val EXTRA_DESCRIPTION = "eutube.description"
        private const val EXTRA_FROM_SOURCE = "eutube.fromSource"

        fun intent(context: Context, card: Card): Intent = Intent(context, PhonePlayerActivity::class.java)
            .putExtra(EXTRA_ID, card.videoId).putExtra(EXTRA_TITLE, card.title).putExtra(EXTRA_SUBTITLE, card.subtitle)
            .putExtra(EXTRA_URL, card.mediaUrl).putExtra(EXTRA_LINK, card.link).putExtra(EXTRA_DESCRIPTION, card.description.take(4000)).putExtra(EXTRA_FROM_SOURCE, card.fromSource)

        /**
         * A card tapped anywhere. What can be played is played here; a thing from a source whose
         * feed gave no address to play is opened as its page, in the person's own browser.
         */
        fun open(context: Context, card: Card) {
            if (card.fromSource && card.mediaUrl.isNullOrEmpty()) {
                val link = card.link
                if (link != null) Look.openOutside(context, link)
                else android.widget.Toast.makeText(context, R.string.eutubephone_nothing_to_open, android.widget.Toast.LENGTH_LONG).show()
            } else context.startActivity(intent(context, card))
        }

    }
}
