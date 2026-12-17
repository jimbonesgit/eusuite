package com.eumeter.eustudio.phone

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Redo
import androidx.compose.material.icons.automirrored.outlined.Undo
import androidx.compose.material.icons.outlined.FileOpen
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Repeat
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.eumeter.eustudio.Describe
import com.eumeter.eustudio.Library
import com.eumeter.eustudio.LoopRange
import com.eumeter.eustudio.Placement
import com.eumeter.eustudio.Project
import com.eumeter.eustudio.Removal
import com.eumeter.eustudio.Shelved
import com.eumeter.eustudio.Track
import com.eumeter.eustudio.studio.Studio
import com.eumeter.look.EuConfirm
import com.eumeter.look.EuIconAction
import com.eumeter.look.EuLabel
import com.eumeter.look.EuOutlinedTextField
import com.eumeter.look.EuTopBar
import java.text.DateFormat
import java.util.Date

/**
 * EUSTUDIO'S SCREENS ON THE PHONE. Two places: the SHELF (the pieces kept on
 * this phone) and the DESK (one piece open). The desk is five pages under one
 * transport, each a way of working a finger is good at:
 *
 *   Tracks   what plays: each track, its level, the blocks it plays in order
 *   Notes    the chosen block's notes in a grid made for fingers (Roll.kt)
 *   Play     a keyboard or pads under the hand, recorded if asked (Play.kt)
 *   Record   tap a rhythm on the glass, or hum and tap to the microphone
 *   Sound    the chosen track's instrument: a wave drawn with a finger
 *
 * The studio underneath (studio/Studio.kt) is the computer's own, so a piece
 * made here is the same folder of files a computer opens.
 */
@Composable
fun StudioApp(s: Studio, act: MainActivity) {
    // once a frame: where the transport is
    LaunchedEffect(Unit) { while (true) { withFrameNanos { }; s.tick() } }
    var ready by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { if (s.project == null) s.lastFolder()?.let { s.open(it) }; ready = true }
    if (!ready) return
    Box(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
        val open = s.project != null
        com.eumeter.look.EuPageArrive(open, if (open) 1 else 0) { if (open) Desk(s, act) else Shelf(s, act) }
    }
}

// ── the shelf ────────────────────────────────────────────────────────────

