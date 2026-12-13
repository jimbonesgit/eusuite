package com.eumeter.eutube.phone.core

/** What the player says of itself to the system (a media session): the phone's media controls, a headset's button, another app's tile. */
enum class SessionPlay { NONE, BUFFERING, PLAYING, PAUSED, STOPPED, ERROR }

data class SessionState(
    val play: SessionPlay = SessionPlay.NONE,
    val positionMs: Long = 0,
    val durationMs: Long = 0,
    val speed: Float = 1f,
    /** On while the player's screen is up, and while its sound goes on with the screen away (core/Away); off otherwise, so nothing is started from outside. */
    val active: Boolean = false,
    val canPlayPause: Boolean = false,
    val canSeek: Boolean = false,
    val canNext: Boolean = false,
    val canPrevious: Boolean = false,
    val mediaId: String = "",
    val title: String = "",
    val artist: String = "",
) {
    /** How fast the place moves by itself, as the system's own clock for it needs. */
    val rate: Float get() = if (play == SessionPlay.PLAYING) speed else 0f
}

object SessionRules {
    /** The place may be this far from where the last report said it would be before it is reported again. */
    const val DRIFT_MS = 1_500L

    /** [visible]: the player can be reached, on screen or playing on behind it. */
    fun of(ui: PlayerUi, card: Card, speed: Float, hasNext: Boolean, hasPrevious: Boolean, visible: Boolean): SessionState {
        val play = when (ui.phase) {
            Phase.LOADING, Phase.BUFFERING -> SessionPlay.BUFFERING
            Phase.PLAYING -> SessionPlay.PLAYING
            Phase.PAUSED -> SessionPlay.PAUSED
            Phase.ENDED -> SessionPlay.STOPPED
            Phase.FAILED -> SessionPlay.ERROR
        }
        val live = ui.phase != Phase.LOADING && ui.phase != Phase.FAILED
        return SessionState(
            play = play,
            positionMs = ui.positionMs.coerceAtLeast(0),
            durationMs = ui.durationMs.coerceAtLeast(0),
            speed = if (speed > 0f) speed else 1f,
            active = visible,
            canPlayPause = visible && live,
            canSeek = visible && ui.canSeek,
            canNext = visible && hasNext,
            // "Previous" also goes back to the start of what is playing.
            canPrevious = visible && (hasPrevious || ui.canSeek),
            mediaId = card.videoId,
            title = card.title,
            artist = card.subtitle,
        )
    }

    /**
     * Whether the system needs telling again. The player's state changes four times a second as
     * the place moves; the system runs its own clock from the last report, so it is told only when
     * something else changed or the place is not where that clock puts it (a seek, a stall).
     */
    fun changed(last: SessionState?, lastAtMs: Long, next: SessionState, nowMs: Long): Boolean {
        if (last == null) return true
        if (last.copy(positionMs = 0) != next.copy(positionMs = 0)) return true
        val expected = last.positionMs + ((nowMs - lastAtMs) * last.rate).toLong()
        return Math.abs(next.positionMs - expected) > DRIFT_MS
    }

    /** What describes the thing playing changed (the system keeps this apart from the state). */
    fun describesAnother(last: SessionState?, next: SessionState): Boolean =
        last == null || last.mediaId != next.mediaId || last.title != next.title || last.artist != next.artist || last.durationMs != next.durationMs
}
