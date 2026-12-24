package com.eumeter.eureferences.shared

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row as LayoutRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TriStateCheckbox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import com.eumeter.eureferences.Fields
import com.eumeter.eureferences.Find
import com.eumeter.eureferences.Folder
import com.eumeter.eureferences.Out
import com.eumeter.eureferences.Placed
import com.eumeter.look.EuConfirm
import com.eumeter.look.EuIcons
import com.eumeter.look.EuLabel
import com.eumeter.look.EuMenuItem
import com.eumeter.look.EuOutlinedTextField
import com.eumeter.look.EuSelection
import com.eumeter.look.EuShapes

/** A small editor over the page: its main act tonal, everything in it scrolls. */
@Composable
internal fun Small(title: String, act: String?, onAct: () -> Unit, onDismiss: () -> Unit, enabled: Boolean = true, dismiss: String = if (act == null) "Done" else "Cancel", scrolls: Boolean = true, content: @Composable ColumnScope.() -> Unit) { com.eumeter.look.EuClosesOnBack(onDismiss); AlertDialog(
    // (on a computer its title is the size of a page's part, not a phone's headline)
    onDismissRequest = onDismiss, title = { if (com.eumeter.look.EuDesk.active) Text(title, style = MaterialTheme.typography.titleMedium) else Text(title) },
    text = { Column((if (scrolls) Modifier.verticalScroll(rememberScrollState()) else Modifier).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp), content = content) },
    confirmButton = { if (act != null) FilledTonalButton(onAct, enabled = enabled) { EuLabel(act) } else TextButton(onDismiss) { EuLabel(dismiss) } },
    dismissButton = if (act != null) { { TextButton(onDismiss) { EuLabel(dismiss) } } } else null,
) }

/** One line to type, ready to be typed in, its words selected; Enter is the act. */
@Composable
internal fun Line(value: String, onValue: (String) -> Unit, label: String, done: () -> Unit, modifier: Modifier = Modifier, /** The pointer starts in it. */ first: Boolean = true) {
    val focus = remember { FocusRequester() }
    var v by remember { mutableStateOf(TextFieldValue(value, TextRange(if (first) 0 else value.length, value.length))) }
    if (v.text != value) v = TextFieldValue(value, TextRange(value.length))
    LaunchedEffect(Unit) { if (first) runCatching { focus.requestFocus() } }
    EuOutlinedTextField(v, { v = it; onValue(it.text) }, modifier.fillMaxWidth().focusRequester(focus).testTag(if (first) "line" else label), label = { Text(label) }, singleLine = true, keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done), keyboardActions = KeyboardActions(onDone = { done() }))
}

