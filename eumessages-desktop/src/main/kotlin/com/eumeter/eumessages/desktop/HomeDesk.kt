package com.eumeter.eumessages.desktop

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.eumeter.eumessages.ByApp
import com.eumeter.eumessages.GridDoors
import com.eumeter.eumessages.GridHomeState
import com.eumeter.eumessages.HomeLook
import com.eumeter.eumessages.Kinds
import com.eumeter.eumessages.PeopleGrid
import com.eumeter.eumessages.Person
import com.eumeter.eumessages.Placed
import com.eumeter.eumessages.ReactionList
import com.eumeter.eumessages.SentList
import com.eumeter.look.EuIconAction
import com.eumeter.look.EuLabel
import com.eumeter.look.EuMouseTooltip
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Optional
import java.util.concurrent.ConcurrentHashMap
import com.eumeter.look.EuShapes

/*
 * THE COMPUTER'S SIDE OF THE HOME'S THREE VIEWS (the shared HomeParts, PeopleGrid, ByApp, Kinds): what an app's icon is
 * here, what can be done with a program's messages, and the program itself held beside the list.
 */

// ── an app's icon ───────────────────────────────────────────────────────────

/** A program's own icon on this computer, from its launcher entry; a web messenger without a program has its browser's none, so its initial stands. */
internal object ProgramIcons {
    private val found = ConcurrentHashMap<String, Optional<String>>()

    private val data get() = listOf(System.getenv("XDG_DATA_HOME")?.takeIf { it.isNotBlank() } ?: (System.getProperty("user.home") + "/.local/share")) +
        (System.getenv("XDG_DATA_DIRS")?.takeIf { it.isNotBlank() } ?: "/usr/local/share:/usr/share").split(':') + "/var/lib/snapd/desktop" + "/var/lib/flatpak/exports/share"

    /** The icon file of the program called [label] (its launcher entry's Name, or its file's), or null. Read once. */
    fun fileOf(label: String): String? = found.getOrPut(label) { Optional.ofNullable(runCatching { look(label) }.getOrNull()) }.orElse(null)

    private fun look(label: String): String? {
        val name = label.lowercase()
        val entries = data.asSequence().flatMap { File(it, "applications").listFiles { f -> f.name.endsWith(".desktop") }?.asSequence() ?: emptySequence() }
        val icon = entries.filter { name in it.name.lowercase() || runCatching { it.useLines { l -> l.take(40).any { s -> s.equals("Name=$label", ignoreCase = true) } } }.getOrDefault(false) }
            .firstNotNullOfOrNull { f -> runCatching { f.useLines { l -> l.firstOrNull { s -> s.startsWith("Icon=") }?.removePrefix("Icon=")?.trim() } }.getOrNull()?.takeIf { it.isNotEmpty() } } ?: return null
        if (icon.startsWith("/")) return icon.takeIf { File(it).isFile && (it.endsWith(".png") || it.endsWith(".svg")) }
        for (d in data) for (size in listOf("128x128", "64x64", "48x48", "256x256", "512x512", "scalable")) for (ext in listOf("png", "svg"))
            File(d, "icons/hicolor/$size/apps/$icon.$ext").takeIf { it.isFile }?.let { return it.path }
        for (d in data) for (ext in listOf("png", "svg")) File(d, "pixmaps/$icon.$ext").takeIf { it.isFile }?.let { return it.path }
        return null
    }
}

@Composable
internal fun ProgramIcon(pkg: String, size: androidx.compose.ui.unit.Dp) {
    val label = Sources.label(pkg)
    val file by androidx.compose.runtime.produceState<String?>(null, label) { value = withContext(Dispatchers.IO) { ProgramIcons.fileOf(label) } }
    val painter = remember(file) { file?.let { com.eumeter.look.desk.fileIcon(it) } }
    if (painter != null) Image(painter, null, Modifier.size(size), contentScale = ContentScale.Fit)
    else Box(Modifier.size(size).clip(RoundedCornerShape(size / 4)).background(MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)), contentAlignment = Alignment.Center) {
        Text(label.take(1).uppercase(), style = if (size >= 30.dp) MaterialTheme.typography.titleMedium else MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
    }
}

