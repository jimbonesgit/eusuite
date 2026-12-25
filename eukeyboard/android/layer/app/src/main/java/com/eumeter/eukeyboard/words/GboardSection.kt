// SPDX-License-Identifier: GPL-3.0-only
package com.eumeter.eukeyboard.words

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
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
import helium314.keyboard.latin.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * "Bring in your words from Gboard", on the page Your words ([GboardImport] is the reading and the rules).
 *
 * One button that opens the system's own file chooser (no permission: Android hands over the one file the person
 * picks), a text that is always there and says what comes and what cannot, and, once a file is chosen, a panel ON
 * the page (it scrolls with it, its text can be selected) that says what would come in before anything is
 * written: Bring them in, or Not now. Afterwards the line at the foot of the page says so, with Undo ([UndoBar]).
 *
 * [onChanged]: the words stand differently, the page lists them again.
 */
@Composable
fun GboardSection(onChanged: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf<Int?>(null) }                     // what is being done, as a text
    var failure by remember { mutableStateOf<Int?>(null) }
    var offer by remember { mutableStateOf<Pair<GboardImport.Result, GboardImport.Plan>?>(null) }

    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            busy = R.string.eu_gboard_reading
            val read = withContext(Dispatchers.IO) {
                runCatching {
                    // never more than such a file can be: a huge file is not read into memory
                    val bytes = context.contentResolver.openInputStream(uri)!!.use { GboardImport.readAtMost(it, GboardImport.MAX_FILE_BYTES + 1) }
                    val parsed = GboardImport.parse(bytes)
                    val own = File(File(EuWords.carryRoot(context), WordStore.KIND), EuWords.device(context) + ".jsonl")
                    parsed to if (parsed.ok) GboardImport.plan(parsed, EuWords.store(context), GboardImport.room(own.length())) else null
                }.getOrNull()
            }
            busy = null
            val parsed = read?.first
            val plan = read?.second
            when {
                parsed == null -> failure = R.string.eu_gboard_fail_read
                plan == null -> failure = when (parsed.failure) {
                    GboardImport.Failure.NO_DICTIONARY_IN_ZIP -> R.string.eu_gboard_fail_no_entry
                    GboardImport.Failure.TOO_BIG -> R.string.eu_gboard_fail_big
                    GboardImport.Failure.BROKEN_ZIP -> R.string.eu_gboard_fail_zip
                    else -> R.string.eu_gboard_fail_not
                }
                parsed.words.isEmpty() && parsed.skipped.total == 0 -> failure = R.string.eu_gboard_fail_empty
                else -> offer = parsed to plan
            }
        }
    }

    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            FilledTonalButton(enabled = busy == null, onClick = {
                failure = null; offer = null
                // Gboard's file is a zip; the text inside it is taken too; and any type, since a file saved from
                // Gboard's share sheet by another app may have lost its type
                pick.launch(arrayOf("application/zip", "text/plain", "*/*"))
            }) { Text(stringResource(R.string.eu_gboard_bring)) }
        }
        SelectionContainer {
            Text(stringResource(R.string.eu_gboard_about), Modifier.padding(top = 6.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        busy?.let { Text(stringResource(it), Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodySmall) }
        failure?.let { SelectionContainer { Text(stringResource(it), Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodyMedium) } }

        offer?.let { (parsed, plan) ->
            Column(
                Modifier.padding(top = 10.dp).fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainerHigh, MaterialTheme.shapes.medium).padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                SelectionContainer {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        val n = plan.toKeep.size
                        if (n > 0) {
                            Text(pluralStringResource(R.plurals.eu_gboard_to_keep, n, n), style = MaterialTheme.typography.titleSmall)
                            Text(plan.toKeep.take(SHOWN).joinToString(", ") { it.word }, style = MaterialTheme.typography.bodyLarge)
                            if (n > SHOWN) Small(pluralStringResource(R.plurals.eu_gboard_more, n - SHOWN, n - SHOWN))
                            if (plan.known > 0) Small(pluralStringResource(R.plurals.eu_gboard_known, plan.known, plan.known))
                        } else Text(stringResource(R.string.eu_gboard_nothing_new), style = MaterialTheme.typography.bodyMedium)
                        if (plan.alreadyKept > 0) Small(pluralStringResource(R.plurals.eu_gboard_already, plan.alreadyKept, plan.alreadyKept))
                        if (plan.forgotten.isNotEmpty()) {
                            val f = plan.forgotten.size
                            Small(pluralStringResource(R.plurals.eu_gboard_forgotten, f, f, plan.forgotten.take(SHOWN).joinToString(", ") + if (f > SHOWN) ", ..." else ""))
                        }
                        val s = parsed.skipped
                        val out = s.total + plan.noRoom
                        if (out > 0) {
                            val why = ArrayList<String>()
                            if (s.empty > 0) why += pluralStringResource(R.plurals.eu_gboard_why_empty, s.empty, s.empty)
                            if (s.notAWord > 0) why += pluralStringResource(R.plurals.eu_gboard_why_not_word, s.notAWord, s.notAWord)
                            if (s.duplicate > 0) why += pluralStringResource(R.plurals.eu_gboard_why_duplicate, s.duplicate, s.duplicate)
                            if (s.tooLong > 0) why += pluralStringResource(R.plurals.eu_gboard_why_long, s.tooLong, s.tooLong, WordStore.MAX_LENGTH)
                            if (s.unreadable > 0) why += pluralStringResource(R.plurals.eu_gboard_why_unreadable, s.unreadable, s.unreadable)
                            if (s.overCap > 0) why += pluralStringResource(R.plurals.eu_gboard_why_cap, s.overCap, s.overCap, GboardImport.MAX_WORDS)
                            if (plan.noRoom > 0) why += pluralStringResource(R.plurals.eu_gboard_why_room, plan.noRoom, plan.noRoom)
                            Small(pluralStringResource(R.plurals.eu_gboard_left_out, out, out) + ": " + why.joinToString("; "))
                        }
                        if (parsed.shortcuts > 0) Small(pluralStringResource(R.plurals.eu_gboard_shortcuts, parsed.shortcuts, parsed.shortcuts))
                        if (parsed.readings > 0) Small(pluralStringResource(R.plurals.eu_gboard_readings, parsed.readings, parsed.readings))
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (plan.toKeep.isNotEmpty()) {
                        FilledTonalButton(enabled = busy == null, onClick = {
                            scope.launch {
                                busy = R.string.eu_gboard_working
                                val a = withContext(Dispatchers.IO) { runCatching { GboardImport.apply(plan, EuWords.store(context)) }.getOrNull() }
                                busy = null; offer = null
                                if (a == null || !a.complete) failure = R.string.eu_gboard_fail_write
                                if (a != null && a.kept > 0) EuUndo.did(EuUndo.Place.PAGE, EuUndo.Act({ it.getQuantityString(R.plurals.eu_gboard_done, a.kept, a.kept) }) {
                                    EuWords.undoImport(context, a) { u ->
                                        EuUndo.did(EuUndo.Place.PAGE, EuUndo.Act(undo = null, said = { undoneText(it, u) }))
                                        onChanged()
                                    }
                                })
                                EuWords.reconcile(context)          // the typing and swipe engines are given what now stands
                                onChanged()
                            }
                        }) { Text(stringResource(R.string.eu_gboard_do)) }
                        Spacer(Modifier.width(8.dp))
                        TextButton(enabled = busy == null, onClick = { offer = null }) { Text(stringResource(R.string.eu_gboard_not_now)) }
                    } else TextButton(onClick = { offer = null }) { Text(stringResource(R.string.eu_gboard_close)) }
                }
            }
        }
    }
}

/** What an Undo of a bringing-in did; null: it could not be written. */
private fun undoneText(r: android.content.res.Resources, u: GboardImport.Undone?): String {
    if (u == null) return r.getString(R.string.eu_gboard_fail_write)
    val back = u.removed + u.restored
    return r.getQuantityString(R.plurals.eu_gboard_undone, back, back) +
        if (u.left > 0) "\n" + r.getQuantityString(R.plurals.eu_gboard_undo_left, u.left, u.left) else ""
}

/** How many words a line names at the most. */
private const val SHOWN = 20

@Composable
private fun Small(text: String) = Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
