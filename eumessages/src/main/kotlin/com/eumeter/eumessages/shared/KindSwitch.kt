package com.eumeter.eumessages

/**
 * THE TWO CATEGORIES AND THEIR SWITCHES (Settings: Messages, Mail), the rule the phone and the computer share: one
 * that is off is not recorded at all, and nothing is filled in when it is switched back on.
 */
object KindSwitch {
    const val MESSAGES = com.eumeter.common.NotifBell.MESSAGES
    const val EMAILS = com.eumeter.common.NotifBell.EMAILS

    /** Is a notification of this category recorded? */
    fun taken(kind: Int, messagesOn: Boolean, emailsOn: Boolean): Boolean = if (kind == EMAILS) emailsOn else messagesOn

    /** Why a notification of a switched-off category was passed over (the "Notifications passed over" page; it holds no message text). */
    fun offReason(kind: Int): String = if (kind == EMAILS) "Emails are switched off." else "Messages are switched off."

    const val TITLE = "Messages"
    const val ABOUT = "One that is off is not recorded at all, and nothing is filled in when it is switched back on."
    const val SWITCH_ABOUT = "Chats and texts. Off: none are recorded; earlier ones are kept, hidden."

    const val PASSED_TITLE = "Notifications passed over"
    const val PASSED_ABOUT = "Ones that looked like a message and were not taken as one, with how the app described them."
    const val PASSED_HEAD = "Passed over"
    fun passedNone(app: String) = "Nothing yet. When $app eumessages listens to posts a notification that looks like a message and is not taken as one (a community's announcements, say), it is listed here with how the app described it."
}
