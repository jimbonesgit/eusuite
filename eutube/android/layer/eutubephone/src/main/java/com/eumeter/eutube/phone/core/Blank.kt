package com.eumeter.eutube.phone.core

/** Why a place has nothing to show. A place is never left blank without one of these said in words. */
enum class Why {
    /** The phone has no connection at all. */
    OFFLINE,
    /** Nobody is signed in, and YouTube makes Home from an account: a visitor who has watched nothing is sent none. */
    HOME_SIGNED_OUT,
    /** Nobody is signed in and no channel is followed in eutube: there is nobody whose videos could be here. */
    FOLLOWS_NOBODY,
    /** What was watched is kept with an account, and nobody is signed in. */
    HISTORY_SIGNED_OUT,
    /** Things came, none of them a video (playlists, channels, mixes): the phone interface opens only videos so far. */
    NOT_VIDEOS,
    /**
     * The data layer finished and gave nothing. SmartTube's service ends the same way for an empty
     * answer, for a refusal by YouTube (any answer that is not a success) and for a connection that
     * was refused, so these cannot be told apart here and are not pretended to be.
     */
    NOTHING_CAME,
}

/** What the person can do about it. */
enum class Step { SIGN_IN, TRY_AGAIN }

/** An empty place: why, what to offer, and how many things were left out as not playable here. */
data class Blank(val why: Why, val steps: List<Step>, val leftOut: Int = 0)

object Blanks {
    /**
     * [section] is null for a channel's page. The order is from the surest cause to the least sure:
     * no connection explains everything; things that came and could not be shown are a fact; a
     * signed-out Home is what SmartTube itself expects to be empty (its BrowsePresenter starts a
     * signed-out first run on another section for that reason, and answers an empty section with
     * its sign-in prompt).
     */
    fun of(section: Section?, signedIn: Boolean, online: Boolean, leftOut: Int, follows: Boolean = false): Blank = when {
        !online -> Blank(Why.OFFLINE, listOf(Step.TRY_AGAIN))
        leftOut > 0 -> Blank(Why.NOT_VIDEOS, listOf(Step.TRY_AGAIN), leftOut)
        section == Section.HOME && !signedIn -> Blank(Why.HOME_SIGNED_OUT, listOf(Step.SIGN_IN, Step.TRY_AGAIN))
        section == Section.HISTORY && !signedIn -> Blank(Why.HISTORY_SIGNED_OUT, listOf(Step.SIGN_IN))
        (section == Section.FOLLOWING || section == Section.CREATORS) && !signedIn && !follows -> Blank(Why.FOLLOWS_NOBODY, listOf(Step.SIGN_IN))
        section != null && !signedIn -> Blank(Why.NOTHING_CAME, listOf(Step.TRY_AGAIN, Step.SIGN_IN))
        else -> Blank(Why.NOTHING_CAME, listOf(Step.TRY_AGAIN))
    }

    /**
     * Where the app goes instead when it STARTED on a Home that came empty for want of an account:
     * Music, which is what SmartTube's own start does (BrowsePresenter.refreshSections, "Empty Home
     * on first run fix. Switch to something non-empty"). Null = stay. Home tapped by the person
     * stays Home and says why it is empty; so does a start with no connection.
     */
    fun startInstead(section: Section?, blank: Blank, tapped: Boolean): Section? =
        if (!tapped && section == Section.HOME && blank.why == Why.HOME_SIGNED_OUT) Section.MUSIC else null
}
