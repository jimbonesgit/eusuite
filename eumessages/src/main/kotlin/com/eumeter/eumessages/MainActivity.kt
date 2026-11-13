package com.eumeter.eumessages

import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.text.format.DateFormat
import android.text.format.DateUtils
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.graphics.drawable.toBitmap
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Calendar
import java.util.Date

class MainActivity : ComponentActivity() {
    /** Notification access, re-read every time the app comes forward (the grant is given in system settings). */
    private val access = mutableStateOf(false)
    /** What another app shared in, until it is dealt with. */
    private val shared = mutableStateOf<Shared?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val store = Store.get(this)
        setContent {
            EuTheme {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    App(store, access.value, ::askAccess, shared.value) { shared.value = it }
                }
            }
        }
        if (savedInstanceState == null) takeShare(intent)
    }

    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); takeShare(intent) }

    @Suppress("DEPRECATION")
    private fun takeShare(intent: Intent?) {
        val uris: List<Uri> = when (intent?.action) {
            Intent.ACTION_SEND -> listOfNotNull(intent.getParcelableExtra(Intent.EXTRA_STREAM) as? Uri)
            Intent.ACTION_SEND_MULTIPLE -> intent.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM).orEmpty()
            else -> return
        }
        val text = intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()?.takeIf { it.isNotBlank() }
        if (uris.isEmpty()) { shared.value = text?.let { Shared.Text(it) }; return }
        shared.value = Shared.Reading
        val store = Store.get(this)
        lifecycleScope.launch {
            shared.value = withContext(Dispatchers.IO) { runCatching { readExport(applicationContext, store, uris) }.getOrNull() }
                ?: text?.let { Shared.Text(it) } ?: Shared.NotAnExport
        }
    }

    override fun onResume() {
        super.onResume()
        access.value = InboxService.enabled(this)
        InboxService.wake(this)
    }

    private fun askAccess() {
        runCatching { startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }
    }
}

// ── the app: inbox → thread, settings ───────────────────────────────────────

