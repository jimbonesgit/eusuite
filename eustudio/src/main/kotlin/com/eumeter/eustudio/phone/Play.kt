package com.eumeter.eustudio.phone

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.eumeter.eustudio.DrumInstrument
import com.eumeter.eustudio.DrumPiece
import com.eumeter.eustudio.Envelope
import com.eumeter.eustudio.Pitch
import com.eumeter.eustudio.SamplerInstrument
import com.eumeter.eustudio.Starter
import com.eumeter.eustudio.WaveInstrument
import com.eumeter.eustudio.studio.Studio
import com.eumeter.look.EuConfirm
import com.eumeter.look.EuLabel
import com.eumeter.look.EuSwitchRow
import kotlinx.coroutines.delay

// ── playing by hand ──────────────────────────────────────────────────────

/** One place a finger can play: its edges on the surface and the note it sounds. Later in the list lies on top (the black keys). */
private class Key(val rect: Rect, val pitch: Int, val label: String, val black: Boolean = false)

/**
 * A SURFACE OF KEYS UNDER SEVERAL FINGERS: each finger sounds the key it is
 * on, a finger that slides to another key lets the first go and sounds the
 * next, and lifting lets go. Whatever is still held when the page is left is
 * let go.
 */
@Composable
private fun KeySurface(s: Studio, modifier: Modifier, pads: Boolean, layout: (Size) -> List<Key>) {
    val down: SnapshotStateList<Int> = remember { mutableStateListOf() }
    val measurer = rememberTextMeasurer()
    val layoutNow by rememberUpdatedState(layout)
    DisposableEffect(Unit) { onDispose { down.toList().forEach { s.noteOff(it) }; down.clear() } }
    val white = MaterialTheme.colorScheme.onSurface
    val dark = MaterialTheme.colorScheme.surfaceVariant
    val ground = MaterialTheme.colorScheme.background
    val amber = MaterialTheme.colorScheme.primary
    val ink = MaterialTheme.colorScheme.onSurfaceVariant
    Canvas(modifier.pointerInput(Unit) {
        awaitPointerEventScope {
            val held = HashMap<PointerId, Int>()
            while (true) {
                val e = awaitPointerEvent()
                val keys = layoutNow(Size(size.width.toFloat(), size.height.toFloat()))
                for (c in e.changes) {
                    val on = if (c.pressed) keys.lastOrNull { it.rect.contains(c.position) }?.pitch else null
                    val was = held[c.id]
                    if (on != was) {
                        if (was != null) { held.remove(c.id); if (was !in held.values) { s.noteOff(was); down.remove(was) } }
                        if (on != null) { held[c.id] = on; s.noteOn(on); if (on !in down) down.add(on) }
                    }
                    c.consume()
                }
            }
        }
    }) {
        val keys = layout(size)
        for (k in keys) {
            val on = k.pitch in down
            val fill = if (on) amber else if (pads) dark else if (k.black) ground else white.copy(alpha = 0.92f)
            val inset = if (pads) 4 * density else 1 * density
            drawRoundRect(fill, Offset(k.rect.left + inset, k.rect.top + inset), Size(k.rect.width - 2 * inset, k.rect.height - 2 * inset), CornerRadius((if (pads) 12 else 4) * density))
            if (k.black && !on) drawRoundRect(ink.copy(alpha = 0.5f), Offset(k.rect.left + inset, k.rect.top + inset), Size(k.rect.width - 2 * inset, k.rect.height - 2 * inset), CornerRadius(4 * density), style = Stroke(1 * density))
            if (k.label.isNotEmpty()) {
                val laid = measurer.measure(k.label, TextStyle(color = if (pads) white else ground, fontSize = if (pads) 14.sp else 11.sp), maxLines = 1, softWrap = false)
                if (pads) drawText(laid, topLeft = Offset(k.rect.center.x - laid.size.width / 2, k.rect.center.y - laid.size.height / 2))
                else drawText(laid, topLeft = Offset(k.rect.center.x - laid.size.width / 2, k.rect.bottom - laid.size.height - 8 * density))
            }
        }
    }
}

private val WHITE = listOf(0, 2, 4, 5, 7, 9, 11)

