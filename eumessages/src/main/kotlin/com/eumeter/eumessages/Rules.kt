package com.eumeter.eumessages

/**
 * HOW A NOTIFICATION IS READ — the rules, free of Android so they can be
 * tested (RulesTest): whose a message is, what a deleted message looks like,
 * what a notification going away means, what is mail and what is a message,
 * how a community names its groups.
 *
 * Everything eumessages knows comes from what an app chose to put in its
 * notification, so each rule here is a reading of that and nothing more.
 */
object Rules {

    // ── whose message ───────────────────────────────────────────────────────

    /** A message's sender as its notification gives it. [hasPerson] false = the message names nobody. */
    data class Sender(val hasPerson: Boolean, val name: String? = null, val key: String? = null, val uri: String? = null)

    /** "You", as apps write the person's own side into a notification after a reply (a few languages; exact matches only). */
    private val youWords = setOf("you", "du", "vous", "tú", "tu", "você", "jij", "вы")

    /**
     * The other side of a one-to-one chat, when the notification makes it
     * certain: the app did not call it a group, and its title is one of the
     * names speaking in it. Anyone else speaking there is the person themselves.
     */
    fun oneToOneWith(groupFlag: Boolean, convTitle: String?, plainTitle: String, names: Collection<String>): String? {
        if (groupFlag) return null
        val t = convTitle?.takeIf { it.isNotBlank() } ?: plainTitle
        return t.takeIf { it.isNotBlank() && it in names }
    }

    /**
     * Is this message the person's own? Yes when it names no sender (the
     * messaging layout's way of saying "the user"), when its sender is the
     * layout's own user (by name, key or address), when the sender is called
     * "You", or when the chat is one-to-one with someone else ([oneToOneWith]).
     */
    fun isSelf(s: Sender, user: Sender, oneToOneWith: String? = null): Boolean {
        if (!s.hasPerson) return true
        val n = s.name?.trim().orEmpty()
        val me = user.name?.trim().orEmpty()
        if (n.isNotEmpty() && n == me) return true
        if (!s.key.isNullOrEmpty() && s.key == user.key) return true
        if (!s.uri.isNullOrEmpty() && s.uri == user.uri) return true
        if (n.lowercase() in youWords) return true
        if (n.isEmpty()) return false
        return oneToOneWith != null && n != oneToOneWith
    }

    // ── a message that was changed or taken back ────────────────────────────

    /** One message as a notification listed it. */
    data class Sig(val time: Long, val sender: String, val text: String, val out: Boolean)

    private val tombstones = setOf(
        "this message was deleted", "you deleted this message", "message deleted",
        "diese nachricht wurde gelöscht", "du hast diese nachricht gelöscht",
        "ce message a été supprimé", "vous avez supprimé ce message",
        "este mensaje fue eliminado", "se eliminó este mensaje", "eliminaste este mensaje",
        "questo messaggio è stato eliminato", "hai eliminato questo messaggio",
        "esta mensagem foi apagada", "mensagem apagada", "você apagou esta mensagem",
        "dit bericht is verwijderd", "je hebt dit bericht verwijderd",
    )

    /** The words an app puts where a message used to be once its sender deleted it. */
    fun isTombstone(text: String): Boolean =
        text.trim().trimStart { !it.isLetter() }.trimEnd('.', ' ', '‎', '‏').lowercase() in tombstones

    /**
     * What a fresh posting of a conversation that was already up says about
     * its earlier messages:
     *  [gone] — were listed, are not any more, and did not merely scroll out: deleted by their sender;
     *  [reworded] — the same message (same sender, same instant) with other words: edited (old to new);
     *  [stoodIn] — messages of the new posting that are only the app's "this message was deleted" in place of one in [gone], and must not be kept as messages.
     */
    class Change(val gone: List<Sig>, val reworded: List<Pair<Sig, Sig>>, val stoodIn: List<Sig>) {
        val nothing get() = gone.isEmpty() && reworded.isEmpty() && stoodIn.isEmpty()
    }