@Composable
private fun App(store: Store, access: Boolean, askAccess: () -> Unit, shared: Shared?, setShared: (Shared?) -> Unit) {
    var thread by rememberSaveable { mutableStateOf(-1L) }
    var settings by rememberSaveable { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    Box(Modifier.fillMaxSize().safeDrawingPadding()) {
        when {
            shared is Shared.Reading -> Quiet("Reading what was shared…", waiting = true)
            shared is Shared.Export -> ImportScreen(store, shared) { id -> setShared(null); if (id != null) { settings = false; thread = id } }
            shared is Shared.Text -> Inbox(store, access, askAccess, { id ->
                // the shared words join whatever was already being written there
                scope.launch {
                    withContext(Dispatchers.IO) { store.setDraft(id, listOf(store.conv(id)?.draft.orEmpty(), shared.text).filter { it.isNotBlank() }.joinToString("\n")) }
                    setShared(null); thread = id
                }
            }, {}, picking = { setShared(null) })
            thread >= 0 -> Thread(store, thread) { thread = -1 }
            settings -> SettingsScreen(store, access, askAccess) { settings = false }
            else -> Inbox(store, access, askAccess, { thread = it }, { settings = true })
        }
    }
    if (shared is Shared.NotAnExport) AlertDialog(
        onDismissRequest = { setShared(null) },
        title = { Text("Not a chat export") },
        text = { Text("eumessages can take shared text, or the chat file an app's own “Export chat” writes.") },
        confirmButton = { TextButton({ setShared(null) }) { Text("OK") } },
    )
}

/** Reads off the main thread, again whenever the store says something changed. */
@Composable
private fun <T> loaded(store: Store, vararg keys: Any?, initial: T, read: () -> T): T {
    val v by store.version.collectAsState()
    val state by produceState(initial, v, *keys) { value = withContext(Dispatchers.IO) { read() } }
    return state
}

// ── inbox ───────────────────────────────────────────────────────────────────

@Composable
private fun Inbox(store: Store, access: Boolean, askAccess: () -> Unit, open: (Long) -> Unit, openSettings: () -> Unit, picking: (() -> Unit)? = null) {
    val context = LocalContext.current
    var source by rememberSaveable { mutableStateOf<String?>(null) }
    var archived by rememberSaveable { mutableStateOf(false) }
    var unreadOnly by rememberSaveable { mutableStateOf(false) }
    var searching by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    val allSources = loaded(store, initial = emptyList()) { store.sources() }
    val sources = allSources.filter { it.lastTime > 0 }
    // an app that lately posted a message with its name and content held back, and has shown nothing since
    val hiding = allSources.filter { it.included && it.hiddenAt > it.lastTime && System.currentTimeMillis() - it.hiddenAt < DateUtils.DAY_IN_MILLIS }
    val archivedCount = loaded(store, initial = -1) { store.archivedCount() }
    val unreadCount = loaded(store, initial = 0) { store.unreadCount() }
    val hits = loaded(store, source, query, archived, unreadOnly, initial = null as List<Hit>?) { store.conversations(source, query, archived, unreadOnly) }
    BackHandler(picking != null || searching || archived || unreadOnly || source != null) {
        when { picking != null && !searching -> picking(); searching -> { searching = false; query = "" }; archived -> archived = false; unreadOnly -> unreadOnly = false; else -> source = null }
    }
    if (archived && archivedCount == 0) archived = false
    if (unreadOnly && unreadCount == 0 && hits?.isEmpty() == true) unreadOnly = false

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(start = 14.dp, end = 4.dp, top = 6.dp).heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically) {
            if (searching) {
                OutlinedTextField(
                    value = query, onValueChange = { query = it }, singleLine = true, shape = RoundedCornerShape(26.dp),
                    placeholder = { Text("Search names and messages") }, modifier = Modifier.weight(1f),
                )
                IconButton(onClick = { searching = false; query = "" }) { Icon(Icons.Outlined.Close, "Close search") }
            } else {
                EuMark(30.dp)
                Spacer(Modifier.width(10.dp))
                Text(if (picking != null) "Send to…" else if (archived) "Archived" else "eumessages", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                IconButton(onClick = { searching = true }) { Icon(Icons.Outlined.Search, "Search") }
                if (picking != null) IconButton(onClick = picking) { Icon(Icons.Outlined.Close, "Cancel") }
                else IconButton(onClick = openSettings) { Icon(Icons.Outlined.Settings, "Settings") }
            }
        }
        if (sources.size > 1 || archivedCount > 0 || unreadCount > 0 || unreadOnly) {
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Chip("All", null, source == null && !archived && !unreadOnly) { source = null; archived = false; unreadOnly = false }
                if (unreadCount > 0 || unreadOnly) Chip("Unread $unreadCount", null, unreadOnly) { unreadOnly = !unreadOnly; archived = false }
                if (sources.size > 1) for (s in sources) Chip(appLabel(LocalContext.current, s.pkg), s.pkg, source == s.pkg) { source = if (source == s.pkg) null else s.pkg }
                if (archivedCount > 0) Chip("Archived", null, archived) { archived = !archived; unreadOnly = false }
            }
        }
        when {
            hits == null -> {}
            hits.isEmpty() && !access && picking == null -> Welcome(askAccess)
            hits.isEmpty() && (hiding.isEmpty() || picking != null || query.isNotBlank()) -> Quiet(if (query.isNotBlank()) "Nothing matches." else "Messages appear here as they arrive.", waiting = query.isBlank())
            else -> LazyColumn(Modifier.fillMaxSize()) {
                if (!access) item("access") { AccessLost(askAccess) }
                if (picking == null) items(hiding, key = { "hid" + it.pkg }) { s ->
                    val app = appLabel(context, s.pkg)
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp).clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.surfaceVariant)
                            .clickable { InboxService.open(context, s.pkg, "") }.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        AppIcon(s.pkg, 26); Spacer(Modifier.width(10.dp))
                        Text("$app has a message it isn't showing here: its notification held the name and words back (a locked chat, or $app's own notification setting).", style = MaterialTheme.typography.bodySmall)
                    }
                }
                items(hits, key = { it.conv.id }) { h -> ConvRow(store, h, showSource = source == null) { open(h.conv.id) } }
            }
        }
    }
}

