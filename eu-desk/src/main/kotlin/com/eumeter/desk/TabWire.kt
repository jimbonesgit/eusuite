package com.eumeter.desk

import com.eumeter.common.EuApps
import com.eumeter.common.EuLink
import org.json.JSONObject

/**
 * SHARED TABS, WHAT IS SAID (docs/SHARED_TABS.md): a tab of one family app
 * shown in another's tab strip. The app a tab belongs to (its OWNER) keeps
 * running and drawing it, always: the other app (the HOST) only gives it a
 * place. So a note is open once, in one program, wherever its tab sits.
 *
 * Over the family socket, one JSON line each: `{op:"tab", act:…, v:1, …}`.
 *
 *  to the owner  take   {ticket, host}        the person dropped it on the host → the lease
 *                wake   {pin, host}           a pinned tab pressed while its owner had closed → the lease
 *                here   {tab, lease}          still shown (within [LEASE_MS])
 *                pinned {tab, lease, on}      pinned in the host, or no longer → the pin's key
 *                place  {tab, lease, …}       where the page is to stand, and whether it is in view ([Place])
 *                back   {tab, lease, close}   given back: it goes home (close: the person closed it there)
 *  to the host   recall {tab, lease}          the owner wants it home (the person said so there)
 *                said   {tab, lease, title}   its title changed
 *                closed {tab, lease, asleep}  it is closed; asleep: the whole owner is closing
 *                badge  {tab, lease, on}      something new in it (a mail that came): its tab wears the family's
 *                                             orb until the person chooses it there (docs/SHARED_TABS.md §16)
 *                tabs   {tab, lease, tabs:[{id, title, on, fixed}]}   ONE ROW OF TABS: an owner with tabs of its own
 *                                             inside its page (eumail), asked to `mirror` by `take`/`wake`, says
 *                                             them; the host shows each as a tab of its strip, and asks the owner
 *  to the owner  pick / shut {tab, lease, sub}, new {tab, lease}   (that tab chosen, closed, a new one), so the
 *                                             guest's own strip is not drawn inside the host's page (Jim,
 *                                             2026-12-01: "shouldnt have its own tab row in addition")
 *  to the host   notify {tab, lease, id, title, body, urgent, sub?}   A LENT APP'S NOTIFICATION (docs/SHARED_TABS.md
 *                                             §19): an owner living only as a tab here (no window of its own) has
 *                                             the host show it, as the host's own ("eumail: New mail from Ann" from
 *                                             eubrowser); [id] is the owner's name for the thing (the same id again
 *                                             replaces it); the answer's ok says it was shown
 *                unnotify {tab, lease, id}    that thing is seen there: the host takes its notification down
 *  to the owner  clicked {tab, lease, id}     the person clicked it: the host has come forward with the tab chosen;
 *                                             the owner opens what it was about (the conversation, the mail)
 *
 * `back` with `close` is the person closing the tab there: the owner closes it, asking first about anything
 * unsaved, and when that was all the owner had open (no other tab or window), the owner closes too (Jim,
 * 2026-12-01: "if i close eumail tab and none others open it means i wanted eumail fully closed"). The host
 * closing its window, quitting or crashing is never that: the tab comes home.
 *
 * NOBODY CAN TAKE A TAB THE PERSON DID NOT HAND OVER. A ticket exists only
 * from a drag or a "Move to…" the person began in the owner, works once and
 * lapses; a pin's key exists only once the person pinned it. Every later
 * word carries the lease of that one lending; a word with an old lease is
 * refused, so a host that came back from a freeze moves nothing. A tab
 * dragged on from one host to another carries its lease as the ticket.
 *
 * WHAT A DRAG CARRIES is [MIME] alone, never text or a link: whatever the
 * person drops it on by mistake (a web page) gets nothing it can read.
 */
object TabWire {
    const val OP = "tab"
    const val VERSION = 1
    const val MIME = "application/x-eu-tab"

