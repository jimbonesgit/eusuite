package com.eumeter.eustudio.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Redo
import androidx.compose.material.icons.automirrored.outlined.Undo
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.FiberManualRecord
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Repeat
import androidx.compose.material.icons.outlined.SkipPrevious
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.eumeter.eustudio.Describe
import com.eumeter.eustudio.Ids
import com.eumeter.eustudio.Pitch
import com.eumeter.eustudio.ProjectFiles
import com.eumeter.look.EuLabel
import com.eumeter.look.EuMouseTooltip
import com.eumeter.look.EuOutlinedTextField
import com.eumeter.look.EuSwitch
import java.io.File

@Composable
fun StudioScreen(s: Studio) {
    // the transport's place, once a frame, for whatever on screen follows it
    LaunchedEffect(Unit) { while (true) { withFrameNanos { }; s.tick() } }
    val focus = LocalFocusManager.current
    // The screen itself holds the keys when no text field does, so the window's keys (Keys.kt) arrive here too: in the
    // real window they are caught a step earlier, at the window, by the same function.
    val keys = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { keys.requestFocus() } }
    // a press anywhere takes the keys back from a text field (the field pressed, if any, takes them again at once)
    Box(Modifier.fillMaxSize().onPreviewKeyEvent { studioKeys(s, it) }.focusRequester(keys).focusable().pointerInput(Unit) {
        awaitPointerEventScope { while (true) { if (awaitPointerEvent(PointerEventPass.Initial).type == PointerEventType.Press) { focus.clearFocus(); runCatching { keys.requestFocus() } } } }
    }) {
        if (s.project == null) Welcome(s) else Open(s)
    }
}

/**
 * No project open: make one or open one. A NEW ONE STARTS FROM A FEEL (Jim, 2026-12-17: "desktop also is a very
 * confusing starter, we want no music experience needed"): pick how it should feel and there is a band to play along
 * with at once (Grooves: drums, bass, chords, an empty tune), or start empty as before.
 */
@Composable
private fun Welcome(s: Studio) {
    var name by remember { mutableStateOf("") }
    val last = remember { s.lastFolder() }
    fun dirFor(n: String) = File(s.home, Ids.from(n, s.home.list()?.toList().orEmpty()))
    val colors = MaterialTheme.colorScheme
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(Modifier.widthIn(max = 600.dp).verticalScroll(rememberScrollState()).padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("eustudio", style = MaterialTheme.typography.titleLarge)
            Text("Make music starting from nothing: no instrument and no music lessons needed.", color = colors.onSurfaceVariant)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (last != null) FilledTonalButton({ s.open(last) }) { EuLabel("Open ${last.name}") }
                TextButton({ chooseFolder(s.home) { s.open(it) } }) { EuLabel("Open a project folder…") }
            }
            HorizontalDivider()
            Text("A new piece", style = MaterialTheme.typography.titleMedium)
            EuOutlinedTextField(name, { name = it }, singleLine = true, label = { Text("Name (you can change it later)") }, modifier = Modifier.fillMaxWidth())
            Text("How should it feel? Pick one and you get drums, a bass and chords playing together, and an empty tune for your own idea. Every note can be changed or thrown away.",
                style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
            for (f in com.eumeter.eustudio.Grooves.FEELS) {
                Surface(onClick = { val n = name.trim().ifEmpty { f.name }; s.createFrom(dirFor(n), n, f) }, shape = RoundedCornerShape(12.dp), color = colors.surfaceContainerHigh,
                    modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                        Text(f.name, style = MaterialTheme.typography.bodyLarge)
                        Text(f.about, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
                    }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton({ val n = name.trim().ifEmpty { "First idea" }; s.create(dirFor(n), n) }) { EuLabel("Start empty instead") }
            }
            SelectionContainer {
                Text("Then: press Space to hear it. Play along on the computer's keys (A S D F G H J K are a piano) or a MIDI keyboard, hum or tap into the microphone, " +
                    "and press the red Record button to keep what you play. On the timeline, drag blocks to move them; Repeat and Copy are beside the chosen block.",
                    style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
            }
            SelectionContainer { Text("Each piece is a folder in ${s.home.path}", style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant) }
            if (s.line.isNotEmpty()) SelectionContainer { Text(s.line, color = colors.error, style = MaterialTheme.typography.bodyMedium) }
        }
    }
}

@Composable
private fun Open(s: Studio) {
    var tab by remember { mutableStateOf(0) }
    var helper by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxSize()) {
        Column(Modifier.weight(1f)) {
            TopBar(s, helper) { helper = !helper }
            HorizontalDivider()
            Timeline(s, Modifier.weight(0.4f))
            HorizontalDivider()
            // the things done to the chosen track: its notes, its sound, what comes in from outside; and what it and the whole mix pass through
            TabRow(tab, containerColor = MaterialTheme.colorScheme.background, divider = {}, modifier = Modifier.width(600.dp).height(36.dp)) {
                listOf("Notes", "Sound", "Play and record", "Effects").forEachIndexed { k, name ->
                    // the grid's keys (choose all, copy, Delete on notes) hold only while the grid is what is shown
                    Tab(tab == k, { tab = k; s.notesShown = k == 0; if (k != 0) s.clearChosen() }, modifier = Modifier.height(36.dp), selectedContentColor = MaterialTheme.colorScheme.primary,
                        unselectedContentColor = MaterialTheme.colorScheme.onSurfaceVariant) { EuLabel(name) }
                }
            }
            HorizontalDivider()
            when (tab) {
                0 -> Roll(s, Modifier.weight(0.6f))
                1 -> SoundPanel(s, Modifier.weight(0.6f).fillMaxWidth())
                2 -> RecordPanel(s, Modifier.weight(0.6f).fillMaxWidth())
                else -> EffectsPanel(s, Modifier.weight(0.6f).fillMaxWidth())
            }
            HorizontalDivider()
            QuietLine(s)
        }
        if (helper) HelperPanel(s) { helper = false }
    }
}

