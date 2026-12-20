package com.eumeter.eustudio.desktop

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Keyboard
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.Icon
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.clearAndSetSemantics
import com.eumeter.eustudio.studio.ChoiceRow
import com.eumeter.eustudio.studio.FeelChoice
import com.eumeter.eustudio.studio.RenameDialog
import com.eumeter.eustudio.studio.TakeChoices
import com.eumeter.eustudio.studio.TappedTempo
import com.eumeter.eustudio.studio.UndoChip
import com.eumeter.eustudio.studio.lookGroup
import com.eumeter.eustudio.studio.midiGroup
import com.eumeter.look.EuGearMenu
import com.eumeter.look.EuMenuItem
import com.eumeter.look.EuSection
import com.eumeter.look.EuSetting
import com.eumeter.look.EuSettingAnchor
import com.eumeter.look.EuSettingsGroup
import com.eumeter.look.EuSettingsPages
import com.eumeter.look.EuSwitchRow
import com.eumeter.look.EuTheme
import com.eumeter.look.EuThemeChoice
import com.eumeter.look.rememberEuSettingsState
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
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
    var settings by remember { mutableStateOf(false) }
    // a press anywhere takes the keys back from a text field (the field pressed, if any, takes them again at once)
    Box(Modifier.fillMaxSize().onPreviewKeyEvent { studioKeys(s, it) }.focusRequester(keys).focusable().pointerInput(Unit) {
        awaitPointerEventScope { while (true) { if (awaitPointerEvent(PointerEventPass.Initial).type == PointerEventType.Press) { focus.clearFocus(); runCatching { keys.requestFocus() } } } }
    }) {
        Box(if (settings) Modifier.clearAndSetSemantics { } else Modifier) { if (s.project == null) Welcome(s) { settings = true } else Open(s) { settings = true } }
        if (settings) Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) { SettingsPage(s) { settings = false } }
    }
}

/** The gear, last in the bar: the theme at hand, and all settings behind it. */
@Composable
private fun Gear(onOpen: () -> Unit) = EuGearMenu(onOpenSettings = onOpen) {
    Choice("Theme", EuThemeChoice.entries.map { it.label("computer") }, EuThemeChoice.entries.indexOf(EuTheme.choice)) { EuTheme.set(EuThemeChoice.entries[it]) }
}

@Composable
private fun SettingsPage(s: Studio, onClose: () -> Unit) {
    val state = rememberEuSettingsState()
    // letters typed in the settings' search are letters, not piano keys
    DisposableEffect(Unit) { s.typing = true; onDispose { s.typing = false } }
    EuSettingsPages(listOf(
        lookGroup("computer"),
        EuSettingsGroup("keys", "Playing on the keyboard", "The letters that are a piano, and the shortcuts", Icons.Outlined.Keyboard, listOf(EuSetting("The keys", "piano letters shortcuts undo space"))) {
            EuSettingAnchor("The keys") { SelectionContainer { EuSection("The keys",
                "A S D F G H J K L are the white keys, W E T Y U O the black ones; Z and X go down and up an octave.\n\n" +
                "Space plays and stops. Ctrl+Z is Undo, Ctrl+Shift+Z is Redo. On the notes: Ctrl+A chooses all, Ctrl+C, X and V copy, cut and paste, Delete removes, Escape lets go.") } }
        },
        midiGroup(s, "Keys or pads plugged into this computer play the chosen track."),
        EuSettingsGroup("songs", "Your songs", "Where they are kept", Icons.Outlined.Folder, listOf(EuSetting("Where they are kept", "files folder backup copy"))) {
            EuSettingAnchor("Where they are kept") { SelectionContainer { EuSection("Where they are kept", "Each song is a folder of plain files in ${s.home.path}. Copy the folder to keep a copy or to move the song.") } }
        },
    ), state, onBack = onClose)
}

/**
 * No project open: make one or open one. A NEW ONE STARTS FROM A FEEL (Jim, 2026-12-17: "desktop also is a very
 * confusing starter, we want no music experience needed"): pick how it should feel and there is a band to play along
 * with at once (Grooves: drums, bass, chords, an empty tune), or start empty as before.
 */
