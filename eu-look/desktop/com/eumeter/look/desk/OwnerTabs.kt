package com.eumeter.look.desk

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.rememberWindowState
import com.eumeter.desk.EuShell
import com.eumeter.desk.TabDoor
import com.eumeter.desk.TabLender
import com.eumeter.desk.TabWire
import com.eumeter.desk.TabWire.How
import com.eumeter.desk.WindowFollow
import com.eumeter.desk.X11
import java.awt.EventQueue
import java.util.concurrent.CompletableFuture
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * AN OWNER: this app's tabs lent to other family apps (docs/SHARED_TABS.md). The rules are eu-desk's
 * [TabLender]; this keeps what is lent and draws each lent page in a window of its own ([OwnerPages]),
 * laid over the host's page by eushell, or following it.
 *
 * For an app whose tab is a PLACE (eufiles' folder, a weather place): the page window is made afresh from
 * the tab's link ([OwnerPages]' content) and the tab leaves the strip ([lentOut]); home again, the app
 * opens the link as a tab ([home]). euview, whose tab holds unsaved typing, moves its one composition instead
 * (its own Lending.kt).
 */
class OwnerTabs(
    val app: String,
    /** The tab has gone to another app: take it out of this app's strip. */
    private val lentOut: (Item) -> Unit,
    /** Home again (given back, brought back, the host gone, this app quit): open it here. Not called when it was closed there. */
    private val home: (Item, TabLender.Why) -> Unit,
    /** Closed in the host. */
    private val closed: (Item) -> Unit = {},
    /** Where this app keeps which of its tabs are pinned in other apps, so that they find them again after a restart. Null: not kept. */
    private val pinsFile: java.io.File? = null,
) {
    class Item(val id: String, val link: String, title: String) {
        var title by mutableStateOf(title)
        var how by mutableStateOf(How.LINK)
        var host by mutableStateOf<String?>(null)
        var place by mutableStateOf<TabWire.Place?>(null)
    }

    val lent = mutableStateListOf<Item>()
    private val offered = HashMap<String, Item>()
    private val lane = Executors.newSingleThreadScheduledExecutor { r -> Thread(r, "eu-$app-lending").apply { isDaemon = true } }

    val lender: TabLender = TabLender(app, hows(),
        lend = { tab, host, how ->
            val done = CompletableFuture<Long?>()
            EventQueue.invokeLater {
                val it = synchronized(offered) { offered[tab] }
                if (it == null) { done.complete(null); return@invokeLater }
                it.how = how; it.host = host; it.place = null
                if (it !in lent) lent += it
                if (how != How.LINK) runCatching { lentOut(it) }
                done.complete(0L)
            }
            runCatching { done.get(3, TimeUnit.SECONDS) }.getOrNull()
        },
        place = { tab, p -> EventQueue.invokeLater { lent.firstOrNull { it.id == tab }?.place = p } },
        home = { tab, why ->
            EventQueue.invokeLater {
                val it = lent.firstOrNull { it.id == tab } ?: return@invokeLater
                lent -= it
                if (it.how == How.LINK) return@invokeLater
                if (why == TabLender.Why.CLOSED_THERE) closed(it) else home(it, why)
            }
        },
        clicked = { _, id -> clicks[id]?.let { f -> EventQueue.invokeLater { runCatching { f() } } } })

    /** What each notification shown by a host opens here when clicked there (docs/SHARED_TABS.md §19). */
    private val clicks = java.util.concurrent.ConcurrentHashMap<String, () -> Unit>()

    /**
     * A notification of this app's while tab [id] is lent and the app has no window of its own: the host shows it as
     * its own (TabWire `notify`). [tag]: the app's name for the thing (the same again replaces it there). True when
     * the host showed it.
     */
    fun notify(id: String, title: String, body: String, urgent: Boolean, tag: String?, click: (() -> Unit)?): Boolean {
        val nid = tag?.takeIf { TabWire.isTab(it) } ?: ("n-" + TabWire.key().replace('_', '.'))
        if (click != null) { if (clicks.size > 200) clicks.clear(); clicks[nid] = click }
        return lender.notify(id, nid, title, body, urgent)
    }

    /** That thing was seen here: the host takes its notification down. */
    fun unnotify(id: String, tag: String) { if (TabWire.isTab(tag)) lane.execute { lender.unnotify(id, tag) } }

    private var keptPins: Map<String, Pair<String, String>> = emptyMap()
    private fun readPins() {
        val f = pinsFile?.takeIf { it.isFile } ?: return
        runCatching {
            val a = org.json.JSONArray(f.readText())
            lender.pinned = (0 until a.length()).map { a.getJSONObject(it) }.associate { it.getString("pin") to (it.getString("tab") to it.getString("host")) }
            keptPins = lender.pinned
        }
    }
    private fun keepPins() {
        val f = pinsFile ?: return
        val now = lender.pinned
        if (now == keptPins) return
        keptPins = now
        val a = org.json.JSONArray(now.map { (k, v) -> org.json.JSONObject().put("pin", k).put("tab", v.first).put("host", v.second) })
        runCatching { com.eumeter.common.SafeFile.writeText(f, a.toString(), ownerOnly = true) }
    }

    init {
        readPins()
        lane.scheduleWithFixedDelay({ runCatching { lender.hows = hows(); lender.tick(); keepPins() } }, 0, TabWire.HERE_MS, TimeUnit.MILLISECONDS)
        Runtime.getRuntime().addShutdownHook(Thread({ runCatching { lender.ending() } }, "eu-$app-ending"))
    }

    private fun hows(): Set<How> = setOf(How.LINK) + (if (X11.possible()) setOf(How.FOLLOWS) else emptySet()) + if (EuShell.seen) setOf(How.GLUED) else emptySet()

    /** A tab's name in the protocol, from its link: the same place is the same tab, in every run (a pin finds it again). */
    fun idOf(link: String): String = "t-" + java.security.MessageDigest.getInstance("SHA-256").digest(link.toByteArray()).take(12).joinToString("") { "%02x".format(it) }

    /** A tab that may be handed over: [id] its own while it is open, [link] what opens it again. */
    fun offer(id: String, link: String, title: String): Boolean {
        val ok = lender.offer(TabLender.Tab(id, link, title))
        if (ok) synchronized(offered) { offered.getOrPut(id) { Item(id, link, title) }.title = title }
        return ok
    }

    /** What dragging the tab out carries. */
    fun drag(id: String, link: String, title: String): TabWire.Drag? {
        if (!offer(id, link, title)) return null
        return TabWire.Drag(app, id, lender.ticket(id) ?: return null)
    }

    /** "Move to [host]". */
    fun moveTo(id: String, link: String, title: String, host: String, failed: () -> Unit = {}) {
        if (!offer(id, link, title)) { failed(); return }
        lane.execute { if (!TabDoor.offerTo(host, app, id, lender)) EventQueue.invokeLater(failed) }
    }

    /** The family apps that take tabs now (asked off the UI thread, kept for menus that must not wait). */
    @Volatile var hosts: List<String> = emptyList()
        private set
    init { lane.scheduleWithFixedDelay({ hosts = runCatching { TabDoor.hosts(app) }.getOrDefault(emptyList()) }, 1, 10, TimeUnit.SECONDS) }

    /** Something new in a lent tab (or no longer): its host's tab wears the family's orb. */
    fun badge(id: String, on: Boolean) { lane.execute { lender.badge(id, on) } }

    /** Its page's own window was closed (or the person wants it here): it comes home. */
    fun bringHome(it: Item) { lane.execute { lender.recall(it.id) } }

    /** The person closes lent tab [id] from inside its page: the host's tab goes, and here it is [closed]. */
    fun closeHere(id: String) {
        val it = lent.firstOrNull { it.id == id } ?: return
        lent -= it
        lane.execute { lender.close(id) }
        closed(it)
    }

    /** Tab [id] is closed for good in this app: no host asks for it again. */
    fun forget(id: String) { synchronized(offered) { offered.remove(id) }; lane.execute { lender.close(id) } }

    fun lease(it: Item): String? = lender.leaseOf(it.id)

    fun hostGone(it: Item) = bringHome(it)

    /** This app quits: what is lent comes home, where [TabLender.OnQuit] says. */
    fun quitting(otherWindowOpen: Boolean) = lender.quitting(otherWindowOpen)
}