@Composable
private fun TopBar(s: Studio, helper: Boolean, onHelper: () -> Unit) {
    val p = s.project ?: return
    Row(Modifier.fillMaxWidth().height(48.dp).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(p.name.ifEmpty { s.folder?.name ?: "" }, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 220.dp))
        Gap(16.dp)
        IconAct(Icons.Outlined.SkipPrevious, "Back to the start") { s.seek(0.0) }
        IconAct(if (s.playing) Icons.Outlined.Stop else Icons.Outlined.PlayArrow, if (s.playing) "Stop (Space)" else "Play (Space)", size = 36.dp,
            tint = MaterialTheme.colorScheme.primary) { s.togglePlay() }
        IconAct(Icons.Outlined.Repeat, if (s.looping) "Going round: on" else "Go round (the marked part, or the whole piece)",
            tint = if (s.looping) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant) { s.toggleLoop() }
        // RECORD IS A BUTTON YOU PRESS AND WATCH (Jim, 2026-12-17): the piece plays from the chosen pattern and what is
        // played on the keys or a MIDI keyboard goes into it, shown as it lands; pressed again, it stops
        IconAct(Icons.Outlined.FiberManualRecord, if (s.keysRecording) "Recording: press to stop" else "Record what you play (keys or MIDI) into the chosen pattern",
            tint = if (s.keysRecording) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant) { s.recordKeys() }
        if (s.keysRecording) Text("Recording", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelLarge)
        Gap(12.dp)
        StudioField(s, num(p.tempo), "Tempo", 84.dp) { v ->
            v.trim().replace(',', '.').toDoubleOrNull()?.takeIf { it in 20.0..400.0 }?.let { t -> s.edit { it.copy(tempo = t) } }
        }
        Gap(8.dp)
        // the key, as the person writes it ("A minor"); one that names a scale is what a drawn line of notes keeps to
        EuMouseTooltip("The key, in your own words. When it names a note and a scale (A minor, F# major, D dorian; also: ${com.eumeter.eustudio.Scale.KNOWN}), a line of notes drawn in the grid keeps to it.") {
            StudioField(s, p.key ?: "", "Key", 112.dp) { v -> s.edit { it.copy(key = v.trim().ifEmpty { null }) } }
        }
        Gap(12.dp)
        SelectionContainer {
            Text(Describe.barBeat(p, Math.floor(s.beat * 4) / 4).replaceFirstChar { it.uppercase() }, style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, modifier = Modifier.width(130.dp))
        }
        Spacer(Modifier.weight(1f))
        IconAct(Icons.AutoMirrored.Outlined.Undo, "Undo (Ctrl+Z)", enabled = s.canUndo) { s.undo() }
        IconAct(Icons.AutoMirrored.Outlined.Redo, "Redo (Ctrl+Shift+Z)", enabled = s.canRedo) { s.redo() }
        IconAct(Icons.Outlined.FileDownload, if (s.exporting) "Exporting…" else "Export the whole piece as a sound file (WAV)…", enabled = !s.exporting) { s.exportAsk() }
        IconAct(Icons.Outlined.FolderOpen, "Close this project and open or make another") { s.close() }
        TextButton(onHelper) { EuLabel("Helper", color = if (helper) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface) }
    }
}

