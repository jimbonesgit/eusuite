package com.eumeter.eustudio.studio

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.outlined.ArrowDropDown
import androidx.compose.material.icons.outlined.AudioFile
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.GridOn
import androidx.compose.material.icons.outlined.LinearScale
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.Piano
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import com.eumeter.eustudio.Grooves
import com.eumeter.look.EuChip
import com.eumeter.look.EuIcons
import com.eumeter.look.EuLabel
import com.eumeter.look.EuMenuItem
import com.eumeter.look.EuSection
import com.eumeter.look.EuSetting
import com.eumeter.look.EuSettingAnchor
import com.eumeter.look.EuSettingsGroup
import com.eumeter.look.EuThemeRow
import com.eumeter.look.EuTones
import com.eumeter.look.EuTonesRow

/**
 * THE PARTS OF THE SCREENS THE PHONE AND THE COMPUTER SHARE: what is asked
 * and said the same way on both (adding a track, what a take can become, the
 * way back from a delete, "Hear it", the settings). Each one's screens are
 * its own.
 */

/** What was just taken out, with Undo: the family's chip, until it is pressed, swiped away, another act is done, or a little time has gone. */
@Composable
fun UndoChip(s: Studio, modifier: Modifier = Modifier) {
    val o = s.offer ?: return
    LaunchedEffect(o) { kotlinx.coroutines.delay(8_000); if (s.offer === o) s.offerSeen() }
    Box(modifier) { EuChip(text = o.said, onDismiss = { s.offerSeen() }, action = "Undo", onAction = { s.undo() }) }
}

/** "Hear it": the sound by itself, and Stop while it sounds. [key] tells one such button from another. */
@Composable
fun HearIt(s: Studio, modifier: Modifier = Modifier, key: String = Studio.HEAR, pitch: Int? = null, label: String = "Hear it") {
    val on = s.hearing == key
    FilledTonalButton(onClick = { s.hear(key, pitch) }, modifier = modifier, contentPadding = PaddingValues(start = 14.dp, end = 18.dp)) {
        Icon(if (on) Icons.Outlined.Stop else Icons.Outlined.PlayArrow, null, Modifier.size(18.dp))
        Spacer(Modifier.width(6.dp))
        EuLabel(if (on) "Stop" else label)
    }
}