@Composable
internal fun Asks(store: Store, ask: Ask, set: (Ask?) -> Unit, onDeleted: (Set<String>) -> Unit, selection: EuSelection<String>) {
    val close = { set(null) }; val a = store.arrangement
    when (ask) {
        is Ask.NewFolder -> Named(if (ask.parent.isEmpty()) "New folder" else "New folder in “${a.folder(ask.parent)?.name}”", "", "Make it", close, about = if (ask.works.isEmpty()) null else "${ask.works.size} ${if (ask.works.size == 1) "work goes" else "works go"} into it as well.") { store.newFolder(it, ask.parent, works = ask.works); close() }
        is Ask.Rename -> Named("Rename", ask.folder.name, "Keep", close) { store.rename(ask.folder.id, it); close() }
        is Ask.MoveFolder -> { val gone = a.within(ask.folder.id); PickFolder(store, "Move “${ask.folder.name}” to", close, top = true, not = { it.id in gone }) { store.moveFolder(ask.folder.id, it); close() } }
        is Ask.DeleteFolder -> { val inside = a.within(ask.folder.id).size - 1
            EuConfirm(if (ask.folder.find != null) "Delete the saved search “${ask.folder.name}”?" else "Delete the folder “${ask.folder.name}”?", "Delete", { store.deleteFolder(ask.folder.id); close() }, close, destructive = true,
                text = "The works in it stay in your library." + if (inside > 0) " ${if (inside == 1) "The folder" else "The $inside folders"} inside it ${if (inside == 1) "goes" else "go"} with it." else "") }
        is Ask.Search -> SearchAsk(store, ask, close)
        is Ask.Folders -> FoldersAsk(store, ask.ids, set)
        is Ask.MoveTo -> PickFolder(store, "Move to", close, top = false, not = { it.id == ask.from }) { store.file(ask.ids, it, out = ask.from); close(); selection.clear() }
        is Ask.Tags -> TagsAsk(store, ask.ids, close)
        is Ask.Export -> Small("Export " + when { ask.ids == null -> "the library"; ask.name != null -> "“${ask.name}”"; ask.ids.size == 1 -> "this work"; else -> "${ask.ids.size} works" }, null, {}, close, dismiss = "Cancel") {
            for (o in Out.entries) Pressed({ store.export(ask.ids, o, ask.name); close() }) { Text(o.label, style = MaterialTheme.typography.bodyLarge); Quiet(o.about) }
        }
        is Ask.Delete -> EuConfirm(if (ask.ids.size == 1) "Delete this work?" else "Delete ${ask.ids.size} works?", "Delete", destructive = true, onDismiss = close,
            text = "To the bin, with their folders, tags and notes, until you empty it. Your Zotero is never changed, and bringing it in again leaves deleted works out unless you ask for them.", onConfirm = { close(); onDeleted(ask.ids); store.remove(ask.ids) })
        is Ask.RenameTag -> Named("Rename the tag", ask.tag, "Keep", close, about = "On every work that has it. The name of another tag makes the two one.") { store.retag(ask.tag, it); close() }
        is Ask.MergeTag -> Small("Merge “${ask.tag}” into", null, {}, close, dismiss = "Cancel", scrolls = false) {
            var q by remember { mutableStateOf("") }; val w = Placed.split(q)
            val l = (a.colours.keys.filter { it in store.uses } + store.uses.entries.sortedByDescending { it.value }.map { it.key }).distinct().filter { x -> x != ask.tag && com.eumeter.eureferences.Names.fold(x).let { f -> w.all { " $f".contains(" $it") } } }
            Quiet("Every work with “${ask.tag}” gets the tag you choose instead, and “${ask.tag}” is gone. Undo takes it back.")
            Line(q, { q = it }, "Find a tag", {})
            LazyColumn(Modifier.heightIn(max = 340.dp)) { items(l, key = { it }) { t -> LayoutRow(Modifier.fillMaxWidth().clickable { store.mergeTags(setOf(ask.tag), t); close() }.heightIn(min = if (store.side.phone) 48.dp else 34.dp), verticalAlignment = Alignment.CenterVertically) { TagChip(store, t, false, store.uses[t]) } } }
        }
        is Ask.NoteOn -> NoteAsk(com.eumeter.eureferences.Note("", ""), close) { store.note(ask.id, null, it); close() }
        is Ask.RemoveGone -> EuConfirm(if (ask.ids.size == 1) "Remove this work here too?" else "Remove ${ask.ids.size} works here too?", "Remove", destructive = true, onDismiss = close,
            text = "${if (ask.ids.size == 1) "It is" else "They are"} no longer in Zotero. Here ${if (ask.ids.size == 1) "it goes" else "they go"} to the bin, with ${if (ask.ids.size == 1) "its" else "their"} folders, tags and notes, and can be put back from there until you empty it. Zotero is not touched.", onConfirm = { close(); onDeleted(ask.ids); store.remove(ask.ids) })
        is Ask.DeleteTag -> EuConfirm("Delete the tag “${ask.tag}”?", "Delete", { store.retag(ask.tag, ""); close() }, close, text = "It is taken off ${store.uses[ask.tag] ?: 0} works. The works stay.", destructive = true)
    }
}

@Composable
private fun Pressed(act: () -> Unit, content: @Composable ColumnScope.() -> Unit) = Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceVariant, EuShapes.Card).clickable(onClick = act).padding(horizontal = 12.dp, vertical = 8.dp), content = content)

@Composable
private fun Named(title: String, start: String, act: String, close: () -> Unit, about: String? = null, done: (String) -> Unit) {
    var name by remember { mutableStateOf(start) }
    Small(title, act, { done(name) }, close, enabled = name.isNotBlank()) { Line(name, { name = it }, "Name", { if (name.isNotBlank()) done(name) }); about?.let { Quiet(it) } }
}

