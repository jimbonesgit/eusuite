package com.eumeter.ui.filesmanager

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.eumeter.look.EuLabel
import com.eumeter.ui.files.counted
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * PUTTING THINGS SOMEWHERE — paste, paste into a folder, a drop — one way for
 * all of them, held by the whole window (2026-11-23) so a drop on a tab or a
 * place in the side list goes the same way as Ctrl+V in a folder: a name
 * already there is asked about ([CollisionAsk], U117), the Undo is made from
 * what really landed (F1), and once undone it can be done again (redo).
 * [PasteAsks] draws the ask, once, in the window.
 */
/** How long the bar goes on saying "Pasted. Still on the clipboard". */
internal const val PASTED_BAR_MS = 10_000L

internal class Paster(private val lib: FilesHost, private val prefs: UiPrefs, private val scope: CoroutineScope) {
    /** The clipboard's setter (the window's): a paste from it empties it; a cancelled one puts it back. */
    var onClip: (Clip?) -> Unit = {}
    /**
     * ON THE SYSTEM'S CLIPBOARD COPIED FILES STAY AFTER A PASTE (Jim, 2026-12-28), to be pasted again, here or in
     * another program: [pasted] is what was just pasted from it, said in the bar for a short while, and [barGone] what the
     * bar has stopped saying. Both are the clipboard's own content as it was: once it holds anything else, neither is it.
     */
    var pasted by mutableStateOf<Clip?>(null); private set
    var barGone by mutableStateOf<Clip?>(null); private set

    /** A paste waiting on the person's answer about names already taken where it lands. */
    class Ask(val clip: Clip, val into: Loc, val ask: CollisionAsk, val fromClipboard: Boolean, val then: (PasteDone) -> Unit)
    var asking by mutableStateOf<Ask?>(null)
    var forAll by mutableStateOf(false)

    fun keeps(into: Loc) = lib.trashKeeps(into)
    fun note(text: String) { lib.lastNote = text }

    /** Why [c] can't go into [into] ("Not into itself", "Already here"), or null. */
    fun block(c: Clip, into: Loc): String? = when {
        c.items.any { it.isDir && DropRules.inside(into, it.loc) } -> "Not into itself"
        c.move && c.items.all { parentOf(it.loc) == into } -> "Already here"
        else -> null
    }

    /**
     * Put [c] into [into]. [here]: the names already there, when the screen has them (else they are listed first,
     * off the main thread). [fromClipboard]: the clipboard's paste (it is emptied); false for a drop. [then]: what
     * landed, once it has (a template's new file is renamed from there).
     */
    fun paste(c: Clip, into: Loc, here: List<String>? = null, fromClipboard: Boolean = true, then: (PasteDone) -> Unit = {}) {
        block(c, into)?.let { lib.lastNote = it; return }
        fun go(names: List<String>) {
            // A NAME ALREADY THERE IS ASKED ABOUT (U117); a copy made beside its original can only be kept both
            val clashes = CollisionAsk.clashes(c.items.map { it.name }, names,
                sameFolder = c.items.filter { parentOf(it.loc) == into }.map { it.name }.toSet(), ignoreCase = lib.deviceNoun == "phone")
            if (clashes.isEmpty()) run(c, into, emptyMap(), fromClipboard, then = then)
            else { forAll = false; asking = Ask(c, into, CollisionAsk(clashes), fromClipboard, then) }
        }
        if (here != null) go(here) else scope.launch {
            val names = withContext(Dispatchers.IO) { runCatching { listAny(lib, into, true).map { it.name } }.getOrNull() }
            if (names == null) lib.problem = "“${lib.label(into)}” can't be read, so nothing was put there." else go(names)
        }
    }

    /** The paste itself, with the answers given. */
    fun run(c: Clip, into: Loc, answers: Map<String, Collide>, fromClipboard: Boolean, fromRedo: Boolean = false, then: (PasteDone) -> Unit = {}) {
        // pasted = done with: the bar goes for a copy as for a move (the Undo bar is the answer)
        // (files that were cut are moved: nothing is left to paste. Where the window keeps the clipboard itself it is emptied, as before.)
        if (fromClipboard && lib.systemClip != null && !c.move) { pasted = c; scope.launch { kotlinx.coroutines.delay(PASTED_BAR_MS); if (pasted === c) barGone = c } }
        else if (fromClipboard) onClip(null)
        lib.paste(c.items, into, c.move, answers) { d -> pasted(c, into, answers, d, fromRedo); then(d) }
    }

