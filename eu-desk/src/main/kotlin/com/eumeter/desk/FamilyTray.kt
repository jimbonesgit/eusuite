package com.eumeter.desk

import org.freedesktop.dbus.DBusPath
import org.freedesktop.dbus.Struct
import org.freedesktop.dbus.Tuple
import org.freedesktop.dbus.annotations.DBusInterfaceName
import org.freedesktop.dbus.annotations.Position
import org.freedesktop.dbus.connections.impl.DBusConnection
import org.freedesktop.dbus.connections.impl.DBusConnectionBuilder
import org.freedesktop.dbus.interfaces.DBus
import org.freedesktop.dbus.interfaces.DBusInterface
import org.freedesktop.dbus.interfaces.Properties
import org.freedesktop.dbus.messages.DBusSignal
import org.freedesktop.dbus.types.UInt32
import org.freedesktop.dbus.types.Variant
import java.awt.image.BufferedImage
import java.io.File

/**
 * THE FAMILY'S TRAY ICON (eusync, euweather; any family program that wants
 * one): the desktop's own StatusNotifierItem, spoken over D-Bus by us,
 * with its menu as com.canonical.dbusmenu, so the desktop draws the icon
 * and the MENU in its own look (native chrome stays native).
 *
 * WHY OUR OWN AND NOT A TRAY LIBRARY (2026-11-27). Both programs used
 * dorkbox's SystemTray over libayatana-appindicator. That cost:
 *  - a slow start: the library inspects the desktop (processes, GNOME's
 *    version and extensions) and brings up its own GTK loop before the icon
 *    exists — euweather's took about a minute, and its Settings said "this
 *    desktop has no tray" all that while;
 *  - the legacy ghost: libayatana falls back to an XEmbed icon on its own
 *    timers (the dead second eusync icon at login; eusync cleared the
 *    library's hook by writing into its class, TrayFallback). With no
 *    libayatana there is no fallback to clear: the ghost cannot exist;
 *  - the stuck icon: libappindicator raised NewIcon only when the icon's
 *    file NAME changed (eusync's twin-named files). Here every icon set is
 *    told to the desktop, and told AGAIN once things are quiet ([settle]);
 *  - a menu-only item: no Activate, so a click could only ever open the menu.
 *
 * The item is registered with org.kde.StatusNotifierWatcher (GNOME's
 * AppIndicator extension, KDE, and the others own that name) as soon as the
 * bus connection is made — a few milliseconds — and again whenever a
 * watcher (re)appears on the bus (the shell restarted, the extension was
 * turned on). [state] says, live, what is true: [State.STARTING] until the
 * first answer, [State.UP] while a watcher holds the item, [State.NO_TRAY]
 * while there is no watcher on the bus at all.
 *
 * CLICKS. With [onActivate] the item offers Activate: KDE calls it on a left
 * click; GNOME's AppIndicator extension (2026, version for shell 45–50)
 * opens the item's menu on a single left click and calls Activate on a
 * DOUBLE click (and SecondaryActivate on a middle click). Without it the
 * item is menu-only, as eusync's has always been (its menu opens at once on
 * a left click: an item that offers Activate makes GNOME wait out the
 * double-click time first). With eushell on (eushell/…/tray.js, Jim
 * 2026-11-29), a SINGLE left click on a family program's item calls
 * Activate at once and the right click opens the menu.
 *
 * THE ICON is the app's own mark, turned BITONE (Jim, 2026-11-27: every
 * family tray icon pure black and white, no grey): [TrayMark] makes, from
 * the mark's own shapes, one pixmap per size, every pixel either the tone
 * or transparent — white for a dark panel (GNOME's top bar is dark in light
 * and dark styles alike), black where a light panel is found ([PanelTone]).
 *
 * THE NEWEST STATE IS TOLD AGAIN AT REST ([settle]; Jim, 2026-12-24: eusync's
 * icon "frozen incomplete while saying sync carried"). Telling the desktop
 * once is not enough. Ubuntu's AppIndicator extension (appIndicator.js,
 * _onSignalAsync) notes a NewIcon or NewToolTip and asks for the property
 * 30 ms later, and until that asking and its 60 ms of batching are over
 * (about a tenth of a second, more when the shell is busy) a further signal
 * is only NOTED: nothing is asked for it until some LATER signal comes. So a
 * change told hard on the heels of another (the finished icon right after
 * the last frame of an animation, or after a progress line) stayed unseen
 * until the next change, which at rest is the next sync: an animation frame
 * under a menu that said "record carried". eusync's old lane waited half a
 * second before the resting icon and repeated it under a twin name; both
 * went with the tray library on 2026-12-20, on the belief that every icon
 * set here reaches the desktop. So: after the last thing told, once the
 * item has been quiet for each of [settle]'s times, the icon and the tooltip
 * are told again. The desktop then asks, and gets what is true now. The same
 * pixels again change nothing that is seen.
 *
 * Every call is cheap and thread-safe; nothing blocks the caller on the bus.
 * Anything failing means NO_TRAY, never a crash.
 */
