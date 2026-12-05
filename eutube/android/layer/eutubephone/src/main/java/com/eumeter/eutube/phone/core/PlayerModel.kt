package com.eumeter.eutube.phone.core

/** The player engine as the controls see it. The real one is SmartTube's ExoPlayer stack (data/PhonePlayback). */
interface Engine {
    fun play()
    fun pause()
    fun seekTo(positionMs: Long)
    /** Milliseconds; below zero while unknown. */
    val positionMs: Long
    val durationMs: Long
    val bufferedMs: Long
}

/** The keys of a TV's remote the plain player knows. BACK is the screen's to answer (it closes). */
enum class TvKey { OK, LEFT, RIGHT, PLAY, PAUSE, PLAY_PAUSE, BACK, OTHER }

enum class Phase { LOADING, PLAYING, PAUSED, BUFFERING, ENDED, FAILED }

enum class Zone { BACK, MIDDLE, FORWARD }

/** Everything the player screen draws. */
data class PlayerUi(
    val phase: Phase = Phase.LOADING,
    val controls: Boolean = true,
    val positionMs: Long = 0,
    val durationMs: Long = 0,
    val bufferedMs: Long = 0,
    /** While the seek bar is held: where it would go. */
    val scrubMs: Long? = null,
    /** Seconds skipped by the double taps in a row just made (signed); 0 = nothing to flash. */
    val skipped: Int = 0,
    val error: String? = null,
) {
    /** What the time readout and the bar show. */
    val shownMs: Long get() = scrubMs ?: positionMs
    val canSeek: Boolean get() = durationMs > 0 && phase != Phase.LOADING && phase != Phase.FAILED
    val spinner: Boolean get() = phase == Phase.LOADING || phase == Phase.BUFFERING
    /** Play is offered when pausing is not. */
    val offersPause: Boolean get() = phase == Phase.PLAYING || phase == Phase.BUFFERING
}

/**
 * The touch player's rules. Tap shows or hides the controls; they leave by themselves while
 * playing. Double tap on a side skips ten seconds and taps in a row add up; in the middle it
 * plays or pauses. The bar is dragged to a place and playback goes there when it is let go.
 */
class PlayerModel(private val engine: Engine, private val now: () -> Long, private val onChange: (PlayerUi) -> Unit) {
    var ui = PlayerUi()
        private set

    private var hideAt = 0L          // when the controls leave by themselves; 0 = they stay
    private var skipUntil = 0L       // until when another double tap adds to the same skip

    // ── what the engine says ──
    fun onPlaying() { set(ui.copy(phase = Phase.PLAYING, error = null)); if (ui.controls) hideLater() }
    fun onPaused() { hideAt = 0; set(ui.copy(phase = Phase.PAUSED, controls = true)) }
    fun onBuffering() { if (ui.phase != Phase.LOADING && ui.phase != Phase.FAILED) set(ui.copy(phase = Phase.BUFFERING)) }
    fun onEnded() { hideAt = 0; set(ui.copy(phase = Phase.ENDED, controls = true)) }
    fun onFailed(message: String) { hideAt = 0; set(ui.copy(phase = Phase.FAILED, controls = true, error = message, scrubMs = null)) }
    /** A new video is being fetched. */
    fun onLoading() { hideAt = 0; set(PlayerUi()) }

    // ── what the person does ──
    fun tap() {
        if (ui.controls) {
            // Paused, ended or failed, the controls are the only way on: they stay.
            if (ui.phase == Phase.PLAYING || ui.phase == Phase.BUFFERING) { hideAt = 0; set(ui.copy(controls = false)) }
        } else {
            set(ui.copy(controls = true)); hideLater()
        }
    }

    fun doubleTap(x: Float, width: Float) {
        when (zone(x, width)) {
            Zone.BACK -> skip(-SKIP_SECONDS)
            Zone.FORWARD -> skip(SKIP_SECONDS)
            Zone.MIDDLE -> playPause()
        }
    }

    fun playPause() {
        when (ui.phase) {
            Phase.PLAYING, Phase.BUFFERING -> engine.pause()
            Phase.PAUSED -> engine.play()
            Phase.ENDED -> { engine.seekTo(0); engine.play() }
            Phase.LOADING, Phase.FAILED -> Unit
        }
        if (ui.controls) hideLater()
    }

    private fun skip(seconds: Int) {
        if (!ui.canSeek) return
        val from = engine.positionMs.coerceAtLeast(0)
        val to = (from + seconds * 1000L).coerceIn(0, ui.durationMs)
        val moved = ((to - from) / 1000).toInt()
        engine.seekTo(to)
        if (ui.phase == Phase.ENDED && seconds < 0) engine.play()
        val t = now()
        // Taps in a row the same way add up ("+30 s"); a turn the other way starts again.
        val sameRun = t < skipUntil && ui.skipped != 0 && (ui.skipped > 0) == (seconds > 0)
        skipUntil = t + SKIP_RUN_MS
        set(ui.copy(positionMs = to, skipped = (if (sameRun) ui.skipped else 0) + moved))
    }

