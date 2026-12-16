package com.eumeter.eusync.desktop

import androidx.compose.foundation.clickable
import com.eumeter.look.EuLabel
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import com.eumeter.eusync.core.ConflictSet

/**
 * THE CONFLICTS AREA on the desktop — a port of the phone's ConflictsScreen
 * (eusync/ConflictsScreen.kt), which is the spec.
 *
 * What was here before was the design the phone REPLACED: a list of
 * filenames inside each room's card, with "open these and keep what you
 * want" as the advice, and a "Done with these" button. That button was also
 * broken, in the way that matters most — it cleared eusync's REMEMBERED LIST
 * of conflict paths and nothing else. The conflict files stayed on disk, so
 * the next sync found them and put the list straight back; and if a sync did
 * not run, the user was simply told the conflicts were gone while both
 * versions of their file sat there unresolved. A button whose only effect is
 * to hide the problem is worse than no button.
 *
 * So this follows the phone's rules instead:
 *  - it SCANS THE FOLDERS, never a remembered list. The file on disk is the
 *    truth, so "nothing to sort out" here means the folders genuinely hold
 *    no conflict copies;
 *  - resolving edits the REAL text. The user ticks the lines that belong and
 *    the file is written exactly that way — no merge markers are ever left
 *    in the document for someone to clean up;
 *  - the junk goes. Once a decision is made the conflict copy is deleted,
 *    because a resolved conflict that leaves its copy behind is just a
 *    conflict you will find again next month.
 */
