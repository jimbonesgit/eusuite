package com.eumeter.ui.time

/**
 * WHAT A RING TRIES, IN ORDER — never silence (feedback: alarms must ring).
 *
 * The chosen sound first (when there is one), then the phone's default
 * alarm, its default ringtone, its default notification sound — each tried
 * with [tryPlay], the first that starts wins — and when none of them plays,
 * [lastResort] (a generated tone, which needs no file at all).
 *
 * [Result.sounding] is what a guard must read: true only when something
 * actually started. A ring that set its "playing" flag before knowing this
 * looked healthy while silent, and its guard never rang it again.
 *
 * Plain Kotlin (no Android types): eumeter's fallback player and euclock's
 * ring service both walk it.
 */
object RingChain {
    data class Result<T>(val played: T?, val toneOnly: Boolean, val sounding: Boolean)

    fun <T : Any> candidates(chosen: T?, defaultAlarm: T?, defaultRingtone: T?, defaultNotification: T?): List<T> =
        listOfNotNull(chosen, defaultAlarm, defaultRingtone, defaultNotification).distinct()

    fun <T : Any> play(candidates: List<T>, tryPlay: (T) -> Boolean, lastResort: () -> Boolean): Result<T> {
        for (c in candidates) if (runCatching { tryPlay(c) }.getOrDefault(false)) return Result(c, toneOnly = false, sounding = true)
        val tone = runCatching { lastResort() }.getOrDefault(false)
        return Result(null, toneOnly = true, sounding = tone)
    }
}
