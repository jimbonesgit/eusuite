// SPDX-License-Identifier: GPL-3.0-only
package com.eumeter.eukeyboard.words

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import helium314.keyboard.latin.R
import kotlinx.coroutines.delay

/**
 * "Keys you often miss", under "Mistakes you often correct" on the page Your words: the pattern behind those pairs
 * ([EuHabits]), one line for each habit in plain words, the most frequent first, each with a switch and Forget; one
 * switch for all of it, Forget all, and what is and is not kept. It sits inside the page's one scrolling list.
 */
@Composable
fun HabitsSection() {
    val context = LocalContext.current
    var on by remember { mutableStateOf(EuHabits.isOn(context)) }
    var places by remember { mutableStateOf<List<EuHabits.Shown>?>(null) }
    var shown by remember { mutableIntStateOf(SHOWN) }
    fun load() = EuHabits.shown(context) { places = it }
    LaunchedEffect(Unit) { while (true) { load(); delay(2000) } }

    @Composable fun small(text: String, modifier: Modifier = Modifier) = SelectionContainer {
        Text(text, modifier, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    Column {
        val title = stringResource(R.string.eu_habits_title)
        Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Switch(checked = on, onCheckedChange = { on = it; EuHabits.setOn(context, it) }, modifier = Modifier.semantics { contentDescription = title })
        }
        small(stringResource(R.string.eu_habits_about))
        val all = places
        if (!on) small(stringResource(R.string.eu_habits_is_off), Modifier.padding(top = 8.dp))
        else if (all != null && all.all { it.habits.isEmpty() && lean(it) == null }) {
            val n = all.sumOf { it.letters }
            SelectionContainer { Text(pluralStringResource(R.plurals.eu_habits_none, n, n), Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodyMedium) }
        }
        var left = shown
        for (p in all.orEmpty()) {
            val lean = lean(p)
            if (p.habits.isEmpty() && lean == null) continue
            if (all!!.size > 1) Text(stringResource(R.string.eu_habits_place, p.place.substringBeforeLast('-').replace('_', ' '), held(p.place)),
                Modifier.padding(top = 10.dp), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (lean != null) SelectionContainer { Column(Modifier.padding(top = 6.dp)) {
                Text(lean, style = MaterialTheme.typography.bodyLarge)
                Text(stringResource(R.string.eu_habits_lean_about), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            } }
            for (h in p.habits.take(maxOf(0, left))) {
                val said = said(h.slip)
                Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        SelectionContainer { Text(said, style = MaterialTheme.typography.bodyLarge) }
                        val often = if (h.share > 0) stringResource(R.string.eu_habits_often, maxOf(2, Math.round(1 / h.share).toInt())) else null
                        Text(listOfNotNull(often, if (h.off) stringResource(R.string.eu_mistakes_off) else null).joinToString(", "),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Switch(checked = !h.off, enabled = on, onCheckedChange = { EuHabits.switch(context, p.place, h.slip, it) { load() } }, modifier = Modifier.semantics { contentDescription = said })
                    TextButton(onClick = { EuHabits.forget(context, p.place, h.slip, said) { load() } }) { Text(stringResource(R.string.eu_words_forget)) }
                }
            }
            left -= p.habits.size
        }
        if (left < 0) TextButton(onClick = { shown += SHOWN }) { Text(stringResource(R.string.eu_mistakes_more)) }
        if (all.orEmpty().isNotEmpty()) FilledTonalButton(onClick = { EuHabits.forgetAll(context) { load() } }, modifier = Modifier.padding(top = 8.dp)) { Text(stringResource(R.string.eu_habits_forget_all)) }
        small(stringResource(R.string.eu_habits_kept, EuHabits.WHERE), Modifier.padding(top = 6.dp))
    }
}

private const val SHOWN = 12

/** One habit in words: "You often hit m for n". */
@Composable
private fun said(s: Habits.Slip): String = when (s.kind) {
    Habits.Kind.HIT -> stringResource(R.string.eu_habits_hit, s.other.toString(), s.meant.toString())
    Habits.Kind.LEFT -> stringResource(R.string.eu_habits_left, s.meant.toString())
    Habits.Kind.TWICE -> stringResource(R.string.eu_habits_twice, s.meant.toString())
    Habits.Kind.ONCE -> stringResource(R.string.eu_habits_once)
    Habits.Kind.SWAP -> stringResource(R.string.eu_habits_swap, "${s.meant}${s.other}", "${s.other}${s.meant}")
}

/** Where the finger lands on the whole, when it is worth a word: a twentieth of a key or more. */
@Composable
private fun lean(p: EuHabits.Shown): String? {
    val down = when { p.down >= 0.05 -> R.string.eu_habits_low; p.down <= -0.05 -> R.string.eu_habits_high; else -> null }
    val across = when { p.across >= 0.05 -> R.string.eu_habits_right; p.across <= -0.05 -> R.string.eu_habits_to_left; else -> null }
    return when {
        down != null && across != null -> stringResource(R.string.eu_habits_lean_both, stringResource(down), stringResource(across))
        down != null || across != null -> stringResource(R.string.eu_habits_lean, stringResource(down ?: across!!))
        else -> null
    }
}

@Composable
private fun held(place: String): String = stringResource(when (place.substringAfterLast('-')) {
    "lying" -> R.string.eu_habits_lying; "onehand" -> R.string.eu_habits_onehand; "split" -> R.string.eu_habits_split
    "floating" -> R.string.eu_habits_floating; else -> R.string.eu_habits_upright
})
