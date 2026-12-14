package com.eumeter.look.desk

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.isPrimaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.graphics.toComposeImageBitmap
import com.eumeter.desk.EuShell
import com.eumeter.desk.FamilyOpen
import com.eumeter.desk.FamilySocket
import com.eumeter.desk.TabGuests
import com.eumeter.desk.TabWire
import com.eumeter.desk.TabWire.How
import com.eumeter.desk.X11
import com.eumeter.desk.XdgPaths
import com.eumeter.look.ClosedTabs
import com.eumeter.look.StripExtras
import org.json.JSONArray
import org.json.JSONObject
import java.awt.EventQueue
import java.awt.Frame
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * A HOST: other family apps' tabs in this app's strip (docs/SHARED_TABS.md).
 * The rules are eu-desk's [TabGuests]; this puts them on screen and speaks
 * to the owners off the UI thread, one thing at a time.
 *
 * [keep] / [kept]: the pinned guests as text, in the app's own settings.
 */
class HostTabs(val app: String, val extras: StripExtras, kept: String?, private val keep: (String) -> Unit, private val say: (String) -> Unit = {},
               /** Speaks to an owner, and starts one that is not running ([start]); a test's stand-in owner answers here instead. */
               private val ask: (owner: String, say: JSONObject) -> JSONObject? = { owner, o -> FamilySocket.ask(com.eumeter.desk.TabDoor.socket(owner), o, 5_000) },
               private val running: (owner: String) -> Boolean = { FamilySocket.isRunning(it) },
               private val starts: (owner: String) -> Boolean = { start(it) }) {
    private val lane = Executors.newSingleThreadScheduledExecutor { r -> Thread(r, "eu-$app-guests").apply { isDaemon = true } }
    private val placed = HashMap<String, Pair<String, TabWire.Place>>()   // on the lane only: what each owner was last told, under which lease

    val guests = TabGuests(app, setOf(How.LINK) + if (X11.possible()) setOf(How.FOLLOWS) else emptySet(), ask = ask,
        changed = { EventQueue.invokeLater { sync() } },
        removed = { g, _ -> if (g.how == How.GLUED) lane.execute { EuShell.drop(g.lease) }; EventQueue.invokeLater { if (extras.shown?.substringBefore('#') == id(g)) extras.shown = null; sync() } },
        notified = { g, n -> notified(g, n) },
        unnotified = { g, nid -> notes.remove("${id(g)} $nid")?.let { com.eumeter.desk.FamilyNotify.close(it) } })

    /**
     * A GUEST'S NOTIFICATION, SHOWN AS THIS APP'S OWN (docs/SHARED_TABS.md §19): the guest lives only as a tab here, so
     * "<guest>: <what>" comes from this app; clicked, this window comes forward with that tab chosen, and the guest
     * is told (it opens what it was about). The same thing again replaces the one shown.
     */
    private val notes = java.util.concurrent.ConcurrentHashMap<String, Long>()
    private fun notified(g: TabGuests.Guest, n: TabWire.Say.Notify): Boolean {
        val key = "${id(g)} ${n.id}"
        val shown = com.eumeter.desk.FamilyNotify.own(app, "${g.owner}: ${n.title}", n.body, n.urgent, replaces = notes[key] ?: 0L, click = {
            notes.remove(key)
            EventQueue.invokeLater {
                com.eumeter.desk.SelfWindow.raise()
                val now = by(id(g)) ?: return@invokeLater
                val sub = n.sub?.takeIf { s -> now.subs.any { it.id == s } } ?: now.subs.firstOrNull { it.on }?.id
                pick(if (sub != null) "${id(now)}#$sub" else id(now))
            }
            lane.execute { guests.clicked(g.owner, g.tab, n.id) }
        })
        if (shown != null) { if (notes.size > 200) notes.clear(); notes[key] = shown }
        return true
    }

    // ── ANOTHER PROGRAM'S WINDOW AS A TAB HERE (docs/SHARED_TABS.md §21, §22) ──────────────────────────────────────
    // Held by eushell (a key only this app and eushell know); its strip entry is "window <key>", among the guests. Ways in:
    // the window dragged onto the strip by its title bar (eushell `winhover` / `windrop`), the +'s right-click menu or a
    // tab's "Bring in a window…" (eushell `others` / `adopt`), another family app's strip (`offer` of owner "window",
    // eushell's ticket). Closing its tab closes the window as its own ✕ would (it may ask first; the tab stays until it has
    // gone); "Give the window back" or dragging the tab out over nothing of the family makes it its own window again.
    class Win(val key: String, val title: String, val program: String, val entry: String, val icon: String)
    private val wins = LinkedHashMap<String, Win>()        // UI thread only
    private val order = ArrayList<String>()                 // UI thread only: strip ids of the guests, in the order shown
    private val closingWins = java.util.Collections.newSetFromMap(java.util.concurrent.ConcurrentHashMap<String, Boolean>())
    private val sid = "h" + java.util.UUID.randomUUID().toString().replace("-", "").take(20)
    @Volatile private var lastStrip: IntArray? = null
    @Volatile private var stripWindow = 0L
    /** Pixels per dp of the window (eushell counts in the desktop's own, unscaled pixels). */
    @Volatile var density = 1f
    private fun winId(k: String) = "window $k"
    private fun winOf(id: String?): Win? = id?.takeIf { it.startsWith("window ") }?.let { wins[it.removePrefix("window ")] }
    private fun newKey() = java.util.UUID.randomUUID().toString().replace("-", "")

    private fun addWin(o: EuShell.Other, at: Int? = null, show: Boolean = true) {
        val w = Win(o.key, o.title, o.program, o.entry, o.icon)
        wins[w.key] = w
        val id = winId(w.key)
        order.remove(id)
        val guestsNow = extras.guests.map { it.id }.filter { it != id }
        val before = at?.let { guestsNow.getOrNull(it) }
        val i = before?.let { order.indexOf(it) }?.takeIf { it >= 0 }
        if (i != null) order.add(i, id) else order.add(id)
        sync()
        if (show) { extras.shown = id; com.eumeter.desk.SelfWindow.raise() }
    }

    private fun removeWin(key: String) {
        val id = winId(key)
        wins.remove(key) ?: return
        order.remove(id)
        closingWins.remove(key)
        if (extras.shown == id) extras.shown = null
        sync()
    }

    /** The windows to bring in (the +'s right-click menu). */
    private fun plusMenu(): List<Pair<String, () -> Unit>> {
        val list = EuShell.others() ?: return listOf("Bringing in a window needs eushell (the family's GNOME extension)" to {})
        if (list.isEmpty()) return listOf("No other program's window is open" to {})
        return list.map { o -> "Bring in: ${o.title.ifEmpty { o.program }}${if (o.program.isNotEmpty() && o.program != o.title) " — ${o.program}" else ""}" to {
            lane.execute { val a = EuShell.adopt(newKey(), o.id); EventQueue.invokeLater { if (a != null) addWin(a) else say("That window couldn't be brought in.") } }
        } }
    }

    private fun closeWin(w: Win) {
        val id = winId(w.key)
        extras.shown = id
        if (!closingWins.add(w.key)) return
        // closed by its tab here: remembered among the closed tabs, to be said when its turn comes (it cannot come back)
        fun gone() = EventQueue.invokeLater { if (wins.containsKey(w.key)) extras.closed.push(ClosedTabs.Window(placeOf(id), wins[w.key]?.title?.ifEmpty { w.program } ?: w.program)); removeWin(w.key) }
        lane.execute {
            when (EuShell.close(w.key)) {
                "gone" -> gone()
                // an eushell before 3 cannot close it: given back, never lost
                "unknown", "no" -> { EuShell.giveBack(w.key); EventQueue.invokeLater { removeWin(w.key) } }
                else -> {
                    // gone at once (most programs) or after its own question; cancelled: the tab stays
                    for (i in 0 until 40) {
                        Thread.sleep(if (i < 10) 150 else 500)
                        if (EuShell.alive(w.key)?.first == false) { gone(); return@execute }
                    }
                    closingWins.remove(w.key)
                }
            }
        }
    }

    private val heard: (JSONObject) -> Unit = { e ->
        val key = e.optString("key")
        when (e.optString("act")) {
            "winhover" -> if (e.optString("sid") == sid) EventQueue.invokeLater { extras.incoming = if (e.optBoolean("out")) null else e.optInt("x") * density }
            "windrop" -> if (e.optString("sid") == sid) {
                val at = extras.incomingAt
                EventQueue.invokeLater { extras.incoming = null }
                lane.execute { val a = EuShell.claim(key); EventQueue.invokeLater { if (a != null) addWin(a, at) } }
            }
            "winout" -> EventQueue.invokeLater { removeWin(key) }
            "winwant" -> EventQueue.invokeLater { if (wins.containsKey(key)) { com.eumeter.desk.SelfWindow.raise(); extras.shown = winId(key) } }
        }
    }

    /** Every 2 s: each window still there (its title kept up), and the strip said again (eushell may have started since). */
    private fun lookAtWins() {
        val keys = java.util.concurrent.CompletableFuture<List<Win>>()
        EventQueue.invokeLater { keys.complete(wins.values.toList()) }
        for (w in runCatching { keys.get(2, TimeUnit.SECONDS) }.getOrDefault(emptyList())) {
            if (w.key in closingWins) continue
            val a = EuShell.alive(w.key) ?: continue
            if (!a.first) EventQueue.invokeLater { removeWin(w.key) }
            else if (a.second.isNotEmpty() && a.second != w.title) EventQueue.invokeLater { wins[w.key]?.let { wins[w.key] = Win(it.key, a.second, it.program, it.entry, it.icon); sync() } }
        }
        lastStrip?.let { r -> EuShell.strip(sid, stripWindow, r[0], r[1], r[2], r[3]) }
    }

    /** Where the strip is in [window] (dp), for a window dragged over it; null: none on screen. */
    fun strip(window: Long, r: IntArray?) {
        lane.execute {
            if (r == null) { if (lastStrip != null) EuShell.stripGone(sid); lastStrip = null; return@execute }
            if (lastStrip?.contentEquals(r) == true && stripWindow == window) return@execute
            lastStrip = r; stripWindow = window
            EuShell.strip(sid, window, r[0], r[1], r[2], r[3])
        }
    }

    @Volatile private var closed = false
    private fun id(g: TabGuests.Guest) = "${g.owner} ${g.tab}"
    /** A strip entry's guest: an entry is a guest, or one of its own tabs (`<guest>#<sub>`, ONE ROW OF TABS). */
    private fun by(id: String) = guests.all.firstOrNull { id(it) == id.substringBefore('#') }
    private fun subOf(id: String): String? = id.substringAfter('#', "").ifEmpty { null }
    @Volatile private var picked = 0L

    init {
        extras.guestIcon = { owner -> familyIcon(owner) }
        extras.windowIcon = { f -> fileIcon(f) }
        extras.plusMenu = ::plusMenu
        extras.onPick = { id -> if (winOf(id) != null) { extras.dragging = false; extras.shown = id } else pick(id) }
        extras.onClose = { id -> winOf(id)?.let(::closeWin) ?: by(id)?.let { g ->
            val sub = subOf(id)
            // one of the guest's own tabs, others still here: that one closes there; the last: the guest closes
            if (sub != null && g.subs.size > 1) lane.execute { guests.sub(g.owner, g.tab, "shut", sub) }
            else close(g)
        } }
        extras.guestReopen = ::reopen
        extras.guestMenu = { id -> winOf(id)?.let { w -> listOf("Give the window back" to { lane.execute { EuShell.giveBack(w.key) }; removeWin(w.key) }, "Close" to { closeWin(w) }) } ?: by(id)?.let(::menu).orEmpty() }
        EuShell.hear(heard)
        lane.scheduleWithFixedDelay({ runCatching { lookAtWins() } }, 2_000, 2_000, TimeUnit.MILLISECONDS)
        lane.execute { guests.restore(read(kept)) }
        lane.scheduleWithFixedDelay({ runCatching { guests.tick() } }, TabWire.HERE_MS, TabWire.HERE_MS, TimeUnit.MILLISECONDS)
        lane.execute { refreshHows() }
    }

    private fun refreshHows() {
        guests.hows = setOf(How.LINK) + (if (X11.possible()) setOf(How.FOLLOWS) else emptySet()) + if (EuShell.here()) setOf(How.GLUED) else emptySet()
    }

    private fun menu(g: TabGuests.Guest): List<Pair<String, () -> Unit>> = buildList {
        if (!g.asleep && g.subs.isNotEmpty()) add("New ${g.owner} tab" to { lane.execute { guests.sub(g.owner, g.tab, "new", null) } })
        if (!g.asleep) add("Move back to ${g.owner}" to { lane.execute { guests.giveBack(g.owner, g.tab) } })
        if (g.pin == null) add("Pin here" to { lane.execute { if (!guests.pin(g.owner, g.tab, true)) EventQueue.invokeLater { say("${g.owner} can't keep this tab pinned.") } } })
        else add("Unpin" to { lane.execute { guests.pin(g.owner, g.tab, false) } })
        add("Close" to { close(g) })
    }

    // ── A CLOSED GUEST COMES BACK (Ctrl+Shift+T, a tab's "Reopen closed tab"; docs/SHARED_TABS.md §30) ──────────────
    // Closing a guest's tab here means what it meant (it closes in its owner, which closes too when that was all it had);
    // the tab is also remembered among this window's closed tabs ([ClosedTabs], the strip's one stack, with the app's own).
    // Its turn come, its owner is asked for it again (TabDoor `again`), started first when it has gone, as a pinned tab's
    // owner is when the tab is pressed; what comes is put where it stood among the guests. An owner that cannot give it
    // (not installed any more, an older build, the thing gone): one line says so and nothing else is opened. Another
    // program's window that was closed by its tab cannot come back: that is said, by its name.

    /** The guest's tab closed here (its ✕, a middle click, its menu's Close). UI thread. */
    private fun close(g: TabGuests.Guest) {
        // (asleep: a pinned tab whose owner is not running; closing it only unpins it, there is nothing to bring back)
        if (!g.asleep) extras.closed.push(ClosedTabs.Guest(placeOf(id(g)), g.owner, g.tab, g.link, g.title))
        lane.execute { guests.giveBack(g.owner, g.tab, close = true) }
    }

    /** Where a guest (or a window held here) stands among the guests, one with tabs of its own counted once (0 when it is not there). */
    private fun placeOf(id: String): Int = extras.guests.map { it.id.substringBefore('#') }.distinct().indexOf(id).coerceAtLeast(0)

    private fun reopen(e: ClosedTabs.Entry) {
        when (e) {
            is ClosedTabs.Window -> say("“${e.title}” was another program's window and was closed: it can't be brought back.")
            is ClosedTabs.Guest -> lane.execute {
                refreshHows()
                val started = !running(e.owner) && starts(e.owner)
                var g = guests.again(e.owner, e.tab, e.link, e.title)
                // a program just started answers before it has its window and what it keeps
                if (started) for (i in 1..12) { if (g != null) break; Thread.sleep(500); g = guests.again(e.owner, e.tab, e.link, e.title) }
                val came = g
                EventQueue.invokeLater {
                    if (came == null) { say("${e.owner} couldn't bring “${e.title}” back."); return@invokeLater }
                    // at its old place among the guests
                    val gid = id(came)
                    val mine = order.filter { it.substringBefore('#') == gid }.ifEmpty { listOf(gid) }
                    order.removeAll(mine.toSet())
                    val before = order.map { it.substringBefore('#') }.distinct().getOrNull(e.at)
                    val i = before?.let { b -> order.indexOfFirst { it.substringBefore('#') == b } }?.takeIf { it >= 0 }
                    if (i != null) order.addAll(i, mine) else order.addAll(mine)
                    sync()
                    extras.shown = gid
                    com.eumeter.desk.SelfWindow.raise()
                }
            }
            is ClosedTabs.Own -> {}
        }
    }

    /** The guest [id] back to its own app (dragged out of the strip and let go over no family window). */
    fun giveBack(id: String) {
        // a window's tab let go over nothing of the family: the window is its own again, where it was let go
        winOf(id)?.let { w -> lane.execute { EuShell.giveBack(w.key, pointer = true) }; EventQueue.invokeLater { removeWin(w.key) }; return }
        by(id)?.let { g -> lane.execute { guests.giveBack(g.owner, g.tab) } }
    }

    /** A family app's tab was dropped here, or handed over ("Move to…"); [then] on the UI thread, true when it came. */
    fun take(drag: String, then: (Boolean) -> Unit = {}) = lane.execute {
        // another program's window, passed on from another family app's strip: taken by eushell's ticket
        EuShell.windowDrag(drag)?.let { ticket ->
            val a = EuShell.claimTicket(ticket)
            EventQueue.invokeLater { if (a != null) addWin(a); then(a != null) }
            return@execute
        }
        refreshHows()
        val g = guests.take(drag)
        EventQueue.invokeLater { sync(); if (g != null) extras.shown = id(g); then(g != null) }
    }

    /** [file] opened by [owner] (started if it isn't running) as a tab here; [then] on the UI thread. */
    fun openFile(owner: String, file: java.io.File, then: (Boolean) -> Unit) = lane.execute {
        val running = FamilySocket.isRunning(owner) || start(owner)
        fun ask() = FamilySocket.ask(XdgPaths.socket(owner), JSONObject().put("op", "open").put("into", app).put("files", JSONArray(listOf(file.absolutePath))), 5_000)
        var said = if (running) ask() else null
        // a program just started answers before it is ready
        for (i in 1..20) { if (said?.optString("error") != "starting") break; Thread.sleep(400); said = ask() }
        val drag = said?.optString("drag")
        if (drag.isNullOrEmpty()) EventQueue.invokeLater { then(false) } else take(drag, then)
    }

    private fun pick(id: String) {
        extras.dragging = false
        val g = by(id) ?: return
        if (!g.asleep) {
            extras.shown = id
            lane.execute { guests.seen(g.owner, g.tab) }
            subOf(id)?.let { s -> picked = System.currentTimeMillis(); lane.execute { guests.sub(g.owner, g.tab, "pick", s) } }
            if (g.how == How.LINK) lane.execute { guests.place(g.owner, g.tab, TabWire.Place(0, 0, 0, 0, 0, true)) }
            return
        }
        lane.execute {
            refreshHows()
            val started = !FamilySocket.isRunning(g.owner) && start(g.owner)
            var woken = guests.wake(g.owner, g.tab)
            // a program just started answers before it has read what it keeps
            if (started) for (i in 1..12) { if (woken != null) break; Thread.sleep(500); woken = guests.wake(g.owner, g.tab) }
            EventQueue.invokeLater { if (woken != null) { sync(); extras.shown = id } else say("${g.owner} couldn't bring “${g.title}” back.") }
        }
    }

    /** The answer to one `tab` line on this app's socket. */
    fun answer(req: JSONObject, owner: OwnerTabs? = null, lender: com.eumeter.desk.TabLender? = owner?.lender, listed: (() -> List<com.eumeter.desk.TabLender.Tab>)? = null,
               /** A closed tab of this app's opened again from its link for the host that had it (TabDoor `again`). An owner
                *  whose tab is a place ([OwnerTabs]) offers the link afresh: its page is made from it, as any lent page is. */
               again: ((link: String, title: String) -> String?)? = owner?.let { o -> { link, title -> o.idOf(link).takeIf { o.offer(it, link, title) } } }): JSONObject? =
        com.eumeter.desk.TabDoor.answer(req, app, lender, take = { take(it) }, listed = listed, guests = guests, again = again)

    private fun sync() {
        val inView = extras.shown?.substringBefore('#')
        // an orb that comes while the guest is the one in view is seen already
        guests.all.firstOrNull { it.badge && id(it) == inView }?.let { g -> lane.execute { guests.seen(g.owner, g.tab) } }
        // ONE ROW OF TABS: the guest in view follows the owner's own open tab (a mail opened in a tab of its own there),
        // unless the person just chose one here
        guests.all.firstOrNull { id(it) == inView && it.subs.isNotEmpty() }?.let { g ->
            val on = g.subs.firstOrNull { it.on } ?: g.subs.first()
            val now = subOf(extras.shown ?: "")
            if (now == null || g.subs.none { it.id == now } || (now != on.id && System.currentTimeMillis() - picked > 900)) extras.shown = "${id(g)}#${on.id}"
        }
        val family = guests.all.flatMap { g ->
            if (g.subs.isEmpty()) listOf(StripExtras.Guest(id(g), g.title, g.asleep, g.owner, g.badge && id(g) != inView))
            else g.subs.mapIndexed { i, s ->
                val orbHere = (s.fixed || (i == 0 && g.subs.none { it.fixed }))
                StripExtras.Guest("${id(g)}#${s.id}", s.title, g.asleep, g.owner, g.badge && id(g) != inView && orbHere, fixed = s.fixed && g.subs.size > 1)
            }
        }
        val windows = wins.values.map { w -> StripExtras.Guest(winId(w.key), w.title.ifEmpty { w.program }, iconFile = w.icon.ifEmpty { null }) }
        // (a window's tab keeps the place it was dropped at among the guests; a family guest's place is where it came)
        val all = family + windows
        // (a guest's own tab that is new stands beside that guest's others, which is also where the guest itself was put)
        for (g in all) if (g.id !in order) {
            val last = if ('#' in g.id) order.indexOfLast { it.substringBefore('#') == g.id.substringBefore('#') } else -1
            if (last >= 0) order.add(last + 1, g.id) else order.add(g.id)
        }
        order.retainAll(all.map { it.id }.toSet())
        extras.guests = all.sortedBy { g -> order.indexOf(g.id).let { if (it < 0) Int.MAX_VALUE else it } }
        if (!closed) keep(write(guests.all.filter { it.pin != null }))
    }

    /** Where the page of the guest in view stands; every other guest's is out of view. */
    fun place(window: Long, left: Int, top: Int, right: Int, bottom: Int, inView: Boolean) {
        val shown = extras.shown?.substringBefore('#')
        lane.execute {
            guests.all.filter { !it.asleep && it.how != How.LINK }.forEach { g ->
                val at = TabWire.Place(window, left, top, right, bottom, inView && id(g) == shown)
                if (placed[id(g)] == g.lease to at) return@forEach
                placed[id(g)] = g.lease to at
                if (g.how == How.GLUED) EuShell.host(g.lease, at)
                guests.place(g.owner, g.tab, at)
            }
            // the windows held here: the one in view laid over the page, every other out of sight
            val ws = java.util.concurrent.CompletableFuture<List<String>>()
            EventQueue.invokeLater { ws.complete(wins.keys.toList()) }
            val keys = runCatching { ws.get(2, TimeUnit.SECONDS) }.getOrDefault(emptyList())
            for (k in keys) {
                val at = TabWire.Place(window, left, top, right, bottom, inView && shown == winId(k))
                if (placed[winId(k)] == k to at) continue
                placed[winId(k)] = k to at
                EuShell.host(k, at, focus = at.shown)
            }
            placed.keys.retainAll(guests.all.map { id(it) }.toSet() + keys.map { winId(it) })
        }
    }

    /** What dragging a guest on carries. */
    fun dragOf(id: String): TabWire.Drag? {
        // a window held here: eushell's ticket for it, which the app it is let go over claims it by (§22)
        winOf(id)?.let { w -> val t = EuShell.pass(w.key) ?: return null; return TabWire.Drag(EuShell.WINDOW, "w-" + w.key.take(16), t) }
        return by(id)?.let { guests.drag(it.owner, it.tab) }
    }

    /**
     * This app's window closes (its ✕, its last tab's ✕, Quit): CLOSING A WINDOW CLOSES WHAT IS IN IT (docs/SHARED_TABS.md
     * §25, Jim 2026-12-02: "so just closes everything that's in the window you hit x on"). Every guest is closed in its
     * owner as its tab's ✕ would (the owner closes when that was all it had; a pinned one stays in the settings, asleep);
     * every other program's window held here is asked to close as its own ✕ asks. Each is first said `ending` to eushell, so
     * nothing is seen on its way out; a window still asking something when this program has gone is shown with its question.
     * A host that can wait for those questions calls [closeThen] first. A crash says none of this: eushell and the owners'
     * leases give everything back, as before.
     */
    fun closing() = closingAll(close = true)

    /** The window is only made again (eufiles' bar switched): what is in it goes home instead, to be brought back. */
    fun givingBack() = closingAll(close = false)

    private fun closingAll(close: Boolean) {
        val ws = java.util.concurrent.CompletableFuture<List<String>>()
        if (EventQueue.isDispatchThread()) ws.complete(wins.keys.toList()) else EventQueue.invokeLater { ws.complete(wins.keys.toList()) }
        runCatching { ws.get(1, TimeUnit.SECONDS) }.getOrNull()?.forEach { k -> if (close) { EuShell.ending(k); EuShell.close(k) } else EuShell.giveBack(k) }
        EuShell.unhear(heard)
        lastStrip = null; runCatching { EuShell.stripGone(sid) }
        if (close) guests.all.filter { !it.asleep && it.how == How.GLUED }.forEach { runCatching { EuShell.ending(it.lease) } }
        closingPinned(close)
    }
    private fun closingPinned(close: Boolean) {
        val pinned = write(guests.all.filter { it.pin != null }); closed = true; keep(pinned)
        // each owner told at once, each on a thread of its own (never the lane, which may be waiting for this very thread),
        // and waited for a moment: this program is about to end, and a word not yet said would be lost with it
        val awake = guests.all.filter { !it.asleep }
        val told = awake.map { g -> Thread({ runCatching { guests.giveBack(g.owner, g.tab, close) } }, "eu-$app-closing-${g.owner}").apply { isDaemon = true; start() } }
        val until = System.currentTimeMillis() + 4_000
        for (t in told) runCatching { t.join((until - System.currentTimeMillis()).coerceAtLeast(1)) }
    }

    /**
     * Everything in this app's window closes while the app goes on (euweather to its tray, eumessages still listening): as
     * [closing], but this stays a host (a pinned guest sleeps here, woken when chosen again). After [closeThen].
     */
    fun closeHere() {
        for (k in wins.keys.toList()) { EuShell.ending(k); lane.execute { EuShell.close(k) }; removeWin(k) }
        val awake = guests.all.filter { !it.asleep }
        lane.execute {
            for (g in awake) {
                if (g.how == How.GLUED) runCatching { EuShell.ending(g.lease) }
                if (g.pin != null) { guests.closeAsleep(g.owner, g.tab); if (g.how == How.GLUED) EuShell.drop(g.lease) }
                else guests.giveBack(g.owner, g.tab, close = true)
            }
        }
        extras.shown = null
    }

    @Volatile private var closingFlow = false

    /**
     * CLOSING A WINDOW CLOSES WHAT IS IN IT (§25), for a host that can wait (UI thread): every other program's window held
     * here is asked to close, one at a time, its tab chosen and this window in front, exactly as its tab's ✕ asks. All
     * gone: [then], on the UI thread (the caller's own closing: [closing] and the end of its window). Its question is waited
     * for: one in a window of its own (eushell 5 says `asking`) as long as it is open, the window counting as staying 1.5 s
     * after it went (Cancel); one drawn inside the program's window (libadwaita's), which only the person sees, while its
     * tab stays the one chosen, up to a minute. One that stays: nothing more closes, this window stays with that tab chosen
     * (the windows already closed stay closed). Asked again meanwhile: the window is asked again. Nothing held: [then] at once.
     */
    fun closeThen(then: () -> Unit) {
        val ws = wins.values.toList()
        if (ws.isEmpty()) { then(); return }
        // asked again while waiting: the window waited for is asked again, as a second press of its own ✕
        if (closingFlow) { closingWins.toList().forEach { k -> lane.execute { EuShell.close(k) } }; return }
        closingFlow = true
        Thread({
            val ok = runCatching { ws.all { closeAndWait(it) } }.getOrDefault(false)
            closingFlow = false
            EventQueue.invokeLater { if (ok) then() }
        }, "eu-$app-closing").apply { isDaemon = true }.start()
    }

    /** [w] asked to close, waited for (off the UI thread): true once it has gone, false when it stays. */
    private fun closeAndWait(w: Win): Boolean {
        val shownNow = java.util.concurrent.CompletableFuture<Boolean>()
        EventQueue.invokeLater { if (!wins.containsKey(w.key)) shownNow.complete(false) else { extras.shown = winId(w.key); com.eumeter.desk.SelfWindow.raise(); shownNow.complete(true) } }
        if (runCatching { shownNow.get(2, TimeUnit.SECONDS) }.getOrDefault(true) == false) return true   // gone meanwhile
        closingWins.add(w.key)
        when (EuShell.close(w.key)) {
            "gone" -> { EventQueue.invokeLater { removeWin(w.key) }; return true }
            // an eushell before 3 cannot close it: given back, never lost
            "unknown" -> { EuShell.giveBack(w.key); EventQueue.invokeLater { removeWin(w.key) }; return true }
            "no" -> { closingWins.remove(w.key); return false }
        }
        var asked = false
        var quiet = System.currentTimeMillis()
        while (true) {
            Thread.sleep(150)
            val s = EuShell.closingState(w.key)
            if (s != null && !s.first) { EventQueue.invokeLater { removeWin(w.key) }; return true }
            if (s?.second == true) { asked = true; quiet = System.currentTimeMillis(); continue }
            val since = System.currentTimeMillis() - quiet
            if (if (asked) since > 1_500 else extras.shown != winId(w.key) || since > 60_000) { closingWins.remove(w.key); return false }
        }
    }

    /** The window is gone: no more words (after [closing], or before another window takes over). */
    fun stop() { lane.shutdown() }

    companion object {
        /** Starts a family program that only has a tab to show somewhere else; true once it answers. */
        fun start(owner: String): Boolean {
            val bin = System.getProperty("eu.program.$owner")?.let { java.io.File(it) } ?: FamilyOpen.program(owner) ?: return false
            runCatching { ProcessBuilder(bin.absolutePath, WAIT).redirectOutput(ProcessBuilder.Redirect.DISCARD).redirectError(ProcessBuilder.Redirect.DISCARD).start() }.getOrElse { return false }
            repeat(60) { if (FamilySocket.isRunning(owner, 400)) return true; Thread.sleep(250) }
            return false
        }

        /** A family program started with this opens no window of its own until asked for something. */
        const val WAIT = "--wait"

        /**
         * A window's closed tabs as text, for an app that keeps them between runs (eumeter), and back. [own]: the app's
         * own tab as text (null: not kept). A closed window is not kept: there is nothing to say about it a run later.
         */
        fun writeClosed(c: ClosedTabs, own: (Any) -> String?): String = JSONArray(c.all.mapNotNull { e ->
            when (e) {
                is ClosedTabs.Own -> own(e.what)?.let { JSONObject().put("kind", "own").put("at", e.at).put("what", it) }
                is ClosedTabs.Guest -> JSONObject().put("kind", "guest").put("at", e.at).put("owner", e.owner).put("tab", e.tab).put("link", e.link).put("title", e.title)
                is ClosedTabs.Window -> null
            }
        }).toString()
        fun readClosed(s: String?, own: (String) -> Any?): List<ClosedTabs.Entry> = runCatching {
            val a = JSONArray(s ?: "[]")
            (0 until a.length()).mapNotNull { a.optJSONObject(it) }.mapNotNull { o ->
                val at = o.optInt("at").coerceAtLeast(0)
                when (o.optString("kind")) {
                    "own" -> own(o.optString("what"))?.let { ClosedTabs.Own(at, it) }
                    "guest" -> ClosedTabs.Guest(at, o.optString("owner"), o.optString("tab"), o.optString("link"), TabWire.title(o.optString("title")))
                        .takeIf { TabWire.isApp(it.owner) && TabWire.isTab(it.tab) && TabWire.link(it.link, it.owner) != null }
                    else -> null
                }
            }
        }.getOrDefault(emptyList())

        fun write(l: List<TabGuests.Guest>): String = JSONArray(l.map { JSONObject().put("owner", it.owner).put("tab", it.tab).put("link", it.link).put("title", it.title).put("pin", it.pin) }).toString()
        fun read(s: String?): List<TabGuests.Guest> = runCatching {
            val a = JSONArray(s ?: "[]")
            (0 until a.length()).map { a.getJSONObject(it) }.map { TabGuests.Guest(it.getString("owner"), it.getString("tab"), it.getString("link"), it.getString("title"), How.LINK, "", 0, it.getString("pin"), true) }
        }.getOrDefault(emptyList())
    }
}