class FamilyTray(
    /** The app's name, lowercase ("euweather"): the item's Id. */
    private val id: String,
    title: String,
    /** A left click (KDE) / double click (GNOME) at the icon's screen position; null = a menu-only item. */
    private val onActivate: ((x: Int, y: Int) -> Unit)? = null,
    /** A middle click; only with [onActivate]. */
    private val onSecondary: ((x: Int, y: Int) -> Unit)? = null,
    /** What a click runs INSTEAD when it did not come from the desktop's tray itself ([pressedByTray]); null: the same, whoever clicked. */
    private val onActivateOutside: (() -> Unit)? = null,
    /** What happened to the tray, one line each (the app's log). */
    private val note: (String) -> Unit = {},
    /** Told on the bus's own thread each time [state] changes. */
    private val onState: (State) -> Unit = {},
    /** A bus address; null = the session bus (tests give a private one). */
    private val address: String? = null,
    /**
     * How long after the LAST thing told the icon and tooltip are told again, in ms: each is counted from that last
     * telling, and anything told meanwhile starts them over. The first is longer than an animation's beat (eusync's
     * 350 ms), so nothing is repeated while a picture moves; the second is for a desktop that was busy at the first.
     * Empty: told once only (a test showing what that leaves behind).
     */
    private val settle: List<Long> = SETTLE,
) : AutoCloseable {
    enum class State { STARTING, UP, NO_TRAY }

    /** One line of the menu. */
    sealed class Item {
        /** Unclickable text (a status line). */
        data class Line(val text: String) : Item()
        /**
         * Something to do. [outside]: what a press runs INSTEAD when it did not come from the desktop's tray itself
         * ([pressedByTray]); null (every program but one that keeps something behind its window): [run], whoever pressed.
         */
        class Action(val text: String, val enabled: Boolean = true, val outside: (() -> Unit)? = null, val run: () -> Unit) : Item()
        object Separator : Item()
    }

    @Volatile var state: State = State.STARTING; private set
    private val lock = Any()
    @Volatile private var title = title
    @Volatile private var tooltip = ""
    @Volatile private var label = ""
    @Volatile private var labelGuide = ""
    @Volatile private var pixmaps: List<Pixmap> = emptyList()
    @Volatile private var items: List<Item> = emptyList()
    @Volatile private var revision = 1L
    @Volatile private var conn: DBusConnection? = null
    @Volatile private var closed = false
    private val busName = "org.kde.StatusNotifierItem-${ProcessHandle.current().pid()}-${serial.incrementAndGet()}"
    private val handlers = ArrayList<AutoCloseable>()
    /** The tellings-again that wait ([settle]); its one thread is made at the first of them. */
    private val again = java.util.concurrent.ScheduledThreadPoolExecutor(1) { r -> Thread(r, "eu-tray-$id-settle").apply { isDaemon = true } }
        .apply { removeOnCancelPolicy = true }
    private var waiting: List<java.util.concurrent.Future<*>> = emptyList()

    /** Starts on its own thread and returns at once; [state] follows. */
    fun start(): FamilyTray {
        Thread({ open() }, "eu-tray-$id").apply { isDaemon = true; start() }
        return this
    }

    private fun open() {
        try {
            val c = (if (address != null) DBusConnectionBuilder.forAddress(address) else DBusConnectionBuilder.forSessionBus())
                .withShared(false).build()
            conn = c
            c.requestBusName(busName)
            c.exportObject(ITEM_PATH, if (onActivate != null) ActivatableItem() else MenuOnlyItem())
            c.exportObject(MENU_PATH, Menu())
            // a watcher coming or going (the shell restarted, the extension was turned on or off)
            handlers += c.addSigHandler(DBus.NameOwnerChanged::class.java) { s ->
                if (s.name != WATCHER) return@addSigHandler
                if (s.newOwner.isNullOrEmpty()) set(State.NO_TRAY, "tray: the desktop's tray went away")
                else Thread({ register() }, "eu-tray-$id-again").apply { isDaemon = true; start() }
            }
            register()
        } catch (e: Throwable) {
            set(State.NO_TRAY, "tray: no session bus (${e.javaClass.simpleName}: ${e.message})")
        }
    }

    /** Hands the item to the watcher; NO_TRAY when there is none. */
    private fun register() {
        val c = conn ?: return
        if (closed) return
        try {
            val bus = c.getRemoteObject("org.freedesktop.DBus", "/org/freedesktop/DBus", DBus::class.java)
            if (!bus.NameHasOwner(WATCHER)) { set(State.NO_TRAY, "tray: no StatusNotifier watcher on the bus"); return }
            c.getRemoteObject(WATCHER, WATCHER_PATH, Watcher::class.java).RegisterStatusNotifierItem(busName)
            set(State.UP, "tray: in the desktop's tray")
        } catch (e: Throwable) {
            set(State.NO_TRAY, "tray: the watcher did not take the icon (${e.javaClass.simpleName}: ${e.message})")
        }
    }

    /**
     * Is the item still among the watcher's? Asked now and then (cheap): a
     * watcher that forgot it (it was restarted without the bus noticing) is
     * given it again.
     */
    fun look() {
        val c = conn ?: return
        if (closed) return
        runCatching {
            val bus = c.getRemoteObject("org.freedesktop.DBus", "/org/freedesktop/DBus", DBus::class.java)
            if (!bus.NameHasOwner(WATCHER)) { set(State.NO_TRAY, "tray: no StatusNotifier watcher on the bus"); return }
            val props = c.getRemoteObject(WATCHER, WATCHER_PATH, Properties::class.java)
            val held: Any? = props.Get<Any?>(WATCHER, "RegisteredStatusNotifierItems")
            val list = ((held as? Variant<*>)?.value ?: held) as? List<*> ?: return
            val mine = c.uniqueName
            if (list.none { held(it.toString(), busName, mine) }) register()
        }
    }

    private fun set(s: State, why: String) {
        val was = state
        state = s
        if (was != s) { note(why); runCatching { onState(s) } }
    }

    // ── what the item shows ────────────────────────────────────────────────

    /** The icon: [TrayMark.pixmaps] of the app's mark (or of a state picture). Told to the desktop every time. */
    fun setIcon(p: List<Pixmap>) { pixmaps = p; signal { SniSignals.NewIcon(ITEM_PATH) }; settleSoon() }

    /** Text beside the icon (GNOME and the Ayatana hosts show it); [guide] is the widest it gets, so the bar does not shift. */
    fun setLabel(text: String, guide: String = "") {
        if (text == label && guide == labelGuide) return
        label = text; labelGuide = guide
        signal { SniSignals.XAyatanaNewLabel(ITEM_PATH, text, guide) }
        settleSoon()
    }

    fun setTitle(t: String) { if (t == title) return; title = t; signal { SniSignals.NewTitle(ITEM_PATH) }; settleSoon() }

    fun setTooltip(t: String) { if (t == tooltip) return; tooltip = t; signal { SniSignals.NewToolTip(ITEM_PATH) }; settleSoon() }

    /**
     * THE LAST STATE ALWAYS WINS (the class's note, [settle]): whatever was told last is told again once the item has
     * been quiet, so a desktop that only noted it asks now. Anything told meanwhile starts the wait over; what is
     * told again does not.
     */
    private fun settleSoon() {
        if (settle.isEmpty() || closed) return
        synchronized(lock) {
            waiting.forEach { it.cancel(false) }
            waiting = runCatching { settle.map { ms -> again.schedule({ tellAgain() }, ms, java.util.concurrent.TimeUnit.MILLISECONDS) } }.getOrDefault(emptyList())
        }
    }

    private fun tellAgain() {
        if (closed) return
        signal { SniSignals.NewIcon(ITEM_PATH) }
        signal { SniSignals.NewToolTip(ITEM_PATH) }
    }

    /** The whole menu; sent again only when it differs from what is shown. */
    fun setMenu(next: List<Item>) {
        synchronized(lock) {
            if (sameMenu(items, next)) { items = next; return }
            items = next
            revision++
        }
        signal { DbusMenu.LayoutUpdated(MENU_PATH, UInt32(revision), 0) }
    }

    private fun sameMenu(a: List<Item>, b: List<Item>): Boolean = a.size == b.size && a.indices.all { i ->
        val x = a[i]; val y = b[i]
        when {
            x is Item.Line && y is Item.Line -> x.text == y.text
            x is Item.Action && y is Item.Action -> x.text == y.text && x.enabled == y.enabled
            else -> x === y
        }
    }

    private fun signal(make: () -> DBusSignal) {
        val c = conn ?: return
        runCatching { c.sendMessage(make()) }.onFailure { note("tray: could not tell the desktop: ${it.message}") }
    }

    override fun close() {
        closed = true
        runCatching { again.shutdownNow() }
        val c = conn ?: return
        conn = null
        handlers.forEach { runCatching { it.close() } }
        runCatching { c.releaseBusName(busName) }
        runCatching { c.close() }
    }

    // ── the StatusNotifierItem ─────────────────────────────────────────────

    private open inner class ItemCore : Properties {
        override fun getObjectPath() = ITEM_PATH

        @Suppress("UNCHECKED_CAST")
        override fun <A : Any?> Get(iface: String, name: String): A = (all()[name] ?: Variant("")) as A
        override fun <A : Any?> Set(iface: String, name: String, value: A) = Unit
        override fun GetAll(iface: String): Map<String, Variant<*>> = if (iface == SNI || iface.isEmpty()) all() else emptyMap()

        fun all(): Map<String, Variant<*>> {
            val px = pixmaps
            return linkedMapOf(
                "Category" to Variant("ApplicationStatus"),
                "Id" to Variant(id),
                "Title" to Variant(title),
                "Status" to Variant("Active"),
                "WindowId" to Variant(0),
                "IconName" to Variant(""),
                "IconThemePath" to Variant(""),
                "IconPixmap" to Variant(px, "a(iiay)"),
                "OverlayIconName" to Variant(""),
                "OverlayIconPixmap" to Variant(emptyList<Pixmap>(), "a(iiay)"),
                "AttentionIconName" to Variant(""),
                "AttentionIconPixmap" to Variant(emptyList<Pixmap>(), "a(iiay)"),
                "AttentionMovieName" to Variant(""),
                "ToolTip" to Variant(ToolTip("", px, title, tooltip), "(sa(iiay)ss)"),
                "ItemIsMenu" to Variant(onActivate == null),
                "Menu" to Variant(DBusPath(MENU_PATH)),
                "XAyatanaLabel" to Variant(label),
                "XAyatanaLabelGuide" to Variant(labelGuide),
            )
        }
    }

    private inner class MenuOnlyItem : ItemCore(), SniMenuOnly {
        override fun ContextMenu(x: Int, y: Int) = Unit
        override fun Scroll(delta: Int, orientation: String) = Unit
    }

    private inner class ActivatableItem : ItemCore(), SniActivatable {
        override fun ContextMenu(x: Int, y: Int) = Unit
        override fun Scroll(delta: Int, orientation: String) = Unit
        override fun Activate(x: Int, y: Int) = clicked { onActivate?.invoke(x, y) }
        override fun SecondaryActivate(x: Int, y: Int) = clicked { (onSecondary ?: onActivate)?.invoke(x, y) }
        // (who clicked, asked while the call is still this thread's: [pressedByTray])
        private fun clicked(run: () -> Unit) {
            val out = onActivateOutside
            if (out != null && !pressedByTray()) { note("tray: the icon was clicked by a program that is not the desktop's tray"); later(out) } else later(run)
        }
    }

    // ── the menu (com.canonical.dbusmenu) ─────────────────────────────────

    private inner class Menu : DbusMenu, Properties {
        override fun getObjectPath() = MENU_PATH

        override fun GetLayout(parentId: Int, recursionDepth: Int, propertyNames: List<String>): LayoutReply<UInt32, MenuNode> {
            val list = items
            val node = if (parentId == 0) MenuNode(0, rootProps(), list.mapIndexed { i, it -> Variant(MenuNode(i + 1, props(it), emptyList()), NODE_SIG) as Variant<*> })
            else list.getOrNull(parentId - 1)?.let { MenuNode(parentId, props(it), emptyList()) } ?: MenuNode(parentId, emptyMap(), emptyList())
            return LayoutReply(UInt32(revision), node)
        }

        override fun GetGroupProperties(ids: List<Int>, propertyNames: List<String>): List<ItemProps> {
            val list = items
            val wanted = if (ids.isEmpty()) (0..list.size).toList() else ids
            return wanted.map { i -> ItemProps(i, if (i == 0) rootProps() else list.getOrNull(i - 1)?.let(::props) ?: emptyMap()) }
        }

        override fun GetProperty(id: Int, name: String): Variant<*> =
            (if (id == 0) rootProps() else items.getOrNull(id - 1)?.let(::props).orEmpty())[name] ?: Variant("")

        override fun Event(id: Int, eventId: String, data: Variant<*>, timestamp: UInt32) {
            if (eventId != "clicked") return
            val it = items.getOrNull(id - 1) as? Item.Action ?: return
            if (!it.enabled) return
            // (who sent this, asked of the bus while the call is still this thread's: [pressedByTray]. EventGroup comes through here.)
            val out = it.outside
            if (out != null && !pressedByTray()) { note("tray: \u201c${it.text}\u201d was pressed by a program that is not the desktop's tray"); later(out) } else later(it.run)
        }

        override fun EventGroup(events: List<MenuEvent>): List<Int> {
            for (e in events) Event(e.id, e.eventId, e.data, e.timestamp)
            return emptyList()
        }

        override fun AboutToShow(id: Int): Boolean = false
        override fun AboutToShowGroup(ids: List<Int>): AboutReply<List<Int>, List<Int>> = AboutReply(emptyList(), emptyList())

        @Suppress("UNCHECKED_CAST")
        override fun <A : Any?> Get(iface: String, name: String): A = (menuProps()[name] ?: Variant("")) as A
        override fun <A : Any?> Set(iface: String, name: String, value: A) = Unit
        override fun GetAll(iface: String): Map<String, Variant<*>> = menuProps()

        private fun menuProps(): Map<String, Variant<*>> = linkedMapOf(
            "Version" to Variant(UInt32(3)),
            "TextDirection" to Variant("ltr"),
            "Status" to Variant("normal"),
            "IconThemePath" to Variant(emptyList<String>(), "as"),
        )

        private fun rootProps(): Map<String, Variant<*>> = mapOf("children-display" to Variant("submenu"))

        /** All of a line, its kind too: GNOME keeps what is not sent, so a line that took a separator's number stayed one and could not be pressed (2026-12-29). */
        private fun props(it: Item): Map<String, Variant<*>> = when (it) {
            is Item.Line -> mapOf("type" to Variant("standard"), "label" to Variant(it.text.replace("_", "__")), "enabled" to Variant(false))
            is Item.Action -> mapOf("type" to Variant("standard"), "label" to Variant(it.text.replace("_", "__")), "enabled" to Variant(it.enabled))
            Item.Separator -> mapOf("type" to Variant("separator"), "label" to Variant(""), "enabled" to Variant(true))
        }
    }

    /**
     * WHO PRESSED (2026-12-25). A menu line is pressed by a D-Bus call, and the session bus lets any program of the
     * account make that call: "Open" and "Quit" of a tray item were anybody's to press. For most programs that is no
     * more than starting or ending them, which that program could do anyway. For one that keeps something behind its
     * window (eusafe: an unlocked vault), "Open" pressed by another program put it on the screen. So a line may say
     * what to do INSTEAD when the press is not the tray's own ([Item.Action.outside]), and this says whose it was.
     *
     * The tray's own: the call came from the bus name that owns the watcher the item is registered with (GNOME's
     * AppIndicator extension is the watcher AND draws the icons, inside the shell), or from a desktop's own panel
     * program ([HOSTS]: KDE's plasmashell draws the icons while kded holds the watcher), told by the FILE that
     * connection's process runs, which must be the very one at its place in the system's folders: not by its name,
     * which a program can arrange for itself ([FamilyProgram]; 2026-12-25, the seventh read). Anything else, and
     * anything that cannot be asked, is not the tray. Asked while the call is being handled, on its thread.
     * What this does not close: a program that takes the watcher's name before the desktop does is "the tray" to
     * every item on the bus (and no icon is then drawn by anyone); docs/EUSAFE.md §14.49.
     */
    internal fun pressedByTray(): Boolean = runCatching {
        val c = conn ?: return false
        val sender = org.freedesktop.dbus.connections.AbstractConnection.getCallInfo()?.source ?: return false
        val bus = c.getRemoteObject("org.freedesktop.DBus", "/org/freedesktop/DBus", DBus::class.java)
        if (runCatching { bus.GetNameOwner(WATCHER) }.getOrNull() == sender) return true
        val pid = bus.GetConnectionUnixProcessID(sender).toLong()
        isHost(FamilyProgram.look(pid))
    }.getOrDefault(false)

    /** Off the bus's thread: an app's callback must never hold up the desktop's call. */
    private fun later(r: () -> Unit) {
        Thread({ runCatching(r).onFailure { note("tray: a click failed: ${it.message}") } }, "eu-tray-$id-click").apply { isDaemon = true; start() }
    }

    companion object {
        /** Is a watcher's entry ("<name>", "<name>/path", "<name>@/path") this item's? */
        fun held(entry: String, busName: String, unique: String): Boolean =
            listOf(busName, unique).any { n -> entry == n || entry.startsWith("$n/") || entry.startsWith("$n@") }

        /** The panel programs that draw tray icons while another program holds the watcher's name. */
        val HOSTS = setOf("plasmashell", "gnome-shell", "cinnamon", "xfce4-panel", "lxqt-panel", "mate-panel", "budgie-panel", "waybar")
        /** [p] runs one of [HOSTS]: the very file at that place here, and not one that was given its name ([FamilyProgram.Seen.runs]). */
        fun isHost(p: FamilyProgram.Seen): Boolean = p.started != null && isHost(p.exe) && p.named

        /** [exe] is a place one of [HOSTS] stands at, in the system's own folders (where this account cannot put a file). */
        fun isHost(exe: String?): Boolean = exe != null && (exe.startsWith("/usr/") || exe.startsWith("/bin/")) &&
            !exe.startsWith("/usr/local/") && exe.substringAfterLast('/') in HOSTS

        const val WATCHER = "org.kde.StatusNotifierWatcher"
        const val WATCHER_PATH = "/StatusNotifierWatcher"
        const val SNI = "org.kde.StatusNotifierItem"
        const val ITEM_PATH = "/StatusNotifierItem"
        const val MENU_PATH = "/MenuBar"
        /** [settle] as every program has it. */
        val SETTLE = listOf(450L, 2_500L)
        private const val NODE_SIG = "(ia{sv}av)"
        private val serial = java.util.concurrent.atomic.AtomicInteger()
    }
}

