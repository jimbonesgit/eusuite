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
