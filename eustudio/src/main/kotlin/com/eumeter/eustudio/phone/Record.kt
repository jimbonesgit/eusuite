package com.eumeter.eustudio.phone

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.eumeter.eustudio.DrumInstrument
import com.eumeter.eustudio.DrumPiece
import com.eumeter.eustudio.Pitch
import com.eumeter.eustudio.studio.Studio
import com.eumeter.look.EuConfirm
import com.eumeter.look.EuLabel
import com.eumeter.look.EuSwitchRow
import kotlinx.coroutines.delay

/** The ways of putting something in by hand, as the Record page's three sections. */
internal enum class Way(val label: String) { KEYS("Keys"), TAP("Tap"), MICROPHONE("Microphone") }

/**
 * THE RECORD PAGE: play it on keys or pads, tap it, or use the microphone.
 * The track it lands on is chosen at the top, the same way as on Notes and
 * Sound; each section says what it is for and has one main button.
 */
@Composable
internal fun RecordPage(s: Studio, act: PhoneDoor, flat: Boolean, way: Way, onWay: (Way) -> Unit, toNotes: () -> Unit) {
    val p = s.project ?: return
    Column(Modifier.fillMaxSize()) {
        androidx.compose.material3.TabRow(way.ordinal, containerColor = MaterialTheme.colorScheme.background) {
            for (w in Way.entries) androidx.compose.material3.Tab(way == w, { onWay(w) }, unselectedContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                text = { com.eumeter.look.EuFitLabel(if (w == Way.KEYS && s.instrument is DrumInstrument) "Pads" else w.label) })
        }
        if (s.track == null && way != Way.MICROPHONE) { Empty(Modifier.weight(1f), "Nothing to play yet", "Add a track on the Song page: its sound is what you play here."); return@Column }
        // with large letters the keys' Lower and Higher stand under the track's name, so that both can be read
        val keys = way == Way.KEYS && s.instrument != null && s.instrument !is DrumInstrument
        val large = androidx.compose.ui.platform.LocalDensity.current.fontScale > 1.4f
        val octave = @Composable {
            TextButton(onClick = { s.octave = (s.octave - 1).coerceAtLeast(0) }, enabled = s.octave > 0) { EuLabel("Lower") }
            TextButton(onClick = { s.octave = (s.octave + 1).coerceAtMost(7) }, enabled = s.octave < 7) { EuLabel("Higher") }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            // on its side the record button stands in this row, so that the keys have the height
            if (flat && way == Way.KEYS && s.instrument != null) { TrackPick(s, p); RecordRow(s, Modifier.weight(1f)) }
            else Box(Modifier.weight(1f)) { if (s.track != null) TrackPick(s, p) }
            if (keys && !large) octave()
        }
        if (keys && large) Row(Modifier.padding(horizontal = 12.dp)) { octave() }
        when {
            way == Way.MICROPHONE -> Microphone(s, act, Modifier.weight(1f))
            s.instrument == null -> Empty(Modifier.weight(1f), "${s.track?.name ?: "This track"} plays recordings", "Choose a track above that plays notes or drums, or use the microphone.")
            way == Way.KEYS -> Keys(s, flat, Modifier.weight(1f))
            else -> Taps(s, Modifier.weight(1f), toNotes)
        }
    }
}

@Composable
private fun Keys(s: Studio, flat: Boolean, modifier: Modifier) {
    val inst = s.instrument ?: return
    val finger = with(androidx.compose.ui.platform.LocalDensity.current) { 46.dp.toPx() }
    androidx.compose.foundation.layout.BoxWithConstraints(modifier.fillMaxWidth()) { if (maxHeight < 220.dp) {
        // a phone on its side: the keys keep a height a finger can play, and the page scrolls by what is above them
        val tall = if (flat) maxOf(100.dp, maxHeight) else maxOf(130.dp, maxHeight - 66.dp)
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            if (!flat) { RecordRow(s); RecordStrip(s); HorizontalDivider() }
            if (inst is DrumInstrument) KeySurface(s, Modifier.fillMaxWidth().height(tall).padding(4.dp), pads = true) { size -> padKeys(size, inst.pieces) }
            else KeySurface(s, Modifier.fillMaxWidth().height(tall), pads = false) { size -> pianoKeys(size, s.octave, finger) }
        }
    } else Column(Modifier.fillMaxSize()) {
        if (!flat) RecordRow(s)
        RecordStrip(s)
        HorizontalDivider()
        if (inst is DrumInstrument) KeySurface(s, Modifier.weight(1f).fillMaxWidth().padding(8.dp), pads = true) { size -> padKeys(size, inst.pieces) }
        // the keys sit at the foot of the page, under the thumbs, no taller than a hand plays comfortably
        else Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.BottomCenter) {
            KeySurface(s, Modifier.fillMaxWidth().heightIn(max = 280.dp).fillMaxHeight(), pads = false) { size -> pianoKeys(size, s.octave, finger) }
        }
    } }
}

/**
 * RECORD WHAT IS PLAYED (Jim, 2026-12-17: "the keyboard record yes no should be … like a record button to start, see
 * it getting recorded"): one round button. Pressed, the piece plays from the chosen block's start and what is played
 * goes into that block; the notes appear in the strip as they are played, over the block's length, with the piece's
 * place running across it. Pressed again (or Stop), it ends and the notes are kept on the grid's step.
 */
