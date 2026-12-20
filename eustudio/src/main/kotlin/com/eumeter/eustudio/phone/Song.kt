package com.eumeter.eustudio.phone

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.outlined.Draw
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.GridOn
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Piano
import androidx.compose.material.icons.outlined.RemoveCircleOutline
import androidx.compose.material.icons.outlined.Repeat
import androidx.compose.material.icons.outlined.TouchApp
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.eumeter.eustudio.Arrange
import com.eumeter.eustudio.Describe
import com.eumeter.eustudio.LoopRange
import com.eumeter.eustudio.Placement
import com.eumeter.eustudio.Project
import com.eumeter.eustudio.Removal
import com.eumeter.eustudio.Track
import com.eumeter.eustudio.WaveInstrument
import com.eumeter.eustudio.studio.AddTrack
import com.eumeter.eustudio.studio.After
import com.eumeter.eustudio.studio.RenameDialog
import com.eumeter.eustudio.studio.Studio
import com.eumeter.look.EuConfirm
import com.eumeter.look.EuLabel
import com.eumeter.look.EuMenuItem

/**
 * THE SONG: every track and what it plays when, the way to add a track under
 * them, and at the foot what can be done to the one thing chosen (a block, a
 * recording, an empty place, a track). The first act is the plain one; rare
 * ones are under its three dots.
 */
@Composable
internal fun SongPage(s: Studio, p: Project, low: Boolean, flat: Boolean, go: (Place) -> Unit, record: (Way) -> Unit) {
    var adding by remember { mutableStateOf(false) }
    var spot by remember { mutableStateOf<Spot?>(null) }
    val tracks = @Composable {
        BlockGrid(s, p, spot, { spot = it }) { go(Place.NOTES) }
        FilledTonalButton({ adding = true }, Modifier.padding(start = 8.dp, top = 12.dp, bottom = 12.dp)) { Icon(Icons.Outlined.Add, null); EuLabel("Add a track", Modifier.padding(start = 6.dp)) }
    }
    Column(Modifier.fillMaxSize()) {
        if (p.tracks.isEmpty()) Empty(Modifier.weight(1f), "An empty song", "A song is made of tracks: a beat, a bass, chords, a tune. Add one, press Play, then add the next.", "Add a track") { adding = true }
        // little height: what can be done stands beside the tracks, or, with little width too, scrolls with them
        else if (flat) Row(Modifier.fillMaxSize()) {
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) { tracks() }
            androidx.compose.material3.VerticalDivider()
            Column(Modifier.width(320.dp).verticalScroll(rememberScrollState())) { Chosen(s, p, spot, go, record) { spot = null } }
        } else if (low) Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            tracks(); HorizontalDivider(); Chosen(s, p, spot, go, record) { spot = null }
        } else {
            Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())) { tracks() }
            HorizontalDivider()
            Chosen(s, p, spot, go, record) { spot = null }
        }
    }
    if (adding) AddTrack(s, "this phone", { adding = false }) { when (it) { After.SOUND -> go(Place.SOUND); After.MICROPHONE -> record(Way.MICROPHONE); After.STAY -> spot = null } }
}

/** An empty place on the grid that was tapped: where a copied block goes. */
data class Spot(val track: String, val at: Double)

/**
 * THE GRID OF TRACKS AND BLOCKS (Jim, 2026-12-17: "see the grid overall of the tracks and segments to move around
 * and work with and copy repeat etc. normal stuff"). A row per track, named with what kind of sound it makes; its
 * blocks drawn where they play, bar by bar, each with a sketch of its notes. Tap a block to choose it (twice: its
 * notes); hold it and drag to move it (to another row where the same kind of sound plays); tap an empty place to put
 * a copied block there. What can be done to the chosen block is at the foot of the page ([Chosen]).
 */
