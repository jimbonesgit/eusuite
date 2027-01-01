package com.eumeter.euhome

/**
 * WHEN THE CLOCK'S PLACE IS LOOKED AT after the screen changed: at once, then every [STEP] ms while the change is still
 * settling ([SETTLE] ms after the last one), then no more; never closer together than [STEP]. Times in ms, any steady clock.
 * Plain Kotlin: ClockLooksTest.
 */
class ClockLooks {
    private var lastLook = Long.MIN_VALUE / 2
    private var lastChange = Long.MIN_VALUE / 2

    fun changed(now: Long) { lastChange = now }
    fun ran(now: Long) { lastLook = now }

    /** How long until the next look; null = none is due until something changes. */
    fun next(now: Long): Long? {
        // the last look is the one after everything has come to rest
        if (lastLook >= lastChange + SETTLE) return null
        return (lastLook + STEP - now).coerceIn(0L, STEP)
    }

    companion object {
        const val STEP = 60L
        const val SETTLE = 800L
    }
}
