package com.eumeter.eumessages.desktop

import com.eumeter.look.EuSelectable
import kotlinx.coroutines.launch
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.eumeter.common.Reactions
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import com.eumeter.look.EuShapes
import com.eumeter.look.desk.euMouseBack
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.selection.DisableSelection
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Bookmark
import androidx.compose.animation.togetherWith
import androidx.compose.material.icons.outlined.AttachFile
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.NotificationsOff
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.MoveToInbox
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.Devices
import androidx.compose.material.icons.outlined.MailOutline
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.Computer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.isCtrlPressed
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import com.eumeter.eumessages.ByApp
import com.eumeter.eumessages.ByAppActs
import com.eumeter.eumessages.ByAppView
import com.eumeter.eumessages.Communities
import com.eumeter.eumessages.GridHomeState
import com.eumeter.eumessages.HomeView
import com.eumeter.eumessages.Kinds
import com.eumeter.eumessages.AppHead
import com.eumeter.eumessages.AppStrip
import com.eumeter.eumessages.Places
import com.eumeter.eumessages.stripEntries
import com.eumeter.eumessages.ReactionLine
import com.eumeter.eumessages.homeViews
import com.eumeter.eumessages.withCommunities
import com.eumeter.look.EuViewPick
import com.eumeter.eumessages.MailShowsChoices
import com.eumeter.eumessages.MailThreadLine
import com.eumeter.eumessages.MailView
import com.eumeter.eumessages.WhichInboxesButton
import com.eumeter.eumessages.WhichInboxesDialog
import com.eumeter.look.EuConfirm
import com.eumeter.look.EuIconAction
import com.eumeter.look.EuLabel
import com.eumeter.look.EuMouseTooltip
import com.eumeter.look.EuTooltipBox
import com.eumeter.eumessages.MailSortBar
import com.eumeter.eumessages.sortThreads
import com.eumeter.eumessages.rememberMailSort
import com.eumeter.look.EuListMemory
import java.io.File
import java.io.RandomAccessFile
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/**
 * ONE eumessages PER PERSON. The first holds a lock in its folder; a second
 * start (the dock, a click on a notification) leaves a note there asking the
 * first to show its window, and ends.
 */
private object Instance {
    private var held: Any? = null
    fun claim(home: File): Boolean {
        val lock = runCatching { RandomAccessFile(File(home, "lock"), "rw").channel.tryLock() }.getOrNull() ?: return false
        held = lock
        return true
    }
    /**
     * The lock, also where a copy closed long ago still holds it, frozen in Java's exit (eu-desk EndSure): nobody answers
     * then, that copy is ended if it is such a one, and this start goes on. Until 2026-12-26 every new start gave way to
     * it and nothing showed.
     */
    fun claimOrClear(home: File): Boolean = claim(home) ||
        (!com.eumeter.desk.FamilySocket.isRunning("eumessages") && com.eumeter.desk.EndSure.clearLeftovers("eumessages") > 0 &&
            (0 until 20).any { Thread.sleep(100); claim(home) })
    /** The running copy comes forward (with a link to open, if one was given): over the family socket, else (an older copy) its "show" file. */
    fun ask(home: File, link: String? = null, files: List<String> = emptyList()) {
        val req = if (files.isNotEmpty()) org.json.JSONObject().put("op", DeskFiles.OP_SHARE).put("paths", org.json.JSONArray(files))
            else if (link != null) org.json.JSONObject().put("op", "open").put("link", link) else org.json.JSONObject().put("op", "show")
        if (com.eumeter.desk.FamilySocket.ask(com.eumeter.common.EuApps.EUMESSAGES, req) == null)
            File(home, "show").writeText("")
    }

    /**
     * eumessages' family socket (eu-desk). Until 2026-11-18 "show" was a file
     * this process looked for every 400 ms for as long as it ran.
     */
    fun watch(home: File, show: () -> Unit, open: (String) -> Boolean, backup: (java.io.OutputStream) -> Unit = {},
              bell: (String, org.json.JSONObject) -> org.json.JSONObject? = { _, _ -> null },
              switches: () -> List<com.eumeter.common.FamilySwitches.Offer> = { emptyList() },
              tab: (org.json.JSONObject) -> org.json.JSONObject? = { null },
              linkIn: (org.json.JSONObject) -> org.json.JSONObject? = { null },
              carry: DeskCarry? = null,
              /** What else is answered (files shared in, eumeter's `use`), and what of it is on offer now. */
              more: (String, org.json.JSONObject) -> org.json.JSONObject? = { _, _ -> null }, moreOffers: () -> List<String> = { emptyList() }) {
        File(home, "show").delete()
        com.eumeter.desk.FamilySocket("eumessages", liveOffers = { carry?.offers().orEmpty() + moreOffers() }, offers = listOf("open", com.eumeter.desk.DeskBackup.BACKUP, com.eumeter.desk.DeskBackup.RESTORE, com.eumeter.desk.TabWire.OP) + DeskBellKeeper.OPS + com.eumeter.desk.DeskSwitches.OPS + com.eumeter.common.LinkFamily.IN) { op, req ->
            // eumeter's "What is recorded": which programs' notifications are read (DeskSwitchOffers)
            com.eumeter.desk.DeskSwitches.answer(op, req, switches())?.let { return@FamilySocket it }
            when (op) {
                // eusafe's sealed backups (docs/EUSAFE_PROTECT.md): written into eusafe's work folder; a restore is staged and used at the next start
                com.eumeter.desk.DeskBackup.BACKUP -> com.eumeter.desk.DeskBackup.answerBackup(req) { out -> backup(out) }
                com.eumeter.desk.DeskBackup.RESTORE -> com.eumeter.desk.DeskBackup.answerRestore(req) { input -> com.eumeter.desk.DeskBackup.stage(home, input, "eumessages") }
                "show" -> { show(); com.eumeter.desk.FamilySocket.ok() }
                "open" -> if (open(req.optString("link"))) com.eumeter.desk.FamilySocket.ok() else com.eumeter.desk.FamilySocket.err("not-found")
                // eumeter's bell (Bell.kt): eumeter desktop reads it, and tells its switches
                in DeskBellKeeper.OPS -> bell(op, req)
                // shared tabs (docs/SHARED_TABS.md §14): its page in another app's strip, others' tabs over it
                com.eumeter.desk.TabWire.OP -> tab(req)
                // eusync's Nearby hands over what the phone's eumessages said (Link, EusyncWire)
                com.eumeter.common.LinkFamily.IN -> linkIn(req)
                // eusafe handing eumessages its carry key (DeskCarry; docs/EUSAFE_PROTECT.md P4)
                com.eumeter.common.SealedCarry.KEY_IN -> carry?.keyIn(req) ?: com.eumeter.desk.FamilySocket.err("off")
                else -> more(op, req)
            }
        }.start()
    }
}

fun main(args: Array<String>) {
    // a backup handed back by eusafe is put in place now, before the folder is opened — only when no other copy runs on it
    if (!com.eumeter.desk.FamilySocket.isRunning("eumessages")) com.eumeter.desk.DeskBackup.applyPending(Store.defaultHome())
    val store = Store(Store.defaultHome())
    // a family link handed in at launch (eumeter's tile, when eumessages wasn't running)
    // (`--link=eu://…` or a bare link, eu-desk FamilyOpen; a running eumessages switches to that conversation, never a second window)
    val linkArg = com.eumeter.desk.FamilyOpen.linkArg(args)
    // files named at the start are shared in: a conversation is picked for them (FilesDesk)
    val fileArgs = DeskFiles.readable(com.eumeter.desk.FamilyOpen.pathArgs(args)).map { it.absolutePath }
    if (!Instance.claimOrClear(store.home)) { Instance.ask(store.home, linkArg, fileArgs); return }
    if (fileArgs.isNotEmpty()) DeskFiles.shared.value = DeskFiles.SharedIn(DeskFiles.readable(fileArgs))
    // this copy holds the folder: what the last run left half-done is put straight (a send cut short says so; a delete never undone is final)
    store.resume()
    Look.load(store)
    // this app's own "Tones follow the day and seasons" (eu-desk TonesPref; eumeter may set it for all)
    com.eumeter.look.EuTones.save = com.eumeter.desk.TonesPref.bind("eumessages") { com.eumeter.look.EuTide.enabled = it }
    // eumeter's "Hide the clock" is followed here too (eu-desk DeskClock; docs/ROUTINES.md §11.4)
    com.eumeter.desk.DeskClock.follow()
    val bus = Bus(store)
    // eumeter's bell on this computer (docs/DESKTOP_PARITY.md #2): every notification passes it first
    // …and while it holds, the desktop's do-not-disturb (GNOME; left alone elsewhere), put back after
    val dnd = DndHold(java.io.File(store.home, "dnd.json"), DeskDnd.detect(),
        java.io.File(com.eumeter.desk.XdgPaths.familyRuntime(), com.eumeter.common.DeskBell.DND_HELD_FILE))
    val bell = DeskBellKeeper(store.home, post = { t, b -> bus.tell(t, b) }, dnd = dnd).also { bus.bell = it; it.start() }
    bus.start()
    val link = Link(store, bus).also { it.start() }
    link.web = Web(store).also { it.start() }
    link.page = PageRead(store, link.web!!)
    link.own = Own(store, link.web!!).also { own -> bus.owned = own::pkgOf; own.start() }
    // the phone's messages carried sealed by eusync (Settings › Phone › Through eusync; off until switched on)
    link.carry = DeskCarry(store).also { it.start() }
    // what happens later (DeskLater): a message's time, a conversation to answer coming back, the rounds
    val later = DeskLater(store, canSend = { deskCanSend(link, it) }, send = { c, t -> deskSend(store, link, c, t) },
        tell = { title, words, _ -> bus.tell(title, words) }, mayTell = { bus.mayDeliver(it) }).also { bus.rounds = it; it.start() }
    // eumail's mail, read through its door when the inbox shows it (DeskEumail; nothing of it kept here)
    val mail = DeskEumail(store)
    // a Mark all read whose Undo time passed while eumessages was closed goes now; the rest when theirs comes
    DeskHeldRead.resume(store, bus, link, mail)
    // `--hidden` (the login autostart) is without a window only into the tray (Stay.kt): never a start nobody can see
    val shown = mutableStateOf("--hidden" !in args || !StayChoice.wanted(store, Hand.startsAtLogin))
    val raise = mutableStateOf(0)
    val wanted = mutableStateOf<Long?>(null)
    /** A family link to a conversation (eu://eumessages/thread/<pkg>|<key>), by that app's own key. */
    fun openLink(text: String): Boolean {
        val l = com.eumeter.common.EuLink.parse(text)?.takeIf { it.app == com.eumeter.common.EuApps.EUMESSAGES.name && it.kind == "thread" } ?: return false
        val (pkg, key) = l.id.split('|', limit = 2).let { it.getOrElse(0) { "" } to it.getOrElse(1) { "" } }
        val c = runCatching { store.convByKey(pkg, key) }.getOrNull()
        // a link to a conversation that is no longer here (deleted since): the window comes forward and says so
        // (App: "That conversation is no longer here."), and the asker is still told it was not found
        wanted.value = c?.id ?: GONE; shown.value = true; raise.value++
        return c != null
    }
    // its one page as a tab other family apps can take, and their tabs over it (docs/SHARED_TABS.md §14);
    // closed there, as its window's own close
    var closedThere: () -> Unit = {}
    val pageTabs = com.eumeter.look.desk.OnePageTabs("eumessages", closedThere = { closedThere() }, cameHome = { shown.value = true; raise.value++ })
    // a message come in while its page is lent: the host's tab wears the family's orb until chosen, down once all is read (§16)
    Thread({ kotlinx.coroutines.runBlocking { store.version.collect { runCatching { pageTabs.news(store.newestUnread()) } } } }, "eumessages-orb").apply { isDaemon = true }.start()
    Instance.watch(store.home, show = { shown.value = true; raise.value++ }, open = ::openLink, backup = store::writeBackup,
        switches = { DeskSwitchOffers.offers(store) + DeskUse.switch(store) }, tab = pageTabs::answer, linkIn = link::linkIn, carry = link.carry,
        more = { op, req ->
            when (op) {
                // another copy started with files: they are shared in here, and the window comes forward
                DeskFiles.OP_SHARE -> {
                    val files = DeskFiles.readable(req.optJSONArray("paths")?.let { a -> (0 until a.length()).map { a.optString(it) } }.orEmpty())
                    if (files.isEmpty()) com.eumeter.desk.FamilySocket.err("not-found")
                    else { DeskFiles.shared.value = DeskFiles.SharedIn(files); shown.value = true; raise.value++; com.eumeter.desk.FamilySocket.ok() }
                }
                // eumeter's "Let eumeter record these" (DeskUse)
                DeskUse.OP -> DeskUse.answer(store, req)
                else -> null
            }
        },
        moreOffers = { listOf(DeskFiles.OP_SHARE) + DeskUse.offers(store) },
        bell = { op, req ->
            bell.answer(op, req, bus.listening, bus.trouble) { item ->
                when {
                    item.ref.startsWith("conv:") -> item.ref.removePrefix("conv:").toLongOrNull()?.let { c -> bus.onOpen?.invoke(c); true } ?: false
                    item.ref.startsWith("entry:") -> runCatching { ProcessBuilder("gtk-launch", item.ref.removePrefix("entry:")).start(); true }.getOrDefault(false)
                    else -> false
                }
            }
        })
    linkArg?.let { openLink(it) }
    bus.onOpen = { wanted.value = it; shown.value = true; raise.value++ }
    val keys = WindowKeys()
    // LISTENING WITH THE WINDOW CLOSED IS IN THE TRAY OR NOT AT ALL (Stay.kt; docs/FAMILY_UI.md §22)
    var quitNow: () -> Unit = {}
    val stay = Stay(store, startedHidden = !shown.value, startsAtLogin = { Hand.startsAtLogin },
        hidden = { !shown.value && !pageTabs.away },
        open = { shown.value = true; raise.value++ }, quit = { quitNow() })
    // what shows of it, and its own Quit, for whoever asks on the family socket (euinstaller, for an update that waits)
    com.eumeter.desk.FamilyQuit.seen = { com.eumeter.desk.FamilyQuit.Seen(window = shown.value || pageTabs.away, tray = stay.up) }
    application {
        // WM_CLASS "eumessages" before the first window maps, so the dock shows the app's own entry from the start
        // (the desktop entry's StartupWMClass) rather than a stranger named after the main class (the family's fix)
        androidx.compose.runtime.remember {
            runCatching {
                val tk = java.awt.Toolkit.getDefaultToolkit()
                tk.javaClass.getDeclaredField("awtAppClassName").apply { isAccessible = true }.set(tk, "eumessages")
            }
        }
        val quit: () -> Unit = { pageTabs.quit { exitApplication() } }
        quitNow = { javax.swing.SwingUtilities.invokeLater { quit() } }
        // (the icon is made in here, never before: a picture read back in main() would wake AWT before Compose has set the display's scale)
        androidx.compose.runtime.remember { stay.start(); 0 }
        com.eumeter.desk.FamilyQuit.way = quitNow
        // CLOSING THE WINDOW QUITS. Only with the person's tray switch on AND the icon in the tray at this moment does
        // eumessages go on, there (Stay.kt). What is in the window closes with it either way (docs/SHARED_TABS.md §25).
        val closeWindow: () -> Unit = {
            if (stay.closeHides) pageTabs.windowClosing { shown.value = false } else quit()
        }
        closedThere = { javax.swing.SwingUtilities.invokeLater { closeWindow() } }
        // its page lent to another family app: drawn there, in a window of its own (eu-look/desktop OnePageTabs)
        val lentKeys = remember { WindowKeys() }
        com.eumeter.look.desk.OnePageLent(pageTabs, painterResource("eumessages-icon.png")) {
            App(store, bus, link, wanted = wanted.value, taken = { wanted.value = null }, quit = quit, mail = mail, keys = lentKeys, later = later, stay = stay)
        }
        Window(
            onCloseRequest = { closeWindow() },
            visible = shown.value && (!pageTabs.away || pageTabs.extras.guests.isNotEmpty()), title = "eumessages", icon = painterResource("eumessages-icon.png"),
            // made where it was left, so its first frame is there (eu-desk WindowMemory.opening)
            state = run { val o = remember { com.eumeter.desk.WindowMemory.opening("eumessages", 1080, 740, decorated = true) }; rememberWindowState(placement = if (o.maximized) androidx.compose.ui.window.WindowPlacement.Maximized else androidx.compose.ui.window.WindowPlacement.Floating, position = if (o.x != null && o.y != null) androidx.compose.ui.window.WindowPosition((o.x ?: 0).dp, (o.y ?: 0).dp) else androidx.compose.ui.window.WindowPosition.PlatformDefault, size = DpSize(o.width.dp, o.height.dp)) },
            // Ctrl+F, Ctrl+N, Esc: heard by the window wherever the caret is, once nothing inside wanted the key
            onKeyEvent = { keys.on(it) },
        ) {
            // the window reopens as it was left: size, place, maximised (eu-desk WindowMemory)
            androidx.compose.runtime.DisposableEffect(window) { val m = com.eumeter.desk.WindowMemory.follow(window, "eumessages"); onDispose { m.close() } }
            LaunchedEffect(raise.value) { if (raise.value > 0) { com.eumeter.desk.SelfWindow.front(window) } }
            androidx.compose.runtime.CompositionLocalProvider(LocalFrame provides window) {
                com.eumeter.look.desk.OnePageStrip(pageTabs, window, close = { closeWindow() }) { App(store, bus, link, wanted = wanted.value, taken = { wanted.value = null }, quit = quit, mail = mail, keys = keys, later = later, stay = stay, inSight = shown.value) }
            }
        }
    }
}

