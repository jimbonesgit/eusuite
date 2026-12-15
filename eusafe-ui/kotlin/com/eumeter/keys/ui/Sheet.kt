package com.eumeter.keys.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.eumeter.keys.core.RecoverySheet

/**
 * THE RECOVERY SHEET (docs/EUSAFE.md §14.6), offered wherever the 24 words are on the screen: while they are
 * written down the first time, and in Settings › Recovery after the fresh unlock that shows them. So it sits
 * behind exactly the unlock the words sit behind, and goes when they are hidden.
 *
 * One printed page: the words with their numbers, the date, where the vault's files are, what the words open
 * and do not, and the way back without eusafe. On the screen it is in the family's look; the page is plain
 * black on white. eusafe writes no file for it and sends it nowhere: it is drawn to the printer the person
 * chooses in the system's own dialog. A PDF is made only when asked for, saved where the person says, and
 * said to be what it is. No QR code of the words is offered (a glance of a camera would take the vault).
 */
@Composable
fun SheetOffer(model: LockModel, words: List<String>, startOpen: Boolean = false) {
    val p = model.platform
    val r = model.record ?: return
    var open by remember { mutableStateOf(startOpen) }
    var said by remember { mutableStateOf<String?>(null) }
    if (!open) { TextButton(onClick = { open = true }) { Label("Print a recovery sheet") }; return }
    val day = remember { java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.ROOT).format(java.util.Date()) }
    val sheet = remember(words, r.folderLabel) { RecoverySheet(words, day, r.keyId, r.folderLabel, p.deviceWord) }
    Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainerHigh, RoundedCornerShape(10.dp)).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("A recovery sheet", style = MaterialTheme.typography.titleSmall)
        Hint("One page, black on white: the 24 words with their numbers, today's date, where your vault's files are, what the words open and what they do not, and how to get back in without eusafe.")
        Fold("What the page says", "Everything but the words") {
            SelectionContainer { Text(sheet.text(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        if (p.canPrint) {
            Hint("eusafe makes no file of it. The printer and its queue do see the page: use one you trust, and take the page at once.")
            FilledTonalButton(onClick = {
                said = null
                p.printSheet(sheet) { why -> said = when { why == null -> "Handed to the printer."; why.isEmpty() -> null; else -> "Not printed: $why." } }
            }, modifier = Modifier.fillMaxWidth()) { Label("Print…") }
        } else Hint("This ${p.deviceWord} has no printing set up.")
        Fold("More", "Save the page as a PDF file") {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Warning("A PDF of this page is your 24 words in a file, unlocked: whoever finds it opens your vault. Only for carrying it to a printer; delete it after, and empty the bin.")
                p.SaveButton("Save as a PDF file", "eusafe-recovery-sheet.pdf", weighty = false, enabled = true, make = { sheet.pdf() }) { where, error ->
                    said = if (where != null) "Saved, unlocked: $where. Delete it once it is printed." else error?.let { "Not saved: $it." }
                }
            }
        }
        said?.let { Hint(it) }
        TextButton(onClick = { open = false; said = null }) { Label("Close") }
    }
}
