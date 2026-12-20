package com.eumeter.eustudio.desktop

import androidx.compose.foundation.layout.Box
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material3.DropdownMenu
import com.eumeter.look.EuMenuItem
import com.eumeter.eustudio.studio.HearIt
import com.eumeter.eustudio.studio.Pick
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.PlayArrow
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.eumeter.eustudio.DrawnEnvelope
import com.eumeter.eustudio.DrumInstrument
import com.eumeter.eustudio.Envelope
import com.eumeter.eustudio.Filter
import com.eumeter.eustudio.Pitch
import com.eumeter.eustudio.ProjectFiles
import com.eumeter.eustudio.SamplerInstrument
import com.eumeter.eustudio.Samples
import com.eumeter.eustudio.Starter
import com.eumeter.eustudio.WaveInstrument
import com.eumeter.look.EuConfirm
import com.eumeter.look.EuLabel
import com.eumeter.look.EuSwitch

/** The chosen track and the instrument that plays it: everything about how it sounds. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SoundPanel(s: Studio, modifier: Modifier = Modifier) {
    val p = s.project ?: return
    val t = s.track
    if (t == null) { Text("Add a track above, and here you shape how it sounds.", modifier.padding(16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant); return }
    var asking by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    Column(modifier.verticalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            StudioField(s, t.name, "Track", 170.dp) { v -> if (v.isNotBlank()) s.setTrack(t.copy(name = v.trim())) }
            Text("plays", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Pick(s.instrument?.name ?: if (t.instrument.isEmpty()) "Recordings" else t.instrument, p.instruments.values.map { it.id to it.name }, chosen = t.instrument, what = "Sound") { id -> s.setTrack(t.copy(instrument = id)) }
            if (s.instrument != null) HearIt(s)
            var more by remember { mutableStateOf(false) }
            Box {
                IconAct(Icons.Outlined.MoreVert, "More for ${t.name}") { more = true }
                DropdownMenu(more, { more = false }) {
                    EuMenuItem({ Text("Remove track…", color = MaterialTheme.colorScheme.error) }, { more = false; asking = true })
                    if (s.instrument != null) EuMenuItem({ Text("Delete sound…", color = MaterialTheme.colorScheme.error) }, { more = false; deleting = true })
                }
            }
        }
        when (val i = s.instrument) {
            is WaveInstrument -> WaveEditor(s, i)
            is SamplerInstrument -> SamplerEditor(s, i)
            is DrumInstrument -> KitEditor(s, i)
            null -> if (t.instrument.isEmpty()) SelectionContainer {
                Text("This track plays the recordings placed on it. Choose a sound above for it to play notes as well.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else Text("This track's sound (${t.instrument}) is not among the files.", color = MaterialTheme.colorScheme.error)
        }
    }
    if (asking) EuConfirm(
        title = "Remove ${t.name}?", confirm = "Remove", destructive = true,
        text = "The track and what is placed on it go from the song. Its sound and blocks stay in the files, and Undo brings the track back.",
        onConfirm = { asking = false; s.removeTrack(t.id) }, onDismiss = { asking = false },
    )
    // the instrument itself, out of the project: asked first with all that goes with it, and Undo is offered after
    val inst = s.instrument
    if (deleting && inst != null) EuConfirm(
        title = "Delete the sound ${inst.name}?", confirm = "Delete", destructive = true,
        text = com.eumeter.eustudio.Removal.askInstrument(p, inst.id),
        onConfirm = { deleting = false; s.deleteInstrument(inst.id) }, onDismiss = { deleting = false },
    )
}

internal fun panWord(pan: Double): String = when {
    Math.abs(pan) < 0.005 -> "Middle"
    pan < 0 -> "${Math.round(-pan * 100)} left"
    else -> "${Math.round(pan * 100)} right"
}

/** [values] spread anew over [n] points of one cycle. */
private fun spread(values: List<Double>, n: Int): List<Double> = List(n) { k ->
    val x = k.toDouble() * values.size / n
    val a = x.toInt() % values.size
    r3(values[a] + (values[(a + 1) % values.size] - values[a]) * (x - x.toInt()))
}

