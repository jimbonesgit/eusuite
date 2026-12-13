package com.eumeter.eutube.phone.data

import android.content.Context
import com.eumeter.eutube.phone.core.Card
import com.eumeter.eutube.phone.core.EndMode
import com.eumeter.eutube.phone.core.Kept
import com.eumeter.eutube.phone.core.Resume
import com.liskovsoft.smartyoutubetv2.common.exoplayer.selector.FormatItem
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

    /** "Remove from watched": this phone forgets the video, where it was left and that it was watched. */
    fun forget(videoId: String) { places?.removeByVideoId(videoId); places?.persistNow() }

    /** How many videos are kept finished, and how many with a place to go on from (core/Resume.finished). */
    fun counts(): Pair<Int, Int> {
        val all = places?.states.orEmpty().filterNotNull()
        val finished = all.count { Resume.finished(Kept(it.positionMs, it.durationMs, it.speed)) }
        return finished to all.size - finished
    }

    /** Forgets the finished ones ([finished]) or the places to go on from; the other kind stays. */
    fun clear(finished: Boolean) {
        val store = places ?: return
        val gone = store.states.orEmpty().filterNotNull().filter { Resume.finished(Kept(it.positionMs, it.durationMs, it.speed)) == finished }.mapNotNull { it.video?.videoId }
        gone.forEach { store.removeByVideoId(it) }
        store.persistNow()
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
    /** Their "remember speed": the speed chosen stays from one video to the next. Off as they have it. */
    var keepsSpeed: Boolean
        get() = player.isAllSpeedEnabled
        set(on) { player.isAllSpeedEnabled = on }
    fun speedSteps(): List<Float> = (if (tweaks.isLongSpeedListEnabled) Utils.SPEED_LIST_LONG else if (tweaks.isExtraLongSpeedListEnabled) Utils.SPEED_LIST_EXTRA_LONG else Utils.SPEED_LIST_SHORT).toList()

    // ── quality and captions as they start, before any stream is open ──
    /** The height their settings start a video at or under (their own default for the device until the person chose); 0 when they hold none. */
    val qualityCap: Int get() = (player.getFormat(FormatItem.TYPE_VIDEO) ?: player.defaultVideoFormat)?.height ?: 0
    val defaultQualityCap: Int get() = player.defaultVideoFormat?.height ?: 0
    /** [height] is one of [QUALITY_CAPS]; anything else puts their own default for the device back. */
    fun capQuality(height: Int) {
        player.tempVideoFormat = null
        player.setFormat(when (height) {
            240 -> FormatItem.VIDEO_SUB_SD_AVC_30; 360 -> FormatItem.VIDEO_SD_AVC_30; 720 -> FormatItem.VIDEO_HD_AVC_30
            1080 -> FormatItem.VIDEO_FHD_VP9_60; 2160 -> FormatItem.VIDEO_4K_VP9_60
            else -> player.defaultVideoFormat
        })
    }

    /** The language captions start in; null = off. */
    val captionLanguage: String? get() = player.getFormat(FormatItem.TYPE_SUBTITLE)?.takeIf { !it.isDefault }?.language?.takeIf { it.isNotBlank() }
    /** Languages used before, newest first, as their settings keep them. */
    fun captionLanguages(): List<String> = player.lastSubtitleFormats.orEmpty().filterNotNull().filter { !it.isDefault }.mapNotNull { it.language?.takeIf { l -> l.isNotBlank() } }.distinct()
    fun captionsIn(language: String?) { player.setFormat(if (language == null) FormatItem.SUBTITLE_NONE else FormatItem.fromLanguage(language)) }
    var captionsPerChannel: Boolean
        get() = player.isSubtitlesPerChannelEnabled
        set(on) { player.isSubtitlesPerChannelEnabled = on }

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
    /** Every kind of marked part their settings know, in their order. */
    fun categories(): List<String> = blocks.allCategories.orEmpty().toList()
    /** A kind turned on is skipped with a word said, their own default for a kind; off, it is left alone. */
    fun skip(category: String, on: Boolean) { blocks.setAction(category, if (on) SponsorBlockData.ACTION_SKIP_WITH_TOAST else SponsorBlockData.ACTION_DO_NOTHING) }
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

        /** The heights offered for "Quality" in settings, lowest first. */
        val QUALITY_CAPS = listOf(240, 360, 720, 1080, 2160)

        fun video(card: Card): Video = Video.from(card.videoId).also { it.title = card.title; it.author = card.subtitle.takeIf { s -> s.isNotEmpty() }; it.cardImageUrl = card.thumbnail; if (card.channelId != null) it.channelId = card.channelId }
    }
}
