package com.eumeter.eumessages

/**
 * WHEN A MESSAGE IS FROM, AS THE LISTS READ IT (Jim, 2026-11-23: "the top
 * of my eumessages weirdly has 4 spam mails that have crazy dates like 90s
 * or earlier before my email existed"). The date a mail carries is whatever
 * its sender wrote: nothing, 1970, the nineties, next century. A list in
 * date order that trusts it lets such a mail stand first (a date ahead of
 * now under newest first; an ancient one under oldest first) and show a date
 * that never was. So ONE RULE, for eumail's threads and for what is taken
 * from notifications, free of Android (MailTimeTest), one copy for both apps:
 *
 *  - the SENT date is believed only when it could be true: not before
 *    [FLOOR], not ahead of now, and, where the time it ARRIVED is known
 *    (the mail server's, the phone's for a notification), within a year
 *    before that and not after it;
 *  - otherwise the time it arrived stands in;
 *  - neither known = UNDATED (0): the row shows no date and stands after
 *    every dated row, whichever way the list is turned ([order]).
 *
 * A number in seconds or in microseconds is read as what it is ([millis]).
 */
object MailTime {
    const val DAY = 86_400_000L
    const val YEAR = 365 * DAY

    /** 1 January 1990 (UTC): nothing listed here was sent before it. */
    const val FLOOR = 631_152_000_000L

    /** Clocks differ and zones are mis-set: this far ahead is still "now". */
    const val AHEAD = DAY

    /** A time in milliseconds whatever unit it came in; nothing or less = 0. */
    fun millis(v: Long): Long = when {
        v <= 0 -> 0
        v < 100_000_000_000L -> v * 1000          // seconds (as milliseconds this would be before March 1973)
        v >= 100_000_000_000_000L -> v / 1000     // microseconds (as milliseconds: after the year 5000)
        else -> v
    }

    /** Could [t] be when something really came: after [FLOOR], not ahead of [now]? */
    fun plausible(t: Long, now: Long): Boolean = t in FLOOR..(now + AHEAD)

    /** The time a row is listed and shown by: [sent] when believable, else [received], else 0 (undated). */
    fun shown(sent: Long, received: Long, now: Long): Long {
        val s = millis(sent)
        val r = millis(received).takeIf { plausible(it, now) }
        if (r != null) return if (s in (r - YEAR)..(r + AHEAD)) s else r
        return if (plausible(s, now)) s else 0
    }

    /** A time already stored, read again: one that cannot be (ahead of now, before [FLOOR]) counts as undated. */
    fun kept(t: Long, now: Long): Long = if (plausible(t, now)) t else 0

    /** Date order, newest or oldest first, with the undated always last. */
    fun <T> order(ascending: Boolean, time: (T) -> Long): Comparator<T> {
        val dated: Comparator<T> = if (ascending) compareBy(time) else compareByDescending(time)
        return compareBy<T> { time(it) <= 0 }.then(dated)
    }
}
