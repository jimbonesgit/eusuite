package com.eumeter.look.desk

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.painter.Painter
import com.eumeter.common.EuLink
import com.eumeter.desk.TabLender
import com.eumeter.desk.TabWire.How
import com.eumeter.desk.XdgPaths
import com.eumeter.look.LocalStripExtras
import com.eumeter.look.StripExtras
import com.eumeter.look.TabItem
import org.json.JSONObject
import java.awt.Frame
import java.io.File

/**
 * THE FAMILY STRIP FOR AN APP OF ONE PAGE (euweather, eutime, eumessages, eubooks; docs/SHARED_TABS.md §14).
 *
 * As a HOST: other family apps' tabs come into a strip over its page, the strip there only while it holds one
 * (the plain case stays plain: one page, no strip). As an OWNER: its one page is its one tab. Handed to another
 * app (a drag of that tab, "Move to…", euhome's "Bring here"), the page is drawn in a window of its own laid
 * over the host's page ([OnePageLent]) and this app's own window steps aside ([away]) until it comes home, so
 * the page is never drawn twice. Closed there, it is as if its own window had been closed ([closedThere]).
 *
 * Kept guests are this app's own settings (`~/.config/<app>/guests.json`), never its record.
 */
class OnePageTabs(val app: String, private val closedThere: () -> Unit, private val cameHome: () -> Unit = {}) {
    val extras = StripExtras()
    private val kept = File(XdgPaths.config, "$app/guests.json")
    val host = HostTabs(app, extras, runCatching { kept.readText() }.getOrNull(), keep = { t -> runCatching { com.eumeter.common.SafeFile.writeText(kept, t) } })

    /** Its page is in another app's strip now. */
    var away by mutableStateOf(false)
        private set

    /**
     * Started only to give its page to another app ([HostTabs.WAIT]): no window of its own until it is asked for, it comes
     * home, or nobody has taken the page after half a minute (so it never runs on with nothing to see).
     */
    var waiting by mutableStateOf(false)
        private set
    fun started(args: Array<String>) {
        if (HostTabs.WAIT !in args) return
        waiting = true
        Thread({ Thread.sleep(30_000); waiting = false }, "eu-$app-wait").apply { isDaemon = true }.start()
    }

    /** Its own window has nothing to show now: the page is elsewhere or about to be, and no other app's tab is in it. */
    val aside: Boolean get() = (away || waiting) && extras.guests.isEmpty()

    @Volatile private var page: Pair<String, String> = EuLink(app, "page", label = app).format() to app

    /** What its page is now: [link] opens it again, [title] names its tab. */
    fun page(link: String, title: String) { page = link to title }
    fun pageNow(): Pair<String, String> = page

    val owner = OwnerTabs(app,
        lentOut = { away = true; waiting = false; routeNotifications(true) },
        home = { _, _ -> away = false; waiting = false; routeNotifications(false); cameHome(); com.eumeter.desk.SelfWindow.raise() },
        closed = { away = false; routeNotifications(false); closedThere() })

    /**
     * A LENT APP'S NOTIFICATIONS (docs/SHARED_TABS.md §19): while its page is lent its own window has stepped aside, so
     * what it would notify is shown by the host, as the host's (eu-desk FamilyNotify `lentTo`); home again, its own.
     */
    private fun routeNotifications(lent: Boolean) {
        com.eumeter.desk.FamilyNotify.lentTo = if (!lent) null else object : com.eumeter.desk.FamilyNotify.Route {
            // (its window stays while it holds other apps' tabs: then it has a window of its own, and its notifications are its own)
            override fun send(title: String, body: String, urgent: Boolean, tag: String?, click: (() -> Unit)?): Boolean? =
                if (extras.guests.isNotEmpty()) null else owner.notify(owner.idOf(page.first), title, body, urgent, tag, click)
            override fun withdraw(tag: String) = owner.unnotify(owner.idOf(page.first), tag)
        }
    }

    private fun own(): TabLender.Tab? {
        val (link, title) = page
        val id = owner.idOf(link)
        return if (owner.offer(id, link, title)) TabLender.Tab(id, link, title) else null
    }

    /** The `tab` words on this app's family socket. */
    fun answer(req: JSONObject): JSONObject? = host.answer(req, owner, listed = { listOfNotNull(own()) })

