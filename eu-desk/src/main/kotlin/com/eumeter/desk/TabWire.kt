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
    }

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
        }
    }

    private val random = java.security.SecureRandom()

    /** A fresh ticket, lease or pin key. */
    fun key(): String = ByteArray(18).also { random.nextBytes(it) }.let { java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(it) }
}
