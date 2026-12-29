package com.eumeter.eumessages.signal

import com.eumeter.eumessages.Incoming
import com.eumeter.eumessages.Parsed

/**
 * WHAT WENT WRONG, IN A SENTENCE (docs/USABILITY_2026-11-21.md U22, F1): the
 * person never reads a Java class name. [why] is the sentence; [detail] is
 * the raw thing, shown only behind "Details" (selectable, for a report).
 * Free of Android and of libsignal's classes (they are told apart by name,
 * so a libsignal update that moves one cannot break the build): SignalWordsTest.
 */
object SignalWords {
    /** One emoji, as a reaction takes it: what was typed, if it is that and nothing else. */
    fun emoji(typed: String): String? {
        val t = typed.trim()
        if (t.isEmpty() || t.length > 24 || t.any { it.isLetterOrDigit() && it !in "0123456789" } || t.codePoints().noneMatch { it > 0x203B }) return null
        val it = java.text.BreakIterator.getCharacterInstance().apply { setText(t) }
        it.first()
        return t.takeIf { _ -> it.next() == t.length }
    }


    /** Signal's server answered a request with something other than "done". */
    class Refused(val status: Int) : Exception("the server answered $status")

    /** What the person's phone sent while linking lacked a part it must have. */
    class Unreadable(what: String) : Exception(what)

    /** The failure itself, out of the wrappers a waited-for answer comes in. */
    fun root(e: Throwable): Throwable {
        var c = e
        while ((c is java.util.concurrent.ExecutionException || c is java.util.concurrent.CompletionException) && c.cause != null && c.cause !== c) c = c.cause!!
        return c
    }

    enum class Kind { REFUSED, UNREADABLE, TIMEOUT, NOT_A_DEVICE, ELSEWHERE, TOO_OLD, WAIT, SIGN_IN_PAGE, SERVER, OFFLINE, OTHER }

    fun kind(e: Throwable): Kind {
        val c = root(e)
        val names = generateSequence<Class<*>>(c.javaClass) { it.superclass }.map { it.simpleName }.toList()
        fun named(vararg parts: String) = names.any { n -> parts.any { n.contains(it, ignoreCase = true) } }
        return when {
            c is Refused -> Kind.REFUSED
            c is Unreadable -> Kind.UNREADABLE
            named("Timeout") -> Kind.TIMEOUT
            named("Deregistered", "ConnectionInvalidated", "Unauthorized") -> Kind.NOT_A_DEVICE
            named("ConnectedElsewhere") -> Kind.ELSEWHERE
            named("AppExpired") -> Kind.TOO_OLD
            named("RetryLater", "RateLimit") -> Kind.WAIT
            named("CaptiveNetwork") -> Kind.SIGN_IN_PAGE
            named("ServerSideError") -> Kind.SERVER
            // (ChatServiceException is the parent of many of libsignal's: only the plain one itself means "no line")
            named("UnknownHost", "Network", "Transport", "Connect", "Socket", "SSL") || names.first().startsWith("ChatService") || c is java.io.IOException -> Kind.OFFLINE
            else -> Kind.OTHER
        }
    }

    /** Signal itself ended it and trying again as before won't help: said as a failure, not as "not connected just now". */
    fun turnedAway(e: Throwable): Boolean = kind(e) in setOf(Kind.NOT_A_DEVICE, Kind.ELSEWHERE, Kind.TOO_OLD)

    /** [linking] = it happened while linking (the same answer means something else there: 403 is a code that ran out). */
    fun why(e: Throwable, linking: Boolean = false): String = when (kind(e)) {
        Kind.REFUSED -> refused((root(e) as Refused).status, linking)
        Kind.UNREADABLE -> "What Signal sent couldn't be read."
        Kind.TIMEOUT -> "Signal didn't answer in time."
        Kind.NOT_A_DEVICE -> "Signal no longer counts eumessages among your devices. Look in Signal › Settings › Linked devices; unlink here and link again."
        Kind.ELSEWHERE -> "This link connected from somewhere else at the same time."
        Kind.TOO_OLD -> "Signal turned this version of eumessages away as too old."
        Kind.WAIT -> "Signal asks to wait a while before trying again."
        Kind.SIGN_IN_PAGE -> "This network wants a sign-in page opened first."
        Kind.SERVER -> "Signal's server had a problem. Try again later."
        Kind.OFFLINE -> "No connection to Signal just now. Check that the phone is online."
        Kind.OTHER -> "Something went wrong that eumessages has no plain words for."
    }

