package com.eumeter.eustudio.desktop

import androidx.compose.material.icons.outlined.MoreVert
import com.eumeter.eustudio.studio.AddTrack
import com.eumeter.eustudio.studio.After
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.HorizontalScrollbar
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.rememberScrollbarAdapter
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.ZoomIn
import androidx.compose.material.icons.outlined.ZoomOut
import androidx.compose.material3.DropdownMenu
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.eumeter.eustudio.Clip
import com.eumeter.eustudio.Describe
import com.eumeter.eustudio.LoopRange
import com.eumeter.eustudio.Track
import com.eumeter.look.EuLabel
import com.eumeter.look.EuMenuItem
import com.eumeter.look.EuMouseTooltip

private val HEAD = 176.dp
private val RULER = 22.dp
private val ROW = 44.dp

/**
 * THE ARRANGEMENT: the tracks as rows, the patterns as blocks along the
 * beats. A block is dragged to move it (to another row too), by its right
 * edge to make it play longer (the pattern repeats) or shorter; a double
 * click on a row places the chosen pattern there; the right button removes a
 * block. On the ruler a click moves the playhead and a drag marks the part
 * that goes round.
 *
 * A RECORDING placed on a row (drawn with its outline) is dragged to move it,
 * to another row too, and by either end to trim it: the sound stays where it
 * is in time and less of it plays; the file is never changed. The right
 * button or Delete takes it off the timeline.
 */
