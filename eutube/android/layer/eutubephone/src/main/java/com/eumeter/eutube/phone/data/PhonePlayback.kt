package com.eumeter.eutube.phone.data

import android.content.Context
import android.view.SurfaceView
import com.eumeter.eutube.phone.core.Cancel
import com.eumeter.eutube.phone.core.Engine
import com.google.android.exoplayer2.SimpleExoPlayer
import com.google.android.exoplayer2.trackselection.AdaptiveTrackSelection
import com.google.android.exoplayer2.video.VideoListener
import com.liskovsoft.mediaserviceinterfaces.data.MediaItemFormatInfo
import com.liskovsoft.mediaserviceinterfaces.data.MediaItemMetadata
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.listener.PlayerEventListener
import com.liskovsoft.smartyoutubetv2.common.exoplayer.controller.ExoPlayerController
import com.liskovsoft.smartyoutubetv2.common.exoplayer.other.ExoPlayerInitializer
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
 * STAGE 1: it plays. It does not yet run their controllers, so there is no SponsorBlock, no
 * history or resume, no quality menu, no next video, and none of their recovery when a stream
 * fails (eutube/docs/phone.md, stage 2: the phone player becomes their PlaybackView).
 */
class PhonePlayback(context: Context, private val surface: SurfaceView, private val listener: Listener, private val cannotPlay: String) : Engine {
    interface Listener {
        fun playing()
        fun paused()
        fun buffering()
        fun ended()
        fun failed(message: String)
        fun videoSize(width: Int, height: Int)
        /** What the stream says about itself; any may be null. */
        fun about(title: String?, author: String?, description: String?)
    }

    private val app = context.applicationContext
    private var initializer: ExoPlayerInitializer? = null
    private var controller: ExoPlayerController? = null
    private var player: SimpleExoPlayer? = null
    private var asking: Cancel = Cancel.NONE

    fun open(videoId: String, title: String?) {
        prepare(Video.from(videoId).also { it.title = title })
        asking = SmartTubeData.ask(
            YouTubeServiceManager.instance().mediaItemService.getFormatInfoObserve(videoId),
            { info -> start(info) },
            { error -> listener.failed(SmartTubeData.say(error)) },
            { })
    }

    /**
     * An address that plays as it is (a thing from one of the person's own sources): a file, or
     * an HLS or DASH list, told apart by the address's ending as SmartTube's source factory does
     * for its own plain addresses. Nothing is asked of YouTube.
     */
    fun openUrl(url: String, title: String?) {
        val controller = prepare(Video().also { it.title = title })
        controller.openUrlList(listOf(url))
        controller.setPlayWhenReady(true)
    }

    private fun prepare(video: Video): ExoPlayerController {
        release()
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
        return controller
    }

    /** The order of SmartTube's VideoLoaderController.processFormatInfo, without its settings-driven exceptions. */
    private fun start(info: MediaItemFormatInfo?) {
        val controller = controller ?: return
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

    fun release() {
        asking.cancel(); asking = Cancel.NONE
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
        override fun onEngineError(type: Int, rendererIndex: Int, error: Throwable?) = listener.failed(SmartTubeData.say(error))
        override fun onSeekEnd() {}
        override fun onSeekPositionChanged(positionMs: Long) {}
        override fun onSpeedChanged(speed: Float) {}
        override fun onSourceChanged(item: Video?) {}
        override fun onVideoLoaded(item: Video?) {}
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
}
