package com.eumeter.eustudio.phone

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Redo
import androidx.compose.material.icons.automirrored.outlined.Undo
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.GridOn
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Repeat
import androidx.compose.material.icons.outlined.SkipPrevious
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.ViewTimeline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.eumeter.eustudio.Describe
import com.eumeter.eustudio.Grooves
import com.eumeter.eustudio.Library
import com.eumeter.eustudio.Project
import com.eumeter.eustudio.Shelved
import com.eumeter.eustudio.studio.ChoiceRow
import com.eumeter.eustudio.studio.FeelChoice
import com.eumeter.eustudio.studio.Studio
import com.eumeter.eustudio.studio.TappedTempo
import com.eumeter.eustudio.studio.UndoChip
import com.eumeter.eustudio.studio.lookGroup
import com.eumeter.eustudio.studio.midiGroup
import com.eumeter.look.EuChipHost
import com.eumeter.look.EuChips
import com.eumeter.look.EuClock
import com.eumeter.look.EuConfirm
import com.eumeter.look.EuFitLabel
import com.eumeter.look.EuGearMenu
import com.eumeter.look.EuIcons
import com.eumeter.look.EuLabel
import com.eumeter.look.EuMenuItem
import com.eumeter.look.EuOutlinedTextField
import com.eumeter.look.EuSection
import com.eumeter.look.EuSetting
import com.eumeter.look.EuSettingAnchor
import com.eumeter.look.EuSettingsGroup
import com.eumeter.look.EuSettingsPages
import com.eumeter.look.EuTheme
import com.eumeter.look.EuThemeChoice
import com.eumeter.look.EuTopBar
import com.eumeter.look.rememberEuSettingsState

/**
 * EUSTUDIO'S SCREENS ON THE PHONE. Two places: the SHELF (the pieces kept on
 * this phone) and the DESK (one piece open), and the settings behind the gear.
 *
 * THE DESK IS WALKED FROM LEFT TO RIGHT BY SOMEONE MAKING A FIRST SONG
 * (Jim, 2026-12-20: "imagine being a naive user and wanting to put a track
 * together"), its five places in the bar at the foot:
 *
 *   Song     every track and what it plays when; a track is added here (Song.kt)
 *   Record   play keys or pads, tap, or the microphone (Record.kt)
 *   Notes    the chosen block's notes in a grid made for fingers (Roll.kt)
 *   Sound    how the chosen track sounds: a wave drawn, drums shaped (Sound.kt)
 *   Mix      how loud each track is, and where (Mix.kt)
 *
 * Above that bar, on every place and always the same: Start, Play/Stop, Loop,
 * Undo, Redo. In the top bar: the piece's name (what is done to the
 * piece as a whole), Share, and the gear.
 *
 * The studio underneath (studio/Studio.kt) is the computer's own, so a piece
 * made here is the same folder of files a computer opens.
 */
@Composable
fun StudioApp(s: Studio, act: PhoneDoor) {
    // once a frame: where the transport is
    LaunchedEffect(Unit) { while (true) { withFrameNanos { }; s.tick() } }
    var ready by remember { mutableStateOf(false) }
    var settings by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) { if (s.project == null) { Library.clearAside(act.home); s.lastFolder()?.let { s.open(it) } }; ready = true }
    if (!ready) return
    Box(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
        val open = s.project != null
        // the settings lie over the place they were opened from, which is as it was when they close
        Box(if (settings) Modifier.clearAndSetSemantics { } else Modifier) { com.eumeter.look.EuPageArrive(open, if (open) 1 else 0) { if (open) Desk(s, act) { settings = true } else Shelf(s, act) { settings = true } } }
        if (settings) androidx.compose.material3.Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) { SettingsPage(s, act) { settings = false } }
    }
}

/** The gear, last in every bar: the theme at hand, and all settings behind it. */
@Composable
private fun Gear(onOpen: () -> Unit) = EuGearMenu(onOpenSettings = onOpen) {
    Choice("Theme", EuThemeChoice.entries.map { it.label("phone") }, EuThemeChoice.entries.indexOf(EuTheme.choice)) { EuTheme.set(EuThemeChoice.entries[it]) }
}

