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
 * The move lasts until it is changed again or the app is started again; the person's saved setting is never
 * written. When the person changes that setting themselves (SmartTube's own list), that is where the subtitles go.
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

    /** One player's subtitles, as moved in this run of the app. */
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

    /** The TV player's. */
    @JvmField val tv = Mover()

    /** The phone player's, which has no setting of the person's: its captions stand at ExoPlayer's own place, the bottom. */
    @JvmField val phone = Mover()
    const val PHONE_YOURS = 0.08f
}