@Composable
internal fun ConflictsSection(
    items: List<ConflictSet.Item>,
    scanning: Boolean,
    onRescan: () -> Unit,
    /** Write [text] to the original path and delete the conflict copy. */
    onResolve: (ConflictSet.Item, String) -> Unit,
    /** Delete a conflict copy without touching the original. */
    onDiscardCopy: (ConflictSet.Item) -> Unit,
) {
    var open by remember { mutableStateOf<String?>(null) }

    val needing = items.filter { it.needsChoice }
    val survivors = items.filter { it.soleSurvivor }
    val unreadable = items.filter { it.unreadable && !it.soleSurvivor }
    val healing = items.filter { it.mergeEngineHealed }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp2p())) {
        // ── The headline ────────────────────────────────────────────────
        // Tidying already happened during the sync that found these, so
        // anything still listed genuinely needs a person. There is no
        // "sweep" button because there is nothing left that is safe to
        // sweep blindly — that work is done, automatically, every run.
        Card {
            // A rescan CONFIRMS the list; it never hides it (phone rule).
            if (scanning && items.isNotEmpty()) {
                Muted("Checking every room again…")
            }
            when {
                scanning && items.isEmpty() -> Text("Checking every room…", color = Eu.OnSurfaceWarm)
                // Record snapshots the merge engine settles on its own are
                // NOT "to sort out" — with only those present, the headline
                // stays calm and the quiet card below explains them.
                needing.isEmpty() && survivors.isEmpty() -> {
                    Text(
                        "Nothing to sort out.",
                        style = MaterialTheme.typography.titleSmall,
                        color = Eu.OnSurfaceWarm,
                    )
                    Muted(
                        "Every room's folder was read, file by file. Duplicate " +
                            "copies and eusync's own logs are tidied away on each " +
                            "sync, so anything that appears here is something only " +
                            "you can answer.",
                    )
                }
                else -> {
                    Text(
                        buildString {
                            if (needing.isNotEmpty()) append("${needing.size} to decide")
                            if (needing.isNotEmpty() && survivors.isNotEmpty()) append(" · ")
                            if (survivors.isNotEmpty()) append("${survivors.size} went missing")
                        },
                        style = MaterialTheme.typography.titleSmall,
                        color = Eu.OnSurfaceWarm,
                    )
                    Muted(
                        "Nothing here has been deleted, and nothing will be without " +
                            "you saying so. Each one is either a file with two " +
                            "versions to choose between, or a file that vanished and " +
                            "can be brought back.",
                    )
                }
            }
            TextButton(onClick = onRescan) { EuLabel("Check again") }
        }

        // ── The decisions ───────────────────────────────────────────────
        needing.forEach { item ->
            val isOpen = open == item.conflictPath
            Card {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { open = if (isOpen) null else item.conflictPath },
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            item.originalPath.substringAfterLast('/'),
                            style = MaterialTheme.typography.titleSmall,
                            color = Eu.OnSurfaceWarm,
                        )
                        // WHAT IT IS, before anything else. A filename is not
                        // an explanation, and nobody can choose between two
                        // versions of a file they cannot identify.
                        Muted(item.what)
                        Muted(item.whereText)
                        // WHY there are two, in one sentence, naming the other
                        // side and both times — "which is newer" is the first
                        // thing anyone asks.
                        Text(
                            buildString {
                                append("Two versions exist: the one here")
                                if (item.originalWhenMs > 0L) {
                                    append(" (").append(whenText(item.originalWhenMs)).append(")")
                                }
                                append(", and one ")
                                append(
                                    if (item.theirDevice.isNotBlank()) {
                                        "from ${item.theirDevice}"
                                    } else {
                                        "that arrived from another device"
                                    },
                                )
                                if (item.whenMs > 0L) {
                                    append(" (").append(whenText(item.whenMs)).append(")")
                                }
                                append(". Both were kept — nothing was lost.")
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = Eu.OnSurfaceWarm,
                            modifier = Modifier.padding(top = 4.dp2p()),
                        )
                        // WHAT DIFFERS, in shape, before opening.
                        val shape = remember(item.conflictPath) {
                            if (!item.isText) "not a text file — one version or the other"
                            // Too large to compare line by line: say THAT,
                            // with plain sizes. The capped diff's coarse
                            // pieces read as "they agree on 2 lines,
                            // 300,000 differ" — a measurement artifact
                            // presented as fact (Jim, alarmed).
                            else if (ConflictSet.lineDiffIsCoarse(item.mine ?: "", item.theirs ?: "")) {
                                val a = (item.mine ?: "").lines().size
                                val b = (item.theirs ?: "").lines().size
                                "Too large to compare line by line — " +
                                    "$a ${lines(a)} here, $b in the other copy."
                            } else {
                                val p = ConflictSet.piecesOf(item.mine ?: "", item.theirs ?: "")
                                val here = p.filter { it.side == ConflictSet.Side.MINE }
                                    .sumOf { it.lines.size }
                                val there = p.filter { it.side == ConflictSet.Side.THEIRS }
                                    .sumOf { it.lines.size }
                                val same = p.filter { it.side == ConflictSet.Side.BOTH }
                                    .sumOf { it.lines.size }
                                when {
                                    here > 0 && there > 0 ->
                                        "They agree on $same ${lines(same)}. " +
                                            "$here ${lines(here)} only here, " +
                                            "$there only in the other."
                                    here > 0 ->
                                        "The other copy is missing $here " +
                                            "${lines(here)} this one has."
                                    there > 0 ->
                                        "The other copy has $there extra " +
                                            "${lines(there)} this one doesn't."
                                    else -> "The text is identical."
                                }
                            }
                        }
                        Text(
                            shape,
                            style = MaterialTheme.typography.labelSmall,
                            color = Eu.OnSurfaceMuted,
                            modifier = Modifier.padding(top = 2.dp2p()),
                        )
                        // THE STAKES. If eumeter rewrites this file from the
                        // record anyway, choosing "wrong" costs nothing — and
                        // that turns a frightening decision into a trivial one.
                        Muted(
                            if (item.regenerated) {
                                "eumeter rebuilds this file from your record, so " +
                                    "whichever you keep, the next backup will write " +
                                    "it fresh. Nothing here is permanent."
                            } else {
                                "Whatever you keep becomes the file. The other " +
                                    "version is discarded."
                            },
                        )
                    }
                    Text(
                        if (isOpen) "Close" else "Resolve",
                        style = MaterialTheme.typography.labelMedium,
                        color = Eu.AmberGlow,
                    )
                }
                if (isOpen) {
                    ConflictResolver(
                        item = item,
                        onKeep = { text -> onResolve(item, text); open = null },
                        onDiscardCopy = { onDiscardCopy(item); open = null },
                    )
                }
            }
        }

        // ── Record snapshots the merge engine settles itself ────────────
        // data.json is DERIVED state — rebuilt from the per-writer journals
        // by the merge engine, which reads conflict copies of it alongside
        // the real file and folds them in on its own. Showing one as a
        // "hundreds of thousands of lines differ, choose" decision was
        // terrifying and wrong: neither whole file is the right answer, the
        // MERGE of them is, and it happens automatically. Said quietly, so
        // a copy sitting here between backups doesn't read as damage.
        if (healing.isNotEmpty()) {
            Card {
                Text(
                    if (healing.size == 1) "One record snapshot has two copies"
                    else "${healing.size} record snapshots have two copies",
                    style = MaterialTheme.typography.titleSmall,
                    color = Eu.OnSurfaceWarm,
                )
                Muted(
                    "Normal after devices sync out of step for a while: both " +
                        "kept writing, so both versions were kept. Nothing is " +
                        "lost and there is nothing to decide — eumeter's merge " +
                        "engine combines the two automatically, and the phone's " +
                        "next backup tidies the extra copy away.",
                )
                healing.forEach { item ->
                    Muted("${item.conflictPath} — ${item.whereText}")
                }
            }
        }

        // ── Copies whose original is gone ───────────────────────────────
        // NOT leftovers. The original is missing, so this copy is the last
        // surviving version of that file — the case where it matters most,
        // and the one thing that must never be swept. Putting it back is
        // offered; deleting it is not offered at all.
        if (survivors.isNotEmpty()) {
            Card {
                Text(
                    "Files that went missing",
                    style = MaterialTheme.typography.titleSmall,
                    color = Eu.OnSurfaceWarm,
                )
                Muted(
                    "eusync had kept a second copy of each of these, and then the " +
                        "original disappeared — removed or renamed somewhere else, " +
                        "and that change reached here. The copy below is all that " +
                        "survives of what it said.",
                )
                // LEAN TOWARDS RESTORING. A file vanishing is far more often a
                // fault — a bad sync, a mis-tap, a half-finished rename — than
                // a considered decision. The wording and the emphasis should
                // reflect that, so the safe path is the obvious one and losing
                // something takes a deliberate act.
                Muted(
                    "Most of the time this is a mistake rather than something " +
                        "meant, so nothing has been deleted and restoring is the " +
                        "safe answer — it brings the file back everywhere. Only " +
                        "clear a copy if you know the file was meant to go.",
                )
                survivors.forEach { item ->
                    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp2p())) {
                        Text(
                            item.originalPath.substringAfterLast('/'),
                            style = MaterialTheme.typography.titleSmall,
                            color = Eu.OnSurfaceWarm,
                        )
                        Muted(item.what)
                        Muted(item.whereText)
                        if (item.whenMs > 0L) {
                            Muted("This copy was written ${whenText(item.whenMs)}")
                        }
                        // A PEEK at the content. "Restore or discard" is
                        // unanswerable without knowing what is in it.
                        item.theirs?.takeIf { it.isNotBlank() }?.let { body ->
                            val preview = body.lineSequence()
                                .filter { it.isNotBlank() }
                                .take(4)
                                .joinToString("\n")
                            val total = body.lineSequence().count { it.isNotBlank() }
                            Text(
                                preview,
                                style = MaterialTheme.typography.bodySmall,
                                fontFamily = FontFamily.Monospace,
                                color = Eu.OnSurfaceMuted,
                                modifier = Modifier.padding(top = 4.dp2p(), start = 8.dp2p()),
                            )
                            if (total > 4) {
                                Muted("…and ${total - 4} more ${lines(total - 4)}")
                            }
                        }
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp2p()),
                            modifier = Modifier.padding(top = 4.dp2p()),
                        ) {
                            TextButton(onClick = { onResolve(item, item.theirs ?: "") }) {
                                EuLabel("Bring it back", color = Eu.AmberGlow)
                            }
                            // Quiet, and phrased so it cannot be picked by
                            // accident on the way past — discarding here is the
                            // only irreversible act on this screen.
                            TextButton(onClick = { onDiscardCopy(item) }) {
                                EuLabel(
                                    "I deleted it on purpose",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Eu.OnSurfaceMuted,
                                )
                            }
                        }
                    }
                }
            }
        }

        // ── Files that could not be read ────────────────────────────────
        // Reported, never acted on: an unreadable file says nothing about its
        // content, so concluding anything from it would be a guess.
        if (unreadable.isNotEmpty()) {
            Card {
                Text(
                    "Couldn't be read",
                    style = MaterialTheme.typography.titleSmall,
                    color = Eu.OnSurfaceWarm,
                )
                Muted(
                    "eusync could not open these, so it has drawn no conclusion " +
                        "and changed nothing. Usually a permissions problem or a " +
                        "file that moved mid-check — try again.",
                )
                unreadable.forEach { item ->
                    Text(
                        "${item.roomName} · ${item.conflictPath}",
                        style = MaterialTheme.typography.bodySmall,
                        color = Eu.OnSurfaceMuted,
                    )
                }
            }
        }
    }
}