/** The one quiet line: what last happened, most usefully what changed on disk. Selectable, like all that is information. */
@Composable
private fun QuietLine(s: Studio) {
    Row(Modifier.fillMaxWidth().height(28.dp).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        SelectionContainer(Modifier.weight(1f)) {
            Text(s.audio.trouble?.takeIf { s.line.isEmpty() } ?: s.line, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                color = if (s.problems.isNotEmpty() && s.line.contains("problem")) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
        }
        // something was just taken out of the project: the way back is offered where it is said
        if (s.offerUndo && s.canUndo) TextButton({ s.undo() }, modifier = Modifier.height(26.dp), contentPadding = PaddingValues(horizontal = 10.dp)) { EuLabel("Undo") }
    }
}

/**
 * WORK WITH A HELPER. Nothing of a helper lives in this program: no model, no
 * key, no network. What makes a helper possible is only that the project is
 * plain files; this panel says where they are.
 */
@Composable
private fun HelperPanel(s: Studio, onClose: () -> Unit) {
    val dir = s.folder ?: return
    Surface(color = MaterialTheme.colorScheme.surface, modifier = Modifier.width(340.dp).fillMaxHeight()) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Work with a helper", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                TextButton(onClose) { EuLabel("Close") }
            }
            SelectionContainer {
                Text("This project is a folder of plain files. A helper such as Claude Code, opened in that folder, can read and change it, and this window follows every change as it is saved.",
                    style = MaterialTheme.typography.bodyMedium)
            }
            Copyable("The project's folder", dir.absolutePath)
            Copyable("How the files are written", File(dir, ProjectFiles.FORMAT_DOC).absolutePath)
            SelectionContainer {
                Text("Whatever a helper writes is ordinary notes, sounds and placements: open them here and change anything. Undo steps back over a helper's change too.",
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (s.problems.isNotEmpty()) {
                Text("What the files have wrong", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.error)
                SelectionContainer { Text(s.problems.joinToString("\n\n"), style = MaterialTheme.typography.bodyMedium) }
            }
        }
    }
}

@Composable
private fun Copyable(label: String, value: String) {
    Column {
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(verticalAlignment = Alignment.CenterVertically) {
            SelectionContainer(Modifier.weight(1f)) { Text(value, style = MaterialTheme.typography.bodyMedium) }
            IconAct(Icons.Outlined.ContentCopy, "Copy") {
                runCatching { java.awt.Toolkit.getDefaultToolkit().systemClipboard.setContents(java.awt.datatransfer.StringSelection(value), null) }
            }
        }
    }
}