@Composable
private fun Chip(label: String, pkg: String?, on: Boolean, onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    Row(
        Modifier.clip(RoundedCornerShape(50)).background(if (on) c.primary.copy(alpha = 0.20f) else c.surfaceVariant)
            .then(if (on) Modifier.border(1.dp, BrandBrush, RoundedCornerShape(50)) else Modifier)
            .clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (pkg != null) { AppIcon(pkg, 18); Spacer(Modifier.width(6.dp)) }
        Text(label, style = MaterialTheme.typography.labelLarge, color = c.onSurface)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ConvRow(store: Store, h: Hit, showSource: Boolean, onOpen: () -> Unit) {
    val c = h.conv
    var menu by remember { mutableStateOf(false) }
    val unread = c.unread > 0
    val colors = MaterialTheme.colorScheme
    Box {
        Row(
            Modifier.fillMaxWidth().combinedClickable(onClick = onOpen, onLongClick = { menu = true }).padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Face(store, c, 46, badge = showSource)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        c.title, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false),
                        style = MaterialTheme.typography.titleMedium, fontWeight = if (unread) FontWeight.Bold else FontWeight.Normal,
                    )
                    if (c.pinned) { Spacer(Modifier.width(6.dp)); Icon(Icons.Outlined.PushPin, "Pinned", Modifier.size(14.dp), tint = colors.onSurfaceVariant) }
                }
                when {
                    h.snippet != null -> Text(h.snippet.replace('\n', ' '), maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
                    c.draft.isNotBlank() -> Row {
                        Text("Draft: ", style = MaterialTheme.typography.bodyMedium, color = colors.primary)
                        Text(c.draft.replace('\n', ' '), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium, fontStyle = FontStyle.Italic, color = colors.onSurfaceVariant)
                    }
                    else -> {
                        val who = when { c.lastOut -> "You: "; c.group && c.lastSender.isNotEmpty() -> c.lastSender + ": "; else -> "" }
                        Text(
                            who + c.lastText.replace('\n', ' '), maxLines = 1, overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.bodyMedium, color = if (unread) colors.onSurface else colors.onSurfaceVariant,
                        )
                    }
                }
            }
            Spacer(Modifier.width(10.dp))
            Column(horizontalAlignment = Alignment.End) {
                Text(shortWhen(LocalContext.current, c.lastTime), style = MaterialTheme.typography.labelMedium, color = if (unread) colors.primary else colors.onSurfaceVariant)
                if (unread) {
                    Spacer(Modifier.height(4.dp))
                    Box(Modifier.clip(CircleShape).background(BrandBrush).padding(horizontal = 7.dp, vertical = 1.dp)) {
                        Text(c.unread.toString(), style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = Ground)
                    }
                }
            }
        }
        ConvMenu(store, c, menu, { menu = false })
    }
}

/** What can be done with a conversation — the same list from the inbox row and from inside the thread. */
@Composable
private fun ConvMenu(store: Store, c: Conv, expanded: Boolean, dismiss: () -> Unit, onGone: () -> Unit = {}) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var askDelete by remember { mutableStateOf(false) }
    fun io(block: () -> Unit) { dismiss(); scope.launch(Dispatchers.IO) { block() } }
    DropdownMenu(expanded = expanded, onDismissRequest = dismiss) {
        DropdownMenuItem({ Text(if (c.pinned) "Unpin" else "Pin to top") }, { io { store.setPinned(c.id, !c.pinned) } })
        DropdownMenuItem({ Text(if (c.unread > 0) "Mark read" else "Mark unread") }, { io { if (c.unread > 0) store.markRead(c.id) else store.markUnread(c.id) }; if (c.unread == 0) onGone() })
        if (InboxService.canMarkReadThere(c.pkg, c.key)) DropdownMenuItem({ Text("Mark read in ${appLabel(context, c.pkg)}") }, {
            InboxService.markReadThere(context, c.pkg, c.key); io { store.markRead(c.id) }
        })
        DropdownMenuItem({ Text(if (c.archived) "Unarchive" else "Archive") }, { io { store.setArchived(c.id, !c.archived) }; if (!c.archived) onGone() })
        DropdownMenuItem({ Text("Delete") }, { dismiss(); askDelete = true })
    }
    if (askDelete) AlertDialog(
        onDismissRequest = { askDelete = false },
        title = { Text("Delete this conversation?") },
        text = { Text("Removes what eumessages kept of “${c.title}”. Nothing changes in ${appLabel(context, c.pkg)}.") },
        confirmButton = { TextButton({ askDelete = false; onGone(); scope.launch(Dispatchers.IO) { store.deleteConv(c.id) } }) { Text("Delete") } },
        dismissButton = { TextButton({ askDelete = false }) { Text("Cancel") } },
    )
}

