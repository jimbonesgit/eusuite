package com.eumeter.euclock.core

/**
 * Whether eutime's OWN ring (RingService; only where eutime rings alone)
 * vibrates as well as sounds. On unless switched off in Settings, so a
 * phone that never opened the setting rings exactly as before it existed.
 * Plain Kotlin: the key, the default and the pattern are tested on the JVM.
 */
object RingVibration {
    /** The preference's key (Prefs.ringVibrate). */
    const val KEY = "ringVibrate"
    const val DEFAULT = true

    /** The setting as stored, null when it was never touched. */
    fun on(stored: Boolean?): Boolean = stored ?: DEFAULT

    /** Wait, buzz, pause, buzz, longer pause (ms), repeated from the start until the ring is answered. */
    val PATTERN: LongArray get() = longArrayOf(0, 700, 500, 700, 1_200)
    const val REPEAT_FROM = 0

    /** A ring vibrates when the setting is on and the phone can. */
    fun vibrates(setting: Boolean, hasVibrator: Boolean): Boolean = setting && hasVibrator
}
