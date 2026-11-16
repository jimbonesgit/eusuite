package com.eumeter.eumessages

import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.format.DateFormat
import android.text.format.DateUtils
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.setContent
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.togetherWith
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.automirrored.outlined.ViewList
import androidx.compose.material.icons.outlined.Bookmark
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.NotificationsOff
import androidx.compose.material.icons.outlined.Schedule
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
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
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

/** "Go to what is unread": what a round's notification asks for. */
private const val ROUND = -2L

class MainActivity : ComponentActivity() {
    /** Notification access, re-read every time the app comes forward (the grant is given in system settings). */
    private val access = mutableStateOf(false)
    /** What another app shared in, until it is dealt with. */
    private val shared = mutableStateOf<Shared?>(null)
    /** The conversation a tapped notification asks for, until the screen has gone there. */
    private val goTo = mutableStateOf(-1L)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val store = Store.get(this)
        Notifier.attach(this)
        Look.load(this)
        Later.arm(this)
        setContent {
            val look by Look.state.collectAsState()
            // the clock and battery at the top follow the app's own dark or light, not the phone's
            val dark = isDark(look)
            LaunchedEffect(dark) {
                val style = if (dark) SystemBarStyle.dark(android.graphics.Color.TRANSPARENT) else SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT)
                enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
            }
            EuTheme(look) {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    App(store, access.value, ::askAccess, shared.value, { shared.value = it }, goTo.value) { goTo.value = -1 }
                }
            }
        }
        if (savedInstanceState == null) takeShare(intent)
    }

    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); takeShare(intent) }

    @Suppress("DEPRECATION")
    private fun takeShare(intent: Intent?) {
        intent?.getLongExtra(Notifier.EXTRA_CONV, -1)?.takeIf { it >= 0 }?.let { goTo.value = it; return }
        if (intent?.getBooleanExtra(Notifier.EXTRA_ROUND, false) == true) { goTo.value = ROUND; return }
        val uris: List<Uri> = when (intent?.action) {
            Intent.ACTION_SEND -> listOfNotNull(intent.getParcelableExtra(Intent.EXTRA_STREAM) as? Uri)
            Intent.ACTION_SEND_MULTIPLE -> intent.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM).orEmpty()
            else -> return
        }
        val text = intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()?.takeIf { it.isNotBlank() }
        // shared straight to one of eumessages' own conversation shortcuts: the words become that conversation's draft
        val target = Notifier.convOfShortcut(intent.getStringExtra(Intent.EXTRA_SHORTCUT_ID))
        if (target >= 0 && text != null && uris.isEmpty()) {
            val store = Store.get(this)
            lifecycleScope.launch {
                withContext(Dispatchers.IO) { store.conv(target)?.let { c -> store.setDraft(target, listOf(c.draft, text).filter { it.isNotBlank() }.joinToString("\n")) } }
                goTo.value = target
            }
            return
        }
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

// ── the app: home (list or grid) → thread, settings ─────────────────────────

/** Where the person is. Each screen is drawn from its own value, so one can fade out while the next comes in. */
private sealed interface Scr {
    data object Reading : Scr
    data class Import(val shared: Shared.Export) : Scr
    data class Pick(val shared: Shared.Text) : Scr
    data class Thread(val id: Long) : Scr
    data object Settings : Scr
    data object Compose : Scr
    data object Mirror : Scr
    data object Home : Scr
}