    /** A lending lapses when the host has not said `here` for this long; a host says it every [HERE_MS]. */
    const val LEASE_MS = 15_000L
    const val HERE_MS = 5_000L

    /** A ticket the person's drag made: long enough to carry a tab across two screens, no longer. */
    const val TICKET_MS = 60_000L

    const val MAX_TITLE = 200
    const val MAX_LINK = 4_000
    private val KEY = Regex("[A-Za-z0-9_-]{16,64}")
    private val TAB = Regex("[A-Za-z0-9._:-]{1,100}")

    fun isKey(s: String?): Boolean = s != null && KEY.matches(s)
    fun isTab(s: String?): Boolean = s != null && TAB.matches(s)
    fun isApp(s: String?): Boolean = s != null && EuApps.byName(s) != null

    /** One line a person can read: no control or direction-changing characters, not endless. */
    fun title(s: String?): String = (s ?: "")
        .map { if (it.isISOControl() || it in '‪'..'‮' || it in '⁦'..'⁩') ' ' else it }
        .joinToString("").trim().take(MAX_TITLE)

    /** The link, when it is a family link into [owner]. */
    fun link(s: String?, owner: String): EuLink? =
        s?.takeIf { it.length <= MAX_LINK }?.let { EuLink.parse(it) }?.takeIf { it.target?.name == EuApps.byName(owner)?.name && it.target != null }

    /** How the page is shown in the host (docs/SHARED_TABS.md §2), best first; a pair uses the first both know. */
    enum class How(val word: String) {
        /** The owner's window laid over the host's page by the window manager's own hand (the GNOME extension). */
        GLUED("glued"),
        /** The owner's window follows the host's, both on the X server. */
        FOLLOWS("follows"),
        /** Pictures and input over a socket. */
        DRAWN("drawn"),
        /** Only the tab: pressing it brings the owner's window forward. Every pair can do this. */
        LINK("link");

        companion object {
            fun of(s: String?): How? = entries.firstOrNull { it.word == s }
            fun best(a: Set<How>, b: Set<How>): How = entries.firstOrNull { it in a && it in b } ?: LINK
            fun read(a: org.json.JSONArray?): Set<How> =
                if (a == null) setOf(LINK) else (0 until minOf(a.length(), 10)).mapNotNull { of(a.optString(it)) }.toSet() + LINK
        }
    }

    /** What a drag carries. */
    data class Drag(val owner: String, val tab: String, val ticket: String) {
        fun text(): String = JSONObject().put("v", VERSION).put("owner", owner).put("tab", tab).put("ticket", ticket).toString()

        companion object {
            fun parse(s: String?): Drag? = runCatching {
                if (s == null || s.length > 1_000) return null
                val o = JSONObject(s)
                if (o.optInt("v") != VERSION) return null
                val d = Drag(o.optString("owner"), o.optString("tab"), o.optString("ticket"))
                d.takeIf { isApp(it.owner) && isTab(it.tab) && isKey(it.ticket) }
            }.getOrNull()
        }
    }

    /** The owner's yes: this tab, lent to this host under this lease. */
    data class Lease(val tab: String, val owner: String, val lease: String, val link: String, val title: String, val how: How, val window: Long = 0L) {
        fun json(): JSONObject = FamilySocket.ok(owner).put("tab", tab).put("lease", lease).put("link", link)
            .put("title", title).put("how", how.word).put("window", window)

        companion object {
            fun parse(o: JSONObject?, owner: String): Lease? {
                if (o == null || !o.optBoolean("ok")) return null
                val l = link(o.optString("link"), owner) ?: return null
                val tab = o.optString("tab").takeIf { isTab(it) } ?: return null
                val lease = o.optString("lease").takeIf { isKey(it) } ?: return null
                val how = How.of(o.optString("how")) ?: return null
                return Lease(tab, owner, lease, l.format(), title(o.optString("title")).ifEmpty { title(l.title()) }, how, maxOf(0L, o.optLong("window")))
            }
        }
    }