@Composable
private fun BlockGrid(s: Studio, p: Project, spot: Spot?, onSpot: (Spot?) -> Unit, toNotes: () -> Unit) {
    val den = LocalDensity.current
    // the rows are as tall as their two lines need when the phone's letters are large
    val large = den.fontScale.coerceIn(1f, 2f)
    val rowDp = (30 + 22 * large).dp; val headDp = (4 + 14 * large).dp
    val rowH = with(den) { rowDp.toPx() }
    val barW = with(den) { 64.dp.toPx() }
    val headH = with(den) { headDp.toPx() }
    val colors = MaterialTheme.colorScheme
    val measurer = rememberTextMeasurer()
    var dragging by remember { mutableStateOf<Placement?>(null) }
    val bars = maxOf(16, Math.ceil(p.endBeats / p.barBeats).toInt() + 4)
    val tracks = p.tracks
    val pNow by rememberUpdatedState(p)

    fun blockAt(o: Offset, q: Project): Placement? {
        val row = (o.y - headH).div(rowH).toInt()
        val t = q.tracks.getOrNull(row) ?: return null
        val beat = o.x / barW * q.barBeats
        return q.arrangement.firstOrNull { it.track == t.id && beat >= it.at && beat < it.at + q.lengthOf(it) }
    }
    fun clipAt(o: Offset, q: Project): com.eumeter.eustudio.Clip? {
        val t = q.tracks.getOrNull((o.y - headH).div(rowH).toInt()) ?: return null
        val beat = o.x / barW * q.barBeats
        return q.clips.firstOrNull { it.track == t.id && beat >= it.at && beat < it.at + q.beatsOf(it) }
    }

    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth()) {
            // the rows' names stay put while the bars scroll
            Column(Modifier.width((76 + 20 * large).dp)) {
                Box(Modifier.height(headDp)) {}
                tracks.forEach { t ->
                    // what kind of sound it makes, in other words than the pages below are named with
                    val kind = when (p.instruments[t.instrument]) { is com.eumeter.eustudio.DrumInstrument -> "Drum kit"; is WaveInstrument -> "Drawn sound"; null -> "Recordings"; else -> "Own sound" }
                    Column(Modifier.fillMaxWidth().height(rowDp).clickable(onClickLabel = "Choose ${t.name}") { s.selectTrack(t.id); s.placed = null; s.clipChosen = null; onSpot(null) }.padding(start = 8.dp, end = 4.dp), verticalArrangement = Arrangement.Center) {
                        Text(t.name, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            color = if (t.id == s.trackId) colors.primary else colors.onSurface)
                        Text(if (t.mute) "Muted" else if (t.solo) "Solo" else kind, style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
            Box(Modifier.weight(1f).horizontalScroll(rememberScrollState())) {
                val w = with(den) { (bars * barW).toDp() }
                val h = with(den) { (headH + tracks.size * rowH).toDp() }
                Canvas(Modifier.width(w).height(h)
                    .pointerInput(rowH) {
                        detectTapGestures(
                            onDoubleTap = { o -> val q = pNow; blockAt(o, q)?.let { pl -> s.selectTrack(pl.track); s.patternId = pl.pattern; s.placed = pl; toNotes() } },
                            onTap = { o ->
                                val q = pNow
                                val pl = blockAt(o, q)
                                val clip = if (pl == null) clipAt(o, q) else null
                                val t = q.tracks.getOrNull(((o.y - headH) / rowH).toInt())
                                when {
                                    pl != null -> { s.selectTrack(pl.track); s.patternId = pl.pattern; s.placed = pl; s.clipChosen = null; onSpot(null) }
                                    clip != null -> { s.selectTrack(clip.track); s.clipChosen = clip; s.placed = null; onSpot(null) }
                                    t != null -> {
                                        s.selectTrack(t.id); s.placed = null; s.clipChosen = null
                                        onSpot(Spot(t.id, Math.floor((o.x / barW).toDouble()) * q.barBeats))
                                    }
                                }
                            },
                        )
                    }
                    .pointerInput(rowH) {
                        var start = Offset.Zero
                        var from: Placement? = null
                        detectDragGesturesAfterLongPress(
                            onDragStart = { o -> start = o; from = blockAt(o, pNow); dragging = from; from?.let { s.selectTrack(it.track); s.patternId = it.pattern; s.placed = it } },
                            onDrag = { change, _ ->
                                val pl = s.placed ?: return@detectDragGesturesAfterLongPress
                                val q = pNow
                                change.consume()
                                val o0 = from ?: return@detectDragGesturesAfterLongPress
                                val dx = change.position.x - start.x
                                val at = maxOf(0.0, o0.at + Math.round(dx / barW) * q.barBeats)
                                val row = ((change.position.y - headH) / rowH).toInt().coerceIn(0, q.tracks.size - 1)
                                val track = q.tracks[row].id
                                if (at != pl.at || track != pl.track) s.moveBlock(pl, track, at, save = false)
                            },
                            onDragEnd = { dragging = null; from = null; s.commit() },
                            onDragCancel = { dragging = null; from = null; s.commit() },
                        )
                    }) {
                    val label = TextStyle(fontSize = 11.sp, color = colors.onSurfaceVariant)
                    // bar numbers and lines
                    for (b in 0 until bars) {
                        val x = b * barW
                        drawLine(colors.outline.copy(alpha = if (b % 4 == 0) 0.6f else 0.25f), Offset(x, headH), Offset(x, size.height), 0.75f * density)
                        if (b % 2 == 0) drawText(measurer, "${b + 1}", Offset(x + 3f, 0f), label)
                    }
                    p.loop?.let { l ->
                        drawRect(colors.primary.copy(alpha = 0.10f), Offset((l.from / p.barBeats * barW).toFloat(), 0f), Size(((l.to - l.from) / p.barBeats * barW).toFloat(), headH))
                    }
                    tracks.forEachIndexed { r, t ->
                        val y = headH + r * rowH
                        drawLine(colors.outlineVariant.copy(alpha = 0.4f), Offset(0f, y + rowH), Offset(size.width, y + rowH), 1f)
                        val tint = when (Arrange.kindOf(p, t.id)) { Arrange.Kind.DRUMS -> colors.tertiary; Arrange.Kind.NOTES -> colors.primary; Arrange.Kind.RECORDINGS -> colors.secondary }
                        p.arrangement.filter { it.track == t.id }.forEach { pl ->
                            val x0 = (pl.at / p.barBeats * barW).toFloat()
                            val len = p.lengthOf(pl)
                            val bw = (len / p.barBeats * barW).toFloat()
                            val top = y + 4f; val bh = rowH - 8f
                            val chosen = s.placed == pl
                            drawRoundRect(tint.copy(alpha = if (t.mute) 0.12f else 0.28f), Offset(x0 + 1f, top), Size(bw - 2f, bh), CornerRadius(8f))
                            if (chosen) drawRoundRect(colors.primary, Offset(x0 + 1f, top), Size(bw - 2f, bh), CornerRadius(8f), style = Stroke(if (dragging == pl) 4f else 2.5f))
                            val pat = p.patterns[pl.pattern]
                            // a sketch of the notes, repeated as the block repeats
                            if (pat != null && pat.length > 0 && pat.notes.isNotEmpty()) {
                                val lo = pat.notes.minOf { it.pitch }; val hi = maxOf(lo + 1, pat.notes.maxOf { it.pitch })
                                var rep = 0.0
                                while (rep < len - 1e-9) {
                                    if (rep > 0) drawLine(tint.copy(alpha = 0.5f), Offset(x0 + (rep / p.barBeats * barW).toFloat(), top + 4f), Offset(x0 + (rep / p.barBeats * barW).toFloat(), top + bh - 4f), 1f)
                                    pat.notes.forEach { n ->
                                        if (rep + n.start >= len) return@forEach
                                        val nx = x0 + ((rep + n.start) / p.barBeats * barW).toFloat()
                                        val nw = maxOf(2f, (minOf(n.length, len - rep - n.start) / p.barBeats * barW).toFloat())
                                        val ny = top + 16f + (bh - 20f) * (1f - (n.pitch - lo).toFloat() / (hi - lo))
                                        drawRect(tint.copy(alpha = 0.9f), Offset(nx, ny - 1.5f), Size(nw, 3f))
                                    }
                                    rep += pat.length
                                }
                            }
                            drawText(measurer.measure(pat?.name ?: pl.pattern, TextStyle(fontSize = 11.sp, color = colors.onSurface), TextOverflow.Ellipsis, maxLines = 1,
                                constraints = androidx.compose.ui.unit.Constraints(maxWidth = maxOf(1, (bw - 10f).toInt()))), topLeft = Offset(x0 + 6f, top + 1f))
                        }
                        p.clips.filter { it.track == t.id }.forEach { c ->
                            val x0 = (c.at / p.barBeats * barW).toFloat()
                            val bw = (p.beatsOf(c) / p.barBeats * barW).toFloat()
                            drawRoundRect(colors.secondary.copy(alpha = 0.28f), Offset(x0 + 1f, y + 4f), Size(bw - 2f, rowH - 8f), CornerRadius(8f))
                            if (s.clipChosen == c) drawRoundRect(colors.primary, Offset(x0 + 1f, y + 4f), Size(bw - 2f, rowH - 8f), CornerRadius(8f), style = Stroke(2.5f))
                            drawText(measurer.measure(c.file.substringAfterLast('/'), TextStyle(fontSize = 11.sp, color = colors.onSurface), TextOverflow.Ellipsis, maxLines = 1,
                                constraints = androidx.compose.ui.unit.Constraints(maxWidth = maxOf(1, (bw - 10f).toInt()))), topLeft = Offset(x0 + 6f, y + 5f))
                        }
                    }
                    spot?.let { sp ->
                        val r = tracks.indexOfFirst { it.id == sp.track }
                        if (r >= 0) drawRoundRect(colors.primary.copy(alpha = 0.8f), Offset((sp.at / p.barBeats * barW).toFloat() + 2f, headH + r * rowH + 5f), Size(barW - 4f, rowH - 10f),
                            CornerRadius(8f), style = Stroke(2f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 6f))))
                    }
                    // where the piece is
                    val px = (s.beat / p.barBeats * barW).toFloat()
                    drawLine(colors.primary, Offset(px, 0f), Offset(px, size.height), 2f)
                }
            }
        }
    }
}