/** What comes in from outside: the microphone, the computer's keys, a MIDI keyboard. */
@Composable
private fun RecordPanel(s: Studio, modifier: Modifier) {
    val colors = MaterialTheme.colorScheme
    var level by remember { mutableStateOf(0f) }
    var seconds by remember { mutableStateOf(0.0) }
    LaunchedEffect(s.recording) {
        while (s.recording) {
            withFrameNanos { }
            level = s.mic.level; seconds = s.mic.seconds
            // the microphone could not be opened, or the longest take was reached
            if (!s.mic.recording) s.stopRecording()
        }
    }
    Column(modifier.verticalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("From the microphone", style = MaterialTheme.typography.titleSmall, color = colors.onSurfaceVariant)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            if (!s.recording) {
                FilledTonalButton({ s.record() }) { EuLabel(if (s.lastTake == null) "Record" else "Record again") }
                // along with the piece: the take can then be laid on the timeline where it was sung
                EuMouseTooltip("Plays the piece from where the playhead is and records until Stop. Use headphones: the microphone hears whatever the speakers play.") {
                    FilledTonalButton({ s.recordAlong() }) { EuLabel("Record while the piece plays") }
                }
            } else {
                FilledTonalButton({ s.stopRecording() }) { EuLabel("Stop") }
                // how loud it is hearing
                Box(Modifier.width(160.dp).height(8.dp).clip(RoundedCornerShape(4.dp)).background(colors.surfaceContainerHigh)) {
                    Box(Modifier.fillMaxHeight().width((160 * Math.sqrt(level.toDouble()).coerceIn(0.0, 1.0)).dp).background(if (level > 0.95f) colors.error else colors.primary))
                }
                Text("${num(seconds)} s", style = MaterialTheme.typography.bodyMedium)
            }
        }
        val take = s.lastTake
        if (take != null && !s.recording) {
            // hear it first: nothing is made of it, nothing is written
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                SelectionContainer { Text("A take of ${num(take.size.toDouble() / s.engine.sampleRate)} seconds.", style = MaterialTheme.typography.bodyMedium) }
                FilledTonalButton({ if (s.listening) s.stopListening() else s.listenToTake() }) { EuLabel(if (s.listening) "Stop listening" else "Listen") }
            }
            SelectionContainer { Text("Make of it, for ${s.track?.name ?: "the chosen track"}:", style = MaterialTheme.typography.bodyMedium) }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                FilledTonalButton({ s.takeToNotes(take) }, enabled = s.track != null) { EuLabel("Notes, from a hum") }
                FilledTonalButton({ s.takeToRhythm(take) }, enabled = s.track != null) { EuLabel("A rhythm, from taps") }
                FilledTonalButton({ s.keepTake(take); s.dropTake() }) { EuLabel("An instrument") }
                EuMouseTooltip(if (s.takeAt != null) "The take as it is, on the timeline where it was recorded" else "The take as it is, on the timeline at the playhead") {
                    FilledTonalButton({ s.takeToTimeline(take); s.dropTake() }) { EuLabel("A recording on the timeline") }
                }
                TextButton({ s.dropTake() }) { EuLabel("Let it go") }
            }
        }
        s.tappedTempo?.let { t ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("That was tapped at about ${Math.round(t)} beats a minute.", style = MaterialTheme.typography.bodyMedium)
                TextButton({ s.edit { it.copy(tempo = t) }; s.tappedTempo = null }) { EuLabel("Set the tempo to ${Math.round(t)}") }
            }
        }
        HorizontalDivider()
        Text("Playing", style = MaterialTheme.typography.titleSmall, color = colors.onSurfaceVariant)
        SelectionContainer {
            Text("The computer's keys play the chosen track: A S D F G H J K are the white keys from ${Pitch.name(s.octave * 12 + 12)}, W E T Y U the black ones; Z and X go down and up an octave.",
                style = MaterialTheme.typography.bodyMedium)
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            val names = s.midiNames
            SelectionContainer {
                Text(when { names == null -> "Looking for MIDI devices…"; names.isEmpty() -> "No MIDI device is connected."; else -> "MIDI: " + names.joinToString(", ") },
                    style = MaterialTheme.typography.bodyMedium)
            }
            TextButton({ s.lookForMidi() }) { EuLabel("Look again") }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            FilledTonalButton({ s.recordKeys() }, enabled = s.pattern != null || s.keysRecording,
                colors = androidx.compose.material3.ButtonDefaults.filledTonalButtonColors(containerColor = if (s.keysRecording) colors.error else colors.secondaryContainer)) {
                EuLabel(if (s.keysRecording) "Stop recording" else "Record", color = if (s.keysRecording) colors.onError else colors.onSecondaryContainer)
            }
            Gap(10.dp)
            Text(when {
                s.keysRecording -> "Recording into ${s.pattern?.name}: play the keys or the MIDI keyboard. The notes appear in the grid above as they land."
                s.pattern == null -> "Choose a pattern to record into."
                else -> "Plays the piece from ${s.pattern?.name} and records what you play into it."
            }, style = MaterialTheme.typography.bodyMedium, color = if (s.keysRecording) colors.error else colors.onSurface)
        }
    }
}

