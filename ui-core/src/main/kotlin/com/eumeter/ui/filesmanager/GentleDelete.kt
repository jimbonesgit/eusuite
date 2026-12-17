package com.eumeter.ui.filesmanager

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.eumeter.look.EuLabel
import com.eumeter.ui.files.counted
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * DELETING A FILE, everywhere in eufiles (Jim, 2026-12-17: "there should be a gentler delete option, it jumps to full
 * completely wipe delete, but we normally prefer archiving and tombstones"). The ordinary Delete puts it in the trash at
 * once and says so, with Undo: nothing is lost, so nothing is asked. Deleting for good is a press of its own and always
 * asked ([ForGoodDialog]), and so is a delete where no trash can keep the thing: it never quietly becomes a wipe.
 * eumeter's own things are eumeter's to archive or delete (RecordAsk); none of them comes here.
 */
internal class Deleter(private val lib: FilesHost, private val prefs: UiPrefs) {
    /** Asked before it is done: what, and whether that is because there is no trash for it. */
    var asking by mutableStateOf<Pair<List<Item>, Boolean>?>(null)
    /** Run once the answer is yes: until then what was selected stays selected, so a no changes nothing. */
    private var onYes: () -> Unit = {}

    fun delete(t: List<Item>, onYes: () -> Unit = {}) {
        if (t.isEmpty()) return
        val (kept, not) = t.partition { lib.trashKeeps(it.loc) }
        if (kept.isNotEmpty()) toTrash(kept)
        if (not.isNotEmpty()) { this.onYes = onYes; asking = not to true } else onYes()
    }

    fun forGood(t: List<Item>, onYes: () -> Unit = {}) { if (t.isNotEmpty()) { this.onYes = onYes; asking = t to false } }
    internal fun yes() { val t = asking?.first ?: return; asking = null; onYes(); wipe(t) }

    /** To the trash, with an Undo for what really went (a delete that failed half-way offers back only the half that left). */
    fun toTrash(t: List<Item>, fromRedo: Boolean = false) {
        val bin = lib.trash
        lib.trashItems(t) { gone ->
            if (bin != null && gone.isNotEmpty()) prefs.did("Moved " + (if (gone.size == 1) "“${gone[0].name}”" else counted(gone.size, "item")) + " to the trash",
                redo = { toTrash(gone, fromRedo = true) }, reRegisters = true, fromRedo = fromRedo) {
                CoroutineScope(Dispatchers.IO).launch {
                    val l = runCatching { bin.list() }.getOrElse { lib.problem = "Couldn't read the trash to put it back: ${it.message ?: "it can't be read"}."; emptyList() }
                    gone.forEach { i -> l.filter { it.from == trashKey(i.loc) }.maxByOrNull { it.deletedAt }?.let { lib.restoreFromTrash(it.id) } }
                }
            }
        }
    }

    private fun wipe(t: List<Item>) = lib.deleteForever(t) { gone ->
        if (gone.isNotEmpty()) lib.lastNote = "Deleted " + (if (gone.size == 1) "“${gone[0].name}”" else counted(gone.size, "item")) + " for good" }
}

/** What a trash remembers a deleted thing by: its path, or the place of one that has none ([com.eumeter.ui.files.core.TrashItem.from]). */
fun trashKey(loc: Loc): String = if (loc.root == "fs") loc.path else loc.root + "|" + loc.path

@Composable
internal fun rememberDeleter(lib: FilesHost, prefs: UiPrefs): Deleter = remember(lib, prefs) { Deleter(lib, prefs) }

/** The one question about deleting a file: only ever put before something that can't be put back. */
@Composable
internal fun ForGoodDialog(d: Deleter) {
    val (t, noTrash) = d.asking ?: return
    val one = t.size == 1
    val folders = t.count { it.isDir }
    AlertDialog(onDismissRequest = { d.asking = null },
        title = { Text("Delete " + (if (one) "“${t[0].name}”" else counted(t.size, "item")) + " for good?") },
        text = { Text(listOf(
            if (noTrash) "There is no trash here to keep " + (if (one) "it" else "them") + "." else "",
            if (one) "It is gone at once and can't be put back." else "They are gone at once and can't be put back.",
            when { folders == 0 -> ""; one -> "The folder goes with everything in it."
                folders == t.size -> "The folders go with everything in them."
                else -> counted(folders, "folder") + " among them " + (if (folders == 1) "goes" else "go") + " with everything inside." },
            if (one || t.size > 8) "" else "\n" + t.joinToString("\n") { "• " + it.name },
        ).filter { it.isNotEmpty() }.joinToString(" ")) },
        // the one filled button: FAMILY_UI §10, irreversible
        confirmButton = { androidx.compose.material3.Button(onClick = { d.yes() },
            colors = androidx.compose.material3.ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error, contentColor = MaterialTheme.colorScheme.onError)) {
            EuLabel("Delete for good") } },
        dismissButton = { TextButton(onClick = { d.asking = null }) { EuLabel("Cancel") } })
}
