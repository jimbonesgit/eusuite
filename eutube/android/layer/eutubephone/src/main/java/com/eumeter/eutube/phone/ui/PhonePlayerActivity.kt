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
import com.eumeter.eutube.subtitles.SubtitlePlace
import com.eumeter.eutube.phone.R
import com.eumeter.eutube.phone.core.AtEnd
import com.eumeter.eutube.phone.core.Away
import com.eumeter.eutube.phone.core.Follow
import com.eumeter.eutube.phone.core.Links
import com.eumeter.eutube.phone.core.PhoneSettings
import com.eumeter.eutube.phone.core.Sources
import com.eumeter.eutube.phone.data.PhoneHub
import com.eumeter.eutube.phone.data.PhoneStore
import com.eumeter.eutube.phone.data.PlayService
import com.eumeter.eutube.phone.core.Card
import com.eumeter.eutube.phone.core.Choice
import com.eumeter.eutube.phone.core.Choices
import com.eumeter.eutube.phone.core.EndMode
import com.eumeter.eutube.phone.core.GoBack
import com.eumeter.eutube.phone.core.KeepClock
import com.eumeter.eutube.phone.core.Phase
import com.eumeter.eutube.phone.core.PlayerModel
import com.eumeter.eutube.phone.core.PlayerUi
import com.eumeter.eutube.phone.core.Resume
import com.eumeter.eutube.phone.core.Segment
import com.eumeter.eutube.phone.core.SegmentMove
import com.eumeter.eutube.phone.core.SegmentWatch
import com.eumeter.eutube.phone.core.SessionRules
import com.eumeter.eutube.phone.core.UpNext
import com.eumeter.eutube.phone.data.PhonePlayback
import com.eumeter.eutube.phone.data.PlayerSession
import com.eumeter.eutube.phone.data.Watched
import com.google.android.exoplayer2.ui.SubtitleView
import com.eumeter.eutube.phone.ui.Look.show