@Composable
private fun RecordRow(s: Studio, modifier: Modifier = Modifier) {
    val pat = s.patternHere
    val on = s.keysRecording
    val colors = MaterialTheme.colorScheme
    Row(modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        RecordButton(on, pat != null || on) { s.recordKeys() }
        Spacer(Modifier.width(12.dp))
        Text(when {
            on -> "Recording into ${pat?.name}. Press to stop"
            pat == null -> "Make a block on the Song page to record into"
            else -> "Record into ${pat.name}"
        }, style = MaterialTheme.typography.bodyMedium, color = if (on) colors.error else colors.onSurface)
    }
}

/** The notes of the block, and what is being played into it, while the keys are recorded. */
@Composable
private fun RecordStrip(s: Studio) {
    val pat = s.patternHere
    val on = s.keysRecording
    val colors = MaterialTheme.colorScheme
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

/** THE TAP PAD: a rhythm from fingers on the glass, no microphone. */
@Composable
private fun Taps(s: Studio, modifier: Modifier, toNotes: () -> Unit) {
    val taps = remember { mutableStateListOf<Double>() }
    val colors = MaterialTheme.colorScheme
    val piece = (s.instrument as? DrumInstrument)?.pieces?.minByOrNull { it.pitch }?.pitch ?: 60
    Column(modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Tap a rhythm on the pad and it becomes notes for ${s.track?.name ?: "the chosen track"}.", style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
        Box(Modifier.fillMaxWidth().height(220.dp).clip(RoundedCornerShape(16.dp)).background(colors.surfaceVariant)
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
            Text(if (taps.isEmpty()) "Tap here, in time" else if (taps.size == 1) "1 tap" else "${taps.size} taps", style = MaterialTheme.typography.titleMedium, color = if (taps.isEmpty()) colors.onSurfaceVariant else colors.primary)
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilledTonalButton(onClick = { s.tapsToRhythm(taps.toList(), piece); taps.clear(); toNotes() }, enabled = taps.size >= 2) { EuLabel("Make it a rhythm") }
            TextButton(onClick = { taps.clear() }, enabled = taps.isNotEmpty()) { EuLabel("Start over") }
        }
    }
}

/** THE MICROPHONE: one Record button, then what was it. */
@Composable
private fun Microphone(s: Studio, act: PhoneDoor, modifier: Modifier) {
    var asking by remember { mutableStateOf<(() -> Unit)?>(null) }
    var along by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    var level by remember { mutableFloatStateOf(0f) }
    var seconds by remember { mutableStateOf(0.0) }
    val colors = MaterialTheme.colorScheme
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

    Column(modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        val take = s.lastTake
        if (!s.recording && take == null) Text("Hum a tune and it becomes notes. Tap on the table and it becomes a rhythm. Or sing, and keep your voice as it is.", style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
        Row(verticalAlignment = Alignment.CenterVertically) {
            RecordButton(s.recording, true) { if (s.recording) s.stopRecording() else withMic { if (along) s.recordAlong() else s.record() } }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(if (s.recording) "Recording, ${Math.round(seconds)} s. Press to stop" else if (take == null) "Record" else "Record another", style = MaterialTheme.typography.bodyLarge, color = if (s.recording) colors.error else colors.onSurface)
                if (s.recording) LinearProgressIndicator(progress = { level.coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
            }
        }
        if (!s.recording) EuSwitchRow("Play the song while I record", along, { along = it }, about = if (along) "Use headphones: the microphone hears whatever the speaker plays" else null)
        if (take != null && !s.recording) { HorizontalDivider(); com.eumeter.eustudio.studio.TakeChoices(s, take) }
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

/** The round red button every recorder has; a square while it records. */
@Composable
private fun RecordButton(on: Boolean, enabled: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    androidx.compose.material3.FilledTonalIconButton(onClick = onClick, enabled = enabled, modifier = Modifier.size(56.dp).semantics { contentDescription = if (on) "Stop recording" else "Record" },
        colors = androidx.compose.material3.IconButtonDefaults.filledTonalIconButtonColors(containerColor = if (on) colors.error else colors.secondaryContainer)) {
        if (on) Box(Modifier.size(16.dp).background(colors.onError, RoundedCornerShape(3.dp)))
        else Box(Modifier.size(22.dp).background(colors.error.copy(alpha = if (enabled) 1f else 0.38f), androidx.compose.foundation.shape.CircleShape))
    }
}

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
    // a piano's white keys are light and its black ones dark, in the light theme too
    val ends = listOf(MaterialTheme.colorScheme.onSurface, MaterialTheme.colorScheme.background).sortedBy { it.luminance() }
    val white = ends[1]; val ground = ends[0]
    val word = MaterialTheme.colorScheme.onSurface
    val dark = MaterialTheme.colorScheme.surfaceVariant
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
            if (!pads && !on) drawRoundRect(ink.copy(alpha = 0.5f), Offset(k.rect.left + inset, k.rect.top + inset), Size(k.rect.width - 2 * inset, k.rect.height - 2 * inset), CornerRadius(4 * density), style = Stroke(1 * density))
            if (k.label.isNotEmpty()) {
                val laid = measurer.measure(k.label, TextStyle(color = if (pads) word else ground, fontSize = if (pads) 14.sp else 11.sp), maxLines = 1, softWrap = false)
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