    private fun refused(status: Int, linking: Boolean): String = when {
        linking && status == 403 -> "Signal didn't accept the code. It may have run out: ask for a new one."
        linking && status == 411 -> "Your Signal account already has as many linked devices as it allows. Remove one in Signal › Settings › Linked devices, then link again."
        status == 401 || status == 403 -> "Signal didn't accept this device's sign-in. Look in Signal › Settings › Linked devices; unlink here and link again."
        status == 413 || status == 429 -> "Signal asks to wait a while before trying again."
        status in 500..599 -> "Signal's server had a problem. Try again later."
        else -> "Signal refused."
    }

    /** [body] with the people named in it by name: Signal sends a stand-in character where someone is mentioned, and who it is apart. */
    fun named(body: String, mentions: List<Pair<Int, String>>, name: (String) -> String): String {
        val b = StringBuilder(body)
        for ((at, aci) in mentions.sortedByDescending { it.first }) if (at in b.indices && b[at] == '\uFFFC') b.replace(at, at + 1, "@" + name(aci).ifBlank { "someone" })
        return b.toString()
    }

    /** What stands for something sent that is not shown here: a sound, a film, a file by its name. */
    fun attached(name: String?, type: String?): String = when {
        type?.startsWith("audio/") == true -> "[audio]"
        type?.startsWith("video/") == true -> "[video]"
        else -> "[attachment: ${name ?: type ?: "file"}]"
    }

    /** The raw failure for the "Details" line: class and message, never more than a few lines. */
    fun detail(e: Throwable): String = root(e).let { c -> (c.javaClass.name + (c.message?.let { ": $it" } ?: "")).take(300) }
}

/**
 * ONE MESSAGE, ONE ROUTE, while Signal is linked (U22). Signal on the same
 * phone keeps showing its notifications, and the link receives the same
 * messages — but the two routes file them under different conversations
 * (the link by Signal's own ids, `aci:…` / `grp:…`; a notification by the
 * shortcut id Signal gives it, with no ACI in it), so the Store's "same
 * conversation, time, sender, text" check can never match them up. The
 * safe rule is therefore by KIND, each kind through the one route that
 * carries it whole:
 *
 * - ONE-TO-ONE, everything: the link. It carries the text, the pictures
 *   themselves (SignalPictures), and what is said of a message later
 *   (edits, taking back, reactions), and it can be answered at any time.
 *   Its notification is passed over, or each would show twice.
 * - GROUPS: the link too, from the moment it knows the group (its name and
 *   members, SignalGroups); the notification of a group of that name is then
 *   passed over. Until then (Signal couldn't be asked just now) the
 *   notification carries it, or, where none reaches eumessages, the link
 *   lands it under a plain placeholder.
 */
object SignalRule {

    /** What of a Signal notification is taken in while linked; null = nothing (the link carries all of it). [carried] = the link knows a group of this name. */
    fun fromNotification(p: Parsed, carried: (String) -> Boolean): Parsed? = p.takeIf { it.group && !carried(it.title) }

    /**
     * Does the link land a message of a group it does NOT know? Only when the
     * notification route is not there to: eumessages has no notification access, Signal is
     * switched off as a source, or no Signal notification has been seen on
     * this device since linking (Signal lives on another phone).
     */
    fun linkLandsGroups(notificationAccess: Boolean, signalIncluded: Boolean, signalNotifiesHere: Boolean): Boolean =
        !(notificationAccess && signalIncluded && signalNotifiesHere)
}