    fun compare(prev: List<Sig>, now: List<Sig>): Change {
        if (prev.isEmpty() || now.isEmpty()) return Change(emptyList(), emptyList(), emptyList())
        val nowSet = now.toSet(); val prevSet = prev.toSet()
        val missing = prev.filter { it !in nowSet }
        val added = now.filter { it !in prevSet }.toMutableList()
        val gone = ArrayList<Sig>(); val reworded = ArrayList<Pair<Sig, Sig>>(); val stoodIn = ArrayList<Sig>()
        val unexplained = ArrayList<Sig>()
        for (m in missing) {
            val twin = added.firstOrNull { it.time == m.time && it.sender == m.sender && it.out == m.out }
            if (twin == null) { unexplained += m; continue }
            added.remove(twin)
            if (isTombstone(twin.text)) { gone += m; stoodIn += twin } else reworded += m to twin
        }
        // A list is only so long: with new messages at its end, older ones leave at its start — that is scrolling,
        // not deleting. With nothing new, or for a message from inside the span still shown, it was taken back.
        val oldestShown = now.minOf { it.time }
        for (m in unexplained) if (added.isEmpty() || m.time > oldestShown) gone += m
        return Change(gone, reworded, stoodIn)
    }

    /** The person has answered (here, in the app, or on another device): the newest message a posting lists is their own. */
    fun answered(posting: List<Sig>): Boolean = posting.maxByOrNull { it.time }?.out == true

    // ── a notification going away ───────────────────────────────────────────

    // android.service.notification.NotificationListenerService.REASON_*
    const val REASON_CLICK = 1
    const val REASON_CANCEL = 2
    const val REASON_CANCEL_ALL = 3
    const val REASON_APP_CANCEL = 8
    const val REASON_APP_CANCEL_ALL = 9
    const val REASON_LISTENER_CANCEL = 10
    const val REASON_LISTENER_CANCEL_ALL = 11
    const val REASON_GROUP_SUMMARY_CANCELED = 12
    /** Not an Android reason: eumessages took it down itself (how a summary's going is remembered when it was ours). */
    const val OURS = -1

    /** Did the app itself (or a tap that opened it) take the notification down? That is "read there". */
    private fun readReason(reason: Int) = reason == REASON_CLICK || reason == REASON_APP_CANCEL || reason == REASON_APP_CANCEL_ALL

    /**
     * Does a conversation's notification going away mean it was read in its
     * app (opened there, or read on another device and withdrawn)?
     * A swipe ([REASON_CANCEL], [REASON_CANCEL_ALL]) is not reading, nor is
     * eumessages' own taking-down. When it went because its group's summary
     * went, the summary's own reason decides ([summaryReason], null = not seen).
     */
    fun removalReads(reason: Int, summaryReason: Int? = null): Boolean = when {
        readReason(reason) -> true
        reason == REASON_GROUP_SUMMARY_CANCELED -> summaryReason != null && readReason(summaryReason)
        else -> false
    }

    /** Worth waiting a moment for (the summary's reason may arrive after its children's)? */
    fun removalMayRead(reason: Int): Boolean = readReason(reason) || reason == REASON_GROUP_SUMMARY_CANCELED

    /**
     * READ ELSEWHERE — the whole decision, when a conversation's notification goes:
     *  · [ours] (eumessages took it down: "take the apps' own down", only in the bell) — never;
     *  · the app withdrew it, or it was tapped open ([REASON_APP_CANCEL], [REASON_CLICK]) — read there, or on another
     *    device (an app takes a chat's notification down when the chat is read anywhere);
     *  · its group's summary went: as the summary went ([summaryReason]; [OURS] when eumessages took that down);
     *  · a swipe, "clear all", or ANOTHER listener taking it down ([REASON_LISTENER_CANCEL] not ours: a watch's
     *    companion app passing on a swipe on the watch looks exactly like this) — not reading.
     * [removedAt] and [postedSince]: the app took it down only to post the conversation afresh (often under another
     * notification) — when the same conversation was posted again after it went, nothing was read.
     */
    fun readElsewhere(reason: Int, ours: Boolean, summaryReason: Int? = null, removedAt: Long = 0, postedSince: Long? = null): Boolean =
        !ours && removalReads(reason, summaryReason) && (postedSince == null || postedSince < removedAt)