    fun moveTo(h: String, failed: () -> Unit = {}) { val (link, title) = page; owner.moveTo(owner.idOf(link), link, title, h, failed) }

    /**
     * Its page is asked for now (the app's own icon, or the tray). Lent and
     * the tab in front, it comes forward where it is; lent behind another of the host's tabs it comes home to its own window.
     */
    fun needed() {
        waiting = false
        val (inView, behind) = owner.lent.toList().partition { it.place?.shown == true }
        behind.forEach { owner.bringHome(it) }
        if (inView.isNotEmpty()) com.eumeter.desk.SelfWindow.raise()
    }

    // asked for by name, its page behind another of the host's tabs: it comes home rather than nothing showing
    init { com.eumeter.desk.SelfWindow.wanted = { needed() } }

    private val news = com.eumeter.desk.TabNews()

    /**
     * The app's own signal of something new (docs/SHARED_TABS.md §16): [newest] is the newest thing wanting a look
     * (an unread message's time, the time an alarm rang), null when nothing does. Said whenever it may have changed,
     * from any thread; while the page is lent, a newer thing puts the orb on the host's tab ([com.eumeter.desk.TabNews]).
     */
    fun news(newest: Long?) {
        val id = owner.idOf(page.first)
        val say = news.next(newest, lent = owner.lender.leaseOf(id) != null) ?: return
        owner.badge(id, say)
    }

    /**
     * The app quits: its page comes home first (nothing to open: it is going); what is in its window closes with it
     * (CLOSING A WINDOW CLOSES WHAT IS IN IT, docs/SHARED_TABS.md §25: its guests close in their owners).
     */
    fun closing() { routeNotifications(false); runCatching { owner.quitting(false) }; host.closing(); host.stop() }

    /** The app quits ([then]: its own end), other programs' windows held in its strip closed first, their questions waited for (§25). */
    fun quit(then: () -> Unit) = host.closeThen { com.eumeter.desk.EndSure.leaving(); closing(); then() }

    /** Its window closes while the app goes on (to the tray, still listening): what is in the window closes all the same (§25). */
    fun windowClosing(then: () -> Unit) = host.closeThen { host.closeHere(); then() }
}

/** [content] (the app's one page) under the strip of guests, inside the app's own window and theme. [close]: its own tab's ✕, the window's own close (§16). */
@Composable
fun OnePageStrip(t: OnePageTabs, window: Frame, close: (() -> Unit)? = null, content: @Composable () -> Unit) {
    val x = t.extras
    DisposableEffect(t) {
        x.guestDrag = { id -> with(TabDragHelp) { tabDragOutFor(t.host, x, id) } }
        x.ownLink = { i -> if (i == 0) t.pageNow() else null }
        x.ownDrag = { _ -> Modifier.tabDragOut("own-${t.app}", { t.pageNow().let { (l, ti) -> t.owner.drag(t.owner.idOf(l), l, ti) } }, { x.dragging = true }, me = t.app) { x.dragging = false; x.dragsEnded++ } }
        x.ownMenu = { _ -> t.owner.hosts.map { h -> "Move to $h" to { t.moveTo(h) } } }
        onDispose {}
    }
    HostTabsPlacing(t.host, window)
    CompositionLocalProvider(LocalStripExtras provides x) {
        Box(Modifier.fillMaxSize().tabDropTarget { d -> t.host.take(d.text()) }) {
            Column(Modifier.fillMaxSize()) {
                if (x.guests.isNotEmpty()) com.eumeter.look.FamilyTabs(listOf(TabItem("own", t.pageNow().second)), 0, onSelect = { x.shown = null }, onClose = close?.let { c -> { _: Int -> c() } }, onNew = null)
                Box(Modifier.weight(1f)) { if (!t.away) content() }
            }
        }
    }
}

/** Its page while it is lent: a window of its own over the host's page; lent only as a link, its own window comes forward when the host shows it. */
@Composable
fun OnePageLent(t: OnePageTabs, icon: Painter, onKey: (androidx.compose.ui.input.key.KeyEvent) -> Boolean = { false }, content: @Composable () -> Unit) {
    OwnerPages(t.owner, icon, onKey = { _, e -> onKey(e) }) { content() }
    for (it in t.owner.lent.toList()) if (it.how == How.LINK) LaunchedEffect(it.id, it.place?.shown) { if (it.place?.shown == true) com.eumeter.desk.SelfWindow.raise() }
}
