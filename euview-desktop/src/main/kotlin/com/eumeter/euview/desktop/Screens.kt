package com.eumeter.euview.desktop

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.draganddrop.dragAndDropTarget
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draganddrop.DragAndDropEvent
import androidx.compose.ui.draganddrop.DragAndDropTarget
import androidx.compose.ui.draganddrop.DragData
import androidx.compose.ui.draganddrop.dragData
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.eumeter.desk.DesktopApps
import com.eumeter.look.EuChipHost
import com.eumeter.look.EuConfirm
import com.eumeter.look.EuIcons
import com.eumeter.look.EuLabel
import com.eumeter.look.EuSection
import com.eumeter.look.EuSwitchRow
import com.eumeter.look.EuTonesRow
import com.eumeter.look.EuTooltipBox
import com.eumeter.ui.cabinet.FoldGroup
import com.eumeter.ui.cabinet.FoldRow
import com.eumeter.ui.cabinet.FoldSearchField
import com.eumeter.ui.cabinet.FoldedGroups
import com.eumeter.ui.cabinet.foldMatches
import com.eumeter.ui.files.FileCommands
import com.eumeter.ui.files.FileViewer
import com.eumeter.ui.files.FileViewerPrefs
import com.eumeter.ui.files.LocalFilePlatform
import com.eumeter.ui.files.LocalFileViewerPrefs
import com.eumeter.ui.files.humanSize
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * WHAT ONE WINDOW SHOWS: the file in the shared frame (ui-core FileViewer —
 * its name line, Open with, ⋮, the viewers and the editor are the phone's),
 * or the start screen; over either, this window's own asks and the family's
 * chip. Files dropped anywhere on it open.
 */
@OptIn(ExperimentalComposeUiApi::class, ExperimentalFoundationApi::class)
@Composable
fun WinContent(win: Win) {
    val platform = remember(win) { win.platform() }
    val drop = remember(win) {
        object : DragAndDropTarget {
            override fun onDrop(event: DragAndDropEvent): Boolean {
                val data = event.dragData() as? DragData.FilesList ?: return false
                val files = data.readFiles().mapNotNull { OpenArgs.fileOf(it, File("/")) }
                if (files.isEmpty()) return false
                Session.open(OpenAsk(files.filter { !it.isDirectory }, files.filter { it.isDirectory }, false), from = win)
                return true
            }
        }
    }
    Surface(
        Modifier.fillMaxSize().dragAndDropTarget(shouldStartDragAndDrop = { it.dragData() is DragData.FilesList }, target = drop),
        color = MaterialTheme.colorScheme.background,
    ) {
        CompositionLocalProvider(
            LocalFilePlatform provides platform,
            LocalFileViewerPrefs provides FileViewerPrefs(textScale = Session.textScale),
        ) {
            val src = win.source
            // Back (the header's arrow, Esc) leads to this window's start screen: recents and "Open a file…" are one step from any file
            if (src != null) key(src) { FileViewer(src, Modifier.fillMaxSize(), edit = win.startEdit, onBack = { win.toStart() }) }
            else StartScreen(win)
        }
        WinDialogs(win)
        // THE FAMILY'S CHIP, bottom centre over whatever is open (eumeter's place for it) — clear of a picture's bar of tools
        Box(Modifier.fillMaxSize().padding(bottom = 64.dp, start = 16.dp, end = 16.dp), contentAlignment = Alignment.BottomCenter) { EuChipHost(win.chips) }
    }
}

/**
 * THE START SCREEN (F3, F4: useful the first time, and every time): "Open a
 * file…" and where to drop one are the first things on it; under them the
 * files opened lately, MOST RECENT FIRST (never by name), searchable, each
 * row with its ⋮. On a first run, in place of the list: what euview opens.
 */
@Composable
fun StartScreen(win: Win) {
    var query by remember { mutableStateOf("") }
    val recents = Session.recents
    val shown = remember(recents, query) { RecentRules.search(recents, query) }
    val now = remember(recents) { System.currentTimeMillis() }
    // which of them are still where they were: looked up off the UI thread (a folder on a slow disk must not hold the window)
    val missing by produceState(emptySet<String>(), recents) {
        value = withContext(Dispatchers.IO) { recents.filter { !File(it.path).isFile }.map { it.path }.toSet() }
    }
    // Ctrl+F on this screen is its search
    val searchFocus = remember { FocusRequester() }
    if (recents.isNotEmpty()) DisposableEffect(win) {
        val off = win.commands.on(FileCommands.FIND) { runCatching { searchFocus.requestFocus() } }
        onDispose { off() }
    }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(Modifier.widthIn(max = 760.dp).fillMaxSize().padding(horizontal = 24.dp)) {
            item {
                Row(Modifier.fillMaxWidth().padding(top = 28.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    androidx.compose.foundation.Image(painterResource("euview-icon.png"), contentDescription = null, modifier = Modifier.size(44.dp))
                    // the name, and the family's line for it (eumeter's is "know thyself"; Jim, 2026-11-26)
                    Column(Modifier.padding(start = 12.dp)) {
                        Text("euview", style = MaterialTheme.typography.headlineSmall)
                        Text(com.eumeter.common.EuApps.EUVIEW.motto, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    EuTooltipBox("Choose files with the system's dialog (Ctrl+O)", mouse = true) {
                        FilledTonalButton(onClick = { win.pickAndOpen() }) { EuLabel("Open a file…") }
                    }
                    Text("or drop files anywhere on this window", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            if (recents.isEmpty()) item {
                // nothing opened yet (or recents are off): what this is for, in place of an empty list
                SelectionContainer {
                    Text(
                        (if (Session.keepRecents) "The files you open will be listed here, the latest first.\n\n" else "") +
                            "euview opens text, Markdown, code and data files (and edits them), tables (CSV), pictures, PDFs, Word and OpenDocument " +
                            "documents, sheets and slides, books (EPUB), archives (zip, tar), saved mails, calendars and contact cards. " +
                            "Sound or video is handed to the app you choose with Open with….",
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 16.dp),
                    )
                }
            } else {
                item {
                    Row(Modifier.fillMaxWidth().padding(top = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("Recent", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                        TextButton(onClick = {
                            val back = Session.clearRecents()
                            win.chips.offer("Recents cleared", "Undo") { back() }
                        }) { EuLabel("Clear recents") }
                    }
                    // (a list short enough to see whole needs no search — but the key must always find its field)
                    com.eumeter.look.EuOutlinedTextField(
                        value = query, onValueChange = { query = it }, singleLine = true,
                        placeholder = { Text("Search recent files") },
                        leadingIcon = { Icon(EuIcons.Search, contentDescription = null) },
                        trailingIcon = if (query.isNotEmpty()) ({ IconButton(onClick = { query = "" }) { Icon(EuIcons.Close, contentDescription = "Clear the search") } }) else null,
                        modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp).focusRequester(searchFocus),
                    )
                }
                if (shown.isEmpty()) item {
                    Text("No recent file has “${query.trim()}” in its name or folder.", style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(vertical = 12.dp))
                }
                items(shown, key = { it.path }) { r -> RecentRow(win, r, gone = r.path in missing, now = now) }
            }
            item {
                Spacer(Modifier.height(28.dp))
                HorizontalDivider()
                EuSection("Settings", modifier = Modifier.padding(top = 16.dp, bottom = 4.dp))
                EuSwitchRow("Remember the files I open", Session.keepRecents, { Session.changeKeepRecents(it) },
                    about = "Their names and where they are, on this computer only. Off clears the list.")
                com.eumeter.look.EuThemeRow(device = "computer")
                EuTonesRow()
                Spacer(Modifier.height(96.dp))
            }
        }
    }
}

@Composable
private fun RecentRow(win: Win, r: DeskRecent, gone: Boolean, now: Long) {
    val f = remember(r.path) { File(r.path) }
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    // a tap on a file that is gone says so, with the one useful act (Win.show)
    val open = { Session.open(OpenAsk(listOf(f), emptyList(), false), from = win) }
    Row(Modifier.fillMaxWidth().clickable(onClick = open).padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(r.name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis,
                color = if (gone) muted else MaterialTheme.colorScheme.onSurface)
            Text(
                listOfNotNull(
                    // (said before the tap, not only on it)
                    if (gone) "No longer there" else RecentRules.whenLabel(r.openedAt, now),
                    r.size?.takeIf { !gone }?.let { humanSize(it) },
                    f.parent,
                ).joinToString(" · "),
                style = MaterialTheme.typography.bodySmall, color = muted, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        // every row has its ⋮ (FAMILY_UI §11): nothing here is behind a right click alone
        var menu by remember { mutableStateOf(false) }
        Box {
            IconButton(onClick = { menu = true }) { Icon(EuIcons.More, contentDescription = "More for ${r.name}", tint = muted) }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                if (!gone) {
                    com.eumeter.look.EuMenuItem(text = { EuLabel("Open") }, onClick = { menu = false; open() })
                    com.eumeter.look.EuMenuItem(text = { EuLabel("Open with…") }, onClick = { menu = false; win.askOpenWith(PathSource(f)) })
                    com.eumeter.look.EuMenuItem(text = { EuLabel("Show in folder") }, onClick = { menu = false; win.showInFolder(PathSource(f)) })
                }
                com.eumeter.look.EuMenuItem(text = { EuLabel("Copy path") }, onClick = { menu = false; win.copyText(r.path); win.chips.say("Copied: ${r.path}") })
                com.eumeter.look.EuMenuItem(text = { EuLabel("Remove from recents") }, onClick = { menu = false; Session.forget(r.path) })
            }
        }
    }
}

/** This window's own asks: discard, delete, a picture's Info, "Open with…". */
@Composable
private fun WinDialogs(win: Win) {
    win.discardAsk?.let { ask ->
        AlertDialog(
            onDismissRequest = { win.discardAsk = null },
            title = { Text("Discard changes?") },
            text = { Text(ask.text) },
            confirmButton = { TextButton(onClick = { win.discard(ask) }) { EuLabel("Discard", color = MaterialTheme.colorScheme.error) } },
            dismissButton = { TextButton(onClick = { win.discardAsk = null }) { EuLabel("Keep editing") } },
        )
    }
    win.askDelete?.let { src ->
        // honest about where it goes: the system's Trash where there is one euview can reach, else for good
        if (Native.hasTrash) EuConfirm(
            title = "Move “${src.name}” to the Trash?",
            text = "It leaves ${src.file.parent} and waits in this computer's Trash, where it can be put back.",
            confirm = "Move to Trash", destructive = true,
            onConfirm = { win.askDelete = null; win.delete(src) }, onDismiss = { win.askDelete = null },
        ) else EuConfirm(
            title = "Delete “${src.name}” forever?",
            text = "This computer has no Trash euview can reach (no 'gio'): it is removed from ${src.file.parent} at once, and this can't be undone.",
            confirm = "Delete forever", destructive = true,
            onConfirm = { win.askDelete = null; win.delete(src) }, onDismiss = { win.askDelete = null },
        )
    }
    win.info?.let { (name, lines) ->
        AlertDialog(
            onDismissRequest = { win.info = null },
            title = { Text(name, maxLines = 2, overflow = TextOverflow.Ellipsis) },
            text = {
                // everything shown can be selected and copied; a long list scrolls
                SelectionContainer {
                    Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (lines.isEmpty()) Text("Reading…", color = MaterialTheme.colorScheme.onSurfaceVariant)
                        lines.forEach { (label, value) ->
                            Column {
                                Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text(value, style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { win.info = null }) { EuLabel("Close") } },
        )
    }
    OpenWithDialog(win)
}

/**
 * "OPEN WITH…": the apps this computer has for the file's kind, the
 * person's default first and marked, then every other app that takes files
 * behind one fold — the family's chooser shape (ui-core FoldedGroups), the
 * same dialog eufiles desktop shows. A tap opens the file with that app;
 * nothing is remembered, the system's defaults are never changed, and a
 * family app is one of the list like any other.
 */
@Composable
private fun OpenWithDialog(win: Win) {
    val ask = win.openWithAsk ?: return
    var q by remember(ask.file) { mutableStateOf("") }
    val close = { win.openWithAsk = null }
    AlertDialog(
        onDismissRequest = close,
        title = { Text("Open “${ask.file.name}” with") },
        text = {
            val c = ask.choice
            Column(Modifier.widthIn(min = 360.dp)) {
                if (c == null) {
                    Text("Looking for the apps on this computer…", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    return@Column
                }
                fun hit(a: DesktopApps.App) = foldMatches(q, a.name, a.comment.orEmpty(), a.id)
                val mine = c.forType.filter(::hit)
                val rest = c.others.filter(::hit)
                if (c.forType.size + c.others.size > 8) FoldSearchField(q, { q = it }, Modifier.padding(bottom = 6.dp), placeholder = "Find an app")
                Text("For this kind (${c.mime})", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp, bottom = 2.dp))
                if (mine.isEmpty()) Text(
                    if (q.isBlank()) "No app here says it opens this kind — any app below may still manage it." else "Nothing matches.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(8.dp),
                )
                Column(Modifier.heightIn(max = 260.dp).verticalScroll(rememberScrollState())) {
                    mine.forEach { a ->
                        FoldRow(a.name, detail = if (a.id == c.default?.id) "Your default for this kind" else a.comment.orEmpty(), onClick = { win.openWithApp(a) })
                    }
                }
                if (c.others.isNotEmpty()) FoldedGroups(
                    listOf(FoldGroup("others", "Other apps", rest)), q, itemKey = { it.id }, maxHeight = 240.dp, noMatchText = "",
                ) { a -> FoldRow(a.name, detail = a.comment.orEmpty(), onClick = { win.openWithApp(a) }) }
            }
        },
        confirmButton = { TextButton(onClick = close) { EuLabel("Cancel") } },
    )
}
