package com.eumeter.eutube.phone.data

import android.content.Context
import com.eumeter.eutube.phone.core.Card
import com.eumeter.eutube.phone.core.EndMode
import com.eumeter.eutube.phone.core.Kept
import com.eumeter.eutube.phone.core.SegmentAct
import com.eumeter.eutube.phone.core.Trail
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.service.VideoStateService
import com.liskovsoft.smartyoutubetv2.common.prefs.PlayerData
import com.liskovsoft.smartyoutubetv2.common.prefs.PlayerTweaksData
import com.liskovsoft.smartyoutubetv2.common.prefs.SponsorBlockData
import com.liskovsoft.smartyoutubetv2.common.utils.Utils

/**
 * SmartTube's own stores and settings, read and written for the phone player, so both faces of
 * the app share one memory: where each video was left (VideoStateService), the chosen quality,
 * speed, captions and what happens at a video's end (PlayerData, PlayerTweaksData), and every
 * SponsorBlock setting (SponsorBlockData). None of their classes is changed, and nothing here
 * asks the network.
 *
 * Not written: YouTube's own watch history. SmartTube reports the place to the signed-in account;
 * the phone has no sign-in yet (eutube/docs/phone.md, stage 4).
 */
class Watched(context: Context) {
    private val app = context.applicationContext
    private val places: VideoStateService? get() = VideoStateService.instance(app)
    private val player: PlayerData get() = PlayerData.instance(app)
    private val tweaks: PlayerTweaksData get() = PlayerTweaksData.instance(app)
    private val blocks: SponsorBlockData get() = SponsorBlockData.instance(app)

    // ── where a video was left ──
    fun place(videoId: String): Kept? = places?.getByVideoId(videoId)?.let { Kept(it.positionMs, it.durationMs, it.speed) }

    fun keep(video: Video, place: Kept) {
        val state = VideoStateService.State(video, place.positionMs, place.durationMs, place.speed)
        places?.save(state)
        video.sync(state)
    }

    /** Their store writes itself ten seconds after a change; leaving the screen it is written now. */
    fun writeNow() { places?.persistNow() }

    val remembersShort: Boolean get() = tweaks.isRememberPositionOfShortVideosEnabled

    // ── speed ──
    val speedPerVideo: Boolean get() = player.isSpeedPerVideoEnabled
    /** Their VideoStateController.resetGlobalSpeedIfNeeded: a new video starts at 1× unless they remember the speed. */
    fun newVideo() { if (!player.isAllSpeedEnabled) player.speed = 1f; player.tempVideoFormat = null }
    fun rememberedSpeed(channelId: String?): Float = if (player.isAllSpeedEnabled || channelId != null) player.getSpeed(channelId) else 1f
    fun speedChosen(channelId: String?, speed: Float) { player.setSpeed(channelId, speed) }
    fun speedSteps(): List<Float> = (if (tweaks.isLongSpeedListEnabled) Utils.SPEED_LIST_LONG else if (tweaks.isExtraLongSpeedListEnabled) Utils.SPEED_LIST_EXTRA_LONG else Utils.SPEED_LIST_SHORT).toList()

    // ── the end of a video ──
    var endMode: EndMode
        get() = EndMode.of(player.playbackMode)
        set(mode) { player.playbackMode = mode.code }
    val queueKeepsMode: Boolean get() = tweaks.isQueueRespectsPlaybackMode

    // ── SponsorBlock ──
    var blocking: Boolean
        get() = blocks.isSponsorBlockEnabled
        set(on) { blocks.isSponsorBlockEnabled = on }
    fun blockedCategories(): Set<String> = blocks.enabledCategories
    fun channelExcluded(channelId: String?): Boolean = channelId != null && blocks.isChannelExcluded(channelId)
    fun act(category: String): SegmentAct = when (blocks.getAction(category)) {
        SponsorBlockData.ACTION_SKIP_ONLY -> SegmentAct.SKIP
        SponsorBlockData.ACTION_SKIP_WITH_TOAST -> SegmentAct.SKIP_AND_SAY
        SponsorBlockData.ACTION_SHOW_DIALOG -> SegmentAct.ASK
        else -> SegmentAct.NOTHING
    }
    val ignoredMs: Long get() = blocks.ignoredDurationMs
    val skipOnce: Boolean get() = blocks.isDontSkipSegmentAgainEnabled
    fun marked(category: String): Boolean = blocks.isColorMarkerEnabled(category)
    /** Their colour for a category on the bar; 0 when they have none. */
    fun colour(category: String): Int = blocks.getColorRes(category)?.let { app.resources.getColor(it, app.theme) } ?: 0
    /** Their own word for a category, in the phone's language. */
    fun name(category: String): String = blocks.getLocalizedRes(category)?.let { app.getString(it) } ?: category

    companion object {
        /** What was played in this run of the app (core/Trail): one for the app, like their queue. */
        val trail = Trail()

        fun video(card: Card): Video = Video.from(card.videoId).also { it.title = card.title; it.author = card.subtitle.takeIf { s -> s.isNotEmpty() }; it.cardImageUrl = card.thumbnail }
    }
}
