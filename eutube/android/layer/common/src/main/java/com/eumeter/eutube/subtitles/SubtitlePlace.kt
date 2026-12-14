package com.eumeter.eutube.subtitles

/**
 * MOVING THE SUBTITLES OUT OF THE WAY, one press (Jim, 2026-12-14: "sometimes subtitles and in-video captions
 * overlap and cant see real captions blocked by subtitles … should have a move location of subtitles button that
 * rotates between where you were, and top/bottom if werent there").
 *
 * The rules only, pure Kotlin, used by the TV player's button and the phone player's sheet and tested on the JVM
 * (eutubephone/src/test/…/subtitles). A place is what SmartTube already draws subtitles by: the share of the
 * picture's height they are lifted from its bottom edge (its "Subtitle bottom shift" setting, ExoPlayer's
 * SubtitleView bottom padding). Nothing here draws.
 *
 * The stops, in the order the button goes round: YOURS (the person's own setting, always the first stop and always
 * one press away from the last), then TOP, then BOTTOM; a stop the person's own setting already is, is left out.
 *
 * ON THE TV THE BUTTON TURNS SMARTTUBE'S OWN SETTING (Jim, 2026-12-14, later: "why are you doing your own thing
 * instead of building on what our baseline smarttube beta allows"): [turn] answers the next value for its "Subtitle
 * bottom shift", both TOP and BOTTOM being values of its own list; SmartTube saves it, draws it and shows it chosen
 * in that list as if picked there. Ours is only the memory of where the person had them before the first press.
 * A value picked in SmartTube's list that is none of the round's is the person's new own place.
 *
 * The phone player has no such setting: its [Mover] holds the move for the run of the app.
 */
object SubtitlePlace {
    enum class Stop { YOURS, TOP, BOTTOM }

    /** Near the top: lifted this share of the picture's height (two lines still stand clear of its upper edge). */
    const val TOP = 0.8f

    /** At the bottom: SmartTube's own shift for a fresh install. */
    const val BOTTOM = 0.1f

    /** A setting from here up counts as at the top already; one down to [LOW] as at the bottom already. */
    const val HIGH = 0.65f
    const val LOW = 0.2f

    /** The stops for a person whose own setting is [yours]. */
    fun stops(yours: Float): List<Stop> = buildList {
        add(Stop.YOURS)
        if (yours < HIGH) add(Stop.TOP)
        if (yours > LOW) add(Stop.BOTTOM)
    }

    /** The lift of a stop. */
    fun lift(stop: Stop, yours: Float): Float = when (stop) { Stop.YOURS -> yours; Stop.TOP -> TOP; Stop.BOTTOM -> BOTTOM }

    /** A press on the TV: SmartTube's setting becomes [place]; [yours] is to be kept for the next press. */
    data class Turn(val place: Float, val yours: Float, val stop: Stop)

    private fun near(a: Float, b: Float) = kotlin.math.abs(a - b) < 0.005f

    /** The stop SmartTube's setting [now] is, for a person whose own place is [yours]; null when it is none of them. */
    fun at(now: Float, yours: Float): Stop? = when {
        near(now, yours) -> Stop.YOURS
        near(now, TOP) && Stop.TOP in stops(yours) -> Stop.TOP
        near(now, BOTTOM) && Stop.BOTTOM in stops(yours) -> Stop.BOTTOM
        else -> null
    }

    /** The button pressed with SmartTube's setting at [now] and [kept] remembered as the person's own place (NaN: none yet). */
    fun turn(now: Float, kept: Float): Turn {
        var yours = if (kept.isNaN()) now else kept
        val here = at(now, yours) ?: Stop.YOURS.also { yours = now }   // picked in SmartTube's list since: their own place now
        val all = stops(yours)
        val next = all[(all.indexOf(here) + 1) % all.size]
        return Turn(lift(next, yours), yours, next)
    }

    /** One player's subtitles, as moved in this run of the app (the phone's). */
    class Mover {
        private var stop = Stop.YOURS
        private var yoursThen = Float.NaN

        /** Where the subtitles are now. */
        @Synchronized
        fun stop(yours: Float): Stop {
            // the person changed their own setting since the move, or it no longer leaves that stop: it stands
            if (stop != Stop.YOURS && (yours != yoursThen || stop !in stops(yours))) stop = Stop.YOURS
            return stop
        }

        /** The lift to draw them at now. */
        fun now(yours: Float): Float = lift(stop(yours), yours)

        /** The button pressed: on to the next stop, which is returned. */
        @Synchronized
        fun next(yours: Float): Stop {
            val all = stops(yours)
            stop = all[(all.indexOf(stop(yours)) + 1) % all.size]
            yoursThen = yours
            return stop
        }
    }

    /** The phone player's, which has no setting of the person's: its captions stand at ExoPlayer's own place, the bottom. */
    @JvmField val phone = Mover()
    const val PHONE_YOURS = 0.08f
}