    /**
     * Where a lent page stands: so far in from the four sides of the inside of the host's window ([window], its X
     * id; 0 when it has none), in the screen's own units (a 2× screen's are half its pixels). [shown]: its tab is
     * the one in view and the window is not put away.
     */
    data class Place(val window: Long, val left: Int, val top: Int, val right: Int, val bottom: Int, val shown: Boolean) {
        fun write(o: JSONObject): JSONObject = o.put("window", window).put("left", left).put("top", top).put("right", right).put("bottom", bottom).put("shown", shown)

        companion object {
            fun read(o: JSONObject): Place? {
                fun side(k: String) = o.optInt(k, -1).takeIf { it in 0..20_000 }
                return Place(o.optLong("window").takeIf { it >= 0 } ?: return null, side("left") ?: return null, side("top") ?: return null,
                    side("right") ?: return null, side("bottom") ?: return null, o.optBoolean("shown"))
            }
        }
    }

    /** One word of the protocol, read and found well formed. */
    sealed interface Say {
        data class Take(val ticket: String, val host: String, val hows: Set<How>) : Say
        data class Wake(val pin: String, val host: String, val hows: Set<How>) : Say
        data class Here(val tab: String, val lease: String) : Say
        data class Pinned(val tab: String, val lease: String, val on: Boolean) : Say
        data class Back(val tab: String, val lease: String, val close: Boolean = false) : Say
        data class Placed(val tab: String, val lease: String, val place: Place) : Say
        data class Recall(val tab: String, val lease: String) : Say
        data class Said(val tab: String, val lease: String, val title: String) : Say
        data class Closed(val tab: String, val lease: String, val asleep: Boolean) : Say
        data class Badge(val tab: String, val lease: String, val on: Boolean) : Say
        data class Tabs(val tab: String, val lease: String, val tabs: List<Sub>) : Say
        data class Notify(val tab: String, val lease: String, val id: String, val title: String, val body: String, val urgent: Boolean, val sub: String? = null) : Say
        data class Unnotify(val tab: String, val lease: String, val id: String) : Say
        data class Clicked(val tab: String, val lease: String, val id: String) : Say
    }

    /** A notification's body: lines kept (a conversation's messages), control characters gone, not endless. */
    const val MAX_BODY = 2_000
    fun body(s: String?): String = (s ?: "").map { if (it != '\n' && (it.isISOControl() || it in '\u202a'..'\u202e' || it in '\u2066'..'\u2069')) ' ' else it }
        .joinToString("").trim().take(MAX_BODY)

    /** One of an owner's own tabs inside its lent page (ONE ROW OF TABS). [fixed]: it never closes (no ✕ while others are there). */
    data class Sub(val id: String, val title: String, val on: Boolean, val fixed: Boolean)

    /** A host's word about one of those tabs: [act] pick | shut | new. */
    fun sub(act: String, tab: String, lease: String, sub: String? = null): JSONObject =
        JSONObject().put("op", OP).put("v", VERSION).put("act", act).put("tab", tab).put("lease", lease).also { if (sub != null) it.put("sub", sub) }

