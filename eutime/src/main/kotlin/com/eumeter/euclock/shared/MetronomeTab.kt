package com.eumeter.euclock

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.eumeter.euclock.core.Beat
import com.eumeter.euclock.core.MetronomeState
import com.eumeter.look.EuLabel
import kotlinx.coroutines.flow.StateFlow

/**
 * THE METRONOME, as its page sees it. The phone's plays from a foreground
 * service (it ticks on with the screen off; its notification has Stop); the
 * desktop's plays through the computer's sound output. Both write the ticks
 * of core [com.eumeter.euclock.core.TickStream] into the sound stream.
 */
interface Metronome {
    val state: StateFlow<MetronomeState>
    fun start()
    fun stop()
    /** The time between ticks, in microseconds ([Beat]); takes effect at once while it runs. */
    fun setInterval(micros: Long)
    /** 0..1, beside whatever else is sounding. */
    fun setVolume(volume: Float)
    /** Whether this device can ask other sound to go quieter while it ticks (the phone can). */
    val canQuieten: Boolean get() = false
    fun setQuieten(on: Boolean) {}
    /** What a tick sounds like; from the next tick while it runs. */
    fun setSound(sound: com.eumeter.euclock.core.TickSound) {}
}

/**
 * METRONOME (Jim, 2026-11-23): ticks at an interval set freely — beats a
 * minute, or plain seconds between ticks for slow ones (every 5 s, every
 * minute); the two fields are the same interval said two ways. It plays over
 * other sound without pausing or quietening it, at its own volume. Temporary
 * by nature: nothing is recorded, and it puts no tile anywhere.
 */
@Composable
fun ColumnScope.MetronomeTab(metronome: Metronome, onStarted: () -> Unit = {}) {
    val c = MaterialTheme.colorScheme
    val s by metronome.state.collectAsState()
    var bpm by remember { mutableStateOf(Beat.bpmText(s.micros)) }
    var secs by remember { mutableStateOf(Beat.secondsText(s.micros)) }
    fun take(micros: Long, fromBpm: Boolean? = null) {
        metronome.setInterval(micros)
        // the field being typed in keeps what was typed; the other says the same interval its way
        if (fromBpm != true) bpm = Beat.bpmText(micros)
        if (fromBpm != false) secs = Beat.secondsText(micros)
    }
    val (big, small) = Beat.readout(s.micros)
    Column(Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()).padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Text(big, style = TabularFigures, fontSize = 64.sp, fontWeight = FontWeight.Light, maxLines = 1, softWrap = false,
            color = if (s.running) c.onSurface else c.onSurfaceVariant)
        Text(small, style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
        Spacer(Modifier.height(16.dp))
        FilledTonalButton(onClick = { if (s.running) metronome.stop() else { metronome.start(); onStarted() } },
            contentPadding = PaddingValues(horizontal = 28.dp, vertical = 12.dp)) {
            EuLabel(if (s.running) "Stop" else "Start", style = MaterialTheme.typography.titleMedium)
        }
        s.problem?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = c.error, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 8.dp)) }
        Spacer(Modifier.height(24.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { take(Beat.step(s.micros, -1)) }) { Icon(Icons.Outlined.Remove, contentDescription = "One beat a minute slower") }
            com.eumeter.look.EuOutlinedTextField(bpm, { t -> bpm = t; Beat.parseBpm(t)?.let { take(it, fromBpm = true) } }, singleLine = true,
                label = { Text("Beats a minute") }, isError = Beat.parseBpm(bpm) == null,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.widthIn(max = 200.dp).weight(1f, fill = false))
            IconButton(onClick = { take(Beat.step(s.micros, 1)) }) { Icon(Icons.Outlined.Add, contentDescription = "One beat a minute faster") }
        }
        Spacer(Modifier.height(8.dp))
        com.eumeter.look.EuOutlinedTextField(secs, { t -> secs = t; Beat.parseSeconds(t)?.let { take(it, fromBpm = false) } }, singleLine = true,
            label = { Text("Seconds between ticks") }, isError = Beat.parseSeconds(secs) == null,
            supportingText = { Text("From 0.2 to an hour (3600, or 1:00:00)") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.widthIn(max = 200.dp))
        Spacer(Modifier.height(16.dp))
        Column(Modifier.widthIn(max = 360.dp)) {
            EuLabel("Volume", style = MaterialTheme.typography.labelLarge, color = c.onSurfaceVariant)
            Slider(value = s.volume, onValueChange = { metronome.setVolume(it) }, valueRange = 0f..1f)
            Text(if (s.quieten) "It plays over whatever else is sounding. Nothing is recorded."
                else "It plays over whatever else is sounding and leaves that as it is. Nothing is recorded.",
                style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
            // THE TICK'S SOUND (Jim, 2026-12-08): the name of the one chosen; pressed, the others. Choosing one while
            // it is stopped plays nothing: Start is one press away, and a running one changes at the next tick.
            Spacer(Modifier.height(12.dp))
            EuLabel("Sound", style = MaterialTheme.typography.labelLarge, color = c.onSurfaceVariant)
            androidx.compose.foundation.layout.Box {
                var open by remember { mutableStateOf(false) }
                androidx.compose.material3.TextButton(onClick = { open = true }) { EuLabel(s.sound.label) }
                androidx.compose.material3.DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                    for (t in com.eumeter.euclock.core.TickSound.entries) {
                        androidx.compose.material3.DropdownMenuItem(
                            text = { Text(t.label, fontWeight = if (t == s.sound) FontWeight.SemiBold else FontWeight.Normal) },
                            onClick = { open = false; metronome.setSound(t) })
                    }
                }
            }
            if (metronome.canQuieten) {
                Spacer(Modifier.height(8.dp))
                com.eumeter.look.EuSwitchRow("Lower other sound while it ticks", s.quieten, { metronome.setQuieten(it) },
                    about = "Music and videos are asked to go quieter while the metronome runs, and come back when it stops. Some apps pause instead.")
            }
        }
    }
}
