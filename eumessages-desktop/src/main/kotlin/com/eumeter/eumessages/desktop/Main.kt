package com.eumeter.eumessages.desktop

import kotlinx.coroutines.launch
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.eumeter.common.Reactions
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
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
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.outlined.Bookmark
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.NotificationsOff
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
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
import com.eumeter.eumessages.MailShowsChoices
import com.eumeter.eumessages.MailThreadLine
import com.eumeter.eumessages.MailView
import com.eumeter.eumessages.WhichInboxesButton
import com.eumeter.eumessages.WhichInboxesDialog
import com.eumeter.look.EuLabel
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
    /** The running copy comes forward (with a link to open, if one was given): over the family socket, else (an older copy) its "show" file. */
    fun ask(home: File, link: String? = null) {
        val req = if (link != null) org.json.JSONObject().put("op", "open").put("link", link) else org.json.JSONObject().put("op", "show")
        if (com.eumeter.desk.FamilySocket.ask(com.eumeter.common.EuApps.EUMESSAGES, req) == null)
            File(home, "show").writeText("")
    }

    /**
     * eumessages' family socket (eu-desk). Until 2026-11-18 "show" was a file
     * this process looked for every 400 ms for as long as it ran.
     */
    fun watch(home: File, show: () -> Unit, open: (String) -> Boolean, backup: (java.io.OutputStream) -> Unit = {},
              bell: (String, org.json.JSONObject) -> org.json.JSONObject? = { _, _ -> null }) {
        File(home, "show").delete()
        com.eumeter.desk.FamilySocket("eumessages", offers = listOf("open", com.eumeter.desk.DeskBackup.BACKUP, com.eumeter.desk.DeskBackup.RESTORE) + DeskBellKeeper.OPS) { op, req ->
            when (op) {
                // eulock's sealed backups (docs/EULOCK_PROTECT.md): written into eulock's work folder; a restore is staged and used at the next start
                com.eumeter.desk.DeskBackup.BACKUP -> com.eumeter.desk.DeskBackup.answerBackup(req) { out -> backup(out) }
                com.eumeter.desk.DeskBackup.RESTORE -> com.eumeter.desk.DeskBackup.answerRestore(req) { input -> com.eumeter.desk.DeskBackup.stage(home, input, "eumessages") }
                "show" -> { show(); com.eumeter.desk.FamilySocket.ok() }
                "open" -> if (open(req.optString("link"))) com.eumeter.desk.FamilySocket.ok() else com.eumeter.desk.FamilySocket.err("not-found")
                // eumeter's bell (Bell.kt): eumeter desktop reads it, and tells its switches
                in DeskBellKeeper.OPS -> bell(op, req)
                else -> null
            }
        }.start()
    }
}

