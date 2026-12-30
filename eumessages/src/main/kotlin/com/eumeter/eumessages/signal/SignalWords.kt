package com.eumeter.eumessages.signal

import com.eumeter.eumessages.Store
import com.eumeter.common.Reactions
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
 * TWO ROUTES, ONE MESSAGE, while Signal is linked. Signal on the same phone
 * goes on showing its notifications, and the link receives the same messages;
 * either may fail to bring one (the link refused or down, a message it cannot
 * open; a muted chat, no Signal on this phone). So neither is trusted to have
 * brought it: a message is known by the time it was SENT, which both carry.
 *
 * - A notification's message is passed over only when that message is HERE
 *   already; otherwise it is taken, at once, as from any other app.
 *   Nothing here asks whether the link is up: only whether it brought it.
 * - The link lands its message in the row a notification made, if there is
 *   one, rather than beside it.
 * - What came but cannot be shown stands as one plain line ([UNSHOWN]) until
 *   the other route, or a second sending, brings its words.
 */
object SignalRule {

    /** What stands for a message that came and cannot be shown here (it could not be opened, or is a kind only Signal shows). */
    const val UNSHOWN = "[Open Signal to see this message]"

    /** What of a Signal notification is taken in while linked: the messages that are not here yet (it may be none). */
    fun fromNotification(p: Parsed, here: (Incoming) -> Boolean): Parsed = p.copy(messages = p.messages.filterNot(here))

    /**
     * Which of [held] (what is here of that instant) is the message saying [text], by [sender], in the conversation [key]:
     * the one in that conversation; else one in a conversation the other route made, while nothing says that is another's
     * ([paired]: the link's conversation a notification's is known to be) and its words agree. Two people may write in one
     * instant, so the time alone never joins two conversations.
     */
    fun twin(held: List<Store.Held>, key: String, group: Boolean, sender: String, text: String, paired: (String) -> String?): Store.Held? {
        val reaction = Reactions.detect(text)
        fun linked(k: String) = k.startsWith(SignalLink.ACI) || k.startsWith(SignalLink.GROUP)
        fun agrees(h: Store.Held): Boolean = if (reaction == null) h.text == UNSHOWN || text == UNSHOWN || h.text in text || text in h.text
            else Reactions.detect(h.text)?.let { r -> r.removed == reaction.removed && (!group || h.sender == sender) && quotes(r.quote, reaction.quote) } == true
        return held.firstOrNull { it.key == key && (reaction == null || agrees(it)) } ?: held.firstOrNull { h ->
            val (link, theirs) = if (linked(key)) key to h.key else h.key to key
            linked(link) && !linked(theirs) && h.group == group && paired(theirs).let { it == null || it == link } && agrees(h)
        }
    }
    /** Two quotings of one message: either may be cut short, or missing. */
    private fun quotes(a: String?, b: String?): Boolean {
        val x = a.orEmpty().trim().trimEnd('…', '.'); val y = b.orEmpty().trim().trimEnd('…', '.')
        return x.startsWith(y) || y.startsWith(x)
    }

    /** The words a message keeps when the link lands it on a row that is [held] already: the link's own, unless it can show none. */
    fun words(link: String, held: String?): String = if (link == UNSHOWN && held != null) held else link

    /** Whether [who] may take back other people's messages in [g]: only one of its admins, and only in a group that is known. */
    fun mayTakeBack(g: SignalGroups.State?, who: String): Boolean = g?.members?.any { it.aci == who && it.admin } == true

    /** The messages a receipt speaks of that were written to one person: one reader of a group says nothing of the others. */
    fun receiptsOfOne(stamps: List<Long>, groupOf: (Long) -> String?): List<Long> = stamps.filter { groupOf(it) == null }

    /** What became of a message handed to one person. GONE = they have no Signal account any more: nothing to send, nothing missed. */
    enum class Went { YES, NO, GONE }
    class Sent(val reached: List<String>, val missed: List<String>)

    /** [to] for each of [people], once more for whom it failed; at the first sign that the line is down it stops, the rest missed. */
    fun toEach(people: List<String>, to: (String) -> Went): Sent {
        var left = people; val reached = ArrayList<String>()
        repeat(2) {
            val again = ArrayList<String>()
            for ((i, p) in left.withIndex()) {
                val went = try { to(p) } catch (e: Exception) { if (lineDown(e)) return Sent(reached, again + left.drop(i)); Went.NO }
                when (went) { Went.YES -> reached += p; Went.NO -> again += p; Went.GONE -> Unit }
            }
            left = again
        }
        return Sent(reached, left)
    }
    private fun lineDown(e: Throwable) = SignalWords.kind(e) in setOf(
        SignalWords.Kind.OFFLINE, SignalWords.Kind.TIMEOUT, SignalWords.Kind.NOT_A_DEVICE, SignalWords.Kind.ELSEWHERE, SignalWords.Kind.TOO_OLD, SignalWords.Kind.WAIT, SignalWords.Kind.SIGN_IN_PAGE)
}
