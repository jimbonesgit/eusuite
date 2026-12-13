package com.eumeter.eutube.phone.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.drawable.Drawable
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.SystemClock
import com.bumptech.glide.Glide
import com.bumptech.glide.request.target.CustomTarget
import com.bumptech.glide.request.transition.Transition
import com.eumeter.eutube.phone.core.SessionPlay
import com.eumeter.eutube.phone.core.SessionRules
import com.eumeter.eutube.phone.core.SessionState

/**
 * The phone player's media session: what the system's media controls, a headset's or a car's
 * buttons and another app's tile (the planned eumusic) see and press. What it says and when is
 * core/SessionRules; this only tells the system. The platform's own session class, as
 * data/LinkService uses for a linked TV: no library added.
 *
 * It is active while the player's screen is up and, when the person turned background sound on,
 * while the sound goes on behind it (core/Away); the notification that goes with that is
 * data/PlayService's, which shows this session's controls.
 */
class PlayerSession(context: Context, private val on: Asked) {
    interface Asked {
        fun play()
        fun pause()
        fun seekTo(positionMs: Long)
        fun next()
        fun previous()
        fun stop()
    }

    private val app = context.applicationContext
    private var session: MediaSession? = MediaSession(app, "eutube player").apply {
        @Suppress("DEPRECATION")        // needed before Android 8, ignored after
        setFlags(MediaSession.FLAG_HANDLES_MEDIA_BUTTONS or MediaSession.FLAG_HANDLES_TRANSPORT_CONTROLS)
        setCallback(object : MediaSession.Callback() {
            override fun onPlay() = on.play()
            override fun onPause() = on.pause()
            override fun onSeekTo(pos: Long) = on.seekTo(pos)
            override fun onSkipToNext() = on.next()
            override fun onSkipToPrevious() = on.previous()
            override fun onStop() = on.stop()
        })
    }
    private var last: SessionState? = null
    private var lastAt = 0L
    private var art: Bitmap? = null
    private var artOf: String? = null
    private var artTarget: CustomTarget<Bitmap>? = null

    /** For the playback notification (data/PlayService), which shows this session's controls. */
    val token: MediaSession.Token? get() = session?.sessionToken

    fun publish(state: SessionState) {
        val session = session ?: return
        val now = SystemClock.elapsedRealtime()
        val before = last
        if (SessionRules.describesAnother(before, state)) describe(state)
        if (!SessionRules.changed(before, lastAt, state, now)) return
        last = state; lastAt = now
        var actions = 0L
        if (state.canPlayPause) actions = actions or PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_PLAY_PAUSE or PlaybackState.ACTION_STOP
        if (state.canSeek) actions = actions or PlaybackState.ACTION_SEEK_TO
        if (state.canNext) actions = actions or PlaybackState.ACTION_SKIP_TO_NEXT
        if (state.canPrevious) actions = actions or PlaybackState.ACTION_SKIP_TO_PREVIOUS
        val play = when (state.play) {
            SessionPlay.NONE -> PlaybackState.STATE_NONE
            SessionPlay.BUFFERING -> PlaybackState.STATE_BUFFERING
            SessionPlay.PLAYING -> PlaybackState.STATE_PLAYING
            SessionPlay.PAUSED -> PlaybackState.STATE_PAUSED
            SessionPlay.STOPPED -> PlaybackState.STATE_STOPPED
            SessionPlay.ERROR -> PlaybackState.STATE_ERROR
        }
        session.setPlaybackState(PlaybackState.Builder().setActions(actions).setState(play, state.positionMs, state.rate, now).build())
        if (session.isActive != state.active) session.isActive = state.active
    }

    private fun describe(state: SessionState) {
        val data = MediaMetadata.Builder()
            .putString(MediaMetadata.METADATA_KEY_MEDIA_ID, state.mediaId)
            .putString(MediaMetadata.METADATA_KEY_TITLE, state.title)
            .putString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE, state.title)
            .putString(MediaMetadata.METADATA_KEY_ARTIST, state.artist)
            .putString(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE, state.artist)
        if (state.durationMs > 0) data.putLong(MediaMetadata.METADATA_KEY_DURATION, state.durationMs)
        art?.let { data.putBitmap(MediaMetadata.METADATA_KEY_ART, it) }
        session?.setMetadata(data.build())
    }

    /**
     * The picture of what plays: the card's own thumbnail, which the list it was opened from has
     * usually fetched already (Glide keeps it). Null clears it.
     */
    fun picture(address: String?) {
        if (address == artOf) return
        artOf = address
        art = null
        artTarget?.let { Glide.with(app).clear(it) }; artTarget = null
        last?.let { describe(it) }
        if (address.isNullOrEmpty() || !(address.startsWith("https://") || address.startsWith("http://"))) return
        val target = object : CustomTarget<Bitmap>(480, 270) {
            override fun onResourceReady(resource: Bitmap, transition: Transition<in Bitmap>?) {
                if (artOf != address) return
                art = resource
                last?.let { describe(it) }
            }
            override fun onLoadCleared(placeholder: Drawable?) { if (artOf == address) art = null }
        }
        artTarget = target
        Glide.with(app).asBitmap().load(address).into(target)
    }

    fun release() {
        artTarget?.let { Glide.with(app).clear(it) }; artTarget = null
        session?.let { it.isActive = false; it.release() }
        session = null
    }
}
