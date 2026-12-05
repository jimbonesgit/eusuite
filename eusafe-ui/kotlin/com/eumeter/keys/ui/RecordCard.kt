package com.eumeter.keys.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.RadioButtonUnchecked
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.eumeter.common.EuApps

/**
 * KEEPING EUMETER'S RECORD SAFE, at the front of eusafe (Jim, 2026-11-26: "eusafe should
 * probably right at front welcome tell users about how to secure their record … beside the
 * password manager"). Only what is built is offered: sealed, versioned backups of the record
 * that only the 24 words open (Protect, docs/EUSAFE_PROTECT.md), and the words themselves.
 * Sealing the record where it lives is built but not deployed (docs/RECORD_SEAL.md), and the
 * card says so rather than implying it.
 */

/** The welcome's door to Protect: set-up ends on the Protect page instead of an editor. */
const val DOOR_PROTECT = "protect"

/** What the record card asks for next; one thing at a time. */
enum class RecordStep { SwitchOn, Fix, Words, Done }

/** The record card's next step, or null when there is no card (no Protect here, eumeter not installed, not yet looked). */
fun recordStep(model: LockModel): RecordStep? {
    val pm = model.protect ?: return null
    if (!pm.lookedInstalled || EuApps.EUMETER !in pm.installed) return null
    val s = pm.state
    val a = s.app(EuApps.EUMETER.name)
    return when {
        !a.on -> RecordStep.SwitchOn
        !s.hasDestination() || (a.lastError.isNotEmpty() && a.lastErrorAt >= a.lastOk) -> RecordStep.Fix
        model.record?.wordsKept == false -> RecordStep.Words
        else -> RecordStep.Done
    }
}

/** One fact about the record's safety: done or not, in words. */
@Composable
private fun Fact(done: Boolean, text: String) {
    Row(verticalAlignment = Alignment.Top) {
        Icon(if (done) Icons.Outlined.CheckCircle else Icons.Outlined.RadioButtonUnchecked, contentDescription = if (done) "Done" else "Not yet",
            tint = if (done) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 1.dp).size(18.dp))
        Spacer(Modifier.width(10.dp))
        SelectionContainer { Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface) }
    }
}

@Composable
private fun CardBox(content: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainerHigh, RoundedCornerShape(12.dp)).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)) { content() }
}

@Composable
private fun CardHead(title: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Outlined.Shield, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(24.dp))
        Spacer(Modifier.width(12.dp))
        Text(title, style = MaterialTheme.typography.titleMedium)
    }
}

/** What is not built, said once and kept behind a fold. */
@Composable
private fun NotYetFold(d: String) {
    Fold("What it doesn't do yet") {
        Hint("Your record itself stays as plain files where it lives: on this $d and wherever eusync takes it. " +
            "Sealing it in place is designed and tested but not switched on in any app yet. Until it is, keep truly sensitive things out of the record.")
    }
}

/** The welcome's first door: before any vault exists, so nothing is done yet and set-up comes first. */
@Composable
fun RecordWelcome(model: LockModel) {
    val pm = model.protect ?: return
    LaunchedEffect(Unit) { pm.lookInstalled() }
    if (!pm.lookedInstalled || EuApps.EUMETER !in pm.installed) return
    val d = model.platform.deviceWord
    CardBox {
        CardHead("Keep your eumeter record safe")
        Hint("A locked copy of your record every day, kept for a year, that only your 24 recovery words open. " +
            "Lose this $d, or a sync or a delete goes wrong, and your record comes back, on any device.")
        Fact(false, "Not backed up by eusafe yet")
        Fact(false, "No recovery words yet")
        FilledTonalButton(onClick = { model.begin(DOOR_PROTECT) }) { Label("Protect my record") }
        NotYetFold(d)
    }
}

/** Home's card: the record's safety now, and the one next thing to do. Done, it is one quiet row. */
@Composable
fun RecordCard(model: LockModel, go: (Route) -> Unit) {
    val pm = model.protect ?: return
    LaunchedEffect(Unit) { pm.lookInstalled() }
    val step = recordStep(model) ?: return
    val d = model.platform.deviceWord
    val s = pm.state
    val a = s.app(EuApps.EUMETER.name)
    val failed = a.lastError.isNotEmpty() && a.lastErrorAt >= a.lastOk
    val backed = when {
        !a.on -> "Not backed up by eusafe"
        !s.hasDestination() -> "Backups on, but nowhere chosen to keep them"
        failed -> "Last backup failed ${ProtectModel.whenWords(a.lastErrorAt)}: ${a.lastError}"
        a.lastOk > 0 -> "Backed up ${ProtectModel.whenWords(a.lastOk)}" + (if (a.lastWhere.isNotEmpty()) ", in ${a.lastWhere}" else "")
        else -> "Backups on; the first one runs next"
    }
    val words = model.record?.wordsKept != false
    if (step == RecordStep.Done) {
        NavRow("Your eumeter record", "$backed. Recovery words written down.") { go(Route.Protect(fromHome = true)) }
        return
    }
    CardBox {
        CardHead("Your eumeter record")
        Fact(a.on && !failed && s.hasDestination(), backed)
        Fact(words, if (words) "Recovery words written down" else "Recovery words not written down yet")
        Fact(false, "Sealed where it lives: not yet")
        when (step) {
            RecordStep.SwitchOn -> {
                Hint("A locked copy every day that only your recovery words open: a lost $d or a bad sync can then be undone.")
                FilledTonalButton(onClick = { go(Route.Protect(fromHome = true)) }) { Label("Protect my record") }
            }
            RecordStep.Fix -> FilledTonalButton(onClick = { go(Route.Protect(fromHome = true)) }) { Label("See what's wrong") }
            RecordStep.Words -> {
                Hint("Without them the backups open only on this $d.")
                FilledTonalButton(onClick = { go(Route.Words(fromHome = true)) }) { Label("Write down your recovery words") }
            }
            RecordStep.Done -> {}
        }
        NotYetFold(d)
    }
}
