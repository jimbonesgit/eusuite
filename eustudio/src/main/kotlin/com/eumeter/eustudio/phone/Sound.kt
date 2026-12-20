package com.eumeter.eustudio.phone

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import com.eumeter.eustudio.DrumInstrument
import com.eumeter.eustudio.DrumPiece
import com.eumeter.eustudio.Envelope
import com.eumeter.eustudio.Pitch
import com.eumeter.eustudio.SamplerInstrument
import com.eumeter.eustudio.Starter
import com.eumeter.eustudio.WaveInstrument
import com.eumeter.eustudio.studio.HearIt
import com.eumeter.eustudio.studio.Studio
import com.eumeter.look.EuFitLabel
import com.eumeter.look.EuLabel
import com.eumeter.look.EuSwitchRow

/**
 * HOW THE CHOSEN TRACK SOUNDS. "Hear it" stands at the top, beside the track,
 * and stays there while the rest is scrolled: after every change it is the
 * next thing pressed.
 */
@Composable
internal fun SoundPage(s: Studio) {
    val p = s.project ?: return
    if (s.track == null) { Empty(Modifier.fillMaxSize(), "No sound yet", "Add a track on the Song page, and here you shape how it sounds."); return }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.weight(1f)) { TrackPick(s, p) }
            if (s.instrument != null) HearIt(s)
        }
        HorizontalDivider()
        Shaping(s)
    }
}

@Composable
private fun Shaping(s: Studio) {
    val inst = s.instrument
    if (inst == null) { Empty(Modifier.fillMaxSize(), "${s.track?.name ?: "This track"} plays recordings", "They sound as they were recorded. How loud they are is on the Mix page."); return }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        when (inst) {
            is WaveInstrument -> {
                Text("Draw the sound with a finger. Round shapes are soft, sharp corners are bright.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                WaveDrawing(s, inst)
                Text("Or begin from a shape", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                val n = Studio.WAVE_POINTS
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    @Composable fun shape(name: String, wave: () -> List<Double>) = FilledTonalButton({ s.setInstrument(inst.copy(wave = wave())) }, Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 6.dp)) { EuFitLabel(name) }
                    shape("Soft") { Starter.softWave(n) }
                    shape("Pure") { List(n) { r3(Math.sin(2 * Math.PI * it / n)) } }
                    shape("Square") { List(n) { if (it < n / 2) 0.8 else -0.8 } }
                    shape("Saw") { List(n) { r3(0.9 - 1.8 * it / (n - 1)) } }
                }
                Spacer(Modifier.height(8.dp))
                val e = inst.envelope
                fun env(change: (Envelope) -> Envelope) = s.setInstrument(inst.copy(envelope = change(e)), save = false)
                Dial(s, "Comes in over", e.attack, 0.001, 2.0, "s") { v -> env { it.copy(attack = v) } }
                Dial(s, "Falls over", e.decay, 0.0, 2.0, "s") { v -> env { it.copy(decay = v) } }
                Dial(s, "Holds at", e.sustain, 0.0, 1.0, "", ::percent) { v -> env { it.copy(sustain = v) } }
                Dial(s, "Dies away over", e.release, 0.005, 3.0, "s") { v -> env { it.copy(release = v) } }
                Dial(s, "Level", inst.gain, 0.0, 1.0, "", ::percent) { v -> s.setInstrument(inst.copy(gain = v), save = false) }
                Dial(s, "Left or right", inst.pan, -1.0, 1.0, "", ::side) { v -> s.setInstrument(inst.copy(pan = v), save = false) }
            }
            is DrumInstrument -> {
                Text("Each drum is made from nothing: a falling tone and a breath of noise.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                inst.pieces.forEachIndexed { k, piece ->
                    fun set(change: (DrumPiece) -> DrumPiece) = s.setInstrument(inst.copy(pieces = inst.pieces.toMutableList().also { it[k] = change(piece) }), save = false)
                    HorizontalDivider()
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(piece.name, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                        HearIt(s, key = "drum:${piece.pitch}", pitch = piece.pitch)
                    }
                    Dial(s, "Pitch", piece.tune, 30.0, 800.0, "Hz") { v -> set { it.copy(tune = v) } }
                    Dial(s, "Tone or noise", piece.noise, 0.0, 1.0, "") { v -> set { it.copy(noise = v) } }
                    Dial(s, "Dies away over", piece.decay, 0.02, 1.5, "s") { v -> set { it.copy(decay = v) } }
                    Dial(s, "Level", piece.gain, 0.0, 1.5, "", ::percent) { v -> set { it.copy(gain = v) } }
                }
                HorizontalDivider()
                Dial(s, "The whole kit's level", inst.gain, 0.0, 1.0, "", ::percent) { v -> s.setInstrument(inst.copy(gain = v), save = false) }
            }
            is SamplerInstrument -> {
                Text("Plays the recording ${inst.sample.substringAfterLast('/')} higher and lower, at each note.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Sounds as recorded at ${Pitch.name(inst.rootPitch)}", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                    TextButton(onClick = { s.setInstrument(inst.copy(rootPitch = (inst.rootPitch - 1).coerceAtLeast(0))) }) { EuLabel("Lower") }
                    TextButton(onClick = { s.setInstrument(inst.copy(rootPitch = (inst.rootPitch + 1).coerceAtMost(127))) }) { EuLabel("Higher") }
                }
                EuSwitchRow("Goes round while a note is held", inst.loop, { s.setInstrument(inst.copy(loop = it)) })
                Dial(s, "Level", inst.gain, 0.0, 1.0, "", ::percent) { v -> s.setInstrument(inst.copy(gain = v), save = false) }
                Dial(s, "Left or right", inst.pan, -1.0, 1.0, "", ::side) { v -> s.setInstrument(inst.copy(pan = v), save = false) }
            }
        }
        Spacer(Modifier.height(24.dp))
    }
}

