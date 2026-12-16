package com.eumeter.eusync

import androidx.compose.foundation.background
import com.eumeter.look.EuLabel
import com.eumeter.look.EuTopBar
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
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
import androidx.compose.ui.unit.dp
import com.eumeter.eusync.core.ConflictSet

/**
 * THE CONFLICTS AREA — one place where every kept-both-versions file in
 * every room can be found, decided, and swept.
 *
 * Before this, a conflict copy was a filename in a list inside one room's
 * screen, with "open them in a file browser" as the advice. That buries
 * them: you have to already know a conflict happened, know which room it
 * was in, and then leave eusync to do anything about it. Conflicts that are
 * hard to find do not get resolved — they accumulate.
 *
 * The rules this screen follows:
 *  - it SCANS THE FOLDERS, never a log. A log can be cleared or lost; the
 *    file on disk is the truth, so "no conflicts" here means the folders
 *    genuinely hold none;
 *  - resolving edits the REAL text. The user ticks the lines that belong
 *    and the file is written exactly that way — no merge markers are ever
 *    put into the document for someone to clean up afterwards;
 *  - the junk goes. Once a decision is made the conflict copy is deleted,
 *    because a resolved conflict that leaves its copy behind is just a
 *    conflict you will find again next month.
 */
@Composable
internal fun ConflictsScreen(
    items: List<ConflictSet.Item>,
    scanning: Boolean,
    busy: String?,
    error: String?,
    onRescan: () -> Unit,
    /** Write [text] to the original path and delete the conflict copy. */
    onResolve: (ConflictSet.Item, String) -> Unit,
    /** Delete a conflict copy without touching the original. */
    onDiscardCopy: (ConflictSet.Item) -> Unit,
    onBack: () -> Unit,
) {
    var open by remember { mutableStateOf<String?>(null) }

    // THE FAMILY'S PAGE (docs/FAMILY_UI.md): the bar with its back arrow
    // stays put, the content scrolls under it in the 16 dp gutter. (The
    // body below keeps its old indent on purpose — one less thing moved.)
    Column(Modifier.fillMaxSize().background(EuColors.BackgroundDeep).safeDrawingPadding()) {
    EuTopBar("Conflicts", onBack = onBack)
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {

        StatusLines(busy, error)

        val needing = items.filter { it.needsChoice }
        val survivors = items.filter { it.soleSurvivor }
        val unreadable = items.filter { it.unreadable && !it.soleSurvivor }
        val healing = items.filter { it.mergeEngineHealed }

        // ── The headline ────────────────────────────────────────────────
        // Tidying already happened during the sync that found these, so
        // anything still listed genuinely needs a person. There is no
        // "sweep" button because there is nothing left that is safe to
        // sweep blindly — that work is done, automatically, every run.
        SectionCard {
            // A rescan CONFIRMS the list; it never hides it. The sync run
            // that found these already counted them — blanking the screen
            // to "Checking every room…" every time it opened made it look
            // as though nothing was known until you asked (2026-09-21).
            if (scanning && items.isNotEmpty()) {
                Hint("Checking every room again…")
            }
            when {
                scanning && items.isEmpty() -> Text("Checking every room…")
                // Record snapshots the merge engine settles on its own are
                // NOT "to sort out" — with only those present the headline
                // stays calm; the quiet card below explains them.
                needing.isEmpty() && survivors.isEmpty() -> {
                    Text(
                        "Nothing to sort out.",
                        style = MaterialTheme.typography.titleMedium,
                        color = EuColors.OnSurfaceWarm,
                    )
                    Hint(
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
                            if (survivors.isNotEmpty()) {
                                append("${survivors.size} went missing")
                            }
                        },
                        style = MaterialTheme.typography.titleMedium,
                        color = EuColors.OnSurfaceWarm,
                    )
                    Hint(
                        "Nothing here has been deleted, and nothing will be without " +
                            "you saying so. Each one is either a file with two " +
                            "versions to choose between, or a file that vanished and " +
                            "can be brought back.",
                    )
                }
            }
            TextButton(onClick = onRescan) { EuLabel("Check again") }
        }

        // ── Record snapshots the merge engine settles itself ────────────
        // data.json is DERIVED state — rebuilt from the per-writer journals
        // by the merge engine, which reads conflict copies of it alongside
        // the real file and folds them in on its own; the next backup
        // tidies the copy away. Never a decision — neither whole file is
        // the right answer, the MERGE of them is.
        if (healing.isNotEmpty()) {
            SectionCard {
                Text(
                    if (healing.size == 1) "One record snapshot has two copies"
                    else "${healing.size} record snapshots have two copies",
                    style = MaterialTheme.typography.titleSmall,
                )
                Hint(
                    "Normal after devices sync out of step for a while: both " +
                        "kept writing, so both versions were kept. Nothing is " +
                        "lost and there is nothing to decide — eumeter's merge " +
                        "engine combines the two automatically, and the next " +
                        "backup tidies the extra copy away.",
                )
                healing.forEach { item ->
                    Hint("${item.conflictPath} — ${item.whereText}")
                }
            }
        }

        // ── The decisions ───────────────────────────────────────────────
        needing.forEach { item ->
            val isOpen = open == item.conflictPath
            SectionCard {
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
                        )
                        // WHAT IT IS, before anything else. A filename is
                        // not an explanation, and nobody can choose between
                        // two versions of a file they cannot identify.
                        Hint(item.what)
                        Hint(item.whereText)
                        // WHY there are two, in one sentence, naming the
                        // other side and both times — "which is newer" is
                        // the first thing anyone asks.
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
                            color = EuColors.OnSurfaceWarm,
                            modifier = Modifier.padding(top = 4.dp),
                        )
                        // WHAT DIFFERS, in shape, before opening.
                        val shape = remember(item.conflictPath) {
                            if (!item.isText) "not a text file — one version or the other"
                            // Too large to compare line by line: say THAT,
                            // with plain sizes — the capped diff's coarse
                            // pieces must never be presented as a precise
                            // measurement.
                            else if (ConflictSet.lineDiffIsCoarse(item.mine ?: "", item.theirs ?: "")) {
                                val a = (item.mine ?: "").lines().size
                                val b = (item.theirs ?: "").lines().size
                                "Too large to compare line by line — " +
                                    "$a ${lines(a)} here, $b in the other copy."
                            } else {
                                val p = ConflictSet.piecesOf(
                                    item.mine ?: "", item.theirs ?: "",
                                )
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
                            color = EuColors.OnSurfaceMuted,
                            modifier = Modifier.padding(top = 2.dp),
                        )
                        // THE STAKES. If eumeter rewrites this file from the
                        // record anyway, choosing "wrong" costs nothing —
                        // and that turns a frightening decision into a
                        // trivial one.
                        Hint(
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
                        color = EuColors.AmberGlow,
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

        // ── Copies whose original is gone ───────────────────────────────
        // NOT leftovers. The original is missing, so this copy is the last
        // surviving version of that file — the case where it matters most,
        // and the one thing that must never be swept. Putting it back is
        // offered; deleting it is not offered at all.
        if (survivors.isNotEmpty()) {
            SectionCard {
                Text(
                    "Files that went missing",
                    style = MaterialTheme.typography.titleMedium,
                    color = EuColors.OnSurfaceWarm,
                )
                Hint(
                    "eusync had kept a second copy of each of these, and then the " +
                        "original disappeared — removed or renamed somewhere else, " +
                        "and that change reached here. The copy below is all that " +
                        "survives of what it said.",
                )
                // LEAN TOWARDS RESTORING. A file vanishing is far more often
                // a fault — a bad sync, a mis-tap, a half-finished rename —
                // than a considered decision. The wording and the emphasis
                // should reflect that, so the safe path is the obvious one
                // and losing something takes a deliberate act.
                Hint(
                    "Most of the time this is a mistake rather than something " +
                        "meant, so nothing has been deleted and restoring is the " +
                        "safe answer — it brings the file back everywhere. Only " +
                        "clear a copy if you know the file was meant to go.",
                )
                survivors.forEach { item ->
                    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                        Text(
                            item.originalPath.substringAfterLast('/'),
                            style = MaterialTheme.typography.titleSmall,
                        )
                        Hint(item.what)
                        Hint(item.whereText)
                        if (item.whenMs > 0L) {
                            Hint("This copy was written ${whenText(item.whenMs)}")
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
                                color = EuColors.OnSurfaceMuted,
                                modifier = Modifier.padding(top = 4.dp, start = 8.dp),
                            )
                            if (total > 4) {
                                Hint("…and ${total - 4} more ${lines(total - 4)}")
                            }
                        }
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.padding(top = 4.dp),
                        ) {
                            TextButton(onClick = { onResolve(item, item.theirs ?: "") }) {
                                EuLabel("Bring it back", color = EuColors.AmberGlow)
                            }
                            // Quiet, and phrased so it cannot be picked by
                            // accident on the way past — discarding here is
                            // the only irreversible act on this screen.
                            TextButton(onClick = { onDiscardCopy(item) }) {
                                EuLabel(
                                    "I deleted it on purpose",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = EuColors.OnSurfaceMuted,
                                )
                            }
                        }
                    }
                }
            }
        }

        // ── Files that could not be read ────────────────────────────────
        // Reported, never acted on: an unreadable file says nothing about
        // its content, so concluding anything from it would be a guess.
        if (unreadable.isNotEmpty()) {
            SectionCard {
                Text("Couldn't be read", style = MaterialTheme.typography.titleMedium)
                Hint(
                    "eusync could not open these, so it has drawn no conclusion " +
                        "and changed nothing. Usually a permissions problem or a " +
                        "file that moved mid-check — try again.",
                )
                unreadable.forEach { item ->
                    Text(
                        "${item.roomName} · ${item.conflictPath}",
                        style = MaterialTheme.typography.bodySmall,
                        color = EuColors.OnSurfaceMuted,
                    )
                }
            }
        }

        Spacer(Modifier.height(24.dp))
    }
    }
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
 * Agreed text is shown plainly because it is not in question. Each side's
 * own lines get a tick box, starting ticked — keeping everything is the
 * only default that cannot lose writing. Unticking a piece removes exactly
 * that text from what will be saved, and the preview shows the real file
 * as it will be written.
 */