@Composable
private fun SettingsPage(s: Studio, act: PhoneDoor, onClose: () -> Unit) {
    val state = rememberEuSettingsState()
    OnBack { if (!state.back()) onClose() }
    // asked again whenever the page is drawn after Android's own question, or after a visit to the phone's settings
    var allowed by remember { mutableStateOf(act.micAllowed) }
    LaunchedEffect(Unit) { while (true) { allowed = act.micAllowed; kotlinx.coroutines.delay(700) } }
    EuSettingsPages(listOf(
        lookGroup("phone"),
        EuSettingsGroup("mic", "Microphone", if (allowed) "Allowed. It listens only while you record" else "Not allowed. Everything else works without it", Icons.Outlined.Mic,
            listOf(EuSetting("The microphone", "record hum sing permission allow"))) {
            EuSettingAnchor("The microphone") {
                EuSection(if (allowed) "eustudio may use the microphone" else "eustudio may not use the microphone",
                    "It listens only between your press on Record and your press on Stop, to turn what you hum or tap into notes or to keep it as a sound. Nothing leaves the phone: eustudio has no internet.")
                Spacer(Modifier.height(8.dp))
                if (allowed || act.micRefusedForGood) FilledTonalButton({ act.openAppSettings() }) { EuLabel("Open the phone's settings") }
                else FilledTonalButton({ act.askMic { allowed = it } }) { EuLabel("Allow it") }
            }
        },
        midiGroup(s, "A keyboard or pads on the phone's USB socket play the chosen track, like the keys on the Record page."),
        EuSettingsGroup("pieces", "Your songs", "Where they are, and how to keep a copy", Icons.Outlined.Folder, listOf(EuSetting("Where they are kept", "files backup copy zip computer folder"))) {
            EuSettingAnchor("Where they are kept") {
                SelectionContainer {
                    EuSection("Where they are kept", "In eustudio's own files on this phone. They go when the app is removed. To keep a copy, or open a song on a computer, use Share in the song, then \"Save the song's files\".")
                }
            }
        },
    ), state, onBack = onClose)
}

// ── the shelf ────────────────────────────────────────────────────────────

@Composable
private fun Shelf(s: Studio, act: PhoneDoor, onSettings: () -> Unit) {
    var list by remember { mutableStateOf(Library.list(act.home)) }
    val chips = remember { EuChips() }
    var naming by rememberSaveable { mutableStateOf(false) }
    var deleting by remember { mutableStateOf<Shelved?>(null) }
    fun refresh() { list = Library.list(act.home) }
    if (naming) { NewPiece(s, act, list.size + 1) { naming = false }; return }
    val bringIn = { act.importProject { dir, why -> if (dir != null) { refresh(); s.open(dir) } else chips.say(why) } }

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            EuTopBar("eustudio", onBack = null) { Gear(onSettings) }
            if (list.isEmpty()) Empty(Modifier.weight(1f), "Make a song from nothing",
                "Start with a beat, hum a tune over it, play it on keys or write it down. No instrument and no lessons needed.", "Start your first song") { naming = true }
            else {
                LazyColumn(Modifier.weight(1f).fillMaxWidth()) {
                    items(list, key = { it.folder.path }) { item ->
                        var menu by remember { mutableStateOf(false) }
                        Row(Modifier.fillMaxWidth().clickable { s.open(item.folder); if (s.project == null) chips.say(s.line) }.padding(start = 16.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(item.name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                val time = remember(item.changed) { java.text.SimpleDateFormat("HH:mm", java.util.Locale.getDefault()).format(java.util.Date(item.changed)) }
                                Text("Changed " + EuClock.fullDate(item.changed, time), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Box {
                                IconButton(onClick = { menu = true }) { Icon(Icons.Outlined.MoreVert, "More for ${item.name}") }
                                DropdownMenu(menu, { menu = false }) {
                                    EuMenuItem({ Text("Save as a file…") }, { menu = false; act.exportProject(item.folder) { chips.say(it) } })
                                    HorizontalDivider()
                                    EuMenuItem({ Text("Delete…", color = MaterialTheme.colorScheme.error) }, { menu = false; deleting = item })
                                }
                            }
                        }
                        HorizontalDivider()
                    }
                }
            }
            Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) { TextButton(onClick = bringIn) { EuLabel("Bring one in…") } }
                if (list.isNotEmpty()) FilledTonalButton(onClick = { naming = true }) { EuLabel("New song") }
            }
        }
        EuChipHost(chips, Modifier.align(Alignment.BottomCenter).padding(start = 16.dp, end = 16.dp, bottom = 84.dp))
    }

    deleting?.let { item ->
        EuConfirm(
            title = "Delete ${item.name}?", confirm = "Delete", destructive = true,
            text = "The song and its recordings go from this phone. Save it as a file first if you may want it back later.",
            onConfirm = {
                deleting = null
                val aside = Library.putAside(item.folder)
                if (aside == null) chips.say("${item.name} could not be deleted")
                else chips.offer("${item.name} deleted") { if (Library.bringBack(aside) == null) chips.say("${item.name} could not be brought back"); refresh() }
                refresh()
            },
            onDismiss = { deleting = null },
        )
    }
}