/**
 * A SHAPE DRAWN BY HAND: the pointer, held down and moved, sets the values
 * it passes over (and those between two places it was seen at, so a fast
 * stroke leaves no gaps). Used for the wave's cycle (-1..1) and for a
 * loudness shape (0..1).
 */
@Composable
private fun DrawBox(values: List<Double>, low: Double, width: Dp, height: Dp, onDraw: (List<Double>) -> Unit, onDone: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val d = LocalDensity.current
    val w = with(d) { width.toPx() }; val h = with(d) { height.toPx() }
    var last by remember { mutableStateOf(-1) }
    // the stroke in hand: pointer moves arrive faster than the screen is drawn again, and each must build on the one before
    val work = remember { ArrayList<Double>() }
    fun put(at: Offset) {
        val n = work.size
        if (n == 0) return
        val k = (at.x / w * n).toInt().coerceIn(0, n - 1)
        val v = r3((1.0 - (at.y / h).toDouble().coerceIn(0.0, 1.0)) * (1.0 - low) + low)
        val from = if (last < 0) k else last
        val v0 = if (last < 0) v else work[last]
        for (j in minOf(from, k)..maxOf(from, k)) work[j] = if (k == from) v else r3(v0 + (v - v0) * (j - from) / (k - from))
        last = k
        onDraw(work.toList())
    }
    Canvas(Modifier.size(width, height).clip(RoundedCornerShape(8.dp)).background(colors.surface).press(
        onDown = { at, _ -> last = -1; work.clear(); work.addAll(values); put(at); true }, onMove = { put(it) }, onUp = { last = -1; onDone() },
    )) {
        val zero = if (low < 0) h / 2 else h
        if (low < 0) drawLine(colors.outline, Offset(0f, zero), Offset(w, zero))
        val n = values.size
        fun y(v: Double) = (h * (1.0 - (v - low) / (1.0 - low))).toFloat()
        val path = Path()
        val fill = Path().apply { moveTo(0f, zero) }
        for (k in 0..n) {
            // a cycle ends where it began; a loudness shape just ends
            val v = if (k < n) values[k] else if (low < 0) values[0] else values[n - 1]
            val x = w * k / n
            if (k == 0) path.moveTo(x, y(v)) else path.lineTo(x, y(v))
            fill.lineTo(x, y(v))
        }
        fill.lineTo(w, zero); fill.close()
        drawPath(fill, colors.primary.copy(alpha = 0.18f))
        drawPath(path, colors.primary, style = Stroke(2 * density))
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WaveEditor(s: Studio, i: WaveInstrument) {
    fun set(n: WaveInstrument, save: Boolean = false) = s.setInstrument(n, save)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("One cycle of the sound: draw it", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            // a wave written by hand with few or very many points is drawn on the window's own number of them
            val shown = if (i.wave.size in 48..1024) i.wave else spread(i.wave, Studio.WAVE_POINTS)
            DrawBox(shown, -1.0, 440.dp, 180.dp, onDraw = { set(i.copy(wave = it)) }, onDone = s::commit)
            Row(verticalAlignment = Alignment.CenterVertically) {
                val n = Studio.WAVE_POINTS
                TextButton({ set(i.copy(wave = List(n) { r3(0.9 * Math.sin(2 * Math.PI * it / n)) }), true) }) { EuLabel("Sine") }
                TextButton({ set(i.copy(wave = List(n) { r3(0.9 * (if (it < n / 4) it * 4.0 / n else if (it < 3 * n / 4) 2.0 - it * 4.0 / n else it * 4.0 / n - 4.0)) }), true) }) { EuLabel("Triangle") }
                TextButton({ set(i.copy(wave = List(n) { r3(0.8 * (2.0 * it / n - 1.0)) }), true) }) { EuLabel("Ramp") }
                TextButton({ set(i.copy(wave = List(n) { if (it < n / 2) 0.7 else -0.7 }), true) }) { EuLabel("Square") }
                TextButton({ set(i.copy(wave = Starter.softWave(n)), true) }) { EuLabel("Soft") }
                TextButton({ val v = shown; set(i.copy(wave = List(v.size) { r3((v[(it + v.size - 1) % v.size] + 2 * v[it] + v[(it + 1) % v.size]) / 4) }), true) }) { EuLabel("Smooth it") }
            }
        }
        Column {
            val e = i.envelope
            fun env(n: Envelope) = set(i.copy(envelope = n))
            Knob("Attack", e.attack, 0.0, 2.0, secs(e.attack), 3.0, { env(e.copy(attack = r3(it))) }, s::commit)
            Knob("Decay", e.decay, 0.0, 3.0, secs(e.decay), 3.0, { env(e.copy(decay = r3(it))) }, s::commit)
            Knob("Sustain", e.sustain, 0.0, 1.0, "${Math.round(e.sustain * 100)} %", onChange = { env(e.copy(sustain = r2(it))) }, onDone = s::commit)
            Knob("Release", e.release, 0.0, 4.0, secs(e.release), 3.0, { env(e.copy(release = r3(it))) }, s::commit)
            Knob("Level", i.gain, 0.0, 2.0, num(i.gain), onChange = { set(i.copy(gain = r2(it))) }, onDone = s::commit)
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.height(30.dp)) {
                Text("Filter", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.width(80.dp))
                EuSwitch(i.filter != null, { on -> set(i.copy(filter = if (on) Filter(2000.0) else null), true) })
            }
            i.filter?.let { f ->
                Knob("Cutoff", f.cutoff, 40.0, 16000.0, "${Math.round(f.cutoff)} Hz", 3.0, { set(i.copy(filter = f.copy(cutoff = Math.round(it).toDouble()))) }, s::commit)
                Knob("Resonance", f.resonance, 0.0, 1.0, "${Math.round(f.resonance * 100)} %", onChange = { set(i.copy(filter = f.copy(resonance = r2(it)))) }, onDone = s::commit)
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.height(30.dp)) {
                Text("Draw its loudness over time", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Gap()
                EuSwitch(i.drawnEnvelope != null, { on -> set(i.copy(drawnEnvelope = if (on) DrawnEnvelope(2.0, List(48) { r3(1.0 - 0.7 * it / 47) }) else null), true) })
            }
            i.drawnEnvelope?.let { de ->
                DrawBox(de.points, 0.0, 300.dp, 110.dp, onDraw = { set(i.copy(drawnEnvelope = de.copy(points = it))) }, onDone = s::commit)
                Knob("Over", de.seconds, 0.05, 10.0, secs(de.seconds), 2.0, { set(i.copy(drawnEnvelope = de.copy(seconds = r2(it)))) }, s::commit)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SamplerEditor(s: Studio, i: SamplerInstrument) {
    val colors = MaterialTheme.colorScheme
    val file = s.folder?.let { ProjectFiles.sampleFile(it, i.sample) }
    val data = remember(file?.path, file?.lastModified(), file?.length()) { file?.takeIf { it.isFile }?.let { runCatching { Samples.load(it) }.getOrNull() } }
    fun set(n: SamplerInstrument, save: Boolean = false) = s.setInstrument(n, save)
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        SelectionContainer {
            Text(if (data == null) "The recording ${i.sample} cannot be read." else "${i.sample} · ${num(data.seconds)} s", style = MaterialTheme.typography.bodyMedium,
                color = if (data == null) colors.error else colors.onSurfaceVariant)
        }
        if (data == null) return@Column
        val total = data.seconds
        val end = i.end ?: total
        Canvas(Modifier.fillMaxWidth().height(110.dp).clip(RoundedCornerShape(8.dp)).background(colors.surface)) {
            // the recording's outline: the loudest sample under each pixel
            val cols = size.width.toInt().coerceAtLeast(1)
            val per = maxOf(1, data.mono.size / cols)
            for (x in 0 until cols) {
                var top = 0f
                val from = x * per
                var k = from
                while (k < minOf(from + per, data.mono.size)) { val v = Math.abs(data.mono[k]); if (v > top) top = v; k += maxOf(1, per / 32) }
                val t = from.toDouble() / data.sampleRate
                val inside = t >= i.start && t <= end
                drawLine(if (inside) colors.primary else colors.onSurfaceVariant.copy(alpha = 0.4f), Offset(x.toFloat(), size.height / 2 * (1 - top)), Offset(x.toFloat(), size.height / 2 * (1 + top) + 1f))
            }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
            Column {
                Knob("From", i.start, 0.0, total, secs(i.start), onChange = { set(i.copy(start = r3(minOf(it, end - 0.01)))) }, onDone = s::commit)
                Knob("To", end, 0.0, total, secs(end), onChange = { set(i.copy(end = r3(maxOf(it, i.start + 0.01)).takeIf { e -> e < total - 0.0005 })) }, onDone = s::commit)
                Knob("Its note", i.rootPitch.toDouble(), 24.0, 96.0, Pitch.name(i.rootPitch), onChange = { set(i.copy(rootPitch = Math.round(it).toInt())) }, onDone = s::commit)
            }
            Column {
                Knob("Attack", i.envelope.attack, 0.0, 2.0, secs(i.envelope.attack), 3.0, { set(i.copy(envelope = i.envelope.copy(attack = r3(it)))) }, s::commit)
                Knob("Release", i.envelope.release, 0.0, 4.0, secs(i.envelope.release), 3.0, { set(i.copy(envelope = i.envelope.copy(release = r3(it)))) }, s::commit)
                Knob("Level", i.gain, 0.0, 2.0, num(i.gain), onChange = { set(i.copy(gain = r2(it))) }, onDone = s::commit)
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.height(30.dp)) {
                    Text("Go round while held", style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
                    Gap()
                    EuSwitch(i.loop, { set(i.copy(loop = it), true) })
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun KitEditor(s: Studio, kit: DrumInstrument) {
    fun set(k: Int, change: (com.eumeter.eustudio.DrumPiece) -> com.eumeter.eustudio.DrumPiece) =
        s.setInstrument(kit.copy(pieces = kit.pieces.mapIndexed { n, p -> if (n == k) change(p) else p }), save = false)
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        kit.pieces.forEachIndexed { k, piece ->
            FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.Center) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.width(150.dp).height(30.dp)) {
                    val key = "drum:${piece.pitch}"
                    IconAct(if (s.hearing == key) Icons.Outlined.Stop else Icons.Outlined.PlayArrow, if (s.hearing == key) "Stop" else "Hear ${piece.name}", size = 28.dp) { s.hear(key, piece.pitch) }
                    SelectionContainer { Text(piece.name, style = MaterialTheme.typography.bodyMedium, maxLines = 1) }
                }
                Knob("Pitch", piece.tune, 30.0, 2000.0, "${Math.round(piece.tune)} Hz", 3.0, { v -> set(k) { it.copy(tune = Math.round(v).toDouble()) } }, s::commit)
                Knob("Fall", piece.sweep, 0.0, 8.0, num(piece.sweep), onChange = { v -> set(k) { it.copy(sweep = r2(v)) } }, onDone = s::commit)
                Knob("Noise", piece.noise, 0.0, 1.0, "${Math.round(piece.noise * 100)} %", onChange = { v -> set(k) { it.copy(noise = r2(v)) } }, onDone = s::commit)
                Knob("Brightness", piece.colour, 100.0, 12000.0, "${Math.round(piece.colour)} Hz", 3.0, { v -> set(k) { it.copy(colour = Math.round(v).toDouble()) } }, s::commit)
                Knob("Length", piece.decay, 0.01, 2.0, secs(piece.decay), 2.0, { v -> set(k) { it.copy(decay = r3(v)) } }, s::commit)
                Knob("Level", piece.gain, 0.0, 2.0, num(piece.gain), onChange = { v -> set(k) { it.copy(gain = r2(v)) } }, onDone = s::commit)
            }
            Spacer(Modifier.height(4.dp))
        }
    }
}