/** Every lent page of [owner], each in a window without a frame over its host's page. */
@Composable
fun OwnerPages(
    owner: OwnerTabs, icon: Painter,
    /** A key pressed in a lent page, before the page itself sees it (an app's shortcuts): true, it was taken. */
    onKey: (OwnerTabs.Item, androidx.compose.ui.input.key.KeyEvent) -> Boolean = { _, _ -> false },
    content: @Composable (OwnerTabs.Item) -> Unit,
) {
    for (it in owner.lent.toList()) if (it.how != How.LINK) androidx.compose.runtime.key(it.id) { LentPageWindow(owner, it, icon, onKey, content) }
}

@Composable
private fun LentPageWindow(owner: OwnerTabs, item: OwnerTabs.Item, icon: Painter, onKey: (OwnerTabs.Item, androidx.compose.ui.input.key.KeyEvent) -> Boolean, content: @Composable (OwnerTabs.Item) -> Unit) {
    val p = item.place
    val state = rememberWindowState(size = DpSize(800.dp, 600.dp))
    // over its host's page BEFORE it is shown (the window is shown on the next tick, at what the state says): it was
    // shown at a default size and place first and only then moved over the page (eu-desk WindowFollow.pageNow)
    remember(p?.window, p?.shown, p?.left, p?.top, p?.right, p?.bottom) {
        if (p != null && p.shown) WindowFollow.pageNow(p, WindowFollow.awtScale())?.let { r ->
            state.position = androidx.compose.ui.window.WindowPosition(r.x.dp, r.y.dp)
            state.size = DpSize(r.width.dp, r.height.dp)
        }
    }
    Window(onCloseRequest = { owner.bringHome(item) }, visible = p?.shown == true, title = "${item.title} · ${owner.app}", icon = icon, undecorated = true, state = state, onPreviewKeyEvent = { onKey(item, it) }) {
        DisposableEffect(window) { com.eumeter.desk.WindowGround.lay(window); onDispose {} }
        val follow = remember { arrayOfNulls<WindowFollow>(1) }
        LaunchedEffect(p, item.how) {
            if (p == null || !p.shown) { follow[0]?.close(); follow[0] = null; return@LaunchedEffect }
            var id = X11.windowId(window)
            var tries = 0
            while ((id == null || !window.isShowing) && tries++ < 40) { kotlinx.coroutines.delay(25); id = X11.windowId(window) }
            if (id == null) return@LaunchedEffect
            X11.asPageOf(window, p.window)
            if (item.how == How.GLUED) {
                val lease = owner.lease(item)
                if (lease == null || !kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { EuShell.lend(lease, id) }) item.how = How.FOLLOWS
            } else {
                val f = follow[0] ?: WindowFollow(id, window.graphicsConfiguration.defaultTransform.scaleX) { owner.hostGone(item) }.also { f -> follow[0] = f; f.place(p); f.start() }
                f.place(p)
            }
        }
        LaunchedEffect(p?.shown) { if (p?.shown == true) { kotlinx.coroutines.delay(120); com.eumeter.desk.SelfWindow.front(window, ask = false) } }
        DisposableEffect(Unit) { onDispose { follow[0]?.close() } }
        com.eumeter.look.EuFamily(com.eumeter.look.euDark()) {
            Box(Modifier.fillMaxSize().background(androidx.compose.material3.MaterialTheme.colorScheme.background)) { content(item) }
        }
    }
}