@Composable
private fun App(store: Store, access: Boolean, askAccess: () -> Unit, shared: Shared?, setShared: (Shared?) -> Unit, goTo: Long, wentThere: () -> Unit) {
    var thread by rememberSaveable { mutableStateOf(-1L) }
    var settings by rememberSaveable { mutableStateOf(false) }
    var composing by rememberSaveable { mutableStateOf(false) }
    var mirror by rememberSaveable { mutableStateOf(false) }
    var showUnread by remember { mutableStateOf(0) }
    LaunchedEffect(goTo) {
        if (goTo >= 0) { settings = false; composing = false; thread = goTo; wentThere() }
        else if (goTo == ROUND) { settings = false; composing = false; thread = -1; showUnread++; wentThere() }      // a round's notification: what is unread
    }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val look = LocalLook.current
    val holder = rememberSaveableStateHolder()
    Box(Modifier.fillMaxSize()) {
        // the person's picture behind everything, dimmed towards the theme's background so text stays readable
        if (look.wallpaperAt != 0L) {
            val wall by produceState<ImageBitmap?>(null, look.wallpaperAt) { value = withContext(Dispatchers.IO) { decode(Look.wallpaper(context), 2200) } }
            wall?.let {
                Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background.copy(alpha = look.wallpaperDim)))
            }
        }
        val scr: Scr = when {
            shared is Shared.Reading -> Scr.Reading
            shared is Shared.Export -> Scr.Import(shared)
            shared is Shared.Text -> Scr.Pick(shared)
            thread >= 0 -> Scr.Thread(thread)
            mirror -> Scr.Mirror
            settings -> Scr.Settings
            composing -> Scr.Compose
            else -> Scr.Home
        }
        val body: @Composable (Scr) -> Unit = { s ->
            // what a screen remembers (its filters, where it was scrolled) is kept while the person is elsewhere
            holder.SaveableStateProvider(when (s) { is Scr.Thread -> "thread${s.id}"; is Scr.Import -> "import"; is Scr.Pick -> "pick"; else -> s.toString() }) {
                when (s) {
                    Scr.Reading -> Quiet("Reading what was shared…", waiting = true)
                    is Scr.Import -> ImportScreen(store, s.shared) { id -> setShared(null); if (id != null) { settings = false; thread = id } }
                    is Scr.Pick -> Inbox(store, access, askAccess, { id ->
                        // the shared words join whatever was already being written there
                        scope.launch {
                            withContext(Dispatchers.IO) { store.setDraft(id, listOf(store.conv(id)?.draft.orEmpty(), s.shared.text).filter { it.isNotBlank() }.joinToString("\n")) }
                            setShared(null); thread = id
                        }
                    }, {}, picking = { setShared(null) })
                    is Scr.Thread -> Thread(store, s.id, { thread = it }) { thread = -1 }
                    Scr.Settings -> SettingsScreen(store, access, askAccess, { mirror = true }) { settings = false }
                    Scr.Mirror -> Mirror(store) { mirror = false }
                    Scr.Compose -> NewMessage(store, { composing = false; thread = it }) { composing = false }
                    Scr.Home -> Inbox(store, access, askAccess, { thread = it }, { settings = true }, compose = { composing = true }, showUnread = showUnread)
                }
            }
        }
        Box(Modifier.fillMaxSize().safeDrawingPadding()) {
            if (look.motion) AnimatedContent(
                scr, label = "screen",
                transitionSpec = {
                    // going in slides from the right, coming home from the left; a short way, mostly a fade
                    val from = if (targetState is Scr.Home) -1 else 1
                    (fadeIn(tween(200)) + slideInHorizontally(tween(240)) { from * it / 10 }) togetherWith fadeOut(tween(110))
                },
            ) { body(it) } else body(scr)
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
internal fun <T> loaded(store: Store, vararg keys: Any?, initial: T, read: () -> T): T {
    val v by store.version.collectAsState()
    val state by produceState(initial, v, *keys) { value = withContext(Dispatchers.IO) { read() } }
    return state
}

// ── home ────────────────────────────────────────────────────────────────────

@Composable
private fun Inbox(
    store: Store, access: Boolean, askAccess: () -> Unit, open: (Long) -> Unit, openSettings: () -> Unit,
    picking: (() -> Unit)? = null, compose: () -> Unit = {}, showUnread: Int = 0,
) {
    val context = LocalContext.current
    val look = LocalLook.current
    val scope = rememberCoroutineScope()
    var source by rememberSaveable { mutableStateOf<String?>(null) }
    var archived by rememberSaveable { mutableStateOf(false) }
    var unreadOnly by rememberSaveable { mutableStateOf(false) }
    var later by rememberSaveable { mutableStateOf(false) }
    var space by rememberSaveable { mutableStateOf<String?>(null) }
    var content by rememberSaveable { mutableStateOf<String?>(null) }
    var searching by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    LaunchedEffect(showUnread) { if (showUnread > 0) { unreadOnly = true; archived = false; later = false; space = null; source = null; content = null } }
    val spaces = loaded(store, initial = emptyList()) { store.spaces() }
    val allSources = loaded(store, initial = emptyList()) { store.sources() }
    val sources = allSources.filter { it.lastTime > 0 }
    // an app that lately posted a message with its name and content held back, and has shown nothing since
    val hiding = allSources.filter { it.included && it.hiddenAt > it.lastTime && System.currentTimeMillis() - it.hiddenAt < DateUtils.DAY_IN_MILLIS }
    val archivedCount = loaded(store, initial = -1) { store.archivedCount() }
    val unreadCount = loaded(store, initial = 0) { store.unreadCount() }
    val laterCount = loaded(store, initial = 0) { store.laterCount() }
    val carried = loaded(store, initial = emptyMap()) { store.contentCounts() }
    val held = loaded(store, initial = 0) { if (Later.holding(store)) store.held else 0 }
    val nextRound = loaded(store, initial = null as Long?) { if (Later.holding(store)) Later.nextRound(store.rounds, System.currentTimeMillis()) else null }
    val hits = loaded(store, source, query, archived, unreadOnly, space, later, initial = null as List<Hit>?) { store.conversations(source, query, archived, unreadOnly, space, later) }
    val filtered = source != null || archived || unreadOnly || later || space != null || content != null
    fun clear() { source = null; archived = false; unreadOnly = false; later = false; space = null; content = null }
    BackHandler(picking != null || searching || filtered) {
        when { picking != null && !searching -> picking(); searching -> { searching = false; query = "" }; else -> clear() }
    }
    if (archived && archivedCount == 0) archived = false
    if (unreadOnly && unreadCount == 0 && hits?.isEmpty() == true) unreadOnly = false
    if (later && laterCount == 0 && hits?.isEmpty() == true) later = false
    if (space != null && space !in spaces && hits?.isEmpty() == true) space = null
    val grid = look.home == 1 && picking == null && !filtered && !searching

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
                Text(
                    when { picking != null -> "Send to…"; archived -> "Archived"; later -> "To answer"; space != null -> space!!; else -> "eumessages" },
                    style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                IconButton(onClick = { searching = true }) { Icon(Icons.Outlined.Search, "Search") }
                if (picking != null) IconButton(onClick = picking) { Icon(Icons.Outlined.Close, "Cancel") }
                else {
                    IconButton(onClick = compose) { Icon(Icons.Outlined.Edit, "New message") }
                    IconButton(onClick = openSettings) { Icon(Icons.Outlined.Settings, "Settings") }
                }
            }
        }
        // a round in waiting: how many are held, and when they come
        if (held > 0 && nextRound != null && picking == null) Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("$held held for ${clock(context, nextRound)}", Modifier.weight(1f), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            TextButton(onClick = { scope.launch(Dispatchers.IO) { Later.bringRound(context, store) }; unreadOnly = true }) { Text("Open now") }
        }
        if (hits?.isNotEmpty() == true || filtered) Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 5.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically,
        ) {
            // the two homes: the list (newest first, always there) and the grid the person arranged
            if (picking == null) Row(Modifier.clip(RoundedCornerShape(50)).background(MaterialTheme.colorScheme.surfaceVariant)) {
                for ((i, icon) in listOf(Icons.AutoMirrored.Outlined.ViewList to "List", Icons.Outlined.GridView to "Grid").withIndex()) {
                    val on = look.home == i
                    Box(
                        Modifier.clip(RoundedCornerShape(50)).then(if (on) Modifier.background(accentBrush()) else Modifier)
                            .clickable { Look.set(context) { it.copy(home = i) }; clear() }.padding(horizontal = 11.dp, vertical = 6.dp),
                    ) { Icon(icon.first, icon.second, Modifier.size(19.dp), tint = if (on) onAccent() else MaterialTheme.colorScheme.onSurfaceVariant) }
                }
            }
            if (filtered) Chip("All", null, false) { clear() }
            if (unreadCount > 0 || unreadOnly) Chip("Unread $unreadCount", null, unreadOnly) { val v = !unreadOnly; clear(); unreadOnly = v }
            if (laterCount > 0 || later) Chip("To answer $laterCount", null, later) { val v = !later; clear(); later = v }
            for (sp in spaces) Chip(sp, null, space == sp) { val v = if (space == sp) null else sp; clear(); space = v }
            if (sources.size > 1) for (s in sources) Chip(appLabel(context, s.pkg), s.pkg, source == s.pkg) { val v = if (source == s.pkg) null else s.pkg; clear(); source = v }
            if (archivedCount > 0) Chip("Archived", null, archived) { val v = !archived; clear(); archived = v }
        }
        // by what messages carry: only the kinds there are any of
        val kinds = contentKinds.filter { (carried[it.first] ?: 0) > 0 || content == it.first }
        if (kinds.isNotEmpty() && picking == null && !searching) Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp).padding(bottom = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) { for ((k, label) in kinds) Chip(label, null, content == k, small = true) { val v = if (content == k) null else k; clear(); content = v } }
        when {
            content != null -> FoundList(store, content!!, open)
            grid -> GridHome(store, open) { sp -> space = sp }
            hits == null -> {}
            hits.isEmpty() && !access && picking == null -> Welcome(askAccess)
            hits.isEmpty() && (hiding.isEmpty() || picking != null || query.isNotBlank()) -> Quiet(if (query.isNotBlank() || filtered) "Nothing here." else "Messages appear here as they arrive.", waiting = query.isBlank() && !filtered)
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
internal fun Chip(label: String, pkg: String?, on: Boolean, small: Boolean = false, onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    Row(
        Modifier.clip(RoundedCornerShape(50)).background(if (on) c.primary.copy(alpha = 0.20f) else c.surfaceVariant.copy(alpha = if (small) 0.6f else 1f))
            .then(if (on) Modifier.border(1.dp, accentBrush(), RoundedCornerShape(50)) else Modifier)
            .clickable(onClick = onClick).padding(horizontal = if (small) 10.dp else 12.dp, vertical = if (small) 4.dp else 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (pkg != null) { AppIcon(pkg, 18); Spacer(Modifier.width(6.dp)) }
        Text(label, style = if (small) MaterialTheme.typography.labelMedium else MaterialTheme.typography.labelLarge, color = if (small && !on) c.onSurfaceVariant else c.onSurface)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ConvRow(store: Store, h: Hit, showSource: Boolean, onOpen: () -> Unit) {
    val c = h.conv
    val context = LocalContext.current
    val look = LocalLook.current
    var menu by remember { mutableStateOf(false) }
    val unread = c.unread > 0
    val colors = MaterialTheme.colorScheme
    val own = parseColor(c.color)
    Box {
        Row(
            Modifier.fillMaxWidth().combinedClickable(onClick = onOpen, onLongClick = { menu = true }).padding(horizontal = 16.dp, vertical = if (look.compact) 5.dp else 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // a conversation with a colour of its own wears it as a ring round its face
            Box(if (own != null) Modifier.border(2.dp, own, CircleShape).padding(3.dp) else Modifier) { Face(store, c, if (look.compact) 38 else 46, badge = showSource) }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        c.title, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false),
                        style = MaterialTheme.typography.titleMedium, fontWeight = if (unread) FontWeight.Bold else FontWeight.Normal,
                    )
                    if (c.pinned) { Spacer(Modifier.width(6.dp)); Icon(Icons.Outlined.PushPin, "Pinned", Modifier.size(14.dp), tint = colors.onSurfaceVariant) }
                    if (c.quiet) { Spacer(Modifier.width(6.dp)); Icon(Icons.Outlined.NotificationsOff, "Quiet", Modifier.size(14.dp), tint = colors.onSurfaceVariant) }
                }
                when {
                    h.snippet != null -> Text(h.snippet.replace('\n', ' '), maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
                    c.remindAt > 0 -> Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Outlined.Schedule, null, Modifier.size(14.dp), tint = colors.primary); Spacer(Modifier.width(4.dp))
                        Text(listOf(momentLabel(context, c.remindAt), c.remindNote).filter { it.isNotBlank() }.joinToString(" · "), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium, color = colors.primary)
                    }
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
                Text(shortWhen(context, c.lastTime), style = MaterialTheme.typography.labelMedium, color = if (unread) colors.primary else colors.onSurfaceVariant)
                if (unread) {
                    Spacer(Modifier.height(4.dp))
                    Box(Modifier.clip(CircleShape).background(accentBrush()).padding(horizontal = 7.dp, vertical = 1.dp)) {
                        Text(c.unread.toString(), style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = onAccent())
                    }
                }
            }
        }
        ConvMenu(store, c, menu, { menu = false })
    }
}

/** What can be done with a conversation — the same list from the inbox row and from inside the thread. */
@Composable
private fun ConvMenu(store: Store, c: Conv, expanded: Boolean, dismiss: () -> Unit, onGone: () -> Unit = {}, person: Boolean = false) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var askDelete by remember { mutableStateOf(false) }
    var grouping by remember { mutableStateOf(false) }
    var details by remember { mutableStateOf<String?>(null) }
    var more by remember { mutableStateOf(false) }
    var laterOpen by remember { mutableStateOf(false) }
    var colouring by remember { mutableStateOf(false) }
    var notifying by remember { mutableStateOf(false) }
    val tile by produceState<Tile?>(null, expanded, c.id) { if (expanded) value = withContext(Dispatchers.IO) { store.tiles().firstOrNull { it.kind == "conv" && it.ref == c.id.toString() } } }
    LaunchedEffect(expanded) { if (!expanded) more = false }
    fun io(block: () -> Unit) { dismiss(); scope.launch(Dispatchers.IO) { block() } }
    val contactActions by produceState(emptyList<ContactAction>(), expanded, c.addr) {
        if (expanded && person && !c.group) value = withContext(Dispatchers.IO) { Contacts.actions(context, c.addr) }
    }
    DropdownMenu(expanded = expanded, onDismissRequest = dismiss) {
        DropdownMenuItem({ Text(if (c.pinned) "Unpin" else "Pin to top") }, { io { store.setPinned(c.id, !c.pinned) } })
        DropdownMenuItem({ Text(if (c.unread > 0) "Mark read" else "Mark unread") }, { io { if (c.unread > 0) store.markRead(c.id) else store.markUnread(c.id) }; if (c.unread == 0) onGone() })
        DropdownMenuItem({ Text(if (c.remindAt > 0) "To answer ${momentLabel(context, c.remindAt)}" else "Answer later…") }, { dismiss(); laterOpen = true })
        if (!more) {
            DropdownMenuItem({ Text(if (c.archived) "Unarchive" else "Archive") }, { io { store.setArchived(c.id, !c.archived) }; if (!c.archived) onGone() })
            // the plain things above; everything else behind one More
            DropdownMenuItem({ Text("More…") }, { more = true })
        }
        if (more && InboxService.canMarkReadThere(c.pkg, c.key)) DropdownMenuItem({ Text("Mark read in ${appLabel(context, c.pkg)}") }, {
            InboxService.markReadThere(context, c.pkg, c.key); io { store.markRead(c.id) }
        })
        if (more) {
            DropdownMenuItem({ Text(when (c.notify) { 1 -> "Notifications: quiet"; 2 -> "Notifications: always through"; else -> "Notifications…" }) }, { dismiss(); notifying = true })
            DropdownMenuItem({ Text("Colour…") }, { dismiss(); colouring = true })
            DropdownMenuItem({ Text(if (tile != null) "Take off the grid" else "Put on the grid") }, { val t = tile; io { if (t != null) store.removeTile(t.id) else store.addTile("conv", c.id.toString()) } })
        }
        if (more && person && c.addr.isNotEmpty() && !c.group) {
            if ('@' !in c.addr) DropdownMenuItem({ Text("Call ${c.addr}") }, { dismiss(); dial(context, c.addr) })
            DropdownMenuItem({ Text("Add to contacts") }, { dismiss(); addToContacts(context, c.title, c.addr) })
        }
        if (more) DropdownMenuItem({ Text(if (c.space.isEmpty()) "Group under…" else "Grouped under ${c.space}") }, { dismiss(); grouping = true })
        // what WhatsApp and Signal hang on this person's contact: their chat in the other app, a voice call, a video call
        if (more) for (a in contactActions) if (!(a.chat && a.pkg == c.pkg)) DropdownMenuItem({ Text(a.label) }, { dismiss(); runCatching { context.startActivity(a.intent) } })
        if (more && person) DropdownMenuItem({ Text("Details") }, {
            dismiss()
            scope.launch {
                details = withContext(Dispatchers.IO) {
                    val sc = if (c.key.startsWith("t:")) null else Launcher.shortcuts(context, c.pkg).firstOrNull { it.id == c.key }
                    store.raw(c.id) + (sc?.let { "shortcut label: ${it.label}\nshortcut long label: ${it.longLabel}\nshortcut categories: ${it.categories}\n" } ?: "")
                }
            }
        })
        if (more) DropdownMenuItem({ Text(if (c.archived) "Unarchive" else "Archive") }, { io { store.setArchived(c.id, !c.archived) }; if (!c.archived) onGone() })
        if (more) DropdownMenuItem({ Text("Delete") }, { dismiss(); askDelete = true })
    }
    if (grouping) GroupDialog(store, c) { grouping = false }
    if (laterOpen) LaterDialog(store, c) { laterOpen = false }
    if (colouring) ColourDialog(store, c) { colouring = false }
    if (notifying) AlertDialog(
        onDismissRequest = { notifying = false },
        title = { Text("Notifications") },
        text = {
            Column {
                for ((state, label, what) in listOf(
                    Triple(0, "As usual", "Notified like everything else: at once, or at the next round if you keep rounds."),
                    Triple(2, "Always through", "Notified at once, even between rounds."),
                    Triple(1, "Quiet", "Its messages arrive and wait in the inbox. Nothing is raised: no notification, no unread count."),
                )) Column(Modifier.fillMaxWidth().clickable { notifying = false; scope.launch(Dispatchers.IO) { store.setNotify(c.id, state) } }.padding(vertical = 9.dp)) {
                    Text(label, style = MaterialTheme.typography.bodyLarge, fontWeight = if (c.notify == state) FontWeight.Bold else FontWeight.Normal, color = if (c.notify == state) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
                    Text(what, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        },
        confirmButton = { TextButton({ notifying = false }) { Text("Close") } },
    )
    details?.let { raw ->
        AlertDialog(
            onDismissRequest = { details = null },
            title = { Text("What ${appLabel(context, c.pkg)} sent") },
            text = {
                // how the app described this conversation in its latest notification; all of it can be selected and copied
                SelectionContainer {
                    Text(
                        (if (c.addr.isNotEmpty()) "address: ${c.addr}\n" else "") + raw.ifBlank { "Nothing kept yet: this fills in with the conversation's next notification." },
                        Modifier.verticalScroll(rememberScrollState()), style = MaterialTheme.typography.bodyMedium,
                    )
                }
            },
            confirmButton = { TextButton({ details = null }) { Text("Close") } },
        )
    }
    if (askDelete) AlertDialog(
        onDismissRequest = { askDelete = false },
        title = { Text("Delete this conversation?") },
        text = { Text("Removes what eumessages kept of “${c.title}”. Nothing changes in ${appLabel(context, c.pkg)}.") },
        confirmButton = { TextButton({ askDelete = false; onGone(); scope.launch(Dispatchers.IO) { store.deleteConv(c.id) } }) { Text("Delete") } },
        dismissButton = { TextButton({ askDelete = false }) { Text("Cancel") } },
    )
}

/**
 * Filing a conversation under a group of the person's own naming — a
 * community's groups together, "family", "work". The inbox then offers the
 * group as a chip. (No app says in its notification which community a group
 * belongs to, as far as could be found, so the person says it once.)
 */
@Composable
private fun GroupDialog(store: Store, c: Conv, close: () -> Unit) {
    val scope = rememberCoroutineScope()
    val spaces = loaded(store, initial = emptyList()) { store.spaces() }
    var name by remember { mutableStateOf("") }
    fun put(space: String) { close(); scope.launch(Dispatchers.IO) { store.setSpace(c.id, space) } }
    AlertDialog(
        onDismissRequest = close,
        title = { Text("Group under") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                for (sp in spaces) Row(Modifier.fillMaxWidth().clickable { put(sp) }.padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(sp, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, fontWeight = if (sp == c.space) FontWeight.Bold else FontWeight.Normal)
                }
                OutlinedTextField(name, { name = it }, singleLine = true, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth().padding(top = 6.dp), placeholder = { Text("A new group's name") })
            }
        },
        confirmButton = { TextButton(enabled = name.isNotBlank(), onClick = { put(name) }) { Text("Add") } },
        dismissButton = { if (c.space.isNotEmpty()) TextButton({ put("") }) { Text("Take out of ${c.space}") } else TextButton(close) { Text("Cancel") } },
    )
}

@Composable
private fun Welcome(askAccess: () -> Unit) {
    Column(Modifier.fillMaxSize().padding(28.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        EuMark(96.dp, typing = true)
        Spacer(Modifier.height(20.dp))
        Text("All your messages, one place", style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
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

private val linkPattern = Regex("""(https?://\S+|www\.\S+)""")

/** The message's words with any web addresses in them made tappable. */
private fun linked(text: String, color: Color): AnnotatedString = buildAnnotatedString {
    append(text)
    for (m in linkPattern.findAll(text)) {
        val url = m.value.trimEnd('.', ',', ')', '!', '?', ';', ':')
        addLink(
            LinkAnnotation.Url(if (url.startsWith("www.")) "https://$url" else url, TextLinkStyles(SpanStyle(color = color, textDecoration = TextDecoration.Underline))),
            m.range.first, m.range.first + url.length,
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Thread(store: Store, id: Long, openOther: (Long) -> Unit, back: () -> Unit) {
    BackHandler(onBack = back)
    val conv = loaded(store, id, initial = null as Conv?) { store.conv(id) } ?: return
    // the conversation in its own colour, if it has one — as a room is in eumeter
    Tinted(conv.color.ifEmpty { null }) { ThreadBody(store, conv, openOther, back) }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ThreadBody(store: Store, conv: Conv, openOther: (Long) -> Unit, back: () -> Unit) {
    val id = conv.id
    val context = LocalContext.current
    val look = LocalLook.current
    val scope = rememberCoroutineScope()
    val version by store.version.collectAsState()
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
    val pending = loaded(store, id, initial = emptyList()) { store.pending(id) }
    val elsewhere = loaded(store, id, initial = emptyList()) { store.conv(id)?.let { store.samePerson(it) }.orEmpty() }
    // Being looked at IS being read HERE. In the app it came from it stays unread — the other side is told
    // nothing — unless the person presses "mark read there" or has chosen that as the rule.
    DisposableEffect(id) { store.openConv = id; Notifier.cancel(context, id); onDispose { store.openConv = -1 } }
    LaunchedEffect(id, conv.unread) {
        if (conv.unread > 0) {
            if (store.markReadThere) InboxService.markReadThere(context, conv.pkg, conv.key)
            withContext(Dispatchers.IO) { store.markRead(id) }
        }
    }
    val app = remember(conv.pkg) { appLabel(context, conv.pkg) }
    val canReply = remember(version, conv.key) { InboxService.canReply(conv.pkg, conv.key) }
    val unreadThere = remember(version, conv.key) { InboxService.canMarkReadThere(conv.pkg, conv.key) }
    val suggestions = remember(version, conv.key) { InboxService.suggestions(conv.pkg, conv.key) }
    var draft by rememberSaveable(id) { mutableStateOf(conv.draft) }
    var failed by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    var sendMenu by remember { mutableStateOf(false) }
    var shown by remember { mutableStateOf<File?>(null) }
    var picked by remember { mutableStateOf(-1L) }
    var laterOpen by remember { mutableStateOf(false) }
    // Typed text is kept as it is typed (quietly), and the inbox is told when the thread is left.
    LaunchedEffect(draft) { delay(400); withContext(Dispatchers.IO) { store.setDraft(id, draft) } }
    val latestDraft by rememberUpdatedState(draft)
    DisposableEffect(id) { onDispose { runCatching { store.setDraft(id, latestDraft) }; store.bump() } }
    // a clock that ticks only while something is counting down
    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(pending.any { !it.waiting && it.due - System.currentTimeMillis() < 90_000 }) {
        while (pending.any { !it.waiting && it.due - System.currentTimeMillis() < 90_000 }) { now = System.currentTimeMillis(); delay(500) }
    }

    fun goNow(text: String) {
        if (InboxService.reply(context, conv.pkg, conv.key, text)) {
            draft = ""; failed = false
            scope.launch(Dispatchers.IO) { store.addOutgoing(id, text, System.currentTimeMillis()) }
        } else { failed = true; store.bump() }
    }
    fun goAt(text: String, due: Long) {
        draft = ""; failed = false
        scope.launch(Dispatchers.IO) { store.addPending(id, text, due); Later.arm(context) }
    }
    fun send(text: String) { if (look.holdSeconds > 0) goAt(text, System.currentTimeMillis() + look.holdSeconds * 1000L) else goNow(text) }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = back) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Back") }
            Face(store, conv, 38, badge = true)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(conv.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(listOf(app, conv.context).filter { it.isNotBlank() }.joinToString(" · "), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            IconButton(onClick = { InboxService.open(context, conv.pkg, conv.key) }) { Icon(Icons.AutoMirrored.Outlined.OpenInNew, "Open in $app") }
            Box {
                IconButton(onClick = { menu = true }) { Icon(Icons.Outlined.MoreVert, "More") }
                ConvMenu(store, conv, menu, { menu = false }, onGone = back, person = true)
            }
        }
        // the same person, reached through other apps: one tap across
        if (elsewhere.isNotEmpty()) Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Also in", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            for (o in elsewhere) Chip(appLabel(context, o.pkg), o.pkg, false) { openOther(o.id) }
        }
        // read here, not there: said plainly, with the one button that changes it
        if (unreadThere) Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Still unread in $app: reading here tells nobody.", Modifier.weight(1f), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            TextButton(onClick = { InboxService.markReadThere(context, conv.pkg, conv.key); store.bump() }) { Text("Mark read there") }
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
                    is Line.Bubble -> BubbleRow(store, l, picked == l.m.id, { picked = if (picked == l.m.id) -1 else l.m.id }) { shown = it }
                }
            }
        }
        // written and waiting: for its time, or for the seconds in which it can still be taken back
        for (p in pending) Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 2.dp), horizontalAlignment = Alignment.End) {
            Text(
                p.text, Modifier.widthIn(max = 320.dp).clip(RoundedCornerShape(18.dp)).border(1.dp, accentBrush(), RoundedCornerShape(18.dp)).padding(horizontal = 12.dp, vertical = 7.dp),
                style = MaterialTheme.typography.bodyLarge, maxLines = 4, overflow = TextOverflow.Ellipsis,
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                val left = ((p.due - now) / 1000).coerceAtLeast(0)
                Text(
                    when { p.waiting -> "Its time came, and it could not go from here"; left < 90 -> "Goes in $left s"; else -> "Goes ${momentLabel(context, p.due)}" },
                    style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (p.waiting) TextButton(onClick = { if (InboxService.handOff(context, conv.pkg, conv.key, p.text)) scope.launch(Dispatchers.IO) { store.removePending(p.id) } }) { Text("Send in $app") }
                else if (left >= 90) TextButton(onClick = { scope.launch(Dispatchers.IO) { store.removePending(p.id); Later.arm(context) }; goNow(p.text) }) { Text("Send now") }
                TextButton(onClick = {
                    // taken back: the words return to the composer if it is empty, and are never lost otherwise
                    if (draft.isBlank()) draft = p.text
                    scope.launch(Dispatchers.IO) { store.removePending(p.id); Later.arm(context) }
                }) { Text(if (!p.waiting && left < 90) "Undo" else "Take back") }
            }
        }
        if (conv.remindAt > 0) Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.Schedule, null, Modifier.size(15.dp), tint = MaterialTheme.colorScheme.primary); Spacer(Modifier.width(6.dp))
            Text(
                listOf("To answer " + momentLabel(context, conv.remindAt), conv.remindNote).filter { it.isNotBlank() }.joinToString(": "),
                Modifier.weight(1f).clickable { laterOpen = true }, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary,
            )
            TextButton(onClick = { scope.launch(Dispatchers.IO) { store.setRemind(id, 0); Later.arm(context) } }) { Text("Dealt with") }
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
            Box {
                Box(
                    Modifier.padding(bottom = 4.dp).size(48.dp).clip(CircleShape)
                        .then(if (ready) Modifier.background(accentBrush()) else Modifier.background(MaterialTheme.colorScheme.surfaceVariant))
                        .combinedClickable(
                            enabled = ready || !canReply,
                            onClick = {
                                if (canReply) send(draft.trim())
                                else if (InboxService.handOff(context, conv.pkg, conv.key, draft.trim())) draft = ""
                            },
                            onLongClick = { if (ready) sendMenu = true },      // held: choose when it goes
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        if (canReply) Icons.AutoMirrored.Outlined.Send else Icons.AutoMirrored.Outlined.OpenInNew, if (canReply) "Send (hold to send later)" else "Send in $app",
                        tint = if (ready) onAccent() else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                DropdownMenu(expanded = sendMenu, onDismissRequest = { sendMenu = false }) {
                    Text("Send later", Modifier.padding(horizontal = 12.dp, vertical = 6.dp), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    for ((label, t) in laterMoments()) DropdownMenuItem({ Text("$label · ${momentLabel(context, t)}") }, { sendMenu = false; goAt(draft.trim(), t) })
                    DropdownMenuItem({ Text("Pick a time…") }, { sendMenu = false; val text = draft.trim(); pickTime(context) { t -> goAt(text, t) } })
                }
            }
        }
        if (canReply) Spacer(Modifier.height(8.dp)) else Text(
            "Opens $app on this chat with your words ready to send. Sending from here returns with the next message.",
            Modifier.padding(start = 16.dp, end = 16.dp, top = 2.dp, bottom = 6.dp),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    shown?.let { f -> PictureView(f) { shown = null } }
    if (laterOpen) LaterDialog(store, conv) { laterOpen = false }
}

@Composable
private fun BubbleRow(store: Store, l: Line.Bubble, picked: Boolean, pick: () -> Unit, show: (File) -> Unit) {
    val m = l.m
    val c = MaterialTheme.colorScheme
    val look = LocalLook.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val plain = look.bubbles == 2
    val big = if (look.bubbles == 1) 9.dp else 18.dp; val small = if (look.bubbles == 1) 3.dp else 5.dp
    // a run from one sender reads as one block: the corners between its bubbles are tight
    val shape = if (m.out) RoundedCornerShape(big, if (l.first) big else small, if (l.last) big else small, big)
    else RoundedCornerShape(if (l.first) big else small, big, big, if (l.last) big else small)
    Column(Modifier.fillMaxWidth().padding(top = if (l.first) (if (look.compact) 4.dp else 6.dp) else 2.dp), horizontalAlignment = if (m.out) Alignment.End else Alignment.Start) {
        if (l.showSender) Text(m.sender, Modifier.padding(start = if (plain) 2.dp else 12.dp, bottom = 2.dp), style = MaterialTheme.typography.labelMedium, color = c.secondary)
        Column(
            Modifier.widthIn(max = 320.dp).clip(shape)
                .then(if (plain) Modifier else Modifier.background(if (m.out) c.primary.copy(alpha = 0.24f) else c.surfaceVariant))
                .clickable(onClick = pick)
                .padding(horizontal = if (plain) 2.dp else 12.dp, vertical = if (look.compact) 4.dp else 7.dp),
        ) {
            val file = m.media?.let { File(store.mediaDir, it) }
            if (file != null) {
                val bmp by produceState<ImageBitmap?>(null, file) { value = withContext(Dispatchers.IO) { decode(file, 1024) } }
                bmp?.let {
                    Image(it, "Picture", Modifier.padding(bottom = 4.dp).widthIn(max = 296.dp).heightIn(max = 360.dp).clip(RoundedCornerShape(10.dp)).clickable { show(file) }, contentScale = ContentScale.Fit)
                }
            }
            // all shown text is selectable; web addresses in it open
            if (file == null || m.text != "[picture]") SelectionContainer {
                Text(linked(m.text, c.primary), style = MaterialTheme.typography.bodyLarge, color = if (plain && m.out) c.primary else c.onSurface)
            }
            if (l.last || m.star) Row(Modifier.align(Alignment.End), verticalAlignment = Alignment.CenterVertically) {
                if (m.star) { Icon(Icons.Outlined.Bookmark, "Kept", Modifier.size(12.dp), tint = c.primary); Spacer(Modifier.width(4.dp)) }
                if (l.last) Text(clock(context, m.time), style = MaterialTheme.typography.labelSmall, color = c.onSurfaceVariant)
            }
        }
        // a tapped message offers what can be done with it
        if (picked) Row(Modifier.padding(horizontal = 4.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            TextButton(onClick = { pick(); scope.launch(Dispatchers.IO) { store.setStar(m.id, !m.star) } }) { Text(if (m.star) "Unkeep" else "Keep") }
            TextButton(onClick = {
                pick()
                context.getSystemService(android.content.ClipboardManager::class.java)?.setPrimaryClip(android.content.ClipData.newPlainText("message", m.text))
            }) { Text("Copy") }
            TextButton(onClick = {
                pick()
                runCatching { context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, m.text), null)) }
            }) { Text("Share") }
        }
    }
}

@Composable
internal fun PictureView(file: File, close: () -> Unit) {
    Dialog(onDismissRequest = close, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        val bmp by produceState<ImageBitmap?>(null, file) { value = withContext(Dispatchers.IO) { decode(file, 2560) } }
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.92f)).clickable(onClick = close), contentAlignment = Alignment.Center) {
            bmp?.let { Image(it, "Picture", Modifier.fillMaxSize().padding(8.dp), contentScale = ContentScale.Fit) }
        }
    }
}

// ── settings ────────────────────────────────────────────────────────────────

@Composable
private fun SettingsScreen(store: Store, access: Boolean, askAccess: () -> Unit, openMirror: () -> Unit, back: () -> Unit) {
    BackHandler(onBack = back)
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val sources = loaded(store, initial = emptyList()) { store.sources() }
    val readThere = loaded(store, initial = false) { store.markReadThere }
    val deliver = loaded(store, initial = false) { store.deliver }
    val takeOver = loaded(store, initial = false) { store.takeOver }
    val rounds = loaded(store, initial = "") { store.rounds }
    var contactsOn by remember { mutableStateOf(Contacts.allowed(context)) }
    val askContacts = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { contactsOn = it }
    val homeApp by produceState(false) { value = withContext(Dispatchers.IO) { Launcher.available(context) } }
    val askNotify = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok -> if (ok) store.deliver = true }
    var askWipe by remember { mutableStateOf(false) }
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    var importing by remember { mutableStateOf(false) }
    var imported by remember { mutableStateOf<String?>(null) }
    val pickSignal = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        importing = true; imported = null
        scope.launch {
            val r = withContext(Dispatchers.IO) {
                runCatching { context.contentResolver.openInputStream(uri)?.use { SignalExport.import(it, store, SIGNAL) } }.getOrNull()
            }
            importing = false
            imported = if (r == null || r.conversations == 0) "Nothing readable was found in that file."
            else "Brought in ${r.messages} new messages across ${r.conversations} conversations."
        }
    }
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
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("eumessages delivers the notifications", style = MaterialTheme.typography.titleMedium)
                        Text("Each new message gets one notification from eumessages. A tap opens it here; its Reply goes out through the app the message came from.", style = MaterialTheme.typography.bodySmall, color = muted)
                    }
                    Spacer(Modifier.width(12.dp))
                    Switch(checked = deliver, onCheckedChange = { on ->
                        if (!on) store.deliver = false
                        else if (Build.VERSION.SDK_INT >= 33 && !Notifier.allowed(context)) askNotify.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                        else store.deliver = true
                    })
                }
                if (deliver) {
                    Spacer(Modifier.height(12.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Take the apps' own notifications down", style = MaterialTheme.typography.titleMedium)
                            Text("So a message ends up showing once, from eumessages. The app's own notification stands for a few seconds first, with its sound; “Notifications” beside each app below opens its own setting, where it can be made silent.", style = MaterialTheme.typography.bodySmall, color = muted)
                        }
                        Spacer(Modifier.width(12.dp))
                        Switch(checked = takeOver, onCheckedChange = { store.takeOver = it })
                    }
                }
                Spacer(Modifier.height(20.dp))
            }
            item {
                Text("Mirror", style = MaterialTheme.typography.titleMedium)
                Text("When messages reach you, and through which apps: counted here, from what arrived here.", style = MaterialTheme.typography.bodySmall, color = muted)
                TextButton(onClick = openMirror, contentPadding = PaddingValues(0.dp)) { Text("Open the mirror") }
                Spacer(Modifier.height(16.dp))
                RoundsSettings(store, rounds, deliver)
                Spacer(Modifier.height(20.dp))
                SendingSettings()
                Spacer(Modifier.height(20.dp))
                AppearanceSettings()
                Spacer(Modifier.height(20.dp))
            }
            item { ComputerSettings(store) }
            item {
                Text("Contacts", style = MaterialTheme.typography.titleMedium)
                Text(
                    if (contactsOn) "On. People can be found by name when starting a message, a person's chat or a voice or video call opens in WhatsApp or Signal from the conversation's menu, and the same person is linked across apps."
                    else "Off. With it, people can be found by name, calls and chats open in WhatsApp or Signal from a conversation's menu, and the same person is linked across apps.",
                    style = MaterialTheme.typography.bodySmall, color = muted,
                )
                if (!contactsOn) TextButton(onClick = { askContacts.launch(android.Manifest.permission.READ_CONTACTS) }, contentPadding = PaddingValues(0.dp)) { Text("Allow contacts") }
                if (homeApp) {
                    Spacer(Modifier.height(16.dp))
                    Text("eumeter is the home app", style = MaterialTheme.typography.titleMedium)
                    Text("So a conversation opens on its exact chat at any time, and New message lists each app's chats.", style = MaterialTheme.typography.bodySmall, color = muted)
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
                    if (deliver) TextButton(onClick = {
                        runCatching { context.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, s.pkg)) }
                    }) { Text("Notifications") }
                    Switch(checked = s.included, onCheckedChange = { on -> scope.launch(Dispatchers.IO) { store.setIncluded(s.pkg, on) } })
                }
            }
            item {
                Spacer(Modifier.height(20.dp))
                Text("Earlier messages", style = MaterialTheme.typography.titleMedium)
                Text(
                    "Each app can hand over its own history, and eumessages reads the file it writes.\n" +
                        "WhatsApp, one chat at a time: in the chat, ⋮ › More › Export chat, and share it to eumessages.\n" +
                        "Signal, one chat: export the chat and share its file here the same way. " +
                        "Signal, everything: Settings › Chats › Export chat history, then choose the main.jsonl file it wrote.",
                    style = MaterialTheme.typography.bodySmall, color = muted,
                )
                TextButton(enabled = !importing, onClick = { pickSignal.launch(arrayOf("*/*")) }, contentPadding = PaddingValues(0.dp)) {
                    Text(if (importing) "Reading Signal's export…" else "Choose Signal's main.jsonl")
                }
                imported?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = muted) }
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
internal fun Face(store: Store, c: Conv, sizeDp: Int, badge: Boolean) {
    val file = store.avatarFile(c.id)
    val stamp = file.lastModified()
    val bmp by produceState<ImageBitmap?>(null, c.id, stamp) { value = if (stamp > 0) withContext(Dispatchers.IO) { decode(file, 200) } else null }
    Box(Modifier.size(sizeDp.dp)) {
        val face = bmp
        if (face != null) Image(face, null, Modifier.fillMaxSize().clip(CircleShape), contentScale = ContentScale.Crop)
        else Box(Modifier.fillMaxSize().clip(CircleShape).background(MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)), contentAlignment = Alignment.Center) {
            Text(c.title.trim().take(1).uppercase(), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
        }
        if (badge) Box(Modifier.align(Alignment.BottomEnd).size((sizeDp * 0.42f).dp).clip(CircleShape).background(MaterialTheme.colorScheme.background).padding(1.5.dp)) {
            AppIcon(c.pkg, 0, Modifier.fillMaxSize())
        }
    }
}

