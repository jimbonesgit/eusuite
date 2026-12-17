package com.eumeter.ui.filesmanager

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.eumeter.look.EuDeleteIcon
import com.eumeter.look.EuLabel
import com.eumeter.look.EuSort
import com.eumeter.look.EuSortKey
import com.eumeter.ui.files.counted
import com.eumeter.ui.filesmanager.ListColumns.Col

/**
 * RECENT, STARRED AND THE TRASH (Jim, 2026-12-17: ""recent" tab has no columns, would be nice if still some information
 * columns so less visually blank and different from other areas"). Lists gathered from many folders, shown by the very screen
 * a folder is (BrowseScreen: its rows and columns, sorting, selecting, menus, keys), each a place of its own. What is
 * different about them is here: what is in them, the columns, the orders, the words.
 */
internal object Gathered {
    val RECENT = Loc("cat:recent", "")
    val STARRED = Loc("cat:starred", "")
    val TRASH = Loc("cat:trash", "")
    fun isOne(l: Loc) = l == RECENT || l == STARRED || l == TRASH

    fun title(l: Loc) = when (l) { RECENT -> "Recent"; STARRED -> "Starred"; else -> "Trash" }
    fun columns(l: Loc): List<Col> = when (l) { STARRED -> ListColumns.FOUND; else -> listOf(Col.NAME, Col.WHERE, Col.USED, Col.SIZE, Col.KIND) }
    /** The heading of the place's own time, and of where a thing is: the trash's are when it was deleted and where from. */
    fun label(l: Loc, c: Col): String = if (l != TRASH) c.label else when (c) { Col.USED -> "Deleted"; Col.WHERE -> "From"; else -> c.label }

    /** Newest first to begin with: newest used, newest deleted; what is starred in the order it was starred, the last first. */
    fun start(l: Loc) = if (l == STARRED) EuSort(SortBy.HOME, true) else EuSort(SortBy.USED, false)
    fun keys(l: Loc): List<EuSortKey<SortBy>> = (if (l == STARRED) listOf(EuSortKey(SortBy.HOME, "Last starred", directed = false)) else listOf(EuSortKey(SortBy.USED, label(l, Col.USED), startsAscending = false))) +
        columns(l).filter { it != Col.USED }.map { EuSortKey(it.sort, label(l, it), startsAscending = it != Col.SIZE && it != Col.DATE) }

    fun empty(l: Loc, phone: Boolean) = when (l) {
        RECENT -> "Nothing touched lately."
        STARRED -> "Nothing starred. A file's or folder's ⋮ › Star keeps it here, one tap away."
        else -> if (phone) "Nothing in the trash. What you delete waits here for 30 days." else "Nothing in the Trash."
    }
}

/** The host as those three places see it: it lists them, names them and follows them; everything else is the host's own. */
internal class GatheredHost(private val lib: FilesHost, private val prefs: UiPrefs) : FilesHost by lib {
    @Volatile private var theirFolders: List<Loc> = emptyList()

