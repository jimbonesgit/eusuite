package com.eumeter.eutube.phone.data

import android.content.Context
import android.view.SurfaceView
import com.eumeter.eutube.phone.core.Cancel
import com.eumeter.eutube.phone.core.CaptionLines
import com.eumeter.eutube.phone.core.Card
import com.eumeter.eutube.phone.core.Engine
import com.eumeter.eutube.phone.core.Segment
import com.eumeter.eutube.phone.core.StepDown
import com.eumeter.eutube.phone.core.Track
import com.google.android.exoplayer2.text.Cue
import com.google.android.exoplayer2.text.TextOutput
import com.google.android.exoplayer2.ui.SubtitleView
import com.liskovsoft.smartyoutubetv2.common.prefs.PlayerData
import com.google.android.exoplayer2.SimpleExoPlayer
import com.google.android.exoplayer2.trackselection.AdaptiveTrackSelection
import com.google.android.exoplayer2.video.VideoListener
import com.liskovsoft.mediaserviceinterfaces.data.MediaItemFormatInfo
import com.liskovsoft.mediaserviceinterfaces.data.MediaItemMetadata
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.listener.PlayerEventListener
import com.liskovsoft.smartyoutubetv2.common.exoplayer.controller.ExoPlayerController
import com.liskovsoft.smartyoutubetv2.common.exoplayer.other.ExoPlayerInitializer
import com.liskovsoft.smartyoutubetv2.common.exoplayer.selector.ExoFormatItem
import com.liskovsoft.smartyoutubetv2.common.exoplayer.selector.FormatItem
import com.liskovsoft.smartyoutubetv2.common.exoplayer.versions.renderer.CustomOverridesRenderersFactory
import com.liskovsoft.smartyoutubetv2.common.exoplayer.versions.selector.RestoreTrackSelector
import com.liskovsoft.youtubeapi.service.YouTubeServiceManager

/**
 * SmartTube's player engine, driven for the phone screen: the same ExoPlayerInitializer,
 * ExoPlayerController, track selector and renderers their TV player builds (PlaybackFragment
 * .createPlayer), and the same order of choosing a stream as their VideoLoaderController. None of
 * their classes is changed.
 *
 * STAGE 2, first half (eutube/docs/phone.md §5): beside playing, it lists and sets the engine's
 * qualities, sound tracks and captions and its speed, restores the formats their settings
 * remember, asks their service what plays next and which parts SponsorBlock marks, and shows
 * captions. The rules of what to do with all that are core/Watching and core/Segments; the stores
 * are theirs (data/Watched). It still does not run their controller chain (it is welded to their
 * presenter and its TV dialogs), so of their recovery when a stream fails it has only its own
 * copy of one part: a video decoder that gives up is answered by opening the video again a rung
 * lower (core/StepDown), where their ErrorFixerController drops to 1080p AVC.
 */
class PhonePlayback(context: Context, private val surface: SurfaceView, private val captions: SubtitleView?, private val listener: Listener, private val cannotPlay: String) : Engine {
    interface Listener {
        fun playing()
        fun paused()
        fun buffering()
        fun ended()
        fun failed(message: String)
        fun videoSize(width: Int, height: Int)
        /** What the stream says about itself; any may be null. */
        fun about(title: String?, author: String?, description: String?)
        /** The stream is open: its length and its tracks are known. */
        fun loaded()
        /** What their service says of the video: what YouTube plays next (null: nothing), whose it is. */
        fun details(next: Card?, channelId: String?)
        /** The parts SponsorBlock marks, in the categories asked for. */
        fun segments(segments: List<Segment>)
        /** The phone's decoder gave up on [from] ("2160p60"; null: not known); the video is being opened again at [to]. */
        fun steppedDown(from: String?, to: String)
    }

    enum class Kind { VIDEO, AUDIO, CAPTIONS }

    private val app = context.applicationContext
    private var initializer: ExoPlayerInitializer? = null
    private var controller: ExoPlayerController? = null
    private var player: SimpleExoPlayer? = null
    private var asking: Cancel = Cancel.NONE
    private var askingDetails: Cancel = Cancel.NONE
    private var askingSegments: Cancel = Cancel.NONE
    private val listed = HashMap<Kind, List<FormatItem>>()
    private val lines = CaptionLines()
    private var opened: Card? = null
    private var openedUrl: Pair<String, String?>? = null
    /** Where the video was when its decoder gave up, to go on from once it is open again; -1 = nowhere. */
    private var goOnAt = -1L