// ── the wire's shapes (dbus-java reads the @Position fields) ──────────────

/** One size of the icon: ARGB32, big-endian (A, R, G, B per pixel), as the StatusNotifierItem spec has it. */
class Pixmap(
    @field:Position(0) @JvmField val width: Int,
    @field:Position(1) @JvmField val height: Int,
    @field:Position(2) @JvmField val argb: ByteArray,
) : Struct()

class ToolTip(
    @field:Position(0) @JvmField val iconName: String,
    @field:Position(1) @JvmField val icon: List<Pixmap>,
    @field:Position(2) @JvmField val title: String,
    @field:Position(3) @JvmField val text: String,
) : Struct()

class MenuNode(
    @field:Position(0) @JvmField val id: Int,
    @field:Position(1) @JvmField val props: @JvmSuppressWildcards Map<String, Variant<*>>,
    @field:Position(2) @JvmField val children: @JvmSuppressWildcards List<Variant<*>>,
) : Struct()

class ItemProps(
    @field:Position(0) @JvmField val id: Int,
    @field:Position(1) @JvmField val props: @JvmSuppressWildcards Map<String, Variant<*>>,
) : Struct()

class MenuEvent(
    @field:Position(0) @JvmField val id: Int,
    @field:Position(1) @JvmField val eventId: String,
    @field:Position(2) @JvmField val data: Variant<*>,
    @field:Position(3) @JvmField val timestamp: UInt32,
) : Struct()

