package com.eumeter.keys.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.eumeter.keys.core.Phrase
import com.eumeter.keys.core.Pieces
import com.eumeter.look.EuSelectable

/**
 * TRUSTED PEOPLE (docs/EUSAFE.md §14.28): the 24 words cut into pieces, any k of n rebuilding them. Made here from
 * a fresh unlock, shown one piece at a time (as the words are: not copyable, paper first), never kept by eusafe:
 * leaving the page lets go of them, and eusafe keeps no note that pieces were ever made.
 */
@Composable
fun PiecesPage(model: LockModel, back: () -> Unit) {
    val d = model.platform.deviceWord
    val r = model.record
    var n by remember { mutableStateOf(3) }
    var k by remember { mutableStateOf(2) }
    var pieces by remember { mutableStateOf<List<Pieces.Piece>?>(null) }
    var at by remember { mutableStateOf(0) }
    var said by remember { mutableStateOf<String?>(null) }
    var check by remember { mutableStateOf("") }
    val day = remember { java.text.SimpleDateFormat("yyyy/MM/dd", java.util.Locale.ROOT).format(java.util.Date()) }
    DisposableEffect(Unit) { onDispose { pieces?.forEach { it.wipe() } } }

    Page("Trusted people", onBack = back) {
        val made = pieces
        if (made == null) {
            Hint("Your 24 words, cut into pieces for people you trust. Enough of them together rebuild the words and can open your vault; fewer learn nothing, not even one word. " +
                "It is for the day you cannot do it yourself. Nobody is asked and nothing is sent: eusafe makes the pieces here, and you hand them over.")
            Section("How many")
            Stepper("Pieces to hand out", n, 2..15) { n = it; if (k > it) k = it }
            Stepper("Needed to rebuild the words", k, 2..n) { k = it }
            Hint(piecesMeaning(k, n))
            Section("Before you make them")
            Warning("A piece cannot be taken back. Once handed over it stands for your words for as long as this vault lives, and making new pieces later does not cancel the old ones. " +
                "Only a new vault with new words does.")
            Hint("The words alone open nothing: the people also need your vault's files" + (r?.folderLabel?.takeIf { it.isNotEmpty() }?.let { " ($it)" } ?: "") +
                ", or a $d of yours. Tell them where, or write it beside the piece.")
            Reconfirm(model, "First, show it is you: the pieces are made from your 24 words.", action = "Make the pieces") { e ->
                try { pieces = Pieces.split(e, k, n); at = 0; said = null } finally { e.fill(0) }
            }
            return@Page
        }
        val p = made[at]
        Text("Piece ${p.x} of ${p.n}", style = MaterialTheme.typography.titleMedium)
        Hint("For one person. Write these 30 words on paper with their numbers, and the line under them. Paper only: no photo, no screenshot.")
        WordGrid(p.words())
        SelectionContainer { Text("${p.says} Made $day.", style = MaterialTheme.typography.bodyMedium) }
        Fold("More", "Save this piece as a text file") {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Warning("A file can be copied without anyone noticing. Use it only to hand this piece over or to print it; then delete it here and empty the bin. Never keep two pieces in one place.")
                model.platform.SaveButton("Save piece ${p.x} as a file", "eusafe-piece-${p.x}-of-${p.n}.txt", weighty = false, enabled = true,
                    make = { pieceSheet(p, day, r?.keyId.orEmpty(), r?.folderLabel.orEmpty()).toByteArray(Charsets.UTF_8) }) { where, error ->
                    said = if (where != null) "Saved, readable by anyone who opens it: $where." else error?.let { "Not saved: $it." }
                }
            }
        }
        said?.let { Hint(it) }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (at > 0) TextButton(onClick = { at--; said = null }) { Label("Piece ${made[at - 1].x}") }
            if (at < made.size - 1) FilledTonalButton(onClick = { at++; said = null }) { Label("Written. Next: piece ${made[at + 1].x}") }
            else FilledTonalButton(onClick = { made.forEach { it.wipe() }; pieces = null; back() }) { Label("All written. Done") }
        }
        Section("Check a written piece")
        Hint("Type a piece back from its paper: eusafe says whether it was written down right. Nothing is changed.")
        WordsField(check, { check = it }, "The 30 words on the paper", minLines = 3)
        if (check.isNotBlank()) Hint(when (val got = remember(check) { Pieces.read(check) }) {
            is Pieces.Read.No -> "Not yet: ${got.why}."
            is Pieces.Read.Ok -> made.firstOrNull { it.words() == got.piece.words() }?.let { "Piece ${it.x} of ${it.n}, written down right." }
                ?: "A piece, but not one of those made just now."
        })
        Section("Start over")
        Hint("Leaving this page lets go of these pieces: eusafe keeps none of them, and no note that they were made. Pieces made again are a new set, and do not fit these.")
    }
}

internal fun piecesMeaning(k: Int, n: Int): String =
    "Any $k of the $n together can open your vault without you, so choose people who would not do that behind your back. " +
        (if (k == n) "Every piece is needed: if one is lost, the others rebuild nothing." else "${counted(n - k, "piece", "pieces")} may be lost and the words can still be rebuilt.") +
        (if (k == 2) " With 2 needed, any two of them who meet are enough." else "")

/**
 * The rebuild's line while pieces are still to come: how many people it takes, and how many are here. [k], [n]: as
 * the pieces themselves say (every piece of a set carries them); [here]: different pieces typed so far.
 */
