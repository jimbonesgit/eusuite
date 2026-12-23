// SPDX-License-Identifier: GPL-3.0-only
package com.eumeter.eukeyboard.words

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.selection.SelectionContainer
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
import androidx.compose.runtime.rememberCoroutineScope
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

/**
 * "Mistakes you often correct", on the page Your words: a view of the plain files ([MistakeStore]); it holds nothing
 * of its own. What was typed → what was meant, how often, what the keyboard does with it, the language and the last
 * day, with a switch (off: neither offered nor corrected, still listed) and Forget; the most corrected first (never
 * by the alphabet). Under the list, how soon the keyboard corrects by itself, and where the file is.
 *
 * It sits inside the page's one scrolling list, so it scrolls with it; every text can be selected. The first
 * [SHOWN] pairs are drawn, and "Show more" draws as many again.
 */
@Composable
fun MistakesSection() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var pairs by remember { mutableStateOf<List<MistakeStore.Mistake>?>(null) }
    var shown by remember { mutableIntStateOf(SHOWN) }
    var learnAfter by remember { mutableIntStateOf(EuMistakes.learnAfter(context)) }

    fun load() { scope.launch { pairs = withContext(Dispatchers.IO) { runCatching { EuMistakes.all(context) }.getOrDefault(emptyList()) } } }
    // read again while the page is up: a pair corrected in the field above shows without leaving the page
    LaunchedEffect(Unit) { while (true) { load(); delay(2000) } }

    Column {
        Text(stringResource(R.string.eu_mistakes_title) + (pairs?.takeIf { it.isNotEmpty() }?.let { "  " + it.size } ?: ""),
            style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 8.dp, bottom = 4.dp))
        SelectionContainer {
            Text(stringResource(R.string.eu_mistakes_about), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        val all = pairs
        if (all != null && all.isEmpty())
            SelectionContainer { Text(stringResource(R.string.eu_mistakes_none), Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodyMedium) }
        for (m in all.orEmpty().take(shown)) {
            Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    SelectionContainer { Text(stringResource(R.string.eu_mistakes_pair, m.typed, m.meant), style = MaterialTheme.typography.bodyLarge) }
                    Text(said(m, learnAfter), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                val use = stringResource(R.string.eu_mistakes_use, m.typed, m.meant)
                Switch(checked = !m.off, onCheckedChange = { on -> EuMistakes.switch(context, m, !on) { load() } },
                    modifier = Modifier.semantics { contentDescription = use })
                TextButton(onClick = { EuMistakes.forget(context, m) { load() } }) { Text(stringResource(R.string.eu_words_forget)) }
            }
        }
        if (all != null && all.size > shown)
            TextButton(onClick = { shown += SHOWN }) { Text(stringResource(R.string.eu_mistakes_more)) }

        Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.eu_mistakes_learn_after), style = MaterialTheme.typography.bodyLarge)
                Text(pluralStringResource(R.plurals.eu_mistakes_after, learnAfter, learnAfter),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            TextButton(enabled = learnAfter > 1, onClick = { learnAfter--; EuMistakes.setLearnAfter(context, learnAfter) }) { Text("-") }
            Text(learnAfter.toString())
            TextButton(enabled = learnAfter < 10, onClick = { learnAfter++; EuMistakes.setLearnAfter(context, learnAfter) }) { Text("+") }
        }
        SelectionContainer {
            Text(stringResource(R.string.eu_mistakes_where, EuMistakes.where(context)), Modifier.padding(top = 6.dp),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** How many pairs are drawn at first, and how many more at each "Show more". */
private const val SHOWN = 30

@Composable
private fun said(m: MistakeStore.Mistake, learnAfter: Int): String {
    val context = LocalContext.current
    val need = learnAfter + MistakeStore.UNDONE_STEP * m.undone
    val state = when {
        m.off -> stringResource(R.string.eu_mistakes_off)
        m.real -> stringResource(R.string.eu_mistakes_real_word)
        m.undone >= MistakeStore.UNDONE_STOP -> stringResource(R.string.eu_mistakes_stopped)
        EuMistakes.makes(context, m) -> stringResource(R.string.eu_mistakes_learnt)
        m.times >= need -> stringResource(R.string.eu_mistakes_offered)
        else -> stringResource(R.string.eu_mistakes_learnt_at, need)
    }
    val lang = Locale.forLanguageTag(m.lang).getDisplayLanguage(Locale.getDefault()).ifEmpty { m.lang }
    return listOfNotNull(
        pluralStringResource(R.plurals.eu_mistakes_times, m.times, m.times), state, lang, m.last.ifEmpty { null },
    ).joinToString(", ")
}