@Composable
internal fun Timeline(s: Studio, modifier: Modifier = Modifier, go: (Part) -> Unit = {}) {
    val p = s.project ?: return
    var zoom by remember { mutableStateOf(18f) }
    val hs = rememberScrollState()
    val vs = rememberScrollState()
    Column(modifier) {
        Row(Modifier.fillMaxWidth().height(36.dp).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            var adding by remember { mutableStateOf(false) }
            TextButton({ adding = true }, contentPadding = androidx.compose.foundation.layout.PaddingValues(start = 4.dp, end = 10.dp), modifier = Modifier.height(32.dp)) {
                androidx.compose.material3.Icon(Icons.Outlined.Add, null, Modifier.size(18.dp)); Gap(4.dp); EuLabel("Add a track")
            }
            if (adding) AddTrack(s, "this computer", { adding = false }) { when (it) { After.SOUND -> go(Part.SOUND); After.MICROPHONE -> go(Part.RECORD); After.STAY -> {} } }
            Gap(8.dp)
            if (s.placed == null && s.clipChosen == null) EuMouseTooltip("Drag a block to move it, its right edge to repeat or cut it; the right button takes it off. Double-click a row to place the chosen block there. A recording: drag to move it, either end to trim it. On the bar numbers: click to go there, drag to mark what loops.") {
                Text("Click a block to choose it, drag it to move it", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Spacer(Modifier.weight(1f))
            s.placed?.let { pl ->
                val name = p.patterns[pl.pattern]?.name ?: pl.pattern
                val blank = p.patterns[pl.pattern]?.notes.isNullOrEmpty()
                SelectionContainer(Modifier.weight(6f, fill = false)) {
                    Text("$name · ${Describe.barBeat(p, pl.at)}, ${num(p.lengthOf(pl) / p.barBeats)} bars" + if (blank) " · empty" else "",
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Gap(6.dp)
                // an empty block says how it is filled; a full one, the ordinary things done to it (Jim, 2026-12-17: "move around and work with and copy repeat etc.")
                if (blank) {
                    TextButton({ go(Part.RECORD) }) { EuLabel("Hum or play it") }
                    TextButton({ go(Part.NOTES) }) { EuLabel("Write it") }
                } else {
                    EuMouseTooltip("Play it once more straight after itself; what follows on its row moves along") { TextButton({ s.repeatPlacement(pl) }) { EuLabel("Repeat") } }
                    EuMouseTooltip("Copy it, then Paste puts it where the song stands, on the chosen row") { TextButton({ s.copiedBlock = pl; s.line = "$name copied. Click a bar number and a row, then Paste" }) { EuLabel("Copy") } }
                }
                TextButton({ s.removePlacement(pl) }) { EuLabel("Take off") }
                var more by remember { mutableStateOf(false) }
                var deleting by remember { mutableStateOf(false) }
                Box {
                    IconAct(Icons.Outlined.MoreVert, "More for this block") { more = true }
                    DropdownMenu(more, { more = false }) {
                        EuMenuItem({ Text("New block after this track's last") }, { more = false; s.newPattern() })
                        if (blank) EuMenuItem({ Text("Repeat") }, { more = false; s.repeatPlacement(pl) })
                        EuMenuItem({ Text("Loop this block") }, { more = false; s.setLoop(LoopRange(pl.at, pl.at + p.lengthOf(pl))); if (!s.looping) s.toggleLoop(); s.line = "Looping $name" })
                        androidx.compose.material3.HorizontalDivider()
                        EuMenuItem({ Text("Delete block…", color = MaterialTheme.colorScheme.error) }, { more = false; deleting = true })
                    }
                }
                if (deleting) com.eumeter.look.EuConfirm(title = "Delete $name?", confirm = "Delete", destructive = true, text = com.eumeter.eustudio.Removal.askPattern(p, pl.pattern),
                    onConfirm = { deleting = false; s.deletePattern(pl.pattern) }, onDismiss = { deleting = false })
            }
            s.copiedBlock?.let { c ->
                val row = s.trackId ?: c.track
                EuMouseTooltip("${p.patterns[c.pattern]?.name ?: "The copied block"} in the bar where the song stands, on ${p.track(row)?.name ?: "the chosen row"}") {
                    TextButton({ s.pasteBlock(row, Math.floor(s.beat / p.barBeats + 1e-9) * p.barBeats) }) { EuLabel("Paste") }
                }
            }
            s.clipChosen?.let { c ->
                SelectionContainer {
                    Text("${c.file.substringAfterLast('/')} · ${Describe.barBeat(p, c.at)}, ${num(c.length)} s" + (if (c.start > 0) " from ${num(c.start)} s in" else ""),
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                }
                TextButton({ s.removeClip(c) }) { EuLabel("Take off") }
            }
            IconAct(Icons.Outlined.ZoomOut, "Show more bars", enabled = zoom > 6f) { zoom = maxOf(6f, zoom / 1.3f) }
            IconAct(Icons.Outlined.ZoomIn, "Show fewer bars, larger", enabled = zoom < 80f) { zoom = minOf(80f, zoom * 1.3f) }
        }
        if (p.tracks.isEmpty()) Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            Text("A song is made of tracks: a beat, a bass, chords, a tune. Add one, press Play, then add the next.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        else Row(Modifier.weight(1f).fillMaxWidth().verticalScroll(vs)) {
            Column(Modifier.width(HEAD)) {
                Spacer(Modifier.height(RULER))
                for (t in p.tracks) TrackHead(s, t)
            }
            Box(Modifier.weight(1f).horizontalScroll(hs)) { Blocks(s, zoom) }
        }
        HorizontalScrollbar(rememberScrollbarAdapter(hs), Modifier.fillMaxWidth().padding(start = HEAD).height(8.dp))
    }
}

@Composable
private fun TrackHead(s: Studio, t: Track) {
    val chosen = s.trackId == t.id
    Row(
        Modifier.height(ROW).fillMaxWidth().background(if (chosen) MaterialTheme.colorScheme.surfaceVariant else Color.Transparent)
            .clickable { s.selectTrack(t.id) }.padding(start = 12.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(t.name, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis,
            color = if (chosen) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface, modifier = Modifier.weight(1f))
        Letter("M", "Mute", t.mute) { s.setTrack(t.copy(mute = !t.mute)) }
        Letter("S", "Solo: only the soloed tracks sound", t.solo) { s.setTrack(t.copy(solo = !t.solo)) }
        IconAct(Icons.Outlined.Add, "Put the chosen block on this track, after what it already plays", size = 26.dp) { s.placeAtEnd(t.id) }
    }
}

/** A one-letter switch (M, S): lit in the accent when on. */
@Composable
internal fun Letter(letter: String, label: String, on: Boolean, onClick: () -> Unit) {
    EuMouseTooltip(label) {
        Box(
            Modifier.padding(horizontal = 2.dp).size(22.dp).clip(RoundedCornerShape(4.dp))
                .background(if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHigh).clickable(onClick = onClick),
            contentAlignment = Alignment.Center,
        ) { Text(letter, style = MaterialTheme.typography.labelSmall, color = if (on) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant) }
    }
}

private enum class Hold { NONE, MOVE, LENGTH, RULER, CLIP_MOVE, CLIP_FROM, CLIP_TO }

@Composable
private fun Blocks(s: Studio, zoom: Float) {
    val p = s.project ?: return
    val d = LocalDensity.current
    val ppb = with(d) { zoom.dp.toPx() }
    val ruler = with(d) { RULER.toPx() }
    val row = with(d) { ROW.toPx() }
    val bar = p.barBeats
    // always room to the right of the last block to put the next one
    val beats = maxOf(p.endBeats + bar * 8, bar * 24)
    val colors = MaterialTheme.colorScheme
    val tm = rememberTextMeasurer()
    val small = TextStyle(fontSize = 11.sp, color = colors.onSurfaceVariant)

    var hold by remember { mutableStateOf(Hold.NONE) }
    var grab by remember { mutableStateOf(0.0) }
    var rulerFrom by remember { mutableStateOf(0.0) }
    var marking by remember { mutableStateOf<LoopRange?>(null) }
    var lastClick by remember { mutableStateOf(0L) }
    var lastAt by remember { mutableStateOf(Offset.Zero) }
    // the recording in hand: as it was when the drag began, and how long its file is
    var clipWas by remember { mutableStateOf<Clip?>(null) }
    var clipWhole by remember { mutableStateOf(0.0) }
    val spb = 60.0 / p.tempo

    fun beatAt(x: Float) = (x / ppb).toDouble()
    fun rowAt(y: Float) = ((y - ruler) / row).toInt()

    Box(Modifier.size(with(d) { (beats * ppb).toFloat().toDp() }, RULER + ROW * p.tracks.size)) {
        Canvas(Modifier.matchParentSize().press(
            onDown = { at, secondary ->
                val b = beatAt(at.x)
                if (at.y < ruler) {
                    if (secondary) { s.setLoop(null); false }
                    else { hold = Hold.RULER; rulerFrom = Math.round(b).toDouble(); marking = null; true }
                } else {
                    val t = p.tracks.getOrNull(rowAt(at.y))
                    if (t == null) false else {
                        s.selectTrack(t.id)
                        val hit = p.arrangement.lastOrNull { it.track == t.id && b >= it.at && b < it.at + p.lengthOf(it) }
                        val clip = p.clips.lastOrNull { it.track == t.id && b >= it.at && b < it.at + p.beatsOf(it) }
                        when {
                            clip != null && secondary -> { s.removeClip(clip); false }
                            clip != null -> {
                                s.clipChosen = clip; s.placed = null
                                val x0 = (clip.at * ppb).toFloat(); val x1 = ((clip.at + p.beatsOf(clip)) * ppb).toFloat()
                                // either end trims, when the block is wide enough to have a middle too
                                val ends = x1 - x0 > 24 * d.density
                                hold = if (ends && at.x > x1 - 7 * d.density) Hold.CLIP_TO else if (ends && at.x < x0 + 7 * d.density) Hold.CLIP_FROM else Hold.CLIP_MOVE
                                grab = b - clip.at
                                clipWas = clip; clipWhole = s.secondsOf(clip.file) ?: (clip.start + clip.length)
                                true
                            }
                            hit != null && secondary -> { s.removePlacement(hit); false }
                            hit != null -> {
                                s.placed = hit; s.patternId = hit.pattern; s.clipChosen = null
                                val endX = ((hit.at + p.lengthOf(hit)) * ppb).toFloat()
                                hold = if (at.x > endX - 7 * d.density) Hold.LENGTH else Hold.MOVE
                                grab = b - hit.at
                                true
                            }
                            else -> {
                                val now = System.currentTimeMillis()
                                if (now - lastClick < 450 && (at - lastAt).getDistance() < 8 * d.density) { lastClick = 0; s.place(t.id, Math.floor(b / bar) * bar) }
                                else { lastClick = now; lastAt = at; s.placed = null; s.clipChosen = null }
                                false
                            }
                        }
                    }
                }
            },
            onMove = { at ->
                val b = beatAt(at.x)
                val cur = s.placed
                when (hold) {
                    Hold.MOVE -> if (cur != null) {
                        val t = p.tracks.getOrNull(rowAt(at.y))?.id ?: cur.track
                        val to = cur.copy(at = maxOf(0.0, Math.round(b - grab).toDouble()), track = t)
                        if (to != cur) { s.replacePlacement(cur, to, save = false); s.trackId = t }
                    }
                    Hold.LENGTH -> if (cur != null) {
                        val to = cur.copy(length = maxOf(1.0, Math.round(b - cur.at).toDouble()))
                        if (to != cur) s.replacePlacement(cur, to, save = false)
                    }
                    Hold.RULER -> {
                        val to = maxOf(0.0, Math.round(b).toDouble())
                        marking = if (to != rulerFrom) LoopRange(minOf(rulerFrom, to), maxOf(rulerFrom, to)) else null
                    }
                    Hold.CLIP_MOVE -> s.clipChosen?.let { c ->
                        // set on quarter beats: a recording seldom starts on a bar line
                        val to = c.copy(at = maxOf(0.0, Math.round((b - grab) * 4) / 4.0), track = p.tracks.getOrNull(rowAt(at.y))?.id ?: c.track)
                        if (to != c) { s.replaceClip(c, to, save = false); s.trackId = to.track }
                    }
                    Hold.CLIP_TO -> s.clipChosen?.let { c ->
                        // the right end: more or less of the recording plays, never more than there is
                        val to = c.copy(length = r3(((b - c.at) * spb).coerceIn(minOf(0.05, clipWhole - c.start), clipWhole - c.start)))
                        if (to != c) s.replaceClip(c, to, save = false)
                    }
                    Hold.CLIP_FROM -> { val was = clipWas; val c = s.clipChosen; if (was != null && c != null) {
                        // the left end: the sound stays where it is in time, and begins later (or earlier, as far as the recording goes)
                        val by = ((b - was.at) * spb).coerceIn(maxOf(-was.start, -was.at * spb), was.length - minOf(0.05, was.length))
                        val to = was.copy(at = r3(was.at + by / spb), start = r3(was.start + by), length = r3(was.length - by))
                        if (to != c) s.replaceClip(c, to, save = false)
                    } }
                    Hold.NONE -> {}
                }
            },
            onUp = { moved ->
                when (hold) {
                    Hold.CLIP_MOVE, Hold.CLIP_FROM, Hold.CLIP_TO -> { s.commit(); clipWas = null }
                    Hold.MOVE, Hold.LENGTH -> s.commit()
                    Hold.RULER -> {
                        val m = marking
                        if (moved && m != null) { s.setLoop(m); if (!s.looping) s.toggleLoop() } else s.seek(rulerFrom)
                        marking = null
                    }
                    Hold.NONE -> {}
                }
                hold = Hold.NONE
            },
        )) {
            // rows, and the bar lines through them
            p.tracks.forEachIndexed { k, t ->
                if (t.id == s.trackId) drawRect(colors.surfaceVariant.copy(alpha = 0.5f), Offset(0f, ruler + k * row), Size(size.width, row))
                drawLine(colors.outline, Offset(0f, ruler + (k + 1) * row), Offset(size.width, ruler + (k + 1) * row))
            }
            val barPx = (bar * ppb).toFloat()
            // bar numbers as often as they fit
            val every = generateSequence(1) { it * 2 }.first { it * barPx >= 34 * density }
            var n = 0
            while (n * barPx < size.width) {
                val x = n * barPx
                drawLine(colors.outline.copy(alpha = if (n % every == 0) 1f else 0.5f), Offset(x, if (n % every == 0) 0f else ruler), Offset(x, size.height))
                if (n % every == 0) drawText(tm.measure((n + 1).toString(), small), topLeft = Offset(x + 4 * density, 3 * density))
                n++
            }
            // what goes round
            (marking ?: p.loop)?.let { l ->
                drawRect(colors.primary.copy(alpha = if (s.looping || marking != null) 0.45f else 0.18f), Offset((l.from * ppb).toFloat(), 0f), Size(((l.to - l.from) * ppb).toFloat(), ruler))
            }
            // the blocks
            val anySolo = p.tracks.any { it.solo }
            for (pl in p.arrangement) {
                val k = p.tracks.indexOfFirst { it.id == pl.track }
                if (k < 0) continue
                val t = p.tracks[k]
                val pat = p.patterns[pl.pattern]
                val len = p.lengthOf(pl)
                val x = (pl.at * ppb).toFloat(); val w = (len * ppb).toFloat() - 1f
                val y = ruler + k * row + 3 * density; val h = row - 6 * density
                val quiet = t.mute || (anySolo && !t.solo)
                val chosen = pl == s.placed
                val base = if (quiet) colors.onSurfaceVariant else colors.primary
                drawRoundRect(base.copy(alpha = if (chosen) 0.5f else 0.28f), Offset(x, y), Size(w, h), CornerRadius(4 * density))
                drawRoundRect(base.copy(alpha = if (chosen) 1f else 0.6f), Offset(x, y), Size(w, h), CornerRadius(4 * density), style = Stroke(if (chosen) 1.5f * density else 1f))
                if (pat != null && pat.length > 0) {
                    // the notes in small, and a tick wherever the pattern begins again
                    val lo = pat.notes.minOfOrNull { it.pitch } ?: 0
                    val hi = maxOf(lo + 1, pat.notes.maxOfOrNull { it.pitch } ?: 1)
                    var rep = 0
                    while (rep * pat.length < len) {
                        val at = rep * pat.length
                        if (rep > 0) drawLine(base.copy(alpha = 0.7f), Offset(x + (at * ppb).toFloat(), y), Offset(x + (at * ppb).toFloat(), y + 6 * density))
                        for (note in pat.notes) {
                            if (note.start >= pat.length || at + note.start >= len) continue
                            val nx = x + ((at + note.start) * ppb).toFloat()
                            val nw = ((minOf(at + note.start + note.length, len) - at - note.start) * ppb).toFloat().coerceAtLeast(2f)
                            val ny = y + h - 5 * density - (note.pitch - lo).toFloat() / (hi - lo) * (h - 22 * density)
                            drawRect(base, Offset(nx, ny), Size(nw - 1f, 2 * density))
                        }
                        rep++
                    }
                }
                if (w > 24 * density) drawText(
                    tm.measure(pat?.name ?: pl.pattern, small.copy(color = colors.onSurface), overflow = TextOverflow.Ellipsis, maxLines = 1,
                        constraints = Constraints(maxWidth = (w - 8 * density).toInt().coerceAtLeast(1))),
                    topLeft = Offset(x + 5 * density, y + 2 * density),
                )
            }
        }
        // THE RECORDINGS, each as a block with the outline of the part of it that plays
        Canvas(Modifier.matchParentSize()) {
            val anySolo = p.tracks.any { it.solo }
            for (c in p.clips) {
                val k = p.tracks.indexOfFirst { it.id == c.track }
                if (k < 0) continue
                val t = p.tracks[k]
                val x = (c.at * ppb).toFloat(); val w = maxOf(2f, (p.beatsOf(c) * ppb).toFloat() - 1f)
                val y = ruler + k * row + 3 * density; val h = row - 6 * density
                val chosen = c == s.clipChosen
                val base = if (t.mute || (anySolo && !t.solo)) colors.onSurfaceVariant else colors.primary
                drawRoundRect(colors.surface, Offset(x, y), Size(w, h), CornerRadius(4 * density))
                drawRoundRect(base.copy(alpha = if (chosen) 0.3f else 0.14f), Offset(x, y), Size(w, h), CornerRadius(4 * density))
                val wav = s.folder?.let { com.eumeter.eustudio.ProjectFiles.sampleFile(it, c.file) }?.takeIf { it.isFile }?.let { runCatching { com.eumeter.eustudio.Samples.load(it) }.getOrNull() }
                if (wav != null) {
                    // the loudest sample under each pixel, of the part between its two ends
                    val from = c.start * wav.sampleRate
                    val per = c.length * wav.sampleRate / w
                    val mid = y + h / 2
                    var px = 0
                    while (px < w.toInt()) {
                        var top = 0f
                        var i = (from + px * per).toInt()
                        val end = minOf((from + (px + 1) * per).toInt(), wav.mono.size)
                        val step = maxOf(1, (per / 24).toInt())
                        while (i < end) { val v = Math.abs(wav.mono[i]); if (v > top) top = v; i += step }
                        val half = maxOf(0.5f, top * (h / 2 - 2 * density))
                        drawLine(base, Offset(x + px + 0.5f, mid - half), Offset(x + px + 0.5f, mid + half))
                        px++
                    }
                } else drawText(tm.measure("${c.file} cannot be read", small.copy(color = colors.error), overflow = TextOverflow.Ellipsis, maxLines = 1,
                    constraints = Constraints(maxWidth = (w - 8 * density).toInt().coerceAtLeast(1))), topLeft = Offset(x + 5 * density, y + 14 * density))
                drawRoundRect(base.copy(alpha = if (chosen) 1f else 0.6f), Offset(x, y), Size(w, h), CornerRadius(4 * density), style = Stroke(if (chosen) 1.5f * density else 1f))
                if (w > 40 * density) drawText(
                    tm.measure(c.file.substringAfterLast('/').removeSuffix(".wav"), small.copy(color = colors.onSurface), overflow = TextOverflow.Ellipsis, maxLines = 1,
                        constraints = Constraints(maxWidth = (w - 8 * density).toInt().coerceAtLeast(1))),
                    topLeft = Offset(x + 5 * density, y + 2 * density),
                )
            }
        }
        // the playhead on a layer of its own: while playing, only this is drawn again each frame
        Canvas(Modifier.matchParentSize()) {
            val x = (s.beat * ppb).toFloat()
            drawLine(colors.onSurface, Offset(x, 0f), Offset(x, size.height), strokeWidth = 1.5f * density)
        }
    }
}