@Composable
private fun Welcome(askAccess: () -> Unit) {
    Column(Modifier.fillMaxSize().padding(28.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        EuMark(96.dp, typing = true)
        Spacer(Modifier.height(20.dp))
        Text("All your messages, one place", style = MaterialTheme.typography.titleLarge)
        Spacer(Modifier.height(12.dp))
        Text(
            "eumessages reads the messages your other apps show as notifications, and replies through them. " +
                "It needs notification access for that, and nothing else: it has no internet access, and what it keeps stays on this phone.",
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(20.dp))
        FilledTonalButton(onClick = askAccess) { Text("Allow notification access") }
    }
}

@Composable
private fun AccessLost(askAccess: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp).clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant).clickable(onClick = askAccess).padding(14.dp),
    ) { Text("Notification access is off, so new messages are not arriving here. Tap to allow it.", style = MaterialTheme.typography.bodyMedium) }
}

@Composable
internal fun Quiet(text: String, waiting: Boolean) {
    Column(Modifier.fillMaxSize().padding(28.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        if (waiting) { EuMark(72.dp, typing = true); Spacer(Modifier.height(16.dp)) }
        Text(text, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

// ── thread ──────────────────────────────────────────────────────────────────

private sealed interface Line {
    data class Day(val label: String) : Line
    /** [first]/[last] of a run from one sender: the name sits over the first, the clock under the last. */
    data class Bubble(val m: Msg, val showSender: Boolean, val first: Boolean, val last: Boolean) : Line
}

@Composable
private fun Thread(store: Store, id: Long, back: () -> Unit) {
    BackHandler(onBack = back)
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val version by store.version.collectAsState()
    val conv = loaded(store, id, initial = null as Conv?) { store.conv(id) }
    val lines = loaded(store, id, initial = emptyList<Line>()) {
        val group = store.conv(id)?.group == true
        val ms = store.messages(id)
        buildList {
            var day = -1L
            for ((i, m) in ms.withIndex()) {
                val d = dayOf(m.time)
                val newDay = d != day
                if (newDay) { add(Line.Day(dayLabel(context, m.time))); day = d }
                val prev = ms.getOrNull(i - 1)?.takeIf { !newDay }
                val next = ms.getOrNull(i + 1)?.takeIf { dayOf(it.time) == d }
                fun same(o: Msg?) = o != null && o.out == m.out && o.sender == m.sender
                add(Line.Bubble(m, showSender = group && !m.out && !same(prev), first = !same(prev), last = !same(next) || next!!.time - m.time > 5 * 60_000))
            }
        }.asReversed()
    }
    // Being looked at IS being read: nothing arriving here counts as unread.
    DisposableEffect(id) { store.openConv = id; onDispose { store.openConv = -1 } }
    LaunchedEffect(id, conv?.unread) {
        val c = conv ?: return@LaunchedEffect
        if (c.unread > 0) {
            if (store.markReadThere) InboxService.markReadThere(context, c.pkg, c.key)
            withContext(Dispatchers.IO) { store.markRead(id) }
        }
    }
    if (conv == null) return
    val app = remember(conv.pkg) { appLabel(context, conv.pkg) }
    val canReply = remember(version, conv.key) { InboxService.canReply(conv.pkg, conv.key) }
    val suggestions = remember(version, conv.key) { InboxService.suggestions(conv.pkg, conv.key) }
    var draft by rememberSaveable(id) { mutableStateOf(conv.draft) }
    var failed by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    var shown by remember { mutableStateOf<File?>(null) }
    // Typed text is kept as it is typed (quietly), and the inbox is told when the thread is left.
    LaunchedEffect(draft) { delay(400); withContext(Dispatchers.IO) { store.setDraft(id, draft) } }
    val latestDraft by rememberUpdatedState(draft)
    DisposableEffect(id) { onDispose { runCatching { store.setDraft(id, latestDraft) }; store.bump() } }

    fun send(text: String) {
        if (InboxService.reply(context, conv.pkg, conv.key, text)) {
            draft = ""; failed = false
            scope.launch(Dispatchers.IO) { store.addOutgoing(id, text, System.currentTimeMillis()) }
        } else { failed = true; store.bump() }
    }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = back) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Back") }
            Face(store, conv, 38, badge = true)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(conv.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(app, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            IconButton(onClick = { InboxService.open(context, conv.pkg, conv.key) }) { Icon(Icons.AutoMirrored.Outlined.OpenInNew, "Open in $app") }
            Box {
                IconButton(onClick = { menu = true }) { Icon(Icons.Outlined.MoreVert, "More") }
                ConvMenu(store, conv, menu, { menu = false }, onGone = back)
            }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), reverseLayout = true, contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)) {
            items(lines.size, key = { i -> when (val l = lines[i]) { is Line.Day -> "d" + l.label; is Line.Bubble -> l.m.id } }) { i ->
                when (val l = lines[i]) {
                    is Line.Day -> Box(Modifier.fillMaxWidth().padding(vertical = 10.dp), contentAlignment = Alignment.Center) {
                        Text(
                            l.label, Modifier.clip(RoundedCornerShape(50)).background(MaterialTheme.colorScheme.surfaceVariant).padding(horizontal = 10.dp, vertical = 3.dp),
                            style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    is Line.Bubble -> BubbleRow(store, l) { shown = it }
                }
            }
        }
        if (failed) Text(
            "That didn't go from here: the reply path for this conversation has closed. Your words are kept.",
            Modifier.padding(horizontal = 16.dp, vertical = 4.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error,
        )
        if (canReply && suggestions.isNotEmpty() && draft.isEmpty()) Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) { for (s in suggestions) Chip(s, null, false) { draft = s } }
        // Writing is always possible. With the notification's reply path live the words go straight out;
        // without it they are handed to the app's own composer for this chat, ready to send there.
        Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 8.dp, top = 4.dp), verticalAlignment = Alignment.Bottom) {
            OutlinedTextField(
                value = draft, onValueChange = { draft = it; failed = false }, modifier = Modifier.weight(1f), maxLines = 5,
                shape = RoundedCornerShape(26.dp), placeholder = { Text(if (canReply) "Reply through $app" else "Write here, send in $app") },
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
            )
            Spacer(Modifier.width(8.dp))
            val ready = draft.isNotBlank()
            Box(
                Modifier.padding(bottom = 4.dp).size(48.dp).clip(CircleShape)
                    .then(if (ready) Modifier.background(BrandBrush) else Modifier.background(MaterialTheme.colorScheme.surfaceVariant))
                    .clickable(enabled = ready || !canReply) {
                        if (canReply) send(draft.trim())
                        else if (InboxService.handOff(context, conv.pkg, conv.key, draft.trim())) draft = ""
                    },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    if (canReply) Icons.AutoMirrored.Outlined.Send else Icons.AutoMirrored.Outlined.OpenInNew, if (canReply) "Send" else "Send in $app",
                    tint = if (ready) Ground else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (canReply) Spacer(Modifier.height(8.dp)) else Text(
            "Opens $app on this chat with your words ready to send. Sending from here returns with the next message.",
            Modifier.padding(start = 16.dp, end = 16.dp, top = 2.dp, bottom = 6.dp),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    shown?.let { f -> PictureView(f) { shown = null } }
}

@Composable
private fun BubbleRow(store: Store, l: Line.Bubble, show: (File) -> Unit) {
    val m = l.m
    val c = MaterialTheme.colorScheme
    val big = 18.dp; val small = 5.dp
    // a run from one sender reads as one block: the corners between its bubbles are tight
    val shape = if (m.out) RoundedCornerShape(big, if (l.first) big else small, if (l.last) big else small, big)
    else RoundedCornerShape(if (l.first) big else small, big, big, if (l.last) big else small)
    Column(Modifier.fillMaxWidth().padding(top = if (l.first) 6.dp else 2.dp), horizontalAlignment = if (m.out) Alignment.End else Alignment.Start) {
        if (l.showSender) Text(m.sender, Modifier.padding(start = 12.dp, bottom = 2.dp), style = MaterialTheme.typography.labelMedium, color = c.secondary)
        Column(
            Modifier.widthIn(max = 320.dp).clip(shape).background(if (m.out) c.primary.copy(alpha = 0.24f) else c.surfaceVariant)
                .padding(horizontal = 12.dp, vertical = 7.dp),
        ) {
            val file = m.media?.let { File(store.mediaDir, it) }
            if (file != null) {
                val bmp by produceState<ImageBitmap?>(null, file) { value = withContext(Dispatchers.IO) { decode(file, 1024) } }
                bmp?.let {
                    Image(it, "Picture", Modifier.padding(bottom = 4.dp).widthIn(max = 296.dp).heightIn(max = 360.dp).clip(RoundedCornerShape(10.dp)).clickable { show(file) }, contentScale = ContentScale.Fit)
                }
            }
            // all shown text is selectable: copy and share come from the system's own selection bar
            if (file == null || m.text != "[picture]") SelectionContainer { Text(m.text, style = MaterialTheme.typography.bodyLarge) }
            if (l.last) Text(clock(LocalContext.current, m.time), Modifier.align(Alignment.End), style = MaterialTheme.typography.labelSmall, color = c.onSurfaceVariant)
        }
    }
}

@Composable
private fun PictureView(file: File, close: () -> Unit) {
    Dialog(onDismissRequest = close, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        val bmp by produceState<ImageBitmap?>(null, file) { value = withContext(Dispatchers.IO) { decode(file, 2560) } }
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.92f)).clickable(onClick = close), contentAlignment = Alignment.Center) {
            bmp?.let { Image(it, "Picture", Modifier.fillMaxSize().padding(8.dp), contentScale = ContentScale.Fit) }
        }
    }
}

// ── settings ────────────────────────────────────────────────────────────────

@Composable
private fun SettingsScreen(store: Store, access: Boolean, askAccess: () -> Unit, back: () -> Unit) {
    BackHandler(onBack = back)
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val sources = loaded(store, initial = emptyList()) { store.sources() }
    val readThere = loaded(store, initial = false) { store.markReadThere }
    var askWipe by remember { mutableStateOf(false) }
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = back) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Back") }
            Text("Settings", style = MaterialTheme.typography.titleLarge)
        }
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp)) {
            item {
                Text("Notification access", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(4.dp))
                Text(
                    if (access) "On. eumessages reads messages from notifications and replies through them. It has no internet access; what it keeps stays on this phone."
                    else "Off. Nothing new arrives until it is allowed.",
                    style = MaterialTheme.typography.bodyMedium, color = muted,
                )
                TextButton(onClick = askAccess, contentPadding = PaddingValues(0.dp)) { Text(if (access) "Open system setting" else "Allow notification access") }
                Spacer(Modifier.height(4.dp))
                Text(
                    "It cannot see messages from before it was allowed, muted conversations, apps that hide notification content, or what you send from the other app.",
                    style = MaterialTheme.typography.bodySmall, color = muted,
                )
                Spacer(Modifier.height(20.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Reading here marks it read there", style = MaterialTheme.typography.titleMedium)
                        Text("Opening a conversation presses its app's own “mark as read”. The other side may see it as read, and the app's notification goes.", style = MaterialTheme.typography.bodySmall, color = muted)
                    }
                    Spacer(Modifier.width(12.dp))
                    Switch(checked = readThere, onCheckedChange = { store.markReadThere = it })
                }
                Spacer(Modifier.height(20.dp))
            }
            if (sources.isNotEmpty()) item {
                Text("Apps", style = MaterialTheme.typography.titleMedium)
                Text("Switch one off and eumessages stops taking its messages. What is already here stays.", style = MaterialTheme.typography.bodySmall, color = muted)
                Spacer(Modifier.height(6.dp))
            }
            items(sources, key = { it.pkg }) { s ->
                Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    AppIcon(s.pkg, 30); Spacer(Modifier.width(12.dp))
                    Text(appLabel(context, s.pkg), Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Switch(checked = s.included, onCheckedChange = { on -> scope.launch(Dispatchers.IO) { store.setIncluded(s.pkg, on) } })
                }
            }
            item {
                Spacer(Modifier.height(20.dp))
                TextButton(onClick = { askWipe = true }, contentPadding = PaddingValues(0.dp)) { Text("Delete everything kept here", color = MaterialTheme.colorScheme.error) }
            }
        }
    }
    if (askWipe) AlertDialog(
        onDismissRequest = { askWipe = false },
        title = { Text("Delete everything?") },
        text = { Text("Removes every conversation and picture eumessages has kept. Nothing changes in the apps the messages came from.") },
        confirmButton = { TextButton({ askWipe = false; scope.launch(Dispatchers.IO) { store.deleteAll() } }) { Text("Delete") } },
        dismissButton = { TextButton({ askWipe = false }) { Text("Cancel") } },
    )
}

