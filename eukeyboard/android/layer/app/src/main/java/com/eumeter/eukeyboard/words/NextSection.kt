// SPDX-License-Identifier: GPL-3.0-only
package com.eumeter.eukeyboard.words

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.unit.dp
import helium314.keyboard.latin.R
import kotlinx.coroutines.delay

/** "What you often type next", on the page Your words: the next words learnt and the addresses typed ([EuNext]), each with Forget. */
@Composable
fun NextSection() {
    val context = LocalContext.current
    var all by remember { mutableStateOf<EuNext.Shown?>(null) }
    var shown by remember { mutableIntStateOf(SHOWN) }
    fun load() = EuNext.shown(context) { all = it }
    LaunchedEffect(Unit) { while (true) { load(); delay(2000) } }

    @Composable fun line(lines: List<Counted.Line>, times: Int, said: String) = Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            SelectionContainer { Text(said, style = MaterialTheme.typography.bodyLarge) }
            Text(pluralStringResource(R.plurals.eu_next_times, times, times), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        TextButton(onClick = { EuNext.forget(context, lines, said) { load() } }) { Text(stringResource(R.string.eu_words_forget)) }
    }
    Column {
        Text(stringResource(R.string.eu_next_title), Modifier.padding(top = 8.dp), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        val a = all ?: return@Column
        if (a.next.isEmpty() && a.addresses.isEmpty()) SelectionContainer { Text(stringResource(R.string.eu_next_none), Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodyMedium) }
        for (l in a.addresses.take(shown)) line(listOf(l), l.times, l.words[0])
        for (p in a.next.take(shown)) line(p.lines, p.times, stringResource(R.string.eu_next_line, p.before.ifEmpty { stringResource(R.string.eu_next_start) }, p.word))
        if (maxOf(a.next.size, a.addresses.size) > shown) TextButton(onClick = { shown += SHOWN }) { Text(stringResource(R.string.eu_mistakes_more)) }
        if (a.next.isNotEmpty() || a.addresses.isNotEmpty()) {
            val said = stringResource(R.string.eu_next_forgot_all)
            FilledTonalButton(onClick = { EuNext.forget(context, null, said) { load() } }, modifier = Modifier.padding(top = 8.dp)) { Text(stringResource(R.string.eu_habits_forget_all)) }
        }
        SelectionContainer { Text(stringResource(R.string.eu_next_kept, EuNext.WHERE), Modifier.padding(top = 6.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
}

private const val SHOWN = 12
