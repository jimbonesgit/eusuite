package com.eumeter.ui.data

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/**
 * One quiet line of what the phone did during the session, and the apps
 * behind "More" (sleek until asked). Read when shown; nothing of it is kept
 * in the room. One line for the phone's session page and the desktop's
 * visit, so both say it the same way.
 */
@Composable
fun SessionDuringLine(d: SessionUse.Summary, label: (String) -> String) {
    var open by remember { mutableStateOf(false) }
    fun dur(ms: Long): String { val m = ms / 60_000; return if (m >= 60) "%dh %02dm".format(m / 60, m % 60) else "${m}m" }
    val line = listOfNotNull(
        d.screenMs.takeIf { it > 0 }?.let { "screen on ${dur(it)}" },
        d.unlocks.takeIf { it > 0 }?.let { "$it unlock${if (it == 1) "" else "s"}" },
        d.messages?.let { "${d.messageCount} message${if (d.messageCount == 1) "" else "s"} arrived" },
    ).joinToString(" · ")
    Column(Modifier.padding(top = 6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("During it: $line", style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
            if (d.apps.isNotEmpty() || (d.messages?.size ?: 0) > 1)
                androidx.compose.material3.TextButton(onClick = { open = !open }) { com.eumeter.look.EuLabel(if (open) "Less" else "More") }
        }
        if (open) {
            d.apps.take(8).forEach { (pkg, ms) ->
                Text("${label(pkg)} — ${dur(ms)}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            d.messages?.entries?.sortedByDescending { it.value }?.forEach { (pkg, n) ->
                Text("${label(pkg)} — $n message${if (n == 1) "" else "s"}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
