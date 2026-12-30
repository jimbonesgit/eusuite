package com.eumeter.eumessages.signal

import com.eumeter.eumessages.Store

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

    /** How long Signal asks to wait, in milliseconds, where it says so (libsignal's RetryLaterException: its `duration`); null = it does not. */
    fun askedToWait(e: Throwable): Long? = root(e).takeIf { kind(it) == Kind.WAIT }?.let { c ->
        runCatching { (c.javaClass.getField("duration").get(c) as java.time.Duration).toMillis() }.getOrDefault(60_000L).coerceIn(1_000L, 86_400_000L) }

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
 * THE LINK IS THE RECORD, while Signal is linked. Signal on the same phone
 * goes on showing its notifications, and either may fail to bring a message
 * (the link refused or down; a muted chat, no Signal on this phone). Nothing
 * is ever compared to tell whether a notification's message and one of the
 * link's are the same, or to take one away: not words, not times, not names.
 * (One time is looked at, to spare a connection: Store.brought.)
 *
 * - The link's conversations are known by the account or the group's id, its
 *   messages by their writer's account and sent time. Nothing else joins or
 *   names one.
 * - What a notification lists is noted beside them (Store.hear), and the link
 *   connects afresh. Once the server says that all it had is delivered
 *   ([Round]), what was noted before that connection began is over: the link
 *   has brought the message, or a plain line in its place ([UNSHOWN]).
 * - Does the link not get there, the notes stand as provisional rows in a
 *   conversation of the notification's own, to be read and answered there,
 *   until it does (Store.reveal, Store.settle). They stay if the link met
 *   something in that round that it could not open or show, and so does an
 *   answer written there: twice is better than lost.
 * - Conversations made from notifications before linking stay, beside.
 */
object SignalRule {

    /** What stands for a message that came and cannot be shown here (it could not be opened, or is a kind only Signal shows). */
    const val UNSHOWN = "[Open Signal to see this message]"

    /** One connection of the link's, from before it began to the server's word that nothing more is queued. */
    class Round(private val store: Store) {
        private val mark = store.mark()
        /** False once something it brought could not be written down: it will come again, so nothing is over yet. */
        @Volatile var sound = true
        /** The server has said its word. */
        @Volatile var ended = false
        /** All that was queued is in: the conversations that changed; null = not all of it could be kept, nothing is over. */
        fun complete(now: Long = System.currentTimeMillis()): Set<Long>? { ended = true; return if (sound) store.settle(mark, now) else null }
    }

    /** This device was linked [at] a moment ago. (Not when the clock has been put back since: that would be so for hours.) */
    fun justLinked(now: Long, at: Long?): Boolean = at != null && now - at in 0L..30_000L

    /**
     * When the link connects of itself. For a notification: after 2 to 20 seconds, but at most once a minute while a connection
     * stands. After a failure: again in half a minute, then after twice as long each time, five times; the 15-minute round
     * goes on from there. And never before the time Signal asked to wait is over.
     */
    class Pace {
        private var fails = 0; private var asked = 0L; private var from = 0L
        /** How long Signal still wants to be left alone. (A clock put back does not make it longer.) */
        @Synchronized fun rest(now: Long): Long = if (asked == 0L) 0 else if (now < from) asked else (from + asked - now).coerceAtLeast(0)
        /** The last connection was begun at [last]: a standing one is not cut for a new one yet. */
        fun tooSoon(now: Long, last: Long): Boolean = now - last in 0 until STAND - 5_000
        fun next(now: Long, last: Long, standing: Boolean): Long = (if (standing) STAND else 20_000L).let { (last + it - now).coerceIn(2_000L, it) }.coerceAtLeast(rest(now))
        /** A connection failed: in how long to try again, or null = not of itself. */
        @Synchronized fun failed(now: Long, wait: Long?, turnedAway: Boolean): Long? {
            if (wait != null) { asked = wait; from = now }
            if (turnedAway || ++fails > 5) return null
            return (30_000L shl (fails - 1)).coerceAtLeast(rest(now))
        }
        @Synchronized fun fine() { fails = 0; asked = 0 }
        private companion object { const val STAND = 60_000L }
    }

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