    /**
     * What a conversation's unread count becomes when one of its notifications goes; null = leave it.
     *
     * A chat app shows a conversation as ONE notification listing its unread run ([styled]): it going (and the
     * conversation not posted again since, [readElsewhere]) reads the whole conversation — unless another
     * notification of the same conversation is still up ([stillListed] = the messages the others list).
     *
     * A mail app (and any app without the messaging layout) shows each message as its own notification, and
     * eumessages files a sender's mails as one conversation: reading one of two mails from the same sender takes
     * one notification down and leaves the other. What is still up is what is still unread — at most
     * [stillListed]; nothing still up = all read. (A mail app that refreshes its remaining notifications at the
     * same moment counts here as still up, not as "posted again"; one that took it down to post a NEW message,
     * [newsSince], read nothing.)
     */
    fun unreadAfterRemoval(
        unread: Int, reason: Int, ours: Boolean, summaryReason: Int?, removedAt: Long, postedSince: Long?,
        styled: Boolean, stillListed: Int, newsSince: Long? = null,
    ): Int? {
        if (ours || !removalReads(reason, summaryReason)) return null
        if (styled) return if (readElsewhere(reason, false, summaryReason, removedAt, postedSince) && stillListed <= 0) 0 else null
        // an app that takes the old message's notification down to post the new one has read nothing ([newsSince] = a new message came since)
        if (newsSince != null && newsSince >= removedAt) return null
        val left = if (stillListed <= 0) 0 else minOf(unread, stillListed)
        return left.takeIf { it < unread }
    }

    // ── marking read in the app ─────────────────────────────────────────────

    // androidx.core.app.NotificationCompat.Action.SEMANTIC_ACTION_MARK_AS_READ
    const val SEMANTIC_MARK_AS_READ = 2

    private val readWords = setOf(
        "mark as read", "mark read", "mark as seen", "mark seen", "seen", "read",
        "als gelesen markieren", "gelesen", "marquer comme lu", "marquer lu", "lu",
        "marcar como leído", "marcar como leido", "leído", "segna come letto", "letto",
        "marcar como lido", "lido", "als gelezen markeren", "markeren als gelezen", "gelezen",
        "прочитано", "отметить как прочитанное",
    )

    /**
     * The notification's own "mark as read" button: the one the app marks so (a car's screen presses it), or —
     * mail apps mostly don't mark it — one whose label says exactly that ("Mark read", "Seen", "Als gelesen
     * markieren"). A button that takes typed text, or that declares another meaning, never is.
     */
    fun readButton(title: String?, semantic: Int, takesText: Boolean): Boolean {
        if (takesText) return false
        if (semantic == SEMANTIC_MARK_AS_READ) return true
        if (semantic != SEMANTIC_NONE) return false
        return title?.trim()?.trimEnd('.', '!')?.lowercase() in readWords
    }

    // ── a digest is not a message ───────────────────────────────────────────

    private val countTitle = Regex("""^\d+\s+\p{L}.*""")

    /**
     * "3 new messages" over a list of lines (the inbox layout): an app's digest of several messages, not a message
     * from someone called "3 new messages". (A group's summary is already passed over; this is the digest an app
     * posts as an ordinary notification.) [hasLines] = it lists lines in the inbox layout.
     */
    fun isDigest(title: String, hasLines: Boolean): Boolean = hasLines && countTitle.matches(title.trim())

    // ── reacting ────────────────────────────────────────────────────────────

    // androidx.core.app.NotificationCompat.Action.SEMANTIC_ACTION_*
    const val SEMANTIC_NONE = 0
    const val SEMANTIC_THUMBS_UP = 8
    const val SEMANTIC_THUMBS_DOWN = 9