// ── small parts ─────────────────────────────────────────────────────────────

/** The conversation's face as its app showed it (else its initial), with the source app's icon at its corner. */
@Composable
private fun Face(store: Store, c: Conv, sizeDp: Int, badge: Boolean) {
    val file = store.avatarFile(c.id)
    val stamp = file.lastModified()
    val bmp by produceState<ImageBitmap?>(null, c.id, stamp) { value = if (stamp > 0) withContext(Dispatchers.IO) { decode(file, 200) } else null }
    Box(Modifier.size(sizeDp.dp)) {
        val face = bmp
        if (face != null) Image(face, null, Modifier.fillMaxSize().clip(CircleShape), contentScale = ContentScale.Crop)
        else Box(Modifier.fillMaxSize().clip(CircleShape).background(MaterialTheme.colorScheme.surfaceVariant), contentAlignment = Alignment.Center) {
            Text(c.title.trim().take(1).uppercase(), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.secondary)
        }
        if (badge) Box(Modifier.align(Alignment.BottomEnd).size((sizeDp * 0.42f).dp).clip(CircleShape).background(MaterialTheme.colorScheme.background).padding(1.5.dp)) {
            AppIcon(c.pkg, 0, Modifier.fillMaxSize())
        }
    }
}

@Composable
private fun AppIcon(pkg: String, sizeDp: Int, modifier: Modifier = Modifier.size(sizeDp.dp)) {
    val context = LocalContext.current
    val bmp = remember(pkg) { runCatching { context.packageManager.getApplicationIcon(pkg).toBitmap(96, 96).asImageBitmap() }.getOrNull() }
    if (bmp != null) Image(bmp, null, modifier)
    else Box(modifier.clip(CircleShape).background(MaterialTheme.colorScheme.surfaceVariant))
}

