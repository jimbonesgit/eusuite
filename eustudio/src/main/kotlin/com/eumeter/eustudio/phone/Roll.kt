package com.eumeter.eustudio.phone

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.ArrowDownward
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.eumeter.eustudio.DrumInstrument
import com.eumeter.eustudio.Note
import com.eumeter.eustudio.NoteEdits
import com.eumeter.eustudio.Pitch
import com.eumeter.eustudio.RollTouch
import com.eumeter.eustudio.studio.Pick
import com.eumeter.eustudio.studio.Studio
import com.eumeter.look.EuIcons
import com.eumeter.look.EuLabel
import com.eumeter.look.EuMenuItem
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * THE NOTE GRID FOR FINGERS. What a finger does here (the rules are the
 * core's RollTouch, tested there):
 *
 *   a tap on an empty place     a note one step long, heard as it lands
 *   a tap on a note             chooses it (again: lets it go)
 *   hold a note, then drag      moves the chosen notes together
 *   hold a note's end, drag     makes the chosen notes longer or shorter
 *   a plain drag                scrolls, both ways
 *   two fingers apart/together  wider or narrower beats (also the − + buttons)
 *
 * Under the grid, the chosen notes have buttons for all of it, so nothing
 * depends on a fine movement: moving and length side by side, how hard they
 * are played and Delete under them, copying behind the three dots. Nothing
 * has to be scrolled sideways but the notes themselves.
 */
@Composable
internal fun NotesPage(s: Studio, flat: Boolean, toSong: () -> Unit) {
    val p = s.project ?: return
    val pat = s.patternHere
    val track = s.track
    if (track == null) { Empty(Modifier.fillMaxSize(), "Notes", "Here the notes of a block are written and moved. Add a track first.", "To the song", toSong); return }
    if (pat == null || track.instrument.isEmpty()) {
        Column(Modifier.fillMaxSize()) {
            TrackPick(s, p, Modifier.padding(horizontal = 12.dp, vertical = 4.dp))
            if (track.instrument.isEmpty()) Empty(Modifier.weight(1f), "${track.name} plays recordings", "It has no notes to write. Choose another track above.")
            else Empty(Modifier.weight(1f), "No block yet", "Notes are written in blocks, and the song is blocks one after another.", "New block") { s.newPattern() }
        }
        return
    }
    val den = LocalDensity.current
    val kit = s.instrument is DrumInstrument
    val shown = remember(s.instrument, p.instruments) { s.shownPitches() }
    val names = remember(s.instrument) { (s.instrument as? DrumInstrument)?.pieces?.associate { it.pitch to it.name }.orEmpty() }
    val rowH = with(den) { (if (kit) 40.dp else 28.dp).toPx() }
    val labelW = with(den) { (if (kit) 76.dp else 40.dp).toPx() * fontScale.coerceIn(1f, 1.5f) }
    var beatPx by remember { mutableFloatStateOf(with(den) { 72.dp.toPx() }) }
    val least = with(den) { 14.dp.toPx() }; val most = with(den) { 320.dp.toPx() }
    val hs = rememberScrollState(); val vs = rememberScrollState()
    val scope = rememberCoroutineScope()
    val measurer = rememberTextMeasurer()
    val scale = if (s.inKey) s.scale else null

    // opened on a pattern: the rows its notes are on, or middle C, come into view
    LaunchedEffect(pat.id, shown) {
        val top = pat.notes.maxOfOrNull { it.pitch } ?: 64
        val row = shown.indexOfFirst { it <= top }.coerceAtLeast(0)
        vs.scrollTo(((row - 3).coerceAtLeast(0) * rowH).toInt())
    }

    /** A note heard for a moment, on the chosen track. */
    fun hear(pitch: Int) { s.noteOn(pitch); scope.launch { delay(180); s.noteOff(pitch) } }

    val patNow by rememberUpdatedState(pat)
    val shownNow by rememberUpdatedState(shown)
    val beatPxNow by rememberUpdatedState(beatPx)
    val gridNow by rememberUpdatedState(s.grid)

    Column(Modifier.fillMaxSize()) {
        // which track, which of its blocks, and how the grid is drawn
        Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            TrackPick(s, p, Modifier.weight(1f, fill = false))
            // the blocks of this track, in the order they play; never by name
            val blocks = p.arrangement.filter { it.track == track.id }.sortedBy { it.at }.map { it.pattern }.distinct()
            Pick(pat.name, blocks.map { it to (p.patterns[it]?.name ?: it) }, Modifier.weight(1f, fill = false), chosen = pat.id, what = "Block",
                more = { close -> EuMenuItem({ Text("New block") }, { close(); s.newPattern() }) }) { s.patternId = it; s.placed = null }
            }
            if (flat && s.chosen.isEmpty()) {
                if (s.clip != null) TextButton(onClick = { s.paste() }) { EuLabel("Paste") }
                if (pat.notes.isNotEmpty()) TextButton(onClick = { s.chooseAll() }) { EuLabel("Choose all") }
            }
            GridMenu(s, p, pat, { beatPx = RollTouch.zoom(beatPx, 1 / 1.4f, least, most) }, { beatPx = RollTouch.zoom(beatPx, 1.4f, least, most) })
        }
        HorizontalDivider()

        val wide = with(den) { (labelW + pat.length.toFloat() * beatPx).toDp() }
        val tall = with(den) { (shown.size * rowH).toDp() }
        val ground = MaterialTheme.colorScheme.background
        val dim = MaterialTheme.colorScheme.surfaceVariant
        val lineC = MaterialTheme.colorScheme.outlineVariant
        val stepC = MaterialTheme.colorScheme.outline
        val ink = MaterialTheme.colorScheme.onSurfaceVariant
        val amber = MaterialTheme.colorScheme.primary
        val bright = MaterialTheme.colorScheme.onSurface
        val chosen = s.chosen
        val playAt = (s.placed?.takeIf { it.pattern == pat.id } ?: p.arrangement.firstOrNull { it.pattern == pat.id && it.track == track.id })?.at ?: 0.0
        val head = if (s.playing) (s.beat - playAt).takeIf { it >= 0 }?.let { it % pat.length } else null

        Box(Modifier.weight(1f).fillMaxWidth().verticalScroll(vs).horizontalScroll(hs)) {
            Canvas(
                Modifier.size(wide, tall)
                    // two fingers: wider or narrower beats. Seen before the scrolling around it, and only taken when two are down.
                    .pointerInput(Unit) {
                        awaitEachGesture {
                            awaitFirstDown(requireUnconsumed = false)
                            do {
                                val e = awaitPointerEvent()
                                if (e.changes.count { it.pressed } >= 2) {
                                    val z = e.calculateZoom()
                                    if (z != 1f) beatPx = RollTouch.zoom(beatPxNow, z, least, most)
                                    e.changes.forEach { it.consume() }
                                }
                            } while (e.changes.any { it.pressed })
                        }
                    }
                    .pointerInput(Unit) {
                        detectTapGestures { pos ->
                            val row = (pos.y / rowH).toInt()
                            val pitch = shownNow.getOrNull(row) ?: return@detectTapGestures
                            // the names down the side: a tap there is only heard
                            if (pos.x - hs.value < labelW) { hear(pitch); return@detectTapGestures }
                            val beat = ((pos.x - labelW) / beatPxNow).toDouble()
                            val now = patNow
                            val hit = RollTouch.hit(now.notes, beat, pitch, FINGER * density / beatPxNow)
                            if (hit != null) s.choose(NoteEdits.toggle(s.chosen, hit.note))
                            else RollTouch.added(beat, pitch, gridNow, now.length)?.let { n ->
                                if (n !in now.notes) { s.setPattern(now.copy(notes = now.notes + n)); s.choose(setOf(n)); hear(pitch) }
                            }
                        }
                    }
                    .pointerInput(Unit) {
                        var base: List<Note> = emptyList()
                        var held: Set<Note> = emptySet()
                        var part: RollTouch.Part? = null
                        var moved = Offset.Zero
                        detectDragGesturesAfterLongPress(
                            onDragStart = { pos ->
                                part = null
                                val pitch = shownNow.getOrNull((pos.y / rowH).toInt())
                                val now = patNow
                                val hit = if (pitch == null || pos.x - hs.value < labelW) null
                                    else RollTouch.hit(now.notes, ((pos.x - labelW) / beatPxNow).toDouble(), pitch, FINGER * density / beatPxNow)
                                if (hit != null) {
                                    if (hit.note !in s.chosen) s.choose(setOf(hit.note))
                                    base = now.notes; held = s.chosen; part = hit.part; moved = Offset.Zero
                                }
                            },
                            onDrag = { change, by ->
                                val what = part ?: return@detectDragGesturesAfterLongPress
                                change.consume()
                                moved += by
                                val now = patNow
                                val r = if (what == RollTouch.Part.END) RollTouch.resized(base, held, (moved.x / beatPxNow).toDouble(), gridNow, now.length)
                                    else NoteEdits.moved(base, held, Math.round(moved.x / beatPxNow / gridNow) * gridNow, Math.round(moved.y / rowH), shownNow, now.length, gridNow)
                                s.setPattern(now.copy(notes = r.notes), save = false)
                                s.choose(r.chosen)
                            },
                            onDragEnd = { if (part != null) s.commit(); part = null },
                            onDragCancel = { if (part != null) s.commit(); part = null },
                        )
                    },
            ) {
                val left = labelW
                // the rows: the black keys' rows darker; with a key shown, the rows outside it darker instead
                shown.forEachIndexed { r, pitch ->
                    val off = if (kit) r % 2 == 1 else if (scale != null) !scale.has(pitch) else Math.floorMod(pitch, 12) in BLACK
                    if (off) drawRect(dim.copy(alpha = 0.35f), Offset(left, r * rowH), Size(size.width - left, rowH))
                    drawLine(lineC.copy(alpha = 0.4f), Offset(left, r * rowH), Offset(size.width, r * rowH))
                }
                // the lines: every step faint, every beat plainer, every bar plain
                val steps = Math.ceil(pat.length / s.grid).toInt()
                val every = if (s.grid * beatPx < 6 * density) Math.ceil(6 * density / (s.grid * beatPx)).toInt() else 1
                for (i in 0..steps step every) {
                    val b = i * s.grid
                    val x = left + (b * beatPx).toFloat()
                    val bar = Math.abs(b / p.barBeats - Math.round(b / p.barBeats)) < 1e-6
                    val beat = Math.abs(b - Math.round(b)) < 1e-6
                    drawLine(stepC.copy(alpha = if (bar) 0.9f else if (beat) 0.45f else 0.18f), Offset(x, 0f), Offset(x, size.height), strokeWidth = (if (bar) 1.5f else 0.75f) * density)
                }
                // the notes
                val rowOf = HashMap<Int, Int>().also { m -> shown.forEachIndexed { r, pitch -> m[pitch] = r } }
                val corner = CornerRadius(4 * density)
                for (n in pat.notes) {
                    val r = rowOf[n.pitch] ?: continue
                    if (n.start >= pat.length) continue
                    val x = left + (n.start * beatPx).toFloat()
                    val w = maxOf(4 * density, (n.length * beatPx).toFloat() - 2f)
                    val on = n in chosen
                    drawRoundRect(amber.copy(alpha = (0.45 + 0.55 * n.velocity).toFloat()), Offset(x + 1f, r * rowH + 2f), Size(w, rowH - 4f), corner)
                    if (on) {
                        drawRoundRect(bright, Offset(x + 1f, r * rowH + 2f), Size(w, rowH - 4f), corner, style = Stroke(2 * density))
                        // its end, where a held finger changes its length
                        drawLine(bright, Offset(x + w - 3 * density, r * rowH + 7f), Offset(x + w - 3 * density, (r + 1) * rowH - 7f), strokeWidth = 2 * density)
                    }
                }
                head?.let { h -> val x = left + (h * beatPx).toFloat(); drawLine(bright, Offset(x, 0f), Offset(x, size.height), strokeWidth = 2f) }
                // the names down the side, staying in sight as the grid scrolls sideways
                val sx = hs.value.toFloat()
                drawRect(ground, Offset(sx, 0f), Size(left, size.height))
                drawLine(lineC, Offset(sx + left, 0f), Offset(sx + left, size.height))
                val first = (vs.value / rowH).toInt().coerceAtLeast(0)
                val style = TextStyle(color = ink, fontSize = 11.sp)
                for (r in first until minOf(shown.size, first + 80)) {
                    val pitch = shown[r]
                    val c = Math.floorMod(pitch, 12) == 0
                    if (kit || c || rowH >= 26 * density) {
                        val text = if (kit) names[pitch] ?: Pitch.name(pitch) else Pitch.name(pitch)
                        val laid = measurer.measure(text, if (c && !kit) style.copy(color = bright) else style, maxLines = 1, softWrap = false)
                        drawText(laid, topLeft = Offset(sx + 6 * density, r * rowH + (rowH - laid.size.height) / 2))
                    }
                }
            }
        }

        // what can be done to the chosen notes, as buttons
        if (flat && chosen.isEmpty()) return@Column // on its side the height is the grid's; these stand at the top
        HorizontalDivider()
        if (chosen.isEmpty()) Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(if (pat.notes.isEmpty()) "Tap the grid to write a note" else "Tap the grid to add a note, a note to change it",
                Modifier.weight(1f).padding(vertical = 10.dp), style = MaterialTheme.typography.bodySmall, color = ink)
            if (s.clip != null) TextButton(onClick = { s.paste() }) { EuLabel("Paste") }
            if (pat.notes.isNotEmpty()) TextButton(onClick = { s.chooseAll() }) { EuLabel("Choose all") }
        } else Column(Modifier.fillMaxWidth().padding(horizontal = 8.dp)) {
            fun resize(by: Double) { val r = RollTouch.resized(pat.notes, chosen, by, s.grid, pat.length); s.setPattern(pat.copy(notes = r.notes)); s.choose(r.chosen) }
            fun move(beats: Double, rows: Int) { val r = NoteEdits.moved(pat.notes, chosen, beats, rows, shown, pat.length, s.grid); s.setPattern(pat.copy(notes = r.notes)); s.choose(r.chosen) }
            Row(Modifier.fillMaxWidth()) {
                WordButton(Icons.AutoMirrored.Outlined.ArrowBack, "Earlier", { move(-s.grid, 0) }, Modifier.weight(1f))
                WordButton(Icons.AutoMirrored.Outlined.ArrowForward, "Later", { move(s.grid, 0) }, Modifier.weight(1f))
                WordButton(Icons.Outlined.ArrowUpward, if (kit) "Up" else "Higher", { move(0.0, -1) }, Modifier.weight(1f))
                WordButton(Icons.Outlined.ArrowDownward, if (kit) "Down" else "Lower", { move(0.0, 1) }, Modifier.weight(1f))
                WordButton(Icons.Outlined.Remove, "Shorter", { resize(-s.grid) }, Modifier.weight(1f))
                WordButton(Icons.Outlined.Add, "Longer", { resize(s.grid) }, Modifier.weight(1f))
            }
            Row(Modifier.fillMaxWidth().padding(start = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(if (chosen.size == 1) "How loud" else "How loud, ${chosen.size} notes", style = MaterialTheme.typography.bodySmall, color = ink)
                val v = chosen.map { it.velocity }.average().toFloat()
                Slider(v, { nv -> val r = NoteEdits.velocity(s.pattern?.notes ?: pat.notes, s.chosen, r2(nv.toDouble())); s.setPattern(pat.copy(notes = r.notes), save = false); s.choose(r.chosen) },
                    Modifier.weight(1f).padding(horizontal = 8.dp), valueRange = 0.05f..1f, onValueChangeFinished = { s.commit() })
                IconButton({ s.deleteChosen() }) { Icon(EuIcons.Delete, "Delete the chosen notes", tint = MaterialTheme.colorScheme.error) }
                var menu by remember { mutableStateOf(false) }
                Box {
                    IconButton({ menu = true }) { Icon(Icons.Outlined.MoreVert, "More for the chosen notes") }
                    DropdownMenu(menu, { menu = false }) {
                        EuMenuItem({ Text("Copy") }, { menu = false; s.copyChosen() })
                        EuMenuItem({ Text("Cut") }, { menu = false; s.cutChosen() })
                        EuMenuItem({ Text("Paste") }, { menu = false; s.paste() }, enabled = s.clip != null)
                        EuMenuItem({ Text("Choose all") }, { menu = false; s.chooseAll() })
                        EuMenuItem({ Text("Let them go") }, { menu = false; s.clearChosen() })
                    }
                }
            }
        }
    }
}