    /** SmartTube's own record of what is playing: what their stores are keyed by. Null before anything was opened. */
    var video: Video? = null
        private set
    var live = false
        private set

    fun open(card: Card) {
        val videoId = card.videoId
        opened = card; openedUrl = null
        goOnAt = -1     // a place kept for another video's step-down is not this one's
        prepare(Watched.video(card))
        asking = SmartTubeData.ask(
            YouTubeServiceManager.instance().mediaItemService.getFormatInfoObserve(videoId),
            { info -> start(info) },
            { error -> com.eumeter.eutube.errors.ErrorStore.note(app, "The video could not be loaded (phone player)", error); listener.failed(SmartTubeData.say(error)) },
            { })
        // The video's details, as their SuggestionsController asks them for every video opened: what plays next, whose it is.
        askingDetails = SmartTubeData.ask(
            YouTubeServiceManager.instance().mediaItemService.getMetadataObserve(videoId),
            { data ->
                if (data != null && video?.videoId == videoId) {
                    video?.sync(data)
                    listener.about(data.title, data.author, data.description)
                    val next = data.nextVideo?.takeIf { !it.videoId.isNullOrEmpty() && it.videoId != videoId }
                    listener.details(next?.let { Card(videoId = it.videoId, title = it.title.orEmpty(), subtitle = (it.author ?: it.secondTitle?.toString()).orEmpty(), thumbnail = it.cardImageUrl) }, data.channelId)
                }
            },
            { }, { })
    }

    /**
     * SponsorBlock's marks for what is playing, through SmartTube's own client of it and only in
     * the categories its settings have on. Asked by the screen when their SponsorBlock switch is
     * on; no answer, or none marked, is silence.
     */
    fun askSegments(categories: Set<String>) {
        val videoId = video?.videoId ?: return
        askingSegments.cancel(); askingSegments = Cancel.NONE
        if (live || categories.isEmpty()) return
        askingSegments = SmartTubeData.ask(
            YouTubeServiceManager.instance().mediaItemService.getSponsorSegmentsObserve(videoId, categories),
            { found -> if (video?.videoId == videoId) listener.segments(found.orEmpty().filterNotNull().map { Segment(it.startMs, it.endMs, it.category.orEmpty()) }) },
            { }, { })
    }

    fun dropSegments() { askingSegments.cancel(); askingSegments = Cancel.NONE }

    /**
     * An address that plays as it is (a thing from one of the person's own sources): a file, or
     * an HLS or DASH list, told apart by the address's ending as SmartTube's source factory does
     * for its own plain addresses. Nothing is asked of YouTube.
     */
    fun openUrl(url: String, title: String?) {
        val controller = prepare(Video().also { it.title = title })
        opened = null; openedUrl = url to title
        goOnAt = -1
        live = false
        controller.openUrlList(listOf(url))
        controller.setPlayWhenReady(true)
    }

    private fun prepare(video: Video): ExoPlayerController {
        release()
        this.video = video
        live = false
        lines.reset()
        SmartTubeData.boot(app)
        val initializer = ExoPlayerInitializer(app).also { this.initializer = it }
        val controller = ExoPlayerController(app, events).also { this.controller = it }
        val selector = RestoreTrackSelector(AdaptiveTrackSelection.Factory())
        controller.setTrackSelector(selector)
        val player = initializer.createPlayer(app, CustomOverridesRenderersFactory(app), selector).also { this.player = it }
        controller.setPlayer(player)
        controller.setVideo(video)
        player.addVideoListener(object : VideoListener {
            override fun onVideoSizeChanged(width: Int, height: Int, unappliedRotationDegrees: Int, pixelWidthHeightRatio: Float) {
                listener.videoSize((width * pixelWidthHeightRatio).toInt(), height)
            }
        })
        player.setVideoSurfaceView(surface)
        captions?.let { view ->
            // The phone's own caption style and size (Android's accessibility settings), at the picture's scale; no styles from the stream.
            view.setApplyEmbeddedStyles(false)
            view.setUserDefaultStyle()
            view.setUserDefaultTextSize()
            view.setCues(emptyList())
            player.textComponent?.addTextOutput(TextOutput { cues ->
                // A cue that is a picture goes as it came; text goes through their mending of repeated lines (core/CaptionLines).
                // Either way past the sample line shown while the captions are moved and none is on screen (SubtitleSample).
                if (cues.any { it.text == null }) view.setCues(com.eumeter.eutube.subtitles.SubtitleSample.or(view, cues))
                else view.setCues(com.eumeter.eutube.subtitles.SubtitleSample.or(view, lines.clean(cues.map { it.text.toString() }).filter { it.isNotBlank() }.map { Cue(it) }))
            })
        }
        return controller
    }