/** Settings › Where messages come from: the tray switch (Stay.kt). */
internal const val STAY_TITLE = "Keep listening in the tray when the window is closed"

/** Asked to open a conversation that is not here: no row has this id, so the window says "no longer here". */
private const val GONE = -1L

/** The window's keys, handed to whoever is on screen ([App] answers them). */
class WindowKeys { @Volatile var on: (KeyEvent) -> Boolean = { false } }

/**
 * What Enter did with a message. [told] = words for the line over the box (how it was handed over, or why
 * nothing happened); [kept] = nothing took the message, so it stays in the box.
 */
class Outcome(val told: String = "", val kept: Boolean = false)

private sealed interface Pane {
    data object None : Pane
    /** [find] = the words looked for inside it (Finding.kt); null = its find bar is closed. */
    /** [at] = the message it opens at (something sent, a reaction, a picture); null = its newest. */
    data class Thread(val id: Long, val find: String? = null, val at: Long? = null) : Pane
    /** A program itself, its own window held here (HomeDesk ProgramPane). */
    /** [back] = the conversation it was opened from (Back returns there); null = opened from the program's own place. */
    data class Program(val pkg: String, val back: Long? = null) : Pane
    data object Settings : Pane
    /** Starting a conversation (NewChat.kt). */
    data object New : Pane
    /** The mirror (Settings › What is kept): when messages reach the person, and through which programs. */
    data object Mirror : Pane
    /** A chat export read and waiting for its one question (shared ImportView): which name is the person's own. */
    data class Import(val read: DeskImport.Read) : Pane
}

/** The home's own steps back, for Esc wherever the caret is ([Inbox] sets them). */
internal class HomeBack { var arranging: () -> Boolean = { false }; var step: () -> Boolean = { false } }

/** The whole window: the inbox down the left, what is open beside it. */
@Composable
fun App(
    store: Store, bus: Bus?, link: Link? = null, wanted: Long? = null, taken: () -> Unit = {}, quit: () -> Unit = {},
    startOpen: Long? = null, startSettings: Boolean = false,
    /** For pictures of the screens (tests): [startOpen] with its find bar on these words; the New form. */
    startFind: String? = null, startNew: Boolean = false,
    /** eumail's mail (null = none: tests, or a build without it). */
    mail: DeskEumail? = null,
    /** The window's keys (null = no window: tests; the keys then work while something inside holds the caret). */
    keys: WindowKeys? = null,
    /** Enter, by whatever route there is now (DeskLater.kt deskSend), and whether eumessages can send by itself. */
    send: (Conv, String) -> Outcome = { c, t -> deskSend(store, link, c, t) },
    canSend: (Conv) -> Boolean = { deskCanSend(link, it) },
    /** What happens later (DeskLater): rounds held, messages waiting for their time. Null = none (tests). */
    later: DeskLater? = null,
    /** eushell answers on this session (it can hold a program's window here). Asked off the window's thread; a stand-in in tests. */
    eushell: () -> Boolean = { com.eumeter.desk.EuShell.here() },
    /** The tray switch and its icon (Stay.kt); null = none (tests of other things). [inSight]: this window is on screen. */
    stay: Stay? = null, inSight: Boolean = true,
) {
    val look by Look.state.collectAsState()
    var pane by remember { mutableStateOf<Pane>(if (startSettings) Pane.Settings else if (startNew) Pane.New else startOpen?.let { Pane.Thread(it, startFind) } ?: Pane.None) }
    val chips = remember { com.eumeter.look.EuChips() }
    // SEVERAL AT ONCE (Selecting.kt): held here so Escape leaves it first, wherever the caret is
    val selection = com.eumeter.look.rememberEuSelection<String>()
    // the line over a conversation's box (how its last message was handed over): kept while the window lives, so
    // leaving the thread and coming back still shows it
    val told = remember { androidx.compose.runtime.mutableStateMapOf<Long, String>() }
    var searchFocus by remember { mutableStateOf(0) }
    var findFocus by remember { mutableStateOf(0) }
    LaunchedEffect(wanted) {
        if (wanted != null) {
            // U97: a notification or a family link for a conversation deleted since — said, never a blank pane
            val there = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { store.conv(wanted) != null }
            if (there) pane = Pane.Thread(wanted) else chips.say("That conversation is no longer here.")
            taken()
        }
    }
    // someone who had "keep listening" the old way is told what changed: in the window, only when it is on screen, and
    // UNTIL THEY PUT IT AWAY (a change in what closing does; a word that goes by itself is too easy to miss)
    var changed by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(inSight) {
        if (inSight && stay != null && StayChoice.changeDue(store)) {
            kotlinx.coroutines.delay(1_500)   // (the icon has said by now whether it is in the tray)
            changed = StayChoice.changedWords(stay.wanted, stay.up)
        }
    }
    val changeSeen = { changed = null; StayChoice.changeSaid(store) }
    // a held Mark all read that eumail did not take when its time came: said here (DeskHeldRead has no screen)
    androidx.compose.runtime.DisposableEffect(Unit) { DeskHeldRead.trouble = { chips.say(it) }; onDispose { DeskHeldRead.trouble = null } }
    // DELETE, from every door (a row's menu, the thread's, the selection bar): out of sight at once, Undo on the chip
    val delete: (List<Conv>) -> Unit = { convs ->
        (pane as? Pane.Thread)?.let { p -> if (convs.any { it.id == p.id }) pane = Pane.None }
        Deleting.delete(store, chips, convs)
    }
    /** The settings' own place (eu-look EuSettings) while they are open: Esc asks it first. */
    var settingsAt by remember { mutableStateOf<String?>(null) }
    /** One step back inside the home (out of arranging; what narrows a place off): true = there was one. */
    val homeBack = remember { HomeBack() }
    var settingsPages by remember { mutableStateOf<com.eumeter.look.EuSettingsState?>(null) }
    val mirrorStep = remember { arrayOf<() -> Boolean>({ false }) }
    fun goBack(): Boolean {
        val p = pane
        return when {
            homeBack.arranging() -> true
            // a selection first (as it always was), then the find bar, then what is open
            selection.active -> { selection.clear(); true }
            p is Pane.Thread && p.find != null -> { pane = p.copy(find = null); true }
            // in the settings: a group's page back to the groups, a search cleared, before the settings close
            p == Pane.Settings && settingsPages?.back() == true -> true
            // the mirror: out of a figure's rows first, then back to the settings it was opened from
            p == Pane.Mirror -> { if (!mirrorStep[0]()) pane = Pane.Settings; true }
            // an import not gone through with: its pictures are not kept
            p is Pane.Import -> { DeskImport.drop(store, p.read.pictures.values); pane = Pane.None; true }
            // a program held here from a conversation: back to that conversation
            p is Pane.Program && p.back != null -> { pane = Pane.Thread(p.back); true }
            p != Pane.None -> { pane = Pane.None; true }
            else -> homeBack.step()
        }
    }
    /** Ctrl+F finds (inside the open conversation, else in the inbox), Ctrl+N starts one, Esc goes back a step. */
    fun onKey(e: KeyEvent): Boolean {
        if (e.type != KeyEventType.KeyDown) return false
        val p = pane
        return when {
            e.isCtrlPressed && e.key == Key.F -> { if (p is Pane.Thread) { if (p.find == null) pane = p.copy(find = "") else findFocus++ } else searchFocus++; true }
            e.isCtrlPressed && e.key == Key.N -> { pane = Pane.New; true }
            // Esc, Alt+Left, the mouse's back button (the family's Back on the computer)
            com.eumeter.look.euIsBackKey(e) -> goBack()
            else -> false
        }
    }
    androidx.compose.runtime.DisposableEffect(keys) { keys?.on = ::onKey; onDispose { keys?.on = { false } } }
    EuTheme(look) {
        Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxSize()) {
          androidx.compose.runtime.CompositionLocalProvider(LocalChips provides chips) {
          // "Clock hidden · Show the clock" while eumeter hides it (eu-look EuClockNote)
          com.eumeter.look.EuClockNote({ com.eumeter.desk.DeskClock.showAgain() }) {
          // FILES OR WORDS LET GO OVER THE WINDOW (or handed in when eumessages was started with files): for the open
          // conversation, or the one picked next (FilesDesk)
          // (a chat export among them is read as one and goes to the import screen, as on the phone; anything else is a file to send)
          val dropped by DeskFiles.shared.collectAsState()
          var sharedIn by remember { mutableStateOf<DeskFiles.SharedIn?>(null) }
          LaunchedEffect(dropped) {
              val got = dropped
              if (got != null && DeskImport.mayBeExport(got.files)) {
                  val read = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { DeskImport.read(store, got.files) }
                  if (read != null) { DeskFiles.shared.value = null; sharedIn = null; pane = Pane.Import(read); return@LaunchedEffect }
              }
              sharedIn = got
          }
          Box(Modifier.fillMaxSize().onKeyEvent(::onKey).euMouseBack { goBack() }.takesDrops { DeskFiles.shared.value = it }) {
                // the person's picture behind everything, where they chose one (MoreSettings)
                Behind(store)
                Row {
                    Inbox(store, bus, link, mail, (pane as? Pane.Thread)?.id, selection, searchFocus, Modifier.width(380.dp).fillMaxHeight(),
                        open = { id, find -> pane = Pane.Thread(id, find) }, openAt = { id, msg -> pane = Pane.Thread(id, at = msg) }, openItself = { pane = Pane.Program(it) },
                        toLink = { settingsAt = "WhatsApp and Signal on this computer"; pane = Pane.Settings }, settings = { settingsAt = null; pane = if (pane == Pane.Settings) Pane.None else Pane.Settings },
                        new = { pane = Pane.New }, quit = quit, delete = delete, homeBack = homeBack, engine = later, sharedIn = sharedIn)
                    Box(Modifier.width(1.dp).fillMaxHeight().background(MaterialTheme.colorScheme.outlineVariant))
                    Box(Modifier.weight(1f).fillMaxHeight()) {
                        val shows: @Composable (Pane) -> Unit = { p -> when (p) {
                            Pane.None -> Resting(store, bus)
                            is Pane.Import -> {
                                var working by remember(p) { mutableStateOf(false) }
                                val scope = androidx.compose.runtime.rememberCoroutineScope()
                                com.eumeter.eumessages.ImportView(p.read.export, p.read.pictures.size, working, cancel = { DeskImport.drop(store, p.read.pictures.values); pane = Pane.None }) { me, title ->
                                    working = true
                                    scope.launch { pane = Pane.Thread(kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { DeskImport.land(store, p.read, me, title) }) }
                                }
                            }
                            Pane.Settings -> androidx.compose.runtime.key(settingsAt) {
                                // fresh at each opening: the groups, no search
                                val pages = com.eumeter.look.rememberEuSettingsState(open = settingsAt?.let { "linked" }, focus = settingsAt)
                                androidx.compose.runtime.DisposableEffect(pages) { settingsPages = pages; onDispose { if (settingsPages === pages) settingsPages = null } }
                                SettingsPane(store, bus, link, mail, quit, stay, pages, openMirror = { pane = Pane.Mirror }, openImport = { pane = Pane.Import(it) }, close = { pane = Pane.None })
                            }
                            Pane.Mirror -> DeskMirror(store, open = { pane = Pane.Thread(it) }, step = { mirrorStep[0] = it }, back = { settingsAt = null; pane = Pane.Settings })
                            is Pane.Program -> ProgramPane(store, p.pkg, back = if (p.back != null) "Back to the conversation (Esc)" else "Back to eumessages (Esc)",
                                close = { pane = p.back?.let { Pane.Thread(it) } ?: Pane.None })
                            Pane.New -> NewPane(store, link, open = { pane = Pane.Thread(it) }, close = { pane = Pane.None })
                            // keyed: another conversation is a fresh pane, never the last one's rows while its own load
                            is Pane.Thread -> androidx.compose.runtime.key(p.id, p.at) {
                                ThreadPane(store, bus, link, p.id, p.at, p.find, { f -> (pane as? Pane.Thread)?.takeIf { it.id == p.id }?.let { pane = it.copy(find = f) } },
                                    findFocus, told, send, delete, gone = { pane = Pane.None }, canSend = canSend, openOther = { pane = Pane.Thread(it) }, sharedIn = sharedIn,
                                    holdProgram = { pane = Pane.Program(it, back = p.id) }, eushell = eushell, mail = mail)
                            }
                        } }
                        // PANES SLIDE AND FADE INTO EACH OTHER, as the phone's screens do; "Classic motion" (Settings ›
                        // Appearance) makes them simply change. The same pane (a conversation while words are looked
                        // for in it) is never animated into itself.
                        if (look.motion) androidx.compose.animation.AnimatedContent(
                            pane, label = "pane", contentKey = { paneKey(it) },
                            transitionSpec = {
                                // going in slides from the right, coming back to rest from the left; a short way, mostly a fade
                                val from = if (targetState == Pane.None) -1 else 1
                                (androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(200)) + androidx.compose.animation.slideInHorizontally(androidx.compose.animation.core.tween(240)) { from * it / 10 }) togetherWith
                                    androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(110))
                            },
                        ) { shows(it) } else shows(pane)
                    }
                }
            // THE FAMILY'S CHIP (eu-look EuChip), as the phone shows it: bottom centre, Undo where there is one
            // (the family's quiet chip, kept until OK or a swipe; its words can be selected)
            changed?.let { com.eumeter.look.EuChip(it, onDismiss = changeSeen, modifier = Modifier.align(Alignment.BottomCenter).padding(start = 24.dp, end = 24.dp, bottom = 76.dp), action = "OK", onAction = changeSeen, lines = 4) }
            com.eumeter.look.EuChipHost(chips, Modifier.align(Alignment.BottomCenter).padding(bottom = 24.dp), lifeMs = com.eumeter.eumessages.HeldReads.HOLD_MS)
          }
          }
          }
        }
    }
}

/**
 * Re-reads [read] whenever the store says something changed — OFF THE
 * WINDOW'S THREAD, as the phone's own `loaded` does (walkthrough 2026-11-21:
 * every arriving message re-ran each list query on the thread that draws).
 * [initial] until the first read lands; afterwards the last value stays on
 * screen while the next is read (no flash back to [initial]). The store's
 * reads are @Synchronized on its one connection.
 */
@Composable
internal fun <T> loaded(store: Store, vararg keys: Any?, initial: T, read: () -> T): T {
    val v by store.version.collectAsState()
    val state by androidx.compose.runtime.produceState(initial, v, *keys) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { read() }
    }
    return state
}

/** The store's change count, as a key for what must be asked again when anything changes. */
@Composable
private fun v0(store: Store): Int = store.version.collectAsState().value

/** What makes a pane another pane (for the motion between them): its kind, and for a conversation which one, never what is looked for in it. */
private fun paneKey(p: Pane): Any = when (p) { is Pane.Thread -> "thread" to (p.id to p.at); is Pane.Program -> "program" to p.pkg; else -> p::class }

/** No page read yet. */
private val EMPTY_PAGE = Store.Page(emptyList(), false, 0)

/** A conversation not read yet (as against one that is gone). */
private val NOT_YET = Any()

// ── the inbox ───────────────────────────────────────────────────────────────