@Composable
internal fun deskLook() = HomeLook({ p, size -> ProgramIcon(p, size) }, ::shortWhen, accentBrush(), onAccent())

// ── by app ──────────────────────────────────────────────────────────────────

internal object DeskApps {
    private fun own(link: Link?, pkg: String): Own.Kept? = link?.own?.let { o -> when (pkg) { Sources.WHATSAPP -> o.whatsapp; Sources.SIGNAL -> o.signal; else -> null } }
    /** Programs that could be linked here and are not. */
    fun linkable(link: Link?, pkgs: List<String>): List<String> = pkgs.filter { own(link, it)?.let { k -> k.possible && !k.on } == true }
    fun opens(store: Store, pkg: String) = store.exeOf(pkg).isNotBlank() || Sources.siteOf(pkg) != null

    fun rows(store: Store, link: Link?, only: (String) -> Boolean): List<ByApp.Row> {
        val unread = store.unreadSources().groupingBy { it }.eachCount()
        val last = store.lastByApp(only)
        val links = linkable(link, last.map { it.pkg }).toSet() - store.noLink
        return last.map {
            // linked here: its own program hears and sends for eumessages; else through the phone, or its page open in eubrowser
            val reach = ByApp.reach(own(link, it.pkg)?.on == true, link?.canSendTo(it.pkg) == true || link?.web?.canSendTo(it.pkg) == true)
            ByApp.Row(it.pkg, Sources.label(it.pkg), reach, it.who, it.text, it.time, unread[it.pkg] ?: 0, it.pkg in links, opens(store, it.pkg))
        }
    }
}

// ── the grid ────────────────────────────────────────────────────────────────

/** The people grid (shared PeopleGrid, the phone's own) over this computer's store. */
@Composable
internal fun DeskGrid(store: Store, state: GridHomeState, open: (Long) -> Unit, openSpace: (String) -> Unit) {
    val scope = rememberCoroutineScope()
    fun Conv.person() = Person(id, title, unread, lastTime, lastText, lastOut, parseColor(color))
    val got = loaded<Pair<List<Placed>, Map<Long, Conv>>?>(store, initial = null) {
        val convs = HashMap<Long, Conv>()
        fun p(c: Conv): Person { convs[c.id] = c; return c.person() }
        store.tiles().mapNotNull { t ->
            if (t.kind == "conv") store.conv(t.ref.toLongOrNull() ?: -1)?.let { Placed(t, p(it), emptyList()) }
            else store.convsIn(t.ref).takeIf { it.isNotEmpty() }?.let { m -> Placed(t, null, m.map(::p)) }
        } to convs
    } ?: return
    val picking = state.adding
    val on = loaded(store, picking, initial = emptyList()) { if (picking) store.tiles() else emptyList() }
    val spaces = loaded(store, picking, initial = emptyList()) { if (picking) store.spaces() else emptyList() }
    val all = loaded(store, picking, initial = emptyList<Conv>()) { if (picking) store.conversations(null, "", archived = false, unreadOnly = false).map { it.conv } else emptyList() }
    val faces = remember(got, all) { got.second + all.associateBy { it.id } }
    val news = accentBrush(); val ink = onAccent()
    fun io(act: () -> Unit) { scope.launch(Dispatchers.IO) { act() } }
    PeopleGrid(
        got.first, state,
        GridDoors({ p, size, _ -> faces[p.id]?.let { Face(store, it, size) } }, ::shortWhen, news, ink,
            setCells = { io { store.setTileCells(it) } }, remove = { io { store.removeTile(it) } }, add = { k, r, page -> io { store.addTile(k, r, page) } }),
        on, spaces, remember(all) { all.map { it.person() } }, open, openSpace,
    )
}