@Composable
private fun Welcome(s: Studio, onSettings: () -> Unit) {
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
                TextButton({ chooseFolder(s.home) { s.open(it) } }) { EuLabel("Open a song's folder…") }
            }
            HorizontalDivider()
            Text("A new song", style = MaterialTheme.typography.titleMedium)
            EuOutlinedTextField(name, { name = it }, singleLine = true, label = { Text("Name (you can change it later)") }, modifier = Modifier.fillMaxWidth())
            Text("How should it feel? Press a speaker to hear one, and its name to start with it. You get drums, a bass and chords playing together, and an empty tune for your own idea. Every note can be changed or thrown away.",
                style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
            for (f in com.eumeter.eustudio.Grooves.FEELS) {
                FeelChoice(s, f) { val n = name.trim().ifEmpty { f.name }; s.stopHearing(); s.createFrom(dirFor(n), n, f) }
            }
            ChoiceRow(null, "Start empty", "A melody and a drum kit with no notes yet", { val n = name.trim().ifEmpty { "First idea" }; s.stopHearing(); s.create(dirFor(n), n) })
            SelectionContainer {
                Text("Then press Space to hear it. Play along on the computer's keys (A S D F G H J K are a piano) or a MIDI keyboard, hum or tap into the microphone, " +
                    "and drag the song's blocks to move them.",
                    style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
            }
            SelectionContainer { Text("Each song is a folder in ${s.home.path}", style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant) }
            if (s.line.isNotEmpty()) SelectionContainer { Text(s.line, color = colors.error, style = MaterialTheme.typography.bodyMedium) }
        }
        Box(Modifier.align(Alignment.TopEnd).padding(8.dp)) { Gear(onSettings) }
    }
}

/** The places under the song, in the order a song is made. */
internal enum class Part(val label: String) { RECORD("Record"), NOTES("Notes"), SOUND("Sound"), MIX("Mix") }

/**
 * AN OPEN SONG. The bar at the top and the song itself are always there;
 * under them, as tabs, what is done to the chosen track: filled by playing or
 * the microphone, its notes, its sound, and the balance of all of them (the
 * phone's places, in the phone's order; Jim, 2026-12-20).
 */
@Composable
private fun Open(s: Studio, onSettings: () -> Unit) {
    var tab by remember { mutableStateOf(Part.NOTES) }
    var helper by remember { mutableStateOf(false) }
    // the grid's keys (choose all, copy, Delete on notes) hold only while the grid is what is shown
    fun go(to: Part) { tab = to; s.notesShown = to == Part.NOTES; if (to != Part.NOTES) s.clearChosen() }
    Row(Modifier.fillMaxSize()) {
        Box(Modifier.weight(1f)) {
            Column(Modifier.fillMaxSize()) {
                TopBar(s, { helper = true }, onSettings)
                HorizontalDivider()
                Timeline(s, Modifier.weight(0.4f), ::go)
                HorizontalDivider()
                TabRow(tab.ordinal, containerColor = MaterialTheme.colorScheme.background, divider = {}, modifier = Modifier.width(600.dp).height(36.dp)) {
                    for (k in Part.entries) Tab(tab == k, { go(k) }, modifier = Modifier.height(36.dp), selectedContentColor = MaterialTheme.colorScheme.primary,
                        unselectedContentColor = MaterialTheme.colorScheme.onSurfaceVariant) { EuLabel(k.label) }
                }
                HorizontalDivider()
                when (tab) {
                    Part.NOTES -> Roll(s, Modifier.weight(0.6f))
                    Part.SOUND -> SoundPanel(s, Modifier.weight(0.6f).fillMaxWidth())
                    Part.RECORD -> RecordPanel(s, Modifier.weight(0.6f).fillMaxWidth())
                    Part.MIX -> MixPanel(s, Modifier.weight(0.6f).fillMaxWidth())
                }
                HorizontalDivider()
                QuietLine(s)
            }
            UndoChip(s, Modifier.align(Alignment.BottomCenter).padding(bottom = 40.dp))
        }
        if (helper) HelperPanel(s) { helper = false }
    }
}

/** A button of the bar: its icon with its word beside it, or the icon alone where the window is narrow. */
@Composable
private fun Worded(icon: ImageVector, word: String, about: String, words: Boolean, enabled: Boolean = true, tint: Color = MaterialTheme.colorScheme.onSurface, onClick: () -> Unit) {
    if (!words) IconAct(icon, about, enabled, if (enabled) tint else Color.Unspecified, onClick = onClick)
    else EuMouseTooltip(about) {
        TextButton(onClick, enabled = enabled, contentPadding = PaddingValues(horizontal = 8.dp), modifier = Modifier.height(36.dp)) {
            val c = if (enabled) tint else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
            Icon(icon, null, Modifier.size(18.dp), tint = c); Gap(5.dp); EuLabel(word, color = c)
        }
    }
}

/**
 * ALWAYS HERE, WHATEVER TAB IS SHOWN: Start, Play (the one tonal button),
 * Loop, Undo, Redo, Record; the song's speed and key; Export; the rest under
 * the three dots; the gear last.
 */