/** A piano's keys from the C of [octave], as many white keys as fit at a finger's width. */
private fun pianoKeys(size: Size, octave: Int, fingerPx: Float): List<Key> {
    val count = (size.width / fingerPx).toInt().coerceIn(7, 22)
    val w = size.width / count
    val base = (octave + 1) * 12
    val whites = ArrayList<Key>(); val blacks = ArrayList<Key>()
    for (i in 0 until count) {
        val pitch = base + (i / 7) * 12 + WHITE[i % 7]
        if (pitch > 127) break
        whites += Key(Rect(i * w, 0f, (i + 1) * w, size.height), pitch, if (i % 7 == 0) Pitch.name(pitch) else "")
        // a black key after every white one but E and B, lying over the join
        if (i % 7 != 2 && i % 7 != 6 && i + 1 < count && pitch + 1 <= 127) blacks += Key(Rect((i + 1) * w - w * 0.3f, 0f, (i + 1) * w + w * 0.3f, size.height * 0.6f), pitch + 1, "", black = true)
    }
    return whites + blacks
}

/** A kit's pieces as pads, three across, the lowest piece bottom left as on a drum machine. */
private fun padKeys(size: Size, pieces: List<DrumPiece>): List<Key> {
    if (pieces.isEmpty()) return emptyList()
    val cols = if (size.width > size.height * 1.4f) 4 else 3
    val rows = (pieces.size + cols - 1) / cols
    val w = size.width / cols; val h = size.height / rows
    return pieces.sortedBy { it.pitch }.mapIndexed { i, piece ->
        val r = rows - 1 - i / cols; val c = i % cols
        Key(Rect(c * w, r * h, (c + 1) * w, (r + 1) * h), piece.pitch, piece.name)
    }
}

@Composable
fun PlayPage(s: Studio) {
    val track = s.track
    val inst = s.instrument
    if (track == null || inst == null) { Hint(if (track == null) "Add a track on the Tracks page to play it here." else "This track plays recordings. Choose a track with an instrument to play it."); return }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(track.name, style = MaterialTheme.typography.bodyMedium)
            if (inst !is DrumInstrument) {
                TextButton(onClick = { s.octave = (s.octave - 1).coerceAtLeast(0) }, enabled = s.octave > 0) { EuLabel("Lower") }
                Text("from ${Pitch.name((s.octave + 1) * 12)}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                TextButton(onClick = { s.octave = (s.octave + 1).coerceAtMost(7) }, enabled = s.octave < 7) { EuLabel("Higher") }
            }
        }
        RecordKeys(s)
        HorizontalDivider()
        val finger = with(androidx.compose.ui.platform.LocalDensity.current) { 46.dp.toPx() }
        if (inst is DrumInstrument) KeySurface(s, Modifier.weight(1f).fillMaxWidth().padding(8.dp), pads = true) { size -> padKeys(size, inst.pieces) }
        // the keys sit at the foot of the page, under the thumbs, no taller than a hand plays comfortably
        else Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.BottomCenter) {
            KeySurface(s, Modifier.fillMaxWidth().heightIn(max = 280.dp).fillMaxHeight(), pads = false) { size -> pianoKeys(size, s.octave, finger) }
        }
    }
}

/**
 * RECORD WHAT IS PLAYED (Jim, 2026-12-17: "the keyboard record yes no should be … like a record button to start, see
 * it getting recorded"): one round button. Pressed, the piece plays from the chosen block's start and what is played
 * goes into that block; the notes appear in the strip as they are played, over the block's length, with the piece's
 * place running across it. Pressed again (or Stop), it ends and the notes are kept on the grid's step.
 */
