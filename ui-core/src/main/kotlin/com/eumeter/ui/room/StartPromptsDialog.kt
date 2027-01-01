package com.eumeter.ui.room

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.eumeter.look.EuLabel
import org.json.JSONObject

/** A room's start questions of the old kind ("label: a|b|c" lines in its config). */
object StartPrompts {
    fun of(config: String?): List<String> = runCatching {
        val arr = JSONObject(config ?: "{}").optJSONArray("prompts") ?: return emptyList()
        (0 until arr.length()).mapNotNull { arr.optString(it).takeIf { p -> p.isNotBlank() } }
    }.getOrDefault(emptyList())
}

/**
 * LEGACY start prompts ("label: a|b|c" lines) — superseded by start surveys;
 * kept so rooms configured before the change keep working.
 */
@Composable
fun StartPromptsDialog(
    roomName : String,
    config   : String,
    onConfirm: (paramsJson: String) -> Unit,
    onDismiss: () -> Unit,
) {
    val prompts = remember(config) { StartPrompts.of(config) }
    val answers = remember(config) { mutableStateMapOf<String, String>() }
    com.eumeter.look.EuFieldBox(
        onDismissRequest = onDismiss,
        title = "$roomName: new session",
        content = { _ ->
            // MUST SCROLL — same defect, same fix, as the room-settings
            // dialog below: one block per prompt, unbounded, and everything
            // past the dialog's cap was unreachable while the confirm
            // button stayed live. Starting a session could silently skip
            // the prompts the user never saw.
            Column(
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                prompts.forEach { prompt ->
                    val label   = prompt.substringBefore(":").trim()
                    val options = prompt.substringAfter(":", "").split("|")
                        .map { it.trim() }.filter { it.isNotEmpty() }
                    if (options.size >= 2) {
                        Column {
                            Text(label, style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                options.forEach { opt ->
                                    FilterChip(
                                        selected = answers[prompt] == opt,
                                        onClick  = { answers[prompt] = opt },
                                        label    = { EuLabel(opt) },
                                    )
                                }
                            }
                        }
                    } else {
                        OutlinedTextField(
                            value         = answers[prompt] ?: "",
                            onValueChange = { answers[prompt] = it },
                            label         = { Text(prompt) },
                            singleLine    = true,
                            modifier      = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }
        },
        confirmButton = {
            FilledTonalButton(onClick = {
                val json = org.json.JSONObject()
                prompts.forEach { p -> answers[p]?.takeIf { it.isNotBlank() }?.let { json.put(p, it) } }
                onConfirm(json.toString())
            }) { EuLabel("Start session") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { EuLabel("Cancel") } },
    )
}