@Composable
private fun Inbox(
    store: Store, bus: Bus?, link: Link?, mail: DeskEumail?, selected: Long?, selection: com.eumeter.look.EuSelection<String>,
    /** Ticks when the search box should take the caret (Ctrl+F with no conversation open). */
    searchFocus: Int, modifier: Modifier,
    /** Opens a conversation; with words, at the message that holds them (a search hit). */
    open: (Long, String?) -> Unit,
    /** …at one of its messages; a program itself; linking one (Settings). */
    openAt: (Long, Long) -> Unit, openItself: (String) -> Unit, toLink: (String) -> Unit,
    settings: () -> Unit, new: () -> Unit, quit: () -> Unit, delete: (List<Conv>) -> Unit,
    homeBack: HomeBack = HomeBack(), engine: DeskLater? = null,
    /** Dropped or shared in, waiting for its conversation (FilesDesk). */
    sharedIn: DeskFiles.SharedIn? = null,
) {
    val c = MaterialTheme.colorScheme
    val chips = LocalChips.current
    // what was being searched for is still in the box after the window was closed or eumessages restarted (kept at every key)
    var query by remember { mutableStateOf(store.pref("ui.search")) }
    fun search(q: String) { query = q; store.setPrefQuiet("ui.search", q) }
    val searchBox = remember { FocusRequester() }
    LaunchedEffect(searchFocus) { if (searchFocus > 0) runCatching { searchBox.requestFocus() } }
    var unreadOnly by remember { mutableStateOf(false) }
    var archived by remember { mutableStateOf(false) }
    var chosenPkg by remember { mutableStateOf<String?>(null) }
    var later by remember { mutableStateOf(false) }
    var space by remember { mutableStateOf<String?>(null) }
    var communities by remember { mutableStateOf(false) }
    var content by remember { mutableStateOf<String?>(null) }
    var openedCommunities by remember { mutableStateOf(setOf<String>()) }
    val look = LocalLook.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    // HOW MAIL SHOWS (Settings › Mail, the phone's MailView.Shows): messages only until one of its switches is on
    val shows = loaded(store, initial = MailView.Shows.MAIL_ELSEWHERE) { mail?.effective() ?: MailView.inForce(store.mailAlone, false, MailView.DEFAULT) }
    val fromEumail = loaded(store, initial = false) { mail?.on() == true }
    var emailSide by remember { mutableStateOf(false) }
    val onEmailSide = emailSide && shows == MailView.Shows.TWO_SIDES
    // THE HOME'S PLACES (the phone's, shared Places): each program for itself, the shared inbox where it is on, All
    // apps; the strip at the top goes between them. Not on the Email side.
    val side: (String) -> Boolean = { shows != MailView.Shows.TWO_SIDES || !DeskEumail.isMailSource(it) }
    val appRows = loaded<List<ByApp.Row>?>(store, shows, initial = null) { DeskApps.rows(store, link, side) }
    // the order by real use: worked out as the window opens, and again when it comes back after five minutes away;
    // left alone in between, so that nothing moves under the hand (ByApp.still)
    val inFrontNow = androidx.compose.ui.platform.LocalWindowInfo.current.isWindowFocused
    var cameBack by remember { mutableStateOf(0) }
    var leftAt by remember { mutableStateOf(0L) }
    LaunchedEffect(inFrontNow) { if (!inFrontNow) leftAt = System.currentTimeMillis() else if (leftAt > 0 && System.currentTimeMillis() - leftAt > 300_000) cameBack++ }
    val uses by androidx.compose.runtime.produceState<List<ByApp.Use>?>(null, shows, cameBack) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { store.uses(store.lastByApp(side).map { it.pkg to it.time }) }
    }
    var hand by remember { mutableStateOf(store.byAppHand) }
    val order = remember(uses, hand, appRows) { val u = uses; val r = appRows; if (u == null || r == null) null else ByApp.still(ByApp.order(u, hand), r.map { it.pkg }) }
    val placesOn = !onEmailSide
    /** The strip is there: there is at least one program to stand in it. */
    val stripOn = placesOn && order != null && (order.shown.isNotEmpty() || order.others.isNotEmpty())
    /** Not known yet which place this is: nothing is drawn under the bar for that moment. */
    val placing = placesOn && order == null
    var want by remember { mutableStateOf(store.place) }
    val place = if (stripOn) Places.at(want, order!!, look.inbox) else Places.INBOX
    /** All apps is the place. */
    val byApp = place == Places.APPS
    /** The program whose own place this is. */
    val inApp = place.takeIf { Places.isApp(it) }
    val inRow = inApp?.let { a -> appRows?.firstOrNull { it.pkg == a } }
    val pkg = inApp
    /** One filter at a time, as on the phone. */
    fun clear() { chosenPkg = null; unreadOnly = false; archived = false; later = false; space = null; communities = false; content = null }
    /** To another place of the home: kept, so that eumessages opens where it was left. */
    fun go(p: String) { if (p != place) clear(); want = p; scope.launch(kotlinx.coroutines.Dispatchers.IO) { store.place = p } }
    fun setView(v: Int) { Look.set(store) { it.copy(home = v) }; clear() }
    val ownSpaces = loaded(store, initial = emptyList()) { store.spaces(own = true) }
    val hasCommunities = loaded(store, initial = false) { store.hasCommunities() }
    val laterCount = loaded(store, initial = 0) { store.laterCount() }
    val kinds = loaded(store, inApp, initial = emptySet()) { store.contentKinds(inApp) }
    // EACH SIDE ITS OWN SCROLL (Messages | Email, and a search's finds), as on the phone: one list shared by them took
    // the place one had been read to into the other, and back (Jim, 2026-11-27: "jumps between scroll levels")
    val sideLists = List(3) { rememberLazyListState() }
    val sources = loaded(store, initial = emptyList()) { store.sources().filter { it.included && it.lastTime > 0 } }
    val archivedCount = loaded(store, initial = 0) { store.archivedCount() }
    val unreadConvs = loaded(store, initial = emptyList<Conv>()) { store.conversations(null, "", archived = false, unreadOnly = true).map { it.conv }.filter { !it.quiet } }
    // what the list searches: the typed words once typing pauses (the search reads every message, on the window's
    // thread: one per key pressed made typing stutter on a long history). Clearing is at once.
    var asked by remember { mutableStateOf("") }
    LaunchedEffect(query) { if (query.isBlank()) asked = query else { kotlinx.coroutines.delay(250); asked = query } }
    // null = not read yet: the empty inbox's card is for an inbox known to be empty, not one still loading
    val read = loaded<List<Hit>?>(store, asked, unreadOnly, archived, pkg, space, later, communities, initial = null) {
        // "Unread N" opens the N it counted: a muted conversation is out of that total, so out of this list too
        store.conversations(pkg, asked, archived, unreadOnly, space, later, communities).let { found -> if (unreadOnly && asked.isBlank()) found.filter { !it.conv.quiet } else found }
    }
    val allHits = read.orEmpty()
    // the conversations holding a message that did not go: their rows say so (the failure is seen without opening them)
    val notSent = loaded(store, initial = emptyMap()) { store.notSent() }
    // a side lists its own kind of what eumessages holds (mail programs' notifications on the Email side); a search reaches everything
    // (with mail off the store lists no mail program's conversation at all: Store.mailAlone)
    val sideHits = remember(allHits, shows, onEmailSide, asked) {
        when {
            shows != MailView.Shows.TWO_SIDES || asked.isNotBlank() -> allHits
            onEmailSide -> allHits.filter { DeskEumail.isMailSource(it.conv.pkg) }
            else -> allHits.filterNot { DeskEumail.isMailSource(it.conv.pkg) }
        }
    }
    // eumail's threads, asked through its door when this list shows mail (nothing of them is kept here)
    val wantsMail = mail != null && fromEumail && pkg == null && !archived && !later && space == null && !communities && content == null &&
        (shows == MailView.Shows.ONE_PLACE || onEmailSide || query.isNotBlank())
    val got = rememberMail(store, mail, wantsMail, query, unreadOnly)
    // NO MAIL TWICE (both of Settings › Mail's switches on): a mail program's conversation steps aside where eumail's
    // own row of that mail is listed (MailView.withoutDoubles; nothing is deleted)
    val hits = remember(sideHits, got.threads) { MailView.withoutDoubles(sideHits, got.threads) { DeskEumail.captured(it.conv) } }
    val unreadSources = remember(unreadConvs, got.threads) { MailView.withoutDoubles(unreadConvs, got.threads, captured = DeskEumail::captured).map { it.pkg } }
    val sort = rememberMailSort(remember(store) { storeMemory(store) })
    val threads = remember(got.threads, sort.value, onEmailSide) { if (onEmailSide) sortThreads(got.threads, sort.value) else got.threads }
    // THE UNREAD COUNT FOR WHAT IS SELECTED: the Messages side counts messages, the Email side mail, one place both
    val unreadCount = DeskEumail.sideUnread(shows, onEmailSide, unreadSources, if (wantsMail) got.threads else emptyList())
    if (archived && archivedCount == 0) archived = false
    if (communities && !hasCommunities && read?.isEmpty() == true) communities = false
    if (later && laterCount == 0 && read?.isEmpty() == true) later = false
    val narrowed = unreadOnly || archived || later || space != null || communities || content != null
    /** All apps itself is on screen; the grid is. */
    val apps = byApp && !narrowed && query.isBlank()
    val grid = look.home == HomeView.GRID && !onEmailSide && !narrowed && query.isBlank() && place == Places.INBOX
    val gridState = remember { GridHomeState() }
    if (!grid && gridState.arranging) gridState.arranging = false
    var arrangingApps by remember { mutableStateOf(false) }
    var othersOpen by remember { mutableStateOf(false) }
    if (!apps && arrangingApps) arrangingApps = false
    val arranging = arrangingApps || grid && gridState.arranging
    /** Back (and Esc): whatever narrows the place off. (The places stand side by side in the strip.) */
    fun back(): Boolean = when {
        narrowed -> { clear(); true }
        else -> false
    }
    homeBack.arranging = { if (arranging) { arrangingApps = false; gridState.arranging = false; true } else false }
    homeBack.step = ::back
    fun community(h: Hit) = h.conv.takeIf { it.community && !it.pinned }?.let { it.pkg to it.space }
    val sectionName = { p: String -> if (pkg == null) Sources.label(p) else null }
    fun toggleCommunity(id: String) { openedCommunities = if (id in openedCommunities) openedCommunities - id else openedCommunities + id }
    // SEVERAL AT ONCE (Selecting.kt): a long press or Ctrl+click picks; Escape or Close leaves
    // conversations and eumail's threads alike (Picks): every row of the list can be picked
    LaunchedEffect(hits, threads) { selection.keepOnly(com.eumeter.eumessages.Picks.all(hits, { it.conv.id }, if (wantsMail) threads else emptyList())) }
    Column(modifier.onPreviewKeyEvent { e ->
        if (selection.active && e.type == KeyEventType.KeyDown && e.key == Key.Escape) { selection.clear(); true } else false
    }) {
        if (selection.active) Box(Modifier.padding(top = 6.dp, bottom = 0.dp)) { InboxSelectionBar(store, bus, link, selection, hits.map { it.conv }, if (wantsMail) threads else emptyList(), mail, delete) }
        // THE FAMILY'S BAR (eu-look EuTopBar; A2, 2026-12-21), the phone's: the mark, the name, this page's acts, the gear last.
        // No rule under it: the search box follows.
        else if (arranging) com.eumeter.look.EuTopBar("eumessages", onBack = null, divider = false, start = { EuMark(28.dp) }) {
            if (grid) EuIconAction(Icons.Outlined.Add, "Add to the grid", { gridState.adding = true }, tint = c.onSurfaceVariant, tooltip = EuMouseTooltip)
            com.eumeter.ui.grid.EditDoneButton(onDone = { arrangingApps = false; gridState.arranging = false }, modifier = Modifier.padding(end = 8.dp))
        }
        else com.eumeter.look.EuTopBar("eumessages", onBack = null, divider = false, start = { EuMark(28.dp) }) {
            // NEW: start a conversation (NewChat.kt): the phone's plus, its name on demand
            EuIconAction(Icons.Outlined.Add, "New conversation (Ctrl+N)", new, tint = c.onSurfaceVariant, tooltip = EuMouseTooltip)
            // writing mail is eumail's: its own composer, by a link
            if (mail != null && fromEumail && (onEmailSide || shows == MailView.Shows.ONE_PLACE))
                EuIconAction(Icons.Outlined.Edit, "Write mail in eumail", { if (!mail.compose()) chips.say(EUMAIL_WONT_OPEN) }, tint = c.onSurfaceVariant, tooltip = EuMouseTooltip)
            // the gear, as on the phone: Mark all read (every conversation and thread the list shows; the chip
            // after it has Undo), Quit (the window's close only hides it while it keeps listening, and there is
            // no tray icon: this is the door out), then the way to every setting
            com.eumeter.look.EuGearMenu(onOpenSettings = settings, tint = c.onSurfaceVariant) {
                MarkAllRead(store, bus, link, mail, hits.map { it.conv }, if (wantsMail) threads else emptyList())
                // where the mail is (the Email side, or the one place): both of Settings › Mail's switches off, Undo in the chip
                if (onEmailSide || shows == MailView.Shows.ONE_PLACE) Action(MailView.STOP_TITLE) { stopShowingMail(store, mail, chips) }
                Divider()
                if (placesOn && place == Places.INBOX && look.inbox) View(homeViews(), look.home, label = Places.VIEW_LABEL) { setView(it) }
                if (grid) Action("Arrange tiles") { gridState.arranging = true }
                if (stripOn) Action("Arrange apps") { go(Places.APPS); arrangingApps = true }
                // each program for itself is the home; the shared inbox is one more place, by this switch
                if (placesOn) Switch(Places.INBOX_SWITCH, look.inbox) { on -> Look.set(store) { it.copy(inbox = on) }; if (on) go(Places.INBOX) else clear() }
                Divider()
                // the phone's two: who notifies, and whether notifications are held for the rounds
                val deliver = store.deliver
                Switch("eumessages notifies", deliver) { store.deliver = it; store.onLater?.invoke() }
                Switch("Rounds", deliver && store.roundsOn && store.roundTimes.isNotBlank(), enabled = deliver) { on ->
                    if (on && store.roundTimes.isBlank()) store.rounds = com.eumeter.eumessages.Rounds.THREE_A_DAY else { store.roundsOn = on; store.onLater?.invoke() }
                }
                Divider()
                Action("Quit eumessages") { quit() }
            }
        }
        // the family's one search field; the way out of a search is on the box itself (its ×)
        if (!arranging) com.eumeter.look.EuSearchField(
            query, ::search, Modifier.padding(horizontal = 12.dp).fillMaxWidth().focusRequester(searchBox),
            placeholder = if (inApp != null) "Search in ${Sources.label(inApp)}" else "Search names and messages",
        )
        // TWO SIDES: Messages | Email — the phone's tabs (TabRow + Tab + EuLabel); a search reaches both, so they step aside
        if (shows == MailView.Shows.TWO_SIDES && query.isBlank()) TabRow(selectedTabIndex = if (onEmailSide) 1 else 0, modifier = Modifier.padding(top = 6.dp)) {
            Tab(selected = !onEmailSide, onClick = { if (onEmailSide) { emailSide = false; clear() } }, text = { EuLabel(MailView.SIDE_MESSAGES) })
            Tab(selected = onEmailSide, onClick = { if (!onEmailSide) { emailSide = true; clear() } }, text = { EuLabel(MailView.SIDE_EMAIL) })
        }
        // a round in waiting (the phone's line): how many are held, and when they come
        // (opened: the shared inbox's unread where it is on; without it All apps, whose orbs say where they are)
        PickLine(sharedIn) { DeskFiles.shared.value = null }
        HeldLine(store, engine) { if (stripOn) go(if (look.inbox) Places.INBOX else Places.APPS); clear(); unreadOnly = look.inbox }
        // THE STRIP (the phone's): the home's one navigator. The shared inbox where it is on, each program used, All apps.
        if (stripOn && appRows != null && !arranging) AppStrip(
            stripEntries(order!!, appRows, place, look.inbox, unreadCount), place, deskLook(), ::go, Modifier.padding(top = 6.dp),
            hold = { go(Places.APPS); arrangingApps = true },
        )
        // A PROGRAM'S OWN PLACE: what can be done with it here, what is not here, and the one way to the program itself
        if (inRow != null && query.isBlank()) AppHead(inRow, ByApp.lacks(inRow.name, inRow.reach), { openItself(inRow.pkg) }, { toLink(inRow.pkg) }, { store.noLink = store.noLink + inRow.pkg })
        // the phone's own two rows: the views and what narrows the list (one at a time), then what messages carry
        if (!onEmailSide && !arranging && !byApp && !placing && (hits.isNotEmpty() || narrowed || grid)) Row(
            Modifier.padding(top = 8.dp).horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically,
        ) {
            if (place == Places.INBOX && (look.inbox || !stripOn)) EuViewPick(homeViews(), look.home, { setView(it) }, tooltip = EuMouseTooltip)
            if (narrowed) Chip("All", false) { clear() }
            val unreadHere = if (inApp == null) unreadCount else appRows?.firstOrNull { it.pkg == inApp }?.unread ?: 0
            if (unreadHere > 0 || unreadOnly) Chip("Unread $unreadHere", unreadOnly) { val v = !unreadOnly; clear(); unreadOnly = v }
            if (laterCount > 0 && inApp == null || later) Chip("To answer $laterCount", later) { val v = !later; clear(); later = v }
            if (hasCommunities && inApp == null || communities) Chip("Communities", communities) { val v = !communities; clear(); communities = v }
            if (inApp == null) for (sp in ownSpaces) Chip(sp, space == sp) { val v = if (space == sp) null else sp; clear(); space = v }
            // (the strip has the programs themselves: no chips of them beside it)
            if (archivedCount > 0) Chip("Archived", archived) { val v = !archived; clear(); archived = v }
        }
        val chips2 = Kinds.all.filter { it.first in kinds || content == it.first }
        if (!onEmailSide && !arranging && !byApp && !placing && query.isBlank() && chips2.isNotEmpty()) Row(
            Modifier.padding(top = 6.dp).horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) { for ((k, label) in chips2) Chip(label, content == k, small = true) { val v = if (content == k) null else k; clear(); content = v } }
        // the Email side's order: the phone's own bar (shared MailSortBar on eu-look's EuListBar)
        if (onEmailSide && threads.isNotEmpty()) MailSortBar(sort, Modifier.padding(horizontal = 12.dp).padding(top = 4.dp)) {
            Chip("Unread $unreadCount", unreadOnly, small = true) { unreadOnly = !unreadOnly }
        }
        if (bus != null && !bus.listening && bus.trouble.isNotBlank()) Notice("Not listening: ${bus.trouble}")
        for (s in loaded(store, initial = emptyList()) { store.sources().filter { it.included && it.hiddenAt > it.lastTime } })
            Notice("${Sources.label(s.pkg)} is telling the desktop that messages arrived, but not what they say. That is a setting inside ${Sources.label(s.pkg)}.")
        if (wantsMail && got.closed && mail != null) MailClosed {
            // off the window's thread (the door may take a moment); a refusal is said, not swallowed
            kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO).launch { if (!mail.openEumail()) chips.say(EUMAIL_WONT_OPEN) }
        }
        Spacer(Modifier.height(6.dp))
        val filtered = query.isNotBlank() || narrowed
        val rowsNow = appRows; val ord = order
        if (placing) Box(Modifier.fillMaxSize())
        else if (content != null) FoundList(store, link, content!!, inApp, toLink, openAt)
        else if (grid) DeskGrid(store, gridState, { open(it, null) }) { sp -> clear(); space = sp }
        else if (apps && read?.isEmpty() != true) {
            if (rowsNow != null && ord != null) ByAppView(
                rowsNow, ord, hand, arrangingApps, deskLook(),
                ByAppActs(
                    open = { go(it) }, openItself = openItself, link = toLink, noLink = { store.noLink = store.noLink + it },
                    hand = { hand = it; scope.launch(kotlinx.coroutines.Dispatchers.IO) { store.byAppHand = it } }, arrange = { arrangingApps = it },
                ),
                othersOpen = othersOpen, setOthersOpen = { othersOpen = it },
            )
        }
        else if (read == null) Box(Modifier.fillMaxSize())
        else if (hits.isEmpty() && threads.isEmpty()) when {
            onEmailSide && !filtered -> Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                Text(if (got.closed) "" else if (fromEumail) MailView.EMPTY_WITH_EUMAIL else MailView.EMPTY_ALONE, color = c.onSurfaceVariant, style = MaterialTheme.typography.bodyLarge)
            }
            // a search or a filter that finds nothing: what was asked, and the one step back to everything
            filtered -> Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                SelectionContainer {
                    Text(if (query.isNotBlank()) Places.nothingHolds(query) else Places.NOTHING_HERE, color = c.onSurfaceVariant, style = MaterialTheme.typography.bodyLarge)
                }
                TextButton({ search(""); clear() }) { EuLabel(if (query.isNotBlank() && !narrowed) Places.CLEAR_SEARCH else Places.SHOW_EVERYTHING) }
            }
            // nothing at all yet: the ways messages get here, each with its state and its step (FirstRun.kt)
            else -> FirstRun(store, bus, link, new, settings)
        // (a list per side, keyed: a state swapped under one list while a wheel's scroll still ran could spin)
        } else androidx.compose.runtime.key(if (query.isNotBlank()) 2 else if (onEmailSide) 1 else 0) { LazyColumn(Modifier.fillMaxSize(), state = sideLists[if (query.isNotBlank()) 2 else if (onEmailSide) 1 else 0]) {
            if (shows == MailView.Shows.ONE_PLACE && query.isBlank()) {
                // ONE PLACE: chats and eumail's threads in one list, newest first (the phone's MailView.mix)
                val rows = MailView.mix(hits, threads, time = { it.conv.lastTime }, pinned = { it.conv.pinned })
                withCommunities(Communities.arrange(rows) { r -> (r as? MailView.Row.Conv)?.let { community(it.item) } },
                    { r -> if (r is MailView.Row.Conv) r.item.conv.id.toString() else "mail" + (r as MailView.Row.Mail).thread.id }, openedCommunities, ::toggleCommunity, sectionName) { r ->
                    when (r) {
                        is MailView.Row.Conv -> ConvRow(store, bus, link, r.item, sources.size > 1 && pkg == null, r.item.conv.id == selected, selection, notSent[r.item.conv.id], delete) { open(r.item.conv.id, null) }
                        is MailView.Row.Mail -> MailRow(store, mail, r.thread, showSource = true, selection)
                    }
                }
            } else {
                // a side (or a search): eumail's threads first, then what eumessages itself holds
                if (threads.isNotEmpty() && query.isNotBlank()) item("mailHead") { ListHead(MailView.SEARCH_HEAD) }
                items(threads, key = { "mail" + it.id }) { t -> MailRow(store, mail, t, showSource = query.isNotBlank(), selection) }
                if (threads.isNotEmpty() && hits.isNotEmpty() && onEmailSide && query.isBlank()) item("capturedHead") { ListHead(MailView.CAPTURED_HEAD) }
                // each community's groups together under its name; a search shows every one it found
                withCommunities(Communities.arrange(hits, ::community), { it.conv.id }, openedCommunities, ::toggleCommunity, sectionName, all = asked.isNotBlank()) { h ->
                    ConvRow(store, bus, link, h, sources.size > 1 && pkg == null, h.conv.id == selected, selection, notSent[h.conv.id], delete) {
                        // a hit found by a message opens AT that message, marked, with next and previous (Finding.kt)
                        open(h.conv.id, if (h.snippet != null) com.eumeter.eumessages.Search.notInName(h.conv.title, com.eumeter.eumessages.Search.words(asked)).joinToString(" ").ifBlank { null } else null)
                    }
                }
            }
        } }
    }
}

