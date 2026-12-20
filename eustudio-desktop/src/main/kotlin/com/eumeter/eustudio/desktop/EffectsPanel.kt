package com.eumeter.eustudio.desktop

import androidx.compose.foundation.clickable
import androidx.compose.material3.HorizontalDivider
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.eumeter.eustudio.CompressorEffect
import com.eumeter.eustudio.DelayEffect
import com.eumeter.eustudio.Effect
import com.eumeter.eustudio.FilterEffect
import com.eumeter.eustudio.LimiterEffect
import com.eumeter.eustudio.ReverbEffect
import com.eumeter.eustudio.UnknownEffect
import com.eumeter.look.EuIcons
import com.eumeter.look.EuLabel
import com.eumeter.look.EuMenuItem
import com.eumeter.look.EuSwitch

/**
 * THE MIX: how loud each track is and where it stands, all of them one under
 * the other; then WHAT THE SOUND PASSES THROUGH on its way out, the chosen
 * track's effects on the left and the whole song's on the right, each list
 * run from the top down. Everything here is the project's own plain values
 * (`"effects"` in project.json, FORMAT.md): a helper may write them, and this
 * follows.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MixPanel(s: Studio, modifier: Modifier = Modifier) {
    val p = s.project ?: return
    val t = s.track
    val colors = MaterialTheme.colorScheme
    Column(modifier.verticalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (p.tracks.isEmpty()) { Text("When the song has tracks, here you set how loud each one is.", color = colors.onSurfaceVariant); return@Column }
        for (one in p.tracks) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(one.name, Modifier.width(150.dp).clickable(onClickLabel = "Choose ${one.name}") { s.selectTrack(one.id) }, style = MaterialTheme.typography.bodyMedium, maxLines = 1,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, color = if (one.id == s.trackId) colors.primary else colors.onSurface)
            Letter("M", "Mute ${one.name}", one.mute) { s.setTrack(one.copy(mute = !one.mute)) }
            Letter("S", "Solo: only the soloed tracks sound", one.solo) { s.setTrack(one.copy(solo = !one.solo)) }
            Knob("Level", one.gain, 0.0, 2.0, percent(one.gain), onChange = { s.setTrack(one.copy(gain = r2(it)), save = false) }, onDone = s::commit)
            Knob("Left, right", one.pan, -1.0, 1.0, panWord(one.pan), onChange = { s.setTrack(one.copy(pan = r2(it)), save = false) }, onDone = s::commit)
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("The whole song", Modifier.width(222.dp), style = MaterialTheme.typography.bodyMedium)
            Knob("Level", p.masterGain, 0.0, 2.0, percent(p.masterGain), onChange = { v -> s.edit(save = false) { it.copy(masterGain = r2(v)) } }, onDone = s::commit)
        }
        HorizontalDivider()
        FlowRow(horizontalArrangement = Arrangement.spacedBy(28.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            if (t != null) EffectList(
                title = "Effects on ${t.name}", about = "This track's sound goes through these, from the top down, before its level and pan.",
                list = t.effects, tempo = p.tempo,
                onChange = { list, save -> s.setTrack(t.copy(effects = list), save) }, onDone = s::commit,
            )
            EffectList(
                title = "Effects on the whole song", about = "Everything together goes through these, from the top down, before the whole song's level and the ceiling that nothing passes.",
                list = p.masterEffects, tempo = p.tempo,
                onChange = { list, save -> s.edit(save) { it.copy(masterEffects = list) } }, onDone = s::commit,
            )
        }
    }
}

private fun title(e: Effect): String = when (e) {
    is FilterEffect -> "Filter"
    is DelayEffect -> "Delay"
    is ReverbEffect -> "Reverb"
    is CompressorEffect -> "Compressor"
    is LimiterEffect -> "Limiter"
    is UnknownEffect -> e.kind.ifEmpty { "An effect" }
}

/** What each kind does, in a line: said where one is chosen. */
private fun says(type: String): String = when (type) {
    "filter" -> "keeps the low part of the sound, or the high"
    "delay" -> "echoes"
    "reverb" -> "a room around the sound"
    "compressor" -> "evens loud and quiet out"
    else -> "a ceiling nothing passes"
}

