package com.eumeter.eumessages

/**
 * WHERE A READ GOES, SAID WHERE IT HAPPENS (Jim, 2026-11-21: "it seems
 * like its entirely opaque to users whether mark as read applies within
 * eumessages or to the other apps"). The rule (docs/EUMESSAGES_CLIENTS.md
 * §Read): reading here is reading — what eumessages carries itself (text
 * messages as the SMS app, a linked Signal) and eumail are told; another
 * app is told only by its own "mark as read", when the person chose that
 * (one setting) and its notification offers one. Whatever isn't told stays
 * unread there, and the words say so: the chip after a read of several, a
 * conversation's Mark read / Mark unread.
 *
 * Compiled by the phone and the desktop (shared/); plain, tested.
 */
object ReadReach {

    /** "12 marked read · also in Signal, eumail · WhatsApp stays unread there" — the chip after a read of several. */
    fun chip(n: Int, told: List<String>, stays: List<String>, mailCant: Boolean = false): String = listOfNotNull(
        "$n marked read",
        also(told),
        staysThere(stays),
        if (mailCant) MAIL_CANT else null,
    ).joinToString(" · ")

    /** An eumail whose seam doesn't offer `read` / `unread` yet (layer before v2): its mail is left as it is. */
    const val MAIL_CANT = "this eumail can't mark mail yet"

    /** The muted line under an eumail thread's Mark read / Mark unread. */
    fun mailLine(canMark: Boolean): String = if (canMark) "Also in eumail" else MAIL_CANT.replaceFirstChar { it.uppercase() }

    /** The muted line under one conversation's "Mark read": where it goes besides here. */
    fun readLine(told: String?, stays: String?): String = when {
        told != null -> "Also " + where(told)
        stays != null -> "Here only · $stays stays unread there"
        else -> "Here only"
    }

    /** The muted line under "Mark unread": unread again only here, unless the source keeps unread itself. */
    fun unreadLine(told: String?): String = if (told != null) "Also " + where(told) else "Here only"

    private fun also(told: List<String>): String? = told.distinct().takeIf { it.isNotEmpty() }?.let { names ->
        // "in Signal, eumail"; a place, not an app, is "on" ("on the phone, in eumail")
        "also " + names.mapIndexed { i, n -> if (i == 0 || prep(n) != prep(names[i - 1])) where(n) else n }.joinToString(", ")
    }

    private fun prep(name: String) = if (name.startsWith("the ")) "on" else "in"
    private fun where(name: String) = prep(name) + " " + name

    private fun staysThere(stays: List<String>): String? {
        val s = stays.distinct()
        return when (s.size) {
            0 -> null
            1 -> "${s[0]} stays unread there"
            2 -> "${s[0]}, ${s[1]} stay unread there"
            else -> "${s[0]} +${s.size - 1} stay unread there"
        }
    }
}
