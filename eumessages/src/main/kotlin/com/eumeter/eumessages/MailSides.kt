package com.eumeter.eumessages

/*
 * The phone's own side of MailView (shared/MailView.kt is compiled by both
 * apps): the rules that lean on what the phone's store holds — its Hit rows
 * and the kind each conversation files itself under (Rules.MESSAGES /
 * Rules.EMAILS).
 */

/** ONE PLACE on the phone: conversations and eumail's threads, newest first, pinned on top. */
fun MailView.mix(hits: List<Hit>, threads: List<MailView.Thread>): List<MailView.Row<Hit>> =
    mix(hits, threads, time = { it.conv.lastTime }, pinned = { it.conv.pinned })

/** Which category of what eumessages itself holds a side lists; null = both (one place). */
fun MailView.kindFor(shows: MailView.Shows, emailSide: Boolean): Int? = when (shows) {
    MailView.Shows.ONE_PLACE -> null
    MailView.Shows.TWO_SIDES -> if (emailSide) Rules.EMAILS else Rules.MESSAGES
    MailView.Shows.MAIL_ELSEWHERE -> Rules.MESSAGES
}

/** Whether a side (or the one place) lists eumail's threads beside what eumessages holds. */
fun MailView.listsMail(shows: MailView.Shows, emailSide: Boolean): Boolean = when (shows) {
    MailView.Shows.ONE_PLACE -> true
    MailView.Shows.TWO_SIDES -> emailSide
    MailView.Shows.MAIL_ELSEWHERE -> false
}

/**
 * THE UNREAD COUNT FOR WHAT IS SELECTED (Jim, 2026-11-21: "the unread
 * number in eumessages isnt aware of if messages or email selected"): the
 * Messages side counts messages, the Email side mail (what mail apps
 * announced, kept here, plus eumail's threads with something unread), one
 * place both. [held] = eumessages' own unread conversations of a kind (null = both).
 */
fun MailView.unreadShown(shows: MailView.Shows, emailSide: Boolean, held: (Int?) -> Int, threads: List<MailView.Thread>): Int =
    held(kindFor(shows, emailSide)) + (if (listsMail(shows, emailSide)) threads.count { it.unread > 0 } else 0)
