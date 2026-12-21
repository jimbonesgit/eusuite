package com.eumeter.eumessages

/**
 * THE HOME'S PLACES (Jim, 2026-12-20: "we want the each app for itself actually as default and main, we have the
 * shared inbox (this can be turned on or off, just each app for themself or ALSO the shared inbox)").
 *
 * A strip at the top is the one navigator: the shared inbox first where it is switched on, then each messaging app
 * really used ([ByApp.order], never A to Z), then "All apps" (every app, arranged and pinned there). Below the strip
 * stands the place chosen, and nothing else: no second list of apps beside it.
 *
 * One rule for the phone and the computer; plain, tested (PlacesTest).
 */
object Places {
    /** The shared inbox: every app's conversations in one list. */
    const val INBOX = "inbox"
    /** Every app messages come from, with what can be done with each: where they are pinned, arranged and found again. */
    const val APPS = "apps"

    const val INBOX_NAME = "Inbox"
    const val APPS_NAME = "All apps"

    // the words both Settings pages use
    const val INBOX_SWITCH = "Shared inbox"
    const val INBOX_ABOUT = "One more place, first in the strip at the top: every app's conversations in one list, newest first, with Unread and the other filters. Off: each app for itself only."
    const val VIEW_LABEL = "Inbox view"
    const val VIEW_ABOUT = "How the shared inbox is drawn. List: every conversation, newest first. Grid: the people and groups you put there."
    const val TAP_SWITCH = "A tap in the inbox always opens the copy here"
    const val TAP_ABOUT_PHONE = "Off: a conversation eumessages can answer opens here; one it can't answer opens in its own app at that chat, and here where the app can't be opened at it."
    const val TAP_ABOUT_DESK = "A conversation in the inbox opens here, beside the list: a computer's programs can't be opened at one chat. Open the program itself from its own place in the strip."

    // the words both homes say over a list that came out empty
    fun nothingHolds(query: String) = "No name or message holds “${query.trim()}”."
    const val NOTHING_HERE = "Nothing here."
    const val CLEAR_SEARCH = "Clear search"
    const val SHOW_EVERYTHING = "Show everything"
    const val CAN_AND_CANNOT_TITLE = "What eumessages can and cannot see"
    const val CAN_AND_CANNOT_ABOUT = "Sent, reactions, read marks, communities, pictures: what reaches eumessages and what does not."

    fun isApp(place: String) = place.isNotEmpty() && place != INBOX && place != APPS

    /**
     * Where the home stands. [want] = where the person last was (kept); it holds while it still exists. Otherwise the
     * app used most: each app for itself is the home, and the shared inbox is one more place, never where it starts
     * unasked. With no app at all yet there is only the inbox's page (which says how messages get here).
     */
    fun at(want: String, order: ByApp.Order, inbox: Boolean): String {
        val any = order.shown.isNotEmpty() || order.others.isNotEmpty()
        return when {
            !any -> INBOX
            want == APPS -> APPS
            want == INBOX && inbox -> INBOX
            want in order.shown || want in order.others -> want
            else -> order.shown.firstOrNull() ?: APPS
        }
    }

    /** The strip's apps: the ones used, in their order; an app opened from All apps stands last while it is the place. */
    fun strip(order: ByApp.Order, at: String): List<String> = if (isApp(at) && at !in order.shown) order.shown + at else order.shown

    /** Unread conversations in the apps the strip does not show: All apps' orb, so that nothing unseen is out of sight. */
    fun unseenElsewhere(unread: Map<String, Int>, strip: List<String>): Int = unread.filterKeys { it !in strip }.values.sum()

    // ── where a tap in the shared inbox goes ────────────────────────────────

    enum class Tap { HERE, ITS_APP }

    /**
     * A conversation tapped in the shared inbox (decided 2026-12-21). It opens HERE when eumessages can show and answer
     * it ([answersHere]: its own client, a notification that takes an answer, a linked page): leaving for another app to
     * do what can be done on the spot would be a detour. It opens in ITS APP, at that very chat, when it can't be answered
     * here and the app can be opened at it ([opensAtChat]): the copy here would be a dead end with a hand-over at its
     * foot. Where the app can't be opened at the chat (never, on a computer) the copy here opens, with "Open <app>" on
     * it: an app opened at its front page is not the conversation that was tapped. [alwaysHere] = the person's switch.
     * Inside an app's own place a tap always opens the copy here: the place itself has the one button into the app.
     */
    fun tap(answersHere: Boolean, opensAtChat: Boolean, alwaysHere: Boolean): Tap =
        if (alwaysHere || answersHere || !opensAtChat) Tap.HERE else Tap.ITS_APP
}