/** A family app's own icon as its install laid it (a Java app's /opt/<app>/lib/<app>.png, a Mozilla one's in the icon
 *  theme), for its tabs in a strip. Only shown, never changed. Read once per app. */
private val icons = java.util.concurrent.ConcurrentHashMap<String, java.util.Optional<androidx.compose.ui.graphics.painter.Painter>>()
fun familyIcon(app: String): androidx.compose.ui.graphics.painter.Painter? = icons.getOrPut(app) {
    val data = System.getenv("XDG_DATA_HOME") ?: (System.getProperty("user.home") + "/.local/share")
    val ways = listOf("/opt/$app/lib/$app.png") + listOf(64, 48, 128, 32).flatMap { listOf("$data/icons/hicolor/${it}x$it/apps/$app.png", "/usr/share/icons/hicolor/${it}x$it/apps/$app.png") }
    val f = if (TabWire.isApp(app)) ways.map { java.io.File(it) }.firstOrNull { it.isFile } else null
    java.util.Optional.ofNullable(f?.let { runCatching { androidx.compose.ui.graphics.painter.BitmapPainter(org.jetbrains.skia.Image.makeFromEncoded(it.readBytes()).toComposeImageBitmap()) }.getOrNull() })
}.orElse(null)

/** A program's icon from its file (PNG or SVG, as the icon theme has it), for the tab holding its window. Read once per file. */
private val fileIcons = java.util.concurrent.ConcurrentHashMap<String, java.util.Optional<androidx.compose.ui.graphics.painter.Painter>>()
fun fileIcon(path: String): androidx.compose.ui.graphics.painter.Painter? = fileIcons.getOrPut(path) {
    val f = java.io.File(path).takeIf { it.isFile && it.length() < 4_000_000 }
    java.util.Optional.ofNullable(f?.let { runCatching {
        if (path.endsWith(".svg")) f.inputStream().use { androidx.compose.ui.res.loadSvgPainter(it, androidx.compose.ui.unit.Density(1f)) }
        else androidx.compose.ui.graphics.painter.BitmapPainter(org.jetbrains.skia.Image.makeFromEncoded(f.readBytes()).toComposeImageBitmap())
    }.getOrNull() })
}.orElse(null)