fun main(args: Array<String>) {
    // a backup handed back by eulock is put in place now, before the folder is opened — only when no other copy runs on it
    if (!com.eumeter.desk.FamilySocket.isRunning("eumessages")) com.eumeter.desk.DeskBackup.applyPending(Store.defaultHome())
    val store = Store(Store.defaultHome())
    // a family link handed in at launch (eumeter's tile, when eumessages wasn't running)
    val linkArg = args.firstOrNull { it.startsWith("--link=") }?.removePrefix("--link=")
    if (!Instance.claim(store.home)) { Instance.ask(store.home, linkArg); return }
    Look.load(store)
    // this app's own "Tones follow the day and seasons" (eu-desk TonesPref; eumeter may set it for all)
    com.eumeter.look.EuTones.save = com.eumeter.desk.TonesPref.bind("eumessages") { com.eumeter.look.EuTide.enabled = it }
    val bus = Bus(store)
    // eumeter's bell on this computer (docs/DESKTOP_PARITY.md #2): every notification passes it first
    // …and while it holds, the desktop's do-not-disturb (GNOME; left alone elsewhere), put back after
    val dnd = DndHold(java.io.File(store.home, "dnd.json"), DeskDnd.detect(),
        java.io.File(com.eumeter.desk.XdgPaths.familyRuntime(), com.eumeter.common.DeskBell.DND_HELD_FILE))
    val bell = DeskBellKeeper(store.home, post = { t, b -> bus.tell(t, b) }, dnd = dnd).also { bus.bell = it; it.start() }
    bus.start()
    val link = Link(store, bus).also { it.start() }
    link.web = Web(store).also { it.start() }
    link.own = Own(store, link.web!!).also { own -> bus.owned = own::pkgOf; own.start() }
    // eumail's mail, read through its door when the inbox shows it (DeskEumail; nothing of it kept here)
    val mail = DeskEumail(store)
    // a Mark all read whose Undo time passed while eumessages was closed goes now; the rest when theirs comes
    DeskHeldRead.resume(store, bus, link, mail)
    val shown = mutableStateOf("--hidden" !in args)
    val raise = mutableStateOf(0)
    val wanted = mutableStateOf<Long?>(null)
    /** A family link to a conversation (eu://eumessages/thread/<pkg>|<key>), by that app's own key. */
    fun openLink(text: String): Boolean {
        val l = com.eumeter.common.EuLink.parse(text)?.takeIf { it.app == com.eumeter.common.EuApps.EUMESSAGES.name && it.kind == "thread" } ?: return false
        val (pkg, key) = l.id.split('|', limit = 2).let { it.getOrElse(0) { "" } to it.getOrElse(1) { "" } }
        val c = runCatching { store.convByKey(pkg, key) }.getOrNull() ?: return false
        wanted.value = c.id; shown.value = true; raise.value++
        return true
    }
    Instance.watch(store.home, show = { shown.value = true; raise.value++ }, open = ::openLink, backup = store::writeBackup,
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
    application {
        Window(
            onCloseRequest = { if (store.stayListening) shown.value = false else exitApplication() },
            visible = shown.value, title = "eumessages", icon = painterResource("eumessages-icon.png"),
            state = rememberWindowState(size = DpSize(1080.dp, 740.dp)),
        ) {
            LaunchedEffect(raise.value) { if (raise.value > 0) { window.toFront(); window.requestFocus() } }
            App(store, bus, link, wanted = wanted.value, taken = { wanted.value = null }, quit = ::exitApplication, mail = mail)
        }
    }
}

private sealed interface Pane {
    data object None : Pane
    data class Thread(val id: Long) : Pane
    data object Settings : Pane
}

/** The whole window: the inbox down the left, what is open beside it. */
@Composable
fun App(
    store: Store, bus: Bus?, link: Link? = null, wanted: Long? = null, taken: () -> Unit = {}, quit: () -> Unit = {},
    startOpen: Long? = null, startSettings: Boolean = false,
    /** eumail's mail (null = none: tests, or a build without it). */
    mail: DeskEumail? = null,
    send: (Conv, String) -> String = { c, t ->
        when {
            // through the service's own page in eubrowser: no phone needed
            link?.web?.canSend(c) == true -> { link.web!!.send(c, t); "" }
            // through the phone: sent, and nothing more to say
            link != null && link.canSend(c) -> { link.send(c, t); "" }
            link != null && link.chosen && Sources.label(c.pkg).isNotBlank() && (c.pkg == Sources.SIGNAL || c.pkg == Sources.WHATSAPP || !c.key.startsWith("t:")) ->
                (if (link.up) "Your phone holds no way to answer ${c.title} right now (it gets one with their next message). " else "Your phone is not in reach. ") + Hand.send(store, c, t)
            else -> Hand.send(store, c, t)
        }
    },
) {
    val look by Look.state.collectAsState()
    var pane by remember { mutableStateOf<Pane>(if (startSettings) Pane.Settings else startOpen?.let { Pane.Thread(it) } ?: Pane.None) }
    LaunchedEffect(wanted) { if (wanted != null) { pane = Pane.Thread(wanted); taken() } }
    val chips = remember { com.eumeter.look.EuChips() }
    EuTheme(look) {
        Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxSize()) {
          androidx.compose.runtime.CompositionLocalProvider(LocalChips provides chips) {
          Box(Modifier.fillMaxSize()) {
            Row {
                Inbox(store, bus, link, mail, (pane as? Pane.Thread)?.id, Modifier.width(380.dp).fillMaxHeight(), open = { pane = Pane.Thread(it) }, settings = { pane = if (pane == Pane.Settings) Pane.None else Pane.Settings })
                Box(Modifier.width(1.dp).fillMaxHeight().background(MaterialTheme.colorScheme.outlineVariant))
                Box(Modifier.weight(1f).fillMaxHeight()) {
                    when (val p = pane) {
                        Pane.None -> Resting(store, bus)
                        Pane.Settings -> SettingsPane(store, bus, link, mail, quit)
                        // keyed: another conversation is a fresh pane, never the last one's rows while its own load
                        is Pane.Thread -> androidx.compose.runtime.key(p.id) { ThreadPane(store, bus, link, p.id, send, gone = { pane = Pane.None }) }
                    }
                }
            }
            // THE FAMILY'S CHIP (eu-look EuChip), as the phone shows it: bottom centre, Undo where there is one
            com.eumeter.look.EuChipHost(chips, Modifier.align(Alignment.BottomCenter).padding(bottom = 24.dp), lifeMs = com.eumeter.eumessages.HeldReads.HOLD_MS)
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
private fun <T> loaded(store: Store, vararg keys: Any?, initial: T, read: () -> T): T {
    val v by store.version.collectAsState()
    val state by androidx.compose.runtime.produceState(initial, v, *keys) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { read() }
    }
    return state
}

/** A conversation not read yet (as against one that is gone). */
private val NOT_YET = Any()

// ── the inbox ───────────────────────────────────────────────────────────────

@Composable
private fun Inbox(store: Store, bus: Bus?, link: Link?, mail: DeskEumail?, selected: Long?, modifier: Modifier, open: (Long) -> Unit, settings: () -> Unit) {
    val c = MaterialTheme.colorScheme
    var query by remember { mutableStateOf("") }
    var unreadOnly by remember { mutableStateOf(false) }
    var archived by remember { mutableStateOf(false) }
    var pkg by remember { mutableStateOf<String?>(null) }
    // HOW MAIL SHOWS (Settings › Mail, the phone's MailView.Shows); null = no eumail here: one list, as it always was
    val shows = loaded(store, initial = null) { mail?.effective() }
    var emailSide by remember { mutableStateOf(false) }
    val onEmailSide = emailSide && shows == MailView.Shows.TWO_SIDES
    val sources = loaded(store, initial = emptyList()) { store.sources().filter { it.included && it.lastTime > 0 } }
    val archivedCount = loaded(store, initial = 0) { store.archivedCount() }
    val unreadSources = loaded(store, initial = emptyList<String>()) { store.unreadSources() }
    // what the list searches: the typed words once typing pauses (the search reads every message, on the window's
    // thread: one per key pressed made typing stutter on a long history). Clearing is at once.
    var asked by remember { mutableStateOf("") }
    LaunchedEffect(query) { if (query.isBlank()) asked = query else { kotlinx.coroutines.delay(250); asked = query } }
    val allHits = loaded(store, asked, unreadOnly, archived, pkg, initial = emptyList()) { store.conversations(pkg, asked, archived, unreadOnly) }
    // a side lists its own kind of what eumessages holds (mail programs' notifications on the Email side); a search reaches everything
    val hits = remember(allHits, shows, onEmailSide, asked) {
        when {
            shows == null || shows == MailView.Shows.ONE_PLACE || asked.isNotBlank() -> allHits
            onEmailSide -> allHits.filter { DeskEumail.isMailSource(it.conv.pkg) }
            else -> allHits.filterNot { DeskEumail.isMailSource(it.conv.pkg) }
        }
    }
    // eumail's threads, asked through its door when this list shows mail (nothing of them is kept here)
    val wantsMail = mail != null && shows != null && pkg == null && !archived &&
        (shows == MailView.Shows.ONE_PLACE || onEmailSide || query.isNotBlank())
    val got = rememberMail(store, mail, wantsMail, query, unreadOnly)
    val sort = rememberMailSort(remember(store) { storeMemory(store) })
    val threads = remember(got.threads, sort.value, onEmailSide) { if (onEmailSide) sortThreads(got.threads, sort.value) else got.threads }
    // THE UNREAD COUNT FOR WHAT IS SELECTED: the Messages side counts messages, the Email side mail, one place both
    val unreadCount = DeskEumail.sideUnread(shows, onEmailSide, unreadSources, if (wantsMail) got.threads else emptyList())
    if (archived && archivedCount == 0) archived = false
    // SEVERAL AT ONCE (Selecting.kt): a long press or Ctrl+click picks; Escape or Close leaves
    // conversations and eumail's threads alike (Picks): every row of the list can be picked
    val selection = com.eumeter.look.rememberEuSelection<String>()
    LaunchedEffect(hits, threads) { selection.keepOnly(com.eumeter.eumessages.Picks.all(hits, { it.conv.id }, if (wantsMail) threads else emptyList())) }
    Column(modifier.onPreviewKeyEvent { e ->
        if (selection.active && e.type == KeyEventType.KeyDown && e.key == Key.Escape) { selection.clear(); true } else false
    }) {
        if (selection.active) Box(Modifier.padding(top = 6.dp, bottom = 0.dp)) { InboxSelectionBar(store, bus, link, selection, hits.map { it.conv }, if (wantsMail) threads else emptyList(), mail) }
        else Row(Modifier.padding(start = 16.dp, end = 6.dp, top = 12.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            EuMark(30.dp)
            Spacer(Modifier.width(10.dp))
            Text("eumessages", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
            // writing mail is eumail's: its own composer, by a link
            if (mail != null && (onEmailSide || shows == MailView.Shows.ONE_PLACE))
                IconButton(onClick = { mail.compose() }) { Icon(Icons.Outlined.Edit, "Write mail in eumail", tint = c.onSurfaceVariant) }
            // the gear, as on the phone: Mark all read (every conversation and thread the list shows; the chip
            // after it has Undo), then the way to every setting
            com.eumeter.look.EuGearMenu(onOpenSettings = settings, tint = c.onSurfaceVariant) {
                MarkAllRead(store, bus, link, mail, hits.map { it.conv }, if (wantsMail) threads else emptyList())
            }
        }
        Row(
            Modifier.padding(horizontal = 12.dp).fillMaxWidth().clip(RoundedCornerShape(50)).background(c.surfaceVariant.copy(alpha = 0.6f)).padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Outlined.Search, null, Modifier.size(18.dp), tint = c.onSurfaceVariant)
            Spacer(Modifier.width(8.dp))
            Box(Modifier.weight(1f)) {
                if (query.isEmpty()) Text("Search", style = MaterialTheme.typography.bodyLarge, color = c.onSurfaceVariant)
                BasicTextField(query, { query = it }, singleLine = true, textStyle = MaterialTheme.typography.bodyLarge.copy(color = c.onSurface), cursorBrush = SolidColor(c.primary), modifier = Modifier.fillMaxWidth())
            }
        }
        // TWO SIDES: Messages | Email — the phone's tabs (TabRow + Tab + EuLabel); a search reaches both, so they step aside
        if (shows == MailView.Shows.TWO_SIDES && query.isBlank()) TabRow(selectedTabIndex = if (onEmailSide) 1 else 0, modifier = Modifier.padding(top = 6.dp)) {
            Tab(selected = !onEmailSide, onClick = { if (onEmailSide) { emailSide = false; pkg = null; archived = false } }, text = { EuLabel(MailView.SIDE_MESSAGES) })
            Tab(selected = onEmailSide, onClick = { if (!onEmailSide) { emailSide = true; pkg = null; archived = false } }, text = { EuLabel(MailView.SIDE_EMAIL) })
        }
        if (!onEmailSide && (unreadCount > 0 || sources.size > 1 || archivedCount > 0)) Row(
            Modifier.padding(top = 8.dp).horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (unreadCount > 0 || unreadOnly) Chip("Unread $unreadCount", unreadOnly) { unreadOnly = !unreadOnly }
            if (sources.size > 1) for (s in sources) Chip(Sources.label(s.pkg), pkg == s.pkg) { pkg = if (pkg == s.pkg) null else s.pkg }
            if (archivedCount > 0) Chip("Archived", archived) { archived = !archived }
        }
        // the Email side's order: the phone's own bar (shared MailSortBar on eu-look's EuListBar)
        if (onEmailSide && threads.isNotEmpty()) MailSortBar(sort, Modifier.padding(horizontal = 12.dp).padding(top = 4.dp)) {
            Chip("Unread $unreadCount", unreadOnly, small = true) { unreadOnly = !unreadOnly }
        }
        if (bus != null && !bus.listening && bus.trouble.isNotBlank()) Notice("Not listening: ${bus.trouble}")
        for (s in loaded(store, initial = emptyList()) { store.sources().filter { it.included && it.hiddenAt > it.lastTime } })
            Notice("${Sources.label(s.pkg)} is telling the desktop that messages arrived, but not what they say. That is a setting inside ${Sources.label(s.pkg)}.")
        if (wantsMail && got.closed && mail != null) MailClosed { mail.openEumail() }
        Spacer(Modifier.height(6.dp))
        if (hits.isEmpty() && threads.isEmpty()) Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
            Text(
                when {
                    onEmailSide && query.isBlank() && !unreadOnly -> if (got.closed) "" else MailView.EMPTY_WITH_EUMAIL
                    query.isNotBlank() || unreadOnly || pkg != null || archived -> "Nothing here."
                    else -> "No messages yet."
                },
                color = c.onSurfaceVariant, style = MaterialTheme.typography.bodyLarge,
            )
        } else LazyColumn(Modifier.fillMaxSize()) {
            if (shows == MailView.Shows.ONE_PLACE && query.isBlank()) {
                // ONE PLACE: chats and eumail's threads in one list, newest first (the phone's MailView.mix)
                val rows = MailView.mix(hits, threads, time = { it.conv.lastTime }, pinned = { it.conv.pinned })
                items(rows, key = { r -> if (r is MailView.Row.Conv) r.item.conv.id.toString() else "mail" + (r as MailView.Row.Mail).thread.id }) { r ->
                    when (r) {
                        is MailView.Row.Conv -> ConvRow(store, bus, link, r.item, sources.size > 1, r.item.conv.id == selected, selection) { open(r.item.conv.id) }
                        is MailView.Row.Mail -> MailRow(store, mail, r.thread, showSource = true, selection)
                    }
                }
            } else {
                // a side (or a search): eumail's threads first, then what eumessages itself holds
                if (threads.isNotEmpty() && query.isNotBlank()) item("mailHead") { ListHead(MailView.SEARCH_HEAD) }
                items(threads, key = { "mail" + it.id }) { t -> MailRow(store, mail, t, showSource = query.isNotBlank(), selection) }
                if (threads.isNotEmpty() && hits.isNotEmpty() && onEmailSide && query.isBlank()) item("capturedHead") { ListHead(MailView.CAPTURED_HEAD) }
                items(hits, key = { it.conv.id }) { h -> ConvRow(store, bus, link, h, sources.size > 1, h.conv.id == selected, selection) { open(h.conv.id) } }
            }
        }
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
    val v by store.version.collectAsState()
    var got by remember { mutableStateOf(MailGot(emptyList(), closed = false)) }
    var tick by remember { mutableStateOf(0) }
    LaunchedEffect(wants) { while (wants) { kotlinx.coroutines.delay(60_000); tick++ } }
    LaunchedEffect(wants, query, unreadOnly, v, tick) {
        if (!wants || mail == null) { got = MailGot(emptyList(), closed = false); return@LaunchedEffect }
        if (query.isNotBlank()) kotlinx.coroutines.delay(300)
        val answer = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            if (query.isNotBlank()) mail.search(query) else mail.inbox()?.first
        }
        got = if (answer == null) MailGot(emptyList(), closed = true) else MailGot(answer.filter { !unreadOnly || it.unread > 0 }, closed = false)
    }
    return got
}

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
        Modifier.padding(horizontal = 12.dp, vertical = 6.dp).fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh).padding(start = 12.dp, end = 4.dp),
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
    Box {
        MailThreadLine(
            t, showSource, LocalLook.current.compact, shortWhen(t.time), accentBrush(), onAccent(),
            Modifier.background(if (picked) MaterialTheme.colorScheme.secondaryContainer else androidx.compose.ui.graphics.Color.Transparent)
                .onPointerEvent(PointerEventType.Press) { ctrl = it.keyboardModifiers.isCtrlPressed; if (it.buttons.isSecondaryPressed) menu = true }
                // picked like any conversation: a long press or Ctrl+click starts it, then a click picks
                .combinedClickable(
                    onClick = { if (selection.active || ctrl) selection.toggle(key) else mail?.open(t) },
                    onLongClick = { selection.toggle(key) },
                ),
        )
        DropdownMenu(menu, onDismissRequest = { menu = false }) {
            // READ IS ONE RULE (docs/EUMESSAGES_CLIENTS.md §Read): eumail is told, as on the phone
            val canMark by androidx.compose.runtime.produceState<Boolean?>(null, menu) {
                if (menu) value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { mail?.canMarkRead() == true }
            }
            DropdownMenuItem({
                Column {
                    Text(if (t.unread > 0) "Mark read" else "Mark unread")
                    canMark?.let { Text(com.eumeter.eumessages.ReadReach.mailLine(it), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                }
            }, {
                menu = false
                kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO).launch {
                    if (t.unread > 0) mail?.markRead(listOf(t.id)) else mail?.markUnread(listOf(t.id))
                    store.bump()
                }
            }, enabled = canMark == true)
            DropdownMenuItem({ Text("Open in eumail") }, { menu = false; mail?.open(t) })
            DropdownMenuItem({ Text("Reply") }, { menu = false; mail?.reply(t) })
            if (t.address.isNotBlank()) DropdownMenuItem({ Text("Write to ${t.address}") }, { menu = false; mail?.compose(t.address) })
        }
    }
}

/** Settings › Mail, as on the phone (the choices are the phone's own, shared/MailParts.kt). Shown once eumail is on this computer. */
@Composable
private fun MailSettings(store: Store, mail: DeskEumail) {
    val v by store.version.collectAsState()
    val installed = remember(v) { mail.installed() }
    if (!installed) return
    val shows = remember(v) { mail.shows() }
    var choosing by remember { mutableStateOf(false) }
    Head(MailView.SETTINGS_TITLE)
    SelectionContainer { Text(MailView.SETTINGS_ABOUT, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    MailShowsChoices(shows) { mail.setShows(it) }
    if (shows != MailView.Shows.MAIL_ELSEWHERE) WhichInboxesButton(remember(v) { mail.picked() }) { choosing = true }
    if (choosing) {
        var accounts by remember { mutableStateOf<List<MailView.Account>?>(null) }
        LaunchedEffect(Unit) { accounts = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { mail.accounts() }.orEmpty() }
        WhichInboxesDialog(accounts, remember { mail.picked() }, done = { mail.setPicked(it) }) { choosing = false }
    }
}

@Composable
private fun Notice(text: String) {
    SelectionContainer {
        Text(text, Modifier.padding(horizontal = 12.dp, vertical = 6.dp).fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh).padding(10.dp),
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
internal fun Chip(label: String, on: Boolean, small: Boolean = false, onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    Row(
        Modifier.clip(RoundedCornerShape(50)).background(if (on) c.primary.copy(alpha = 0.20f) else c.surfaceVariant.copy(alpha = if (small) 0.6f else 1f))
            .then(if (on) Modifier.border(1.dp, accentBrush(), RoundedCornerShape(50)) else Modifier)
            .clickable(onClick = onClick).padding(horizontal = if (small) 10.dp else 12.dp, vertical = if (small) 4.dp else 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) { Text(label, style = if (small) MaterialTheme.typography.labelMedium else MaterialTheme.typography.labelLarge, color = if (small && !on) c.onSurfaceVariant else c.onSurface) }
}

@OptIn(ExperimentalComposeUiApi::class, androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun ConvRow(store: Store, bus: Bus?, link: Link?, h: Hit, showSource: Boolean, selected: Boolean, selection: com.eumeter.look.EuSelection<String>, onOpen: () -> Unit) {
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
                ).padding(horizontal = 16.dp, vertical = if (look.compact) 5.dp else 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // a conversation with a colour of its own wears it as a ring round its face
            Box(if (own != null) Modifier.border(2.dp, own, CircleShape).padding(3.dp) else Modifier) { Face(store, c, if (look.compact) 38 else 46) }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(c.title, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false),
                        style = MaterialTheme.typography.titleMedium, fontWeight = if (unread) FontWeight.Bold else FontWeight.Normal)
                    if (c.pinned) { Spacer(Modifier.width(6.dp)); Icon(Icons.Outlined.PushPin, "Pinned", Modifier.size(14.dp), tint = colors.onSurfaceVariant) }
                    if (c.quiet) { Spacer(Modifier.width(6.dp)); Icon(Icons.Outlined.NotificationsOff, "Quiet", Modifier.size(14.dp), tint = colors.onSurfaceVariant) }
                }
                when {
                    h.snippet != null -> Text(h.snippet.replace('\n', ' '), maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
                    c.draft.isNotBlank() -> Row {
                        Text("Draft: ", style = MaterialTheme.typography.bodyMedium, color = colors.primary)
                        Text(c.draft.replace('\n', ' '), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium, fontStyle = FontStyle.Italic, color = colors.onSurfaceVariant)
                    }
                    else -> {
                        val who = when { c.lastOut -> "You: "; c.group && c.lastSender.isNotEmpty() -> c.lastSender + ": "; else -> "" }
                        Text(who + c.lastText.replace('\n', ' '), maxLines = 1, overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.bodyMedium, color = if (unread) colors.onSurface else colors.onSurfaceVariant)
                    }
                }
                if (showSource) Text(Sources.label(c.pkg), style = MaterialTheme.typography.labelSmall, color = colors.secondary)
            }
            Spacer(Modifier.width(10.dp))
            Column(horizontalAlignment = Alignment.End) {
                Text(shortWhen(c.lastTime), style = MaterialTheme.typography.labelMedium, color = if (unread) colors.primary else colors.onSurfaceVariant)
                if (unread) {
                    Spacer(Modifier.height(4.dp))
                    Box(Modifier.clip(CircleShape).background(accentBrush()).padding(horizontal = 7.dp, vertical = 1.dp)) {
                        Text(c.unread.toString(), style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = onAccent())
                    }
                }
            }
        }
        ConvMenu(store, bus, c, menu, { menu = false }, {}, link)
    }
}

/** What can be done with a conversation — the same list from the inbox row (right click) and from inside the thread. */
@Composable
private fun ConvMenu(store: Store, bus: Bus?, c: Conv, shown: Boolean, close: () -> Unit, gone: () -> Unit, link: Link? = null) {
    var more by remember { mutableStateOf(false) }
    var dialog by remember { mutableStateOf("") }
    DropdownMenu(shown && !more, onDismissRequest = close) {
        // WHERE IT GOES, said under it (ReadReach): "Also in the phone" / "Here only · Signal stays unread there"
        val line = if (c.unread > 0) DeskHeldRead.reach(link, c).let { (told, stays) -> com.eumeter.eumessages.ReadReach.readLine(told, stays) }
            else com.eumeter.eumessages.ReadReach.unreadLine(null)
        DropdownMenuItem({
            Column {
                Text(if (c.unread > 0) "Mark read" else "Mark unread")
                Text(line, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
            }
        }, { close(); if (c.unread > 0) Reading.markRead(store, bus, link, c) else store.markUnread(c.id) })
        DropdownMenuItem({ Text(if (c.pinned) "Unpin" else "Pin") }, { close(); store.setPinned(c.id, !c.pinned) })
        DropdownMenuItem({ Text(when (c.notify) { 1 -> "Notifications: quiet"; 2 -> "Notifications: always through"; else -> "Notifications…" }) }, { close(); dialog = "notify" })
        DropdownMenuItem({ Text(if (c.archived) "Unarchive" else "Archive") }, { close(); store.setArchived(c.id, !c.archived) })
        DropdownMenuItem({ Text("More…") }, { more = true })
    }
    DropdownMenu(shown && more, onDismissRequest = { more = false; close() }) {
        fun pick(d: String) { more = false; close(); dialog = d }
        DropdownMenuItem({ Text(if (c.addr.isBlank()) "Their number…" else "Number: ${c.addr}") }, { pick("number") })
        DropdownMenuItem({ Text(if (c.group) "Not a group" else "This is a group") }, { more = false; close(); store.setGroup(c.id, !c.group) })
        DropdownMenuItem({ Text("Colour…") }, { pick("colour") })
        DropdownMenuItem({ Text("Details") }, { pick("details") })
        // the destructive item last, after a divider (FAMILY_UI §6), as on the phone
        androidx.compose.material3.HorizontalDivider()
        DropdownMenuItem({ Text("Delete…", color = MaterialTheme.colorScheme.error) }, { pick("delete") })
    }
    when (dialog) {
        // the phone's chooser, word for word (eumessages MainActivity)
        "notify" -> AlertDialog(
            onDismissRequest = { dialog = "" }, title = { Text("Notifications") },
            text = {
                Column {
                    for ((state, label, what) in NotifyChoices) Column(Modifier.fillMaxWidth().clickable { dialog = ""; store.setNotify(c.id, state) }.padding(vertical = 9.dp)) {
                        Text(label, style = MaterialTheme.typography.bodyLarge, fontWeight = if (c.notify == state) FontWeight.Bold else FontWeight.Normal,
                            color = if (c.notify == state) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
                        Text(what, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            },
            confirmButton = { TextButton({ dialog = "" }) { Text("Close") } },
        )
        "number" -> {
            var text by remember { mutableStateOf(c.addr) }
            AlertDialog(
                onDismissRequest = { dialog = "" }, title = { Text("Number for ${c.title}") },
                text = {
                    Column {
                        Text("With country code, as in +44 7700 900123. With it, eumessages can open this chat itself when you write to them.", style = MaterialTheme.typography.bodyMedium)
                        Spacer(Modifier.height(10.dp))
                        OutlinedTextField(text, { text = it }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    }
                },
                confirmButton = { TextButton({ store.setAddr(c.id, text); dialog = "" }) { Text("Save") } },
                dismissButton = { TextButton({ dialog = "" }) { Text("Cancel") } },
            )
        }
        "colour" -> AlertDialog(
            onDismissRequest = { dialog = "" }, title = { Text("Colour for ${c.title}") },
            text = { ColourRow(c.color.ifBlank { null }) { store.setColor(c.id, it.orEmpty()); dialog = "" } },
            confirmButton = { TextButton({ dialog = "" }) { Text("Close") } },
        )
        "details" -> AlertDialog(
            onDismissRequest = { dialog = "" }, title = { Text("What ${Sources.label(c.pkg)} last showed") },
            text = { SelectionContainer { Text(store.raw(c.id).ifBlank { "Nothing kept yet." }, Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState()), style = MaterialTheme.typography.bodyMedium) } },
            confirmButton = { TextButton({ dialog = "" }) { Text("Close") } },
        )
        "delete" -> AlertDialog(
            onDismissRequest = { dialog = "" }, title = { Text("Delete ${c.title}?") },
            text = { Text("Its messages are removed from eumessages on this computer. Nothing changes in ${Sources.label(c.pkg)}.") },
            confirmButton = { TextButton({ dialog = ""; gone(); store.deleteConv(c.id) }) { Text("Delete", color = MaterialTheme.colorScheme.error) } },
            dismissButton = { TextButton({ dialog = "" }) { Text("Cancel") } },
        )
    }
}

/** A conversation's notifications: (state, name, what it does), in the phone's order. */
internal val NotifyChoices = listOf(
    Triple(0, "As usual", "Notified like everything else."),
    Triple(2, "Always through", "Notified at once, even while notifications show only in eumeter's bell (a room, a session, or always)."),
    Triple(1, "Quiet", "Its messages arrive and wait in the inbox. Nothing is raised: no notification, no unread count."),
)

@Composable
internal fun ColourRow(current: String?, pick: (String?) -> Unit) {
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for (hex in Swatches) {
            val on = hex == current
            Box(
                Modifier.size(30.dp).clip(CircleShape).then(if (hex == null) Modifier.background(BrandBrush) else Modifier.background(parseColor(hex)!!))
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
            if (listening) "Listening. What Signal, a WhatsApp Web tab or your mail program shows the desktop gathers here."
            else "Not listening.",
            style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.widthIn(max = 420.dp),
        )
    }
}

// ── a conversation ──────────────────────────────────────────────────────────

private sealed interface Line {
    data class Day(val label: String) : Line
    /** [first]/[last] of a run from one sender: the name sits over the first, the clock under the last. */
    /** [reactions] = the lines that told of reactions to this message: chips under it, each line kept as it came. */
    data class Bubble(val m: Msg, val showSender: Boolean, val first: Boolean, val last: Boolean, val reactions: List<Msg> = emptyList()) : Line
}

private val linkPattern = Regex("""(https?://\S+|www\.\S+)""")

/** The message's words with any web addresses in them made clickable. */
private fun linked(text: String, color: androidx.compose.ui.graphics.Color): AnnotatedString = buildAnnotatedString {
    append(text)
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
        fun same(a: Msg?) = a != null && a.out == m.out && a.sender == m.sender && dateOf(a.time) == d && kotlin.math.abs(a.time - m.time) < 5 * 60_000
        add(Line.Bubble(m, showSender = group && !m.out && m.sender.isNotBlank() && !same(prev), first = !same(prev), last = !same(next), reactions = reactions[m.id].orEmpty()))
    }
}

@Composable
private fun ThreadPane(store: Store, bus: Bus?, link: Link?, id: Long, send: (Conv, String) -> String, gone: () -> Unit) {
    val got = loaded<Any?>(store, id, initial = NOT_YET) { store.conv(id) }
    if (got === NOT_YET) return
    val conv = got as Conv?
    if (conv == null) { LaunchedEffect(id) { gone() }; return }
    Tinted(conv.color.ifBlank { null }) {
        val c = MaterialTheme.colorScheme
        val msgs = loaded(store, id, initial = emptyList()) { store.messages(id) }
        val rows = remember(msgs, conv.group) { lines(msgs, conv.group) }
        val list = rememberLazyListState()
        var menu by remember { mutableStateOf(false) }
        var picked by remember(id) { mutableStateOf(-1L) }
        var draft by remember(id) { mutableStateOf(conv.draft) }
        var told by remember(id) { mutableStateOf("") }
        val v by store.version.collectAsState()
        // a message the phone could not send comes back into the box, with why
        val failure = remember(v, id) { (link?.web?.failed?.takeIf { it.first == id } ?: link?.failed?.takeIf { it.first == id })?.second }
        LaunchedEffect(failure) { if (failure != null && draft.isBlank()) draft = store.conv(id)?.draft.orEmpty() }
        val viaPhone = remember(v, id) { link?.web?.canSend(conv) != true && link?.canSend(conv) == true }
        // open here = seen here: the count goes, and so does whatever the desktop still shows for it
        // …but only while the window is in front: hidden (closed to keep listening) or behind another window, the
        // conversation is not open, so what arrives counts and notifies like any other.
        val inFront = androidx.compose.ui.platform.LocalWindowInfo.current.isWindowFocused
        LaunchedEffect(id, msgs.size, inFront) {
            if (inFront) {
                store.openConv = id
                if (conv.unread > 0) { store.markRead(id); link?.read(conv) }
                bus?.seen(id)
            } else if (store.openConv == id) store.openConv = -1
        }
        LaunchedEffect(id, msgs.size) {
            link?.wantFace(conv)
            if (rows.isNotEmpty()) list.scrollToItem(rows.size - 1)
        }
        androidx.compose.runtime.DisposableEffect(id) { onDispose { if (store.openConv == id) store.openConv = -1 } }
        fun go() {
            val text = draft.trim()
            if (text.isEmpty()) return
            draft = ""; store.setDraft(id, "")
            told = send(conv, text)
        }
        Column(Modifier.fillMaxSize()) {
            Row(Modifier.padding(start = 16.dp, end = 6.dp, top = 10.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Face(store, conv, 40)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    SelectionContainer { Text(conv.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                    Text(Sources.label(conv.pkg), style = MaterialTheme.typography.labelMedium, color = c.onSurfaceVariant)
                }
                IconButton(onClick = { Hand.open(store, conv) }) { Icon(Icons.AutoMirrored.Outlined.OpenInNew, "Open in ${Sources.label(conv.pkg)}", tint = c.onSurfaceVariant) }
                Box {
                    IconButton(onClick = { menu = true }) { Icon(Icons.Outlined.MoreVert, "More", tint = c.onSurfaceVariant) }
                    ConvMenu(store, bus, conv, menu, { menu = false }, gone, link)
                }
            }
            HorizontalDivider(color = c.outlineVariant)
            LazyColumn(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 16.dp), state = list) {
                items(rows) { l ->
                    when (l) {
                        is Line.Day -> Box(Modifier.fillMaxWidth().padding(vertical = 10.dp), contentAlignment = Alignment.Center) {
                            Text(l.label, style = MaterialTheme.typography.labelMedium, color = c.onSurfaceVariant)
                        }
                        is Line.Bubble -> BubbleRow(store, l, picked == l.m.id) { picked = if (picked == l.m.id) -1 else l.m.id }
                    }
                }
            }
            val line = failure ?: told
            if (line.isNotBlank()) Row(Modifier.padding(horizontal = 16.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                SelectionContainer(Modifier.weight(1f)) { Text(line, style = MaterialTheme.typography.bodyMedium, color = if (failure != null) c.error else c.onSurfaceVariant) }
            }
            Row(Modifier.padding(start = 16.dp, end = 12.dp, top = 6.dp, bottom = 12.dp), verticalAlignment = Alignment.Bottom) {
                Box(Modifier.weight(1f).clip(RoundedCornerShape(22.dp)).background(c.surfaceVariant.copy(alpha = 0.6f)).padding(horizontal = 16.dp, vertical = 11.dp)) {
                    if (draft.isEmpty()) Text(if (viaPhone) "Message — sent by your phone" else "Message", style = MaterialTheme.typography.bodyLarge, color = c.onSurfaceVariant)
                    BasicTextField(
                        draft, { draft = it; store.setDraft(id, it) }, textStyle = MaterialTheme.typography.bodyLarge.copy(color = c.onSurface), cursorBrush = SolidColor(c.primary), maxLines = 8,
                        modifier = Modifier.fillMaxWidth().onPreviewKeyEvent { e ->
                            // Enter sends, Shift+Enter is a new line
                            if (e.key == Key.Enter && !e.isShiftPressed) { if (e.type == KeyEventType.KeyDown) go(); true } else false
                        },
                    )
                }
                Spacer(Modifier.width(8.dp))
                Box(Modifier.size(44.dp).clip(CircleShape).background(accentBrush()).clickable(onClick = ::go), contentAlignment = Alignment.Center) {
                    Icon(Icons.AutoMirrored.Outlined.Send, "Send", Modifier.size(20.dp), tint = onAccent())
                }
            }
        }
    }
}

@Composable
private fun BubbleRow(store: Store, l: Line.Bubble, picked: Boolean, pick: () -> Unit) {
    val m = l.m
    val c = MaterialTheme.colorScheme
    val look = LocalLook.current
    val plain = look.bubbles == 2
    val big = if (look.bubbles == 1) 9.dp else 18.dp; val small = if (look.bubbles == 1) 3.dp else 5.dp
    // a run from one sender reads as one block: the corners between its bubbles are tight
    val shape = if (m.out) RoundedCornerShape(big, if (l.first) big else small, if (l.last) big else small, big)
    else RoundedCornerShape(if (l.first) big else small, big, big, if (l.last) big else small)
    Column(Modifier.fillMaxWidth().padding(top = if (l.first) (if (look.compact) 4.dp else 6.dp) else 2.dp), horizontalAlignment = if (m.out) Alignment.End else Alignment.Start) {
        if (l.showSender) Text(m.sender, Modifier.padding(start = if (plain) 2.dp else 12.dp, bottom = 2.dp), style = MaterialTheme.typography.labelMedium, color = c.secondary)
        Column(
            Modifier.widthIn(max = 460.dp).clip(shape)
                .then(if (plain) Modifier else Modifier.background(if (m.out) c.primary.copy(alpha = 0.24f) else c.surfaceVariant))
                .clickable(onClick = pick)
                .padding(horizontal = if (plain) 2.dp else 12.dp, vertical = if (look.compact) 4.dp else 7.dp),
        ) {
            // all shown text is selectable; web addresses in it open
            SelectionContainer { Text(linked(m.text, c.primary), style = MaterialTheme.typography.bodyLarge, color = if (plain && m.out) c.primary else c.onSurface) }
            if (l.last || m.star) Row(Modifier.align(Alignment.End), verticalAlignment = Alignment.CenterVertically) {
                if (m.star) { Icon(Icons.Outlined.Bookmark, "Kept", Modifier.size(12.dp), tint = c.primary); Spacer(Modifier.width(4.dp)) }
                if (l.last) Text(clock(m.time), style = MaterialTheme.typography.labelSmall, color = c.onSurfaceVariant)
            }
        }
        if (l.reactions.isNotEmpty()) ReactionChips(l.reactions, m.out)
        if (picked) Row(Modifier.padding(horizontal = 4.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            TextButton(onClick = { pick(); store.setStar(m.id, !m.star) }) { Text(if (m.star) "Unkeep" else "Keep") }
            TextButton(onClick = { pick(); Hand.copy(m.text) }) { Text("Copy") }
        }
    }
}

/**
 * The chips under a message (as on the phone): each emoji once, with how many gave it; each person's latest
 * reaction counts. Clicked: the lines as they arrived, word for word, selectable.
 */
@Composable
private fun ReactionChips(lines: List<Msg>, out: Boolean) {
    val c = MaterialTheme.colorScheme
    val chips = remember(lines) { Reactions.chips(lines.mapNotNull { Reactions.given(it.text, it.sender, it.out, it.time, it.id, it.react) }) }
    var open by remember(lines.firstOrNull()?.id) { mutableStateOf(false) }
    Row(Modifier.padding(horizontal = 6.dp).padding(top = 2.dp), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
        val chipMod = Modifier.clip(RoundedCornerShape(4.dp)).background(c.surfaceVariant).border(1.dp, c.outlineVariant, RoundedCornerShape(4.dp))
            .clickable { open = !open }.padding(horizontal = 6.dp, vertical = 2.dp)
        if (chips.isEmpty()) Text("Reaction taken back", chipMod, style = MaterialTheme.typography.labelSmall, color = c.onSurfaceVariant)
        for (ch in chips) Text(
            ch.emoji + if (ch.who.size > 1) " ${ch.who.size}" else "",
            chipMod.semantics { contentDescription = ch.emoji + " from " + ch.who.joinToString(", ") },
            style = MaterialTheme.typography.labelMedium, color = c.onSurface,
        )
    }
    if (open) Column(Modifier.widthIn(max = 460.dp).padding(horizontal = 8.dp, vertical = 2.dp), horizontalAlignment = if (out) Alignment.End else Alignment.Start) {
        for (r in lines) SelectionContainer {
            Text((if (r.out) "You" else r.sender) + ": " + r.text + " · " + clock(r.time), style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
        }
    }
}

// ── settings ────────────────────────────────────────────────────────────────

@Composable
private fun SettingsPane(store: Store, bus: Bus?, link: Link?, mail: DeskEumail?, quit: () -> Unit) {
    val v by store.version.collectAsState()
    val look by Look.state.collectAsState()
    val c = MaterialTheme.colorScheme
    var ask by remember { mutableStateOf(false) }
    var atLogin by remember { mutableStateOf(Hand.startsAtLogin) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 16.dp).widthIn(max = 620.dp)) {
        Text("Settings", style = MaterialTheme.typography.headlineSmall)

        Head("Listening")
        val listening = remember(v) { bus?.listening ?: false }
        SelectionContainer {
            Text(
                if (listening) "eumessages reads what programs hand the desktop to show you — the same text as their own notifications. A program must be running (a web messenger's tab open) for its messages to arrive."
                else "Not listening" + (bus?.trouble?.takeIf { it.isNotBlank() }?.let { ": $it" } ?: "."),
                style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant,
            )
        }
        Toggle("Keep listening when the window is closed", "", store.stayListening) { store.stayListening = it }
        Toggle("Start with the computer", "Starts without a window.", atLogin, enabled = Hand.canAutostart) { Hand.startsAtLogin = it; atLogin = Hand.startsAtLogin }

        link?.own?.let { own ->
            Head("Without the phone")
            SelectionContainer {
                Text("eumessages can keep a messenger's own program running out of sight, linked to your account the way any computer is. It then hears and sends by itself: Enter here, and it has gone — phone off, nothing else open. Linking shows the messenger's own window once; close it when it is signed in.",
                    style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant)
            }
            for (k in listOf(own.whatsapp, own.signal)) {
                val state = remember(v, k.linking, k.ready, k.running) {
                    when {
                        !k.possible -> if (k.pkg == Sources.WHATSAPP) "needs eubrowser installed" else "needs Signal installed"
                        k.linking -> "its window is open — sign in there, then close it"
                        k.ready -> "linked"
                        k.on && k.running -> "starting, or not signed in yet"
                        k.on -> "not running"
                        else -> ""
                    }
                }
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(Sources.label(k.pkg), style = MaterialTheme.typography.bodyLarge, color = if (k.possible) c.onSurface else c.onSurfaceVariant, modifier = Modifier.width(96.dp))
                    if (k.possible) {
                        Chip(if (k.on) "Open its window" else "Link", false) { k.link() }
                        if (k.on) Chip("Unlink", false) { k.unlink() }
                    }
                    SelectionContainer { Text(state, style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant) }
                }
            }
        }

        if (link != null) {
            Head("Phone")
            SelectionContainer {
                Text("Linked with eumessages on your phone over Bluetooth, this computer shows every message the phone hears, and what you write here is sent by the phone — Enter, and it has gone. Switch on Computer in the phone app's settings, and choose the phone here.",
                    style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant)
            }
            val phones = remember { HelperWire.paired(store.home) }
            val chosen = remember(v) { link.address }
            Spacer(Modifier.height(8.dp))
            if (phones.isEmpty()) Text("Pair the phone with this computer in the desktop's Bluetooth settings first.", style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant)
            else Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for ((addr, name) in phones) Chip(name, addr == chosen) { if (addr == chosen) link.choose("", "") else link.choose(addr, name) }
            }
            val status = remember(v) { link.status }
            if (status.isNotBlank()) { Spacer(Modifier.height(8.dp)); SelectionContainer { Text(status, style = MaterialTheme.typography.bodyMedium, color = c.onSurface) } }
        }

        Head("Notifications")
        Toggle("Notify through eumessages", "One notification per conversation, in one look; a click opens it here.", store.deliver) { store.deliver = it }
        Toggle("Take the program's own notification down", "A message then shows once, not twice.", store.takeOver, enabled = store.deliver) { store.takeOver = it }

        if (mail != null) MailSettings(store, mail)

        Head("Appearance")
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf("As the desktop", "Dark", "Light").forEachIndexed { i, s -> Chip(s, look.mode == i) { Look.set(store) { it.copy(mode = i) } } }
        }
        Spacer(Modifier.height(12.dp))
        ColourRow(look.accent) { hex -> Look.set(store) { it.copy(accent = hex) } }
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf(0.9f to "Small", 1f to "Standard", 1.15f to "Large", 1.3f to "Larger").forEach { (s, name) -> Chip(name, look.textScale == s) { Look.set(store) { it.copy(textScale = s) } } }
        }
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf("Round bubbles", "Squarer", "Plain lines").forEachIndexed { i, s -> Chip(s, look.bubbles == i) { Look.set(store) { it.copy(bubbles = i) } } }
        }
        Toggle("Compact rows", "", look.compact) { on -> Look.set(store) { it.copy(compact = on) } }
        com.eumeter.look.EuTonesRow()

        val sources = remember(v) { store.sources() }
        if (sources.isNotEmpty()) {
            Head("Messages come from")
            for (s in sources) Toggle(Sources.label(s.pkg), "", s.included) { store.setIncluded(s.pkg, it) }
        }
        val heard = remember(v) { store.pref("heard").split('\n').filter { it.isNotBlank() } }
        val browsers = heard.filter { it.startsWith("b:") }.map { it.drop(2) }
        if (browsers.isNotEmpty()) {
            Head("Browsers")
            Text("A browser does not say which site a notification is from. If one of these is where a web messenger lives, say which, and its notifications are taken as that messenger's.",
                style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant)
            for (b in browsers) {
                val chosen = store.pref("browser.$b")
                Spacer(Modifier.height(10.dp))
                Text(b, style = MaterialTheme.typography.titleSmall)
                Spacer(Modifier.height(6.dp))
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (p in Sources.browserChoices) Chip(Sources.label(p), chosen == p, small = true) { store.setPref("browser.$b", if (chosen == p) "" else p) }
                }
            }
        }
        val others = heard.filter { it.startsWith("p:") }.map { it.drop(2) }
        if (others.isNotEmpty()) {
            Head("Other programs that notify")
            Text("Only their names are kept. Switch one on to have what it shows gathered here too.", style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant)
            for (o in others) { val k = "on.desktop:" + o.lowercase(); Toggle(o, "", store.pref(k) == "1") { store.setPref(k, if (it) "1" else "0") } }
        }

        Head("This computer")
        SelectionContainer { Text("Everything is kept in ${store.home.path} and goes nowhere else.", style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant) }
        Row {
            TextButton({ ask = true }) { Text("Delete all messages…", color = c.error) }
            TextButton(quit) { Text("Quit eumessages") }
        }
    }
    if (ask) AlertDialog(
        onDismissRequest = { ask = false }, title = { Text("Delete all messages?") },
        text = { Text("Every conversation eumessages keeps on this computer is removed. Nothing changes in the programs they came from.") },
        confirmButton = { TextButton({ ask = false; store.deleteAll() }) { Text("Delete", color = c.error) } },
        dismissButton = { TextButton({ ask = false }) { Text("Cancel") } },
    )
}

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
        Switch(on && enabled, set, enabled = enabled)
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
    else -> DateTimeFormatter.ofLocalizedDate(FormatStyle.LONG).format(d)
}

/** The inbox's short stamp: the clock today, the weekday this week, the date before that. */
internal fun shortWhen(t: Long): String {
    if (t <= 0) return ""
    val d = dateOf(t); val today = LocalDate.now(zone)
    return when {
        d == today -> clock(t)
        d.isAfter(today.minusDays(6)) -> DateTimeFormatter.ofPattern("EEE").format(d)
        else -> DateTimeFormatter.ofPattern("d MMM").format(d)
    }
}