// ── what messages carry ─────────────────────────────────────────────────────

/** Everything of one kind, in every conversation (or one program's), newest first: the phone's FoundList. A click opens the conversation at that message. */
@Composable
internal fun FoundList(store: Store, link: Link?, kind: String, pkg: String?, toLink: (String) -> Unit, open: (conv: Long, msg: Long) -> Unit) {
    val look = deskLook()
    if (Kinds.always(kind)) {
        var max by remember(kind, pkg) { mutableStateOf(Kinds.PAGE) }
        val name = Sources::label
        val offer = loaded(store, kind, pkg, initial = null as String?) { if (kind in store.noLink) null else DeskApps.linkable(link, pkg?.let { listOf(it) } ?: store.lastByApp { !DeskEumail.isMailSource(it) }.map { it.pkg }).firstOrNull() }
        fun why(empty: Boolean) = Kinds.why(kind, empty, offer?.let(name))
        val putAway = { store.noLink = store.noLink + kind }
        if (kind == Kinds.SENT) {
            val rows = loaded<List<Kinds.Sent>?>(store, kind, pkg, max, initial = null) { store.sent(max, pkg) } ?: return
            SentList(rows, name, look, why(rows.isEmpty()), offer?.let(name), { offer?.let(toLink) }, putAway, { if (rows.size >= max) max += Kinds.PAGE }, open = open)
        } else {
            val rows = loaded<List<Kinds.Reaction>?>(store, kind, pkg, max, initial = null) { store.reactions(max, pkg) } ?: return
            ReactionList(rows, name, look, why(rows.isEmpty()), offer?.let(name), { offer?.let(toLink) }, putAway, { if (rows.size >= max) max += Kinds.PAGE }, open = open)
        }
        return
    }
    val found = loaded(store, kind, pkg, initial = emptyList()) { store.found(kind, pkg) }
    if (kind == "pictures") LazyVerticalGrid(GridCells.Adaptive(104.dp), Modifier.fillMaxSize(), contentPadding = PaddingValues(6.dp)) {
        items(found, key = { it.msg.id }) { f ->
            val file = File(store.mediaDir, File(f.msg.media.orEmpty()).name)
            val bmp by androidx.compose.runtime.produceState<androidx.compose.ui.graphics.ImageBitmap?>(null, file) {
                value = withContext(Dispatchers.IO) { runCatching { org.jetbrains.skia.Image.makeFromEncoded(file.readBytes()).toComposeImageBitmap() }.getOrNull() }
            }
            bmp?.let { Image(it, f.title, Modifier.padding(3.dp).aspectRatio(1f).clip(EuShapes.Small).clickable { open(f.conv, f.msg.id) }, contentScale = ContentScale.Crop) }
        }
    } else LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
        items(found, key = { it.msg.id }) { f ->
            Row(Modifier.fillMaxWidth().clickable { open(f.conv, f.msg.id) }.padding(horizontal = 16.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
                ProgramIcon(f.pkg, 30.dp); Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Row {
                        Text(f.title, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(shortWhen(f.msg.time), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Text((if (f.msg.out) "You: " else "") + f.msg.text, style = MaterialTheme.typography.bodyMedium, maxLines = 3, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

/** Filing a conversation under a group or community by hand: the phone's dialog. */
@Composable
internal fun GroupDialog(store: Store, c: Conv, close: () -> Unit) {
    val spaces = loaded(store, initial = emptyList()) { store.spaces() }
    var name by remember { mutableStateOf("") }
    fun put(space: String) { close(); store.setSpace(c.id, space) }
    AlertDialog(
        onDismissRequest = close, title = { Text("Group under") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                for (sp in spaces) Text(sp, Modifier.fillMaxWidth().clickable { put(sp) }.padding(vertical = 10.dp), style = MaterialTheme.typography.bodyLarge, fontWeight = if (sp == c.space) FontWeight.Bold else FontWeight.Normal)
                com.eumeter.look.EuOutlinedTextField(name, { name = it }, singleLine = true, modifier = Modifier.fillMaxWidth().padding(top = 6.dp), placeholder = { Text("A new group's name") })
            }
        },
        confirmButton = { TextButton({ put(name) }, enabled = name.isNotBlank()) { EuLabel("Add") } },
        dismissButton = { if (c.space.isNotEmpty()) TextButton({ put("") }) { EuLabel("Take out of ${c.space}") } else TextButton(close) { EuLabel("Cancel") } },
    )
}

// ── a program itself, beside the list ───────────────────────────────────────

/** The window eumessages draws in (for laying a program's window in it); null in tests. */
val LocalFrame = staticCompositionLocalOf<java.awt.Frame?> { null }

/**
 * A PROGRAM AS ITSELF ("Open WhatsApp" over its conversations): its own window held beside the list by eushell
 * ([AppWindows]); without eushell it comes forward in its own window, and this says so. Leaving gives the window back as it was.
 */
@Composable
internal fun ProgramPane(store: Store, pkg: String, back: String = "Back to eumessages (Esc)", close: () -> Unit) {
    val c = MaterialTheme.colorScheme
    val frame = LocalFrame.current
    val density = LocalDensity.current.density
    val label = Sources.label(pkg)
    val holder = remember(pkg) { AppWindows(store) }
    var said by remember(pkg) { mutableStateOf("") }
    var bringing by remember(pkg) { mutableStateOf(true) }
    var held by remember(pkg) { mutableStateOf(false) }
    var again by remember(pkg) { mutableStateOf(0) }
    var corner by remember { mutableStateOf(0 to 0) }
    LaunchedEffect(pkg, again) {
        bringing = true; said = ""
        val r = withContext(Dispatchers.IO) { holder.bring(pkg) }
        bringing = false
        held = r is AppWindows.Brought.Held
        said = when (r) {
            is AppWindows.Brought.Held -> ""
            is AppWindows.Brought.OwnWindow -> if (r.opened) "$label opened in its own window: this desktop can't hold another program's window here (that takes eushell, the family's GNOME extension)."
                else "$label couldn't be opened from here: eumessages learns how once a message from it has arrived on this computer."
            is AppWindows.Brought.Nothing -> r.why
        }
    }
    val focused = androidx.compose.ui.platform.LocalWindowInfo.current.isWindowFocused
    LaunchedEffect(pkg, corner, held, focused, frame) {
        val id = frame?.let { com.eumeter.desk.X11.windowId(it) } ?: return@LaunchedEffect
        withContext(Dispatchers.IO) { holder.place(id, corner.first, corner.second, pkg, inView = frame.isVisible) }
    }
    DisposableEffect(holder) { onDispose { Thread({ holder.giveBack() }, "eumessages-program-back").apply { isDaemon = true }.start() } }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 6.dp, top = 10.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            ProgramIcon(pkg, 28.dp); Spacer(Modifier.width(10.dp))
            Text(label, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            EuIconAction(androidx.compose.material.icons.Icons.Outlined.Close, back, close, tint = c.onSurfaceVariant, tooltip = EuMouseTooltip)
        }
        HorizontalDivider(color = c.outlineVariant)
        Box(Modifier.fillMaxWidth().weight(1f).onGloballyPositioned { val p = it.positionInWindow(); corner = kotlin.math.round(p.x / density).toInt() to kotlin.math.round(p.y / density).toInt() }) {
            Column(Modifier.align(Alignment.Center).widthIn(max = 520.dp).padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                // under the program's window, seen only while it is not there
                SelectionContainer { Text(when { bringing -> "Bringing $label here…"; said.isNotBlank() -> said; else -> "$label is held here." }, style = MaterialTheme.typography.bodyLarge, color = c.onSurfaceVariant) }
                if (!bringing && said.isNotBlank()) { Spacer(Modifier.height(8.dp)); TextButton(onClick = { again++ }) { EuLabel("Try again") } }
            }
        }
    }
}
