package com.eumeter.desk

import com.eumeter.desk.TabWire.How
import com.eumeter.desk.TabWire.Lease
import com.eumeter.desk.TabWire.Say
import org.json.JSONObject

/**
 * THE OWNER'S SIDE OF SHARED TABS (docs/SHARED_TABS.md): which of this app's
 * tabs are at home and which are lent, and to whom. A tab is in exactly one
 * place; the app keeps its state, its unsaved typing and its window
 * throughout, so nothing is ever open for editing twice.
 *
 * Plain rules, no window and no socket in it: the app hands every `tab` line
 * to [answer] (from its FamilySocket handler) and calls [tick] every few
 * seconds; what must happen on screen comes back through the callbacks.
 * [tell] speaks to a host and may take a moment: it is never called while
 * the lock is held.
 */
class TabLender(
    private val owner: String,
    /** What this app can do with a page of its own. */
    @Volatile var hows: Set<How> = setOf(How.LINK),
    private val now: () -> Long = System::currentTimeMillis,
    private val key: () -> String = TabWire::key,
    /** Speaks to [host]; false when it isn't there. */
    private val tell: (host: String, say: JSONObject) -> Boolean = { host, o -> FamilySocket.ask(TabDoor.socket(host), o)?.optBoolean("ok") == true },
    /** The page of [tab] for its new place: its window's X id, or 0. Null: it cannot be lent now. */
    private val lend: (tab: String, host: String, how: How) -> Long? = { _, _, _ -> 0L },
    /** The host says where the page of [tab] stands. */
    private val place: (tab: String, at: TabWire.Place) -> Unit = { _, _ -> },
    /** [tab] is home again. */
    private val home: (tab: String, why: Why) -> Unit = { _, _ -> },
    /** The person clicked notification [id] the host showed for [tab] (the host has come forward with it chosen). */
    private val clicked: (tab: String, id: String) -> Unit = { _, _ -> },
) {
    /** [CLOSED_THERE]: the person closed it in the host, so it closes (asking first when it has something unsaved). */
    enum class Why { GIVEN_BACK, CLOSED_THERE, RECALLED, HOST_GONE, QUIT_TO_OTHER_WINDOW, QUIT_TO_OWN_WINDOW }

    /**
     * WHERE A LENT TAB GOES WHEN ITS OWNER IS QUIT. The one place this choice is made (Jim, 2026-11-25, provisional:
     * to be revisited with people's feedback): into another window of the app when one is open, else into its own
     * window, minimised.
     */
    object OnQuit {
        fun goes(otherWindowOpen: Boolean): Why = if (otherWindowOpen) Why.QUIT_TO_OTHER_WINDOW else Why.QUIT_TO_OWN_WINDOW
    }

    data class Tab(val id: String, val link: String, val title: String)
    private class Lent(val host: String, val lease: String, val how: How, var until: Long)
    private class Ticket(val tab: String, val until: Long)

    private val tabs = LinkedHashMap<String, Tab>()
    private val lent = HashMap<String, Lent>()
    private val tickets = HashMap<String, Ticket>()
    private val pins = HashMap<String, Pair<String, String>>()   // key → (tab, host)

    /** A tab that may be handed over (again with another title or link when they change). False when it is not well formed. */
    fun offer(tab: Tab): Boolean {
        val ok = TabWire.isTab(tab.id) && TabWire.link(tab.link, owner) != null
        if (!ok) return false
        val t = tab.copy(title = TabWire.title(tab.title))
        val (was, at) = synchronized(this) { tabs.put(t.id, t) to lent[t.id] }
        if (at != null && was?.title != t.title) tell(at.host, TabWire.json(Say.Said(t.id, at.lease, t.title)))
        return true
    }

    /** The person began to drag [tab], or chose "Move to…": a ticket for the one who takes it. Null: not here to give. */
    @Synchronized
    fun ticket(tab: String): String? {
        if (tab !in tabs || lent.containsKey(tab)) return null
        val t = now()
        tickets.values.removeIf { it.until < t || it.tab == tab }
        return key().also { tickets[it] = Ticket(tab, t + TabWire.TICKET_MS) }
    }

    /** The drag ended on nothing. */
    @Synchronized
    fun cancel(ticket: String) { tickets.remove(ticket) }

    /** The tabs that may be handed over (euhome's list). */
    @Synchronized
    fun tabs(): List<Tab> = tabs.values.toList()

    /** Where [tab] is: the host's name, or null at home. */
    @Synchronized
    fun hostOf(tab: String): String? = lent[tab]?.host

    /** The answer to one `tab` line; null when it isn't one the owner answers. */
    fun answer(req: JSONObject): JSONObject? {
        val say = TabWire.parse(req) ?: return FamilySocket.err("bad tab")
        return when (say) {
            is Say.Take -> {
                val tab = synchronized(this) { tickets.remove(say.ticket)?.takeIf { it.until >= now() }?.tab }
                if (tab != null) return give(tab, say.host, say.hows)
                // dragged on from the host it is in, which handed over its lease
                val (from, was) = synchronized(this) {
                    lent.entries.firstOrNull { it.value.lease == say.ticket && it.value.until >= now() && it.value.host != say.host }
                        ?.let { it.key to it.value }?.also { lent.remove(it.first) }
                } ?: return FamilySocket.err("no ticket")
                tell(was.host, TabWire.json(Say.Recall(from, was.lease)))
                give(from, say.host, say.hows).also { if (!it.optBoolean("ok")) home(from, Why.GIVEN_BACK) }
            }
            is Say.Wake -> {
                val tab = synchronized(this) { pins[say.pin]?.takeIf { it.second == say.host }?.first } ?: return FamilySocket.err("no pin")
                give(tab, say.host, say.hows)
            }
            is Say.Here -> synchronized(this) {
                val l = held(say.tab, say.lease) ?: return FamilySocket.err("no lease")
                l.until = now() + TabWire.LEASE_MS
                FamilySocket.ok(owner)
            }
            is Say.Placed -> {
                synchronized(this) { held(say.tab, say.lease) } ?: return FamilySocket.err("no lease")
                place(say.tab, say.place)
                FamilySocket.ok(owner)
            }
            is Say.Pinned -> synchronized(this) {
                val l = held(say.tab, say.lease) ?: return FamilySocket.err("no lease")
                pins.values.removeIf { it.first == say.tab && it.second == l.host }
                if (!say.on) FamilySocket.ok(owner)
                else key().let { pins[it] = say.tab to l.host; FamilySocket.ok(owner).put("pin", it) }
            }
            is Say.Clicked -> {
                synchronized(this) { held(say.tab, say.lease) } ?: return FamilySocket.err("no lease")
                clicked(say.tab, say.id)
                FamilySocket.ok(owner)
            }
            is Say.Back -> {
                synchronized(this) { held(say.tab, say.lease) ?: return FamilySocket.err("no lease"); lent.remove(say.tab) }
                home(say.tab, if (say.close) Why.CLOSED_THERE else Why.GIVEN_BACK)
                FamilySocket.ok(owner)
            }
            else -> null
        }
    }

    private fun give(tab: String, host: String, theirs: Set<How>): JSONObject {
        if (host == owner) return FamilySocket.err("own tab")
        val how = How.best(hows, theirs)
        val (t, l) = synchronized(this) {
            val t = tabs[tab] ?: return FamilySocket.err("closed")
            lent[tab]?.let { if (it.until >= now()) return FamilySocket.err("elsewhere").put("host", it.host) }
            val l = Lent(host, key(), how, now() + TabWire.LEASE_MS)
            lent[tab] = l      // taken before the window is asked for: two hosts at once, one gets it
            t to l
        }
        val window = runCatching { lend(tab, host, how) }.getOrNull()
        if (window == null) {
            synchronized(this) { if (lent[tab] === l) lent.remove(tab) }
            return FamilySocket.err("not now")
        }
        return Lease(tab, owner, l.lease, t.link, t.title, how, window).json()
    }

    private fun held(tab: String, lease: String): Lent? = lent[tab]?.takeIf { it.lease == lease }

    /** A drag of this app's own tab was dropped on this app: a lent one comes home (true); one never lent stays as it is. */
    fun droppedHome(d: TabWire.Drag): Boolean {
        if (d.owner != owner) return false
        val mine = synchronized(this) { lent[d.tab]?.lease == d.ticket }
        return if (mine) recall(d.tab) else { cancel(d.ticket); false }
    }

    /** The lease [tab] is lent under, or null at home. */
    @Synchronized
    fun leaseOf(tab: String): String? = lent[tab]?.lease

    /** The person wants it home (its tab pressed in the owner). True when it was away. */
    fun recall(tab: String): Boolean {
        val l = synchronized(this) { lent.remove(tab) } ?: return false
        tell(l.host, TabWire.json(Say.Recall(tab, l.lease)))     // a host that isn't there has nothing to take down
        home(tab, Why.RECALLED)
        return true
    }

    /** Something new in [tab] while it is lent ([on]), or no longer: its host's tab wears the family's orb (TabWire `badge`). */
    fun badge(tab: String, on: Boolean) {
        val l = synchronized(this) { lent[tab] } ?: return
        tell(l.host, TabWire.json(Say.Badge(tab, l.lease, on)))
    }

    /**
     * A notification of this app's while [tab] is lent: the host shows it as its own (TabWire `notify`). True when it
     * did; false when [tab] is not lent or the host did not (an older host, gone): the caller then stays silent.
     */
    fun notify(tab: String, id: String, title: String, body: String, urgent: Boolean, sub: String? = null): Boolean {
        val l = synchronized(this) { lent[tab] } ?: return false
        return tell(l.host, TabWire.json(Say.Notify(tab, l.lease, id, TabWire.title(title), TabWire.body(body), urgent, sub)))
    }

    /** That thing was seen here: the host takes its notification down. */
    fun unnotify(tab: String, id: String) {
        val l = synchronized(this) { lent[tab] } ?: return
        tell(l.host, TabWire.json(Say.Unnotify(tab, l.lease, id)))
    }

    /** [tab] is closed for good. */
    fun close(tab: String) {
        val l = synchronized(this) {
            tabs.remove(tab)
            tickets.values.removeIf { it.tab == tab }
            pins.values.removeIf { it.first == tab }
            lent.remove(tab)
        } ?: return
        tell(l.host, TabWire.json(Say.Closed(tab, l.lease, asleep = false)))
    }

    /**
     * The person quits this app while tabs are lent: each comes back, by [OnQuit], so the app stays open for as long
     * as one did. The hosts are told (a pinned tab sleeps there). How many came back.
     */
    fun quitting(otherWindowOpen: Boolean): Int {
        val all = synchronized(this) { lent.toMap().also { lent.clear() } }
        all.forEach { (tab, l) ->
            tell(l.host, TabWire.json(Say.Closed(tab, l.lease, asleep = true)))
            home(tab, OnQuit.goes(otherWindowOpen))
        }
        return all.size
    }

    /** The program is ending whatever anybody wants (logout, a kill): the hosts are told. Pins stay (the app keeps them, [pinned]). */
    fun ending() {
        val all = synchronized(this) { lent.toMap().also { lent.clear() } }
        all.forEach { (tab, l) -> tell(l.host, TabWire.json(Say.Closed(tab, l.lease, asleep = true))) }
    }

    /** A host that went without a word gives its tabs back by not saying `here`. */
    fun tick() {
        val t = now()
        val gone = synchronized(this) { lent.filterValues { it.until < t }.keys.toList().onEach { lent.remove(it) } }
        gone.forEach { home(it, Why.HOST_GONE) }
    }

    /** The pins, to keep between runs: key → (tab, host). */
    @get:Synchronized
    var pinned: Map<String, Pair<String, String>>
        get() = pins.toMap()
        @Synchronized set(v) { pins.clear(); v.forEach { (k, p) -> if (TabWire.isKey(k) && TabWire.isTab(p.first) && TabWire.isApp(p.second)) pins[k] = p } }
}