/** One act among equals in the panel at the foot. */
@Composable
private fun RowScope.Act(icon: androidx.compose.ui.graphics.vector.ImageVector, word: String, enabled: Boolean = true, main: Boolean = false, onClick: () -> Unit) =
    WordButton(icon, word, onClick, Modifier.weight(1f).padding(horizontal = 2.dp), enabled = enabled, main = main)

/** What can be done to what is chosen. Everything here is a plain button: nothing depends on a fine movement. */
@Composable
private fun Chosen(s: Studio, p: Project, spot: Spot?, go: (Place) -> Unit, record: (Way) -> Unit, onSpotUsed: () -> Unit) {
    val pl = s.placed?.takeIf { it in p.arrangement }
    val clip = s.clipChosen?.takeIf { it in p.clips }
    val track = s.track
    var menu by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf<String?>(null) }
    var naming by remember { mutableStateOf<Pair<String, (String) -> Unit>?>(null) }
    var removing by remember { mutableStateOf<Track?>(null) }
    @Composable fun head(title: String, about: String, items: (@Composable () -> Unit)?) {
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(vertical = 6.dp)) {
                Text(title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(about, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 4, overflow = TextOverflow.Ellipsis)
            }
            if (items != null) Box {
                IconButton({ menu = true }) { Icon(Icons.Outlined.MoreVert, "More for $title") }
                DropdownMenu(menu, { menu = false }) { items() }
            }
        }
    }
    @Composable fun item(word: String, enabled: Boolean = true, danger: Boolean = false, onClick: () -> Unit) =
        EuMenuItem({ Text(word, color = if (danger) MaterialTheme.colorScheme.error else androidx.compose.ui.graphics.Color.Unspecified) }, { menu = false; onClick() }, enabled = enabled)

    Column(Modifier.fillMaxWidth().padding(bottom = 6.dp)) {
        when {
            pl != null -> {
                val pat = p.patterns[pl.pattern]
                val name = pat?.name ?: "The block"
                val drums = Arrange.kindOf(p, pl.track) == Arrange.Kind.DRUMS
                val blank = pat?.notes.isNullOrEmpty()
                head(name, if (blank) "Nothing in it yet. How do you want to fill it?" else "${p.track(pl.track)?.name ?: ""}, ${Describe.barBeat(p, pl.at)}") {
                    if (blank) { item("Repeat") { s.repeatPlacement(pl) }; item("Copy") { s.copiedBlock = pl; s.line = "$name copied. Tap an empty place, then Paste" }; item("Take off the song") { s.removePlacement(pl) }; HorizontalDivider() }
                    item("Earlier by a bar", pl.at > 0) { s.replacePlacement(pl, pl.copy(at = maxOf(0.0, pl.at - p.barBeats)), true) }
                    item("Later by a bar") { s.replacePlacement(pl, pl.copy(at = pl.at + p.barBeats), true) }
                    item("Shorter by a bar", p.lengthOf(pl) > p.barBeats) { s.stretchBlock(pl, -1) }
                    item("Longer by a bar") { s.stretchBlock(pl, 1) }
                    item("Loop this block") { s.setLoop(LoopRange(pl.at, pl.at + p.lengthOf(pl))); if (!s.looping) s.toggleLoop(); s.line = "Looping $name" }
                    item("Rename…") { naming = name to { n -> pat?.let { s.setPattern(it.copy(name = n)) } } }
                    HorizontalDivider()
                    item("Delete block…", danger = true) { deleting = pl.pattern }
                }
                Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp)) {
                    if (blank) {
                        if (drums) Act(Icons.Outlined.TouchApp, "Tap it") { record(Way.TAP) } else Act(Icons.Outlined.Mic, "Hum it") { record(Way.MICROPHONE) }
                        Act(Icons.Outlined.Piano, "Play it") { record(Way.KEYS) }
                        Act(Icons.Outlined.GridOn, "Write it") { go(Place.NOTES) }
                    } else {
                        Act(Icons.Outlined.GridOn, "Edit notes", main = true) { go(Place.NOTES) }
                        Act(Icons.Outlined.Repeat, "Repeat") { s.repeatPlacement(pl) }
                        Act(Icons.Outlined.ContentCopy, "Copy") { s.copiedBlock = pl; s.line = "$name copied. Tap an empty place, then Paste" }
                        Act(Icons.Outlined.RemoveCircleOutline, "Take off") { s.removePlacement(pl) }
                    }
                }
            }
            clip != null -> {
                head(clip.file.substringAfterLast('/'), "${p.track(clip.track)?.name ?: ""}, ${Describe.barBeat(p, clip.at)}", null)
                Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp)) {
                    Act(Icons.AutoMirrored.Outlined.ArrowBack, "Earlier", clip.at > 0) { s.replaceClip(clip, clip.copy(at = maxOf(0.0, clip.at - 1.0)), true) }
                    Act(Icons.AutoMirrored.Outlined.ArrowForward, "Later") { s.replaceClip(clip, clip.copy(at = clip.at + 1.0), true) }
                    Act(Icons.Outlined.RemoveCircleOutline, "Take off") { s.removeClip(clip) }
                }
            }
            spot != null && p.track(spot.track) != null -> {
                val recordings = Arrange.kindOf(p, spot.track) == Arrange.Kind.RECORDINGS
                head("An empty place", "${p.track(spot.track)?.name ?: ""}, ${Describe.barBeat(p, spot.at)}", null)
                Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp)) {
                    if (recordings) Act(Icons.Outlined.Mic, "Record here", main = true) { s.seek(spot.at); onSpotUsed(); record(Way.MICROPHONE) }
                    else Act(Icons.Outlined.Add, "New block", main = true) { s.newPatternAt(spot.track, spot.at); onSpotUsed() }
                    val copied = s.copiedBlock
                    Act(Icons.Outlined.ContentPaste, if (copied == null) "Paste" else "Paste ${p.patterns[copied.pattern]?.name ?: ""}", copied != null && !recordings) { if (s.pasteBlock(spot.track, spot.at)) onSpotUsed() }
                }
            }
            track != null -> {
                val inst = p.instruments[track.instrument]
                head(track.name, (if (track.instrument.isEmpty()) "Recordings" else inst?.let { kindOf(it) } ?: "No sound") + ". Tap a block to choose it, hold it to move it") {
                    if (track.instrument.isNotEmpty()) {
                        item("New block at the end") { s.newPattern() }
                        item("Its block again at the end", s.patternHere != null) { s.placeAtEnd(track.id) }
                    }
                    item(if (track.mute) "Heard again" else "Mute") { s.setTrack(track.copy(mute = !track.mute)) }
                    item("Rename…") { naming = track.name to { n -> s.setTrack(track.copy(name = n)) } }
                    HorizontalDivider()
                    item("Remove track…", danger = true) { removing = track }
                }
                Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp)) {
                    if (track.instrument.isEmpty()) Act(Icons.Outlined.Mic, "Record", main = true) { record(Way.MICROPHONE) }
                    else {
                        Act(Icons.Outlined.GridOn, "Edit notes", main = true) { go(Place.NOTES) }
                        Act(Icons.Outlined.Piano, "Play it") { record(Way.KEYS) }
                        Act(if (inst is WaveInstrument) Icons.Outlined.Draw else Icons.Outlined.GraphicEq, if (inst is WaveInstrument) "Draw sound" else "Its sound") { go(Place.SOUND) }
                    }
                }
            }
        }
    }
    deleting?.let { id ->
        EuConfirm(title = "Delete ${p.patterns[id]?.name ?: "this block"}?", confirm = "Delete", destructive = true,
            text = Removal.askPattern(p, id), onConfirm = { deleting = null; s.deletePattern(id) }, onDismiss = { deleting = null })
    }
    removing?.let { t ->
        EuConfirm(title = "Remove ${t.name}?", confirm = "Remove", destructive = true,
            text = "The track goes with what is placed on it. Its sound and its blocks stay in the piece, and Undo brings the track back.",
            onConfirm = { removing = null; s.removeTrack(t.id) }, onDismiss = { removing = null })
    }
    naming?.let { (was, keep) -> RenameDialog(was, { naming = null }, keep) }
}