@Composable
private fun RecordKeys(s: Studio) {
    val pat = s.pattern
    val on = s.keysRecording
    val colors = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        androidx.compose.material3.FilledTonalIconButton(onClick = { s.recordKeys() }, enabled = pat != null || on, modifier = androidx.compose.ui.Modifier.size(52.dp),
            colors = androidx.compose.material3.IconButtonDefaults.filledTonalIconButtonColors(containerColor = if (on) colors.error else colors.secondaryContainer)) {
            if (on) Box(Modifier.size(16.dp).background(colors.onError, RoundedCornerShape(3.dp)))
            else Box(Modifier.size(20.dp).background(colors.error, androidx.compose.foundation.shape.CircleShape))
        }
        Spacer(Modifier.width(12.dp))
        Text(when {
            on -> "Recording into ${pat?.name}. Press to stop"
            pat == null -> "Choose a block on the Tracks page to record into"
            else -> "Record into ${pat.name}"
        }, style = MaterialTheme.typography.bodyMedium, color = if (on) colors.error else colors.onSurface)
    }
    if (pat != null && (on || s.armed)) {
        // what is being recorded, as it goes, over the block's length
        var sofar by remember { mutableStateOf(emptyList<com.eumeter.eustudio.Note>()) }
        LaunchedEffect(on) { while (on) { androidx.compose.runtime.withFrameNanos { }; sofar = s.recordedSoFar() } }
        val all = pat.notes + sofar
        Canvas(Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 12.dp).clip(RoundedCornerShape(6.dp)).background(colors.surfaceContainerHigh)) {
            val len = pat.length.coerceAtLeast(0.25)
            val lo = (all.minOfOrNull { it.pitch } ?: 60) - 1; val hi = (all.maxOfOrNull { it.pitch } ?: 72) + 1
            fun y(pitch: Int) = size.height * (1f - (pitch - lo).toFloat() / (hi - lo))
            pat.notes.forEach { n -> drawRect(colors.onSurfaceVariant.copy(alpha = 0.5f), Offset((n.start / len * size.width).toFloat(), y(n.pitch) - 2f), Size(maxOf(2f, (n.length / len * size.width).toFloat()), 4f)) }
            sofar.forEach { n -> drawRect(colors.error, Offset((n.start / len * size.width).toFloat(), y(n.pitch) - 2.5f), Size(maxOf(3f, (n.length / len * size.width).toFloat()), 5f)) }
            val placedAt = s.placed?.takeIf { it.pattern == pat.id }?.at ?: 0.0
            val x = (((s.beat - placedAt) % len + len) % len / len * size.width).toFloat()
            if (on) drawLine(colors.error, Offset(x, 0f), Offset(x, size.height), 2f)
        }
    }
}

