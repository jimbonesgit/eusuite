package com.eumeter.eureferences.shared

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row as LayoutRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.eumeter.eureferences.Compare
import com.eumeter.eureferences.OnlineCheck
import com.eumeter.look.EuLabel
import com.eumeter.look.EuSection
import com.eumeter.look.EuTopBar

/**
 * CHECK ONLINE (a computer only; docs/EUREFERENCES.md "Check online"): one work or a selection held against a public
 * record. Nothing is sent until "Ask" is pressed on this page, which first says to whom and exactly what; what comes back
 * is shown field by field, and only a field the person takes is changed.
 */
@Composable
internal fun OnlineScreen(store: Store, ids: List<String>, back: () -> Unit) {
    val sources = store.side.records
    var which by remember { mutableStateOf(0) }; val source = sources.getOrNull(which) ?: return
    var asked by remember { mutableStateOf(false) }
    val plan = remember(ids, source, store.rows) { store.planOnline(ids, source) }
    Column(Modifier.fillMaxSize()) {
        EuTopBar("Check online", { store.stopOnline(); back() })
        Sheet(12) {
            Now(store)
            if (!asked) {
                Text("Nothing has been sent yet.", style = MaterialTheme.typography.bodyLarge)
                if (sources.size > 1) LayoutRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { for (i in sources.indices) { if (i == which) FilledTonalButton({}) { EuLabel(sources[i].name) } else TextButton({ which = i }) { EuLabel(sources[i].name) } } }
                EuSection("To whom", "${source.name}, at ${source.host}. ${source.about}")
                EuSection("What is sent", "${source.sends} Like any web address that is opened, ${source.name} sees the internet address this computer has at the moment.")
                EuSection(if (plan.size == 1) "The address that is asked" else "The addresses that are asked, one work after another", "A work with a DOI is asked for by it. The address with the title, the first name and the year is asked only when there is no DOI, or the DOI is not known there." + source.steps.let { if (it.isEmpty()) "" else " $it" })
                for ((row, addresses) in plan) Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(12.dp)).padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(row.work.title.ifEmpty { "(no title)" }, style = MaterialTheme.typography.bodyMedium)
                    if (addresses.isEmpty()) Quiet("Nothing to ask: it has no title and no DOI.")
                    for (a in addresses) SelectionContainer { Text(a, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                }
                LayoutRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Button({ asked = true; store.checkOnline(ids, source) }, enabled = plan.any { it.second.isNotEmpty() }) { EuLabel("Ask ${source.name}") }
                    TextButton({ back() }) { EuLabel("Not now") }
                }
                return@Sheet
            }
            store.checking?.let { LayoutRow(verticalAlignment = Alignment.CenterVertically) { CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp); Spacer(Modifier.width(10.dp)); Quiet("Asking ${source.name}… $it", Modifier.weight(1f)); TextButton({ store.stopOnline() }) { EuLabel("Stop") } } }
            Quiet("Nothing is changed unless you take it. A record can be wrong too: each line says what differs.")
            for ((row, _) in plan) {
                val res = store.checked[row.id]
                Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(12.dp)).padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    SelectionContainer { Text(row.work.title.ifEmpty { "(no title)" }, style = MaterialTheme.typography.bodyMedium) }
                    Quiet(listOf(names(row.work), row.work.year?.toString() ?: "no date").filter { it.isNotEmpty() }.joinToString(" · "))
                    val record = res?.record
                    when {
                        res == null -> Quiet(if (store.checking != null) "Waiting its turn." else "Not asked.")
                        res.failed != null -> SelectionContainer { Text(res.failed!!, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error) }
                        record == null -> Quiet("${source.name} has no record that is surely this work.")
                        else -> {
                            // against the work as it is now: a field that was taken is no longer a difference
                            val diffs = Compare.differences(row.work, record)
                            if (diffs.isEmpty()) Quiet("The record says the same as you have.")
                            for (c in diffs) {
                                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                                LayoutRow(verticalAlignment = Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Quiet("${OnlineCheck.label(c.field)}: ${c.reason}")
                                        SelectionContainer { Column {
                                            Text("Yours: " + c.old.ifEmpty { "(nothing)" }, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                            Text("The record: " + c.new, style = MaterialTheme.typography.bodyMedium)
                                        } }
                                    }
                                    FilledTonalButton({ store.acceptOnline(row.id, c) }, enabled = store.busy == null) { EuLabel("Take it") }
                                }
                            }
                        }
                    }
                    if (res != null && res.sent.isNotEmpty()) SelectionContainer { Quiet("Sent: " + res.sent.joinToString("  ")) }
                }
            }
        }
    }
}