// ── eumail's mail in the inbox ──────────────────────────────────────────────

/** What eumail answered: its threads, or [closed] when its door didn't answer. */
private class MailGot(val threads: List<MailView.Thread>, val closed: Boolean)

/**
 * eumail's threads for this list, asked off the window's thread: again when
 * the store changes, when the search or filter does, and every minute while
 * shown (mail arrives in eumail, which tells nobody). The last answer stays
 * on screen while the next is asked; a search waits for typing to pause.
 */
@Composable
private fun rememberMail(store: Store, mail: DeskEumail?, wants: Boolean, query: String, unreadOnly: Boolean): MailGot {
    // eumail is asked only when it may have changed (DeskEumail.asks): something here changed what it holds or
    // what is asked, the window came back to the front, or a minute passed with the list in front. A change of
    // eumessages' own store only lays a Mark all read waiting for its Undo over what eumail last said.
    val v by store.version.collectAsState()
    val asked by DeskEumail.asks.collectAsState()
    val inFront = androidx.compose.ui.platform.LocalWindowInfo.current.isWindowFocused
    val front by rememberUpdatedState(inFront)
    var back by remember { mutableStateOf(0) }
    var away by remember { mutableStateOf(false) }
    LaunchedEffect(inFront) { if (!inFront) away = true else if (away) { away = false; back++ } }
    var tick by remember { mutableStateOf(0) }
    LaunchedEffect(wants) { while (wants) { kotlinx.coroutines.delay(60_000); if (front) tick++ } }
    /** What eumail last said; null = closed or silent. */
    var said by remember { mutableStateOf<List<MailView.Thread>?>(emptyList()) }
    LaunchedEffect(wants, query, asked, back, tick) {
        if (!wants || mail == null) { said = emptyList(); return@LaunchedEffect }
        if (query.isNotBlank()) kotlinx.coroutines.delay(300)
        said = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            if (query.isNotBlank()) mail.search(query) else mail.inboxAsIs()
        }
    }
    return remember(said, v, unreadOnly, mail) {
        val s = said
        if (s == null) MailGot(emptyList(), closed = true)
        else MailGot((mail?.heldAsRead(s) ?: s).filter { !unreadOnly || it.unread > 0 }, closed = false)
    }
}

/** [DeskEumail.stopShowing], and the chip that says so with Undo: from the Email side's gear and from a mail row's menu. */
private fun stopShowingMail(store: Store, mail: DeskEumail?, chips: com.eumeter.look.EuChips) {
    val back = (mail ?: DeskEumail(store)).stopShowing()
    chips.offer(MailView.STOP_DONE) { back() }
}

/** Said when eumail's launcher is missing or would not start (writing, opening and replying to mail are all its own). */
private const val EUMAIL_WONT_OPEN = "eumail could not be opened from here."

/** A screen's order kept in the store's prefs (eu-look's EuListMemory). */
private fun storeMemory(store: Store) = EuListMemory.of({ store.pref(it).ifBlank { null } }, { k, v -> store.setPref(k, v) })