/**
 * One question put by the system's own dialog (native chrome stays native):
 * each of [commands] in turn until one is installed (zenity, kdialog), and
 * [swing] where none is. Off the window's thread; [onChosen] back on it.
 */
private fun systemDialog(commands: List<List<String>>, swing: () -> File?, onChosen: (File) -> Unit) {
    Thread {
        var chosen: File? = null
        var asked = false
        for (cmd in commands) {
            try {
                val pr = ProcessBuilder(cmd).redirectError(ProcessBuilder.Redirect.DISCARD).start()
                val out = pr.inputStream.bufferedReader().readText().trim()
                val code = pr.waitFor()
                if (code == 0 || code == 1) { asked = true; if (code == 0 && out.isNotBlank()) chosen = File(out.lines().first()); break }
            } catch (_: Exception) { /* not installed: the next one */ }
        }
        if (!asked) chosen = swing()
        chosen?.let { f -> javax.swing.SwingUtilities.invokeLater { onChosen(f) } }
    }.apply { isDaemon = true }.start()
}

/** The system's own folder dialog: zenity, kdialog, or Swing's where neither exists. */
fun chooseFolder(start: File, onChosen: (File) -> Unit) = systemDialog(
    listOf(
        listOf("zenity", "--file-selection", "--directory", "--title=Open a project folder", "--filename=${start.absolutePath}/"),
        listOf("kdialog", "--getexistingdirectory", start.absolutePath, "--title", "Open a project folder"),
    ),
    swing = {
        val ch = javax.swing.JFileChooser(start).apply { dialogTitle = "Open a project folder"; fileSelectionMode = javax.swing.JFileChooser.DIRECTORIES_ONLY }
        if (ch.showOpenDialog(null) == javax.swing.JFileChooser.APPROVE_OPTION) ch.selectedFile else null
    },
    onChosen = onChosen,
)

/** The system's own dialog for choosing a sound file to bring into the project. */
fun chooseSoundFile(start: File, onChosen: (File) -> Unit) = systemDialog(
    listOf(
        listOf("zenity", "--file-selection", "--title=Add a sound file", "--filename=${start.absolutePath}/", "--file-filter=WAV sound | *.wav *.WAV"),
        listOf("kdialog", "--getopenfilename", start.absolutePath, "*.wav *.WAV|WAV sound", "--title", "Add a sound file"),
    ),
    swing = {
        val ch = javax.swing.JFileChooser(start).apply { dialogTitle = "Add a sound file"; fileFilter = javax.swing.filechooser.FileNameExtensionFilter("WAV sound", "wav") }
        if (ch.showOpenDialog(null) == javax.swing.JFileChooser.APPROVE_OPTION) ch.selectedFile else null
    },
    onChosen = onChosen,
)

/** The system's own "save as" dialog for the exported sound file, opened on [suggested]; it asks before a file is replaced. */
fun chooseSaveFile(suggested: File, onChosen: (File) -> Unit) = systemDialog(
    listOf(
        listOf("zenity", "--file-selection", "--save", "--confirm-overwrite", "--title=Export as a sound file", "--filename=${suggested.absolutePath}", "--file-filter=WAV sound | *.wav"),
        listOf("kdialog", "--getsavefilename", suggested.absolutePath, "*.wav|WAV sound", "--title", "Export as a sound file"),
    ),
    swing = {
        val ch = javax.swing.JFileChooser(suggested.parentFile).apply { dialogTitle = "Export as a sound file"; selectedFile = suggested }
        val f = if (ch.showSaveDialog(null) == javax.swing.JFileChooser.APPROVE_OPTION) ch.selectedFile else null
        if (f != null && f.exists() && javax.swing.JOptionPane.showConfirmDialog(null, "${f.name} is already there. Replace it?", "Export as a sound file",
                javax.swing.JOptionPane.OK_CANCEL_OPTION) != javax.swing.JOptionPane.OK_OPTION) null else f
    },
    onChosen = onChosen,
)
