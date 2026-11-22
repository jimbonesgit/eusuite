package com.eumeter.ui.note

import com.eumeter.look.EuLabel
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import com.eumeter.app.domain.sync.TextPieces

/**
 * THE NOTE, WITH ITS CHANGES SHOWN IN IT — the way every code editor shows
 * a diff, and the way this project's own edits are tracked in the IDE
 * (Jim, 2026-09-22): the document reads top to bottom as one text;
 * added lines sit in it green, removed lines sit where they were in red
 * and struck through, a passage rewritten two ways sits amber with both
 * readings; and every change carries its own controls. Nothing is a wall
 * of text in a popup with checkboxes.
 *
 * WORK THROUGH IT, THEN DONE. Each change has a tick (accept: the change
 * applies) and a cross (reject: the change is undone). Either RULES on the
 * hunk: its colour settles to a thin trace, and the header counts down
 * what is still waiting. A rewrite shows both readings, each with its own
 * tick and cross, so keeping both is two ticks. Any change can be edited
 * in place first — fix the line, then tick it — instead of choosing
 * between two wrong versions.
 *
 * WHICH VERSION, not just which device (Jim, 2026-11-22): the two sides
 * are named by [VersionSides] — when each was written, which is newer, the
 * device as one part and said once when it is the same for both — so no
 * two buttons or hunk labels ever read alike.
 *
 * WHOSE. Every hunk names who made it, and a change made on THIS device
 * takes the full colour while another device's (or another person's, in a
 * shared room) takes the same hue a shade cooler (DiffColors), so the eye
 * sorts them before reading.
 *
 * It takes the place of the editor while a fork is being reviewed, at the
 * editor's own text style and width, so it looks like the note it is. One
 * shared view for the phone and the desktop: the pieces come from
 * [TextPieces.threeWay] (or its two-way fallback), the platforms differ
 * only in where they put it and how they persist the result.
 */
