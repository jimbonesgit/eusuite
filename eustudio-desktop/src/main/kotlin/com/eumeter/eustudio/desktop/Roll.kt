package com.eumeter.eustudio.desktop

import com.eumeter.eustudio.studio.Pick
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.HorizontalScrollbar
import androidx.compose.foundation.VerticalScrollbar
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.rememberScrollbarAdapter
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.ContentCut
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.outlined.Draw
import androidx.compose.material.icons.outlined.SelectAll
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.eumeter.eustudio.Describe
import com.eumeter.eustudio.DrawnLine
import com.eumeter.eustudio.DrumInstrument
import com.eumeter.eustudio.Note
import com.eumeter.eustudio.NoteEdits
import com.eumeter.eustudio.Pattern
import com.eumeter.eustudio.Pitch
import com.eumeter.eustudio.Removal
import com.eumeter.look.EuConfirm
import com.eumeter.look.EuIconAction
import com.eumeter.look.EuIcons
import com.eumeter.look.EuLabel
import com.eumeter.look.EuSelectionBar
import com.eumeter.look.EuMouseTooltip

private val KEYS = 64.dp
private val LINE = 16.dp
private val TOP = 18.dp
private val LANE = 46.dp

/** The grids offered, in beats, by the names musicians give them. */
private val GRIDS = listOf(1.0 to "1/4", 0.5 to "1/8", 0.25 to "1/16", 0.125 to "1/32", 1.0 / 3 to "1/8 triplet")

/**
 * THE NOTES OF ONE PATTERN, as a grid: time left to right in beats, pitch
 * bottom to top. A click on an empty place writes a note (and sounds it); a
 * click on a note CHOOSES it (Jim, 2026-12-07: the convention of every
 * piano roll; until then it took the note away); a note is dragged to move
 * it, by its right end to change its length. A note is removed by a double
 * click, by the right button, or by Delete once it is chosen. On a drum
 * track the rows are the kit's pieces.
 *
 * SEVERAL NOTES AT ONCE: with Shift or Ctrl held, a click on a note adds it
 * to the chosen ones (or drops it), and a drag from an empty place draws a
 * band that takes what it touches. Chosen notes are dragged together;
 * Ctrl+C, X, V copy, cut and paste them, Delete removes them, Ctrl+A takes
 * all, Escape none. Under the grid, how hard each note is played: draw
 * across it to set it.
 *
 * A LINE OF NOTES: with the draw tool on (the pencil), or with Alt held, a
 * drag from an empty place lays a note at every grid step the pointer
 * passes, on the row it is at; a level stretch is one held note (on a kit,
 * a stroke per step). When the project's key names a scale, the line keeps
 * to its notes unless that is switched off beside the pencil.
 */