    /** The Undo for a paste, made from what actually landed (never from what was asked for), and its redo. */
    private fun pasted(c: Clip, into: Loc, answers: Map<String, Collide>, d: PasteDone, fromRedo: Boolean) {
        // nothing known, nothing landed, or something already there was replaced (an Undo could not bring that back in place): no Undo
        if (!d.known || d.landed.isEmpty() || d.replaced > 0) return
        val what = if (d.landed.size == 1) "“${d.landed[0].first.name}”" else counted(d.landed.size, "item")
        // done again: the same things, from where they were, to the same place (it registers its own Undo when it lands)
        val again = { run(Clip(d.landed.map { it.first }, c.move), into, answers, fromClipboard = false, fromRedo = true) }
        if (c.move) prefs.did("Moved $what", redo = again, reRegisters = true, fromRedo = fromRedo) {
            // back where each came from, under the name it had there
            d.landed.groupBy({ parentOf(it.first.loc) }, { it.second }).forEach { (from, l) -> if (from != null) lib.paste(l, from, true) }
        }
        // undoing a copy deletes the copies: offered only where a trash keeps them, so Undo can't lose anything for good
        else if (lib.trashKeeps(into)) prefs.did("Copied $what", redo = again, reRegisters = true, fromRedo = fromRedo) { lib.trashItems(d.landed.map { it.second }) }
    }
}

/** The name-collision ask for whatever [p] is putting somewhere (U117). */
@Composable
internal fun PasteAsks(p: Paster) {
    val a = p.asking ?: return
    val name = a.ask.current
    if (name == null) { p.asking = null; p.run(a.clip, a.into, a.ask.answers, a.fromClipboard, then = a.then); return }
    val keeps = p.keeps(a.into)
    fun say(choice: Collide) {
        val next = a.ask.answer(choice, p.forAll)
        if (next.done) { p.asking = null; p.run(a.clip, a.into, next.answers, a.fromClipboard, then = a.then) }
        else p.asking = Paster.Ask(a.clip, a.into, next, a.fromClipboard, a.then)
    }
    fun cancel() {
        p.asking = null
        // the clipboard's paste waits again; a drop is simply not made
        if (a.fromClipboard) { p.onClip(a.clip); p.note("Nothing pasted: it is still waiting") } else p.note("Nothing put there")
    }
    AlertDialog(onDismissRequest = ::cancel,
        title = { Text("“$name” is already there") },
        text = { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text((if (a.clip.move) "Moving" else "Copying") + " it there: replace the one that's there, keep both (the new one becomes “" +
                name.let { n -> val dot = n.lastIndexOf('.').takeIf { it > 0 } ?: n.length; n.substring(0, dot) + " (2)" + n.substring(dot) } + "”), or skip it?")
            Text(if (keeps) "Replace sends the one that's there to the trash." else "Replace deletes the one that's there for good: there is no trash for this folder.",
                style = MaterialTheme.typography.bodySmall, color = if (keeps) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error)
            if (a.ask.others > 0) Row(Modifier.fillMaxWidth().clickable { p.forAll = !p.forAll }, verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = p.forAll, onCheckedChange = { p.forAll = it })
                Text("Do the same for the other " + counted(a.ask.others, "name") + " already there")
            }
        } },
        // three choices and a way out; they wrap onto a second line on a narrow phone (the dialog's own flow)
        confirmButton = { TextButton(onClick = { say(Collide.KEEP_BOTH) }) { EuLabel("Keep both") } },
        dismissButton = {
            TextButton(onClick = ::cancel) { EuLabel("Cancel") }
            TextButton(onClick = { say(Collide.SKIP) }) { EuLabel("Skip") }
            TextButton(onClick = { say(Collide.REPLACE) }) { EuLabel("Replace", color = MaterialTheme.colorScheme.error) }
        })
}