/** How long the block is and how its grid is drawn: set now and then, so behind one icon. It stays open while a length or a width is tried. */
@Composable
private fun GridMenu(s: Studio, p: com.eumeter.eustudio.Project, pat: com.eumeter.eustudio.Pattern, narrower: () -> Unit, wider: () -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton({ open = true }) { Icon(Icons.Outlined.Tune, "Length and grid") }
        DropdownMenu(open, { open = false }) {
            @Composable fun both(name: String, less: String, more: String, onLess: () -> Unit, onMore: () -> Unit, canLess: Boolean = true, canMore: Boolean = true) =
                Row(Modifier.fillMaxWidth().padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(name, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                    IconButton(onLess, enabled = canLess) { Icon(Icons.Outlined.Remove, less) }
                    IconButton(onMore, enabled = canMore) { Icon(Icons.Outlined.Add, more) }
                }
            val bars = pat.length / p.barBeats
            both("${if (bars % 1.0 == 0.0) bars.toInt().toString() else r2(bars).toString()} ${if (bars == 1.0) "bar" else "bars"} long", "One bar shorter", "One bar longer",
                { s.setPattern(pat.copy(length = maxOf(p.barBeats, pat.length - p.barBeats))) }, { s.setPattern(pat.copy(length = pat.length + p.barBeats)) }, pat.length > p.barBeats, pat.length < 64 * p.barBeats)
            both("Zoom", "Narrower", "Wider", narrower, wider)
            HorizontalDivider()
            Text("Notes snap to", Modifier.padding(start = 12.dp, top = 8.dp), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            listOf(1.0, 0.5, 0.25, 0.125).forEach { g -> EuMenuItem({ Text(stepName(g), color = if (s.grid == g) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface) }, { open = false; s.grid = g }) }
            if (s.scale != null) { HorizontalDivider(); EuMenuItem({ Text(if (s.inKey) "Hide the key's notes" else "Show the key's notes") }, { open = false; s.inKey = !s.inKey }) }
        }
    }
}

/** WHICH TRACK A PAGE WORKS ON, the same field on Record, Notes and Sound: opened, it lists them with what kind each is. */
@Composable
internal fun TrackPick(s: Studio, p: com.eumeter.eustudio.Project, modifier: Modifier = Modifier) =
    Pick(s.track?.name ?: "Track", p.tracks.map { it.id to it.name }, modifier, chosen = s.trackId, what = "Track") { s.selectTrack(it) }

/** About a fingertip's reach beside a note, in dp. */
private const val FINGER = 10.0
private val BLACK = setOf(1, 3, 6, 8, 10)

private fun stepName(grid: Double): String = when (grid) {
    1.0 -> "1 beat"; 0.5 -> "Half a beat"; 0.25 -> "A quarter of a beat"; 0.125 -> "An eighth of a beat"
    else -> "${r2(grid)} beat"
}
