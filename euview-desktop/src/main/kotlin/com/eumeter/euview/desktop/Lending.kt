package com.eumeter.euview.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.rememberWindowState
import com.eumeter.common.EuLink
import com.eumeter.common.SafeFile
import com.eumeter.desk.EuShell
import com.eumeter.desk.FamilySocket
import com.eumeter.desk.SelfWindow
import com.eumeter.desk.TabLender
import com.eumeter.desk.TabWire
import com.eumeter.desk.TabWire.How
import com.eumeter.desk.WindowFollow
import com.eumeter.desk.X11
import com.eumeter.desk.XdgPaths
import org.json.JSONArray
import org.json.JSONObject
import java.awt.EventQueue
import java.io.File
import java.util.concurrent.CompletableFuture
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * EUVIEW'S TABS IN OTHER FAMILY APPS (docs/SHARED_TABS.md): the owner's side.
 * The rules are eu-desk's [TabLender]; a lent file stays open here, in this
 * program, and only its page stands in a window laid over the other app's.
 */
object Lending {
    private val pinsFile: File get() = File(XdgPaths.config, "euview/pins.json")
    private val lane = Executors.newSingleThreadScheduledExecutor { r -> Thread(r, "euview-lending").apply { isDaemon = true } }
    /** Family apps that run and take tabs, looked up now and then (a menu never waits). */
    @Volatile private var hosts: List<String> = emptyList()

    val lender: TabLender = TabLender("euview", setOf(How.LINK), lend = ::lend, place = { tab, p -> ui { byTab(tab)?.let { w -> w.place = p; if (!w.away && p.shown) w.raise() } } }, home = ::home)

    /** The same file is the same tab in every run, so a tab pinned elsewhere finds it again. */
    fun idOf(path: String): String = "file-" + java.security.MessageDigest.getInstance("SHA-256").digest(path.toByteArray()).take(12).joinToString("") { "%02x".format(it) }
    private fun idOf(w: Win): String? = w.tabId?.takeIf { w.lentTo != null } ?: w.source?.let { idOf(it.path) }
    private fun byTab(tab: String): Win? = Session.windows.firstOrNull { idOf(it) == tab }
    private fun linkOf(path: String, name: String) = EuLink("euview", "file", path.trimStart('/'), name).format()
    private fun ui(run: () -> Unit) = if (EventQueue.isDispatchThread()) run() else EventQueue.invokeLater { runCatching(run) }

    fun load() {
        // pinned in another app in an earlier run
        runCatching {
            val a = JSONArray(pinsFile.takeIf { it.isFile }?.readText() ?: "[]")
            val pins = HashMap<String, Pair<String, String>>()
            for (i in 0 until a.length()) {
                val o = a.getJSONObject(i)
                val path = o.getString("path")
                pinned[idOf(path)] = path
                lender.offer(TabLender.Tab(idOf(path), linkOf(path, File(path).name), File(path).name))
                pins[o.getString("pin")] = idOf(path) to o.getString("host")
            }
            lender.pinned = pins
        }
        lane.scheduleWithFixedDelay({ runCatching { tick() } }, 0, TabWire.HERE_MS, TimeUnit.MILLISECONDS)
        Runtime.getRuntime().addShutdownHook(Thread({ runCatching { lender.ending() } }, "euview-ending"))
        ready = true
    }

    private val pinned = HashMap<String, String>()      // tab → path

    /** euview has read what it keeps and its screen is up: until then the socket says so, and the asker asks again. */
    @Volatile var ready = false
        private set
    private var keptPins: Map<String, Pair<String, String>>? = null

    private fun tick() {
        lender.hows = setOf(How.LINK) + (if (X11.possible()) setOf(How.FOLLOWS) else emptySet()) + if (EuShell.here()) setOf(How.GLUED) else emptySet()
        lender.tick()
        hosts = com.eumeter.common.EuApps.ALL.mapNotNull { it.desktopProgram }.filter { it != "euview" && XdgPaths.socket(it).exists() }.filter { h ->
            FamilySocket.ask(XdgPaths.socket(h), JSONObject().put("op", "hello"), 500)?.optJSONArray("offers")?.let { o -> (0 until o.length()).any { o.optString(it) == TabWire.OP } } == true
        }
        val now = lender.pinned
        if (now != keptPins) {
            keptPins = now
            ui { Session.windows.forEach { w -> w.source?.let { pinned[idOf(it.path)] = it.path } }
                val a = JSONArray(now.mapNotNull { (k, v) -> pinned[v.first]?.let { JSONObject().put("pin", k).put("path", it).put("host", v.second) } })
                lane.execute { runCatching { SafeFile.writeText(pinsFile, a.toString()) } } }
        }
        // eushell went (turned off): the pages it held follow by themselves
        ui { Session.windows.forEach { w -> if (w.away && w.lentHow == How.GLUED && How.GLUED !in lender.hows) w.lentHow = How.FOLLOWS } }
    }