@Composable
private fun ConflictResolver(
    item: ConflictSet.Item,
    onKeep: (String) -> Unit,
    onDiscardCopy: () -> Unit,
) {
    val mine = item.mine ?: ""
    val theirs = item.theirs ?: ""
    // Name the other side whenever the record can. "incoming" is what you
    // fall back to when nobody recorded who wrote it — never the default.
    val otherSide = item.theirDevice.takeIf { it.isNotBlank() } ?: "the other copy"

    if (!item.isText) {
        // Not text: there are no lines to pick, so it is one version or the
        // other. Saying so plainly beats pretending to offer a merge.
        Hint("This isn't a text file, so it's one version or the other.")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(onClick = { onKeep(mine) }) { EuLabel("Keep the one here") }
            TextButton(onClick = { onKeep(theirs) }) { EuLabel("Keep $otherSide's") }
        }
        return
    }

    var pieces by remember(item.conflictPath) {
        mutableStateOf(ConflictSet.piecesOf(mine, theirs))
    }
    val result = ConflictSet.applyChoices(pieces)

    Hint(
        "The whole file is below. Plain grey lines are in both versions and " +
            "stay. Only the boxed lines differ — tick the ones that belong. " +
            "Everything is ticked to begin with, so nothing is lost unless " +
            "you choose to drop it.",
    )
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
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
            .heightIn(max = 320.dp)
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        pieces.forEachIndexed { i, piece ->
            when (piece.side) {
                // Agreed text: shown so the differences have something to
                // sit in — a decision made out of context is a guess. Long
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
                            color = EuColors.OnSurfaceMuted,
                            modifier = Modifier.padding(start = 34.dp),
                        )
                    }
                    if (long) {
                        Text(
                            "⋮  ${ls.size - 6} more ${lines(ls.size - 6)} both versions agree on",
                            style = MaterialTheme.typography.labelSmall,
                            color = EuColors.OnSurfaceMuted,
                            modifier = Modifier.padding(start = 34.dp, top = 2.dp, bottom = 2.dp),
                        )
                        tail.forEach { line ->
                            Text(
                                line.ifBlank { " " },
                                style = MaterialTheme.typography.bodySmall,
                                fontFamily = FontFamily.Monospace,
                                color = EuColors.OnSurfaceMuted,
                                modifier = Modifier.padding(start = 34.dp),
                            )
                        }
                    }
                }
                else -> {
                    val label =
                        if (piece.side == ConflictSet.Side.MINE) "only here"
                        else "only in $otherSide"
                    Surface(
                        color = EuColors.SurfaceElevated,
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.Top,
                            modifier = Modifier.padding(6.dp),
                        ) {
                            Checkbox(
                                checked = piece.chosen,
                                onCheckedChange = { on ->
                                    pieces = pieces.toMutableList().also {
                                        it[i] = piece.copy(chosen = on)
                                    }
                                },
                                colors = CheckboxDefaults.colors(
                                    checkedColor = EuColors.AmberGlow,
                                ),
                            )
                            Column(Modifier.weight(1f)) {
                                Text(
                                    label,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = EuColors.AmberGlow,
                                )
                                piece.lines.forEach { line ->
                                    Text(
                                        line.ifBlank { " " },
                                        style = MaterialTheme.typography.bodySmall,
                                        fontFamily = FontFamily.Monospace,
                                        color = EuColors.OnSurfaceWarm,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    Hint("The file will be saved exactly as shown above.")
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        TextButton(onClick = { onKeep(result) }) {
            EuLabel("Save this", color = EuColors.AmberGlow)
        }
        TextButton(onClick = onDiscardCopy) {
            EuLabel("Discard the copy", color = EuColors.WarmError)
        }
    }
}