internal fun piecesNeeded(k: Int, n: Int, here: Int): String =
    "${if (k == n) "All $n people who hold a piece are needed" else "$k of the $n people who hold a piece are needed"}, each with their own. " +
        "${counted(here, "piece is", "pieces are")} here: ${counted(k - here, "more person", "more people")} to go."

/** Said on the rebuild before any piece is typed: the device it is done on sees everything. */
internal const val PIECES_WHERE = "Whoever holds the phone or computer this is done on sees every piece typed here, and so the 24 words. " +
    "Do it together, on one that belongs to the vault's owner or their family, not on one holder's own."

/** What a piece's file says: the piece, what it is, and how it is used. Plain text, nothing but ASCII. */
internal fun pieceSheet(p: Pieces.Piece, day: String, keyId: String, folder: String): String = buildString {
    val w = p.words()
    append("eusafe: one piece of a set of recovery words\n\n")
    append("Piece ${p.x} of ${p.n}. Made $day.\n")
    append("Any ${p.k} of the ${p.n} pieces, together, rebuild the 24 recovery words of an eusafe vault.\n")
    append("This piece alone opens nothing and says nothing about those words.\n\n")
    for (i in 0 until 15) append("${(i + 1).toString().padStart(2)}. ${w[i].padEnd(12)}${(i + 16).toString().padStart(2)}. ${w[i + 15]}\n")
    append("\nHow it is used: in eusafe, on any phone or computer, choose \"I already have a vault\", then\n")
    append("\"The words were left with trusted people\", and type each piece's 30 words.\n")
    append("The vault's own files are needed too")
    if (folder.isNotEmpty()) append(" (when this was made they were kept in: ${folder.filter { it.code in 32..126 }})")
    append(".\n")
    if (keyId.isNotEmpty()) append("The vault's number: ${keyId.filter { it.code in 33..126 }.take(16)}\n")
    append("\nKeep it as you would keep a key. Never keep it with another piece.\n")
}

@Composable
private fun Stepper(label: String, value: Int, range: IntRange, onChange: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        IconAction(Icons.Outlined.Remove, "One fewer: $label", onClick = { onChange(value - 1) }, enabled = value > range.first)
        Text("$value", style = MaterialTheme.typography.titleMedium)
        IconAction(Icons.Outlined.Add, "One more: $label", onClick = { onChange(value + 1) }, enabled = value < range.last)
    }
}

/**
 * The other end: pieces typed one after the other until enough are here, then the 24 words are handed to
 * [onWords] (the page's own words field, so everything after is as if they had been typed). Closed until asked for.
 * [open], [start]: a test's (the fold open, pieces already here); the pages give neither.
 */
@Composable
fun PiecesRebuild(open: Boolean = false, start: List<Pieces.Piece> = emptyList(), onWords: (String) -> Unit) {
    var held by remember { mutableStateOf(start) }
    var text by remember { mutableStateOf("") }
    var done by remember { mutableStateOf(false) }
    DisposableEffect(Unit) { onDispose { held.forEach { it.wipe() } } }
    Fold("The words were left with trusted people", "Rebuild them from their pieces", startOpen = open) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Hint("Type one piece (its 30 words) at a time. Numbers, commas and capitals don't matter. Each is checked as it is read, and the 24 words are filled in below once enough pieces are here.")
            // HOW MANY PEOPLE IT TAKES (Jim, 2026-12-22): a piece carries it, so the page says it from the first piece on
            if (held.isEmpty()) Hint("Each trusted person holds one piece. The first piece typed says how many of them are needed.")
            // WHO SEES THE WORDS (§14.28, "one of the k cheating"): whoever runs the rebuild sees every piece, and so the words
            Hint(PIECES_WHERE)
            held.forEach { p ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    EuSelectable(Modifier.weight(1f)) { Text("Piece ${p.x} of ${p.n} is here", style = MaterialTheme.typography.bodyMedium) }
                    IconAction(Icons.Outlined.Close, "Take piece ${p.x} away again", onClick = { held = held - p; p.wipe(); done = false })
                }
            }
            val read = remember(text) { if (text.isBlank()) null else Pieces.read(text) }
            val twice = (read as? Pieces.Read.Ok)?.piece?.let { g -> held.any { it.words() == g.words() } } == true
            if (!done) {
                WordsField(text, { text = it }, if (held.isEmpty()) "The first piece" else "The next piece", minLines = 3)
                when {
                    read is Pieces.Read.No -> Hint("Not yet: ${read.why}.")
                    twice -> Hint("That piece is already here. Type another person's.")
                }
            }
            // a whole piece that reads right is taken at once: nothing to press
            LaunchedEffect(read, twice) {
                val g = (read as? Pieces.Read.Ok)?.piece ?: return@LaunchedEffect
                if (twice) return@LaunchedEffect
                held = held + g; text = ""
            }
            val first = held.firstOrNull()
            if (first != null) {
                when (val joined = remember(held) { Pieces.join(held) }) {
                    is Pieces.Joined.Ok -> {
                        LaunchedEffect(joined) {
                            val ph = Phrase(joined.entropy); joined.entropy.fill(0)
                            onWords(ph.words().joinToString(" ")); ph.wipe(); done = true
                        }
                        Hint("The 24 words are rebuilt and filled in below.")
                    }
                    is Pieces.Joined.No -> if ("are needed" in joined.why) Hint(piecesNeeded(first.k, first.n, held.map { it.x }.distinct().size))
                        else Warning(joined.why)
                }
            }
        }
    }
}
