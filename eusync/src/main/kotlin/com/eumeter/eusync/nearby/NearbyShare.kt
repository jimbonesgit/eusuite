package com.eumeter.eusync.nearby

import com.eumeter.common.LinkFrames

/**
 * WHAT A SHARED TEXT IS, for "Send to computer" (plain code, tested):
 * a lone web address or family link may be opened on the computer or copied
 * there; any other text is copied there.
 */
object NearbyShare {
    sealed class Kind {
        object Empty : Kind()
        data class Link(val url: String) : Kind()
        data class Text(val text: String) : Kind()
    }

    /** What was handed over: a selection ("To computer" beside Copy) is text and lands on the clipboard, an address too; a share is looked at. */
    fun handed(action: String?, shared: String?, subject: String?, selected: CharSequence?): Kind =
        if (action != PROCESS_TEXT) classify(shared, subject)
        else if (selected.isNullOrBlank()) Kind.Empty else Kind.Text(selected.toString())

    /** android.content.Intent.ACTION_PROCESS_TEXT, spelt here so that plain code can name it. */
    const val PROCESS_TEXT = "android.intent.action.PROCESS_TEXT"

    fun classify(text: String?, subject: String? = null): Kind {
        val t = text?.trim().orEmpty()
        if (t.isEmpty()) return Kind.Empty
        if (LinkFrames.openable(t) && t.none { it.isWhitespace() }) return Kind.Link(t)
        // "Title https://…" as many apps share a page: still the page, when the rest is its subject
        val words = t.split(Regex("\\s+"))
        val url = words.lastOrNull()?.takeIf { LinkFrames.openable(it) }
        if (url != null && words.size > 1) {
            val rest = t.removeSuffix(url).trim()
            if (subject != null && rest == subject.trim()) return Kind.Link(url)
        }
        return Kind.Text(text!!)
    }

    /** A device this phone is paired with, and whether it says it is a computer. */
    data class Paired(val addr: String, val name: String, val computer: Boolean)

    /**
     * The order the paired devices are offered in: those that say they are a computer first, then every other one
     * (a computer may report itself as something else, and must still be there to choose). Inside each part the
     * order Android gave them is kept: never A to Z.
     */
    fun computersFirst(paired: List<Paired>): List<Paired> = paired.filter { it.computer } + paired.filter { !it.computer }

    /**
     * Whether a share is asked about before anything leaves the phone. A link that would OPEN on the computer
     * always is: SendActivity can be started by any app in front, not only by the person through the share sheet,
     * and an opened page is something the computer DOES. Text and files only land (clipboard, a folder).
     */
    fun asksFirst(choices: List<String>): Boolean = LinkFrames.OPEN in choices

    /**
     * Whether a shared file's address may be read at all: only `content:` handed over by another app, never a
     * path (`file:`), never eusync's own providers, never a family app's door (which answers eusync and not the
     * app that named it). Without this an app could name a file inside eusync's private folder (its link key, its
     * sign-in) and have eusync itself read it and send it on.
     */
    fun readable(scheme: String?, authority: String?, ownPackage: String): Boolean =
        scheme == "content" && !authority.isNullOrBlank() && authority != ownPackage && !authority.startsWith("$ownPackage.") &&
            !(authority.startsWith("com.eumeter.") && authority.endsWith(".family"))

    /** What the computer's choices are, in the order shown: open first, then copy (only channels on here). */
    fun choices(kind: Kind, openOn: Boolean, clipOn: Boolean): List<String> = when (kind) {
        is Kind.Link -> listOfNotNull(LinkFrames.OPEN.takeIf { openOn }, LinkFrames.CLIP.takeIf { clipOn })
        is Kind.Text -> listOfNotNull(LinkFrames.CLIP.takeIf { clipOn })
        Kind.Empty -> emptyList()
    }
}