/** Decodes a kept picture no larger than it will be shown. */
private fun decode(file: File, maxSide: Int): ImageBitmap? = runCatching {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(file.path, bounds)
    var sample = 1
    while (maxOf(bounds.outWidth, bounds.outHeight) / sample > maxSide) sample *= 2
    BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = sample })?.asImageBitmap()
}.getOrNull()

internal fun appLabel(context: Context, pkg: String): String = runCatching {
    val pm = context.packageManager
    pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
}.getOrDefault(pkg)

private fun dayOf(t: Long): Long = Calendar.getInstance().run {
    timeInMillis = t; get(Calendar.YEAR) * 1000L + get(Calendar.DAY_OF_YEAR)
}

private fun clock(context: Context, t: Long): String = DateFormat.getTimeFormat(context).format(Date(t))

private fun dayLabel(context: Context, t: Long): String = when {
    DateUtils.isToday(t) -> "Today"
    DateUtils.isToday(t + DateUtils.DAY_IN_MILLIS) -> "Yesterday"
    else -> DateFormat.getLongDateFormat(context).format(Date(t))
}

/** The inbox's short stamp: the clock today, the weekday this week, the date before that. */
private fun shortWhen(context: Context, t: Long): String {
    if (t <= 0) return ""
    val now = System.currentTimeMillis()
    return when {
        DateUtils.isToday(t) -> clock(context, t)
        now - t < 6 * DateUtils.DAY_IN_MILLIS -> DateFormat.format("EEE", t).toString()
        else -> DateFormat.format("d MMM", t).toString()
    }
}
