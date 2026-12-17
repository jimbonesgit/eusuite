package com.eumeter.eustudio.phone

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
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
import com.eumeter.eustudio.studio.Studio
import com.eumeter.look.EuConfirm
import com.eumeter.look.EuLabel

/** An empty place on the grid that was tapped: where a copied block goes. */
data class Spot(val track: String, val at: Double)

/**
 * THE GRID OF TRACKS AND BLOCKS (Jim, 2026-12-17: "see the grid overall of the tracks and segments to move around
 * and work with and copy repeat etc. normal stuff"). A row per track, named with what kind of sound it makes; its
 * blocks drawn where they play, bar by bar, each with a sketch of its notes. Tap a block to choose it (twice: its
 * notes); hold it and drag to move it (to another row where the same kind of sound plays); tap an empty place to put
 * a copied block there. What can be done to the chosen block is the row of buttons under the grid.
 */
@Composable
fun BlockGrid(s: Studio, p: Project, toNotes: () -> Unit) {
    val den = LocalDensity.current
    val rowH = with(den) { 48.dp.toPx() }
    val barW = with(den) { 64.dp.toPx() }
    val headH = with(den) { 18.dp.toPx() }
    val colors = MaterialTheme.colorScheme
    val measurer = rememberTextMeasurer()
    var spot by remember { mutableStateOf<Spot?>(null) }
    var dragging by remember { mutableStateOf<Placement?>(null) }
    var removingPattern by remember { mutableStateOf<String?>(null) }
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
            Column(Modifier.width(92.dp).padding(start = 8.dp)) {
                Box(Modifier.height(18.dp)) {}
                tracks.forEach { t ->
                    val kind = when (Arrange.kindOf(p, t.id)) { Arrange.Kind.DRUMS -> "Drums"; Arrange.Kind.NOTES -> "Notes"; Arrange.Kind.RECORDINGS -> "Recordings" }
                    Column(Modifier.height(48.dp), verticalArrangement = Arrangement.Center) {
                        Text(t.name, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            color = if (t.id == s.trackId) colors.primary else colors.onSurface)
                        Text(kind, style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
                    }
                }
            }
            Box(Modifier.weight(1f).horizontalScroll(rememberScrollState())) {
                val w = with(den) { (bars * barW).toDp() }
                val h = with(den) { (headH + tracks.size * rowH).toDp() }
                Canvas(Modifier.width(w).height(h)
                    .pointerInput(Unit) {
                        detectTapGestures(
                            onDoubleTap = { o -> val q = pNow; blockAt(o, q)?.let { pl -> s.selectTrack(pl.track); s.patternId = pl.pattern; s.placed = pl; toNotes() } },
                            onTap = { o ->
                                val q = pNow
                                val pl = blockAt(o, q)
                                val clip = if (pl == null) clipAt(o, q) else null
                                val t = q.tracks.getOrNull(((o.y - headH) / rowH).toInt())
                                when {
                                    pl != null -> { s.selectTrack(pl.track); s.patternId = pl.pattern; s.placed = pl; s.clipChosen = null; spot = null }
                                    clip != null -> { s.selectTrack(clip.track); s.clipChosen = clip; s.placed = null; spot = null }
                                    t != null -> {
                                        s.selectTrack(t.id); s.placed = null; s.clipChosen = null
                                        spot = Spot(t.id, Math.floor((o.x / barW).toDouble()) * q.barBeats)
                                    }
                                }
                            },
                        )
                    }
                    .pointerInput(Unit) {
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
                        drawLine(colors.outlineVariant.copy(alpha = if (b % 4 == 0) 0.7f else 0.3f), Offset(x, headH), Offset(x, size.height), 1f)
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
        BlockActions(s, p, spot, toNotes, onSpotUsed = { spot = null }, onDelete = { removingPattern = it })
    }
    removingPattern?.let { id ->
        EuConfirm(title = "Delete ${p.patterns[id]?.name ?: "this block"}?", confirm = "Delete", destructive = true,
            text = Removal.askPattern(p, id), onConfirm = { removingPattern = null; s.deletePattern(id) }, onDismiss = { removingPattern = null })
    }
}

/** What can be done to the chosen block (or recording, or the empty place tapped), as plain buttons: nothing depends on a fine movement. */
@Composable
private fun BlockActions(s: Studio, p: Project, spot: Spot?, toNotes: () -> Unit, onSpotUsed: () -> Unit, onDelete: (String) -> Unit) {
    val pl = s.placed?.takeIf { it in p.arrangement }
    val clip = s.clipChosen?.takeIf { it in p.clips }
    val name = pl?.let { p.patterns[it.pattern]?.name } ?: "block"
    Column(Modifier.fillMaxWidth()) {
        val about = when {
            pl != null -> "$name, ${Describe.barBeat(p, pl.at)}"
            clip != null -> "${clip.file.substringAfterLast('/')}, ${Describe.barBeat(p, clip.at)}"
            spot != null -> "${p.track(spot.track)?.name ?: ""}, ${Describe.barBeat(p, spot.at)}"
            else -> "Tap a block to choose it, twice to write its notes; hold one to move it"
        }
        Text(about, Modifier.padding(horizontal = 12.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 4.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            if (pl != null) {
                TextButton(onClick = toNotes) { EuLabel("Notes") }
                TextButton(onClick = { s.repeatPlacement(pl) }) { EuLabel("Repeat") }
                TextButton(onClick = { s.copiedBlock = pl; s.line = "$name copied: tap an empty place, then Paste" }) { EuLabel("Copy") }
                TextButton(onClick = { s.replacePlacement(pl, pl.copy(at = maxOf(0.0, pl.at - p.barBeats)), true) }, enabled = pl.at > 0) { EuLabel("Earlier") }
                TextButton(onClick = { s.replacePlacement(pl, pl.copy(at = pl.at + p.barBeats), true) }) { EuLabel("Later") }
                TextButton(onClick = { s.stretchBlock(pl, -1) }, enabled = p.lengthOf(pl) > p.barBeats) { EuLabel("Shorter") }
                TextButton(onClick = { s.stretchBlock(pl, 1) }) { EuLabel("Longer") }
                TextButton(onClick = { s.setLoop(LoopRange(pl.at, pl.at + p.lengthOf(pl))); if (!s.looping) s.toggleLoop(); s.line = "Going round $name" }) { EuLabel("Go round this") }
                TextButton(onClick = { s.removePlacement(pl) }) { EuLabel("Take off") }
                TextButton(onClick = { onDelete(pl.pattern) }) { EuLabel("Delete block…") }
            }
            if (clip != null) {
                TextButton(onClick = { s.replaceClip(clip, clip.copy(at = maxOf(0.0, clip.at - 1.0)), true) }, enabled = clip.at > 0) { EuLabel("Earlier") }
                TextButton(onClick = { s.replaceClip(clip, clip.copy(at = clip.at + 1.0), true) }) { EuLabel("Later") }
                TextButton(onClick = { s.removeClip(clip) }) { EuLabel("Take off") }
            }
            if (pl == null && clip == null) {
                val copied = s.copiedBlock
                if (spot != null && copied != null) TextButton(onClick = { if (s.pasteBlock(spot.track, spot.at)) onSpotUsed() }) { EuLabel("Paste ${p.patterns[copied.pattern]?.name ?: ""}") }
                if (spot != null && Arrange.kindOf(p, spot.track) != Arrange.Kind.RECORDINGS) TextButton(onClick = { s.newPatternAt(spot.track, spot.at); onSpotUsed(); toNotes() }) { EuLabel("New block here") }
                if (p.loop != null) TextButton(onClick = { s.setLoop(null); s.line = "Going round the whole piece" }) { EuLabel("Go round the whole piece") }
            }
        }
    }
}
