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
import com.eumeter.desk.EuShell
import com.eumeter.desk.FamilyOpen
import com.eumeter.desk.FamilySocket
import com.eumeter.desk.TabGuests
import com.eumeter.desk.TabWire
import com.eumeter.desk.TabWire.How
import com.eumeter.desk.X11
import com.eumeter.desk.XdgPaths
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
class HostTabs(val app: String, val extras: StripExtras, kept: String?, private val keep: (String) -> Unit, private val say: (String) -> Unit = {}) {
    private val lane = Executors.newSingleThreadScheduledExecutor { r -> Thread(r, "eu-$app-guests").apply { isDaemon = true } }
    private val placed = HashMap<String, Pair<String, TabWire.Place>>()   // on the lane only: what each owner was last told, under which lease

    val guests = TabGuests(app, setOf(How.LINK) + if (X11.possible()) setOf(How.FOLLOWS) else emptySet(),
        changed = { EventQueue.invokeLater { sync() } },
        removed = { g, _ -> if (g.how == How.GLUED) lane.execute { EuShell.drop(g.lease) }; EventQueue.invokeLater { if (extras.shown == id(g)) extras.shown = null; sync() } })

    @Volatile private var closed = false
    private fun id(g: TabGuests.Guest) = "${g.owner} ${g.tab}"
    private fun by(id: String) = guests.all.firstOrNull { id(it) == id }

    init {
        extras.onPick = ::pick
        extras.onClose = { id -> by(id)?.let { g -> lane.execute { guests.giveBack(g.owner, g.tab, close = true) } } }
        extras.guestMenu = { id -> by(id)?.let(::menu).orEmpty() }
        lane.execute { guests.restore(read(kept)) }
        lane.scheduleWithFixedDelay({ runCatching { guests.tick() } }, TabWire.HERE_MS, TabWire.HERE_MS, TimeUnit.MILLISECONDS)
        lane.execute { refreshHows() }
    }

    private fun refreshHows() {
        guests.hows = setOf(How.LINK) + (if (X11.possible()) setOf(How.FOLLOWS) else emptySet()) + if (EuShell.here()) setOf(How.GLUED) else emptySet()
    }

    private fun menu(g: TabGuests.Guest): List<Pair<String, () -> Unit>> = buildList {
        if (!g.asleep) add("Move back to ${g.owner}" to { lane.execute { guests.giveBack(g.owner, g.tab) } })
        if (g.pin == null) add("Pin here" to { lane.execute { if (!guests.pin(g.owner, g.tab, true)) EventQueue.invokeLater { say("${g.owner} can't keep this tab pinned.") } } })
        else add("Unpin" to { lane.execute { guests.pin(g.owner, g.tab, false) } })
        add("Close" to { lane.execute { guests.giveBack(g.owner, g.tab, close = true) } })
    }

    /** A family app's tab was dropped here, or handed over ("Move to…"); [then] on the UI thread, true when it came. */
    fun take(drag: String, then: (Boolean) -> Unit = {}) = lane.execute {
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
        if (!g.asleep) { extras.shown = id; if (g.how == How.LINK) lane.execute { guests.place(g.owner, g.tab, TabWire.Place(0, 0, 0, 0, 0, true)) }; return }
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
    fun answer(req: JSONObject): JSONObject? =
        if (req.optString("act") == "offer") { take(req.optString("drag")); FamilySocket.ok(app) } else guests.answer(req)

    private fun sync() {
        extras.guests = guests.all.map { StripExtras.Guest(id(it), it.title, it.asleep) }
        if (!closed) keep(write(guests.all.filter { it.pin != null }))
    }

    /** Where the page of the guest in view stands; every other guest's is out of view. */
    fun place(window: Long, left: Int, top: Int, right: Int, bottom: Int, inView: Boolean) {
        val shown = extras.shown
        lane.execute {
            guests.all.filter { !it.asleep && it.how != How.LINK }.forEach { g ->
                val at = TabWire.Place(window, left, top, right, bottom, inView && id(g) == shown)
                if (placed[id(g)] == g.lease to at) return@forEach
                placed[id(g)] = g.lease to at
                if (g.how == How.GLUED) EuShell.host(g.lease, at)
                guests.place(g.owner, g.tab, at)
            }
            placed.keys.retainAll(guests.all.map { id(it) }.toSet())
        }
    }

    /** What dragging a guest on carries. */
    fun dragOf(id: String): TabWire.Drag? = by(id)?.let { guests.drag(it.owner, it.tab) }

    /** This app closes: what is awake goes home (a pinned one stays in the settings). */
    fun closing() { val pinned = write(guests.all.filter { it.pin != null }); closed = true; keep(pinned); runCatching { lane.submit { guests.closing() }.get(3, TimeUnit.SECONDS) } }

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

        fun write(l: List<TabGuests.Guest>): String = JSONArray(l.map { JSONObject().put("owner", it.owner).put("tab", it.tab).put("link", it.link).put("title", it.title).put("pin", it.pin) }).toString()
        fun read(s: String?): List<TabGuests.Guest> = runCatching {
            val a = JSONArray(s ?: "[]")
            (0 until a.length()).map { a.getJSONObject(it) }.map { TabGuests.Guest(it.getString("owner"), it.getString("tab"), it.getString("link"), it.getString("title"), How.LINK, "", 0, it.getString("pin"), true) }
        }.getOrDefault(emptyList())
    }
}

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
    var away by remember(window) { mutableStateOf(window.extendedState and Frame.ICONIFIED != 0) }
    var size by remember(window) { mutableStateOf(window.contentSize()) }
    DisposableEffect(window) {
        val s = java.awt.event.WindowStateListener { away = window.extendedState and Frame.ICONIFIED != 0 }
        val c = object : java.awt.event.ComponentAdapter() {
            override fun componentResized(e: java.awt.event.ComponentEvent?) { size = window.contentSize() }
            override fun componentShown(e: java.awt.event.ComponentEvent?) { size = window.contentSize() }
        }
        window.addWindowStateListener(s); window.addComponentListener(c)
        onDispose { window.removeWindowStateListener(s); window.removeComponentListener(c) }
    }
    val strip = x.strip
    LaunchedEffect(strip, size, away, x.shown, x.menuOpen, x.dragging, x.guests) {
        val r = strip
        val id = X11.windowId(window) ?: 0L
        if (r == null) { host.place(id, 0, 0, 0, 0, false); return@LaunchedEffect }
        fun dp(v: Float) = kotlin.math.round(v / density).toInt().coerceAtLeast(0)
        host.place(id, dp(r.left), dp(r.bottom), (size.width - dp(r.right)).coerceAtLeast(0), 0, !away && !x.menuOpen && !x.dragging)
    }
}

private fun Frame.contentSize(): java.awt.Dimension = (this as? javax.swing.JFrame)?.contentPane?.size ?: size