@Composable
fun Roll(s: Studio, modifier: Modifier = Modifier) {
    val p = s.project ?: return
    Column(modifier) {
        val chosen = s.chosen
        var deleting by remember { mutableStateOf<String?>(null) }
        // the same row is the selection's while notes are chosen (the family's selection bar), at the same height so the grid does not move
        if (chosen.isNotEmpty()) EuSelectionBar(chosen.size, onClose = { s.clearChosen() }, modifier = Modifier.height(40.dp), tooltip = EuMouseTooltip,
            // one note chosen: which it is, in words
            subtitle = chosen.singleOrNull()?.let { n ->
                val piece = (s.instrument as? DrumInstrument)?.pieces?.firstOrNull { it.pitch == n.pitch }?.name
                "${piece ?: Pitch.name(n.pitch)} · ${Describe.barBeat(p, n.start)}" + (if (piece == null) " · ${num(n.length)} ${if (n.length == 1.0) "beat" else "beats"}" else "")
            }) {
            EuIconAction(Icons.Outlined.ContentCopy, "Copy (Ctrl+C)", { s.copyChosen() }, tooltip = EuMouseTooltip)
            EuIconAction(Icons.Outlined.ContentCut, "Cut (Ctrl+X)", { s.cutChosen() }, tooltip = EuMouseTooltip)
            EuIconAction(Icons.Outlined.ContentPaste, "Paste (Ctrl+V)", { s.paste() }, enabled = s.clip != null, tooltip = EuMouseTooltip)
            EuIconAction(EuIcons.Delete, "Remove the chosen notes (Delete)", { s.deleteChosen() }, tint = MaterialTheme.colorScheme.error, tooltip = EuMouseTooltip)
        }
        // which pattern, and its own few settings
        else Row(Modifier.fillMaxWidth().height(40.dp).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            // the chosen track's blocks in the order they play, then the others: one field, not a row to scroll along
            val here = p.arrangement.filter { it.track == s.trackId }.sortedBy { it.at }.map { it.pattern }.distinct()
            Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                Pick(s.pattern?.name ?: "Choose a block", (here + p.patterns.keys.filter { it !in here }).map { it to (p.patterns[it]?.name ?: it) }, Modifier.weight(1f, fill = false), chosen = s.patternId, what = "Block") { id ->
                    s.patternId = id; if (s.placed?.pattern != id) s.placed = null
                }
                IconAct(Icons.Outlined.Add, "A new block, after what the chosen track already plays", enabled = s.track != null) { s.newPattern() }
            }
            val pat = s.pattern
            if (pat != null) {
                Gap(12.dp)
                StudioField(s, pat.name, "Name", 150.dp) { v -> if (v.isNotBlank()) s.setPattern(pat.copy(name = v.trim())) }
                Gap()
                StudioField(s, num(pat.length / p.barBeats), "Bars", 70.dp) { v ->
                    v.trim().replace(',', '.').toDoubleOrNull()?.takeIf { it * p.barBeats >= 0.25 && it <= 256 }?.let { s.setPattern(pat.copy(length = it * p.barBeats)) }
                }
                IconAct(EuIcons.Delete, "Delete this block…", tint = MaterialTheme.colorScheme.error) { deleting = pat.id }
                Gap(8.dp)
                EuMouseTooltip("Notes are set on a grid of these") { Pick("Grid " + (GRIDS.firstOrNull { Math.abs(s.grid - it.first) < 1e-9 }?.second ?: num(s.grid)), GRIDS, chosen = GRIDS.firstOrNull { Math.abs(s.grid - it.first) < 1e-9 }?.first) { s.grid = it } }
                Gap(4.dp)
                // THE DRAW TOOL, and beside it (while it is on, and the project's key is understood) whether the line keeps to the key
                val scale = s.scale
                if (s.drawTool && scale != null && s.instrument !is DrumInstrument) {
                    EuMouseTooltip("A drawn line keeps to the notes of ${scale.name}, the project's key") { FilterChip(s.inKey, { s.inKey = !s.inKey }, { EuLabel(scale.name) }) }
                    Gap(4.dp)
                }
                IconAct(Icons.Outlined.Draw, if (s.drawTool) "Drawing a line of notes: on. Drag across an empty part of the grid; a level stretch is one long note. Click here to stop."
                    else "Draw a line of notes: drag across an empty part of the grid and a note is laid at every step the pointer passes (also: hold Alt and drag)",
                    tint = if (s.drawTool) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface) { s.drawTool = !s.drawTool }
                IconAct(Icons.Outlined.SelectAll, "Choose every note (Ctrl+A). A click on a note chooses it; with Shift or Ctrl held a click adds or drops it, and a drag from an empty place chooses with a band. Chosen notes are dragged together, copied, cut, pasted and removed (Ctrl+C, X, V, Delete); Escape chooses none. A double click or the right button removes one note.",
                    enabled = pat.notes.isNotEmpty()) { s.chooseAll() }
                // ghosted while nothing is copied, never hidden: the row does not shift when something is
                IconAct(Icons.Outlined.ContentPaste, "Paste the copied notes (Ctrl+V)", enabled = s.clip != null) { s.paste() }
            }
        }
        // a pattern out of the project: asked first with all that goes with it, and Undo is offered after
        deleting?.let { id ->
            val gone = p.patterns[id]
            if (gone == null) deleting = null
            else EuConfirm(
                title = "Delete ${gone.name}?", confirm = "Delete", destructive = true, text = Removal.askPattern(p, id),
                onConfirm = { deleting = null; s.deletePattern(id) }, onDismiss = { deleting = null },
            )
        }
        val pat = s.pattern
        if (pat == null) {
            Text("Notes are written in blocks. Choose a block above, or add a track.", Modifier.padding(16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else Grid(s, pat, Modifier.weight(1f))
    }
}

private enum class Drag { NONE, MOVE, LENGTH, GROUP, BAND, LINE }

/** What a drag of several notes, or of a band, began from. */
private class Began {
    var notes: List<Note> = emptyList()
    var chosen: Set<Note> = emptySet()
    var grabbed = -1
    var beat = 0.0
    var row = 0
    /** The line being drawn with the draw tool. */
    var line: DrawnLine? = null
    /** The last plain click on a note: a second one soon after, on the same note, removes it. */
    var clickAt = 0L
    var clickOn: Note? = null
    var clickPlace = Offset.Zero
}

@Composable
private fun Grid(s: Studio, pat: Pattern, modifier: Modifier) {
    val p = s.project ?: return
    val d = LocalDensity.current
    val kit = s.instrument as? DrumInstrument
    // the rows, top to bottom: a kit's pieces, or every note from C8 down to C1
    val rows: List<Int> = remember(kit?.pieces?.map { it.pitch }) { s.shownPitches() }
    val colors = MaterialTheme.colorScheme
    val tm = rememberTextMeasurer()
    val small = TextStyle(fontSize = 11.sp, color = colors.onSurfaceVariant)
    val vs = rememberScrollState()
    val hs = rememberScrollState()
    var wide by remember { mutableStateOf(0) }
    val line = with(d) { LINE.toPx() }
    val top = with(d) { TOP.toPx() }
    val keys = with(d) { KEYS.toPx() }
    // a beat is as wide as lets the whole pattern be seen, but never too narrow to hit
    val ppb = maxOf(with(d) { 34.dp.toPx() }, if (wide > 0) ((wide - keys) / pat.length).toFloat() else 0f)

    // open on the notes that are there, or around middle C
    LaunchedEffect(pat.id, kit == null) {
        if (kit == null) {
            val middle = pat.notes.map { it.pitch }.ifEmpty { listOf(64) }.let { (it.min() + it.max()) / 2 }
            vs.scrollTo(((rows.indexOf(middle.coerceIn(24, 108)) - 9) * line).toInt().coerceAtLeast(0))
        }
    }

    var drag by remember { mutableStateOf(Drag.NONE) }
    var held by remember { mutableStateOf<Note?>(null) }
    var fresh by remember { mutableStateOf(false) }
    var grab by remember { mutableStateOf(0.0) }
    var sounding by remember { mutableStateOf(-1) }
    var lastLength by remember(kit == null) { mutableStateOf(if (kit == null) 1.0 else 0.25) }
    val began = remember { Began() }
    var bandFrom by remember { mutableStateOf<Offset?>(null) }
    var bandTo by remember { mutableStateOf(Offset.Zero) }
    /** The velocity being drawn in the lane under the grid, while it is. */
    var drawing by remember { mutableStateOf<Double?>(null) }
    val lane = with(d) { LANE.toPx() }
    val wideEnough = 6 * d.density / ppb.toDouble()

    fun sound(pitch: Int) { if (sounding != pitch) { if (sounding >= 0) s.noteOff(sounding); sounding = pitch; if (pitch >= 0) s.noteOn(pitch) } }
    /** The lane under the grid: the notes sounding at the pointer are played as hard as it is high (only the chosen ones, when some are). */
    fun draw(at: Offset) {
        val cur = s.pattern ?: return
        val b = (at.x / ppb).toDouble()
        val v = (1.0 - (at.y - 4 * d.density) / (lane - 8 * d.density)).coerceIn(0.0, 1.0)
        val picked = s.chosen
        val hit = cur.notes.filterTo(LinkedHashSet()) { it.pitch in rows && (picked.isEmpty() || it in picked) && b >= it.start && b < it.start + maxOf(it.length, wideEnough) }
        if (hit.isEmpty()) return
        val e = NoteEdits.velocity(cur.notes, hit, v)
        if (e.notes != cur.notes) {
            s.setPattern(cur.copy(notes = e.notes), save = false)
            if (picked.isNotEmpty()) s.choose(picked - hit + e.chosen)
        }
        drawing = e.chosen.firstOrNull()?.velocity
    }
    fun replace(old: Note, new: Note, save: Boolean) {
        s.pattern?.let { cur -> val k = cur.notes.indexOf(old); if (k >= 0) s.setPattern(cur.copy(notes = cur.notes.toMutableList().also { it[k] = new }), save) }
        // the note in hand is the chosen one, as it now is (a note is chosen by what it is)
        if (s.chosen == setOf(old)) s.choose(setOf(new))
        held = new
    }
    /** The draw tool: the line goes on to where the pointer is, and the pattern is what it was plus the line. */
    fun lineTo(at: Offset) {
        val cur = s.pattern ?: return
        val l = began.line ?: return
        val steps = Math.ceil(cur.length / s.grid - 1e-9).toInt()
        val step = Math.floor(at.x / ppb / s.grid + 1e-9).toInt().coerceIn(0, maxOf(0, steps - 1))
        val pitch = l.to(step, ((at.y - top) / line).toInt().coerceIn(0, rows.size - 1))
        val e = NoteEdits.line(began.notes, l.steps, s.grid, cur.length, join = kit == null)
        if (e.notes != cur.notes) s.setPattern(cur.copy(notes = e.notes), save = false)
        sound(pitch)
    }

    Row(modifier.fillMaxWidth().onSizeChanged { wide = it.width }) {
        Column(Modifier.weight(1f)) {
            Box(Modifier.weight(1f).verticalScroll(vs)) {
                Row {
                    // the names of the rows: they stay put while the grid is moved sideways
                    Canvas(Modifier.size(KEYS, TOP + LINE * rows.size).press(
                        onDown = { at, _ -> val r = ((at.y - top) / line).toInt(); if (at.y >= top && r in rows.indices) { sound(rows[r]); true } else false },
                        onMove = {}, onUp = { sound(-1) },
                    )) {
                        rows.forEachIndexed { r, pitch ->
                            val y = top + r * line
                            val black = kit == null && Math.floorMod(pitch, 12) in setOf(1, 3, 6, 8, 10)
                            drawRect(if (black) colors.surfaceContainerLowest else colors.surfaceContainerHigh, Offset(0f, y), Size(size.width - 1f, line - 1f))
                            val name = kit?.pieces?.firstOrNull { it.pitch == pitch }?.name ?: if (Math.floorMod(pitch, 12) == 0) Pitch.name(pitch) else null
                            if (name != null) drawText(tm.measure(name, small, overflow = TextOverflow.Ellipsis, maxLines = 1,
                                constraints = Constraints(maxWidth = (size.width - 8 * density).toInt())), topLeft = Offset(5 * density, y + 1 * density))
                        }
                    }
                    Box(Modifier.weight(1f).horizontalScroll(hs)) {
                        Box(Modifier.size(with(d) { (pat.length * ppb).toFloat().toDp() }, TOP + LINE * rows.size)) {
                            Canvas(Modifier.matchParentSize().pressWith(
                                onDown = { at, secondary, mods ->
                                    val r = ((at.y - top) / line).toInt()
                                    val b = (at.x / ppb).toDouble()
                                    val cur = s.pattern
                                    if (cur == null || at.y < top || r !in rows.indices) false else {
                                        val pitch = rows[r]
                                        val hit = cur.notes.lastOrNull { it.pitch == pitch && b >= it.start && b < it.start + maxOf(it.length, wideEnough) }
                                        if (mods.any && !secondary) {
                                            // CHOOSING: this note in or out of the chosen ones; from an empty place, a band
                                            held = null; began.chosen = s.chosen
                                            if (hit != null) { s.choose(NoteEdits.toggle(s.chosen, hit)); drag = Drag.NONE }
                                            else { drag = Drag.BAND; bandFrom = at; bandTo = at }
                                            true
                                        }
                                        else if (hit != null && secondary) { s.choose(s.chosen - hit); s.setPattern(cur.copy(notes = cur.notes - hit)); false }
                                        else if (hit != null && hit == began.clickOn && System.currentTimeMillis() - began.clickAt < 450 && (at - began.clickPlace).getDistance() < 8 * d.density) {
                                            // A DOUBLE CLICK on a note takes it away (the single click before it had chosen it)
                                            began.clickOn = null
                                            s.choose(s.chosen - hit); s.setPattern(cur.copy(notes = cur.notes - hit)); false
                                        }
                                        else if (hit != null && hit in s.chosen && s.chosen.size > 1) {
                                            // one of several chosen notes: they all go where it is dragged (let go without a drag, it alone stays chosen)
                                            held = hit; fresh = false; drag = Drag.GROUP
                                            began.notes = cur.notes; began.chosen = s.chosen; began.grabbed = cur.notes.indexOf(hit); began.beat = b; began.row = r
                                            began.clickOn = hit; began.clickAt = System.currentTimeMillis(); began.clickPlace = at
                                            sound(pitch); true
                                        }
                                        else if (hit != null) {
                                            // A CLICK ON A NOTE CHOOSES IT, and it alone; held and dragged, it moves
                                            s.choose(setOf(hit))
                                            began.clickOn = hit; began.clickAt = System.currentTimeMillis(); began.clickPlace = at
                                            held = hit; fresh = false; grab = b - hit.start
                                            // a kit's strokes have no length to pull at
                                            drag = if (kit == null && at.x > ((hit.start + hit.length) * ppb).toFloat() - 6 * d.density && hit.length * ppb > 14 * d.density) Drag.LENGTH else Drag.MOVE
                                            sound(pitch); true
                                        } else if (s.drawTool || mods.alt) {
                                            // THE DRAW TOOL: a line of notes from here, following the pointer
                                            began.clickOn = null
                                            s.clearChosen()
                                            if (Math.floor(b / s.grid + 1e-9) * s.grid >= cur.length) false else {
                                                held = null; fresh = true; drag = Drag.LINE
                                                began.notes = cur.notes
                                                began.line = DrawnLine(rows, if (kit == null && s.inKey) s.scale else null)
                                                lineTo(at); true
                                            }
                                        } else {
                                            val start = Math.floor(b / s.grid + 1e-9) * s.grid
                                            began.clickOn = null
                                            s.clearChosen()
                                            if (start >= cur.length) false else {
                                                val n = Note(r3(start), if (kit == null) lastLength else s.grid, pitch)
                                                s.setPattern(cur.copy(notes = cur.notes + n), save = false)
                                                held = n; fresh = true; grab = b - start; drag = Drag.MOVE
                                                sound(pitch); true
                                            }
                                        }
                                    }
                                },
                                onMove = { at ->
                                    val n = held
                                    val cur = s.pattern
                                    if (drag == Drag.LINE) lineTo(at)
                                    else if (drag == Drag.BAND && cur != null) {
                                        val from = bandFrom ?: at
                                        bandTo = at
                                        val r0 = ((from.y - top) / line).toInt().coerceIn(0, rows.size - 1)
                                        val r1 = ((at.y - top) / line).toInt().coerceIn(0, rows.size - 1)
                                        s.choose(began.chosen + NoteEdits.inBox(cur.notes, (from.x / ppb).toDouble(), (at.x / ppb).toDouble(), rows.subList(minOf(r0, r1), maxOf(r0, r1) + 1).toSet()))
                                    } else if (drag == Drag.GROUP && cur != null) {
                                        val r = ((at.y - top) / line).toInt().coerceIn(0, rows.size - 1)
                                        val by = Math.round(((at.x / ppb).toDouble() - began.beat) / s.grid) * s.grid
                                        // always from where the drag began: a group pushed against an edge comes back off it whole
                                        val e = NoteEdits.moved(began.notes, began.chosen, by, r - began.row, rows, cur.length, s.grid)
                                        if (e.notes != cur.notes) {
                                            s.setPattern(cur.copy(notes = e.notes), save = false)
                                            s.choose(e.chosen)
                                            e.notes.getOrNull(began.grabbed)?.let { held = it; sound(it.pitch) }
                                        }
                                    } else if (n != null && cur != null) {
                                        val b = (at.x / ppb).toDouble()
                                        if (drag == Drag.MOVE) {
                                            val r = ((at.y - top) / line).toInt().coerceIn(0, rows.size - 1)
                                            val start = (Math.round((b - grab) / s.grid) * s.grid).coerceIn(0.0, maxOf(0.0, cur.length - s.grid))
                                            val to = n.copy(start = r3(start), pitch = rows[r])
                                            if (to != n) { replace(n, to, false); sound(to.pitch) }
                                        } else if (drag == Drag.LENGTH) {
                                            val to = n.copy(length = r3(maxOf(s.grid, Math.round((b - n.start) / s.grid) * s.grid)))
                                            if (to != n) replace(n, to, false)
                                        }
                                    }
                                },
                                onUp = { moved ->
                                    val n = held
                                    val cur = s.pattern
                                    sound(-1)
                                    if (drag == Drag.BAND) bandFrom = null
                                    // a click, without a drag, on one of several chosen notes: that one alone is chosen
                                    else if (drag == Drag.GROUP && !moved) { if (n != null) s.choose(setOf(n)) }
                                    // (a click on a note that was already there chose it at the press, and leaves it as it is)
                                    else if (drag != Drag.NONE) {
                                        s.commit()
                                        if (moved) began.clickOn = null
                                        if (n != null && kit == null && drag != Drag.GROUP) lastLength = n.length
                                    }
                                    began.line = null
                                    held = null; drag = Drag.NONE
                                },
                            )) {
                                // the rows, darker under the black keys, and a line at every C
                                rows.forEachIndexed { r, pitch ->
                                    val y = top + r * line
                                    if (kit == null && Math.floorMod(pitch, 12) in setOf(1, 3, 6, 8, 10)) drawRect(colors.surfaceContainerLowest.copy(alpha = 0.6f), Offset(0f, y), Size(size.width, line))
                                    if (kit != null || Math.floorMod(pitch, 12) == 0) drawLine(colors.outline, Offset(0f, y + line), Offset(size.width, y + line))
                                }
                                // while a line is drawn in the project's key, the rows of the key are lit a little: where the line can land
                                val key = if (s.drawTool && s.inKey && kit == null) s.scale else null
                                if (key != null) rows.forEachIndexed { r, pitch -> if (key.has(pitch)) drawRect(colors.primary.copy(alpha = 0.07f), Offset(0f, top + r * line), Size(size.width, line)) }
                                // the grid: every step faint, every beat clearer, every bar clearest and numbered
                                val steps = Math.round(pat.length / s.grid).toInt()
                                if (s.grid * ppb >= 7 * density) for (k in 0..steps) {
                                    val x = (k * s.grid * ppb).toFloat()
                                    drawLine(colors.outline.copy(alpha = 0.45f), Offset(x, top), Offset(x, size.height))
                                }
                                var beat = 0
                                while (beat <= pat.length + 1e-9) {
                                    val x = beat * ppb
                                    val onBar = Math.abs(beat / p.barBeats - Math.rint(beat / p.barBeats)) < 1e-9
                                    drawLine(colors.outline.copy(alpha = if (onBar) 1f else 0.8f), Offset(x, if (onBar) 0f else top), Offset(x, size.height), strokeWidth = if (onBar) 1.5f * density else 1f)
                                    if (onBar && beat < pat.length) drawText(tm.measure("${Math.round(beat / p.barBeats) + 1}", small), topLeft = Offset(x + 4 * density, 2 * density))
                                    beat++
                                }
                                val picked = s.chosen
                                for (n in pat.notes) {
                                    val r = rows.indexOf(n.pitch)
                                    if (r < 0) continue
                                    val x = (n.start * ppb).toFloat()
                                    val w = maxOf(5 * density, (n.length * ppb).toFloat() - 1.5f)
                                    val y = top + r * line + 1.5f
                                    // a harder note is a fuller amber
                                    drawRoundRect(colors.primary.copy(alpha = (0.35 + 0.65 * n.velocity).toFloat()), Offset(x + 0.5f, y), Size(w, line - 3f), CornerRadius(3 * density))
                                    if (n == held || n in picked) drawRoundRect(colors.onSurface, Offset(x + 0.5f, y), Size(w, line - 3f), CornerRadius(3 * density), style = Stroke(1.5f * density))
                                }
                                // the band being drawn
                                bandFrom?.let { f ->
                                    val o = Offset(minOf(f.x, bandTo.x), minOf(f.y, bandTo.y))
                                    val sz = Size(Math.abs(f.x - bandTo.x), Math.abs(f.y - bandTo.y))
                                    drawRect(colors.primary.copy(alpha = 0.14f), o, sz)
                                    drawRect(colors.primary, o, sz, style = Stroke(1f * density))
                                }
                                // notes on pitches this track's kit has no piece for are said, not hidden
                                val lost = pat.notes.count { it.pitch !in rows }
                                if (lost > 0) drawText(tm.measure("$lost ${if (lost == 1) "note is" else "notes are"} on pitches not shown here", small.copy(color = colors.error)), topLeft = Offset(40 * density, 2 * density))
                            }
                            // where the transport is inside this pattern, when it is playing one of its placements
                            Canvas(Modifier.matchParentSize()) {
                                // what is being recorded, as it lands (Record: the notes are kept when it stops)
                                if (s.keysRecording && s.patternId == pat.id) for (n in s.recordedSoFar()) {
                                    val r = rows.indexOf(n.pitch)
                                    if (r < 0) continue
                                    drawRoundRect(colors.error.copy(alpha = 0.85f), Offset((n.start * ppb).toFloat() + 0.5f, top + r * line + 1.5f),
                                        Size(maxOf(5 * density, (n.length * ppb).toFloat() - 1.5f), line - 3f), CornerRadius(3 * density))
                                }
                                val pl = (s.placed?.takeIf { it.pattern == pat.id } ?: p.arrangement.firstOrNull { it.pattern == pat.id && s.beat >= it.at && s.beat < it.at + p.lengthOf(it) })
                                if (pl != null && s.beat >= pl.at && s.beat < pl.at + p.lengthOf(pl)) {
                                    val x = (((s.beat - pl.at) % pat.length) * ppb).toFloat()
                                    drawLine(colors.onSurface, Offset(x, 0f), Offset(x, size.height), strokeWidth = 1.5f * density)
                                }
                            }
                        }
                    }
                }
            }
            // HOW HARD EACH NOTE IS PLAYED, under its place in time: a stem per note; a press or a stroke across sets it
            Row(Modifier.fillMaxWidth().height(LANE)) {
                val picked = s.chosen
                Column(Modifier.width(KEYS).fillMaxHeight().padding(start = 5.dp, top = 3.dp)) {
                    EuMouseTooltip("How hard each note is played. Press or draw across here to set it: the notes at that place in time, or only the chosen ones when some are chosen.") {
                        Text("Velocity", style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant, maxLines = 1)
                    }
                    val vs2 = picked.map { it.velocity }
                    val said = drawing?.let { num(it) } ?: when {
                        vs2.isEmpty() -> ""
                        vs2.min() == vs2.max() -> num(vs2.min())
                        else -> "${num(vs2.min())} to ${num(vs2.max())}"
                    }
                    SelectionContainer { Text(said, style = MaterialTheme.typography.bodyMedium, maxLines = 1) }
                }
                Box(Modifier.weight(1f).horizontalScroll(hs)) {
                    Canvas(Modifier.size(with(d) { (pat.length * ppb).toFloat().toDp() }, LANE).press(
                        onDown = { at, _ -> draw(at); true }, onMove = { draw(it) }, onUp = { s.commit(); drawing = null },
                    )) {
                        drawRect(colors.surfaceContainerLowest.copy(alpha = 0.6f), Offset.Zero, size)
                        drawLine(colors.outline, Offset.Zero, Offset(size.width, 0f))
                        val pad = 4 * density
                        for (n in pat.notes) {
                            if (n.pitch !in rows) continue
                            val x = (n.start * ppb).toFloat()
                            val h = ((size.height - 2 * pad) * n.velocity).toFloat()
                            val on = n in picked
                            val c = if (on) colors.onSurface else colors.primary.copy(alpha = if (picked.isEmpty()) 1f else 0.45f)
                            drawRect(c, Offset(x + 1f, size.height - pad - h), Size(2.5f * density, h))
                            drawRect(c, Offset(x + 1f, size.height - pad - h), Size(7 * density, 2.5f * density))
                        }
                    }
                }
            }
            HorizontalScrollbar(rememberScrollbarAdapter(hs), Modifier.fillMaxWidth().padding(start = KEYS).height(8.dp), style = com.eumeter.look.desk.euScrollbarStyle())
        }
        VerticalScrollbar(rememberScrollbarAdapter(vs), Modifier.fillMaxHeight().width(8.dp), style = com.eumeter.look.desk.euScrollbarStyle())
    }
}