/**
 * The folders to choose among, where there may be hundreds (a walk of 2026-12-24: 311 of them in one list 420 dp
 * high, nothing to type in, the work's own folders somewhere among them): a field that finds by name, then the folders
 * that matter first ([first], under [firstWord]), then the ones used lately, then all of them, each with where it is.
 * The order is settled when the list opens, so a row never moves away under the pointer when it is ticked.
 */
@Composable
private fun ColumnScope.FolderChoice(store: Store, first: Set<String>, firstWord: String, not: (Folder) -> Boolean, top: (@Composable () -> Unit)?, row: @Composable (Folder, String) -> Unit) {
    val a = store.arrangement; var q by remember { mutableStateOf("") }; val words = Placed.split(q)
    val all = remember(a.folders) { a.tree().map { it.first }.filter { it.find == null && !not(it) } }
    val recent = remember { store.recentFolders }
    val list: List<Any> = remember(all, q) {
        val fit = if (words.isEmpty()) all else all.filter { f -> com.eumeter.eureferences.Names.fold(f.name).let { n -> words.all { " $n".contains(" $it") } } }
        if (words.isNotEmpty()) fit else {
            val one = fit.filter { it.id in first }; val two = recent.mapNotNull { id -> fit.firstOrNull { it.id == id && id !in first } }
            if (one.isEmpty() && two.isEmpty()) fit else (if (one.isEmpty()) emptyList() else listOf(firstWord) + one) + (if (two.isEmpty()) emptyList() else listOf("Used lately") + two) + listOf("All folders") + fit.filter { it.id !in first && two.none { r -> r.id == it.id } }
        }
    }
    if (all.size > 8) Line(q, { q = it }, "Find a folder", {})
    if (all.isNotEmpty() && list.isEmpty()) Quiet("No folder is called that.")
    LazyColumn(Modifier.weight(1f, fill = false).heightIn(max = 380.dp).testTag("folders")) {
        if (top != null && words.isEmpty()) item("top") { top() }
        items(list, key = { (it as? Folder)?.id ?: it }) { x ->
            if (x is Folder) row(x, a.path(x.id).dropLast(1).joinToString(" / "))
            else Text(x as String, Modifier.padding(top = 8.dp, bottom = 2.dp), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** A folder's name, and after it, quieter, where it is. */
@Composable
private fun androidx.compose.foundation.layout.RowScope.FolderName(f: Folder, where: String) {
    if (where.isEmpty()) EuLabel(f.name, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
    else Column(Modifier.weight(1f).padding(vertical = 3.dp)) { EuLabel(f.name, style = MaterialTheme.typography.bodyMedium); FolderWhere(where) }
}

/**
 * Where a folder is, as "in A / B / C" on one quiet line. Where that is too long for the line it is cut from the LEFT: the folders nearest
 * to it are what tell two of the same name apart, so they are kept and the far ones give way to "…".
 */
@Composable
internal fun FolderWhere(where: String, modifier: Modifier = Modifier) {
    val parts = remember(where) { where.split(" / ") }; var skip by remember(where) { mutableStateOf(0) }
    Text("in " + (if (skip > 0) "… / " else "") + parts.drop(skip).joinToString(" / "), modifier, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 1, softWrap = false, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, onTextLayout = { if (it.hasVisualOverflow && skip < parts.size - 1) skip++ })
}

/** The folders to press one of; saved searches hold nothing by hand and are not among them. */
@Composable
private fun PickFolder(store: Store, title: String, close: () -> Unit, top: Boolean, not: (Folder) -> Boolean, pick: (String) -> Unit) = Small(title, null, {}, close, dismiss = "Cancel", scrolls = false) {
    if (store.arrangement.folders.none { it.find == null && !not(it) } && !top) Quiet("There is no other folder yet.")
    val high = if (store.side.phone) 48.dp else 34.dp
    FolderChoice(store, emptySet(), "", not, if (top) { { LayoutRow(Modifier.fillMaxWidth().clickable { pick("") }.heightIn(min = high), verticalAlignment = Alignment.CenterVertically) { Spacer(Modifier.width(28.dp)); EuLabel("At the top, inside no other", style = MaterialTheme.typography.bodyMedium) } } } else null) { f, where ->
        LayoutRow(Modifier.fillMaxWidth().clickable { pick(f.id) }.heightIn(min = high), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.Folder, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant); Spacer(Modifier.width(10.dp)); FolderName(f, where) }
    }
}

/** Which folders works are in: a tick for each, kept at once. A dash is "some of them". */
@Composable
private fun FoldersAsk(store: Store, ids: Set<String>, set: (Ask?) -> Unit) = Small(if (ids.size == 1) "Folders of this work" else "Folders of ${ids.size} works", null, {}, { set(null) }, scrolls = false) {
    val a = store.arrangement
    if (a.folders.none { it.find == null }) Quiet("No folders yet. A work can be in several at once.")
    val start = remember { ids.flatMap { a.of(it).folders }.toSet() }
    FolderChoice(store, start, if (ids.size == 1) "It is in" else "They are in", { false }, null) { f, where ->
        val k = ids.count { f.id in a.of(it).folders }; val press = { if (k == ids.size) store.unfile(ids, f.id) else store.file(ids, f.id) }
        LayoutRow(Modifier.fillMaxWidth().clickable(onClick = press).heightIn(min = if (store.side.phone) 48.dp else 34.dp), verticalAlignment = Alignment.CenterVertically) {
            TriStateCheckbox(if (k == 0) ToggleableState.Off else if (k == ids.size) ToggleableState.On else ToggleableState.Indeterminate, press); Spacer(Modifier.width(if (store.side.phone) 2.dp else 10.dp)); FolderName(f, where)
        }
    }
    TextButton({ set(Ask.NewFolder("", ids)) }) { Icon(EuIcons.Add, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); EuLabel("New folder with ${if (ids.size == 1) "it" else "them"}") }
}

/** Tags of one work or of several: type one, or press one there is. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TagsAsk(store: Store, ids: Set<String>, close: () -> Unit) = Small(if (ids.size == 1) "Tags of this work" else "Tags of ${ids.size} works", null, {}, close) {
    val a = store.arrangement; val all = ids.flatMap { a.of(it).tags }.groupingBy { it.name }.eachCount()
    if (all.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) { for ((t, k) in all) TagChip(store, t, on = k == ids.size, count = k.takeIf { ids.size > 1 }, onRemove = { store.untag(ids.filter { a.of(it).tagged(t) }.toSet(), t) }, onClick = if (k < ids.size) ({ store.tag(ids, t) }) else null) }
    TagAdd(store, all.filter { it.value == ids.size }.keys) { store.tag(ids, it) }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TagAdd(store: Store, have: Set<String>, add: (String) -> Unit) {
    var t by remember { mutableStateOf("") }
    Line(t, { t = it }, "Add a tag", { if (t.isNotBlank()) { add(t); t = "" } })
    val words = Placed.split(t)
    // those the person colours first, then the most used
    val some = (store.arrangement.colours.keys.filter { it in store.uses } + store.uses.entries.sortedByDescending { it.value }.map { it.key }).distinct().filter { x -> x !in have && com.eumeter.eureferences.Names.fold(x).let { f -> words.all { " $f".contains(" $it") } } }.take(16)
    if (t.isNotBlank() && t.trim() !in store.uses) TextButton({ add(t); t = "" }) { EuLabel("Add “${t.trim()}”") }
    if (some.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) { for (x in some) TagChip(store, x, false, store.uses[x]) { add(x); t = "" } }
}

/** A saved search: a folder that fills itself. What it finds is counted while it is made. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SearchAsk(store: Store, ask: Ask.Search, close: () -> Unit) {
    var name by remember { mutableStateOf(ask.folder?.name ?: ask.find.let { f -> (listOf(f.words) + f.tags).filter { it.isNotEmpty() }.joinToString(", ") }) }
    var f by remember { mutableStateOf(ask.find) }
    var from by remember { mutableStateOf(f.from?.toString().orEmpty()) }; var to by remember { mutableStateOf(f.to?.toString().orEmpty()) }
    val found = remember(f, store.rows) { if (f.isEmpty) null else Placed.test(f, store.arrangement).let { t -> store.rows.count { t(it.placed) } } }
    val keep = { if (name.isNotBlank() && !f.isEmpty) { if (ask.folder == null) store.newFolder(name, "", f) { store.place = Place.In(it) } else store.refind(ask.folder.id, name, f); close() } }
    Small(if (ask.folder == null) "New saved search" else "Change the search", "Keep", keep, close, enabled = name.isNotBlank() && !f.isEmpty) {
        Line(name, { name = it }, "Name", keep)
        EuOutlinedTextField(f.words, { f = f.copy(words = it) }, Modifier.fillMaxWidth(), label = { Text("With all of these words") }, singleLine = true)
        LayoutRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            EuOutlinedTextField(from, { x -> from = x.filter { it.isDigit() }.take(4); f = f.copy(from = from.toIntOrNull()) }, Modifier.weight(1f), label = { Text("From year") }, singleLine = true)
            EuOutlinedTextField(to, { x -> to = x.filter { it.isDigit() }.take(4); f = f.copy(to = to.toIntOrNull()) }, Modifier.weight(1f), label = { Text("To year") }, singleLine = true)
        }
        Pick("Item type", listOf("" to "any") + store.rows.groupingBy { it.type }.eachCount().entries.sortedByDescending { it.value }.map { it.key to Fields.kind(it.key).label }, f.types.singleOrNull() ?: "") { f = f.copy(types = listOf(it).filter { it.isNotEmpty() }) }
        Pick("In the folder", listOf("" to "any") + store.arrangement.tree().filter { it.first.find == null }.map { (x, d) -> x.id to "   ".repeat(d) + x.name }, f.folder) { f = f.copy(folder = it) }
        val three = listOf("" to "either way", "yes" to "yes", "no" to "no")
        fun said(b: Boolean?) = if (b == null) "" else if (b) "yes" else "no"
        fun meant(s: String) = if (s.isEmpty()) null else s == "yes"
        Pick("With a linked file", three, said(f.withFile)) { f = f.copy(withFile = meant(it)) }
        Pick("With a note", three, said(f.withNote)) { f = f.copy(withNote = meant(it)) }
        if (f.tags.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) { for (t in f.tags) TagChip(store, t, true, onRemove = { f = f.copy(tags = f.tags - t) }) }
        val others = store.uses.entries.filter { it.key !in f.tags }.sortedByDescending { it.value }.map { it.key to it.key }
        if (others.isNotEmpty()) Pick("Tagged", listOf("" to if (f.tags.isEmpty()) "anything" else "and…") + others, "") { if (it.isNotEmpty()) f = f.copy(tags = f.tags + it) }
        Quiet(when (found) { null -> "Say at least one thing to look for."; 1 -> "1 work now."; else -> "$found works now." })
    }
}

/** One of several, dropped down beside its name. */
@Composable
internal fun <T> Pick(label: String, options: List<Pair<T, String>>, chosen: T, modifier: Modifier = Modifier, about: String? = null, on: (T) -> Unit) {
    var open by remember { mutableStateOf(false) }
    LayoutRow(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) { Text(label, style = MaterialTheme.typography.bodyMedium); about?.let { Quiet(it) } }
        Box {
            TextButton({ open = true }) { EuLabel(options.firstOrNull { it.first == chosen }?.second?.trim() ?: "", Modifier.weight(1f, fill = false)); Icon(EuIcons.Next, null, Modifier.size(18.dp)) }
            com.eumeter.look.EuMenu(open, { open = false }, Modifier.heightIn(max = 380.dp)) { for ((k, n) in options) EuMenuItem(text = { EuLabel(n, color = if (k == chosen) MaterialTheme.colorScheme.primary else Color.Unspecified) }, onClick = { open = false; on(k) }) }
        }
    }
}

/** A tick and its words. */
@Composable
internal fun Tick(label: String, on: Boolean, set: (Boolean) -> Unit) = LayoutRow(Modifier.fillMaxWidth().clickable { set(!on) }, verticalAlignment = Alignment.CenterVertically) { Checkbox(on, set); EuLabel(label, style = MaterialTheme.typography.bodyMedium) }