@Composable
private fun Hint(text: String) {
    Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
        Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

// ── tapping and the microphone ───────────────────────────────────────────

@Composable
fun RecordPage(s: Studio, act: MainActivity) {
    val track = s.track
    val taps = remember { mutableStateListOf<Double>() }
    var asking by remember { mutableStateOf<(() -> Unit)?>(null) }
    var level by remember { mutableFloatStateOf(0f) }
    var seconds by remember { mutableStateOf(0.0) }
    // while a take runs: how loud it is and how long; a take that ended by itself (ten minutes, or the microphone went) is taken in hand
    LaunchedEffect(s.recording) {
        while (s.recording) {
            level = s.mic.level; seconds = s.mic.seconds
            if (!s.mic.recording) s.stopRecording()
            delay(50)
        }
    }
    /** Record, once the microphone is allowed: asked here, at the tap, never before. */
    fun withMic(start: () -> Unit) { if (act.micAllowed) start() else asking = start }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (track == null || track.instrument.isEmpty()) Text("Notes and rhythms land on the chosen track. Choose one with an instrument on the Tracks page (a recording can still be kept as a new track).",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

        // THE TAP PAD: a rhythm from fingers on the glass, no microphone
        Text("Tap a rhythm", style = MaterialTheme.typography.titleSmall)
        val piece = (s.instrument as? DrumInstrument)?.pieces?.minByOrNull { it.pitch }?.pitch ?: 60
        val amber = MaterialTheme.colorScheme.primary
        Box(Modifier.fillMaxWidth().height(150.dp).clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.surfaceVariant)
            .pointerInput(piece) {
                awaitPointerEventScope {
                    while (true) {
                        val e = awaitPointerEvent()
                        for (c in e.changes) {
                            if (c.pressed && !c.previousPressed) { taps.add(System.nanoTime() / 1e9); s.noteOn(piece, 0.9f) }
                            if (!c.pressed && c.previousPressed) s.noteOff(piece)
                            c.consume()
                        }
                    }
                }
            }, contentAlignment = Alignment.Center) {
            Text(if (taps.isEmpty()) "Tap here, in time" else if (taps.size == 1) "1 tap" else "${taps.size} taps", style = MaterialTheme.typography.bodyLarge, color = if (taps.isEmpty()) MaterialTheme.colorScheme.onSurfaceVariant else amber)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilledTonalButton(onClick = { s.tapsToRhythm(taps.toList(), piece); taps.clear() }, enabled = taps.size >= 2 && track != null && track.instrument.isNotEmpty()) { EuLabel("Make it a rhythm") }
            TextButton(onClick = { taps.clear() }, enabled = taps.isNotEmpty()) { EuLabel("Clear") }
        }
        HorizontalDivider()

        // THE MICROPHONE
        Text("Hum, sing, tap or play to the microphone", style = MaterialTheme.typography.titleSmall)
        if (s.recording) {
            LinearProgressIndicator(progress = { level.coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
            Text("Recording · ${r2(seconds)} s" + if (s.takeAt != null) " · along with the piece" else "", style = MaterialTheme.typography.bodyMedium)
            FilledTonalButton(onClick = { s.stopRecording() }) { EuLabel("Stop") }
        } else {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilledTonalButton(onClick = { withMic { s.record() } }) { EuLabel("Record") }
                FilledTonalButton(onClick = { withMic { s.recordAlong() } }) { EuLabel("Record along with the piece") }
            }
            Text("Along with the piece, use headphones: the microphone hears whatever the speaker plays.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        val take = s.lastTake
        if (take != null && !s.recording) {
            Text("A take of ${r2(take.size.toDouble() / s.engine.sampleRate)} s is in hand. Make something of it, as often as you like:", style = MaterialTheme.typography.bodyMedium)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilledTonalButton(onClick = { if (s.listening) s.stopListening() else s.listenToTake() }) { EuLabel(if (s.listening) "Stop listening" else "Listen") }
                FilledTonalButton(onClick = { s.takeToNotes(take) }, enabled = track != null && track.instrument.isNotEmpty()) { EuLabel("Hummed: to notes") }
                FilledTonalButton(onClick = { s.takeToRhythm(take) }, enabled = track != null && track.instrument.isNotEmpty()) { EuLabel("Tapped: to a rhythm") }
            }
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilledTonalButton(onClick = { s.keepTake(take) }) { EuLabel("Keep as an instrument") }
                FilledTonalButton(onClick = { s.takeToTimeline(take) }) { EuLabel("Onto the piece as it is") }
                TextButton(onClick = { s.dropTake() }) { EuLabel("Let it go") }
            }
        }
    }

    asking?.let { start ->
        val gone = act.micRefusedForGood
        EuConfirm(
            title = "Use the microphone?",
            text = if (gone) "The microphone is switched off for eustudio in the phone's settings. It is only needed to record: tapping, the keys and the note grid work without it."
                else "eustudio listens only while you record, to turn what you hum or tap into notes or to keep it as a sound. Nothing leaves the phone.",
            confirm = if (gone) "Open settings" else "Continue",
            onConfirm = {
                asking = null
                if (gone) act.openAppSettings()
                else act.askMic { ok -> if (ok) start() else s.line = "Not recording: the microphone was not allowed. Tapping, the keys and the note grid work without it." }
            },
            onDismiss = { asking = null },
        )
    }
}

// ── the sound ────────────────────────────────────────────────────────────

@Composable
fun SoundPage(s: Studio) {
    val inst = s.instrument
    if (inst == null) { Hint("This track plays recordings as they are. Choose a track with an instrument to shape its sound."); return }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("${inst.name} · ${kindOf(inst)}", style = MaterialTheme.typography.titleSmall)
        when (inst) {
            is WaveInstrument -> {
                Text("Draw one cycle of the sound with a finger. It plays at once on the Play page.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                WaveDrawing(s, inst)
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    val n = Studio.WAVE_POINTS
                    TextButton(onClick = { s.setInstrument(inst.copy(wave = Starter.softWave(n))) }) { EuLabel("Soft") }
                    TextButton(onClick = { s.setInstrument(inst.copy(wave = List(n) { r3(Math.sin(2 * Math.PI * it / n)) })) }) { EuLabel("Pure") }
                    TextButton(onClick = { s.setInstrument(inst.copy(wave = List(n) { if (it < n / 2) 0.8 else -0.8 })) }) { EuLabel("Square") }
                    TextButton(onClick = { s.setInstrument(inst.copy(wave = List(n) { r3(0.9 - 1.8 * it / (n - 1)) })) }) { EuLabel("Saw") }
                    TextButton(onClick = { s.noteOn(60); s.noteOff(60) }) { EuLabel("Hear it") }
                }
                val e = inst.envelope
                fun env(change: (Envelope) -> Envelope) = s.setInstrument(inst.copy(envelope = change(e)), save = false)
                Dial(s, "Comes in over", e.attack, 0.001, 2.0, "s") { v -> env { it.copy(attack = v) } }
                Dial(s, "Falls over", e.decay, 0.0, 2.0, "s") { v -> env { it.copy(decay = v) } }
                Dial(s, "Holds at", e.sustain, 0.0, 1.0, "") { v -> env { it.copy(sustain = v) } }
                Dial(s, "Dies away over", e.release, 0.005, 3.0, "s") { v -> env { it.copy(release = v) } }
                Dial(s, "Level", inst.gain, 0.0, 1.0, "") { v -> s.setInstrument(inst.copy(gain = v), save = false) }
                Dial(s, "Left or right", inst.pan, -1.0, 1.0, "") { v -> s.setInstrument(inst.copy(pan = v), save = false) }
            }
            is DrumInstrument -> {
                Text("Each piece is made from nothing: a falling tone and a breath of noise. Tap a name to hear it.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                inst.pieces.forEachIndexed { k, piece ->
                    fun set(change: (DrumPiece) -> DrumPiece) = s.setInstrument(inst.copy(pieces = inst.pieces.toMutableList().also { it[k] = change(piece) }), save = false)
                    HorizontalDivider()
                    TextButton(onClick = { s.noteOn(piece.pitch, 0.9f); s.noteOff(piece.pitch) }) { EuLabel(piece.name) }
                    Dial(s, "Pitch", piece.tune, 30.0, 800.0, "Hz") { v -> set { it.copy(tune = v) } }
                    Dial(s, "Tone or noise", piece.noise, 0.0, 1.0, "") { v -> set { it.copy(noise = v) } }
                    Dial(s, "Dies away over", piece.decay, 0.02, 1.5, "s") { v -> set { it.copy(decay = v) } }
                    Dial(s, "Level", piece.gain, 0.0, 1.5, "") { v -> set { it.copy(gain = v) } }
                }
                HorizontalDivider()
                Dial(s, "The whole kit's level", inst.gain, 0.0, 1.0, "") { v -> s.setInstrument(inst.copy(gain = v), save = false) }
            }
            is SamplerInstrument -> {
                Text("Plays ${inst.sample} at the pitch of each note.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Sounds as recorded at ${Pitch.name(inst.rootPitch)}", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                    TextButton(onClick = { s.setInstrument(inst.copy(rootPitch = (inst.rootPitch - 1).coerceAtLeast(0))) }) { EuLabel("Lower") }
                    TextButton(onClick = { s.setInstrument(inst.copy(rootPitch = (inst.rootPitch + 1).coerceAtMost(127))) }) { EuLabel("Higher") }
                }
                EuSwitchRow("Goes round while a note is held", inst.loop, { s.setInstrument(inst.copy(loop = it)) })
                Dial(s, "Level", inst.gain, 0.0, 1.0, "") { v -> s.setInstrument(inst.copy(gain = v), save = false) }
                Dial(s, "Left or right", inst.pan, -1.0, 1.0, "") { v -> s.setInstrument(inst.copy(pan = v), save = false) }
                TextButton(onClick = { s.noteOn(inst.rootPitch); s.noteOff(inst.rootPitch) }) { EuLabel("Hear it") }
            }
        }
        Spacer(Modifier.height(24.dp))
    }
}

/** One value with its name and figure: the sound follows the thumb, the files are written when it lets go. */
@Composable
private fun Dial(s: Studio, name: String, value: Double, from: Double, to: Double, unit: String, set: (Double) -> Unit) {
    Column {
        Row {
            Text(name, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(com.eumeter.eustudio.Json.number(r2(value)) + if (unit.isEmpty()) "" else " $unit", style = MaterialTheme.typography.bodySmall)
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

internal fun r3(d: Double): Double = Math.round(d * 1000.0) / 1000.0