/** The surface every block on this screen sits on — the phone's SectionCard. */
@Composable
private fun Card(content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp2p()),
        color = Eu.SurfaceDark,
    ) {
        Column(
            Modifier.padding(14.dp2p()),
            verticalArrangement = Arrangement.spacedBy(6.dp2p()),
            content = content,
        )
    }
}

/** The phone's Hint: the quiet explanatory line under a heading. */
@Composable
private fun Muted(text: String) {
    Text(text, style = MaterialTheme.typography.labelSmall, color = Eu.OnSurfaceMuted)
}

private fun lines(n: Int) = if (n == 1) "line" else "lines"

/** "26 Aug, 14:03" — a date a person can place, not a raw stamp. */
private fun whenText(ms: Long): String = runCatching {
    java.text.SimpleDateFormat(com.eumeter.look.EuClock.pattern("yyyy/MM/dd HH:mm", "yyyy/MM/dd"), java.util.Locale.getDefault())
        .format(java.util.Date(ms))
}.getOrDefault("")

/**
 * One conflict, as a list of choices.
 *
 * Agreed text is shown plainly because it is not in question. Each side's own
 * lines get a tick box, starting ticked — keeping everything is the only
 * default that cannot lose writing. Unticking a piece removes exactly that
 * text from what will be saved, and the preview shows the real file as it
 * will be written.
 */
