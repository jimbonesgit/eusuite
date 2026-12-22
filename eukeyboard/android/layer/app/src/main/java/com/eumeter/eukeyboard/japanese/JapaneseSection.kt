// SPDX-License-Identifier: GPL-3.0-only
package com.eumeter.eukeyboard.japanese

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import helium314.keyboard.latin.R
import helium314.keyboard.settings.dialogs.ConfirmationDialog
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * What the page "Your words" says about Japanese, in a build that carries Mozc: where what it learns is kept, that
 * it does not travel, and the one thing that can be done about it here, forgetting all of it (asked first).
 * Nothing is shown in a build without Mozc.
 */
@Composable
fun JapaneseSection() {
    val context = LocalContext.current
    if (!MozcEngine.inApk(context)) return
    val scope = rememberCoroutineScope()
    var asking by remember { mutableStateOf(false) }
    var said by remember { mutableStateOf<Int?>(null) }
    // the engine is made by the keyboard, not by this page: look again while the page is open
    val state by produceState(MozcEngine.state) {
        while (true) { value = MozcEngine.state; delay(500) }
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        HorizontalDivider()
        Text(stringResource(R.string.eu_japanese_title), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        SelectionContainer {
            Text(
                stringResource(R.string.eu_japanese_about) + "\n" + when (state) {
                    MozcEngine.State.READY -> stringResource(R.string.eu_japanese_ready, MozcEngine.version)
                    MozcEngine.State.FAILED -> stringResource(R.string.eu_japanese_failed)
                    else -> stringResource(R.string.eu_japanese_waiting)
                },
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            FilledTonalButton(onClick = { said = null; asking = true }) { Text(stringResource(R.string.eu_japanese_forget)) }
            said?.let { Text(stringResource(it), Modifier.padding(start = 12.dp), style = MaterialTheme.typography.bodySmall) }
        }
    }
    if (asking) ConfirmationDialog(
        onDismissRequest = { asking = false },
        onConfirmed = {
            asking = false
            MozcEngine.forget(context.applicationContext) { ok ->
                scope.launch { said = if (ok) R.string.eu_japanese_forgotten else R.string.eu_japanese_not_forgotten }
            }
        },
        content = { Text(stringResource(R.string.eu_japanese_forget_ask)) },
        confirmButtonText = stringResource(R.string.eu_words_forget),
    )
}