    /** The order of SmartTube's VideoLoaderController.processFormatInfo, without its settings-driven exceptions. */
    private fun start(info: MediaItemFormatInfo?) {
        val controller = controller ?: return
        if (info != null) { video?.sync(info); live = info.isLive }
        when {
            info == null -> return listener.failed(cannotPlay)
            info.isUnplayable -> return listener.failed(info.playabilityReason?.takeIf { it.isNotBlank() } ?: cannotPlay)
            info.containsDashFormats() -> controller.openDash(info)
            info.containsSabrFormats() -> controller.openSabr(info)
            info.isLive && info.containsDashUrl() -> controller.openDashUrl(info.dashManifestUrl)
            info.isLive && info.containsHlsUrl() -> controller.openHlsUrl(info.hlsManifestUrl)
            info.containsUrlFormats() -> controller.openUrlList(info.createUrlList())
            else -> return listener.failed(info.playabilityReason?.takeIf { it.isNotBlank() } ?: cannotPlay)
        }
        listener.about(info.title, info.author, info.description)
        controller.setPlayWhenReady(true)
    }

    override fun play() { controller?.setPlayWhenReady(true) }
    override fun pause() { controller?.setPlayWhenReady(false) }
    override fun seekTo(positionMs: Long) { controller?.setPositionMs(positionMs) }
    override val positionMs: Long get() = controller?.positionMs ?: -1
    override val durationMs: Long get() = controller?.durationMs ?: -1
    override val bufferedMs: Long get() = player?.bufferedPosition ?: -1

    // ── speed, and the tracks: quality, sound, captions ──
    val speed: Float get() = controller?.speed?.takeIf { it > 0f } ?: 1f
    fun setSpeed(speed: Float) { controller?.setSpeed(speed) }

    /** The engine's own list, with their titles. It is kept, so [choose] means the entry that was shown. */
    fun tracks(kind: Kind): List<Track> {
        val controller = controller ?: return emptyList()
        val formats = try {
            when (kind) { Kind.VIDEO -> controller.videoFormats; Kind.AUDIO -> controller.audioFormats; Kind.CAPTIONS -> controller.subtitleFormats }.orEmpty().filterNotNull()
        } catch (e: RuntimeException) { emptyList() }       // their selector is not ready before a stream is open
        listed[kind] = formats
        return formats.map { Track(it.title?.toString(), it.isDefault, it.isSelected) }
    }

    /** Chosen by the person: set now and remembered where SmartTube remembers it (their HQDialogController.persistFormat). */
    fun choose(kind: Kind, index: Int) {
        val format = listed[kind]?.getOrNull(index) ?: return
        controller?.selectFormat(format)
        val settings = PlayerData.instance(app)
        if (kind == Kind.VIDEO) ceiling = null      // the person asked for this picture: it is tried as asked
        if (kind == Kind.VIDEO && settings.getFormat(FormatItem.TYPE_VIDEO)?.isPreset == true) settings.tempVideoFormat = format else settings.setFormat(format)
        if (kind == Kind.CAPTIONS) { lines.reset(); captions?.let { it.setCues(com.eumeter.eutube.subtitles.SubtitleSample.or(it, emptyList())) } }
    }

    /** Their "captions only on channels where I turned them on" (VideoStateController.restoreSubtitleFormat), once the channel is known. */
    fun captionsFor(channelId: String?) {
        val settings = PlayerData.instance(app)
        if (!settings.isSubtitlesPerChannelEnabled) return
        controller?.selectFormat(if (settings.isSubtitlesPerChannelEnabled(channelId)) settings.lastSubtitleFormat else FormatItem.SUBTITLE_NONE)
    }

    /**
     * The video decoder gave up: the same video again, one rung under what failed, from where it
     * was. False when there is no rung left, or nothing to open again; the failure is then shown.
     */
    private fun stepDown(said: String): Boolean {
        val failed = StepDown.read(said) ?: rung(player?.videoFormat?.let { ExoFormatItem.from(it) }) ?: ceiling
        // No rung left: the trouble is not the picture's size. The hold is lifted, so the next video is asked as set.
        val next = StepDown.after(failed) ?: run { ceiling = null; return false }
        val at = positionMs.takeIf { it > 0 } ?: goOnAt
        val card = opened; val url = openedUrl
        if (card == null && url == null) return false
        ceiling = next
        listener.steppedDown(failed?.label, next.label)
        // Not from inside the engine's own report of the failure: the engine is taken down by opening again.
        android.os.Handler(android.os.Looper.getMainLooper()).post {
            if (opened !== card || openedUrl !== url) return@post       // the person has moved on meanwhile
            if (card != null) open(card) else openUrl(url!!.first, url.second)
            goOnAt = at
        }
        return true
    }