/** GetLayout's two answers (revision, layout). */
class LayoutReply<A, B>(@field:Position(0) @JvmField val a: A, @field:Position(1) @JvmField val b: B) : Tuple()

/** AboutToShowGroup's two answers (updatesNeeded, idErrors). */
class AboutReply<A, B>(@field:Position(0) @JvmField val a: A, @field:Position(1) @JvmField val b: B) : Tuple()

@DBusInterfaceName("org.kde.StatusNotifierItem")
interface SniMenuOnly : DBusInterface {
    fun ContextMenu(x: Int, y: Int)
    fun Scroll(delta: Int, orientation: String)
}

/** The item with Activate: what GNOME's extension looks for (by introspection) before it sends a double click. */
@DBusInterfaceName("org.kde.StatusNotifierItem")
interface SniActivatable : DBusInterface {
    fun Activate(x: Int, y: Int)
    fun SecondaryActivate(x: Int, y: Int)
    fun ContextMenu(x: Int, y: Int)
    fun Scroll(delta: Int, orientation: String)
}

/** The item's signals (sent only; the interface is never exported as such). */
@DBusInterfaceName("org.kde.StatusNotifierItem")
interface SniSignals : DBusInterface {
    class NewIcon(path: String) : DBusSignal(path)
    class NewTitle(path: String) : DBusSignal(path)
    class NewToolTip(path: String) : DBusSignal(path)
    class XAyatanaNewLabel(path: String, @JvmField val label: String, @JvmField val guide: String) : DBusSignal(path, label, guide)
}