    /** Null: not a word of this protocol, not whole, or of a version this one cannot read. */
    fun parse(o: JSONObject): Say? {
        if (o.optString("op") != OP || o.optInt("v") != VERSION) return null
        val tab = o.optString("tab")
        val lease = o.optString("lease")
        val host = o.optString("host")
        fun held() = isTab(tab) && isKey(lease)
        return when (o.optString("act")) {
            "take" -> o.optString("ticket").let { t -> if (isKey(t) && isApp(host)) Say.Take(t, host, How.read(o.optJSONArray("how"))) else null }
            "wake" -> o.optString("pin").let { p -> if (isKey(p) && isApp(host)) Say.Wake(p, host, How.read(o.optJSONArray("how"))) else null }
            "here" -> if (held()) Say.Here(tab, lease) else null
            "pinned" -> if (held()) Say.Pinned(tab, lease, o.optBoolean("on")) else null
            "back" -> if (held()) Say.Back(tab, lease, o.optBoolean("close")) else null
            "place" -> if (held()) Place.read(o)?.let { Say.Placed(tab, lease, it) } else null
            "recall" -> if (held()) Say.Recall(tab, lease) else null
            "said" -> if (held()) Say.Said(tab, lease, title(o.optString("title"))) else null
            "closed" -> if (held()) Say.Closed(tab, lease, o.optBoolean("asleep")) else null
            "badge" -> if (held()) Say.Badge(tab, lease, o.optBoolean("on")) else null
            "tabs" -> if (held()) o.optJSONArray("tabs")?.let { a ->
                Say.Tabs(tab, lease, (0 until minOf(a.length(), 100)).mapNotNull { a.optJSONObject(it) }
                    .filter { isTab(it.optString("id")) }.map { Sub(it.optString("id"), title(it.optString("title")), it.optBoolean("on"), it.optBoolean("fixed")) })
            } else null
            "notify" -> o.optString("id").let { id -> if (held() && isTab(id) && title(o.optString("title")).isNotEmpty())
                Say.Notify(tab, lease, id, title(o.optString("title")), body(o.optString("body")), o.optBoolean("urgent"), o.optString("sub").takeIf { isTab(it) }) else null }
            "unnotify" -> o.optString("id").let { id -> if (held() && isTab(id)) Say.Unnotify(tab, lease, id) else null }
            "clicked" -> o.optString("id").let { id -> if (held() && isTab(id)) Say.Clicked(tab, lease, id) else null }
            else -> null
        }
    }

    fun json(s: Say): JSONObject {
        val o = JSONObject().put("op", OP).put("v", VERSION)
        fun how(h: Set<How>) = org.json.JSONArray(How.entries.filter { it in h }.map { it.word })
        return when (s) {
            is Say.Take -> o.put("act", "take").put("ticket", s.ticket).put("host", s.host).put("how", how(s.hows))
            is Say.Wake -> o.put("act", "wake").put("pin", s.pin).put("host", s.host).put("how", how(s.hows))
            is Say.Here -> o.put("act", "here").put("tab", s.tab).put("lease", s.lease)
            is Say.Pinned -> o.put("act", "pinned").put("tab", s.tab).put("lease", s.lease).put("on", s.on)
            is Say.Back -> o.put("act", "back").put("tab", s.tab).put("lease", s.lease).put("close", s.close)
            is Say.Placed -> s.place.write(o.put("act", "place").put("tab", s.tab).put("lease", s.lease))
            is Say.Recall -> o.put("act", "recall").put("tab", s.tab).put("lease", s.lease)
            is Say.Said -> o.put("act", "said").put("tab", s.tab).put("lease", s.lease).put("title", s.title)
            is Say.Closed -> o.put("act", "closed").put("tab", s.tab).put("lease", s.lease).put("asleep", s.asleep)
            is Say.Badge -> o.put("act", "badge").put("tab", s.tab).put("lease", s.lease).put("on", s.on)
            is Say.Tabs -> o.put("act", "tabs").put("tab", s.tab).put("lease", s.lease)
                .put("tabs", org.json.JSONArray(s.tabs.map { JSONObject().put("id", it.id).put("title", it.title).put("on", it.on).put("fixed", it.fixed) }))
            is Say.Notify -> o.put("act", "notify").put("tab", s.tab).put("lease", s.lease).put("id", s.id).put("title", s.title).put("body", s.body)
                .put("urgent", s.urgent).also { if (s.sub != null) it.put("sub", s.sub) }
            is Say.Unnotify -> o.put("act", "unnotify").put("tab", s.tab).put("lease", s.lease).put("id", s.id)
            is Say.Clicked -> o.put("act", "clicked").put("tab", s.tab).put("lease", s.lease).put("id", s.id)
        }
    }

    private val random = java.security.SecureRandom()

    /** A fresh ticket, lease or pin key. */
    fun key(): String = ByteArray(18).also { random.nextBytes(it) }.let { java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(it) }
}
