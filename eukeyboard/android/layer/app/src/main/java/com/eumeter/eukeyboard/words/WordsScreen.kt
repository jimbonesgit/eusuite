// SPDX-License-Identifier: GPL-3.0-only
package com.eumeter.eukeyboard.words

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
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
import androidx.compose.ui.unit.dp
import com.eumeter.eukeyboard.swipe.EuSwipe
import helium314.keyboard.latin.R
import helium314.keyboard.settings.SearchSettingsScreen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

/**
 * YOUR WORDS: every word the keyboard has kept, learnt, seen or been told to forget, each with what can be done
 * about it. The page is a view of the plain files ([WordStore]); it holds nothing of its own.
 *
 * Order: what the person decided first (kept), then what the keyboard learnt, then what it has only seen, then what
 * was forgotten; inside each, the newest first. One field both searches the list and adds a word by hand.
 */
@Composable
fun WordsScreen(onClickBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var words by remember { mutableStateOf<List<WordStore.Word>?>(null) }
    var typed by remember { mutableStateOf("") }
    var carry by remember { mutableStateOf(EuWords.carryOn(context)) }
    var learnAfter by remember { mutableIntStateOf(EuWords.learnAfter(context)) }

    fun load() { scope.launch { words = withContext(Dispatchers.IO) { runCatching { EuWords.all(context) }.getOrDefault(emptyList()) } } }
    // read again while the page is up: a word typed in the field above, or carried in, shows without leaving the page
    LaunchedEffect(Unit) { while (true) { load(); delay(2000) } }

    // A copy without eusync: one plain file, through the system's own file chooser (no permission: the person
    // picks the place, Android hands over that one file).
    var said by remember { mutableStateOf<Int?>(null) }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/x-ndjson")) { uri ->
        if (uri != null) scope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching { context.contentResolver.openOutputStream(uri, "wt")!!.use { it.write(EuWords.copyOut(context).toByteArray()) } }.isSuccess
            }
            if (ok) said = R.string.eu_words_saved
        }
    }
    val bring = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            val n = withContext(Dispatchers.IO) {
                runCatching {
                    // never more than a copy can be: a huge file is not read into memory
                    val limit = WordStore.MAX_FILES * WordStore.MAX_FILE_BYTES.toInt()
                    val bytes = context.contentResolver.openInputStream(uri)!!.use { it.readNBytesCompat(limit + 1) }
                    if (bytes.size > limit) -1 else EuWords.copyIn(context, String(bytes)) { back ->
                        EuUndo.did(EuUndo.Place.PAGE, EuUndo.Act({ it.getString(R.string.eu_words_brought) }) { back(); load() })
                    }
                }.getOrDefault(-1)
            }
            said = if (n >= 0) null else R.string.eu_words_not_a_copy          // brought in: the line at the foot says so, with Undo
            load()
        }
    }

    SearchSettingsScreen(onClickBack = onClickBack, title = stringResource(R.string.eu_words_title), settings = emptyList()) {
        Scaffold(contentWindowInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom), bottomBar = { UndoBar() }) { inner ->
            val all = words
            val q = typed.trim()
            val shown = all.orEmpty().filter { q.isEmpty() || it.word.contains(q, ignoreCase = true) }
            val groups = listOf(
                R.string.eu_words_kept to shown.filter { it.how == WordStore.How.KEPT },
                R.string.eu_words_learnt to shown.filter { it.how == WordStore.How.LEARNED },
                R.string.eu_words_seen to shown.filter { it.how == WordStore.How.CANDIDATE },
                R.string.eu_words_forgotten to shown.filter { it.how == WordStore.How.FORGOTTEN },
            )
            LazyColumn(Modifier.padding(inner).fillMaxWidth()) {
                item {
                    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                        SelectionContainer { Text(stringResource(R.string.eu_words_about), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                        Spacer(Modifier.padding(top = 12.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            OutlinedTextField(
                                value = typed, onValueChange = { typed = it.take(WordStore.MAX_LENGTH) }, singleLine = true,
                                label = { Text(stringResource(R.string.eu_words_field)) }, modifier = Modifier.weight(1f),
                            )
                            Spacer(Modifier.width(8.dp))
                            val clean = WordStore.clean(q)
                            val can = clean != null && all != null && all.none { it.word == clean && it.how == WordStore.How.KEPT }
                            // the one main act of the page is still tonal: nothing here is urgent
                            FilledTonalButton(enabled = can, onClick = { EuWords.keep(context, clean) { load() }; typed = "" }) {
                                Text(stringResource(R.string.eu_words_keep))
                            }
                        }
                    }
                }
                if (all == null) item { Text(stringResource(R.string.eu_words_reading), Modifier.padding(16.dp)) }
                else if (all.isEmpty()) item { SelectionContainer { Text(stringResource(R.string.eu_words_none), Modifier.padding(16.dp)) } }
                else if (shown.isEmpty()) item { Text(stringResource(R.string.eu_words_no_match), Modifier.padding(16.dp)) }
                for ((title, list) in groups) {
                    if (list.isEmpty()) continue
                    item(key = "h$title") {
                        Text(stringResource(title) + "  " + list.size, style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 20.dp, bottom = 4.dp))
                    }
                    items(list, key = { it.uid }) { w ->
                        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 2.dp, bottom = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                SelectionContainer { Text(w.word, style = MaterialTheme.typography.bodyLarge) }
                                Text(said(w), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            if (w.how != WordStore.How.KEPT)
                                TextButton(onClick = { EuWords.keep(context, w.word) { load() } }) { Text(stringResource(R.string.eu_words_keep)) }
                            if (w.how != WordStore.How.FORGOTTEN)
                                TextButton(onClick = { EuWords.forget(context, w.word) { load() } }) {
                                    Text(stringResource(R.string.eu_words_forget))
                                }
                        }
                    }
                }
                item {
                    Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        HorizontalDivider()
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(stringResource(R.string.eu_words_learn_after), style = MaterialTheme.typography.bodyLarge)
                                Text(pluralStringResource(R.plurals.eu_words_times, learnAfter, learnAfter), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            TextButton(enabled = learnAfter > 1, onClick = { learnAfter--; EuWords.setLearnAfter(context, learnAfter) }) { Text("-") }
                            Text(learnAfter.toString())
                            TextButton(enabled = learnAfter < 10, onClick = { learnAfter++; EuWords.setLearnAfter(context, learnAfter) }) { Text("+") }
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(stringResource(R.string.eu_words_carry), style = MaterialTheme.typography.bodyLarge)
                                Text(stringResource(R.string.eu_words_carry_about), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Switch(checked = carry, onCheckedChange = { carry = it; EuWords.setCarry(context, it) })
                        }
                        Column {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                FilledTonalButton(onClick = { said = null; save.launch("eukeyboard-words.jsonl") }) { Text(stringResource(R.string.eu_words_save)) }
                                Spacer(Modifier.width(8.dp))
                                FilledTonalButton(onClick = { said = null; bring.launch(arrayOf("*/*")) }) { Text(stringResource(R.string.eu_words_bring)) }
                                said?.let { Text(stringResource(it), Modifier.padding(start = 12.dp), style = MaterialTheme.typography.bodySmall) }
                            }
                            Text(stringResource(R.string.eu_words_copy_about), Modifier.padding(top = 6.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        // the words a person added to Gboard by hand, from the file Gboard's own Export makes
                        GboardSection(onChanged = { load() })
                        // what was typed and what was meant, for the slips the person keeps putting right
                        MistakesSection()
                        // and the pattern behind them: which keys this hand misses
                        HabitsSection()
                        // and which word they write after which, and the addresses they typed
                        NextSection()
                        SelectionContainer {
                            Text(
                                stringResource(R.string.eu_words_where, "files/carry/words/" + EuWords.device(context) + ".jsonl") + "\n" +
                                    (EuSwipe.state()?.let { stringResource(R.string.eu_swipe_state, it) }
                                        ?: stringResource(if (EuSwipe.available()) R.string.eu_swipe_not_yet else R.string.eu_swipe_absent)),
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        com.eumeter.eukeyboard.japanese.JapaneseSection()
                    }
                }
            }
        }
    }
}

@Composable
private fun said(w: WordStore.Word): String {
    val lang = if (w.lang.isEmpty()) stringResource(R.string.eu_words_every_language)
        else Locale.forLanguageTag(w.lang).getDisplayLanguage(Locale.getDefault()).ifEmpty { w.lang }
    val times = if (w.uses > 0) pluralStringResource(R.plurals.eu_words_typed, w.uses, w.uses) + ", " else ""
    return times + lang + ", " + w.last
}

/** InputStream.readNBytes is newer than the oldest Android this runs on. */
private fun java.io.InputStream.readNBytesCompat(n: Int): ByteArray {
    val out = java.io.ByteArrayOutputStream()
    val buf = ByteArray(16 * 1024)
    while (out.size() < n) {
        val r = read(buf, 0, minOf(buf.size, n - out.size()))
        if (r < 0) break
        out.write(buf, 0, r)
    }
    return out.toByteArray()
}