/** One of several, as a field that shows the one chosen and opens the others: in place of a row of chips to scroll along. */
@Composable
fun <T> Pick(shown: String, options: List<Pair<T, String>>, modifier: Modifier = Modifier, chosen: T? = null, icon: ImageVector? = null, what: String? = null,
             more: (@Composable (close: () -> Unit) -> Unit)? = null, onPick: (T) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box(modifier) {
        OutlinedButton(onClick = { open = true }, contentPadding = PaddingValues(start = 12.dp, end = 6.dp)) {
            if (icon != null) { Icon(icon, what, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant); Spacer(Modifier.width(6.dp)) }
            EuLabel(shown, Modifier.weight(1f, fill = false), color = MaterialTheme.colorScheme.onSurface)
            Icon(Icons.Outlined.ArrowDropDown, if (icon == null) what else null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        DropdownMenu(open, { open = false }) {
            for ((value, name) in options) EuMenuItem({ Text(name, color = if (value == chosen) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface) }, { open = false; onPick(value) })
            if (more != null) { if (options.isNotEmpty()) HorizontalDivider(); more { open = false } }
        }
    }
}

/** A choice with a sentence under it: an icon, what it is called, what it gives. [hear]: a key of its own "Hear it" at the end. */
@Composable
fun ChoiceRow(icon: ImageVector?, name: String, about: String, onClick: () -> Unit, chosen: Boolean = false, enabled: Boolean = true, end: (@Composable () -> Unit)? = null) {
    val c = MaterialTheme.colorScheme
    val faint = if (enabled) 1f else 0.38f
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(if (chosen) c.secondaryContainer else c.surfaceContainer)
        .clickable(enabled = enabled, onClick = onClick).padding(start = 12.dp, end = if (end == null) 12.dp else 4.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        if (icon != null) { Icon(icon, null, Modifier.size(22.dp), tint = c.primary.copy(alpha = faint)); Spacer(Modifier.width(12.dp)) }
        Column(Modifier.weight(1f)) {
            Text(name, style = MaterialTheme.typography.bodyLarge, color = (if (chosen) c.onSecondaryContainer else c.onSurface).copy(alpha = faint))
            Text(about, style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant.copy(alpha = faint))
        }
        end?.invoke()
    }
}

/** A feel to choose, with its first bars to hear before choosing. */
@Composable
fun FeelChoice(s: Studio, f: Grooves.Feel, chosen: Boolean = false, onClick: () -> Unit) = ChoiceRow(null, f.name, f.about, onClick, chosen) {
    val on = s.hearing == "feel:${f.id}"
    IconButton(onClick = { s.hearFeel(f) }) { Icon(if (on) Icons.Outlined.Stop else Icons.AutoMirrored.Outlined.VolumeUp, if (on) "Stop" else "Hear ${f.name}", tint = MaterialTheme.colorScheme.primary) }
}

/** Where the person goes after a track was added: its sound to draw, the microphone, or where they were. */
enum class After { STAY, SOUND, MICROPHONE }

/**
 * ADD A TRACK: the one place where anything new comes into a piece, in the
 * words of what a song is made of. A beat, a bass and chords come ready-made
 * in a feel (heard first), in the piece's key, or empty to be filled.
 */
@Composable
fun AddTrack(s: Studio, here: String, onClose: () -> Unit, then: (After) -> Unit) {
    val p = s.project ?: return
    var part by remember { mutableStateOf<Grooves.Part?>(null) }
    fun done(a: After = After.STAY) { s.stopHearing(); onClose(); then(a) }
    val chosen = part
    AlertDialog(
        onDismissRequest = { s.stopHearing(); onClose() },
        title = { Text(when (chosen) { null -> "Add a track"; Grooves.Part.BEAT -> "Which beat?"; Grooves.Part.BASS -> "Which bass?"; else -> "Which chords?" }) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (chosen == null) {
                    ChoiceRow(Icons.Outlined.GridOn, "A beat", "Drums: ready-made, or your own", { part = Grooves.Part.BEAT })
                    ChoiceRow(Icons.Outlined.LinearScale, "A bass", "The low line under everything", { part = Grooves.Part.BASS })
                    ChoiceRow(Icons.Outlined.Piano, "Chords", "Several notes together, to fill it out", { part = Grooves.Part.CHORDS })
                    ChoiceRow(Icons.Outlined.MusicNote, "A tune", "An empty block for your idea: hum it, play it or write it", { s.addPart(Grooves.Part.TUNE, null); done() })
                    ChoiceRow(Icons.Outlined.GraphicEq, "A sound you draw", "Draw a wave and play it at any pitch", { s.addWaveTrack(); done(After.SOUND) })
                    ChoiceRow(Icons.Outlined.Mic, "Your voice, or an instrument", "Recorded with the microphone and kept as it is", { s.addAudioTrack(); done(After.MICROPHONE) })
                    ChoiceRow(Icons.Outlined.AudioFile, "A sound file", "A WAV file from $here, where the song stands now", { done(); s.importAsk() })
                } else {
                    val first = Grooves.goesWith(p)
                    for (f in Grooves.offered(p, chosen)) {
                        if (f == first && chosen != Grooves.Part.BEAT) Text("Goes with what you have", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                        FeelChoice(s, f) { s.addPart(chosen, f); done() }
                    }
                    ChoiceRow(null, "Empty, to fill yourself", if (chosen == Grooves.Part.BEAT) "Tap it, play it on pads, or write it in the grid" else "Hum it, play it or write it in the grid", { s.addPart(chosen, null); done() })
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            if (chosen != null) TextButton({ s.stopHearing(); part = null }) { EuLabel("Back") }
            TextButton({ s.stopHearing(); onClose() }) { EuLabel("Cancel") }
        },
    )
}

/** What a take can become: each with what it gives. All of it stays possible until the take is let go. */
@Composable
fun TakeChoices(s: Studio, take: FloatArray) {
    val track = s.track
    val plays = s.instrument != null
    val into = track?.name ?: "the chosen track"
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val secs = Math.round(take.size * 10.0 / s.engine.sampleRate) / 10.0
            SelectionContainer(Modifier.weight(1f)) { Text("Your take: $secs seconds", style = MaterialTheme.typography.titleSmall) }
            FilledTonalButton({ if (s.listening) s.stopListening() else s.listenToTake() }, contentPadding = PaddingValues(start = 14.dp, end = 18.dp)) {
                Icon(if (s.listening) Icons.Outlined.Stop else Icons.Outlined.PlayArrow, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp))
                EuLabel(if (s.listening) "Stop" else "Hear it")
            }
        }
        Text("What was it?", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        val need = if (plays) "" else " (choose a track that plays notes or drums first)"
        ChoiceRow(Icons.Outlined.MusicNote, "I hummed a tune", "Its notes, written into $into$need", { s.takeToNotes(take) }, enabled = plays)
        ChoiceRow(Icons.Outlined.GridOn, "I tapped a rhythm", "Its beats, written into $into$need", { s.takeToRhythm(take) }, enabled = plays)
        ChoiceRow(Icons.Outlined.Mic, "Keep it as it is", if (s.takeAt != null) "On the song where you recorded it" else "On the song, where it stands now", { s.takeToTimeline(take); s.dropTake() })
        ChoiceRow(Icons.Outlined.Piano, "Play it like an instrument", "A new track whose keys play this sound higher and lower", { s.keepTake(take); s.dropTake() })
        TextButton({ s.dropTake() }) { EuLabel("Let it go", color = MaterialTheme.colorScheme.error) }
    }
}

/** A new name for a block, a track or a sound. An empty one is not taken. */
@Composable
fun RenameDialog(was: String, onClose: () -> Unit, onName: (String) -> Unit) {
    var name by remember { mutableStateOf(was) }
    AlertDialog(
        onDismissRequest = onClose, title = { Text("Rename") },
        text = { com.eumeter.look.EuOutlinedTextField(name, { name = it }, singleLine = true, label = { Text("Name") }) },
        confirmButton = { FilledTonalButton({ onClose(); if (name.isNotBlank() && name != was) onName(name.trim()) }, enabled = name.isNotBlank()) { EuLabel("Rename") } },
        dismissButton = { TextButton(onClose) { EuLabel("Cancel") } },
    )
}

/** A tempo heard in taps, offered and not imposed. */
@Composable
fun TappedTempo(s: Studio) {
    val t = s.tappedTempo ?: return
    Row(verticalAlignment = Alignment.CenterVertically) {
        TextButton({ s.edit { it.copy(tempo = t) }; s.tappedTempo = null }, Modifier.weight(1f, fill = false)) { com.eumeter.look.EuFitLabel("Use the speed you tapped (${Math.round(t)})") }
        IconButton({ s.tappedTempo = null }) { Icon(EuIcons.Close, "Keep the speed as it is", Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
}

/** Settings both have: how it looks. */
fun lookGroup(device: String) = EuSettingsGroup("look", "Look", "Dark or light, and the tones", EuIcons.Settings,
    listOf(EuSetting("Theme", "dark light system colour appearance"), EuSetting(EuTones.LABEL, "tide colour"))) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        EuSettingAnchor("Theme") { EuThemeRow(device = device) }
        EuSettingAnchor(EuTones.LABEL) { EuTonesRow() }
    }
}

/** Settings both have: a MIDI keyboard. */
fun midiGroup(s: Studio, where: String) = EuSettingsGroup("midi", "MIDI keyboard", "Keys or pads plugged in", Icons.Outlined.Piano, listOf(EuSetting("Look again", "midi usb keyboard pads device"))) {
    EuSettingAnchor("Look again") {
        val names = s.midiNames
        EuSection(when { names == null -> "Not looked for yet"; names.isEmpty() -> "None is connected"; else -> names.joinToString(", ") }, where)
        Spacer(Modifier.height(8.dp))
        FilledTonalButton({ s.lookForMidi() }) { EuLabel("Look again") }
    }
}
