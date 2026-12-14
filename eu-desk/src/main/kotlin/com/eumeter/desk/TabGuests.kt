package com.eumeter.desk

import com.eumeter.desk.TabWire.How
import com.eumeter.desk.TabWire.Lease
import com.eumeter.desk.TabWire.Say
import org.json.JSONObject

/**
 * THE HOST'S SIDE OF SHARED TABS (docs/SHARED_TABS.md): other family apps'
 * tabs shown in this app's strip. The host holds a place and a title, never
 * the page's content. Plain rules, no window in it; [ask] speaks to an owner
 * and is never called while the lock is held.
 */
class TabGuests(
    private val host: String,
    @Volatile var hows: Set<How> = setOf(How.LINK),
    private val ask: (owner: String, say: JSONObject) -> JSONObject? = { owner, o -> FamilySocket.ask(TabDoor.socket(owner), o, 5_000) },
    /** [guest] appeared, changed or fell asleep. */
    private val changed: (guest: Guest) -> Unit = {},
    /** Its tab goes from the strip. */
    private val removed: (guest: Guest, why: Gone) -> Unit = { _, _ -> },
    /** A guest's notification, to be shown as this app's own (TabWire `notify`); true when it was. */
    private val notified: (guest: Guest, n: Say.Notify) -> Boolean = { _, _ -> false },
    /** A guest's notification taken down (TabWire `unnotify`). */
    private val unnotified: (guest: Guest, id: String) -> Unit = { _, _ -> },
) {
    enum class Gone { GIVEN_BACK, RECALLED, CLOSED, OWNER_GONE }

    /** [asleep]: pinned here while its owner is not running; pressing it wakes the owner ([wake]). */
    data class Guest(val owner: String, val tab: String, val link: String, val title: String, val how: How, val lease: String, val window: Long, val pin: String? = null, val asleep: Boolean = false, val badge: Boolean = false,
                     /** The owner's own tabs inside its page, each a tab of the strip here (TabWire `tabs`); empty: the guest is one tab. */
                     val subs: List<TabWire.Sub> = emptyList())

    private val guests = LinkedHashMap<String, Guest>()
    private fun id(owner: String, tab: String) = "$owner $tab"

    @get:Synchronized
    val all: List<Guest> get() = guests.values.toList()

    /** A drag was dropped on the strip. The guest, or null (lapsed, refused, its owner gone): the drop did nothing. */
    fun take(dragged: String?): Guest? {
        val d = TabWire.Drag.parse(dragged) ?: return null
        if (d.owner == host) return null
        // (`mirror`: an owner with tabs of its own inside its page shows them as tabs here, not as a strip in the page)
        val l = Lease.parse(ask(d.owner, TabWire.json(Say.Take(d.ticket, host, hows)).put("mirror", true)), d.owner) ?: return null
        if (l.tab != d.tab) { ask(d.owner, TabWire.json(Say.Back(l.tab, l.lease))); return null }
        return put(l, pin = null)
    }

    /**
     * A GUEST CLOSED HERE IS WANTED BACK (Ctrl+Shift+T, docs/SHARED_TABS.md §30): its owner, started first by the caller
     * when it had gone, is asked for that tab again ([TabDoor] `again`) and what it hands over is taken as a drop is.
     * Null: the owner cannot give it (it isn't there, it is an older build, the tab is gone for good or is shown
     * somewhere else): nothing comes, and nothing else is opened in its place.
     */
    fun again(owner: String, tab: String, link: String, title: String): Guest? {
        if (owner == host || !TabWire.isApp(owner)) return null
        val a = ask(owner, JSONObject().put("op", TabWire.OP).put("v", TabWire.VERSION).put("act", "again").put("tab", tab).put("link", link).put("title", title).put("host", host))
        val d = TabWire.Drag.parse(a?.optString("drag"))?.takeIf { it.owner == owner } ?: return null
        return take(d.text())
    }

    /** A sleeping tab pressed, its owner started first by the caller. Null: it could not be woken, the tab stays asleep. */
    fun wake(owner: String, tab: String): Guest? {
        val g = synchronized(this) { guests[id(owner, tab)] }?.takeIf { it.asleep } ?: return null
        val l = Lease.parse(ask(owner, TabWire.json(Say.Wake(g.pin ?: return null, host, hows)).put("mirror", true)), owner)?.takeIf { it.tab == tab } ?: return null
        return put(l, g.pin)
    }

    private fun put(l: Lease, pin: String?): Guest {
        val g = Guest(l.owner, l.tab, l.link, l.title, if (l.how in hows) l.how else How.LINK, l.lease, l.window, pin)
        synchronized(this) { guests[id(l.owner, l.tab)] = g }
        changed(g)
        return g
    }

    /** Pinned here, or no longer. False when the owner did not agree. */
    fun pin(owner: String, tab: String, on: Boolean): Boolean {
        val g = synchronized(this) { guests[id(owner, tab)] } ?: return false
        if (g.asleep) { if (!on) drop(g, Gone.CLOSED); return !on }
        val a = ask(owner, TabWire.json(Say.Pinned(tab, g.lease, on)))?.takeIf { it.optBoolean("ok") } ?: return false
        val key = a.optString("pin").takeIf { on && TabWire.isKey(it) }
        if (on && key == null) return false
        update(owner, tab) { it.copy(pin = key) }
        return true
    }

    /** Where the page of a guest stands (and whether it is in view): told to its owner. */
    fun place(owner: String, tab: String, at: TabWire.Place) {
        val g = synchronized(this) { guests[id(owner, tab)] }?.takeUnless { it.asleep } ?: return
        ask(owner, TabWire.json(Say.Placed(tab, g.lease, at)))
    }

    /** What dragging a guest's tab on carries: its lease, which its owner (or another host) takes. */
    fun drag(owner: String, tab: String): TabWire.Drag? =
        synchronized(this) { guests[id(owner, tab)] }?.takeUnless { it.asleep }?.let { TabWire.Drag(owner, tab, it.lease) }

    /** Given back, or closed here ([close]): it goes home, or closes there. The owner not being there changes nothing: there is nothing to keep. */
    fun giveBack(owner: String, tab: String, close: Boolean = false) {
        val g = synchronized(this) { guests.remove(id(owner, tab)) } ?: return
        if (!g.asleep) ask(owner, TabWire.json(Say.Back(tab, g.lease, close)))
        removed(g, if (close) Gone.CLOSED else Gone.GIVEN_BACK)
    }

    /** Closed in its owner as its ✕ would, but kept here asleep, being pinned (the window closed while the app goes on, §25). */
    fun closeAsleep(owner: String, tab: String) {
        val g = synchronized(this) { guests[id(owner, tab)] }?.takeUnless { it.asleep } ?: return
        ask(owner, TabWire.json(Say.Back(tab, g.lease, true)))
        update(owner, tab) { it.copy(asleep = true, window = 0L, badge = false, subs = emptyList()) }
    }

    /** One of the guest's own tabs chosen ([act] pick), closed (shut) here, or a new one asked for (new, [sub] null). */
    fun sub(owner: String, tab: String, act: String, sub: String?) {
        val g = synchronized(this) { guests[id(owner, tab)] }?.takeUnless { it.asleep } ?: return
        ask(owner, TabWire.sub(act, tab, g.lease, sub))
    }

    /** The person clicked a notification shown for the guest ([TabWire] `clicked`): its owner opens what it was about. */
    fun clicked(owner: String, tab: String, id: String) {
        val g = synchronized(this) { guests[id(owner, tab)] }?.takeUnless { it.asleep } ?: return
        ask(owner, TabWire.json(Say.Clicked(tab, g.lease, id)))
    }

    /** The person looked at the guest (chose its tab): its orb goes. */
    fun seen(owner: String, tab: String) {
        if (synchronized(this) { guests[id(owner, tab)]?.badge } == true) update(owner, tab) { it.copy(badge = false) }
    }

    /**
     * This app's window is closing (or the app quits): CLOSING A WINDOW CLOSES WHAT IS IN IT (docs/SHARED_TABS.md §25, Jim
     * 2026-12-02): every guest that is awake is closed in its owner, exactly as its tab's ✕ would ([close], the owner then
     * closes when that was all it had); [close] false: each goes home instead (the window is only made again). What sleeps
     * or is pinned is kept by the caller ([all] first).
     */
    fun closing(close: Boolean = true) { all.forEach { if (!it.asleep) giveBack(it.owner, it.tab, close) } }

    /** Pinned tabs of an earlier run come back asleep. */
    fun restore(kept: List<Guest>) {
        kept.filter { TabWire.isApp(it.owner) && it.owner != host && TabWire.isTab(it.tab) && TabWire.isKey(it.pin) && TabWire.link(it.link, it.owner) != null }
            .forEach { k -> val g = k.copy(title = TabWire.title(k.title), asleep = true, window = 0L); synchronized(this) { guests[id(g.owner, g.tab)] = g }; changed(g) }
    }

    /** Every [TabWire.HERE_MS]: still shown. An owner that went without a word: its pinned tabs sleep, the others go. */
    fun tick() {
        all.filterNot { it.asleep }.forEach { g ->
            val a = ask(g.owner, TabWire.json(Say.Here(g.tab, g.lease)))
            if (a != null && a.optBoolean("ok")) return@forEach
            // no answer: the owner is gone (or too slow once; the next `here` of a living owner is refused as lapsed only after LEASE_MS)
            if (a == null && missed.merge(id(g.owner, g.tab), 1, Int::plus)!! < MISSES) return@forEach
            missed.remove(id(g.owner, g.tab))
            sleepOrGo(g, Gone.OWNER_GONE)
        }
        val awake = all.filterNot { it.asleep }.map { id(it.owner, it.tab) }.toSet()
        missed.keys.retainAll(awake)
    }
    private val missed = java.util.concurrent.ConcurrentHashMap<String, Int>()

    /** The answer to one `tab` line from an owner; null when it isn't one the host answers. */
    fun answer(req: JSONObject): JSONObject? = when (val say = TabWire.parse(req)) {
        null -> FamilySocket.err("bad tab")
        is Say.Recall -> held(say.tab, say.lease)?.let { drop(it, Gone.RECALLED); FamilySocket.ok(host) } ?: FamilySocket.err("no lease")
        is Say.Said -> held(say.tab, say.lease)?.let { g -> update(g.owner, g.tab) { it.copy(title = say.title.ifEmpty { it.title }) }; FamilySocket.ok(host) } ?: FamilySocket.err("no lease")
        is Say.Closed -> held(say.tab, say.lease)?.let { if (say.asleep) sleepOrGo(it, Gone.OWNER_GONE) else drop(it, Gone.CLOSED); FamilySocket.ok(host) } ?: FamilySocket.err("no lease")
        is Say.Badge -> held(say.tab, say.lease)?.let { g -> update(g.owner, g.tab) { it.copy(badge = say.on) }; FamilySocket.ok(host) } ?: FamilySocket.err("no lease")
        is Say.Notify -> held(say.tab, say.lease)?.let { g -> if (runCatching { notified(g, say) }.getOrDefault(false)) FamilySocket.ok(host) else FamilySocket.err("not shown") } ?: FamilySocket.err("no lease")
        is Say.Unnotify -> held(say.tab, say.lease)?.let { g -> runCatching { unnotified(g, say.id) }; FamilySocket.ok(host) } ?: FamilySocket.err("no lease")
        is Say.Tabs -> held(say.tab, say.lease)?.let { g -> update(g.owner, g.tab) { it.copy(subs = say.tabs) }; FamilySocket.ok(host) } ?: FamilySocket.err("no lease")
        else -> null
    }

    @Synchronized
    private fun held(tab: String, lease: String): Guest? = guests.values.firstOrNull { it.tab == tab && it.lease == lease && !it.asleep }

    private fun update(owner: String, tab: String, how: (Guest) -> Guest) {
        val g = synchronized(this) { guests[id(owner, tab)]?.let(how)?.also { guests[id(owner, tab)] = it } } ?: return
        changed(g)
    }

    private fun sleepOrGo(g: Guest, why: Gone) {
        if (g.pin != null) update(g.owner, g.tab) { it.copy(asleep = true, window = 0L) } else drop(g, why)
    }

    private fun drop(g: Guest, why: Gone) {
        synchronized(this) { guests.remove(id(g.owner, g.tab)) } ?: return
        removed(g, why)
    }

    private companion object {
        /** Unanswered `here`s before an owner counts as gone (2 × 5 s, inside its own lease of 15 s). */
        const val MISSES = 2
    }
}