@DBusInterfaceName("com.canonical.dbusmenu")
interface DbusMenu : DBusInterface {
    fun GetLayout(parentId: Int, recursionDepth: Int, propertyNames: List<String>): LayoutReply<UInt32, MenuNode>
    fun GetGroupProperties(ids: List<Int>, propertyNames: List<String>): List<ItemProps>
    fun GetProperty(id: Int, name: String): Variant<*>
    fun Event(id: Int, eventId: String, data: Variant<*>, timestamp: UInt32)
    fun EventGroup(events: List<MenuEvent>): List<Int>
    fun AboutToShow(id: Int): Boolean
    fun AboutToShowGroup(ids: List<Int>): AboutReply<List<Int>, List<Int>>

    class LayoutUpdated(path: String, @JvmField val revision: UInt32, @JvmField val parent: Int) : DBusSignal(path, revision, parent)
}

@DBusInterfaceName("org.kde.StatusNotifierWatcher")
interface Watcher : DBusInterface {
    fun RegisterStatusNotifierItem(service: String)
}

/**
 * THE MARK, BITONE. A pixel belongs to the mark when it is opaque and
 * bright (the mark's colours on the family's dark tile, or a white state
 * picture on nothing); everything else — the tile, the dark knockouts
 * between shapes — is left transparent. Each size is worked out from the
 * full picture by how much of the pixel the mark covers (half or more = the
 * tone), so even the smallest size holds only the tone and transparency:
 * pure black and white, no grey, no soft edge.
 */
