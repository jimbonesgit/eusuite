package com.eumeter.ui.model

/**
 * Transient per-panel UI state the home surface renders.
 *
 * These were nested inside the Android HomeViewModel, which made the panel
 * components that read them un-portable for no reason: both are plain data,
 * describing what a panel should DRAW, with nothing platform-specific about
 * them. Whatever drives them — a ViewModel on mobile, a store on desktop —
 * hands over these.
 */

/** A running (or paused) timer/duration panel. */
data class TimerState(
    val isRunning: Boolean = false,
    val elapsedMs: Long = 0L,
    /** Non-null = countdown mode. */
    val targetMs: Long? = null,
)

/** The value-picking overlay opened by holding a numeric panel. */
data class SliderState(
    val metricId: Long,
    val value: Float,
    val min: Float,
    val max: Float,
    val isInteger: Boolean,
    val unit: String,
)