@Composable
private fun ConflictResolver(
    item: ConflictSet.Item,
    onKeep: (String) -> Unit,
    onDiscardCopy: () -> Unit,
) {
    val mine = item.mine ?: ""
    val theirs = item.theirs ?: ""
    // Name the other side whenever the record can. "the other copy" is what
    // you fall back to when nobody recorded who wrote it — never the default.
    val otherSide = item.theirDevice.takeIf { it.isNotBlank() } ?: "the other copy"

    if (!item.isText) {
        // Not text: there are no lines to pick, so it is one version or the
        // other. Saying so plainly beats pretending to offer a merge.
        Muted("This isn't a text file, so it's one version or the other.")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp2p())) {
            TextButton(onClick = { onKeep(mine) }) { EuLabel("Keep the one here") }
            TextButton(onClick = { onKeep(theirs) }) { EuLabel("Keep $otherSide's") }
        }
        return
    }

    var pieces by remember(item.conflictPath) {
        mutableStateOf(ConflictSet.piecesOf(mine, theirs))
    }
    val result = ConflictSet.applyChoices(pieces)

    Muted(
        "The whole file is below. Plain grey lines are in both versions and " +
            "stay. Only the boxed lines differ — tick the ones that belong. " +
            "Everything is ticked to begin with, so nothing is lost unless " +
            "you choose to drop it.",
    )
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp2p())) {
        TextButton(onClick = { pieces = ConflictSet.keepEverything(pieces) }) {
            EuLabel("All of it")
        }
        TextButton(onClick = {
            pieces = ConflictSet.keepOnly(pieces, ConflictSet.Side.MINE)
        }) { EuLabel("Only this device's") }
        TextButton(onClick = {
            pieces = ConflictSet.keepOnly(pieces, ConflictSet.Side.THEIRS)
        }) { EuLabel("Only $otherSide's") }
    }

    Column(
        Modifier
            .fillMaxWidth()
            .heightIn(max = 320.dp2p())
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(2.dp2p()),
    ) {
        pieces.forEachIndexed { i, piece ->
            when (piece.side) {
                // Agreed text: shown so the differences have something to sit
                // in — a decision made out of context is a guess. Long
                // untouched stretches collapse to a count, because pages of
                // identical text bury the very lines being decided.
                ConflictSet.Side.BOTH -> {
                    val ls = piece.lines
                    val long = ls.size > 6
                    val head = if (long) ls.take(3) else ls
                    val tail = if (long) ls.takeLast(3) else emptyList()
                    head.forEach { line ->
                        Text(
                            line.ifBlank { " " },
                            style = MaterialTheme.typography.bodySmall,
                            fontFamily = FontFamily.Monospace,
                            color = Eu.OnSurfaceMuted,
                            modifier = Modifier.padding(start = 34.dp2p()),
                        )
                    }
                    if (long) {
                        Text(
                            "⋮  ${ls.size - 6} more ${lines(ls.size - 6)} " +
                                "both versions agree on",
                            style = MaterialTheme.typography.labelSmall,
                            color = Eu.OnSurfaceMuted,
                            modifier = Modifier.padding(
                                start = 34.dp2p(), top = 2.dp2p(), bottom = 2.dp2p(),
                            ),
                        )
                        tail.forEach { line ->
                            Text(
                                line.ifBlank { " " },
                                style = MaterialTheme.typography.bodySmall,
                                fontFamily = FontFamily.Monospace,
                                color = Eu.OnSurfaceMuted,
                                modifier = Modifier.padding(start = 34.dp2p()),
                            )
                        }
                    }
                }
                else -> {
                    val label =
                        if (piece.side == ConflictSet.Side.MINE) "only here"
                        else "only in $otherSide"
                    Surface(
                        color = Eu.SurfaceElevated,
                        shape = RoundedCornerShape(8.dp2p()),
                        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp2p()),
                    ) {
                        Row(
                            verticalAlignment = Alignment.Top,
                            modifier = Modifier.padding(6.dp2p()),
                        ) {
                            Checkbox(
                                checked = piece.chosen,
                                onCheckedChange = { on ->
                                    pieces = pieces.toMutableList().also {
                                        it[i] = piece.copy(chosen = on)
                                    }
                                },
                                colors = CheckboxDefaults.colors(checkedColor = Eu.AmberGlow),
                            )
                            Column(Modifier.weight(1f)) {
                                Text(
                                    label,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Eu.AmberGlow,
                                )
                                piece.lines.forEach { line ->
                                    Text(
                                        line.ifBlank { " " },
                                        style = MaterialTheme.typography.bodySmall,
                                        fontFamily = FontFamily.Monospace,
                                        color = Eu.OnSurfaceWarm,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    Muted("The file will be saved exactly as shown above.")
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp2p())) {
        TextButton(onClick = { onKeep(result) }) {
            EuLabel("Save this", color = Eu.AmberGlow)
        }
        TextButton(onClick = onDiscardCopy) {
            EuLabel("Discard the copy", color = Eu.WarmError)
        }
    }
}