@Composable
internal fun AppIcon(pkg: String, sizeDp: Int, modifier: Modifier = Modifier.size(sizeDp.dp)) {
    val context = LocalContext.current
    val bmp = remember(pkg) { runCatching { context.packageManager.getApplicationIcon(pkg).toBitmap(96, 96).asImageBitmap() }.getOrNull() }
    if (bmp != null) Image(bmp, null, modifier)
    else Box(modifier.clip(CircleShape).background(MaterialTheme.colorScheme.surfaceVariant))
}

/** Decodes a kept picture no larger than it will be shown. */
internal fun decode(file: File, maxSide: Int): ImageBitmap? = runCatching {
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

internal fun clock(context: Context, t: Long): String = DateFormat.getTimeFormat(context).format(Date(t))

private fun dayLabel(context: Context, t: Long): String = when {
    DateUtils.isToday(t) -> "Today"
    DateUtils.isToday(t + DateUtils.DAY_IN_MILLIS) -> "Yesterday"
    else -> DateFormat.getLongDateFormat(context).format(Date(t))
}

/** The inbox's short stamp: the clock today, the weekday this week, the date before that. */
internal fun shortWhen(context: Context, t: Long): String {
    if (t <= 0) return ""
    val now = System.currentTimeMillis()
    return when {
        DateUtils.isToday(t) -> clock(context, t)
        now - t < 6 * DateUtils.DAY_IN_MILLIS -> DateFormat.format("EEE", t).toString()
        else -> DateFormat.format("d MMM", t).toString()
    }
}

/**
 * Settings › Computer: the link with eumessages on the person's computer
 * (Link.kt). One switch; the computer is chosen from those the phone is
 * already paired with, and the permission is asked for only here.
 */
@Composable
private fun ComputerSettings(store: Store) {
    val context = LocalContext.current
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val v by store.version.collectAsState()
    val on = remember(v) { store.link }
    val peer = remember(v) { store.linkPeer }
    val state by Link.state.collectAsState()
    var allowed by remember { mutableStateOf(Link.allowed(context)) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        allowed = ok
        if (ok) { store.link = true; Link.start(context) }
    }
    Text("Computer", style = MaterialTheme.typography.titleMedium)
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(
            "Link with eumessages on your computer, over Bluetooth. Messages show there, and what you write there is sent from this phone.",
            Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = muted,
        )
        Spacer(Modifier.width(12.dp))
        Switch(checked = on, onCheckedChange = { want ->
            if (!want) { store.link = false; Link.stop() }
            else if (allowed) { store.link = true; Link.start(context) }
            else if (android.os.Build.VERSION.SDK_INT >= 31) ask.launch(android.Manifest.permission.BLUETOOTH_CONNECT)
        })
    }
    if (on) {
        val computers = remember(v, allowed) { Link.paired(context) }
        if (computers.isEmpty()) Text("Pair this phone with the computer in the phone's Bluetooth settings first.", style = MaterialTheme.typography.bodySmall, color = muted)
        else Row(Modifier.horizontalScroll(rememberScrollState()).padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for ((addr, name) in computers) Chip(name, null, addr == peer, small = true) {
                if (addr == peer) { store.linkPeer = ""; Link.stop() } else { store.linkPeerName = name; store.linkPeer = addr; Link.start(context) }
            }
        }
        if (state.isNotBlank() && peer.isNotBlank()) SelectionContainer { Text(state, Modifier.padding(top = 6.dp), style = MaterialTheme.typography.bodySmall, color = muted) }
    }
    Spacer(Modifier.height(20.dp))
}