object TrayMark {
    /** The sizes handed to the desktop; it picks the one that fits its bar. */
    val SIZES = listOf(16, 22, 24, 32, 48, 64)

    /** Is (x, y) of [img] part of the mark? */
    fun inMark(argb: Int): Boolean {
        val a = argb ushr 24 and 0xff
        val r = argb shr 16 and 0xff; val g = argb shr 8 and 0xff; val b = argb and 0xff
        return a >= 128 && maxOf(r, g, b) >= 128
    }

    /** The mark's square box in [img]: its shapes' bounds, made square about their centre; null = no mark. */
    fun box(img: BufferedImage): IntArray? {
        var x0 = Int.MAX_VALUE; var y0 = Int.MAX_VALUE; var x1 = -1; var y1 = -1
        for (y in 0 until img.height) for (x in 0 until img.width) if (inMark(img.getRGB(x, y))) {
            if (x < x0) x0 = x; if (x > x1) x1 = x; if (y < y0) y0 = y; if (y > y1) y1 = y
        }
        if (x1 < 0) return null
        val side = maxOf(x1 - x0 + 1, y1 - y0 + 1)
        val cx = (x0 + x1 + 1) / 2.0; val cy = (y0 + y1 + 1) / 2.0
        return intArrayOf(Math.round(cx - side / 2.0).toInt(), Math.round(cy - side / 2.0).toInt(), side)
    }