    private val reactWords = setOf(
        "like", "react", "love", "thumbs up", "gefällt mir", "reagieren", "j'aime", "j’aime", "réagir", "me gusta", "reaccionar",
        "curtir", "reagir", "mi piace", "reagisci", "vind ik leuk", "reageren", "нравится",
    )

    /**
     * A notification's own button that REACTS (it exists in some apps: a 👍 under the message, an action marked
     * "thumbs up"): its label, or null when the button is anything else. A button that takes typed text is a reply,
     * never a reaction; one with another declared meaning (read, mute, delete, call) is not one either.
     */
    fun reactionButton(title: String?, semantic: Int, takesText: Boolean): String? {
        if (takesText) return null
        val t = title?.trim().orEmpty()
        if (semantic == SEMANTIC_THUMBS_UP) return t.ifEmpty { "👍" }
        if (semantic == SEMANTIC_THUMBS_DOWN) return t.ifEmpty { "👎" }
        if (semantic != SEMANTIC_NONE || t.isEmpty()) return null
        if (com.eumeter.common.Reactions.isEmoji(t)) return t
        val low = t.lowercase()
        return t.takeIf { low in reactWords || reactWords.any { low.startsWith("$it ") && low.length <= it.length + 4 } }
    }


    // ── messages and emails ─────────────────────────────────────────────────

    // The same reading as eumeter's bell (euhome), so the two never disagree: eu-common's NotifBell.
    const val MESSAGES = com.eumeter.common.NotifBell.MESSAGES
    const val EMAILS = com.eumeter.common.NotifBell.EMAILS

    /** Mail apps, for the ones that do not file their notifications under "email". */
    val mailApps: Set<String> get() = com.eumeter.common.NotifBell.mailApps

    /** Mail or message: what the notification files itself under, else what the app is. A chat inside a mail app says "msg" and is a message. */
    fun kind(pkg: String, category: String?): Int = com.eumeter.common.NotifBell.kind(pkg, category)

    /**
     * Is a notification of [kind] taken at all? Only while its category is
     * switched on. Off means not recorded: nothing of it is written to the
     * store, and nothing is filled in afterwards — switching the category
     * back on records from then. What was recorded before stays, hidden.
     */
    fun taken(kind: Int, messagesOn: Boolean, emailsOn: Boolean): Boolean = if (kind == EMAILS) emailsOn else messagesOn

    /** Why a notification of a switched-off category was passed over (the "Notifications passed over" page; it holds no message text). */
    fun offReason(kind: Int): String = if (kind == EMAILS) "Emails are switched off." else "Messages are switched off."

    // ── communities ─────────────────────────────────────────────────────────

    /** A group's title read as "community, then group". */
    data class Community(val community: String, val group: String, val announcements: Boolean)

    private val communitySeparators = listOf(" › ", " > ", ": ")
    private val announcementWords = setOf("announcements", "ankündigungen", "annonces", "anuncios", "avisos", "annunci", "aankondigingen", "mededelingen")

    /** "Community: Group" (or with › between): both parts, or null when the title is not of that form. */
    fun community(title: String): Community? {
        for (sep in communitySeparators) {
            val i = title.indexOf(sep)
            if (i <= 0) continue
            val a = title.substring(0, i).trim(); val b = title.substring(i + sep.length).trim()
            if (a.isEmpty() || b.isEmpty()) continue
            return Community(a, b, b.lowercase() in announcementWords)
        }
        return null
    }

    /**
     * The community to file a group under, when the notification tells:
     * its title has the form above AND something confirms the first part is
     * a community rather than a colon in a name — it is the announcements
     * group, the app wrote the community under the conversation
     * ([context]), or another group of the same app has the same first part.
     * Null = nothing is filed; the person can still group it by hand.
     */
    fun fileUnder(title: String, context: String, otherGroupTitles: Collection<String>): String? {
        val c = community(title) ?: return null
        val confirmed = c.announcements || context.trim().equals(c.community, ignoreCase = true) ||
            otherGroupTitles.any { community(it)?.community == c.community }
        return c.community.takeIf { confirmed }
    }
}