    private fun offer(w: Win): String? {
        val s = w.source ?: return null
        val id = idOf(w) ?: return null
        w.tabId = id
        return id.takeIf { lender.offer(TabLender.Tab(id, linkOf(s.path, s.name), (if (w.unsaved) "• " else "") + s.name)) }
    }

    /** A lent tab shows another file, or has something unsaved: its title there says so. */
    fun retitled(w: Win) { if (w.lentTo != null) lane.execute { offer(w) } }

    /** What dragging [w]'s tab out of the strip carries. */
    fun drag(w: Win): TabWire.Drag? {
        val id = offer(w) ?: return null
        lender.leaseOf(id)?.let { return TabWire.Drag("euview", id, it) }
        return TabWire.Drag("euview", id, lender.ticket(id) ?: return null)
    }

    /** A tab's right-click menu. */
    fun menu(w: Win): List<Pair<String, () -> Unit>> = buildList {
        if (w.source == null) return@buildList
        if (w.lentTo != null) add("Bring back from ${w.lentTo}" to { bringHome(w) })
        else hosts.forEach { h -> add("Move to $h" to { moveTo(w, h) }) }
        add("Close" to { Session.requestClose(w) })
    }

    /** The places [w]'s ⋮ offers. */
    fun places(w: Win): List<Pair<String, () -> Unit>> = if (w.source == null || w.lentTo != null) emptyList() else hosts.map { h -> "Move to $h" to { moveTo(w, h) } }

    private fun moveTo(w: Win, host: String) {
        val d = drag(w) ?: return
        lane.execute {
            if (FamilySocket.ask(XdgPaths.socket(host), JSONObject().put("op", TabWire.OP).put("act", "offer").put("v", TabWire.VERSION).put("drag", d.text()), 2_000) == null)
                ui { w.chips.say("$host didn't take the tab.") }
        }
    }

    /** Another family app asked for a file as a tab of its own: opened, and the ticket for it. */
    fun openFor(ask: OpenAsk): JSONObject {
        val f = ask.files.firstOrNull() ?: return FamilySocket.err("no-file")
        val got = CompletableFuture<TabWire.Drag?>()
        ui {
            var w = Session.windows.firstOrNull { it.source?.path == f.absolutePath }
            if (w == null) {
                val was = Session.current
                w = Session.openQuietly(f)
                if (was != null) Session.current = was
            }
            got.complete(w?.let(::drag))
        }
        val d = runCatching { got.get(3, TimeUnit.SECONDS) }.getOrNull() ?: return FamilySocket.err("not-opened")
        // not taken after all: it stays here, as any file opened here
        lane.schedule({ ui { Session.windows.forEach { if (it.awaited && it.lentTo == null) { it.awaited = false; it.raise() } } } }, 8, TimeUnit.SECONDS)
        return FamilySocket.ok("euview").put("drag", d.text())
    }

    /**
     * A file's tab that was shown in another family app and closed there is wanted back there (TabDoor `again`, the
     * host's Ctrl+Shift+T): the file opened again, shown nowhere until it is taken, and its tab's id. Null: it won't open.
     */
    fun again(link: String): String? {
        val path = com.eumeter.common.EuLink.parse(link)?.takeIf { it.kind == "file" }?.id?.let { "/" + it.trimStart('/') } ?: return null
        val f = File(path).takeIf { it.isFile } ?: return null
        val got = CompletableFuture<String?>()
        ui {
            var w = Session.windows.firstOrNull { it.source?.path == f.absolutePath }
            if (w == null) {
                val was = Session.current
                w = Session.openQuietly(f)
                if (was != null) Session.current = was
            }
            got.complete(w?.let(::offer))
        }
        val id = runCatching { got.get(3, TimeUnit.SECONDS) }.getOrNull() ?: return null
        // not taken after all: it stays here, as any file opened here
        lane.schedule({ ui { Session.windows.forEach { if (it.awaited && it.lentTo == null) { it.awaited = false; it.raise() } } } }, 8, TimeUnit.SECONDS)
        return id
    }

    private fun lend(tab: String, host: String, how: How): Long? {
        val done = CompletableFuture<Long?>()
        ui {
            val w = byTab(tab) ?: pinned[tab]?.let { Session.openQuietly(File(it)) }
            if (w == null) { done.complete(null); return@ui }
            w.place = null
            w.lentHow = how
            w.lentTo = host
            w.tabId = tab
            w.awaited = false
            done.complete(0L)
        }
        return runCatching { done.get(3, TimeUnit.SECONDS) }.getOrNull()
    }

