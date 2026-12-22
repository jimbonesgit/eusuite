package com.eumeter.eumessages

/**
 * A SCREENFUL, THEN FURTHER BACK AS IT IS SCROLLED (MSG-1): how many of a conversation's newest messages a thread
 * reads when it opens, and how many more each time the list nears the oldest one read. One rule for the phone and
 * the computer; looking for words in a conversation reads it all, so every match is found.
 */
object ThreadPages {
    const val FIRST = 80
    const val MORE = 200
    /** Rows from the oldest one read at which the page before it is asked for. */
    const val NEAR = 15

    /** How many to read for a thread opened at one message that is [fromNewest] rows back: it, and a little before it. */
    fun toReach(wanted: Int, fromNewest: Int): Int = maxOf(wanted, fromNewest + 20)

    /** The page before is due: older messages are left, the last page asked for has come, and the list is near its oldest. */
    fun due(more: Boolean, asked: Int, wanted: Int, rowsFromOldest: Int): Boolean = more && asked == wanted && rowsFromOldest <= NEAR
}