@Composable
private fun ListHead(text: String) {
    Text(text, Modifier.padding(start = 16.dp, top = 10.dp, bottom = 2.dp), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** eumail's door didn't answer: say so, and offer to open it. */
@Composable
private fun MailClosed(openEumail: () -> Unit) {
    Row(
        Modifier.padding(horizontal = 12.dp, vertical = 6.dp).fillMaxWidth().clip(EuShapes.Card).background(MaterialTheme.colorScheme.surfaceContainerHigh).padding(start = 12.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("eumail is closed", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        TextButton(onClick = openEumail) { EuLabel("Open") }
    }
}

/** One of eumail's threads (the phone's row, shared): a click opens it in eumail; a right click offers the rest; picked like any conversation. */
@OptIn(ExperimentalComposeUiApi::class, androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun MailRow(store: Store, mail: DeskEumail?, t: MailView.Thread, showSource: Boolean, selection: com.eumeter.look.EuSelection<String>) {
    var menu by remember { mutableStateOf(false) }
    var ctrl by remember { mutableStateOf(false) }
    val key = com.eumeter.eumessages.Picks.mail(t.id)
    val picked = key in selection
    val chips = LocalChips.current
    /** Into eumail by its launcher; when that is missing or will not start, said (it was silence). */
    fun hand(ok: Boolean?) { if (ok != true) chips.say(EUMAIL_WONT_OPEN) }
    Box {
        Row(Modifier.background(if (picked) MaterialTheme.colorScheme.secondaryContainer else androidx.compose.ui.graphics.Color.Transparent), verticalAlignment = Alignment.CenterVertically) {
            MailThreadLine(
                t, showSource, LocalLook.current.compact, shortWhen(t.time), accentBrush(), onAccent(),
                Modifier.weight(1f)
                    .onPointerEvent(PointerEventType.Press) { ctrl = it.keyboardModifiers.isCtrlPressed; if (it.buttons.isSecondaryPressed) menu = true }
                    // picked like any conversation: a long press or Ctrl+click starts it, then a click picks
                    .combinedClickable(
                        onClick = { if (selection.active || ctrl) selection.toggle(key) else hand(mail?.open(t)) },
                        onLongClick = { selection.toggle(key) },
                    ),
            )
            // the row's menu has a door that can be seen (a right click is the shortcut, not the only way)
            EuIconAction(Icons.Outlined.MoreVert, "More", { menu = true }, Modifier.size(36.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant, tooltip = EuMouseTooltip)
        }
        com.eumeter.look.EuMenu(menu, onDismissRequest = { menu = false }) {
            // READ IS ONE RULE (docs/EUMESSAGES_CLIENTS.md §Read): eumail is told, as on the phone
            val canMark by androidx.compose.runtime.produceState<Boolean?>(null, menu) {
                if (menu) value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { mail?.canMarkRead() == true }
            }
            com.eumeter.look.EuMenuItem({
                Column {
                    Text(if (t.unread > 0) "Mark read" else "Mark unread")
                    canMark?.let { Text(com.eumeter.eumessages.ReadReach.mailLine(it), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                }
            }, {
                menu = false
                kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO).launch {
                    val done = if (t.unread > 0) mail?.markRead(listOf(t.id)) else mail?.markUnread(listOf(t.id))
                    // eumail closed between the menu opening and the click: the mail is as it was there, and that is said
                    if (done != true) chips.say("eumail did not answer, so this mail is as it was there.")
                    store.bump()
                }
            }, enabled = canMark == true)
            com.eumeter.look.EuMenuItem({ Text("Open in eumail") }, { menu = false; hand(mail?.open(t)) })
            com.eumeter.look.EuMenuItem({ Text("Reply") }, { menu = false; hand(mail?.reply(t)) })
            if (t.address.isNotBlank()) com.eumeter.look.EuMenuItem({ Text("Write to ${t.address}") }, { menu = false; hand(mail?.compose(t.address)) })
            com.eumeter.look.EuMenuItem({ Text(MailView.STOP_TITLE) }, { menu = false; stopShowingMail(store, mail, chips) })
        }
    }
}

/**
 * Settings › Mail, as on the phone (its words and choices are the phone's own, shared/): the two ways mail shows
 * here, both off until switched on — each switch is the whole consent — then how it shows and which inboxes.
 */
@Composable
private fun MailSettings(store: Store, mail: DeskEumail) {
    val v by store.version.collectAsState()
    val installed = remember(v) { mail.installed() }
    val fromEumail = remember(v) { mail.on() }
    val shows = remember(v) { mail.effective() }
    var choosing by remember { mutableStateOf(false) }
    Head(MailView.SETTINGS_TITLE)
    Toggle(MailView.ALONE_TITLE, MailView.ALONE_ABOUT.replace("mail apps", "mail programs"), store.mailAlone) { store.mailAlone = it }
    // offered only with eumail here; without it the row is ghosted and says so, and nothing asks for it to be installed
    Toggle(MailView.EUMAIL_TITLE, if (installed) MailView.EUMAIL_ABOUT else MailView.eumailAbsent("computer"), fromEumail, enabled = installed) { mail.setFromEumail(it) }
    if (shows != MailView.Shows.MAIL_ELSEWHERE) MailShowsChoices(shows) { mail.setShows(it) }
    if (fromEumail) WhichInboxesButton(remember(v) { mail.picked() }) { choosing = true }
    if (choosing) {
        var accounts by remember { mutableStateOf<List<MailView.Account>?>(null) }
        LaunchedEffect(Unit) { accounts = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { mail.accounts() }.orEmpty() }
        WhichInboxesDialog(accounts, remember { mail.picked() }, done = { mail.setPicked(it) }) { choosing = false }
    }
}

@Composable
private fun Notice(text: String) {
    SelectionContainer {
        Text(text, Modifier.padding(horizontal = 12.dp, vertical = 6.dp).fillMaxWidth().clip(EuShapes.Card).background(MaterialTheme.colorScheme.surfaceContainerHigh).padding(10.dp),
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
internal fun Chip(label: String, on: Boolean, small: Boolean = false, icon: String? = null, onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    Row(
        Modifier.clip(EuShapes.Pill).background(if (on) c.primary.copy(alpha = 0.20f) else c.surfaceVariant.copy(alpha = if (small) 0.6f else 1f))
            .then(if (on) Modifier.border(1.dp, accentBrush(), EuShapes.Pill) else Modifier)
            .clickable(onClick = onClick).padding(horizontal = if (small) 10.dp else 12.dp, vertical = if (small) 4.dp else 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) { ProgramIcon(icon, 18.dp); Spacer(Modifier.width(6.dp)) }
        Text(label, style = if (small) MaterialTheme.typography.labelMedium else MaterialTheme.typography.labelLarge, color = if (small && !on) c.onSurfaceVariant else c.onSurface)
    }
}

@OptIn(ExperimentalComposeUiApi::class, androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
internal fun ConvRow(
    store: Store, bus: Bus?, link: Link?, h: Hit, showSource: Boolean, selected: Boolean, selection: com.eumeter.look.EuSelection<String>,
    /** The words of a message here that did not go (null = none): the row says so. */
    notSent: String?, delete: (List<Conv>) -> Unit, onOpen: () -> Unit,
) {
    val c = h.conv
    val look = LocalLook.current
    var menu by remember { mutableStateOf(false) }
    val unread = c.unread > 0
    val colors = MaterialTheme.colorScheme
    val own = parseColor(c.color)
    val key = com.eumeter.eumessages.Picks.conv(c.id)
    val picked = key in selection
    var ctrl by remember { mutableStateOf(false) }
    Box {
        Row(
            Modifier.fillMaxWidth().background(when { picked -> colors.secondaryContainer; selected -> colors.surfaceContainerHigh; else -> colors.background })
                .onPointerEvent(PointerEventType.Press) { ctrl = it.keyboardModifiers.isCtrlPressed; if (it.buttons.isSecondaryPressed) menu = true }
                // while anything is picked a click picks; a long press or Ctrl+click starts it
                .combinedClickable(
                    onClick = { if (selection.active || ctrl) selection.toggle(key) else onOpen() },
                    onLongClick = { selection.toggle(key) },
                ).padding(start = 16.dp, end = 2.dp).padding(vertical = if (look.compact) 5.dp else 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // a conversation with a colour of its own wears it as a ring round its face
            Box(if (own != null) Modifier.border(2.dp, own, CircleShape).padding(3.dp) else Modifier) { Face(store, c, if (look.compact) 38 else 46) }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(c.title, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false),
                        style = MaterialTheme.typography.titleMedium, fontWeight = if (unread) FontWeight.Bold else FontWeight.Normal)
                    // the small marks have their names on demand (a rest of the pointer)
                    if (c.pinned) { Spacer(Modifier.width(6.dp)); EuTooltipBox("Pinned", mouse = true) { Icon(Icons.Outlined.PushPin, "Pinned", Modifier.size(14.dp), tint = colors.onSurfaceVariant) } }
                    if (c.quiet) { Spacer(Modifier.width(6.dp)); EuTooltipBox("Muted: counted in grey, nothing raised", mouse = true) { Icon(Icons.Outlined.NotificationsOff, "Muted", Modifier.size(14.dp), tint = colors.onSurfaceVariant) } }
                }
                when {
                    // A MESSAGE HERE DID NOT GO: said on the row, so it is seen without opening the conversation
                    notSent != null && h.snippet == null -> Row {
                        Text("Not sent: ", style = MaterialTheme.typography.bodyMedium, color = colors.error, maxLines = 1, softWrap = false)
                        Text(notSent.replace('\n', ' '), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
                    }
                    h.snippet != null -> Text(h.snippet.replace('\n', ' '), maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
                    // TO ANSWER LATER (the phone's line): when it comes back, and the word the person left themselves
                    c.remindAt > 0 -> Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Outlined.Schedule, null, Modifier.size(14.dp), tint = colors.primary); Spacer(Modifier.width(4.dp))
                        Text(com.eumeter.eumessages.LaterWords.toAnswer(momentLabel(c.remindAt), c.remindNote), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium, color = colors.primary)
                    }
                    c.draft.isNotBlank() -> Row {
                        Text("Draft: ", style = MaterialTheme.typography.bodyMedium, color = colors.primary)
                        Text(c.draft.replace('\n', ' '), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium, fontStyle = FontStyle.Italic, color = colors.onSurfaceVariant)
                    }
                    else -> {
                        val who = when { c.lastOut -> "You: "; c.group && c.lastSender.isNotEmpty() -> c.lastSender + ": "; else -> "" }
                        Text(who + c.lastText.replace('\n', ' '), maxLines = 1, overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.bodyMedium, color = if (unread && !c.quiet) colors.onSurface else colors.onSurfaceVariant)
                    }
                }
                if (showSource) Text(Sources.label(c.pkg), style = MaterialTheme.typography.labelSmall, color = colors.secondary)
            }
            Spacer(Modifier.width(10.dp))
            Column(horizontalAlignment = Alignment.End) {
                Text(shortWhen(c.lastTime), style = MaterialTheme.typography.labelMedium, color = if (unread && !c.quiet) colors.primary else colors.onSurfaceVariant)
                if (unread) {
                    Spacer(Modifier.height(4.dp))
                    // a MUTED conversation keeps its count, in grey: it raised nothing, and it is not lost either (the phone's pill)
                    Box(Modifier.clip(CircleShape).then(if (c.quiet) Modifier.background(colors.surfaceVariant) else Modifier.background(accentBrush())).padding(horizontal = 7.dp, vertical = 1.dp)) {
                        Text(c.unread.toString(), style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = if (c.quiet) colors.onSurfaceVariant else onAccent())
                    }
                }
            }
            // the row's menu has a door that can be seen (a right click is the shortcut, not the only way)
            EuIconAction(Icons.Outlined.MoreVert, "More for ${c.title}", { menu = true }, Modifier.size(36.dp), tint = colors.onSurfaceVariant, tooltip = EuMouseTooltip)
        }
        ConvMenu(store, bus, c, menu, { menu = false }, delete, link)
    }
}

/**
 * What can be done with a conversation: the same list from the inbox row (⋮, or a right click) and from inside the
 * thread. THE PHONE'S MENU, in its order and words (2026-12-22): the plain things first (pin, read, answer later,
 * mute, archive), everything else behind one More. Two items are the computer's own: the number (a desktop
 * notification carries none, so it is typed once) and "This is a group" (it cannot always tell).
 */
@Composable
internal fun ConvMenu(store: Store, bus: Bus?, c: Conv, shown: Boolean, close: () -> Unit, delete: (List<Conv>) -> Unit, link: Link? = null) {
    val chips = LocalChips.current
    var more by remember { mutableStateOf(false) }
    var dialog by remember { mutableStateOf("") }
    LaunchedEffect(shown) { if (!shown) more = false }
    val app = Sources.label(c.pkg)
    val tile = remember(shown, c.id) { if (shown) store.tiles().firstOrNull { it.kind == "conv" && it.ref == c.id.toString() } else null }
    fun act(block: () -> Unit) { close(); block() }
    com.eumeter.look.EuMenu(shown, onDismissRequest = close) {
        com.eumeter.look.EuMenuItem({ EuLabel("Open in $app") }, { act { if (!Hand.open(store, c)) chips.say("Could not open $app from here. eumessages knows a program once a message has come from it on this computer.") } })
        com.eumeter.look.EuMenuItem({ EuLabel(if (c.pinned) "Unpin" else "Pin to top") }, { act { store.setPinned(c.id, !c.pinned) } })
        // WHERE IT GOES, said under it (ReadReach): "Also in the phone" / "Here only · Signal stays unread there"
        val line = if (c.unread > 0) DeskHeldRead.reach(link, c).let { (told, stays) -> com.eumeter.eumessages.ReadReach.readLine(told, stays) }
            else com.eumeter.eumessages.ReadReach.unreadLine(null)
        com.eumeter.look.EuMenuItem({
            Column {
                EuLabel(if (c.unread > 0) "Mark read" else "Mark unread")
                if (line.isNotEmpty()) EuLabel(line, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }, { act { if (c.unread > 0) Reading.markRead(store, bus, link, c) else store.markUnread(c.id) } })
        com.eumeter.look.EuMenuItem({ EuLabel(if (c.remindAt > 0) "To answer ${momentLabel(c.remindAt)}" else com.eumeter.eumessages.LaterWords.ANSWER_LATER) }, { close(); dialog = "later" })
        // MUTE, on the first level: messages still arrive and are counted in grey. What it does not silence is said.
        com.eumeter.look.EuMenuItem({
            Column {
                EuLabel(if (c.quiet) "Unmute" else "Mute")
                Text(com.eumeter.eumessages.LaterWords.mute(c.quiet, app, own = false, takenDown = store.deliver && store.takeOver), Modifier.widthIn(max = 240.dp),
                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }, { act { store.setNotify(c.id, if (c.quiet) 0 else 1) } })
        if (!more) {
            com.eumeter.look.EuMenuItem({ EuLabel(if (c.archived) "Unarchive" else "Archive") }, { act { store.setArchived(c.id, !c.archived) } })
            // the plain things above; everything else behind one More
            com.eumeter.look.EuMenuItem({ EuLabel("More…") }, { more = true })
        } else {
            fun pick(d: String) { close(); dialog = d }
            com.eumeter.look.EuMenuItem({ EuLabel(when (c.notify) { 1 -> "Notifications: muted"; 2 -> "Notifications: always through"; else -> "Notifications…" }) }, { pick("notify") })
            com.eumeter.look.EuMenuItem({ EuLabel("Colour…") }, { pick("colour") })
            com.eumeter.look.EuMenuItem({ EuLabel(if (tile != null) "Take off the grid" else "Put on the grid") }, { act { if (tile != null) store.removeTile(tile.id) else store.addTile("conv", c.id.toString()) } })
            com.eumeter.look.EuMenuItem({ EuLabel(if (c.addr.isBlank()) "Their number…" else "Number: ${c.addr}") }, { pick("number") })
            com.eumeter.look.EuMenuItem({ EuLabel(if (c.group) "Not a group" else "This is a group") }, { act { store.setGroup(c.id, !c.group) } })
            com.eumeter.look.EuMenuItem({ EuLabel(if (c.space.isEmpty()) "Group under…" else "Grouped under ${c.space}") }, { pick("group") })
            // a mail row's own way out of mail altogether (both of Settings › Mail's switches off; the chip has Undo)
            if (DeskEumail.isMailSource(c.pkg)) com.eumeter.look.EuMenuItem({ EuLabel(MailView.STOP_TITLE) }, { act { stopShowingMail(store, null, chips) } })
            com.eumeter.look.EuMenuItem({ EuLabel("Details") }, { pick("details") })
            com.eumeter.look.EuMenuItem({ EuLabel(if (c.archived) "Unarchive" else "Archive") }, { act { store.setArchived(c.id, !c.archived) } })
            // the destructive item last, after a divider (FAMILY_UI §6), as on the phone
            androidx.compose.material3.HorizontalDivider()
            com.eumeter.look.EuMenuItem({ EuLabel("Delete…", color = MaterialTheme.colorScheme.error) }, { pick("delete") })
        }
    }
    when (dialog) {
        "later" -> LaterDialog(store, c) { dialog = "" }
        // the phone's chooser, word for word (shared LaterWords.NOTIFY)
        "notify" -> AlertDialog(
            onDismissRequest = { dialog = "" }, title = { Text("Notifications") },
            text = {
                Column {
                    for ((state, label, what) in com.eumeter.eumessages.LaterWords.NOTIFY) Column(Modifier.fillMaxWidth().clickable { dialog = ""; store.setNotify(c.id, state) }.padding(vertical = 9.dp)) {
                        Text(label, style = MaterialTheme.typography.bodyLarge, fontWeight = if (c.notify == state) FontWeight.Bold else FontWeight.Normal,
                            color = if (c.notify == state) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
                        Text(what, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            },
            confirmButton = { TextButton({ dialog = "" }) { EuLabel("Close") } },
        )
        "number" -> {
            var text by remember { mutableStateOf(c.addr) }
            com.eumeter.look.EuFieldBox(
                onDismissRequest = { dialog = "" }, title = "Number for ${c.title}",
                content = { _ ->
                    Column {
                        Text("With country code, as in +44 7700 900123. With it, eumessages can open this chat itself when you write to them, and shows the same person's conversations in other programs.", style = MaterialTheme.typography.bodyMedium)
                        Spacer(Modifier.height(10.dp))
                        com.eumeter.look.EuOutlinedTextField(text, { text = it }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    }
                },
                confirmButton = { TextButton({ store.setAddr(c.id, text); dialog = "" }) { EuLabel("Save") } },
                dismissButton = { TextButton({ dialog = "" }) { EuLabel("Cancel") } },
            )
        }
        "colour" -> AlertDialog(
            onDismissRequest = { dialog = "" }, title = { Text("Colour") },
            text = {
                Column {
                    Text("This conversation in a colour of its own: its messages, its tile on the grid.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(8.dp))
                    ColourRow(c.color.ifBlank { null }) { store.setColor(c.id, it.orEmpty()); dialog = "" }
                }
            },
            confirmButton = { TextButton({ dialog = "" }) { EuLabel("Close") } },
        )
        "group" -> GroupDialog(store, c) { dialog = "" }
        "details" -> AlertDialog(
            onDismissRequest = { dialog = "" }, title = { Text("What $app sent") },
            // how the program described this conversation in its latest notification; all of it can be selected and copied
            text = { SelectionContainer { Text((if (c.addr.isNotEmpty()) "address: ${c.addr}\n" else "") + store.raw(c.id).ifBlank { "Nothing kept yet: this fills in with the conversation's next notification." }, Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState()), style = MaterialTheme.typography.bodyMedium) } },
            confirmButton = { TextButton({ dialog = "" }) { EuLabel("Close") } },
        )
        // the family's ask (eu-look EuConfirm); after it, the chip offers Undo for a few seconds (Deleting.kt)
        "delete" -> EuConfirm(
            title = "Delete this conversation?", confirm = "Delete", destructive = true,
            text = "“${c.title}” and its messages are removed from eumessages on this computer. Nothing changes in $app. Undo is offered for a few seconds; after that it is final.",
            onConfirm = { dialog = ""; delete(listOf(c)) }, onDismiss = { dialog = "" },
        )
    }
}

@Composable
internal fun ColourRow(current: String?, pick: (String?) -> Unit) {
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for (hex in Swatches) {
            val on = hex == current
            Box(
                Modifier.size(30.dp).clip(CircleShape).then(if (hex == null) Modifier.background(FamilyAmber) else Modifier.background(parseColor(hex)!!))
                    .then(if (on) Modifier.border(3.dp, MaterialTheme.colorScheme.onSurface, CircleShape) else Modifier).clickable { pick(hex) },
            )
        }
    }
}

// ── nothing open ────────────────────────────────────────────────────────────

@Composable
private fun Resting(store: Store, bus: Bus?) {
    val v by store.version.collectAsState()
    val listening = remember(v) { bus?.listening ?: true }
    Column(Modifier.fillMaxSize().padding(40.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        EuMark(84.dp, typing = listening)
        Spacer(Modifier.height(18.dp))
        Text(
            if (listening) "Listening. What Signal or a WhatsApp Web tab shows the desktop gathers here."
            else "Not listening.",
            style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.widthIn(max = 420.dp),
        )
        // why it is not listening, where the person is looking (it was only in Settings)
        if (!listening) bus?.trouble?.takeIf { it.isNotBlank() }?.let {
            Spacer(Modifier.height(6.dp))
            SelectionContainer { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.widthIn(max = 420.dp)) }
        }
        Spacer(Modifier.height(14.dp))
        Text("Ctrl+N starts a conversation · Ctrl+F searches · Esc goes back", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

// ── a conversation ──────────────────────────────────────────────────────────

private sealed interface Line {
    data class Day(val label: String) : Line
    /** What the list knows a row by, so the view stays where it is when older messages are read in above it. */
    val key: Any get() = when (this) { is Day -> label; is Bubble -> m.id }
    /** [first]/[last] of a run from one sender: the name sits over the first, the clock under the last. */
    /** [reactions] = the lines that told of reactions to this message: chips under it, each line kept as it came. */
    data class Bubble(val m: Msg, val showSender: Boolean, val first: Boolean, val last: Boolean, val reactions: List<Msg> = emptyList()) : Line
}

private val linkPattern = Regex("""(https?://\S+|www\.\S+)""")

/** The message's words with any web addresses in them made clickable; [marks] = where words being looked for stand (Finding), marked in [mark]. */
private fun linked(
    text: String, color: androidx.compose.ui.graphics.Color,
    marks: List<IntRange> = emptyList(), mark: androidx.compose.ui.graphics.Color = androidx.compose.ui.graphics.Color.Unspecified,
): AnnotatedString = buildAnnotatedString {
    append(text)
    for (r in marks) addStyle(SpanStyle(background = mark), r.first, r.last + 1)
    for (m in linkPattern.findAll(text)) {
        val url = m.value.trimEnd('.', ',', ')', '!', '?', ';', ':')
        addLink(LinkAnnotation.Url(if (url.startsWith("www.")) "https://$url" else url, TextLinkStyles(SpanStyle(color = color, textDecoration = TextDecoration.Underline))), m.range.first, m.range.first + url.length)
    }
}

private fun lines(all: List<Msg>, group: Boolean): List<Line> = buildList {
    // a reaction line whose message is here shows as a chip under that message, not as a bubble of its own
    val ids = all.mapTo(HashSet()) { it.id }
    fun placed(m: Msg) = m.react != null && m.reactTo != null && m.reactTo in ids
    val reactions = all.filter(::placed).groupBy { it.reactTo!! }
    val msgs = all.filterNot(::placed)
    var day: LocalDate? = null
    msgs.forEachIndexed { i, m ->
        val d = dateOf(m.time)
        if (d != day) { add(Line.Day(dayLabel(d))); day = d }
        val prev = msgs.getOrNull(i - 1); val next = msgs.getOrNull(i + 1)
        fun same(a: Msg?) = a != null && a.out == m.out && a.sender == m.sender && a.call == null && m.call == null && dateOf(a.time) == d && kotlin.math.abs(a.time - m.time) < 5 * 60_000
        add(Line.Bubble(m, showSender = group && !m.out && m.sender.isNotBlank() && !same(prev), first = !same(prev), last = !same(next), reactions = reactions[m.id].orEmpty()))
    }
}

@Composable
private fun ThreadPane(
    store: Store, bus: Bus?, link: Link?, id: Long,
    /** The message it opens at, marked for a moment; null = the newest. */
    at: Long?,
    /** The words looked for in here (null = the find bar is closed), and how they are changed. */
    find: String?, setFind: (String?) -> Unit,
    /** Ticks when the find box should take the caret again (Ctrl+F with the bar already open). */
    findFocus: Int,
    /** The line over each conversation's box (how its last message was handed over), kept by the window. */
    told: MutableMap<Long, String>,
    send: (Conv, String) -> Outcome, delete: (List<Conv>) -> Unit, gone: () -> Unit,
    /** eumessages can send to this conversation by itself right now (else Enter hands the words to its program). */
    canSend: (Conv) -> Boolean = { false },
    /** The same person's conversation in another program, opened from "Also in". */
    openOther: (Long) -> Unit = {},
    /** Dropped or shared in (FilesDesk): this conversation takes it. */
    sharedIn: DeskFiles.SharedIn? = null,
    /** Shows the conversation's program held here (AppFrame ProgramHold), and whether eushell is there to hold it. */
    holdProgram: (String) -> Unit = {}, eushell: () -> Boolean = { false },
    /** eumail, asked to translate what came in another language (Translating); null = nobody to ask. */
    mail: DeskEumail? = null,
) {
    val got = loaded<Any?>(store, id, initial = NOT_YET) { store.conv(id) }
    if (got === NOT_YET) return
    val conv = got as Conv?
    if (conv == null) { LaunchedEffect(id) { gone() }; return }
    val chips = LocalChips.current
    Tinted(conv.color.ifBlank { null }) {
        val c = MaterialTheme.colorScheme
        // A SCREENFUL, THEN FURTHER BACK AS IT IS SCROLLED (the phone's rule, shared ThreadPages): the thread read every
        // message the conversation holds at every change anywhere in eumessages. It reads its newest page now, the one
        // before as the list nears the oldest read, and all of it only while words are looked for in it.
        var wanted by remember(id) { mutableStateOf(com.eumeter.eumessages.ThreadPages.FIRST) }
        val everything = !find.isNullOrBlank()
        val page = loaded(store, id, wanted, everything, initial = EMPTY_PAGE) { store.page(id, if (everything) Int.MAX_VALUE else wanted) }
        val msgs = page.msgs
        val rows = remember(msgs, conv.group) { lines(msgs, conv.group) }
        val scope = androidx.compose.runtime.rememberCoroutineScope()
        val translating = remember(id) {
            com.eumeter.eumessages.Translating({ t, s, a -> mail?.translate(t, s, a) }, { mail?.neverTranslate(it) == true }, store::setTrans, store::forgetTrans, kotlinx.coroutines.Dispatchers.IO)
        }
        val list = rememberLazyListState()
        var menu by remember { mutableStateOf(false) }
        var sendMenu by remember { mutableStateOf(false) }
        var laterOpen by remember { mutableStateOf(false) }
        var picked by remember(id) { mutableStateOf(-1L) }
        // a kept picture shown full size; files picked or dropped, waiting for the person's yes (FilesDesk)
        var shown by remember(id) { mutableStateOf<File?>(null) }
        var attaching by remember(id) { mutableStateOf<List<File>?>(null) }
        val fileScope = androidx.compose.runtime.rememberCoroutineScope()
        var draft by remember(id) { mutableStateOf(conv.draft) }
        // the same person, reached through other programs (by the number the conversation carries): one click across
        val elsewhere = loaded(store, id, initial = emptyList()) { store.conv(id)?.let { store.samePerson(it) }.orEmpty() }
        val own = remember(v0(store), id) { canSend(conv) }
        var wentTo by remember(id) { mutableStateOf(false) }
        var marked by remember(id) { mutableStateOf(at) }
        val v by store.version.collectAsState()
        val viaPhone = remember(v, id) { link?.web?.canSend(conv) != true && link?.canSend(conv) == true }
        // NO ROUTE OF eumessages' OWN for this conversation right now: Enter hands the message to its program. Said by
        // the box BEFORE anything is written ("This opens in WhatsApp to send."), not found out afterwards.
        val handLine = remember(v, id, conv.addr) { if (link?.web?.canSend(conv) != true && link?.canSend(conv) != true) Hand.says(store, conv) else "" }
        // FIND IN HERE (Finding.kt): the messages holding the words, the one stood on, next and previous
        val bubbles = remember(rows) { rows.mapNotNull { (it as? Line.Bubble)?.m } }
        val found = remember(bubbles, find) { if (find == null) emptyList() else Finding.matches(bubbles, find) }
        var current by remember(id) { mutableStateOf<Long?>(null) }
        LaunchedEffect(find, found) { current = if (find == null) null else Finding.start(found, current) }
        LaunchedEffect(current) {
            val at = if (current == null) -1 else rows.indexOfFirst { it is Line.Bubble && it.m.id == current }
            // a little below the top edge, so the message before it is in view too
            if (at >= 0) list.animateScrollToItem(at, -120)
        }
        // open here = seen here: the count goes, and so does whatever the desktop still shows for it
        // …but only while the window is in front: hidden (closed to keep listening) or behind another window, the
        // conversation is not open, so what arrives counts and notifies like any other.
        val inFront = androidx.compose.ui.platform.LocalWindowInfo.current.isWindowFocused
        val newestKey = rows.lastOrNull()?.key
        LaunchedEffect(id, newestKey, inFront) {
            if (inFront) {
                store.openConv = id
                store.noteUse(id, ByApp.OPENED)
                if (conv.unread > 0) { store.markRead(id); link?.read(conv) }
                bus?.seen(id)
            } else if (store.openConv == id) store.openConv = -1
        }
        // WHAT WHATSAPP'S OWN PAGE SHOWS OF THIS CHAT (PageRead): read on opening and as things change, at most every 20 s
        LaunchedEffect(id, newestKey, inFront, v) { if (inFront) kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { link?.page?.read(conv) } }
        LaunchedEffect(id) { link?.wantFace(conv) }
        // OPENED AT ONE MESSAGE (Sent, Reactions, a search hit): read back as far as it, shown there, marked for a moment
        LaunchedEffect(id, at) {
            if (at != null && !wentTo) {
                val n = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { store.countFrom(id, at) }
                if (n == 0) wentTo = true else wanted = com.eumeter.eumessages.ThreadPages.toReach(wanted, n)
            }
        }
        // THE CHAT STAYS AT ITS END: on opening, after sending, and when a message arrives while the end was in view.
        // Older messages read in above leave the view where it is (the rows are known by their keys), and so does
        // reading further up, and so does looking for words: the list then stays on what was found.
        var newestSeen by remember(id) { mutableStateOf<Any?>(null) }
        LaunchedEffect(id, rows.lastOrNull()?.key, rows.isEmpty(), wentTo) {
            if (at != null && !wentTo) {
                val there = rows.indexOfFirst { it is Line.Bubble && it.m.id == at }
                if (there >= 0) { list.scrollToItem(there, -160); wentTo = true; newestSeen = rows.last().key }
                return@LaunchedEffect
            }
            val newest = rows.lastOrNull() ?: return@LaunchedEffect
            val before = newestSeen
            newestSeen = newest.key
            if (before == newest.key || find != null) return@LaunchedEffect
            val mine = (newest as? Line.Bubble)?.m?.out == true
            val atEnd = list.layoutInfo.visibleItemsInfo.lastOrNull()?.let { it.index >= list.layoutInfo.totalItemsCount - 3 } ?: true
            if (before == null || mine || atEnd) list.scrollToItem(rows.size - 1)
        }
        // nearing the oldest message read so far: the page before it (once the last one asked for has come)
        LaunchedEffect(list, page) {
            androidx.compose.runtime.snapshotFlow { list.firstVisibleItemIndex }.collect { first ->
                if (newestSeen != null && com.eumeter.eumessages.ThreadPages.due(page.more, page.asked, wanted, first)) wanted += com.eumeter.eumessages.ThreadPages.MORE
            }
        }
        LaunchedEffect(wentTo) { if (wentTo) { kotlinx.coroutines.delay(4000); marked = null } }
        androidx.compose.runtime.DisposableEffect(id) { onDispose { if (store.openConv == id) store.openConv = -1 } }
        /** Enter (the box), or Retry on a message that did not go ([fromBox] false: the box is left as it is). */
        /** Words back into the box, joined to what is being written there: nothing typed is ever overwritten. */
        fun toBox(text: String) { draft = listOf(draft, text).filter { it.isNotBlank() }.joinToString("\n"); store.setDraft(id, draft) }
        // what was dropped or shared in lands here: words join the box, files wait for the person's yes
        LaunchedEffect(sharedIn) {
            val got = sharedIn?.takeIf { !it.empty } ?: return@LaunchedEffect
            DeskFiles.shared.value = null
            if (got.text.isNotBlank()) toBox(got.text)
            if (got.files.isNotEmpty()) attaching = got.files
        }
        /** To go at [due] (Send later, or the seconds in which it can be taken back): it waits under the messages (PendingRows). */
        fun goAt(text: String, due: Long) { if (text.isEmpty()) return; store.addPending(id, text, due); draft = ""; told.remove(id) }
        /**
         * The conversation's program has just come forward (Open in…, or a message handed to it): where the person
         * asked for it and eushell is there, its window is held here beside the list (ProgramHold); where eushell
         * is not, it stays in its own window and that is said once.
         */
        fun programCameUp() {
            if (!store.holdPrograms) return
            fileScope.launch(kotlinx.coroutines.Dispatchers.IO) {
                if (ProgramHold.holds(true, eushell)) holdProgram(conv.pkg)
                else if (store.pref("told.nohold") != "1") { store.setPref("told.nohold", "1"); chips.say(ProgramHold.cannot(Sources.label(conv.pkg))) }
            }
        }
        fun go(text: String = draft.trim(), fromBox: Boolean = true) {
            if (text.isEmpty()) return
            // HELD A FEW SECONDS FIRST, with Undo (Settings › Reading and sending › Sending), where eumessages sends by
            // itself; a message handed to its program is sent by the person's own Enter there, which is its Undo
            val hold = store.holdSeconds
            if (fromBox && hold > 0 && canSend(conv)) { goAt(text, System.currentTimeMillis() + hold * 1000L); return }
            val handing = !canSend(conv)
            val out = send(conv, text)
            // handed to its program, which came forward: held here where that is asked for
            if (handing && !out.kept) programCameUp()
            // the box empties only when something took the message; a hand-off that opened nothing leaves it there
            if (fromBox && !out.kept) draft = ""
            // what the box holds is written down again (writing a message down clears the kept draft; a Retry must not lose one being typed)
            store.setDraft(id, draft)
            if (out.told.isBlank()) told.remove(id) else told[id] = out.told
        }
        Column(Modifier.fillMaxSize()) {
            Row(Modifier.padding(start = 16.dp, end = 6.dp, top = 10.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Face(store, conv, 40)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    SelectionContainer { Text(conv.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                    // …and the community (or group of the person's) it is filed under, as on the phone
                    Text(listOf(Sources.label(conv.pkg), conv.context, conv.space).filter { it.isNotBlank() }.distinctBy { it.trim().lowercase() }.joinToString(" · "), style = MaterialTheme.typography.labelMedium, color = c.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                // every icon here has its name on demand (a rest of the pointer)
                EuIconAction(Icons.Outlined.Search, "Find in this conversation (Ctrl+F)", { setFind(if (find == null) "" else null) }, tint = c.onSurfaceVariant, tooltip = EuMouseTooltip)
                EuIconAction(Icons.AutoMirrored.Outlined.OpenInNew, "Open in ${Sources.label(conv.pkg)}", {
                    // nothing came up: said (it was silence)
                    if (!Hand.open(store, conv)) chips.say("Could not open ${Sources.label(conv.pkg)} from here. eumessages knows a program once a message has come from it on this computer.")
                    else programCameUp()
                }, tint = c.onSurfaceVariant, tooltip = EuMouseTooltip)
                Box {
                    EuIconAction(Icons.Outlined.MoreVert, "More", { menu = true }, tint = c.onSurfaceVariant, tooltip = EuMouseTooltip)
                    ConvMenu(store, bus, conv, menu, { menu = false }, delete, link)
                }
            }
            HorizontalDivider(color = c.outlineVariant)
            if (find != null) FindBar(find, findFocus, Finding.count(found, current, find), found.size > 1, set = { setFind(it) },
                step = { by -> current = Finding.step(found, current, by) }, close = { setFind(null) })
            // the same person, reached through other programs: one click across (the phone's row)
            if (elsewhere.isNotEmpty()) Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Also in", style = MaterialTheme.typography.labelMedium, color = c.onSurfaceVariant)
                for (o in elsewhere) Chip(Sources.label(o.pkg), false, small = true, icon = o.pkg) { openOther(o.id) }
            }
            androidx.compose.runtime.CompositionLocalProvider(LocalShowPicture provides { shown = it }) {
            // what came in another language, read in the person's own (Translating): the newest shown here are looked at
            val foreign = remember(rows) { rows.filterIsInstance<Line.Bubble>().map { it.m }.filter { !it.out && it.call == null && it.react == null }
                .map { com.eumeter.eumessages.Translating.Item(it.id, it.sender, it.text, it.trans) } }
            LaunchedEffect(foreign) { translating.consider(foreign) }
            // the whole conversation is one selection: it runs on from message to message (WordsEnd)
            com.eumeter.look.EuSelectable(Modifier.weight(1f).fillMaxWidth()) {
            LazyColumn(Modifier.fillMaxSize().padding(horizontal = 16.dp), state = list) {
                items(rows, key = { it.key }) { l ->
                    when (l) {
                        is Line.Day -> DisableSelection { Box(Modifier.fillMaxWidth().padding(vertical = 10.dp), contentAlignment = Alignment.Center) {
                            Text(l.label, style = MaterialTheme.typography.labelMedium, color = c.onSurfaceVariant)
                        } }
                        // a call: one line with its program's door, never a bubble (shared Calls)
                        is Line.Bubble -> if (l.m.call != null) DisableSelection { CallRow(store, conv, l.m) }
                        // a reaction to a message that isn't held: its line as it came, never a message's bubble
                        else if (l.m.react != null) ReactionLine(l.m.react, l.m.text, if (com.eumeter.look.EuClock.hidden) "" else clock(l.m.time), ring = marked == l.m.id || current == l.m.id)
                        else BubbleRow(
                            store, l, Sources.label(conv.pkg), picked == l.m.id, current = current == l.m.id || marked == l.m.id, find = find,
                            pick = { picked = if (picked == l.m.id) -1 else l.m.id },
                            translating = translating, translate = { scope.launch { translating.press(l.m.id, foreign) } },
                            // RETRY: the same words by whatever route there is now; the bubble that did not go gives way to the new try
                            retry = { store.deleteMsg(l.m.id); go(l.m.text, fromBox = false) },
                            // the words return to the box (joined to what is there) and the line goes: nothing is lost
                            putBack = { picked = -1; if (store.deleteMsg(l.m.id) != null) toBox(l.m.text) },
                            // one message deleted, with its way back on the chip (it is put back as it was)
                            delete = {
                                picked = -1
                                store.deleteMsg(l.m.id)?.let { g -> chips.offer("Message deleted") { if (!store.restoreMsg(g)) chips.say("Its conversation is gone, so it could not be put back.") } }
                            },
                        )
                    }
                }
            }
            }
            }
            shown?.let { f -> DeskPictureView(f) { shown = null } }
            attaching?.let { files ->
                AttachDialog(store, conv, files, draft.isNotBlank()) { handed -> attaching = null; if (handed != null) { told[id] = handed.words; if (handed.opened) programCameUp() } }
            }
            // written and waiting: for its time, or for the seconds in which it can still be taken back
            PendingRows(store, conv, own, ::toBox) { p ->
                // taken off the list first where eumessages sends by itself (never twice); a hand-off leaves it waiting
                // until the program opened
                if (canSend(conv)) { if (store.removePending(p.id)) send(conv, p.text) }
                else send(conv, p.text).let { out -> if (!out.kept) store.removePending(p.id); if (out.told.isBlank()) told.remove(id) else told[id] = out.told }
            }
            if (conv.remindAt > 0) RemindRow(store, conv) { laterOpen = true }
            if (laterOpen) LaterDialog(store, conv) { laterOpen = false }
            val line = told[id].orEmpty()
            if (line.isNotBlank()) Row(Modifier.padding(horizontal = 16.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                EuSelectable(Modifier.weight(1f)) { Text(line, style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant) }
            }
            else if (handLine.isNotBlank()) SelectionContainer(Modifier.padding(horizontal = 16.dp, vertical = 2.dp)) {
                Text(handLine, style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
            }
            Row(Modifier.padding(start = 6.dp, end = 12.dp, top = 6.dp, bottom = 12.dp), verticalAlignment = Alignment.Bottom) {
                // A FILE: eumessages sends words only, so it is handed to the conversation's own program, after saying so
                EuIconAction(Icons.Outlined.AttachFile, "Attach a picture or file", {
                    fileScope.launch(kotlinx.coroutines.Dispatchers.IO) { DeskFiles.pick().takeIf { it.isNotEmpty() }?.let { attaching = it } }
                }, Modifier.padding(bottom = 2.dp), tint = c.onSurfaceVariant, tooltip = EuMouseTooltip)
                Box(Modifier.weight(1f).clip(EuShapes.Sheet).background(c.surfaceVariant.copy(alpha = 0.6f)).padding(horizontal = 16.dp, vertical = 11.dp)) {
                    if (draft.isEmpty()) Text(if (viaPhone) "Message, sent by your phone" else "Message", style = MaterialTheme.typography.bodyLarge, color = c.onSurfaceVariant)
                    BasicTextField(
                        draft, { draft = it; store.setDraft(id, it) }, textStyle = MaterialTheme.typography.bodyLarge.copy(color = c.onSurface), cursorBrush = SolidColor(c.primary), maxLines = 8,
                        modifier = Modifier.fillMaxWidth().onPreviewKeyEvent { e ->
                            // Enter sends, Shift+Enter is a new line
                            if (e.key == Key.Enter && !e.isShiftPressed) { if (e.type == KeyEventType.KeyDown) go(); true } else false
                        },
                    )
                }
                // SEND LATER, in plain sight: the clock beside Send (ghosted until there is something to send), as on the phone
                Box {
                    EuIconAction(Icons.Outlined.Schedule, com.eumeter.eumessages.LaterWords.SEND_LATER, { sendMenu = true }, Modifier.padding(bottom = 2.dp), enabled = draft.isNotBlank(),
                        tint = if (draft.isNotBlank()) c.onSurfaceVariant else c.onSurfaceVariant.copy(alpha = 0.38f), tooltip = EuMouseTooltip)
                    SendLaterMenu(sendMenu, { sendMenu = false }, own, Sources.label(conv.pkg)) { t -> goAt(draft.trim(), t) }
                }
                Spacer(Modifier.width(4.dp))
                // with nothing written it is ghosted, not hidden
                EuTooltipBox("Send (Enter)", mouse = true) {
                    Box(Modifier.size(44.dp).clip(CircleShape).background(accentBrush(), alpha = if (draft.isBlank()) 0.4f else 1f).clickable(enabled = draft.isNotBlank()) { go() }, contentAlignment = Alignment.Center) {
                        Icon(Icons.AutoMirrored.Outlined.Send, "Send", Modifier.size(20.dp), tint = onAccent())
                    }
                }
            }
        }
    }
}

/** The find bar under a conversation's header: the words, where it stands ("3 of 12"), previous, next, close. Enter steps on, Shift+Enter back. */
@Composable
private fun FindBar(find: String, focusTick: Int, count: String, many: Boolean, set: (String) -> Unit, step: (Int) -> Unit, close: () -> Unit) {
    val c = MaterialTheme.colorScheme
    val focus = remember { FocusRequester() }
    LaunchedEffect(focusTick) { runCatching { focus.requestFocus() } }
    Row(Modifier.padding(start = 16.dp, end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        com.eumeter.look.EuSearchField(find, set, Modifier.weight(1f).padding(vertical = 4.dp).focusRequester(focus).onPreviewKeyEvent { e ->
            if (e.key == Key.Enter) { if (e.type == KeyEventType.KeyDown) step(if (e.isShiftPressed) -1 else 1); true } else false
        }, placeholder = "Find in this conversation")
        Spacer(Modifier.width(8.dp))
        Text(count, style = MaterialTheme.typography.labelMedium, color = c.onSurfaceVariant, maxLines = 1, softWrap = false)
        EuIconAction(Icons.Outlined.KeyboardArrowUp, "Previous (Shift+Enter)", { step(-1) }, enabled = many, tint = c.onSurfaceVariant, tooltip = EuMouseTooltip)
        EuIconAction(Icons.Outlined.KeyboardArrowDown, "Next (Enter)", { step(1) }, enabled = many, tint = c.onSurfaceVariant, tooltip = EuMouseTooltip)
        EuIconAction(Icons.Outlined.Close, "Close (Esc)", close, tint = c.onSurfaceVariant, tooltip = EuMouseTooltip)
    }
    HorizontalDivider(color = c.outlineVariant)
}

@Composable
private fun BubbleRow(
    store: Store, l: Line.Bubble, app: String, picked: Boolean,
    /** The find bar stands on this message; [find] = the words looked for (marked wherever they are). */
    current: Boolean, find: String?,
    pick: () -> Unit, retry: () -> Unit, delete: () -> Unit,
    /** The conversation's translations, and what a press on this message's line does. */
    translating: com.eumeter.eumessages.Translating, translate: () -> Unit,
    /** Its words back into the box, and the line gone (a message that did not go, or was only handed over). */
    putBack: () -> Unit = {},
) {
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val m = l.m
    val c = MaterialTheme.colorScheme
    val look = LocalLook.current
    val chips = LocalChips.current
    val plain = look.bubbles == 2
    val big = if (look.bubbles == 1) 9.dp else 18.dp; val small = if (look.bubbles == 1) 3.dp else 5.dp
    // a run from one sender reads as one block: the corners between its bubbles are tight
    val shape = if (m.out) RoundedCornerShape(big, if (l.first) big else small, if (l.last) big else small, big)
    else RoundedCornerShape(if (l.first) big else small, big, big, if (l.last) big else small)
    // HOW A MESSAGE WRITTEN HERE STANDS (SendState), drawn on it: only one that went looks sent
    val sending = m.out && m.state == SendState.SENDING
    val failed = m.out && m.state == SendState.FAILED
    val handed = m.out && m.state == SendState.HANDED
    val words = translating.shown(m.id, m.text, m.trans)
    val marks = remember(words, find) { if (find.isNullOrBlank()) emptyList() else Finding.ranges(words, find) }
    val hover = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val hovered by hover.collectIsHoveredAsState()
    Column(Modifier.fillMaxWidth().hoverable(hover).padding(top = if (l.first) (if (look.compact) 4.dp else 6.dp) else 2.dp), horizontalAlignment = if (m.out) Alignment.End else Alignment.Start) {
        if (l.showSender) DisableSelection { Text(m.sender, Modifier.padding(start = if (plain) 2.dp else 12.dp, bottom = 2.dp), style = MaterialTheme.typography.labelMedium, color = c.secondary) }
        Row(verticalAlignment = Alignment.CenterVertically) {
            // what can be done with a message has a door that can be seen: ⋮ beside it while the pointer is on its line
            // (a click on the bubble is the shortcut)
            if (m.out) BubbleMore(hovered || picked, pick)
            Column(
                Modifier.weight(1f, fill = false).widthIn(max = 460.dp).clip(shape)
                    .then(when {
                        failed -> Modifier.background(c.error.copy(alpha = 0.10f)).border(1.dp, c.error.copy(alpha = 0.6f), shape)
                        // handed to another program: an outline, never the filled bubble of a message that went
                        handed -> Modifier.border(1.dp, c.outline, shape)
                        plain -> Modifier
                        else -> Modifier.background(if (m.out) c.primary.copy(alpha = if (sending) 0.12f else 0.24f) else c.surfaceVariant)
                    })
                    .then(if (current) Modifier.border(2.dp, c.primary, shape) else Modifier)
                    .clickable(onClick = pick)
                    .padding(horizontal = if (plain && !failed && !handed) 2.dp else 12.dp, vertical = if (look.compact) 4.dp else 7.dp),
            ) {
                if (m.media != null) Picture(store, m.media, app)
                // all shown text is selectable; web addresses in it open
                if (m.text.isNotEmpty() || m.media == null) {
                    Text(linked(words, c.primary, marks, c.tertiary.copy(alpha = 0.40f)), style = MaterialTheme.typography.bodyLarge, color = if (plain && m.out) c.primary else c.onSurface)
                    com.eumeter.eumessages.WordsEnd()
                }
                if (l.last || m.star) DisableSelection { Row(Modifier.align(Alignment.End), verticalAlignment = Alignment.CenterVertically) {
                    if (m.star) { Icon(Icons.Outlined.Bookmark, "Kept", Modifier.size(12.dp), tint = c.primary); Spacer(Modifier.width(4.dp)) }
                    // the clock hidden (eu-look EuClock; docs/FAMILY_UI.md §15): no time under a message
                    if (l.last && !com.eumeter.look.EuClock.hidden) Text(clock(m.time), style = MaterialTheme.typography.labelSmall, color = c.onSurfaceVariant)
                } }
            }
            if (!m.out) BubbleMore(hovered || picked, pick)
        }
        DisableSelection {
        translating.line(m.id, m.text, m.trans)?.let { com.eumeter.eumessages.TranslatedLine(it, translate) }
        if (l.reactions.isNotEmpty() || !m.wreact.isNullOrBlank()) ReactionChips(l.reactions, m.out, m.wreact)
        // what is KNOWN of it there (WhatsApp's page's ticks, which carry no clock); unknown says nothing
        val reached = if (!m.out || sending || failed) null else if (m.seen > 0) "Read" else if (m.got > 0) "Arrived" else null
        if (reached != null && !handed) Text(reached, Modifier.padding(horizontal = 6.dp), style = MaterialTheme.typography.labelSmall, color = c.onSurfaceVariant)
        when {
            sending -> Text("Sending…", Modifier.padding(horizontal = 6.dp), style = MaterialTheme.typography.labelSmall, color = c.onSurfaceVariant)
            // NOT SENT, on the message itself, with why and the way on — kept with the row, so still here after a restart
            failed -> Column(Modifier.widthIn(max = 460.dp), horizontalAlignment = Alignment.End) {
                SelectionContainer { Text("Not sent" + if (m.note.isNotBlank()) " · ${m.note}" else "", Modifier.padding(horizontal = 6.dp).padding(top = 2.dp), style = MaterialTheme.typography.labelMedium, color = c.error) }
                // Retry in sight under the bubble; or the words back in the box; or the line away (the phone's three)
                Row {
                    TextButton(onClick = retry) { EuLabel("Retry") }
                    TextButton(onClick = putBack) { EuLabel("Put back in the box") }
                    TextButton(onClick = delete) { EuLabel("Remove", color = c.error) }
                }
            }
            handed -> SelectionContainer {
                Text(m.note.ifBlank { "Handed to $app" } + " · eumessages can't see whether it was sent there", Modifier.widthIn(max = 460.dp).padding(horizontal = 6.dp).padding(top = 2.dp),
                    style = MaterialTheme.typography.labelSmall, color = c.onSurfaceVariant)
            }
        }
        if (picked) Row(Modifier.padding(horizontal = 4.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            TextButton(onClick = { pick(); store.setStar(m.id, !m.star) }) { EuLabel(if (m.star) "Unkeep" else "Keep") }
            TextButton(onClick = { pick(); if (!Hand.copy(words)) chips.say("The clipboard did not take it. Select the words and copy them instead.") }) { EuLabel("Copy") }
            val foreign = translating.language(m.id, m.text, m.trans)
            if (foreign.isNotEmpty()) TextButton(onClick = { pick(); scope.launch { if (!translating.never(m.id, m.text, m.trans)) chips.say("eumail didn't take that: it keeps the list of languages, and has to be running.") else store.bump() } }) { EuLabel("Never translate $foreign") }
            // handed over: eumessages can't see the other program send it, so the words can be put back
            if (handed) TextButton(onClick = putBack) { EuLabel("Put back in the box") }
            if (!failed) TextButton(onClick = delete) { EuLabel(if (handed) "Remove this line" else "Delete", color = c.error) }
        }
        }
    }
}

/** The ⋮ beside a message: there while the pointer is on its line (or its actions are open); its place is kept so nothing jumps. */
@Composable
private fun BubbleMore(shown: Boolean, onClick: () -> Unit) {
    Box(Modifier.size(32.dp)) {
        if (shown) EuIconAction(Icons.Outlined.MoreVert, "Keep, copy, delete", onClick, Modifier.size(32.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant, tooltip = EuMouseTooltip)
    }
}

/**
 * A PICTURE THAT CAME WITH A MESSAGE (docs/USABILITY_2026-11-21.md U27: bubbles never drew one). Drawn when
 * its file is in eumessages' folder on this computer. What this computer hears — the desktop's notifications,
 * the phone's link — carries words only, so a picture is usually NOT here: that is said, with where it is.
 */
@Composable
private fun Picture(store: Store, name: String, app: String) {
    val c = MaterialTheme.colorScheme
    val file = remember(name) { File(store.mediaDir, File(name).name) }
    val stamp = file.lastModified()
    val bmp: ImageBitmap? = remember(name, stamp) {
        if (stamp > 0) runCatching { org.jetbrains.skia.Image.makeFromEncoded(file.readBytes()).toComposeImageBitmap() }.getOrNull() else null
    }
    // a click shows it full size (FilesDesk: the phone's viewer)
    val show = LocalShowPicture.current
    if (bmp != null) Image(bmp, "Picture", Modifier.padding(bottom = 4.dp).widthIn(max = 320.dp).heightIn(max = 320.dp).clip(EuShapes.Small).clickable(onClickLabel = "Show full size") { show(file) }, contentScale = ContentScale.Fit)
    else SelectionContainer {
        Text(
            if (stamp > 0) "A picture eumessages cannot draw. Its file is ${file.path}."
            else "A picture came with this. It is not on this computer. Open $app to see it.",
            Modifier.padding(bottom = 4.dp), style = MaterialTheme.typography.bodyMedium, fontStyle = FontStyle.Italic, color = c.onSurfaceVariant,
        )
    }
}

/**
 * The chips under a message (as on the phone): each emoji once, with how many gave it; each person's latest
 * reaction counts. Clicked: the lines as they arrived, word for word, selectable.
 */
@Composable
private fun ReactionChips(lines: List<Msg>, out: Boolean, page: String? = null) {
    val c = MaterialTheme.colorScheme
    val given = remember(lines) { lines.mapNotNull { Reactions.given(it.text, it.sender, it.out, it.time, it.id, it.react) } }
    // WHATSAPP'S PAGE, where it has shown this message, says what stands now (made in WhatsApp too); who gave them, where
    // the notifications' lines say. Else the lines alone. (The phone's rule, eumessages MainActivity ReactionChips.)
    val chips = remember(given, page) {
        if (page.isNullOrBlank()) Reactions.chips(given)
        else { val who = Reactions.chips(given).associate { it.emoji to it.who }; com.eumeter.eumessages.WaPage.chips(page).map { (e, n) -> Reactions.Chip(e, who[e]?.takeIf { it.size == n } ?: List(n) { "" }) } }
    }
    var open by remember(lines.firstOrNull()?.id) { mutableStateOf(false) }
    Row(Modifier.padding(horizontal = 6.dp).padding(top = 2.dp), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
        val chipMod = Modifier.clip(EuShapes.Badge).background(c.surfaceVariant).border(1.dp, c.outlineVariant, EuShapes.Badge)
            .clickable { open = !open }.padding(horizontal = 6.dp, vertical = 2.dp)
        if (chips.isEmpty()) Text("Reaction taken back", chipMod, style = MaterialTheme.typography.labelSmall, color = c.onSurfaceVariant)
        for (ch in chips) Text(
            ch.emoji + if (ch.who.size > 1) " ${ch.who.size}" else "",
            chipMod.semantics { contentDescription = ch.emoji + (if (ch.who.all { it.isEmpty() }) " × ${ch.who.size}" else " from " + ch.who.filter { it.isNotEmpty() }.joinToString(", ")) },
            style = MaterialTheme.typography.labelMedium, color = c.onSurface,
        )
    }
    if (open) Column(Modifier.widthIn(max = 460.dp).padding(horizontal = 8.dp, vertical = 2.dp), horizontalAlignment = if (out) Alignment.End else Alignment.Start) {
        for (r in lines) SelectionContainer {
            Text((if (r.out) "You" else r.sender) + ": " + r.text + com.eumeter.look.EuClock.phrase(" · " + clock(r.time)), style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
        }
    }
}

// ── settings ────────────────────────────────────────────────────────────────

@Composable
private fun SettingsPane(store: Store, bus: Bus?, link: Link?, mail: DeskEumail?, quit: () -> Unit, stay: Stay?, pages: com.eumeter.look.EuSettingsState, openMirror: () -> Unit = {}, openImport: (DeskImport.Read) -> Unit = {}, close: () -> Unit) {
    val v by store.version.collectAsState()
    val look by Look.state.collectAsState()
    val c = MaterialTheme.colorScheme
    var ask by remember { mutableStateOf(false) }
    var atLogin by remember { mutableStateOf(Hand.startsAtLogin) }
    val chips = LocalChips.current
    // SETTINGS, ORGANISED (FAM-6; eu-look EuSettings, as eumessages on the phone): a first page of groups with a search
    // over every setting, each group its own page. Every head and switch is the one that stood in the single column
    // before: none removed, none renamed. Esc and the bar's arrow step back inside them first.
    val sources = remember(v) { store.sources() }
    val heard = remember(v) { store.pref("heard").split('\n').filter { it.isNotBlank() } }
    val browsers = heard.filter { it.startsWith("b:") }.map { it.drop(2) }
    val others = heard.filter { it.startsWith("p:") }.map { it.drop(2) }
    val S = { label: String, words: String -> com.eumeter.look.EuSetting(label, words) }
    var seeing by remember { mutableStateOf(false) }
    if (seeing) AlertDialog(
        onDismissRequest = { seeing = false }, title = { Text(Places.CAN_AND_CANNOT_TITLE) },
        text = { SelectionContainer { Text(DESK_CAN_AND_CANNOT, Modifier.verticalScroll(rememberScrollState()), style = MaterialTheme.typography.bodyMedium) } },
        confirmButton = { TextButton({ seeing = false }) { EuLabel("Close") } },
    )
    val groups = listOfNotNull(
        com.eumeter.look.EuSettingsGroup(
            "sources", "Where messages come from", "Listening, each program, browsers, other programs that notify.", Icons.Outlined.MoveToInbox,
            listOfNotNull(
                S("Listening", "notifications desktop bus"), S(Places.CAN_AND_CANNOT_TITLE, "sent reactions read receipts communities pictures groups faces"), S(STAY_TITLE, "background tray icon close closing quit window"),
                S("Start with the computer", "autostart login"),
                if (sources.isNotEmpty()) S("Messages come from", "programs apps switch off WhatsApp Signal Telegram") else null,
                if (browsers.isNotEmpty()) S("Browsers", "web messenger site Firefox") else null,
                if (others.isNotEmpty()) S("Other programs that notify", "gather") else null,
            ),
        ) {
            com.eumeter.look.EuSettingAnchor("Listening", Places.CAN_AND_CANNOT_TITLE, com.eumeter.eumessages.KindSwitch.PASSED_TITLE, STAY_TITLE, "Start with the computer") {
                Head("Listening")
                val listening = remember(v) { bus?.listening ?: false }
                SelectionContainer {
                    Text(
                        if (listening) "eumessages reads what programs hand the desktop to show you: the same text as their own notifications. A program must be running (a web messenger's tab open) for its messages to arrive."
                        else "Not listening" + (bus?.trouble?.takeIf { it.isNotBlank() }?.let { ": $it" } ?: "."),
                        style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant,
                    )
                }
                // the phone's own row and words for it: what reaches eumessages on a computer, and what does not
                com.eumeter.look.EuNavRow(Places.CAN_AND_CANNOT_TITLE, { seeing = true }, about = Places.CAN_AND_CANNOT_ABOUT)
                // ones from a program that carries messages which were not taken as one (the phone's page)
                PassedOverRow(store)
                // closing the window quits; going on is a choice, and in the tray where it can be seen and quit (Stay.kt)
                if (stay != null) Toggle(STAY_TITLE, StayChoice.words(stay.wanted, stay.state), stay.wanted) { stay.use(it) }
                Toggle("Start with the computer", StayChoice.loginWords(Hand.canAutostart, stay?.wanted == true), atLogin, enabled = Hand.canAutostart) { on ->
                    runCatching { Hand.startsAtLogin = on }
                    atLogin = Hand.startsAtLogin
                    // the switch fell back: say why (it was a switch that would not stay, and nothing else)
                    if (atLogin != on) chips.say("Could not change that: the desktop's autostart folder could not be written.")
                }
            }
            // the phone's switch: chats and texts recorded at all, or not
            com.eumeter.look.EuSettingAnchor(com.eumeter.eumessages.KindSwitch.TITLE) { Spacer(Modifier.height(20.dp)); MessagesSwitch(store) }
            if (sources.isNotEmpty()) com.eumeter.look.EuSettingAnchor("Messages come from") {
                Head("Messages come from")
                for (s in sources) Toggle(Sources.label(s.pkg), "", s.included) { store.setIncluded(s.pkg, it) }
            }
            if (browsers.isNotEmpty()) com.eumeter.look.EuSettingAnchor("Browsers") {
                Head("Browsers")
                Text("A browser does not say which site a notification is from. If one of these is where a web messenger lives, say which, and its notifications are taken as that messenger's.",
                    style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant)
                for (b in browsers) {
                    val chosen = store.pref("browser.$b")
                    Spacer(Modifier.height(10.dp))
                    Text(b, style = MaterialTheme.typography.titleSmall)
                    Spacer(Modifier.height(6.dp))
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        // a mail site is a choice only while mail shows here by itself (Settings › Mail); one chosen before stays shown
                        for (p in Sources.browserChoices.filter { store.mailAlone || it == chosen || !DeskEumail.isMailSource(it) }) Chip(Sources.label(p), chosen == p, small = true) { store.setPref("browser.$b", if (chosen == p) "" else p) }
                    }
                }
            }
            if (others.isNotEmpty()) com.eumeter.look.EuSettingAnchor("Other programs that notify") {
                Head("Other programs that notify")
                Text("Only their names are kept. Switch one on to have what it shows gathered here too.", style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant)
                for (o in others) { val k = "on.desktop:" + o.lowercase(); Toggle(o, "", store.pref(k) == "1") { store.setPref(k, if (it) "1" else "0") } }
            }
        },
        com.eumeter.look.EuSettingsGroup(
            "notifications", "Notifications", "Who notifies you of a message, and when: at once or in rounds.", Icons.Outlined.Notifications,
            listOf(S("Notify through eumessages", "notification sound"), S("Take the program's own notification down", "twice duplicate once"), S("Rounds", "times of day held batch quiet three a day")),
        ) {
            com.eumeter.look.EuSettingAnchor("Notify through eumessages", "Take the program's own notification down") {
                Head("Notifications")
                Toggle("Notify through eumessages", "One notification per conversation, in one look; a click opens it here.", store.deliver) { store.deliver = it }
                Toggle("Take the program's own notification down", "A message then shows once, not twice.", store.takeOver, enabled = store.deliver) { store.takeOver = it }
            }
            // the phone's rounds: notifications held and brought at the times the person chose
            com.eumeter.look.EuSettingAnchor("Rounds") { Spacer(Modifier.height(20.dp)); RoundsSettings(store) }
        },
        com.eumeter.look.EuSettingsGroup(
            "reading", "Reading and sending", "Where a read mark reaches, and the moment to take a message back.", Icons.AutoMirrored.Outlined.Send,
            listOf(S("Reading", "read marks receipts seen phone"), S(com.eumeter.eumessages.LaterWords.SENDING_TITLE, "take back undo delay seconds at once hold later"), S(ProgramHold.TITLE, "window held embed eushell whatsapp signal open in")),
        ) {
            com.eumeter.look.EuSettingAnchor("Reading") {
                Spacer(Modifier.height(14.dp))
                com.eumeter.look.EuSection("Reading", "Reading a conversation here tells your phone, where it carries that conversation, and the phone follows its own rule (its Settings › Reading and sending). A program on this computer is never told: a conversation's menu says where a Mark read reaches.")
            }
            com.eumeter.look.EuSettingAnchor(com.eumeter.eumessages.LaterWords.SENDING_TITLE) { Spacer(Modifier.height(20.dp)); SendingSettings(store) }
            // a conversation opened in its own program: that program's window held here (AppFrame ProgramHold)
            com.eumeter.look.EuSettingAnchor(ProgramHold.TITLE) {
                Spacer(Modifier.height(20.dp))
                var holds by remember { mutableStateOf(store.holdPrograms) }
                com.eumeter.look.EuSwitchRow(ProgramHold.TITLE, holds, { store.holdPrograms = it; holds = it; if (it) store.setPref("told.nohold", "") }, about = ProgramHold.ABOUT)
            }
        },
        if (link == null) null else com.eumeter.look.EuSettingsGroup(
            "linked", "WhatsApp, Signal and your phone", "Link WhatsApp and Signal to this computer, and the phone's eumessages.", Icons.Outlined.Devices,
            listOfNotNull(
                S("Phone", "Bluetooth pair link paired"),
                if (link.carry != null) S("Through eusync", "carry sealed phone history search eusafe") else null,
                if (link.own != null) S("WhatsApp and Signal on this computer", "without the phone link unlink own program QR code scan") else null,
            ),
        ) {
            com.eumeter.look.EuSettingAnchor("Phone") {
                Head("Phone")
                SelectionContainer {
                    Text("Linked with eumessages on your phone over Bluetooth, this computer shows every message the phone hears, and what you write here is sent by the phone: Enter, and it has gone. Switch on Computer in the phone app's settings, and choose the phone here.",
                        style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant)
                }
                // eusync's Nearby, when it is on here, carries the messages instead of this program's own helper (Link.recheck)
                androidx.compose.runtime.LaunchedEffect(Unit) { kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { runCatching { link.recheck() } } }
                if (remember(v) { link.riding }) {
                    Spacer(Modifier.height(8.dp))
                    SelectionContainer {
                        Text("eusync's Nearby is on on this computer, so messages go through it, with the phone chosen there (eusync › Settings › Nearby, Messages switched on at both ends). The phone chosen below is used when eusync's Nearby is off.",
                            style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant)
                    }
                }
                // asked off the window's thread (it runs the Bluetooth helper); NOT_YET until it answers, null = the helper could not run
                val asked by androidx.compose.runtime.produceState<Any?>(NOT_YET) { value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { HelperWire.pairedOrNull(store.home) } }
                @Suppress("UNCHECKED_CAST") val phones = (asked as? List<Pair<String, String>>).orEmpty()
                val chosen = remember(v) { link.address }
                Spacer(Modifier.height(8.dp))
                if (asked === NOT_YET) Text("Looking for paired phones…", style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant)
                else if (asked == null) SelectionContainer { Text("This computer could not list its paired phones: the Bluetooth helper needs python3, and it did not run.", style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant) }
                else if (phones.isEmpty()) Text("Pair the phone with this computer in the desktop's Bluetooth settings first.", style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant)
                else Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    for ((addr, name) in phones) Chip(name, addr == chosen) { if (addr == chosen) link.choose("", "") else link.choose(addr, name) }
                }
                val status = remember(v) { link.status }
                if (status.isNotBlank()) { Spacer(Modifier.height(8.dp)); SelectionContainer { Text(status, style = MaterialTheme.typography.bodyMedium, color = c.onSurface) } }
            }
            link.carry?.let { carry ->
                com.eumeter.look.EuSettingAnchor("Through eusync") {
                    Head("Through eusync")
                    // the phone's messages, sealed there and carried by eusync, opened here with eumessages' key from eusafe (DeskCarry)
                    Toggle("Show the phone's messages carried by eusync", "Its whole history, shown and searched here beside the rest, one copy of each. Off until you switch it on.", remember(v) { carry.on }) { want ->
                        kotlin.concurrent.thread(name = "eumessages-carry-switch", isDaemon = true) { carry.setOn(want) }
                    }
                    Spacer(Modifier.height(6.dp))
                    SelectionContainer { Text(remember(v) { carry.status() }, style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant) }
                }
            }
            link.own?.let { own ->
                com.eumeter.look.EuSettingAnchor("WhatsApp and Signal on this computer") {
                    Head("WhatsApp and Signal on this computer")
                    SelectionContainer {
                        Text("1. Press Link, here on the computer. The messenger's own window opens on this screen and shows a code.\n2. On your phone, open that messenger: its Settings, then Linked devices, then Link a device. Point the phone at this screen.\n3. When your chats appear in that window, close it. From then on eumessages hears and sends by itself, also with the phone off.",
                            style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant)
                    }
                    for (k in listOf(own.whatsapp, own.signal)) {
                        // one wording here and on the empty inbox's card (FirstRun.kt); says why when it would not start
                        val state = ownState(k, v)
                        Spacer(Modifier.height(8.dp))
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(Sources.label(k.pkg), style = MaterialTheme.typography.bodyLarge, color = if (k.possible) c.onSurface else c.onSurfaceVariant, modifier = Modifier.width(96.dp))
                            if (k.possible) {
                                Chip(if (k.on) "Open its window" else "Link ${Sources.label(k.pkg)}", false) { k.link() }
                                if (k.on) Chip("Unlink", false) { k.unlink() }
                            }
                            SelectionContainer { Text(state, style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant) }
                        }
                    }
                }
            }
        },
        if (mail == null) null else com.eumeter.look.EuSettingsGroup(
            "mail", "Mail", "Whether mail shows here, how, and which inboxes.", Icons.Outlined.MailOutline,
            listOf(
                S(MailView.SETTINGS_TITLE, "email"), S(MailView.ALONE_TITLE, "email mail programs"), S(MailView.EUMAIL_TITLE, "email inboxes accounts"),
                S("Which inboxes", "eumail accounts folders"),
            ),
        ) {
            com.eumeter.look.EuSettingAnchor(MailView.SETTINGS_TITLE, MailView.ALONE_TITLE, MailView.EUMAIL_TITLE, "Which inboxes") { MailSettings(store, mail) }
        },
        com.eumeter.look.EuSettingsGroup(
            "appearance", "Appearance", "The shared inbox and its view; dark or light, colour, text size, bubbles, compact rows, tones.", Icons.Outlined.Palette,
            listOf(S("Home", "shared inbox view list grid by app each app as itself for itself strip manager together"), S("Appearance", "dark light theme colour accent text size roomy close compact rows dense bubbles squarer plain lines"), S(com.eumeter.look.EuTones.LABEL, "day seasons")),
        ) {
            com.eumeter.look.EuSettingAnchor("Home") {
                Spacer(Modifier.height(14.dp))
                // each program for itself is the home (the strip at the top); the shared inbox is one more place
                com.eumeter.look.EuSwitchRow(Places.INBOX_SWITCH, look.inbox, { on -> Look.set(store) { it.copy(inbox = on) } }, about = Places.INBOX_ABOUT)
                if (look.inbox) com.eumeter.look.EuViewRow(homeViews(), look.home, { v2 -> Look.set(store) { it.copy(home = v2) } }, label = Places.VIEW_LABEL, about = Places.VIEW_ABOUT)
            }
            com.eumeter.look.EuSettingAnchor("Appearance", com.eumeter.look.EuTones.LABEL) {
                Head("Appearance")
                // the family's one theme control (eu-look); Dark first and the default (docs/FAMILY_UI.md §19);
                // what is kept stays the number (Look.mode: 1 dark, 2 light, 0 as the device)
                com.eumeter.look.EuThemeRow(
                    when (look.mode) { 1 -> com.eumeter.look.EuThemeChoice.DARK; 2 -> com.eumeter.look.EuThemeChoice.LIGHT; else -> com.eumeter.look.EuThemeChoice.SYSTEM },
                    { c -> Look.set(store) { it.copy(mode = when (c) { com.eumeter.look.EuThemeChoice.DARK -> 1; com.eumeter.look.EuThemeChoice.LIGHT -> 2; com.eumeter.look.EuThemeChoice.SYSTEM -> 0 }) } },
                )
                // each choice under its name, as on the phone (they were four bare rows of chips)
                Label("Theme colour")
                Text("The family's amber, or your own. A conversation can also have a colour of its own, from its menu.", style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
                Spacer(Modifier.height(6.dp))
                ColourRow(look.accent) { hex -> Look.set(store) { it.copy(accent = hex) } }
                com.eumeter.look.EuTonesRow(Modifier.padding(top = 6.dp))
                Label("Text size")
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(0.9f to "Small", 1f to "Standard", 1.15f to "Large", 1.3f to "Larger").forEach { (s, name) -> Chip(name, look.textScale == s) { Look.set(store) { it.copy(textScale = s) } } }
                }
                Label("Rows")
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("Roomy" to false, "Close" to true).forEach { (name, v) -> Chip(name, look.compact == v) { Look.set(store) { it.copy(compact = v) } } }
                }
                Label("Messages")
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("Bubbles", "Squarer", "Plain lines").forEachIndexed { i, s -> Chip(s, look.bubbles == i) { Look.set(store) { it.copy(bubbles = i) } } }
                }
                BehindAndMotion(store) { Label(it) }
            }
        },
        com.eumeter.look.EuSettingsGroup(
            "computer", "What is kept", "The mirror, earlier messages from a file, where everything is kept, deleting it all, quitting.", Icons.Outlined.Computer,
            listOf(S("Mirror", "counts when messages reach you hours weekday through which programs"), S("Let eumeter record these", "share family"), S("Earlier messages", "import history export WhatsApp Signal main.jsonl"), S("This computer", "folder kept stored"), S("Delete all messages…", "wipe erase remove everything"), S("Quit eumessages", "close exit")),
        ) {
            // the phone's mirror, the same screen (shared MirrorView): counted here, from what arrived here
            com.eumeter.look.EuSettingAnchor("Mirror") {
                Spacer(Modifier.height(14.dp))
                com.eumeter.look.EuSection("Mirror", "When messages reach you, and through which programs: counted here, from what arrived here.")
                TextButton(onClick = openMirror, contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp)) { EuLabel("Open the mirror") }
                // the same rows to eumeter, where it is on this computer: only when asked, and only what the mirror counts
                RecordSwitch(store)
            }
            com.eumeter.look.EuSettingAnchor("Earlier messages") { Spacer(Modifier.height(20.dp)); EarlierMessages(store, openImport) }
            com.eumeter.look.EuSettingAnchor("This computer", "Delete all messages…", "Quit eumessages") {
                Head("This computer")
                SelectionContainer { Text("Everything is kept in ${store.home.path} and goes nowhere else.", style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant) }
                Row {
                    TextButton({ ask = true }) { Text("Delete all messages…", color = c.error) }
                    TextButton(quit) { Text("Quit eumessages") }
                }
            }
        },
    )
    Box(Modifier.fillMaxHeight().widthIn(max = 720.dp)) {
        com.eumeter.look.EuSettingsPages(groups, pages, close, motion = look.motion)
    }
    if (ask) EuConfirm(
        title = "Delete all messages?", confirm = "Delete", destructive = true,
        text = "Every conversation eumessages keeps on this computer is removed. Nothing changes in the programs they came from. This cannot be undone.",
        onConfirm = { ask = false; store.deleteAll() }, onDismiss = { ask = false },
    )
}

/** A choice's name over it (the phone's Label). */
@Composable
private fun Label(text: String) { Spacer(Modifier.height(10.dp)); Text(text, style = MaterialTheme.typography.bodyMedium); Spacer(Modifier.height(4.dp)) }

@Composable
private fun Head(text: String) {
    Spacer(Modifier.height(22.dp))
    Text(text, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
    Spacer(Modifier.height(8.dp))
}

/** A switch with its name; one that cannot be used here is shown dimmed, not removed. */
@Composable
private fun Toggle(name: String, note: String, on: Boolean, enabled: Boolean = true, set: (Boolean) -> Unit) {
    val c = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(name, style = MaterialTheme.typography.bodyLarge, color = if (enabled) c.onSurface else c.onSurface.copy(alpha = 0.4f))
            if (note.isNotBlank()) Text(note, style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant.copy(alpha = if (enabled) 1f else 0.4f))
        }
        Switch(on && enabled, set, com.eumeter.look.euDeskSwitch(Modifier), enabled = enabled)
    }
}

// ── faces and time ──────────────────────────────────────────────────────────

@Composable
internal fun Face(store: Store, c: Conv, sizeDp: Int) {
    val file = store.avatarFile(c.id)
    val stamp = file.lastModified()
    val bmp: ImageBitmap? = remember(c.id, stamp) {
        if (stamp > 0) runCatching { org.jetbrains.skia.Image.makeFromEncoded(file.readBytes()).toComposeImageBitmap() }.getOrNull() else null
    }
    Box(Modifier.size(sizeDp.dp)) {
        if (bmp != null) Image(bmp, null, Modifier.fillMaxSize().clip(CircleShape), contentScale = ContentScale.Crop)
        else Box(Modifier.fillMaxSize().clip(CircleShape).background(MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)), contentAlignment = Alignment.Center) {
            Text(c.title.trim().take(1).uppercase(), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
        }
    }
}

private val zone: ZoneId get() = ZoneId.systemDefault()
private fun dateOf(t: Long): LocalDate = Instant.ofEpochMilli(t).atZone(zone).toLocalDate()
internal fun clock(t: Long): String = DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).format(Instant.ofEpochMilli(t).atZone(zone))

private fun dayLabel(d: LocalDate): String = when (d) {
    LocalDate.now(zone) -> "Today"
    LocalDate.now(zone).minusDays(1) -> "Yesterday"
    else -> com.eumeter.common.EuDate.date(d)
}

/** The inbox's short stamp: the clock today, the weekday this week, the date before that. */
internal fun shortWhen(t: Long): String {
    if (!com.eumeter.eumessages.MailTime.plausible(t, System.currentTimeMillis())) return ""   // no date, or one that cannot be
    val d = dateOf(t); val today = LocalDate.now(zone)
    return when {
        d == today -> com.eumeter.look.EuClock.time(clock(t), "Today")
        d.isAfter(today.minusDays(6)) -> DateTimeFormatter.ofPattern("EEE").format(d)
        else -> DateTimeFormatter.ofPattern("MM/dd").format(d)
    }
}

/** What reaches eumessages on a computer and what does not, said where the person would look (Settings › Where messages come from). */
private const val DESK_CAN_AND_CANNOT =
    "Everything here comes from what programs hand this computer's desktop to show as their notifications, except what reaches eumessages another way: WhatsApp or Signal linked to this computer, the phone's eumessages over its link, and the phone's history carried by eusync (all three under Settings › WhatsApp, Signal and your phone). It never opens another program's own store.\n\n" +
    "IT CAN SEE\n" +
    "· Each message a running program notifies of: who, the words, when. The program must be running (a web messenger's tab open).\n" +
    "· That a message was read somewhere else, when its program takes the notification down: the conversation is marked read here.\n" +
    "· A reaction, when a program notifies of it as a line of text. Every reaction held is under Reactions, with the message it is about where that message is held.\n" +
    "· What you send from here, and through the phone's link what the phone holds of yours: under Sent.\n" +
    "· With WhatsApp's page linked, for a chat opened here: what you wrote in WhatsApp itself, the reactions under its messages, and whether yours arrived or was read.\n" +
    "· Which community a group belongs to, as the phone's eumessages filed it (over the link). Group under… on a conversation files it by hand.\n\n" +
    "IT CANNOT SEE\n" +
    "· Messages that came while their program was not running, or the computer was off. The phone's history through eusync fills that in.\n" +
    "· What you write inside the other program, reactions to other people's messages, and whether others read what you sent: none of these is ever in a notification.\n" +
    "· Each person's picture in a group: a desktop notification carries one picture, which stands for the conversation. Names are shown.\n" +
    "· Pictures, voice messages, video and files sent to you: a desktop notification says the words only.\n" +
    "· A community's name: desktop notifications never name one.\n\n" +
    "IT CANNOT DO\n" +
    "· Open another program at one conversation. A conversation opens here; the program itself opens from its own place in the strip, held beside the list where eushell is installed.\n" +
    "· Send by itself through a program that is neither linked here nor reachable through the phone or its page in eubrowser: it hands your words over, and your own Enter sends them.\n\n" +
    "None of the links has been tried with a real account yet: built, and tested against stand-ins only."