/** A drag let go over nothing is not always said to be over: the pointer back here with no button down says so. */
fun Modifier.dragsEndHere(x: StripExtras): Modifier = pointerInput(x) {
    awaitPointerEventScope {
        while (true) {
            val e = awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Initial)
            if (x.dragging && e.type == androidx.compose.ui.input.pointer.PointerEventType.Move && !e.buttons.isPrimaryPressed) { x.dragging = false; x.dragsEnded++ }
        }
    }
}

/** Tells the owners where their pages stand, as [window]'s strip, size and tabs change. */
@Composable
fun HostTabsPlacing(host: HostTabs, window: Frame) {
    val x = host.extras
    val density = LocalDensity.current.density
    // away: minimised, or hidden (a window closed to the tray or, eumessages, closed while it keeps listening): the guest's
    // page is put aside with it and comes back when the window does, never left on screen without its host
    fun awayNow() = window.extendedState and Frame.ICONIFIED != 0 || !window.isVisible
    var away by remember(window) { mutableStateOf(awayNow()) }
    var size by remember(window) { mutableStateOf(window.contentSize()) }
    DisposableEffect(window) {
        val s = java.awt.event.WindowStateListener { away = awayNow() }
        val c = object : java.awt.event.ComponentAdapter() {
            override fun componentResized(e: java.awt.event.ComponentEvent?) { size = window.contentSize() }
            override fun componentShown(e: java.awt.event.ComponentEvent?) { size = window.contentSize(); away = awayNow() }
            // said here, not by the effect below: a hidden window's composition waits for frames it no longer gets
            override fun componentHidden(e: java.awt.event.ComponentEvent?) { away = awayNow(); runCatching { host.place(X11.windowId(window) ?: 0L, 0, 0, 0, 0, false) } }
        }
        window.addWindowStateListener(s); window.addComponentListener(c)
        // the window itself gone while the app goes on (euweather to its tray): no guest's page stays on screen
        onDispose { window.removeWindowStateListener(s); window.removeComponentListener(c); runCatching { host.place(0L, 0, 0, 0, 0, false) } }
    }
    // CTRL+SHIFT+T IN EVERY FAMILY WINDOW WITH A STRIP (docs/SHARED_TABS.md §30): the tab closed last in this window comes
    // back. Heard here, before any screen of the app, so every host answers alike; only while this window is the one typed in
    // (a lent page of this program in another app's window is that window's).
    DisposableEffect(window, host) {
        val keys = java.awt.KeyEventDispatcher { e ->
            val mine = e.id == java.awt.event.KeyEvent.KEY_PRESSED && e.keyCode == java.awt.event.KeyEvent.VK_T && e.isControlDown && e.isShiftDown && !e.isAltDown &&
                java.awt.KeyboardFocusManager.getCurrentKeyboardFocusManager().activeWindow === window
            if (mine) x.reopenClosed()
            mine
        }
        java.awt.KeyboardFocusManager.getCurrentKeyboardFocusManager().addKeyEventDispatcher(keys)
        onDispose { java.awt.KeyboardFocusManager.getCurrentKeyboardFocusManager().removeKeyEventDispatcher(keys) }
    }
    val strip = x.strip
    LaunchedEffect(strip, size, away, x.shown, x.menuOpen, x.dragging, x.guests) {
        val r = strip
        val id = X11.windowId(window) ?: 0L
        host.density = density
        if (r == null) { host.place(id, 0, 0, 0, 0, false); host.strip(id, null); return@LaunchedEffect }
        fun dp(v: Float) = kotlin.math.round(v / density).toInt().coerceAtLeast(0)
        // where the strip is, for a window dragged over it by its title bar (§22); none while the window is away
        host.strip(id, if (away) null else intArrayOf(dp(r.left), dp(r.top), dp(r.width), dp(r.height)))
        host.place(id, dp(r.left), dp(r.bottom), (size.width - dp(r.right)).coerceAtLeast(0), 0, !away && !x.menuOpen && !x.dragging)
    }
}

private fun Frame.contentSize(): java.awt.Dimension = (this as? javax.swing.JFrame)?.contentPane?.size ?: size