    private fun rung(format: FormatItem?): StepDown.Rung? {
        val height = format?.height ?: return null
        if (height <= 0) return null
        val fps = Math.round(format.frameRate).takeIf { it > 0 } ?: 30
        return StepDown.Rung(height, fps, format.track?.format?.codecs?.startsWith("avc") == true)
    }

    fun release() {
        asking.cancel(); asking = Cancel.NONE
        askingDetails.cancel(); askingDetails = Cancel.NONE
        askingSegments.cancel(); askingSegments = Cancel.NONE
        listed.clear()
        player?.clearVideoSurfaceView(surface)
        initializer?.release(); initializer = null
        controller?.release(); controller = null
        player = null
    }

    /** Their engine reports through the interface their PlaybackPresenter implements; here only the engine's part is heard. */
    private val events = object : PlayerEventListener {
        override fun onPlay() = listener.playing()
        override fun onPause() = listener.paused()
        override fun onPlayEnd() = listener.ended()
        override fun onBuffering() = listener.buffering()
        override fun onEngineError(type: Int, rendererIndex: Int, error: Throwable?) {
            com.eumeter.eutube.errors.ErrorStore.note(app, com.eumeter.eutube.errors.ErrorStore.kind(type, rendererIndex) + ", phone player", error)   // kept to be read: Settings, Kept on this phone
            val said = SmartTubeData.say(error)
            if ((type == PlayerEventListener.ERROR_TYPE_RENDERER && rendererIndex == PlayerEventListener.RENDERER_INDEX_VIDEO) || StepDown.isDecoder(said)) {
                if (stepDown(said)) return
            }
            listener.failed(said)
        }
        override fun onSeekEnd() {}
        override fun onSeekPositionChanged(positionMs: Long) {}
        override fun onSpeedChanged(speed: Float) {}
        /** Their VideoStateController.restoreFormats: the remembered quality, sound and captions, before the stream loads. */
        override fun onSourceChanged(item: Video?) {
            val settings = PlayerData.instance(app)
            val wanted = settings.tempVideoFormat ?: settings.getFormat(FormatItem.TYPE_VIDEO)
            // A phone whose decoder gave up on a picture is not sent back to it by the next video.
            val held = StepDown.held(rung(wanted), ceiling)
            controller?.selectFormat(if (held != null) ExoFormatItem.fromVideoSpec(held.spec, false) else wanted)
            controller?.selectFormat(settings.getFormat(FormatItem.TYPE_AUDIO))
            controller?.selectFormat(settings.getFormat(FormatItem.TYPE_SUBTITLE))
        }
        override fun onVideoLoaded(item: Video?) {
            listener.loaded()
            val at = goOnAt; goOnAt = -1
            if (at > 0 && !live) controller?.setPositionMs(at)
        }
        override fun onEngineInitialized() {}
        override fun onEngineReleased() {}
        override fun onTrackChanged(track: FormatItem?) {}
        override fun onTrackSelected(track: FormatItem?) {}
        override fun onSuggestionItemClicked(item: Video?) {}
        override fun onSuggestionItemLongClicked(item: Video?) {}
        override fun onScrollEnd(item: Video?) {}
        override fun onPreviousClicked(): Boolean = false
        override fun onNextClicked(): Boolean = false
        override fun onPlayClicked() {}
        override fun onPauseClicked() {}
        override fun onKeyDown(keyCode: Int): Boolean = false
        override fun onButtonClicked(buttonId: Int, buttonState: Int) {}
        override fun onButtonLongClicked(buttonId: Int, buttonState: Int) {}
        override fun onControlsShown(shown: Boolean) {}
        override fun onViewCreated() {}
        override fun onViewDestroyed() {}
        override fun onViewPaused() {}
        override fun onViewResumed() {}
        override fun onTickle() {}
        override fun onNewVideo(item: Video?) {}
        override fun onMetadata(metadata: MediaItemMetadata?) {}
        override fun onInit() {}
        override fun onFinish() {}
    }

    companion object {
        /**
         * The rung this phone's decoder last had to be brought down to, kept while the app runs:
         * later videos start no higher, until the person picks a picture themselves. Not written
         * anywhere, so a decoder that was only busy is asked again the next time the app starts.
         */
        @Volatile private var ceiling: StepDown.Rung? = null
    }
}
