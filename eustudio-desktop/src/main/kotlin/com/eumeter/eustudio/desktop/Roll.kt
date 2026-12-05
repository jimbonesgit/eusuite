package com.eumeter.eustudio.desktop

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.HorizontalScrollbar
import androidx.compose.foundation.VerticalScrollbar
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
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
import com.eumeter.eustudio.DrumInstrument
import com.eumeter.eustudio.Note
import com.eumeter.eustudio.Pattern
import com.eumeter.eustudio.Pitch
import com.eumeter.look.EuLabel
import com.eumeter.look.EuMouseTooltip

private val KEYS = 64.dp
private val LINE = 16.dp
private val TOP = 18.dp

/** The grids offered, in beats, by the names musicians give them. */
private val GRIDS = listOf(1.0 to "1/4", 0.5 to "1/8", 0.25 to "1/16", 0.125 to "1/32", 1.0 / 3 to "1/8 triplet")

/**
 * THE NOTES OF ONE PATTERN, as a grid: time left to right in beats, pitch
 * bottom to top. A click on an empty place writes a note (and sounds it); a
 * click on a note takes it away; a note is dragged to move it, by its right
 * end to change its length. On a drum track the rows are the kit's pieces.
 */
@Composable
fun Roll(s: Studio, modifier: Modifier = Modifier) {
    val p = s.project ?: return
    Column(modifier) {
        // which pattern, and its own few settings
        Row(Modifier.fillMaxWidth().height(40.dp).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                for (pat in p.patterns.values) FilterChip(pat.id == s.patternId, { s.patternId = pat.id; if (s.placed?.pattern != pat.id) s.placed = null }, { EuLabel(pat.name) })
                IconAct(Icons.Outlined.Add, "A new pattern, placed after what the chosen track already plays", enabled = s.track != null) { s.newPattern() }
            }
            val pat = s.pattern
            if (pat != null) {
                Gap(12.dp)
                StudioField(s, pat.name, "Name", 150.dp) { v -> if (v.isNotBlank()) s.setPattern(pat.copy(name = v.trim())) }
                Gap()
                StudioField(s, num(pat.length / p.barBeats), "Bars", 70.dp) { v ->
                    v.trim().replace(',', '.').toDoubleOrNull()?.takeIf { it * p.barBeats >= 0.25 && it <= 256 }?.let { s.setPattern(pat.copy(length = it * p.barBeats)) }
                }
                Gap(12.dp)
                for ((g, name) in GRIDS) {
                    EuMouseTooltip("Notes are set on a grid of $name notes") { FilterChip(Math.abs(s.grid - g) < 1e-9, { s.grid = g }, { EuLabel(name) }) }
                    Gap(4.dp)
                }
            }
        }
        val pat = s.pattern
        if (pat == null) {
            Text("No pattern is chosen.", Modifier.padding(16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else Grid(s, pat, Modifier.weight(1f))
    }
}

private enum class Drag { NONE, MOVE, LENGTH }

@Composable
private fun Grid(s: Studio, pat: Pattern, modifier: Modifier) {
    val p = s.project ?: return
    val d = LocalDensity.current
    val kit = s.instrument as? DrumInstrument
    // the rows, top to bottom: a kit's pieces, or every note from C8 down to C1
    val rows: List<Int> = remember(kit?.pieces?.map { it.pitch }) { kit?.pieces?.map { it.pitch }?.sortedDescending() ?: (108 downTo 24).toList() }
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

    fun sound(pitch: Int) { if (sounding != pitch) { if (sounding >= 0) s.noteOff(sounding); sounding = pitch; if (pitch >= 0) s.noteOn(pitch) } }
    fun replace(old: Note, new: Note, save: Boolean) { s.pattern?.let { cur -> val k = cur.notes.indexOf(old); if (k >= 0) s.setPattern(cur.copy(notes = cur.notes.toMutableList().also { it[k] = new }), save) }; held = new }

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
                            Canvas(Modifier.matchParentSize().press(
                                onDown = { at, secondary ->
                                    val r = ((at.y - top) / line).toInt()
                                    val b = (at.x / ppb).toDouble()
                                    val cur = s.pattern
                                    if (cur == null || at.y < top || r !in rows.indices) false else {
                                        val pitch = rows[r]
                                        val hit = cur.notes.lastOrNull { it.pitch == pitch && b >= it.start && b < it.start + maxOf(it.length, 6 * d.density / ppb.toDouble()) }
                                        if (hit != null && secondary) { s.setPattern(cur.copy(notes = cur.notes - hit)); false }
                                        else if (hit != null) {
                                            held = hit; fresh = false; grab = b - hit.start
                                            // a kit's strokes have no length to pull at
                                            drag = if (kit == null && at.x > ((hit.start + hit.length) * ppb).toFloat() - 6 * d.density && hit.length * ppb > 14 * d.density) Drag.LENGTH else Drag.MOVE
                                            sound(pitch); true
                                        } else {
                                            val start = Math.floor(b / s.grid + 1e-9) * s.grid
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
                                    if (n != null && cur != null) {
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
                                    // a click on a note that was already there takes it away
                                    if (n != null && cur != null && !moved && !fresh) s.setPattern(cur.copy(notes = cur.notes - n))
                                    else { s.commit(); if (n != null && kit == null) lastLength = n.length }
                                    held = null; drag = Drag.NONE
                                },
                            )) {
                                // the rows, darker under the black keys, and a line at every C
                                rows.forEachIndexed { r, pitch ->
                                    val y = top + r * line
                                    if (kit == null && Math.floorMod(pitch, 12) in setOf(1, 3, 6, 8, 10)) drawRect(colors.surfaceContainerLowest.copy(alpha = 0.6f), Offset(0f, y), Size(size.width, line))
                                    if (kit != null || Math.floorMod(pitch, 12) == 0) drawLine(colors.outline, Offset(0f, y + line), Offset(size.width, y + line))
                                }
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
                                for (n in pat.notes) {
                                    val r = rows.indexOf(n.pitch)
                                    if (r < 0) continue
                                    val x = (n.start * ppb).toFloat()
                                    val w = maxOf(5 * density, (n.length * ppb).toFloat() - 1.5f)
                                    val y = top + r * line + 1.5f
                                    // a harder note is a fuller amber
                                    drawRoundRect(colors.primary.copy(alpha = (0.35 + 0.65 * n.velocity).toFloat()), Offset(x + 0.5f, y), Size(w, line - 3f), CornerRadius(3 * density))
                                    if (n == held) drawRoundRect(colors.onSurface, Offset(x + 0.5f, y), Size(w, line - 3f), CornerRadius(3 * density), style = Stroke(1.5f * density))
                                }
                                // notes on pitches this track's kit has no piece for are said, not hidden
                                val lost = pat.notes.count { it.pitch !in rows }
                                if (lost > 0) drawText(tm.measure("$lost ${if (lost == 1) "note is" else "notes are"} on pitches not shown here", small.copy(color = colors.error)), topLeft = Offset(40 * density, 2 * density))
                            }
                            // where the transport is inside this pattern, when it is playing one of its placements
                            Canvas(Modifier.matchParentSize()) {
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
            HorizontalScrollbar(rememberScrollbarAdapter(hs), Modifier.fillMaxWidth().padding(start = KEYS).height(8.dp))
        }
        VerticalScrollbar(rememberScrollbarAdapter(vs), Modifier.fillMaxHeight().width(8.dp))
    }
}