    /**
     * [img] at [size]×[size], every pixel [white] (or black) or transparent.
     * [trim]: the mark's own bounds fill the square (a mark on its tile);
     * false: the picture's frame is kept (a set of state pictures that must
     * line up with each other).
     */
    fun bitone(img: BufferedImage, size: Int, white: Boolean, trim: Boolean = true): BufferedImage {
        val (bx, by, side) = (if (trim) box(img) else null) ?: intArrayOf(0, 0, maxOf(img.width, img.height))
        val out = BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB)
        val tone = if (white) 0xFFFFFFFF.toInt() else 0xFF000000.toInt()
        val scale = side.toDouble() / size
        for (ty in 0 until size) for (tx in 0 until size) {
            val sx0 = bx + tx * scale; val sy0 = by + ty * scale
            val xs = Math.floor(sx0).toInt(); val ys = Math.floor(sy0).toInt()
            val xe = Math.ceil(sx0 + scale).toInt(); val ye = Math.ceil(sy0 + scale).toInt()
            var cover = 0.0; var area = 0.0
            for (y in ys until ye) for (x in xs until xe) {
                val wx = minOf(x + 1.0, sx0 + scale) - maxOf(x.toDouble(), sx0)
                val wy = minOf(y + 1.0, sy0 + scale) - maxOf(y.toDouble(), sy0)
                if (wx <= 0 || wy <= 0) continue
                val w = wx * wy
                area += w
                if (x in 0 until img.width && y in 0 until img.height && inMark(img.getRGB(x, y))) cover += w
            }
            if (area > 0 && cover / area >= 0.5) out.setRGB(tx, ty, tone)
        }
        return out
    }

    /** One [Pixmap] per [SIZES], ready for [FamilyTray.setIcon]. */
    fun pixmaps(img: BufferedImage, white: Boolean = !PanelTone.light(), trim: Boolean = true): List<Pixmap> =
        SIZES.map { s -> pixmap(bitone(img, s, white, trim)) }

    fun pixmap(img: BufferedImage): Pixmap {
        val w = img.width; val h = img.height
        val bytes = ByteArray(w * h * 4)
        var i = 0
        for (y in 0 until h) for (x in 0 until w) {
            val p = img.getRGB(x, y)
            bytes[i++] = (p ushr 24).toByte(); bytes[i++] = (p shr 16).toByte(); bytes[i++] = (p shr 8).toByte(); bytes[i++] = p.toByte()
        }
        return Pixmap(w, h, bytes)
    }

    /** A picture from the program's resources ("/euweather-icon.png"). */
    fun resource(path: String, from: Class<*> = TrayMark::class.java): BufferedImage? =
        runCatching { from.getResourceAsStream(path)?.use { javax.imageio.ImageIO.read(it) } }.getOrNull()
}