/** A new song: each way to start is heard by its speaker and begun by a tap. Nothing else has to be decided first. */
@Composable
private fun NewPiece(s: Studio, act: PhoneDoor, number: Int, onClose: () -> Unit) {
    var name by rememberSaveable { mutableStateOf("Song $number") }
    fun leave() { s.stopHearing(); onClose() }
    OnBack { leave() }
    fun start(f: Grooves.Feel?) {
        val n = name.trim().ifEmpty { "Song" }
        val dir = Library.folderFor(act.home, n)
        s.stopHearing()
        if (f != null) s.createFrom(dir, n, f) else s.create(dir, n)
    }
    Column(Modifier.fillMaxSize()) {
        EuTopBar("New song", onBack = { leave() })
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            EuOutlinedTextField(name, { name = it }, singleLine = true, label = { Text("Name") }, modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(4.dp))
            Text("How should it feel?", style = MaterialTheme.typography.titleMedium)
            Text("Tap the speaker to hear one, and the name to start with it. You get drums, a bass and chords, and an empty tune for your own idea. All of it can be changed.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Grooves.FEELS.forEach { f -> FeelChoice(s, f) { start(f) } }
            ChoiceRow(null, "Start empty", "A melody and a drum kit with no notes yet", { start(null) })
            if (s.line.isNotEmpty()) SelectionContainer { Text(s.line, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
        }
    }
}

/** An empty page: what it is for, and the one button that begins it. */
@Composable
internal fun Empty(modifier: Modifier, title: String, about: String, button: String? = null, onClick: () -> Unit = {}) {
    // in the middle when it fits, scrolled when it does not (a sideways phone, large letters)
    BoxWithConstraints(modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).heightIn(min = maxHeight).padding(24.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
            Text(title, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
            Spacer(Modifier.height(8.dp))
            Text(about, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
            if (button != null) { Spacer(Modifier.height(16.dp)); FilledTonalButton(onClick) { EuFitLabel(button) } }
        }
    }
}

// ── the desk ─────────────────────────────────────────────────────────────

/** The desk's places, in the order a song is made. */
internal enum class Place(val label: String, val icon: ImageVector) {
    SONG("Song", Icons.Outlined.ViewTimeline), RECORD("Record", Icons.Outlined.Mic), NOTES("Notes", Icons.Outlined.GridOn),
    SOUND("Sound", Icons.Outlined.GraphicEq), MIX("Mix", Icons.Outlined.Tune)
}

@Composable
private fun Desk(s: Studio, act: PhoneDoor, onSettings: () -> Unit) {
    val p = s.project ?: return
    var place by rememberSaveable { mutableStateOf(Place.SONG) }
    var way by rememberSaveable { mutableStateOf(Way.KEYS) }
    var whole by remember { mutableStateOf(false) }
    var share by remember { mutableStateOf(false) }
    var details by remember { mutableStateOf(false) }
    // BACK GOES BACK (Jim, 2026-12-17: "back button always leaves the project instead of navigating"): the places in
    // the order they were visited; only from Song, with nothing behind it, does Back leave the piece
    val trail = remember { mutableStateListOf<Place>() }
    fun go(to: Place) { if (to != place) { trail.remove(to); trail.add(place); place = to; s.notesShown = to == Place.NOTES } }
    fun back() { when { trail.isNotEmpty() -> place = trail.removeAt(trail.lastIndex); place != Place.SONG -> place = Place.SONG; else -> act.closeProject() } }
    fun record(w: Way) { way = w; go(Place.RECORD) }
    OnBack { back() }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        // a phone lying on its side has little height: the bar at the foot gives some of its own
        val low = maxHeight < 480.dp
        // on its side there is width instead: playing and the places share one row, and the pages stand side by side
        val flat = low && maxWidth >= 600.dp
        Column(Modifier.fillMaxSize()) {
            Box {
                EuTopBar(p.name.ifBlank { s.folder?.name ?: "Song" }, onBack = { back() }, onTitle = { whole = true }) {
                    Box {
                        IconButton(onClick = { share = true }) { Icon(EuIcons.Share, "Share or save") }
                        DropdownMenu(share, { share = false }) {
                            EuMenuItem({ Text("Share the sound…") }, { share = false; act.shareWav() }, enabled = !s.exporting)
                            EuMenuItem({ Text("Save the sound as a file…") }, { share = false; act.exportWav() }, enabled = !s.exporting)
                            HorizontalDivider()
                            EuMenuItem({ Text("Save the song's files (zip)…") }, { share = false; s.folder?.let { f -> act.exportProject(f) { s.line = it } } })
                        }
                    }
                    Gear(onSettings)
                }
                DropdownMenu(whole, { whole = false }) {
                    EuMenuItem({ Text("Name, speed and key…") }, { whole = false; details = true })
                    if (p.loop != null) EuMenuItem({ Text("Loop the whole song") }, { whole = false; s.setLoop(null); s.line = "Looping the whole song" })
                    EuMenuItem({ Text("Close this song") }, { whole = false; act.closeProject() })
                }
            }
            Box(Modifier.weight(1f).fillMaxWidth()) {
                com.eumeter.look.EuPageArrive(place, place.ordinal) { when (place) {
                    Place.SONG -> SongPage(s, p, low, flat, ::go, ::record)
                    Place.RECORD -> RecordPage(s, act, flat, way, { way = it }, { go(Place.NOTES) })
                    Place.NOTES -> NotesPage(s, flat) { go(Place.SONG) }
                    Place.SOUND -> SoundPage(s)
                    Place.MIX -> MixPage(s, p)
                } }
            }
            Said(s)
            HorizontalDivider()
            val places = @Composable { m: Modifier -> NavigationBar(m, windowInsets = androidx.compose.foundation.layout.WindowInsets(0)) {
                for (t in Place.entries) NavigationBarItem(
                    selected = place == t, onClick = { go(t) },
                    icon = { Icon(t.icon, contentDescription = if (low) t.label else null) },
                    label = if (low) null else ({ EuFitLabel(t.label, Modifier.padding(horizontal = 2.dp)) }),
                )
            } }
            if (flat) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Transport(s, p, Modifier.weight(1f)) { details = true }
                places(Modifier.weight(1f).height(56.dp))
            } else {
                Transport(s, p) { details = true }
                places(if (low) Modifier.height(56.dp) else Modifier)
            }
        }
    }
    if (details) PieceSettings(s, p) { details = false }
}

/** One button of a fixed row: an icon over its word, drawn smaller rather than cut off when the letters are large. */
@Composable
internal fun WordButton(icon: ImageVector, word: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, tint: Color = MaterialTheme.colorScheme.onSurface, main: Boolean = false, says: String = word) {
    val c = if (main) MaterialTheme.colorScheme.onSecondaryContainer else tint
    androidx.compose.material3.Surface(onClick = onClick, enabled = enabled, modifier = modifier.heightIn(min = 52.dp), shape = androidx.compose.foundation.shape.RoundedCornerShape(12.dp),
        color = if (main) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent, contentColor = if (enabled) c else c.copy(alpha = 0.38f)) {
        Column(Modifier.padding(horizontal = 2.dp, vertical = 4.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            Icon(icon, if (says != word) says else null)
            androidx.compose.material3.ProvideTextStyle(MaterialTheme.typography.labelSmall) { EuFitLabel(word) }
        }
    }
}

/** ALWAYS HERE, ALWAYS THE SAME: back to the start, Play or Stop, going round, where the piece is, Undo, Redo. */
@Composable
private fun Transport(s: Studio, p: Project, modifier: Modifier = Modifier, onDetails: () -> Unit) {
    val accent = MaterialTheme.colorScheme.primary
    val quiet = MaterialTheme.colorScheme.onSurfaceVariant
    Row(modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        WordButton(Icons.Outlined.SkipPrevious, "Start", { s.seek(0.0) }, Modifier.weight(1f), says = "Back to the start")
        WordButton(if (s.playing) Icons.Outlined.Stop else Icons.Outlined.PlayArrow, if (s.playing) "Stop" else "Play", { s.togglePlay() }, Modifier.weight(1.2f), main = true)
        WordButton(Icons.Outlined.Repeat, "Loop", { s.toggleLoop() }, Modifier.weight(1f), tint = if (s.looping) accent else quiet, says = if (s.looping) "Loop: on" else "Loop: off")
        Column(Modifier.weight(1.3f).clickable(onClickLabel = "Name, speed and key", onClick = onDetails).padding(vertical = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            androidx.compose.material3.ProvideTextStyle(MaterialTheme.typography.bodyMedium) { EuFitLabel(Describe.barBeat(p, Math.floor(s.beat + 1e-6)).substringBefore(',').replaceFirstChar { it.uppercase() }) }
            androidx.compose.material3.ProvideTextStyle(MaterialTheme.typography.labelSmall.copy(color = quiet)) { EuFitLabel("${Math.round(p.tempo)} bpm") }
        }
        WordButton(Icons.AutoMirrored.Outlined.Undo, "Undo", { s.undo() }, Modifier.weight(1f), enabled = s.canUndo)
        WordButton(Icons.AutoMirrored.Outlined.Redo, "Redo", { s.redo() }, Modifier.weight(1f), enabled = s.canRedo)
    }
}

/** The one quiet line: what just happened or why there is no sound. It goes by itself; what offers Undo is the chip instead. */
@Composable
private fun Said(s: Studio) {
    val text = if (s.offer != null) "" else s.line
    LaunchedEffect(text, s.keysRecording) { if (text.isNotEmpty() && !s.keysRecording) { kotlinx.coroutines.delay(9_000); if (s.line == text) s.line = "" } }
    // what was taken out, in the line's place: over the page it would lie on the buttons just used
    if (s.offer != null) Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), contentAlignment = Alignment.Center) { UndoChip(s) }
    if (text.isEmpty() && s.tappedTempo == null) return
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
        if (text.isNotEmpty()) SelectionContainer { Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 4, overflow = TextOverflow.Ellipsis) }
        TappedTempo(s)
        if (s.canPutBackOutside && s.line.startsWith("Changed on disk")) TextButton({ s.putBackOutside() }) { EuLabel("Put back what changed in the files") }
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
        title = { Text("This song") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                EuOutlinedTextField(name, { name = it }, singleLine = true, label = { Text("Name") })
                EuOutlinedTextField(tempo, { tempo = it.filter(Char::isDigit).take(3) }, singleLine = true, label = { Text("Speed, beats a minute") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                EuOutlinedTextField(beats, { beats = it.filter(Char::isDigit).take(2) }, singleLine = true, label = { Text("Beats in a bar") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                EuOutlinedTextField(key, { key = it }, singleLine = true, label = { Text("Key") }, placeholder = { Text("A minor") })
                Text("The key is the family of notes that sound right together. The note grid shows them, and ready-made parts are made in it.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        confirmButton = { FilledTonalButton(onClick = {
            // a tempo finer than a whole number (from a tap, or a helper) stays when its figure was not touched
            val t = if (tempo == Math.round(p.tempo).toString()) p.tempo else tempo.toIntOrNull()?.coerceIn(20, 400)?.toDouble() ?: p.tempo
            val b = beats.toIntOrNull()?.coerceIn(1, 32) ?: p.beatsPerBar
            s.edit { it.copy(name = name.trim(), tempo = t, beatsPerBar = b, key = key.trim().ifEmpty { null }) }
            done()
        }) { EuLabel("Done") } },
        dismissButton = { TextButton(onClick = done) { EuLabel("Cancel") } },
    )
}

internal fun kindOf(i: com.eumeter.eustudio.Instrument): String = when (i) {
    is com.eumeter.eustudio.WaveInstrument -> "Drawn sound"
    is com.eumeter.eustudio.SamplerInstrument -> "Recording played at pitch"
    is com.eumeter.eustudio.DrumInstrument -> "Drum kit"
}

internal fun r2(d: Double): Double = Math.round(d * 100.0) / 100.0
internal fun r3(d: Double): Double = Math.round(d * 1000.0) / 1000.0