/**
 * The touch player. Upright: the picture across the top at its own shape, what is playing below.
 * Turned (or the full-screen button): the picture alone, edge to edge. Tap for the controls, drag
 * the bar to seek, double tap a side to skip ten seconds, double tap the middle to play or pause.
 * The rules are core/PlayerModel; the engine is SmartTube's (data/PhonePlayback).
 *
 * To SmartTube's standard (eutube/docs/phone.md, stage 2): a video opened again goes on where it
 * was left, previous and next sit beside play, the next video follows by SmartTube's own "when it
 * ends" setting, and one button opens quality, speed, captions, that setting and SponsorBlock.
 * Every one of those is kept in SmartTube's own stores (data/Watched), so the TV face of the app
 * and this one remember the same; the rules are core/Watching and core/Segments. The player also
 * says what it plays to the system (data/PlayerSession, core/SessionRules).
 *
 * Leaving it (core/Away): by Home or to another app while a video plays, it becomes a small
 * window (picture-in-picture) where the phone offers one and the person has not turned that off;
 * with the screen off or the window not taken, the sound goes on only when the person turned
 * "Keep playing in the background" on (data/PlayService holds the app then, with the
 * notification); otherwise it pauses, as it always did. There is one player at a time.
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
    private val tick = object : Runnable { override fun run() { model.tick(); watchOver(); clock.postDelayed(this, 250) } }
    private var videoWidth = 16
    private var videoHeight = 9
    private var resumeOnStart = false
    private lateinit var card: Card
    private lateinit var tvTitle: TextView
    private lateinit var captions: SubtitleView
    private lateinit var previous: ImageButton
    private lateinit var next: ImageButton
    private lateinit var marks: MarksView
    private lateinit var skipPart: TextView
    private lateinit var said: TextView
    private lateinit var upNext: TextView
    private lateinit var watched: Watched
    private var session: PlayerSession? = null
    private val keepClock = KeepClock(SystemClock::elapsedRealtime)
    /** What YouTube says plays after this one; null until SmartTube's service answered, or when there is nothing. */
    private var nextUp: Card? = null
    private var channelId: String? = null
    private var watch: SegmentWatch? = null
    private var skipTo = 0L
    private var saidUntil = 0L
    /** The stream is open, so its place is real: before that nothing is kept, or an old place would be lost. */
    private var loaded = false
    private var speedChosenHere = false
    private var visible = false
    private lateinit var settings: PhoneSettings
    private lateinit var acts: LinearLayout
    private lateinit var actsBox: View
    /** The screen is gone and the sound goes on behind it. */
    private var away = false
    private var stopped = false
    private var inPip = false
    /** The small window just stopped being one: back to the whole screen (onResume follows), or closed (onStop follows). */
    private var pipClosed = false
    private var pipSaid: List<Any>? = null
    private var channelName: String? = null
    private var hearsNoisy = false
    /** Headphones pulled out, a speaker gone: the sound would come out of the phone, so it pauses. */
    private val noisy = object : android.content.BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) { remotePlay(false) }
    }
    private val touchOnly = ArrayList<View>()
    /** A TV, or anything else without a touch screen: the remote's keys are the controls. */
    private val onTv: Boolean by lazy {
        (getSystemService(Context.UI_MODE_SERVICE) as? android.app.UiModeManager)?.currentModeType == Configuration.UI_MODE_TYPE_TELEVISION || !packageManager.hasSystemFeature("android.hardware.touchscreen")
    }
    /** Whether this phone offers a small window at all (Android 8 and later, and not every device). */
    private val pipOffered: Boolean by lazy { android.os.Build.VERSION.SDK_INT >= 26 && !onTv && packageManager.hasSystemFeature(android.content.pm.PackageManager.FEATURE_PICTURE_IN_PICTURE) }

    override fun onCreate(saved: Bundle?) {
        super.onCreate(saved)
        val videoId = intent.getStringExtra(EXTRA_ID)
        if (videoId.isNullOrEmpty()) { finish(); return }
        // A thing from one of the person's own sources plays from the address its feed gave; YouTube's by id.
        val mediaUrl = intent.getStringExtra(EXTRA_URL)
        val link = intent.getStringExtra(EXTRA_LINK)
        val fromSource = intent.getBooleanExtra(EXTRA_FROM_SOURCE, false)
        card = Card(videoId = videoId, title = intent.getStringExtra(EXTRA_TITLE).orEmpty(), subtitle = intent.getStringExtra(EXTRA_SUBTITLE).orEmpty(),
            mediaUrl = mediaUrl, link = link, description = intent.getStringExtra(EXTRA_DESCRIPTION).orEmpty(), fromSource = fromSource,
            channelId = intent.getStringExtra(EXTRA_CHANNEL), author = intent.getStringExtra(EXTRA_AUTHOR))
        if (fromSource && mediaUrl.isNullOrEmpty()) { finish(); return }
        // One player at a time: one left playing behind (its sound kept, or a small window) stops for this one.
        showing?.takeIf { it !== this }?.let { it.silence(); it.finish() }
        settings = PhoneHub.settings(this)
        setContentView(build())
        title.text = intent.getStringExtra(EXTRA_TITLE)
        author.text = intent.getStringExtra(EXTRA_SUBTITLE)
        description.text = card.description
        watched = Watched(this)
        playback = PhonePlayback(this, surface, captions, this, getString(R.string.eutubephone_cannot_play))
        model = PlayerModel(playback, SystemClock::elapsedRealtime, ::draw)
        session = PlayerSession(this, object : PlayerSession.Asked {
            override fun play() = remotePlay(true)
            override fun pause() = remotePlay(false)
            override fun seekTo(positionMs: Long) = remoteSeek(positionMs)
            override fun next() = goNext()
            override fun previous() = goPrevious()
            override fun stop() = finish()
        })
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
        if (!onTv) {
            val filter = android.content.IntentFilter(android.media.AudioManager.ACTION_AUDIO_BECOMING_NOISY)
            if (android.os.Build.VERSION.SDK_INT >= 33) registerReceiver(noisy, filter, Context.RECEIVER_NOT_EXPORTED) else registerReceiver(noisy, filter)
            hearsNoisy = true
        }
        load(card.copy(thumbnail = intent.getStringExtra(EXTRA_THUMBNAIL)), fromTrail = false)
    }

    /** Plays [next] in this player: the first video, and each one that follows it. */
    private fun load(next: Card, fromTrail: Boolean) {
        keepPlace()
        card = next
        loaded = false; speedChosenHere = false
        nextUp = null; channelId = null; channelName = card.author
        watch = null; marks.set(emptyList()); skipTo = 0
        title.text = card.title; author.text = card.subtitle; description.text = card.description
        if (onTv) tvTitle.text = card.title
        about.scrollTo(0, 0)
        model.onLoading()
        if (card.fromSource) playback.openUrl(card.mediaUrl!!, card.title)
        else { Watched.trail.opened(card, fromTrail); watched.newVideo(); playback.open(card) }
        session?.picture(card.thumbnail)
        drawActs()
        drawAround()
    }

    /** Where this video is, kept in SmartTube's own store (YouTube's videos; a source's entry has no id of theirs). */
    private fun keepPlace() {
        if (!loaded || !::card.isInitialized || card.fromSource) return
        val video = playback.video ?: return
        Resume.toKeep(playback.positionMs, playback.durationMs, playback.live, playback.speed)?.let { watched.keep(video, it) }
        keepClock.kept()
    }

    private fun goNext() {
        if (card.fromSource) return
        (UpNext.next(Watched.trail.next(), nextUp) as? AtEnd.Play)?.let { load(it.card, it.fromQueue) }
    }

    private fun goPrevious() {
        when (val back = UpNext.previous(playback.positionMs, if (card.fromSource) null else Watched.trail.previous())) {
            GoBack.Restart -> { playback.seekTo(0); if (model.ui.phase == Phase.ENDED) playback.play() }
            is GoBack.Play -> load(back.card, fromTrail = true)
            GoBack.Nothing -> Unit
        }
    }

    private val hasNext: Boolean get() = !card.fromSource && (Watched.trail.next() != null || nextUp != null)
    private val hasPrevious: Boolean get() = !card.fromSource && Watched.trail.previous() != null

    /** What stands around the picture and is not the model's: next and previous, the line that names what follows, the session. */
    private fun drawAround() {
        val failed = model.ui.phase == Phase.FAILED      // the message has the middle of the picture then
        next.show(!onTv && hasNext && !failed)
        previous.show(!onTv && !card.fromSource && !failed)
        val following = if (card.fromSource) null else (Watched.trail.next() ?: nextUp)
        upNext.show(following != null)
        val line = following?.let { getString(R.string.eutubephone_up_next, it.title) }
        if (line != null && upNext.text.toString() != line) upNext.text = line
        publish()
    }

    /** The session can be reached while the screen is up, and while the sound goes on behind it. */
    private fun publish() {
        session?.publish(SessionRules.of(model.ui, card, playback.speed, hasNext, hasPrevious, visible || away))
        PlayService.refresh()
    }

    /**
     * What else can be done with what plays, under its title: on a TV, share and copy its link
     * (the system's chooser; no app named), follow its channel and open it, its page in the
     * person's browser. Drawn again for each video, and when its channel becomes known.
     */
    private fun drawActs() {
        acts.removeAllViews()
        fun add(label: Int, onClick: () -> Unit) = acts.addView(Look.button(this, getString(label), onClick),
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginEnd = Look.dp(this@PhonePlayerActivity, 8) })
        if (com.eumeter.eutube.phone.data.RemoteHub.model(this).offers(card)) add(R.string.eutubephone_play_on_tv) { playback.pause(); PhoneRemoteActivity.playOn(this, card, queue = false) }
        Links.of(card)?.let { link ->
            add(R.string.eutubephone_share) { Look.share(this, link, card.title) }
            add(R.string.eutubephone_copy_link) { Look.copy(this, link) }
        }
        val channel = channelId ?: card.channelId
        if (!card.fromSource && channel != null && Links.isChannel(channel)) {
            val followed = Follow.find(Sources(PhoneStore(this)).list, channel) != null
            add(if (followed) R.string.eutubephone_following else R.string.eutubephone_follow) { PhoneChannelActivity.follow(this, channel, channelName) { drawActs() } }
            add(R.string.eutubephone_open_channel) { PhoneChannelActivity.open(this, channel, channelName) }
        }
        card.link?.let { link -> add(R.string.eutubephone_open_in_browser) { playback.pause(); Look.openOutside(this, link) } }
        actsBox.show(acts.childCount > 0)
    }

    /** The queue changed from a card's menu while this player is up. */
    fun queueChanged() { if (::watched.isInitialized) drawAround() }

    private fun silence() { if (::playback.isInitialized) playback.pause() }

    private fun build(): View {
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(Look.color(context, R.color.eutubephone_ground)) }

        stage = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        surface = SurfaceView(this)
        stage.addView(surface, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT, Gravity.CENTER))
        stage.addOnLayoutChangeListener { _, l, t, r, b, ol, ot, or, ob -> if (r - l != or - ol || b - t != ob - ot) fitPicture() }

        skipBack = flash(Gravity.START); skipForward = flash(Gravity.END)
        stage.addView(skipBack); stage.addView(skipForward)
        // Captions, at the picture's own scale and in the phone's caption style.
        captions = SubtitleView(this)
        // where the captions stand: the place kept from the sheet's "Captions place" and "Move captions position" (SubtitlePlace)
        captions.setBottomPaddingFraction(captionsLift())
        stage.addView(captions, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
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
        // Previous and next beside play, and one button for everything that is chosen rather than pressed.
        previous = Look.icon(this, R.drawable.eutubephone_previous, R.string.eutubephone_previous, android.R.color.white) { goPrevious(); model.showControls() }
        next = Look.icon(this, R.drawable.eutubephone_next, R.string.eutubephone_next, android.R.color.white) { goNext() }
        controls.addView(previous, FrameLayout.LayoutParams(Look.dp(this, 48), Look.dp(this, 48), Gravity.CENTER).apply { marginEnd = Look.dp(this@PhonePlayerActivity, 96) })
        controls.addView(next, FrameLayout.LayoutParams(Look.dp(this, 48), Look.dp(this, 48), Gravity.CENTER).apply { marginStart = Look.dp(this@PhonePlayerActivity, 96) })
        controls.layoutDirection = View.LAYOUT_DIRECTION_LTR      // previous is on the left of play in every language, as on any player
        controls.addView(Look.icon(this, R.drawable.eutubephone_tune, R.string.eutubephone_playback_settings, android.R.color.white) { showSettings() }.also { touchOnly += it },
            FrameLayout.LayoutParams(Look.dp(this, 48), Look.dp(this, 48), Gravity.TOP or Gravity.RIGHT).apply { setMargins(0, Look.dp(this@PhonePlayerActivity, 4), Look.dp(this@PhonePlayerActivity, 4), 0) })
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
        // The bar, with SponsorBlock's marked parts drawn along it in SmartTube's colours.
        marks = MarksView(this)
        val barBox = FrameLayout(this)
        barBox.addView(bar, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        barBox.addView(marks, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Look.dp(this, 3), Gravity.CENTER_VERTICAL).apply { leftMargin = bar.paddingLeft; rightMargin = bar.paddingRight })
        foot.addView(barBox, LinearLayout.LayoutParams(0, Look.dp(this, 48), 1f))
        foot.addView(duration)
        foot.addView(Look.icon(this, R.drawable.eutubephone_fullscreen, R.string.eutubephone_fullscreen, android.R.color.white) { toggleFullScreen() }.also { touchOnly += it })
        controls.addView(foot, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Look.dp(this, 48), Gravity.BOTTOM))
        stage.addView(controls, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        // Above the controls, so they can be pressed whether the controls show or not: the offer to skip a marked part, and what was skipped.
        skipPart = Look.button(this, "") { if (skipTo > 0) playback.seekTo(skipTo) }.apply { setTextColor(Color.WHITE); background = Look.rounded(0xCC000000.toInt(), Look.dp(context, 24).toFloat(), Look.dp(context, 1), Look.color(context, R.color.eutubephone_amber)); visibility = View.GONE }
        stage.addView(skipPart, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.END).apply { setMargins(0, 0, Look.dp(this@PhonePlayerActivity, 12), Look.dp(this@PhonePlayerActivity, 56)) })
        said = flash(Gravity.CENTER_HORIZONTAL).apply { (layoutParams as FrameLayout.LayoutParams).gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL; (layoutParams as FrameLayout.LayoutParams).topMargin = Look.dp(context, 12); setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 14f) }
        stage.addView(said)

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
        // What else can be done with it (drawActs): a row that scrolls sideways, filled for each video.
        acts = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        actsBox = android.widget.HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(acts) }
        words.addView(actsBox, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = Look.dp(this@PhonePlayerActivity, 14) })
        upNext = Look.text(this, 14f, R.color.eutubephone_text_muted, lines = 2).apply {
            minHeight = Look.dp(context, 48); gravity = Gravity.CENTER_VERTICAL
            background = android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(Look.color(context, R.color.eutubephone_overlay)), null, Look.rounded(-1, Look.dp(context, 8).toFloat()))
            setOnClickListener { goNext() }
            visibility = View.GONE
        }
        words.addView(upNext, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = Look.dp(this@PhonePlayerActivity, 8) })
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
        controls.show(ui.controls && !inPip)        // a small window has the system's own controls, from the session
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
        if (::watched.isInitialized) { drawAround(); keepPipTold() }
    }

    // ── the small window (picture-in-picture) ──
    @android.annotation.TargetApi(26)
    private fun pipParams(byItself: Boolean): android.app.PictureInPictureParams {
        val (w, h) = Away.shape(videoWidth, videoHeight)
        val params = android.app.PictureInPictureParams.Builder().setAspectRatio(android.util.Rational(w, h))
        // Android 12 and later shrink it themselves on the way home, when told beforehand that they may.
        if (android.os.Build.VERSION.SDK_INT >= 31) params.setAutoEnterEnabled(byItself)
        return params.build()
    }

    private fun shrinksNow(): Boolean = Away.shrinks(model.ui.offersPause, settings.pictureInPicture, pipOffered)

    /** The system is told the window's shape, and whether leaving shrinks, whenever either changed. */
    private fun keepPipTold() {
        if (!pipOffered) return
        val says = listOf<Any>(shrinksNow(), videoWidth, videoHeight)
        if (says == pipSaid) return
        pipSaid = says
        try { setPictureInPictureParams(pipParams(shrinksNow())) } catch (e: Exception) { }
    }

    /** Home, or another app chosen, while a video plays. Opening a screen of our own is not this (Look.go). */
    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (!::model.isInitialized || inPip || !shrinksNow()) return
        try { enterPictureInPictureMode(pipParams(true)) } catch (e: Exception) { }
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        inPip = isInPictureInPictureMode
        if (!::model.isInitialized) return
        if (!inPip) {
            // Its ✕ (the screen is already gone): a stop, whatever the background setting. Otherwise back to the whole screen, or about to be closed.
            if (stopped) { away = false; clock.removeCallbacks(tick); resumeOnStart = false; playback.pause(); keepPlace(); watched.writeNow(); publish() }
            else pipClosed = true
        }
        arrange(newConfig)
        draw(model.ui)
    }

    override fun onResume() {
        super.onResume()
        pipClosed = false
        if (::acts.isInitialized && ::playback.isInitialized) drawActs()      // back from the channel or Your sources: "Following" as it now is
    }

    // ── the choosers: one button, one sheet, each line leading to its own ──
    // ── where the captions stand: three places, kept across videos and starts (SubtitlePlace, the TV's rules) ──
    private val captionsKept by lazy { com.eumeter.eutube.subtitles.SubtitleKept(this) }
    private fun captionsLift(kept: SubtitlePlace.Kept = captionsKept.read()) = SubtitlePlace.lift(kept.phone, kept.yours, SubtitlePlace.PHONE_BOTTOM)
    private fun captionsPlaceName(stop: SubtitlePlace.Stop) = when (stop) {
        SubtitlePlace.Stop.TOP -> R.string.eutubephone_captions_top
        SubtitlePlace.Stop.BOTTOM -> R.string.eutubephone_captions_bottom
        SubtitlePlace.Stop.YOURS -> R.string.eutubephone_captions_yours
    }

    /** The second row: the captions dragged (or moved by the arrows) and seen moving; where they are kept is the third place. */
    private fun moveCaptions() {
        com.eumeter.eutube.subtitles.SubtitleMove.show(this, captions, captionsLift(), getString(R.string.eutubephone_captions_move), getString(R.string.eutubephone_captions_sample),
            { captions.setBottomPaddingFraction(it) }) { place ->
            val kept = captionsKept.read().moved(place, onPhone = true)
            captionsKept.write(kept)
            captions.setBottomPaddingFraction(captionsLift(kept))
            android.widget.Toast.makeText(this, getString(R.string.eutubephone_captions_moved, getString(R.string.eutubephone_captions_yours)), android.widget.Toast.LENGTH_SHORT).show()
        }
    }

    private fun showSettings() {
        model.showControls()
        val rows = ArrayList<Sheet.Row>()
        val qualities = Choices.tracks(playback.tracks(PhonePlayback.Kind.VIDEO), getString(R.string.eutubephone_sound_only))
        val languages = Choices.tracks(playback.tracks(PhonePlayback.Kind.CAPTIONS), getString(R.string.eutubephone_off))
        rows += Sheet.Row(getString(R.string.eutubephone_quality), Choices.chosenLabel(qualities)) { choose(R.string.eutubephone_quality, qualities) { playback.choose(PhonePlayback.Kind.VIDEO, it) } }
        rows += Sheet.Row(getString(R.string.eutubephone_speed), Choices.speedLabel(playback.speed)) {
            choose(R.string.eutubephone_speed, Choices.speeds(watched.speedSteps(), playback.speed)) { hundredths ->
                val speed = hundredths / 100f
                speedChosenHere = true
                playback.setSpeed(speed)
                watched.speedChosen(channelId, speed)
                publish()
            }
        }
        rows += Sheet.Row(getString(R.string.eutubephone_captions), Choices.chosenLabel(languages)) { choose(R.string.eutubephone_captions, languages) { playback.choose(PhonePlayback.Kind.CAPTIONS, it) } }
        // Right under it: the captions out of the way of words the video shows itself (Jim, 2026-12-14). Three places, always
        // (Jim, 2026-12-23): Top, Bottom, Where you set them; one tap goes to the next, at once, and it is kept. The row after
        // it moves the third. The rules are the TV buttons' (SubtitlePlace).
        rows += Sheet.Row(getString(R.string.eutubephone_captions_place), getString(captionsPlaceName(captionsKept.read().phone))) {
            val kept = captionsKept.read().let { it.copy(phone = SubtitlePlace.after(it.phone)) }
            captionsKept.write(kept)
            captions.setBottomPaddingFraction(captionsLift(kept))
            val words = if (kept.phone == SubtitlePlace.Stop.YOURS && !SubtitlePlace.isSet(kept.yours)) getString(R.string.eutubephone_captions_yours_unset)
                else getString(R.string.eutubephone_captions_moved, getString(captionsPlaceName(kept.phone)))
            android.widget.Toast.makeText(this, words, android.widget.Toast.LENGTH_SHORT).show()
        }
        rows += Sheet.Row(getString(R.string.eutubephone_captions_move)) { moveCaptions() }
        if (!card.fromSource) {
            val mode = watched.endMode
            rows += Sheet.Row(getString(R.string.eutubephone_at_end), endName(mode)) {
                val modes = if (mode in EndMode.OFFERED) EndMode.OFFERED else EndMode.OFFERED + mode
                choose(R.string.eutubephone_at_end, modes.map { Choice(it.code, endName(it), it == mode) }) { watched.endMode = EndMode.of(it) }
            }
            rows += Sheet.Row(getString(R.string.eutubephone_segments), getString(if (watched.blocking) R.string.eutubephone_on else R.string.eutubephone_off)) {
                watched.blocking = !watched.blocking
                if (watched.blocking && loaded) playback.askSegments(watched.blockedCategories())
                else { playback.dropSegments(); watch = null; marks.set(emptyList()); skipTo = 0; skipPart.show(false) }
            }
        }
        // Leaving the player: the small window, the sound going on behind. Chosen here once, kept (the same switches are in Settings).
        if (pipOffered) rows += Sheet.Row(getString(R.string.eutubephone_set_pip), getString(if (settings.pictureInPicture) R.string.eutubephone_on else R.string.eutubephone_off)) { settings.pictureInPicture = !settings.pictureInPicture; keepPipTold() }
        rows += Sheet.Row(getString(R.string.eutubephone_set_background), getString(if (settings.backgroundSound) R.string.eutubephone_on else R.string.eutubephone_off)) {
            settings.backgroundSound = !settings.backgroundSound
            if (!settings.backgroundSound) PlayService.stop(this) else if (model.ui.offersPause) PlayService.start(this)
        }
        rows += Sheet.Row(getString(R.string.eutubephone_all_settings)) { Look.go(this, Intent(this, PhoneSettingsActivity::class.java)) }
        Sheet.show(this, getString(R.string.eutubephone_playback_settings), rows)
    }

    private fun choose(title: Int, choices: List<Choice>, onChosen: (key: Int) -> Unit) {
        if (choices.isEmpty()) { android.widget.Toast.makeText(this, R.string.eutubephone_nothing_to_choose, android.widget.Toast.LENGTH_SHORT).show(); return }
        Sheet.show(this, getString(title), choices.map { choice -> Sheet.Row(choice.label, chosen = choice.chosen) { onChosen(choice.key) } })
    }

    private fun endName(mode: EndMode): String = getString(when (mode) {
        EndMode.ALL -> R.string.eutubephone_end_all
        EndMode.ONE -> R.string.eutubephone_end_one
        EndMode.PAUSE -> R.string.eutubephone_end_pause
        EndMode.CLOSE -> R.string.eutubephone_end_close
        EndMode.SHUFFLE -> R.string.eutubephone_end_shuffle
        EndMode.LIST -> R.string.eutubephone_end_list
        EndMode.REVERSE_LIST -> R.string.eutubephone_end_reverse_list
    })

    /** Four times a second while the screen is up: SponsorBlock's parts, the place kept now and then. */
    private fun watchOver() {
        val now = SystemClock.elapsedRealtime()
        val ui = model.ui
        val move = watch?.takeIf { loaded && ui.scrubMs == null }?.at(playback.positionMs, playback.durationMs, playback.speed, ui.phase == Phase.PLAYING) ?: SegmentMove.None
        when (move) {
            is SegmentMove.Skip -> {
                playback.seekTo(move.toMs)
                if (move.say) { said.text = getString(R.string.eutubephone_skipped_segment, watched.name(move.category)); saidUntil = now + 2_500 }
            }
            is SegmentMove.Offer -> { skipTo = move.toMs; skipPart.text = getString(R.string.eutubephone_skip_segment, watched.name(move.category)) }
            SegmentMove.None -> Unit
        }
        if (move !is SegmentMove.Offer) skipTo = 0
        skipPart.show(skipTo > 0 && !onTv && !inPip)
        said.show(now < saidUntil)
        if (keepClock.due(ui.phase == Phase.PLAYING)) keepPlace()
    }

    // ── upright and turned ──
    private fun arrange(config: Configuration) {
        val wide = onTv || inPip || config.orientation == Configuration.ORIENTATION_LANDSCAPE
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
    override fun playing() {
        model.onPlaying()
        // Started while the screen is up, so the system lets it start; it then holds the app when the screen goes.
        if (!onTv && settings.backgroundSound) PlayService.start(this)
    }
    override fun paused() { model.onPaused(); keepPlace() }
    override fun buffering() = model.onBuffering()

    /** The end: SmartTube's "when it ends" setting decides (core/UpNext). */
    override fun ended() {
        model.onEnded()
        keepPlace()
        // Behind the screen the next video is fetched only when the person said it may be (core/Away).
        if (card.fromSource || !Away.followsEnd(visible, away, settings.nextInBackground)) return
        when (val then = UpNext.atEnd(watched.endMode, Watched.trail.next(), nextUp, watched.queueKeepsMode)) {
            AtEnd.Replay -> { playback.seekTo(0); playback.play() }
            AtEnd.Close -> finish()
            is AtEnd.Play -> load(then.card, then.fromQueue)
            AtEnd.Stay -> Unit
        }
    }

    /** The stream is open: go on where this video was left, at the speed SmartTube's settings say, and ask for SponsorBlock's parts if they are on. */
    override fun loaded() {
        loaded = true
        keepClock.kept()
        if (card.fromSource) return
        val kept = watched.place(card.videoId)
        Resume.startAt(kept, playback.live, watched.remembersShort)?.let { playback.seekTo(it) }
        if (!speedChosenHere) playback.setSpeed(Resume.startSpeed(kept, watched.speedPerVideo, watched.rememberedSpeed(channelId), playback.live))
        if (watched.blocking && !watched.channelExcluded(channelId)) playback.askSegments(watched.blockedCategories())
        publish()
    }

    override fun details(next: Card?, channelId: String?) {
        nextUp = next
        this.channelId = channelId
        playback.captionsFor(channelId)
        // Their speed kept per channel, and channels they left out of SponsorBlock, are only known now.
        if (loaded && !speedChosenHere) playback.setSpeed(Resume.startSpeed(watched.place(card.videoId), watched.speedPerVideo, watched.rememberedSpeed(channelId), playback.live))
        if (watched.channelExcluded(channelId)) { playback.dropSegments(); watch = null; marks.set(emptyList()) }
        drawActs()
        drawAround()
    }

    override fun segments(segments: List<Segment>) {
        if (!watched.blocking || watched.channelExcluded(channelId)) return
        val found = SegmentWatch(segments, watched::act, watched.ignoredMs, watched.skipOnce)
        watch = found.takeIf { !it.isEmpty }
        marks.set(found.marks(playback.durationMs) { watched.marked(it) }.map { MarksView.Mark(it.start, it.end, watched.colour(it.category)) })
    }
    override fun failed(message: String) = model.onFailed(message)
    override fun steppedDown(from: String?, to: String) {
        loaded = false
        val text = if (from != null) getString(R.string.eutubephone_stepped_down, from, to) else getString(R.string.eutubephone_stepped_down_plain, to)
        android.widget.Toast.makeText(this, text, android.widget.Toast.LENGTH_LONG).show()
    }
    override fun videoSize(width: Int, height: Int) {
        if (width <= 0 || height <= 0) return
        videoWidth = width; videoHeight = height
        arrange(resources.configuration)
    }
    override fun about(title: String?, author: String?, description: String?) {
        if (!title.isNullOrBlank()) { this.title.text = title; if (card.title.isBlank()) card = card.copy(title = title) }
        if (!author.isNullOrBlank()) { this.author.text = author; channelName = author; if (card.subtitle.isBlank()) card = card.copy(subtitle = author) }
        if (!description.isNullOrBlank()) this.description.text = description
    }

    // ── coming and going. Off screen it pauses, unless the person turned background sound on (core/Away). ──
    override fun onStart() {
        super.onStart()
        if (!::model.isInitialized) return
        stopped = false; away = false
        clock.removeCallbacks(tick)
        clock.post(tick)
        visible = true
        publish()
        if (resumeOnStart) { resumeOnStart = false; playback.play() }
    }

    override fun onStop() {
        if (::model.isInitialized) {
            stopped = true
            val playing = model.ui.offersPause
            if (!onTv && Away.keepsSound(playing, settings.backgroundSound, pipClosed)) {
                // The sound goes on: the clock keeps running (marked parts, the place kept), the session stays, the service holds the app.
                away = true
                PlayService.start(this)
            } else {
                clock.removeCallbacks(tick)
                resumeOnStart = playing && !pipClosed
                playback.pause()
            }
            pipClosed = false
            // Leaving: the place is kept and written at once; the session stands down unless the sound goes on.
            keepPlace()
            watched.writeNow()
            visible = false
            publish()
        }
        super.onStop()
    }

    // ── for the TV's carrier (tv/TvCarrier): this player told what a paired remote asked, and asked what it plays ──
    fun remotePlay(play: Boolean) { if (::model.isInitialized && play != model.ui.offersPause) model.playPause() }
    fun remoteSeek(positionMs: Long) { if (::model.isInitialized && model.ui.canSeek) playback.seekTo(positionMs.coerceIn(0, model.ui.durationMs)) }
    fun remoteUi(): PlayerUi = model.ui
    fun remoteCard(): Card = card
    // ── for the playback notification (data/PlayService) ──
    fun remoteNext() { if (::model.isInitialized) goNext() }
    fun remotePrevious() { if (::model.isInitialized) goPrevious() }
    fun remoteHasNext(): Boolean = ::watched.isInitialized && hasNext
    fun sessionToken(): android.media.session.MediaSession.Token? = session?.token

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
        // The notification goes with the last player; a player that stopped for a newer one leaves the newer one's alone.
        if (showing === this) { showing = null; PlayService.stop(this) }
        if (hearsNoisy) { hearsNoisy = false; try { unregisterReceiver(noisy) } catch (e: Exception) { } }
        if (::playback.isInitialized) { keepPlace(); playback.release() }
        session?.release(); session = null
        super.onDestroy()
    }

    companion object {
        /** The player now, if any: on screen, a small window, or its sound going on behind (main thread only). */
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
        private const val EXTRA_THUMBNAIL = "eutube.thumbnail"
        private const val EXTRA_CHANNEL = "eutube.channelId"
        private const val EXTRA_AUTHOR = "eutube.author"

        fun intent(context: Context, card: Card): Intent = Intent(context, PhonePlayerActivity::class.java)
            .putExtra(EXTRA_ID, card.videoId).putExtra(EXTRA_TITLE, card.title).putExtra(EXTRA_SUBTITLE, card.subtitle)
            .putExtra(EXTRA_URL, card.mediaUrl).putExtra(EXTRA_LINK, card.link).putExtra(EXTRA_DESCRIPTION, card.description.take(4000)).putExtra(EXTRA_FROM_SOURCE, card.fromSource).putExtra(EXTRA_THUMBNAIL, card.thumbnail)
            .putExtra(EXTRA_CHANNEL, card.channelId).putExtra(EXTRA_AUTHOR, card.author)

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

/** Thin coloured stretches along the seek bar: the parts of the video SponsorBlock marks. It takes no touch. */
internal class MarksView(context: Context) : View(context) {
    class Mark(val start: Float, val end: Float, val colour: Int)

    private var marks: List<Mark> = emptyList()
    private val paint = android.graphics.Paint()

    fun set(next: List<Mark>) { marks = next.filter { it.colour != 0 }; invalidate() }

    override fun onDraw(canvas: android.graphics.Canvas) {
        val w = width.toFloat()
        for (mark in marks) {
            paint.color = mark.colour
            canvas.drawRect(w * mark.start, 0f, maxOf(w * mark.end, w * mark.start + 2f), height.toFloat(), paint)
        }
    }
}