    fun scrubStart() {
        if (!ui.canSeek) return
        hideAt = 0
        set(ui.copy(scrubMs = ui.positionMs, controls = true))
    }

    /** [fraction] of the bar's length, 0–1. */
    fun scrubTo(fraction: Float) {
        if (ui.scrubMs == null) return
        set(ui.copy(scrubMs = (ui.durationMs * fraction.coerceIn(0f, 1f)).toLong()))
    }

    fun scrubEnd() {
        val to = ui.scrubMs ?: return
        engine.seekTo(to)
        if (ui.phase == Phase.ENDED && to < ui.durationMs) engine.play()
        set(ui.copy(scrubMs = null, positionMs = to))
        hideLater()
    }

    // ── a TV's remote (the plain player on a TV, eutube/docs/remote.md §8) ──

    /** Any key that does nothing else: the controls come up, and leave again by themselves while playing. */
    fun showControls() {
        if (!ui.controls) set(ui.copy(controls = true))
        hideLater()
    }

    /**
     * Left or right, pressed or held: the place on the bar moves by a step, and by larger steps
     * the longer the key is held ([repeat] counts the key's repeats, 0 for the press itself).
     * Playback goes there once, when the key is let go ([holdEnd]): the bar shows where.
     */
    fun holdSeek(direction: Int, repeat: Int) {
        if (direction == 0) return
        if (!ui.canSeek) { showControls(); return }
        hideAt = 0
        val from = ui.scrubMs ?: engine.positionMs.coerceIn(0, ui.durationMs)
        val to = (from + (if (direction > 0) 1 else -1) * holdStep(repeat) * 1000L).coerceIn(0, ui.durationMs)
        set(ui.copy(scrubMs = to, controls = true))
    }

    fun holdEnd() = scrubEnd()

    /** What a key of a TV's remote does here. */
    fun tvKey(key: TvKey, repeat: Int = 0): Boolean {
        when (key) {
            TvKey.OK, TvKey.PLAY_PAUSE -> if (repeat == 0) { playPause(); showControls() }
            TvKey.PLAY -> { if (!ui.offersPause) playPause(); showControls() }
            TvKey.PAUSE -> { if (ui.offersPause) playPause(); showControls() }
            TvKey.LEFT -> holdSeek(-1, repeat)
            TvKey.RIGHT -> holdSeek(1, repeat)
            TvKey.OTHER -> showControls()
            TvKey.BACK -> return false                // the screen closes: Back stops
        }
        return true
    }

    /** Called a few times a second while the screen is up. */
    fun tick() {
        val t = now()
        var next = ui
        if (ui.phase != Phase.LOADING && ui.phase != Phase.FAILED) {
            val duration = engine.durationMs.coerceAtLeast(0)
            val position = engine.positionMs.coerceAtLeast(0).let { if (duration > 0) it.coerceAtMost(duration) else it }
            next = next.copy(positionMs = position, durationMs = duration, bufferedMs = engine.bufferedMs.coerceAtLeast(0))
        }
        if (next.skipped != 0 && t >= skipUntil) next = next.copy(skipped = 0)
        if (hideAt != 0L && t >= hideAt) {
            hideAt = 0
            if (next.controls && next.phase == Phase.PLAYING && next.scrubMs == null) next = next.copy(controls = false)
        }
        if (next != ui) set(next)
    }

    /** Shown controls leave by themselves only while something is playing. */
    private fun hideLater() {
        hideAt = if (ui.phase == Phase.PLAYING || ui.phase == Phase.BUFFERING) now() + HIDE_MS else 0
    }

    private fun set(next: PlayerUi) {
        ui = next
        onChange(next)
    }

    companion object {
        const val SKIP_SECONDS = 10
        const val HIDE_MS = 3_000L
        const val SKIP_RUN_MS = 900L

        /** The left and right thirds skip; the middle third plays or pauses. */
        fun zone(x: Float, width: Float): Zone = when {
            width <= 0f -> Zone.MIDDLE
            x < width / 3f -> Zone.BACK
            x > width * 2f / 3f -> Zone.FORWARD
            else -> Zone.MIDDLE
        }

        /** 0:07, 12:34, 1:02:03. Unknown (below zero) reads as 0:00. */
        fun clock(ms: Long): String {
            val total = (if (ms < 0) 0 else ms) / 1000
            val h = total / 3600; val m = total % 3600 / 60; val s = total % 60
            return if (h > 0) String.format(java.util.Locale.ROOT, "%d:%02d:%02d", h, m, s) else String.format(java.util.Locale.ROOT, "%d:%02d", m, s)
        }

        /** "+30 s" / "−10 s" for the flash at the side. */
        /** Seconds one step of a held left or right moves: ten at first, then more the longer it is held. */
        fun holdStep(repeat: Int): Int = when { repeat < 5 -> SKIP_SECONDS; repeat < 15 -> 30; repeat < 30 -> 60; else -> 120 }

        fun skipLabel(seconds: Int): String = (if (seconds < 0) "−" else "+") + kotlin.math.abs(seconds) + " s"
    }
}