    private fun home(tab: String, why: TabLender.Why) = ui {
        val w = byTab(tab) ?: return@ui
        w.lentTo = null
        w.place = null
        when (why) {
            TabLender.Why.CLOSED_THERE -> Session.requestClose(w, kept = false)
            TabLender.Why.GIVEN_BACK, TabLender.Why.RECALLED -> { Session.current = w; w.raise(); if (Session.window == null) SelfWindow.raise() }
            TabLender.Why.HOST_GONE -> {}
            TabLender.Why.QUIT_TO_OTHER_WINDOW -> {}
            TabLender.Why.QUIT_TO_OWN_WINDOW -> Session.startMinimised = true
        }
    }

    /** The person wants [w] here (its tab pressed, its file opened again, an ask of its own to answer). */
    fun bringHome(w: Win) {
        if (w.lentTo == null) return
        val id = idOf(w) ?: return
        w.lentTo = null      // at once; the host is told after
        w.place = null
        Session.current = w
        lane.execute { lender.recall(id) }
    }

    /** A tab dropped on euview's own window. */
    fun dropped(d: TabWire.Drag) { lane.execute { lender.droppedHome(d) } }

    fun closed(w: Win) { val id = idOf(w) ?: return; lane.execute { lender.close(id) } }

    /** euview is quit: what is lent comes home, where [TabLender.OnQuit] says (euview has one window, and it is closing). */
    fun quitting() {
        if (Session.windows.none { it.lentTo != null }) return
        // the tabs come home on this thread, the hosts are told on the lane
        Session.windows.forEach { if (it.lentTo != null) { it.lentTo = null; it.place = null } }
        lane.execute { lender.quitting(otherWindowOpen = false) }
    }

    /** The lease [w]'s page is lent under. */
    fun lease(w: Win): String? = idOf(w)?.let { lender.leaseOf(it) }

    fun hostGone(w: Win) = ui { if (w.lentTo != null) { val id = idOf(w); w.lentTo = null; w.place = null; if (id != null) lane.execute { lender.recall(id) } } }
}

/** A lent tab's page: a window without a frame, over the other app's page. */
@Composable
fun LentPage(win: Win) {
    val p = win.place
    val state = rememberWindowState(size = DpSize(800.dp, 600.dp))
    // over its host's page BEFORE it is shown (the window is shown on the next tick, at what the state says): it was
    // shown at a default size and place first and only then moved over the page (eu-desk WindowFollow.pageNow)
    androidx.compose.runtime.remember(p?.window, p?.shown, p?.left, p?.top, p?.right, p?.bottom) {
        if (p != null && p.shown) WindowFollow.pageNow(p, WindowFollow.awtScale())?.let { r ->
            state.position = androidx.compose.ui.window.WindowPosition(r.x.dp, r.y.dp)
            state.size = DpSize(r.width.dp, r.height.dp)
        }
    }
    Window(
        onCloseRequest = { Lending.bringHome(win) },
        visible = p?.shown == true,
        title = (if (win.unsaved) "• " else "") + "${win.source?.name ?: "euview"} · euview",
        icon = painterResource("euview-icon.png"),
        undecorated = true,
        state = state,
        onPreviewKeyEvent = { e -> Keys.first(win, e) },
        onKeyEvent = { e -> Keys.unclaimed(win, e) },
    ) {
        androidx.compose.runtime.SideEffect { win.awt = window }
        DisposableEffect(window) {
            com.eumeter.desk.WindowGround.lay(window)
            onDispose { if (win.awt === window) win.awt = null }
        }
        LaunchedEffect(win.source, win.unsaved) { Lending.retitled(win) }
        val follow = androidx.compose.runtime.remember { arrayOfNulls<WindowFollow>(1) }
        // in view: it is the host's page (above its window, no window of its own in the task list), and stands where the host says
        LaunchedEffect(p, win.lentHow) {
            if (p == null || !p.shown) { follow[0]?.close(); follow[0] = null; return@LaunchedEffect }
            var id = X11.windowId(window)
            var tries = 0
            while ((id == null || !window.isShowing) && tries++ < 40) { kotlinx.coroutines.delay(25); id = X11.windowId(window) }
            if (id == null) return@LaunchedEffect
            X11.asPageOf(window, p.window)
            if (win.lentHow == How.GLUED) {
                val lease = Lending.lease(win)
                if (lease == null || !kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { EuShell.lend(lease, id) }) win.lentHow = How.FOLLOWS
            } else {
                val f = follow[0] ?: WindowFollow(id, window.graphicsConfiguration.defaultTransform.scaleX) { Lending.hostGone(win) }.also { f -> follow[0] = f; f.place(p); f.start() }
                f.place(p)
            }
        }
        LaunchedEffect(p?.shown) { if (p?.shown == true) { kotlinx.coroutines.delay(120); com.eumeter.desk.SelfWindow.front(window, ask = false) } }
        DisposableEffect(Unit) { onDispose { follow[0]?.close() } }
        com.eumeter.look.EuFamily(com.eumeter.look.euDark()) {
            Box(Modifier.fillMaxSize().background(androidx.compose.material3.MaterialTheme.colorScheme.background)) { win.page() }
        }
    }
}