@Composable
private fun Shelf(s: Studio, act: MainActivity) {
    var list by remember { mutableStateOf(Library.list(act.home)) }
    var said by remember { mutableStateOf("") }
    var naming by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf<Shelved?>(null) }
    fun refresh() { list = Library.list(act.home) }

    Column(Modifier.fillMaxSize()) {
        EuTopBar("eustudio", onBack = null) {
            EuIconAction(Icons.Outlined.FileOpen, "Bring in a piece from a file", {
                act.importProject { dir, why -> if (dir != null) { refresh(); s.open(dir) } else said = why }
            })
        }
        if (list.isEmpty()) {
            Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(24.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                Text("Make music from nothing", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(8.dp))
                Text("Tap a beat, hum a tune, play the keys or draw a sound. No instrument and no samples needed.",
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
            }
        } else {
            LazyColumn(Modifier.weight(1f).fillMaxWidth()) {
                items(list, key = { it.folder.path }) { item ->
                    var menu by remember { mutableStateOf(false) }
                    Row(Modifier.fillMaxWidth().clickable { s.open(item.folder); if (s.project == null) said = s.line }.padding(start = 16.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(item.name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(item.changed)),
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Box {
                            IconButton(onClick = { menu = true }) { Icon(Icons.Outlined.MoreVert, "More for ${item.name}") }
                            DropdownMenu(menu, { menu = false }) {
                                DropdownMenuItem({ Text("Save as a file…") }, { menu = false; act.exportProject(item.folder) { said = it } })
                                DropdownMenuItem({ Text("Delete…") }, { menu = false; deleting = item })
                            }
                        }
                    }
                    HorizontalDivider()
                }
            }
        }
        if (said.isNotEmpty()) SelectionContainer { Text(said, Modifier.padding(horizontal = 16.dp, vertical = 6.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.End) {
            FilledTonalButton(onClick = { naming = true }) { EuLabel("New piece") }
        }
    }

    if (naming) {
        var name by remember { mutableStateOf("Piece ${list.size + 1}") }
        // STARTING FROM A FEEL (Grooves): a beat, a bass and chords to play along with, for someone who knows no music
        var feel by remember { mutableStateOf<com.eumeter.eustudio.Grooves.Feel?>(null) }
        AlertDialog(
            onDismissRequest = { naming = false },
            title = { Text("New piece") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    EuOutlinedTextField(name, { name = it }, singleLine = true, label = { Text("Name") })
                    Text("How should it feel? You get drums, a bass and chords to play along with, and an empty tune for your idea. Change any of it.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    com.eumeter.eustudio.Grooves.FEELS.forEach { f ->
                        FeelRow(f.name, f.about, feel == f) { feel = if (feel == f) null else f }
                    }
                    FeelRow("Nothing yet", "An empty piece: a melody and a drum kit with no notes.", feel == null) { feel = null }
                }
            },
            confirmButton = { TextButton(onClick = {
                val n = name.trim().ifEmpty { "Piece" }
                naming = false
                val f = feel
                if (f != null) s.createFrom(Library.folderFor(act.home, n), n, f) else s.create(Library.folderFor(act.home, n), n)
                if (s.project == null) said = s.line
            }) { EuLabel("Start") } },
            dismissButton = { TextButton(onClick = { naming = false }) { EuLabel("Cancel") } },
        )
    }
    deleting?.let { item ->
        EuConfirm(
            title = "Delete ${item.name}?", confirm = "Delete", destructive = true,
            text = "The piece and its recordings go from this phone. Save it as a file first if you may want it back.",
            onConfirm = { deleting = null; if (!item.folder.deleteRecursively()) said = "${item.name} could not be deleted"; refresh() },
            onDismiss = { deleting = null },
        )
    }
}

/** One choice of how a new piece starts: its name, one sentence, chosen or not. */
@Composable
private fun FeelRow(name: String, about: String, chosen: Boolean, onClick: () -> Unit) {
    Column(Modifier.fillMaxWidth().background(if (chosen) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh, RoundedCornerShape(12.dp))
        .clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 8.dp)) {
        Text(name, style = MaterialTheme.typography.bodyLarge, color = if (chosen) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurface)
        Text(about, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

// ── the desk ─────────────────────────────────────────────────────────────

private val PAGES = listOf("Tracks", "Notes", "Play", "Record", "Sound")

@Composable
private fun Desk(s: Studio, act: MainActivity) {
    val p = s.project ?: return
    var page by rememberSaveable { mutableStateOf(0) }
    var menu by remember { mutableStateOf(false) }
    var settings by remember { mutableStateOf(false) }
    // BACK GOES BACK (Jim, 2026-12-17: "back button always leaves the project instead of navigating"): the pages in
    // the order they were visited; only from Tracks, with nothing behind it, does Back leave the piece
    val trail = remember { androidx.compose.runtime.mutableStateListOf<Int>() }
    fun go(to: Int) { if (to != page) { trail.remove(to); trail.add(page); page = to } }
    fun back() { when { trail.isNotEmpty() -> page = trail.removeAt(trail.lastIndex); page != 0 -> page = 0; else -> act.closeProject() } }
    BackHandler { back() }

    Column(Modifier.fillMaxSize()) {
        EuTopBar(p.name.ifBlank { s.folder?.name ?: "Piece" }, onBack = { back() }) {
            EuIconAction(Icons.AutoMirrored.Outlined.Undo, "Undo", { s.undo() }, enabled = s.canUndo)
            EuIconAction(Icons.AutoMirrored.Outlined.Redo, "Redo", { s.redo() }, enabled = s.canRedo)
            Box {
                IconButton(onClick = { menu = true }) { Icon(Icons.Outlined.MoreVert, "More") }
                DropdownMenu(menu, { menu = false }) {
                    DropdownMenuItem({ Text("Name, tempo, key…") }, { menu = false; settings = true })
                    DropdownMenuItem({ Text("Save the sound as a file…") }, { menu = false; act.exportWav() }, enabled = !s.exporting)
                    DropdownMenuItem({ Text("Share the sound…") }, { menu = false; act.shareWav() }, enabled = !s.exporting)
                    DropdownMenuItem({ Text("Save the piece as a file…") }, { menu = false; s.folder?.let { f -> act.exportProject(f) { s.line = it } } })
                    DropdownMenuItem({ Text("Bring in a sound file…") }, { menu = false; s.importAsk() })
                    DropdownMenuItem({ Text("Look for a MIDI keyboard") }, { menu = false; s.lookForMidi(); s.line = "Looking for a MIDI keyboard on the USB socket" })
                    DropdownMenuItem({ Text("Close this piece") }, { menu = false; act.closeProject() })
                }
            }
        }
        Transport(s, p)
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PAGES.forEachIndexed { i, name -> FilterChip(selected = page == i, onClick = { go(i) }, label = { EuLabel(name) }) }
        }
        HorizontalDivider()
        Box(Modifier.weight(1f).fillMaxWidth()) {
            com.eumeter.look.EuPageArrive(page, page) { when (page) {
                0 -> TracksPage(s, p, toNotes = { go(1) }, toSound = { go(4) })
                1 -> Column { TrackSwitch(s, p); Box(Modifier.weight(1f)) { NotesPage(s) } }
                2 -> Column { TrackSwitch(s, p); Box(Modifier.weight(1f)) { PlayPage(s) } }
                3 -> RecordPage(s, act)
                else -> Column { TrackSwitch(s, p); Box(Modifier.weight(1f)) { SoundPage(s) } }
            } }
        }
        Foot(s, p)
    }
    if (settings) PieceSettings(s, p) { settings = false }
}

/** Play and stop, round again, where the piece is, how fast it goes. */
@Composable
private fun Transport(s: Studio, p: Project) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = { s.togglePlay() }) { Icon(if (s.playing) Icons.Outlined.Stop else Icons.Outlined.PlayArrow, if (s.playing) "Stop" else "Play") }
        IconButton(onClick = { s.toggleLoop() }) {
            Icon(Icons.Outlined.Repeat, if (s.looping) "Going round: on" else "Going round: off", tint = if (s.looping) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
        }
        TextButton(onClick = { s.seek(0.0) }) { EuLabel("Start") }
        Text(Describe.barBeat(p, Math.floor(s.beat * 4) / 4), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, maxLines = 1)
        Text("${Math.round(p.tempo)} bpm", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.width(12.dp))
    }
}

/** The one quiet line: what just happened, why there is no sound, an Undo when something was taken out, a tapped tempo offered. */
@Composable
private fun Foot(s: Studio, p: Project) {
    val text = s.audio.trouble?.takeIf { s.line.isEmpty() } ?: s.line
    val tapped = s.tappedTempo
    if (text.isEmpty() && tapped == null) return
    HorizontalDivider()
    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        SelectionContainer(Modifier.weight(1f)) {
            Text(text, Modifier.padding(vertical = 6.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 3, overflow = TextOverflow.Ellipsis)
        }
        if (s.offerUndo) TextButton(onClick = { s.undo() }) { EuLabel("Undo") }
        if (tapped != null) TextButton(onClick = { s.edit { it.copy(tempo = tapped) }; s.tappedTempo = null }) { EuLabel("Use ${Math.round(tapped)} bpm") }
    }
}

@Composable
private fun PieceSettings(s: Studio, p: Project, done: () -> Unit) {
    var name by remember { mutableStateOf(p.name) }
    var tempo by remember { mutableStateOf(Math.round(p.tempo).toString()) }
    var key by remember { mutableStateOf(p.key.orEmpty()) }
    var beats by remember { mutableStateOf(p.beatsPerBar.toString()) }
    AlertDialog(
        onDismissRequest = done,
        title = { Text("This piece") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                EuOutlinedTextField(name, { name = it }, singleLine = true, label = { Text("Name") })
                EuOutlinedTextField(tempo, { tempo = it.filter(Char::isDigit).take(3) }, singleLine = true, label = { Text("Tempo, beats a minute") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                EuOutlinedTextField(beats, { beats = it.filter(Char::isDigit).take(2) }, singleLine = true, label = { Text("Beats in a bar") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                EuOutlinedTextField(key, { key = it }, singleLine = true, label = { Text("Key") }, placeholder = { Text("A minor") })
                Text("With a key the note grid shows its notes. Nothing plays differently for it.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        confirmButton = { TextButton(onClick = {
            val t = tempo.toIntOrNull()?.coerceIn(20, 400)?.toDouble() ?: p.tempo
            val b = beats.toIntOrNull()?.coerceIn(1, 32) ?: p.beatsPerBar
            s.edit { it.copy(name = name.trim(), tempo = t, beatsPerBar = b, key = key.trim().ifEmpty { null }) }
            done()
        }) { EuLabel("Done") } },
        dismissButton = { TextButton(onClick = done) { EuLabel("Cancel") } },
    )
}

// ── tracks ───────────────────────────────────────────────────────────────

@Composable
private fun TracksPage(s: Studio, p: Project, toNotes: () -> Unit, toSound: () -> Unit) {
    var removing by remember { mutableStateOf<Track?>(null) }
    LazyColumn(Modifier.fillMaxSize()) {
        // the whole piece at a glance: every track's blocks where they play
        item { BlockGrid(s, p, toNotes); HorizontalDivider() }
        items(p.tracks, key = { it.id }) { t ->
            val chosen = t.id == s.trackId
            Column(Modifier.fillMaxWidth().background(if (chosen) MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f) else MaterialTheme.colorScheme.background)
                .clickable { s.selectTrack(t.id) }.padding(start = 16.dp, end = 4.dp, top = 6.dp, bottom = 6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(t.name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(if (t.instrument.isEmpty()) "Recordings" else p.instruments[t.instrument]?.let { kindOf(it) } ?: "No instrument",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    FilterChip(selected = t.mute, onClick = { s.setTrack(t.copy(mute = !t.mute)) }, label = { EuLabel("Mute") })
                    Spacer(Modifier.width(6.dp))
                    FilterChip(selected = t.solo, onClick = { s.setTrack(t.copy(solo = !t.solo)) }, label = { EuLabel("Solo") })
                    var menu by remember { mutableStateOf(false) }
                    Box {
                        IconButton(onClick = { menu = true }) { Icon(Icons.Outlined.MoreVert, "More for ${t.name}") }
                        DropdownMenu(menu, { menu = false }) { DropdownMenuItem({ Text("Remove track…") }, { menu = false; removing = t }) }
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Level", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Slider(t.gain.toFloat().coerceIn(0f, 1.5f), { v -> s.setTrack(t.copy(gain = r2(v.toDouble())), save = false) }, Modifier.weight(1f).padding(horizontal = 8.dp),
                        valueRange = 0f..1.5f, onValueChangeFinished = { s.commit() })
                }
                // a drawn sound shows its drawing: a tap opens it to draw again
                (p.instruments[t.instrument] as? com.eumeter.eustudio.WaveInstrument)?.let { w ->
                    val tint = MaterialTheme.colorScheme.primary
                    androidx.compose.foundation.Canvas(Modifier.fillMaxWidth().height(28.dp).clickable { s.selectTrack(t.id); toSound() }) {
                        val n = w.wave.size
                        val path = androidx.compose.ui.graphics.Path()
                        for (k in 0..n * 2) { val v = w.wave[k % n]; val x = size.width * k / (n * 2f); val y = size.height / 2f * (1f - v.toFloat() * 0.9f); if (k == 0) path.moveTo(x, y) else path.lineTo(x, y) }
                        drawPath(path, tint, style = androidx.compose.ui.graphics.drawscope.Stroke(2f))
                    }
                }
                if (chosen && t.instrument.isNotEmpty()) {
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        TextButton(onClick = toNotes, enabled = s.pattern != null) { EuLabel("Edit notes") }
                        TextButton(onClick = toSound) { EuLabel(if (p.instruments[t.instrument] is com.eumeter.eustudio.WaveInstrument) "Draw its sound" else "Its sound") }
                        TextButton(onClick = { s.newPattern() }) { EuLabel("New block") }
                        TextButton(onClick = { s.placeAtEnd(t.id) }, enabled = s.pattern != null) { EuLabel("Again") }
                    }
                }
            }
            HorizontalDivider()
        }
        item {
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Add a track", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                // a drawn sound is drawn: its drawing comes up at once
                FilledTonalButton(onClick = { s.addWaveTrack(); toSound() }, shape = RoundedCornerShape(50)) { EuLabel("Drawn sound") }
                FilledTonalButton(onClick = { s.addKitTrack() }, shape = RoundedCornerShape(50)) { EuLabel("Drum kit") }
            }
        }
    }
    removing?.let { t ->
        EuConfirm(title = "Remove ${t.name}?", confirm = "Remove", destructive = true,
            text = "The track goes with what is placed on it. Its sound and its blocks stay in the piece, and Undo brings the track back.",
            onConfirm = { removing = null; s.removeTrack(t.id) }, onDismiss = { removing = null })
    }
}

/**
 * WHICH TRACK THIS PAGE WORKS ON (Jim, 2026-12-17: "tabs being like notes but then its sometimes drums sometimes
 * melody"): the tracks as chips, the chosen one lit, and one line saying what kind of sound it is and what the page
 * shows for it. A tap on another chip changes track without going back to Tracks.
 */
@Composable
private fun TrackSwitch(s: Studio, p: Project) {
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 2.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            p.tracks.forEach { t -> FilterChip(selected = t.id == s.trackId, onClick = { s.selectTrack(t.id) }, label = { EuLabel(t.name) }) }
        }
        val t = s.track
        val words = when (t?.let { com.eumeter.eustudio.Arrange.kindOf(p, it.id) }) {
            null -> "Choose a track"
            com.eumeter.eustudio.Arrange.Kind.DRUMS -> "${t.name} is a drum kit: each row of the grid is one drum, each pad one drum"
            com.eumeter.eustudio.Arrange.Kind.NOTES -> "${t.name} plays notes: higher rows are higher notes" + (s.pattern?.let { ", block ${it.name}" } ?: "")
            com.eumeter.eustudio.Arrange.Kind.RECORDINGS -> "${t.name} plays recordings as they are"
        }
        Text(words, Modifier.padding(horizontal = 16.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
        HorizontalDivider(Modifier.padding(top = 4.dp))
    }
}

internal fun kindOf(i: com.eumeter.eustudio.Instrument): String = when (i) {
    is com.eumeter.eustudio.WaveInstrument -> "Drawn sound"
    is com.eumeter.eustudio.SamplerInstrument -> "Recording played at pitch"
    is com.eumeter.eustudio.DrumInstrument -> "Drum kit"
}

internal fun r2(d: Double): Double = Math.round(d * 100.0) / 100.0