/** A level as a multiplier and, beside it, as the decibels a meter would show. */
private fun level(v: Double): String = "${num(v)} (${if (v <= 0.0) "silent" else "${Math.round(20 * Math.log10(v) * 10) / 10.0} dB"})"

/** Room for a value said in more words than a number and its unit ("0.25 (-12 dB)", "dotted 1/8 · 450 ms"). */
private val WORDS = 150.dp

private fun percent(v: Double): String = "${Math.round(v * 100)} %"

/** The lengths of an echo offered in beats, by the names musicians give them. */
private val BEATS = listOf(0.125 to "1/32", 0.25 to "1/16", 1.0 / 3 to "1/8 triplet", 0.375 to "dotted 1/16", 0.5 to "1/8", 2.0 / 3 to "1/4 triplet", 0.75 to "dotted 1/8", 1.0 to "1/4", 1.5 to "dotted 1/4", 2.0 to "1/2", 3.0 to "dotted 1/2", 4.0 to "whole")

/** One list of effects: its name, a way to add one, and each effect as a card with its own settings. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EffectList(
    title: String, about: String, list: List<Effect>, tempo: Double,
    onChange: (List<Effect>, save: Boolean) -> Unit, onDone: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    // as wide with nothing in it as with a card: the other list does not move when the first effect is added
    Column(Modifier.width(560.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.height(36.dp)) {
            com.eumeter.look.EuMouseTooltip(about) {
                SelectionContainer { Text(title, style = MaterialTheme.typography.titleSmall, color = colors.onSurfaceVariant, maxLines = 1) }
            }
            Gap(12.dp)
            var adding by remember { mutableStateOf(false) }
            Box {
                FilledTonalButton({ adding = true }, modifier = Modifier.height(30.dp), contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 12.dp)) { EuLabel("Add an effect") }
                DropdownMenu(adding, { adding = false }) {
                    for (type in Effect.TYPES) {
                        val made = Effect.fresh(type) ?: continue
                        EuMenuItem({ Text("${title(made)}: ${says(type)}") }, { adding = false; onChange(list + made, true) })
                    }
                }
            }
        }
        list.forEachIndexed { k, e ->
            fun set(n: Effect, save: Boolean = false) = onChange(list.toMutableList().also { it[k] = n }, save)
            Surface(color = colors.surface, shape = RoundedCornerShape(8.dp), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(start = 12.dp, end = 4.dp, top = 2.dp, bottom = 8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.height(36.dp)) {
                        if (e !is UnknownEffect) {
                            EuSwitch(e.on, { set(e.switched(it), true) })
                            Gap(10.dp)
                        }
                        SelectionContainer { Text(title(e), style = MaterialTheme.typography.titleSmall, color = if (e.on) colors.onSurface else colors.onSurfaceVariant) }
                        Spacer(Modifier.weight(1f))
                        // the order is the order the sound goes through them
                        IconAct(EuIcons.Previous, "Earlier: the sound reaches it sooner", enabled = k > 0, size = 28.dp) {
                            onChange(list.toMutableList().also { it.add(k - 1, it.removeAt(k)) }, true)
                        }
                        IconAct(EuIcons.Next, "Later", enabled = k < list.size - 1, size = 28.dp) {
                            onChange(list.toMutableList().also { it.add(k + 1, it.removeAt(k)) }, true)
                        }
                        IconAct(EuIcons.Delete, "Remove this ${title(e).lowercase()}", tint = colors.error, size = 28.dp) {
                            onChange(list.toMutableList().also { it.removeAt(k) }, true)
                        }
                    }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        when (e) {
                            is FilterEffect -> {
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically, modifier = Modifier.height(30.dp).fillMaxWidth()) {
                                    Text("Keeps", style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant, maxLines = 1, modifier = Modifier.width(80.dp))
                                    FilterChip(!e.high, { set(e.copy(high = false), true) }, { EuLabel("The low (low-pass)") })
                                    FilterChip(e.high, { set(e.copy(high = true), true) }, { EuLabel("The high (high-pass)") })
                                }
                                Knob("Cutoff", e.cutoff, 40.0, 16000.0, "${Math.round(e.cutoff)} Hz", 3.0, { set(e.copy(cutoff = Math.round(it).toDouble())) }, onDone)
                                Knob("Resonance", e.resonance, 0.0, 1.0, percent(e.resonance), onChange = { set(e.copy(resonance = r2(it))) }, onDone = onDone)
                            }
                            is DelayEffect -> {
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically, modifier = Modifier.height(30.dp).fillMaxWidth()) {
                                    Text("Timed in", style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant, maxLines = 1, modifier = Modifier.width(80.dp))
                                    FilterChip(e.beats == null, { set(e.copy(beats = null), true) }, { EuLabel("Seconds") })
                                    // in beats it follows the tempo; it starts on the note value nearest to the time it had
                                    FilterChip(e.beats != null, { set(e.copy(beats = BEATS.minBy { b -> Math.abs(b.first * 60.0 / tempo - e.time) }.first.let(::r3)), true) }, { EuLabel("Beats") })
                                }
                                val beats = e.beats
                                if (beats == null) Knob("Time", e.time, 0.01, DelayEffect.MAX_TIME, secs(e.time), 2.0, { set(e.copy(time = r3(it))) }, onDone, WORDS)
                                else {
                                    val at = BEATS.indices.minBy { Math.abs(BEATS[it].first - beats) }
                                    val exact = Math.abs(BEATS[at].first - beats) < 0.002
                                    Knob("Time", at.toDouble(), 0.0, (BEATS.size - 1).toDouble(), (if (exact) BEATS[at].second else "${num(beats)} beats") + " · ${secs(e.seconds(tempo))}",
                                        onChange = { set(e.copy(beats = r3(BEATS[Math.round(it).toInt().coerceIn(0, BEATS.size - 1)].first))) }, onDone = onDone, shownWidth = WORDS)
                                }
                                Knob("Feedback", e.feedback, 0.0, DelayEffect.MAX_FEEDBACK, percent(e.feedback), onChange = { set(e.copy(feedback = r2(it))) }, onDone = onDone)
                                Knob("Mix", e.mix, 0.0, 1.0, percent(e.mix), onChange = { set(e.copy(mix = r2(it))) }, onDone = onDone)
                            }
                            is ReverbEffect -> {
                                Knob("Size", e.size, 0.0, 1.0, percent(e.size), onChange = { set(e.copy(size = r2(it))) }, onDone = onDone)
                                Knob("Damping", e.damp, 0.0, 1.0, percent(e.damp), onChange = { set(e.copy(damp = r2(it))) }, onDone = onDone)
                                Knob("Mix", e.mix, 0.0, 1.0, percent(e.mix), onChange = { set(e.copy(mix = r2(it))) }, onDone = onDone)
                            }
                            is CompressorEffect -> {
                                Knob("Threshold", e.threshold, 0.01, 1.0, level(e.threshold), 2.0, { set(e.copy(threshold = r3(it))) }, onDone, WORDS)
                                Knob("Ratio", e.ratio, 1.0, 20.0, "${num(e.ratio)} : 1", 2.0, { set(e.copy(ratio = Math.round(it * 10) / 10.0)) }, onDone)
                                Knob("Attack", e.attack, 0.001, 0.2, secs(e.attack), 2.0, { set(e.copy(attack = r3(it))) }, onDone)
                                Knob("Release", e.release, 0.01, 2.0, secs(e.release), 2.0, { set(e.copy(release = r3(it))) }, onDone)
                                Knob("Gain after", e.gain, 0.0, 4.0, level(e.gain), 2.0, { set(e.copy(gain = r2(it))) }, onDone, WORDS)
                            }
                            is LimiterEffect -> {
                                Knob("Ceiling", e.ceiling, 0.1, 1.0, level(e.ceiling), onChange = { set(e.copy(ceiling = r2(it))) }, onDone = onDone, shownWidth = WORDS)
                                Knob("Release", e.release, 0.01, 1.0, secs(e.release), 2.0, { set(e.copy(release = r3(it))) }, onDone)
                            }
                            is UnknownEffect -> SelectionContainer {
                                Text("A kind this eustudio does not know. It is kept in the file as it was written, and not played.", style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
        }
    }
}