@Composable
private fun TopBar(s: Studio, onHelper: () -> Unit, onSettings: () -> Unit) {
    val p = s.project ?: return
    val colors = MaterialTheme.colorScheme
    var naming by remember { mutableStateOf(false) }
    BoxWithConstraints(Modifier.fillMaxWidth().height(48.dp)) {
        val words = maxWidth >= 1080.dp
        Row(Modifier.fillMaxSize().padding(start = 12.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(p.name.ifEmpty { s.folder?.name ?: "" }, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = if (words) 190.dp else 110.dp))
            Gap(12.dp)
            IconAct(Icons.Outlined.SkipPrevious, "Back to the start") { s.seek(0.0) }
            EuMouseTooltip(if (s.playing) "Stop (Space)" else "Play the song (Space)") {
                FilledTonalButton({ s.togglePlay() }, modifier = Modifier.height(36.dp).widthIn(min = 92.dp), contentPadding = PaddingValues(horizontal = 12.dp)) {
                    Icon(if (s.playing) Icons.Outlined.Stop else Icons.Outlined.PlayArrow, null, Modifier.size(20.dp)); Gap(4.dp); EuLabel(if (s.playing) "Stop" else "Play")
                }
            }
            Gap(2.dp)
            IconAct(Icons.Outlined.Repeat, if (s.looping) "Loop: on" else "Loop the marked part, or the whole song (mark a part by dragging along the bar numbers)",
                tint = if (s.looping) colors.primary else colors.onSurfaceVariant) { s.toggleLoop() }
            Worded(Icons.AutoMirrored.Outlined.Undo, "Undo", "Undo (Ctrl+Z)", words, s.canUndo) { s.undo() }
            Worded(Icons.AutoMirrored.Outlined.Redo, "Redo", "Redo (Ctrl+Shift+Z)", words, s.canRedo) { s.redo() }
            // RECORD IS A BUTTON YOU PRESS AND WATCH (Jim, 2026-12-17): the piece plays from the chosen block and what is
            // played on the keys or a MIDI keyboard goes into it, shown as it lands; pressed again, it stops
            Worded(Icons.Outlined.FiberManualRecord, if (s.keysRecording) "Recording" else "Record keys", if (s.keysRecording) "Recording: press to stop" else "Record what you play on the keys or a MIDI keyboard into the chosen block",
                words, tint = if (s.keysRecording) colors.error else colors.onSurface) { s.recordKeys() }
            Gap(8.dp)
            StudioField(s, num(p.tempo), "Speed", 76.dp) { v ->
                v.trim().replace(',', '.').toDoubleOrNull()?.takeIf { it in 20.0..400.0 }?.let { t -> s.edit { it.copy(tempo = t) } }
            }
            Gap(8.dp)
            // the key, as the person writes it ("A minor"); one that names a scale is what a drawn line of notes keeps to
            EuMouseTooltip("The key, in your own words. When it names a note and a scale (A minor, F# major, D dorian; also: ${com.eumeter.eustudio.Scale.KNOWN}), a line of notes drawn in the grid keeps to it.") {
                StudioField(s, p.key ?: "", "Key", 104.dp) { v -> s.edit { it.copy(key = v.trim().ifEmpty { null }) } }
            }
            Gap(10.dp)
            Box(Modifier.weight(1f)) { SelectionContainer {
                Text(Describe.barBeat(p, Math.floor(s.beat * 4) / 4).replaceFirstChar { it.uppercase() }, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            } }
            Worded(Icons.Outlined.FileDownload, if (s.exporting) "Exporting…" else "Export…", "Save the whole song as a sound file (WAV)", words, !s.exporting) { s.exportAsk() }
            var more by remember { mutableStateOf(false) }
            Box {
                IconAct(Icons.Outlined.MoreVert, "More") { more = true }
                DropdownMenu(more, { more = false }) {
                    EuMenuItem({ Text("Open or start another song…") }, { more = false; s.close() })
                    EuMenuItem({ Text("Rename the song…") }, { more = false; naming = true })
                    if (p.loop != null) EuMenuItem({ Text("Loop the whole song") }, { more = false; s.setLoop(null); s.line = "Looping the whole song" })
                    EuMenuItem({ Text("Work with a helper…") }, { more = false; onHelper() })
                }
            }
            Gear(onSettings)
        }
    }
    if (naming) {
        DisposableEffect(Unit) { s.typing = true; onDispose { s.typing = false } }
        RenameDialog(p.name, { naming = false }) { n -> s.edit { it.copy(name = n) } }
    }
}

/** The one quiet line: what last happened, most usefully what changed on disk. Selectable, like all that is information. */
@Composable
private fun QuietLine(s: Studio) {
    Row(Modifier.fillMaxWidth().height(28.dp).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        SelectionContainer(Modifier.weight(1f)) {
            Text(if (s.offer != null) "" else s.audio.trouble?.takeIf { s.line.isEmpty() } ?: s.line, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                color = if (s.problems.isNotEmpty() && s.line.contains("problem")) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
        }
        // a helper (or another program) wrote in the files: Undo leaves that alone, so its way back is here, where it is said
        if (s.canPutBackOutside && s.line.startsWith("Changed on disk")) TextButton({ s.putBackOutside() }, modifier = Modifier.height(26.dp), contentPadding = PaddingValues(horizontal = 10.dp)) { EuLabel("Put it back") }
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
                Text("This song is a folder of plain files. A helper such as Claude Code, opened in that folder, can read and change it, and this window follows every change as it is saved.",
                    style = MaterialTheme.typography.bodyMedium)
            }
            Copyable("The song's folder", dir.absolutePath)
            Copyable("How the files are written", File(dir, ProjectFiles.FORMAT_DOC).absolutePath)
            SelectionContainer {
                Text("Whatever a helper writes is ordinary notes, sounds and placements: open them here and change anything. Undo takes back only what you did; a change made by a helper has \"Put it back\" beside it at the foot of the window.",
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
    var along by remember { mutableStateOf(false) }
    Row(modifier.verticalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(32.dp)) {
        Column(Modifier.widthIn(max = 520.dp).weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("With the microphone", style = MaterialTheme.typography.titleSmall)
            val take = s.lastTake
            if (take == null && !s.recording) SelectionContainer { Text("Hum a tune and it becomes notes. Tap on the table and it becomes a rhythm. Or sing, and keep your voice as it is.", style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant) }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                if (!s.recording) FilledTonalButton({ if (along) s.recordAlong() else s.record() }) {
                    Icon(Icons.Outlined.FiberManualRecord, null, Modifier.size(18.dp), tint = colors.error); Gap(6.dp); EuLabel(if (take == null) "Record" else "Record another")
                } else {
                    FilledTonalButton({ s.stopRecording() }) { Icon(Icons.Outlined.Stop, null, Modifier.size(18.dp), tint = colors.error); Gap(6.dp); EuLabel("Stop") }
                    // how loud it is hearing
                    Box(Modifier.width(160.dp).height(8.dp).clip(RoundedCornerShape(4.dp)).background(colors.surfaceContainerHigh)) {
                        Box(Modifier.fillMaxHeight().width((160 * Math.sqrt(level.toDouble()).coerceIn(0.0, 1.0)).dp).background(if (level > 0.95f) colors.error else colors.primary))
                    }
                    Text("${num(seconds)} s", style = MaterialTheme.typography.bodyMedium)
                }
            }
            // along with the piece: the take can then be laid on the timeline where it was sung
            if (!s.recording) EuSwitchRow("Play the song while I record", along, { along = it }, about = if (along) "From where the song stands. Use headphones: the microphone hears whatever the speakers play" else null)
            if (take != null && !s.recording) { HorizontalDivider(); TakeChoices(s, take) }
            TappedTempo(s)
        }
        Column(Modifier.widthIn(max = 520.dp).weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("On the keys", style = MaterialTheme.typography.titleSmall)
            SelectionContainer {
                Text("The computer's keys play the chosen track: A S D F G H J K are the white keys from ${Pitch.name(s.octave * 12 + 12)}, W E T Y U the black ones; Z and X go down and up an octave.",
                    style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                val names = s.midiNames
                SelectionContainer(Modifier.weight(1f, fill = false)) {
                    Text(when { names == null -> "Looking for MIDI devices…"; names.isEmpty() -> "No MIDI keyboard is connected."; else -> "MIDI: " + names.joinToString(", ") },
                        style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
                }
                TextButton({ s.lookForMidi() }) { EuLabel("Look again") }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                FilledTonalButton({ s.recordKeys() }, enabled = s.pattern != null || s.keysRecording,
                    colors = androidx.compose.material3.ButtonDefaults.filledTonalButtonColors(containerColor = if (s.keysRecording) colors.error else colors.secondaryContainer)) {
                    EuLabel(if (s.keysRecording) "Stop recording" else "Record the keys", color = if (s.keysRecording) colors.onError else colors.onSecondaryContainer)
                }
                Gap(10.dp)
                Text(when {
                    s.keysRecording -> "Recording into ${s.pattern?.name}. Play."
                    s.pattern == null -> "Choose a block to record into."
                    else -> "Plays the song from ${s.pattern?.name} and records what you play into it."
                }, style = MaterialTheme.typography.bodyMedium, color = if (s.keysRecording) colors.error else colors.onSurface)
            }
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
        listOf("zenity", "--file-selection", "--directory", "--title=Open a song's folder", "--filename=${start.absolutePath}/"),
        listOf("kdialog", "--getexistingdirectory", start.absolutePath, "--title", "Open a song's folder"),
    ),
    swing = {
        val ch = javax.swing.JFileChooser(start).apply { dialogTitle = "Open a song's folder"; fileSelectionMode = javax.swing.JFileChooser.DIRECTORIES_ONLY }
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