/** A level as people say it. */
internal fun percent(v: Double): String = "${Math.round(v * 100)}%"
/** Where a sound stands between the two ears. */
internal fun side(v: Double): String = Math.round(Math.abs(v) * 100).let { if (it == 0L) "Middle" else if (v < 0) "$it% left" else "$it% right" }

/** One value with its name and figure: the sound follows the thumb, the files are written when it lets go. */
@Composable
internal fun Dial(s: Studio, name: String, value: Double, from: Double, to: Double, unit: String, say: (Double) -> String = { com.eumeter.eustudio.Json.number(r2(it)) + if (unit.isEmpty()) "" else " $unit" }, set: (Double) -> Unit) {
    Column {
        Row {
            Text(name, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(say(value), style = MaterialTheme.typography.bodySmall)
        }
        Slider(value.toFloat().coerceIn(from.toFloat(), to.toFloat()), { set(r3(it.toDouble().coerceIn(from, to))) }, valueRange = from.toFloat()..to.toFloat(), onValueChangeFinished = { s.commit() })
    }
}

/** One cycle, drawn: a finger's path sets the points it passes over (and those between two places it was seen at). */
@Composable
private fun WaveDrawing(s: Studio, inst: WaveInstrument) {
    val instNow by rememberUpdatedState(inst)
    val line = MaterialTheme.colorScheme.primary
    val mid = MaterialTheme.colorScheme.outlineVariant
    Canvas(Modifier.fillMaxWidth().height(180.dp).clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.surfaceVariant)
        .pointerInput(Unit) {
            var last: Offset? = null
            fun put(a: Offset, b: Offset) {
                val now = instNow
                val n = now.wave.size
                val wave = now.wave.toMutableList()
                fun at(o: Offset) = ((o.x / size.width) * n).toInt().coerceIn(0, n - 1)
                fun v(o: Offset) = r3((1.0 - 2.0 * o.y / size.height).coerceIn(-1.0, 1.0))
                val i0 = at(a); val i1 = at(b)
                if (i0 == i1) wave[i1] = v(b)
                else for (i in minOf(i0, i1)..maxOf(i0, i1)) { val t = (i - i0).toDouble() / (i1 - i0); wave[i] = r3(v(a) + (v(b) - v(a)) * t) }
                s.setInstrument(now.copy(wave = wave), save = false)
            }
            detectDragGestures(
                onDragStart = { o -> last = o; put(o, o) },
                onDrag = { change, _ -> change.consume(); val from = last ?: change.position; put(from, change.position); last = change.position },
                onDragEnd = { last = null; s.commit() },
                onDragCancel = { last = null; s.commit() },
            )
        }) {
        drawLine(mid, Offset(0f, size.height / 2), Offset(size.width, size.height / 2))
        val n = inst.wave.size
        val path = Path()
        inst.wave.forEachIndexed { i, v ->
            val x = (i + 0.5f) / n * size.width; val y = ((1.0 - v) / 2.0 * size.height).toFloat()
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        drawPath(path, line, style = Stroke(2.5f * density))
    }
}