/**
 * IS THE PANEL LIGHT? The icon is white unless it is. GNOME's top bar is
 * dark in its light style too, so on GNOME the answer is no; KDE's panel
 * follows its colour scheme (kdeglobals' window background); elsewhere it
 * is taken as dark, the common case. `EU_TRAY_TONE=light|dark` overrides.
 */
object PanelTone {
    fun light(env: Map<String, String> = System.getenv(), home: File = File(System.getProperty("user.home"))): Boolean {
        when (env["EU_TRAY_TONE"]?.lowercase()) { "light" -> return true; "dark" -> return false }
        val desk = env["XDG_CURRENT_DESKTOP"].orEmpty().uppercase()
        if ("KDE" in desk) return kdeLight(runCatching { File(home, ".config/kdeglobals").readLines() }.getOrDefault(emptyList()))
        return false
    }

    /** kdeglobals' [Colors:Window] BackgroundNormal ("r,g,b") is light (its luminance over half)? */
    fun kdeLight(lines: List<String>): Boolean {
        var inWindow = false
        for (raw in lines) {
            val l = raw.trim()
            if (l.startsWith("[")) { inWindow = l == "[Colors:Window]"; continue }
            if (inWindow && l.startsWith("BackgroundNormal=")) {
                val c = l.substringAfter('=').split(',').mapNotNull { it.trim().toIntOrNull() }
                if (c.size < 3) return false
                return (0.2126 * c[0] + 0.7152 * c[1] + 0.0722 * c[2]) / 255.0 > 0.5
            }
        }
        return false
    }
}