    override fun label(loc: Loc) = if (Gathered.isOne(loc)) Gathered.title(loc) else lib.label(loc)
    override fun crumbs(loc: Loc) = if (Gathered.isOne(loc)) listOf(Gathered.title(loc) to loc) else lib.crumbs(loc)
    override fun watch(loc: Loc, onChange: () -> Unit): AutoCloseable? = if (Gathered.isOne(loc)) null else lib.watch(loc, onChange)
    /** The folders these things are in: one changing means something here may have gone, or changed. */
    override fun changeStamp(loc: Loc): Long? = if (Gathered.isOne(loc)) theirFolders.fold(1L) { sum, l -> sum * 31 + (lib.changeStamp(l) ?: 0L) } else lib.changeStamp(loc)
    override suspend fun list(loc: Loc, showHidden: Boolean): List<Item> = when (loc) {
        // what the person took out of this list is left out (RecentHidden): the list is the system's, the files untouched
        Gathered.RECENT -> RecentHidden.shown(runCatching { lib.recent(200) }.getOrElse {
            error("Recent files can't be read: ${it.message ?: "the ${lib.deviceNoun} didn't say why"}.") }, prefs.recentHidden)
            .map { i -> if (i.used > 0) i else i.copy(used = i.modified) }.also(::follow)
        Gathered.STARRED -> starred().also(::follow)
        Gathered.TRASH -> runCatching { lib.trash?.list().orEmpty() }.getOrElse {
            // a trash that can't be read says so (it used to look empty, which reads as "everything is gone")
            error("The trash can't be read: ${it.message ?: "no reason given"}. Nothing in it has been removed.") }
            .map { t -> Item(Loc("trash", t.id), t.name, t.isDir, t.size, mime = if (t.isDir) null else lib.mimeOf(t.name), used = t.deletedAt,
                where = t.originalPath.substringBeforeLast('/').ifEmpty { "/" }) }
        else -> lib.list(loc, showHidden)
    }
    private fun follow(l: List<Item>) { theirFolders = l.mapNotNull { parentOf(it.loc) }.distinct() }

    /**
     * What is starred, as it is now: its size and dates, read from its folder. ONE THAT ISN'T THERE ANY MORE ISN'T SHOWN (Jim,
     * 2026-12-17: "if its gone it shouldnt show, dont show dead stuff"); its star is kept, for a drive put back or an Undo.
     */
    private suspend fun starred(): List<Item> {
        val read = HashMap<Loc, Map<Loc, Item>?>()
        return prefs.starred.reversed().mapNotNull { b ->
            val bare = Item(b.loc, b.label, b.isDir, mime = if (b.isDir) null else lib.mimeOf(b.label))
            val dir = parentOf(b.loc)
            if (dir == null || Virtual.isVirtual(b.loc) || lib.fullAccess == false) return@mapNotNull bare
            val there = read.getOrPut(dir) { runCatching { lib.list(dir, true).associateBy { it.loc } }.getOrNull() }
            // a folder that can't be read: on the device's own drives it isn't there; elsewhere that can't be told
            if (there == null) bare.takeIf { b.loc.root != "fs" } else there[b.loc]
        }
    }
}

/** Where [i] is, for its column: the folders down to its own ("Documents › Work"). */
internal fun whereOf(lib: FilesHost, i: Item): String = i.where ?: parentOf(i.loc)?.let { p ->
    val c = runCatching { lib.crumbs(p).map { it.first } }.getOrDefault(emptyList())
    (if (c.size > 1) c.drop(1) else c).joinToString(" › ").ifEmpty { lib.label(p) } }.orEmpty()

/** What a place does in its own way where a folder opens, changes and deletes (the trash): everything else is the screen's. */
internal class PlaceActs(
    val open: (Item) -> Unit,
    /** The menu of one or several, and the selection bar's own buttons. */
    val menu: @Composable (List<Item>, close: () -> Unit) -> Unit,
    val picked: @Composable (List<Item>, done: () -> Unit) -> Unit,
    val delete: (List<Item>) -> Unit,
    /** In the bar, and beside the count under the name. */
    val bar: @Composable (count: Int) -> Unit,
    val note: String?,
)

/**
 * THE TRASH: everything deleted through eufiles (and, on a computer, the system's Trash), restorable. A click on a name says
 * when it was deleted and where from, and offers "Put back"; one or several can be picked and put back or deleted for good.
 */
@Composable
internal fun trashActs(lib: FilesHost): PlaceActs {
    var chosen by remember { mutableStateOf<Item?>(null) }
    var forever by remember { mutableStateOf<List<Item>>(emptyList()) }
    var emptying by remember { mutableStateOf(0) }
    fun putBack(t: List<Item>) = t.forEach { lib.restoreFromTrash(it.loc.path) }
    // A tap used to offer "Put back" or "Delete for good" and nothing else (U118): the only way out was to tap beside
    // the dialog. Now there is a Cancel, and "Delete for good" is asked once more before it can't be taken back.
    chosen?.let { t ->
        AlertDialog(onDismissRequest = { chosen = null }, title = { Text(t.name) },
            text = { Text("Deleted ${ago(t.used)} from ${t.where}.") },
            confirmButton = { TextButton(onClick = { chosen = null; putBack(listOf(t)) }) { EuLabel("Put back") } },
            dismissButton = {
                TextButton(onClick = { chosen = null; forever = listOf(t) }) { EuLabel("Delete for good…", color = MaterialTheme.colorScheme.error) }
                TextButton(onClick = { chosen = null }) { EuLabel("Cancel") }
            })
    }
    if (forever.isNotEmpty()) AlertDialog(onDismissRequest = { forever = emptyList() },
        title = { Text(if (forever.size == 1) "Delete “${forever[0].name}” for good?" else "Delete ${counted(forever.size, "item")} for good?") },
        text = { Text((if (forever.size == 1) "It leaves" else "They leave") + " the trash and can't be put back after this.") },
        confirmButton = { TextButton(onClick = { val t = forever; forever = emptyList(); t.forEach { lib.deleteFromTrash(it.loc.path) } }) { EuLabel("Delete for good", color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton(onClick = { forever = emptyList() }) { EuLabel("Cancel") } })
    if (emptying > 0) AlertDialog(onDismissRequest = { emptying = 0 }, title = { Text("Empty the trash?") },
        text = { Text(counted(emptying, "item") + (if (emptying == 1) " is deleted for good. It" else " are deleted for good. They") + " can't be put back after this.") },
        confirmButton = { TextButton(onClick = { emptying = 0; lib.emptyTrash() }) { EuLabel("Empty", color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton(onClick = { emptying = 0 }) { EuLabel("Cancel") } })
    return PlaceActs(open = { chosen = it },
        menu = { t, close ->
            com.eumeter.look.EuMenuItem(text = { Text("Put back") }, onClick = { close(); putBack(t) })
            com.eumeter.look.EuMenuItem(text = { Text("Delete for good…", color = MaterialTheme.colorScheme.error) }, onClick = { close(); forever = t })
            t.singleOrNull()?.let { i -> com.eumeter.look.EuMenuItem(text = { Text("Details") }, onClick = { close(); chosen = i }) }
        },
        picked = { t, done ->
            TextButton(enabled = t.isNotEmpty(), onClick = { putBack(t); done() }) { EuLabel("Put back") }
            IconButton(enabled = t.isNotEmpty(), onClick = { forever = t }) { EuDeleteIcon("Delete for good") }
        },
        delete = { if (it.isNotEmpty()) forever = it },
        bar = { n -> if (n > 0) TextButton(onClick = { emptying = n }) { EuLabel("Empty", color = MaterialTheme.colorScheme.error) } },
        note = if (lib.deviceNoun == "phone") "emptied after 30 days" else "your system's Trash")
}

/** Recent on a phone that hasn't let eufiles see all files: what is missing, and the way to it. */
@Composable
internal fun RecentNeedsAccess(lib: FilesHost) = Column {
    Quiet("Recent files show once eufiles can see all files — Android only lists them for an app with all-files access.")
    FilledTonalButton(onClick = { lib.requestFullAccess() }, modifier = Modifier.padding(horizontal = 16.dp)) { EuLabel("Allow access to all files") }
}