@Composable
fun MergeReviewView(
    pieces: List<TextPieces.Piece>,
    threeWay: Boolean,
    /** The two sides' words: never alike, even when one device wrote both. */
    labels: VersionSides.Labels,
    /** Whether each side's text was written on THIS device (by this person). */
    mineIsSelf: Boolean,
    theirsIsSelf: Boolean,
    textStyle: TextStyle,
    onAccept: (index: Int) -> Unit,
    onReject: (index: Int) -> Unit,
    onReopen: (index: Int) -> Unit,
    onEdit: (index: Int, text: String) -> Unit,
    onAcceptAll: () -> Unit,
    onKeepEverything: () -> Unit,
    onOnlyMine: () -> Unit,
    onOnlyTheirs: () -> Unit,
    onDone: () -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val summary = TextPieces.summarize(pieces)
    val waiting = TextPieces.unresolvedCount(pieces)
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Column(modifier.fillMaxWidth()) {
        // ── The header: what is being reviewed, how much is left, and the
        // whole-note answers. Buttons sit UNDER the words, never beside
        // them — beside, the words wrapped to three lines on a phone.
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) {
            Text(
                "Reviewing two versions",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                buildString {
                    labels.sameDevice?.let { append(it); append(' ') }
                    if (threeWay) {
                        append("Against ${labels.mine.noun}, ${labels.theirs.noun} ")
                        append(TextPieces.describeTheirs(summary))
                        append(". ")
                        labels.deltaLine.takeIf { it.isNotEmpty() }?.let { append(it); append(' ') }
                    } else {
                        append("Two versions with no shared history: ${labels.mine.noun} and ")
                        append("${labels.theirs.noun}, side by side. ")
                    }
                    append(
                        when (waiting) {
                            0 -> "Everything is ruled on."
                            1 -> "1 change waiting."
                            else -> "$waiting changes waiting."
                        },
                    )
                },
                style = MaterialTheme.typography.labelSmall,
                color = muted,
            )
        }
        // Whole-note answers on one scrolling line; Cancel and Done on
        // their own, right-aligned — beside the chips they clipped them on
        // a phone.
        Row(
            horizontalArrangement = Arrangement.spacedBy(0.dp),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp)
                .horizontalScroll(rememberScrollState()),
        ) {
            if (threeWay) {
                TextButton(onClick = onAcceptAll) {
                    Text("Accept all", style = MaterialTheme.typography.labelMedium, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                }
            }
            TextButton(onClick = onKeepEverything) {
                Text("Keep everything", style = MaterialTheme.typography.labelMedium, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
            }
            TextButton(onClick = onOnlyMine) {
                Text(labels.mine.only, style = MaterialTheme.typography.labelMedium, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
            }
            TextButton(onClick = onOnlyTheirs) {
                Text(labels.theirs.only, style = MaterialTheme.typography.labelMedium, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
            }
        }
        Row(
            horizontalArrangement = Arrangement.End,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp),
        ) {
            TextButton(onClick = onCancel) { EuLabel("Cancel") }
            TextButton(onClick = onDone) {
                EuLabel(if (waiting == 0) "Done" else "Done ($waiting waiting)")
            }
        }
        // ── The document, hunk by hunk.
        LazyColumn(Modifier.fillMaxWidth().weight(1f)) {
            itemsIndexed(pieces) { i, piece ->
                if (piece.side == TextPieces.Side.BOTH) {
                    SharedLines(piece.lines, textStyle)
                } else {
                    val mine = piece.side == TextPieces.Side.MINE
                    // Who MADE the change: the side that added or rewrote,
                    // or — for a removal, which sits on the side still
                    // holding the lines — the other one.
                    val actor = if (piece.kind == TextPieces.Kind.REMOVED) !mine else mine
                    ChangeHunk(
                        piece = piece,
                        threeWay = threeWay,
                        who = if (actor) labels.mine else labels.theirs,
                        other = if (actor) labels.theirs else labels.mine,
                        own = if (actor) mineIsSelf else theirsIsSelf,
                        mine = mine,
                        textStyle = textStyle,
                        onAccept = { onAccept(i) },
                        onReject = { onReject(i) },
                        onReopen = { onReopen(i) },
                        onEdit = { onEdit(i, it) },
                    )
                }
            }
            item { Spacer(Modifier.height(48.dp)) }
        }
    }
}

/** The gutter every line gets, changed or not, so the text never jogs. */
private val GutterWidth = 28.dp

@Composable
private fun SharedLines(lines: List<String>, textStyle: TextStyle) {
    SelectionContainer {
        Column(Modifier.fillMaxWidth()) {
            lines.forEach { line ->
                Row(Modifier.fillMaxWidth()) {
                    Spacer(Modifier.width(GutterWidth))
                    Text(
                        line.ifBlank { " " },
                        style = textStyle,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f).padding(end = 16.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun ChangeHunk(
    piece: TextPieces.Piece,
    threeWay: Boolean,
    who: VersionSides.Words,
    other: VersionSides.Words,
    own: Boolean,
    mine: Boolean,
    textStyle: TextStyle,
    onAccept: () -> Unit,
    onReject: () -> Unit,
    onReopen: () -> Unit,
    onEdit: (String) -> Unit,
) {
    val tint = DiffColors.tint(piece.kind, threeWay, mine, own)
    val glyph = DiffColors.glyph(piece.kind, threeWay, mine)
    val removed = piece.kind == TextPieces.Kind.REMOVED
    val label = when (piece.kind) {
        TextPieces.Kind.ADDED -> if (threeWay) "added ${who.by}" else who.noun
        TextPieces.Kind.REMOVED -> "removed ${who.by}"
        TextPieces.Kind.CONFLICT -> "rewritten ${who.by} · also changed ${other.by}"
        TextPieces.Kind.SAME -> ""
    }
    // Struck through = not in the note as it stands: a removal still
    // applied, or an addition/rewrite that was rejected.
    val struck = !piece.chosen
    // A ruled-on hunk settles: faint wash, thin trace, the ruling named.
    val live = !piece.resolved
    var editing by remember(piece.lines) { mutableStateOf(false) }
    var draft by remember(piece.lines) { mutableStateOf(piece.text) }
    Row(
        verticalAlignment = Alignment.Top,
        modifier = Modifier
            .fillMaxWidth()
            .background(tint.copy(alpha = if (live) 0.11f else 0.035f)),
    ) {
        Box(
            Modifier.width(3.dp).fillMaxHeight()
                .background(tint.copy(alpha = if (live) 0.95f else 0.35f)),
        )
        Text(
            glyph,
            style = MaterialTheme.typography.labelLarge,
            color = tint.copy(alpha = if (live) 1f else 0.6f),
            modifier = Modifier.width(GutterWidth - 3.dp).padding(start = 8.dp, top = 2.dp),
        )
        Column(Modifier.weight(1f).padding(top = 2.dp, bottom = 2.dp)) {
            Text(
                buildString {
                    append(label)
                    if (piece.resolved) {
                        append(" · ")
                        append(
                            when {
                                removed && !piece.chosen -> "removal accepted"
                                removed -> "lines restored"
                                piece.chosen -> "kept"
                                else -> "dropped"
                            },
                        )
                    }
                },
                style = MaterialTheme.typography.labelSmall,
                color = tint.copy(alpha = if (live) 1f else 0.75f),
            )
            if (editing) {
                // EDIT IN PLACE: the same lines, now a field. Ticking the
                // hunk afterwards keeps the edited text.
                BasicTextField(
                    value = draft,
                    onValueChange = { draft = it; onEdit(it) },
                    textStyle = textStyle.copy(color = MaterialTheme.colorScheme.onSurface),
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                    modifier = Modifier.fillMaxWidth().padding(end = 8.dp),
                )
            } else {
                SelectionContainer {
                    Column {
                        piece.lines.forEach { line ->
                            Text(
                                line.ifBlank { " " },
                                style = textStyle,
                                textDecoration = if (struck) TextDecoration.LineThrough else null,
                                color = if (struck) tint.copy(alpha = 0.75f)
                                    else MaterialTheme.colorScheme.onSurface,
                            )
                        }
                    }
                }
            }
        }
        // THE RULING. Tick = this change applies; cross = it does not. On a
        // settled hunk one small button reopens it. Edit is offered while
        // the hunk is live and its lines are in the note.
        if (live) {
            if (piece.chosen) {
                IconButton(onClick = { editing = !editing }, modifier = Modifier.size(36.dp)) {
                    Icon(
                        Icons.Outlined.Edit, contentDescription = "Edit these lines",
                        tint = if (editing) MaterialTheme.colorScheme.primary else tint.copy(alpha = 0.7f),
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
            IconButton(onClick = { editing = false; onReject() }, modifier = Modifier.size(36.dp)) {
                Icon(
                    Icons.Outlined.Close,
                    contentDescription = if (removed) "Reject: keep these lines" else "Reject this change",
                    tint = DiffColors.Removed,
                    modifier = Modifier.size(20.dp),
                )
            }
            IconButton(onClick = { editing = false; onAccept() }, modifier = Modifier.size(36.dp)) {
                Icon(
                    Icons.Outlined.Check,
                    contentDescription = if (removed) "Accept: remove these lines" else "Accept this change",
                    tint = DiffColors.Added,
                    modifier = Modifier.size(22.dp),
                )
            }
        } else {
            TextButton(onClick = onReopen) {
                Text("Reopen", style = MaterialTheme.typography.labelSmall, color = tint, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}
