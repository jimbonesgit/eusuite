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

    /** What the computer's choices are, in the order shown: open first, then copy (only channels on here). */
    fun choices(kind: Kind, openOn: Boolean, clipOn: Boolean): List<String> = when (kind) {
        is Kind.Link -> listOfNotNull(LinkFrames.OPEN.takeIf { openOn }, LinkFrames.CLIP.takeIf { clipOn })
        is Kind.Text -> listOfNotNull(LinkFrames.CLIP.takeIf { clipOn })
        Kind.Empty -> emptyList()
    }
}
