package com.eumeter.eutube.subtitles

/**
 * WHERE THE SUBTITLES STAND: THREE PLACES, ONE BUTTON GOING ROUND THEM, AND ONE THAT MOVES THE THIRD.
 *
 * Jim, 2026-12-14: "sometimes subtitles and in-video captions overlap and cant see real captions blocked by
 * subtitles … should have a move location of subtitles button". Jim, 2026-12-23, after the first build went only
 * between two places: "i was … extremly clear it is 3 options, top bottom and where you set them … and the where
 * you set them option was supposed to … allow you to move and ses them. a button next to the top bottom custom
 * rotation that is move subtitle position and moves where the cusotm part of the rotation goes thru."
 *
 * So: [ORDER] is always the three, Top, Bottom, Where you set them, and a press goes to the next. Top and Bottom
 * are fixed and nothing moves them. The third is the person's own, set with the second button (Move subtitle
 * position); until it was ever set it stands at [START], a little above the bottom, and the button says that none
 * is set yet.
 *
 * (The first build left out a place the subtitles "already were at": with SmartTube's default, the bottom, the round
 * was the person's place and the top, and Bottom was never said. That rule is gone.)
 *
 * The rules only, pure Kotlin, used by the TV player's two buttons and the phone player's sheet and tested on the
 * JVM (eutubephone/src/test/…/subtitles). A place is what SmartTube already draws subtitles by: the share of the
 * picture's height they are lifted from its bottom edge (its "Subtitle bottom shift" setting, ExoPlayer's
 * SubtitleView bottom padding). Nothing here draws or stores.
 *
 * ON THE TV THE BUTTONS TURN SMARTTUBE'S OWN SETTING (Jim, 2026-12-14, later: "why are you doing your own thing
 * instead of building on what our baseline smarttube beta allows"): [turn] answers the next value for its "Subtitle
 * bottom shift", SmartTube saves it, draws it and shows it in that list. A value picked in SmartTube's list that is
 * neither Top nor Bottom is the person setting their own place by other means, and is taken as that.
 */
object SubtitlePlace {
    /** A place. [key] is what is stored: never change one. */
    enum class Stop(val key: String) { TOP("top"), BOTTOM("bottom"), YOURS("yours") }

    /** The round, in the order the button goes. */
    val ORDER = listOf(Stop.TOP, Stop.BOTTOM, Stop.YOURS)

    /** Near the top: lifted this share of the picture's height (two lines still stand clear of its upper edge). */
    const val TOP = 0.8f

    /** At the bottom: SmartTube's own shift for a fresh install. */
    const val BOTTOM = 0.1f

    /** The phone player's bottom: ExoPlayer's own place for captions. */
    const val PHONE_BOTTOM = 0.08f

    /** Where "Where you set them" stands until the person has set it: above a video's own captions, well under the middle. */
    const val START = 0.3f

    /** Moving goes in the steps of SmartTube's own list (2.5 %), between the picture's bottom edge and where two lines still fit under its top. */
    const val STEP = 0.025f
    const val LOWEST = 0f
    const val HIGHEST = 0.9f

    /** While they are moved: subtitles lower than this leave the picture's upper half free for the card that says how, higher ones its lower half. */
    const val CARD_ABOVE = 0.45f

    fun stop(key: String?): Stop? = Stop.values().firstOrNull { it.key == key }

    /** The place after [stop] in the round. */
    fun after(stop: Stop): Stop = ORDER[(ORDER.indexOf(stop) + 1) % ORDER.size]

    /** Whether the person has ever set a place of their own ([yours] is NaN until then). */
    fun isSet(yours: Float): Boolean = !yours.isNaN()

    /** The lift of a place: [yours] is the person's own (NaN: none set yet), [bottom] the player's own bottom. */
    fun lift(stop: Stop, yours: Float, bottom: Float = BOTTOM): Float = when (stop) {
        Stop.TOP -> TOP
        Stop.BOTTOM -> bottom
        Stop.YOURS -> if (isSet(yours)) yours else START
    }

    private fun near(a: Float, b: Float) = kotlin.math.abs(a - b) < 0.005f

    /**
     * The place SmartTube's setting [now] is: the one the button last went to ([last]) when the setting still stands
     * there, else whichever of the three it equals; null when it is none of them (picked in SmartTube's own list).
     */
    fun at(now: Float, yours: Float, last: Stop?): Stop? = when {
        last != null && near(now, lift(last, yours)) -> last
        near(now, TOP) -> Stop.TOP
        near(now, BOTTOM) -> Stop.BOTTOM
        isSet(yours) && near(now, yours) -> Stop.YOURS
        else -> null
    }

    /** A press on the TV: SmartTube's setting becomes [place], the round stands on [stop]; [yours] is the person's own place to keep (NaN: still none). */
    data class Turn(val place: Float, val yours: Float, val stop: Stop)

    /** The round's button pressed with SmartTube's setting at [now], [yours] kept as the person's own place (NaN: none) and [last] the place the button last went to. */
    fun turn(now: Float, yours: Float, last: Stop?): Turn {
        var mine = yours
        val here = at(now, mine, last) ?: Stop.YOURS.also { mine = now }   // picked in SmartTube's list: their own place, set by other means
        val next = after(here)
        return Turn(lift(next, mine), mine, next)
    }

    /** [place] on the grid of [STEP]s, inside [LOWEST]..[HIGHEST]. */
    fun snap(place: Float): Float = (Math.round(place.coerceIn(LOWEST, HIGHEST) / STEP) * STEP).coerceIn(LOWEST, HIGHEST)

    /** Moving by the arrows: [steps] up (down when negative) from [place]. */
    fun nudge(place: Float, steps: Int): Float = snap(snap(place) + steps * STEP)

    /** Moving by a finger: from [from], the finger having gone up by [up] of the picture's height (down when negative). */
    fun dragged(from: Float, up: Float): Float = snap(from + up)

    /**
     * What is kept between videos and starts: the person's own place ([yours], NaN until set), the place the TV's
     * button last went to ([tv]; SmartTube's own setting holds where the subtitles are), and the place the phone's
     * captions stand at ([phone]; the phone player has no setting of SmartTube's).
     */
    data class Kept(val yours: Float = Float.NaN, val tv: Stop? = null, val phone: Stop = Stop.BOTTOM) {
        /** The person set their place by moving: that is the third place now, and the round stands on it. */
        fun moved(place: Float, onPhone: Boolean): Kept =
            if (onPhone) copy(yours = snap(place), phone = Stop.YOURS) else copy(yours = snap(place), tv = Stop.YOURS)

        /** As words to store, key by key; a key with null is to be removed. */
        fun words(): Map<String, String?> = mapOf(SET to if (isSet(yours)) yours.toString() else null, TV to tv?.key, PHONE to phone.key)

        companion object {
            // "yours" was the first build's key for "where they were before the first press" (often the bottom itself): never read as a set place.
            const val SET = "set"
            const val TV = "tv"
            const val PHONE = "phone"

            /** From what was stored; a word that is damaged or missing is as if never stored. */
            fun of(read: (String) -> String?): Kept {
                val set = read(SET)?.toFloatOrNull()?.takeIf { !it.isNaN() && !it.isInfinite() }
                return Kept(if (set == null) Float.NaN else snap(set), stop(read(TV)), stop(read(PHONE)) ?: Stop.BOTTOM)
            }
        }
    }
}
