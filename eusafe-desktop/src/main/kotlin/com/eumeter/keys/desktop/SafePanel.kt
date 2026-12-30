package com.eumeter.keys.desktop

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.eumeter.keys.ui.Label
import com.eumeter.keys.ui.LockModel

/**
 * WHAT THE PANEL AT THE TRAY HOLDS WHILE EUSAFE IS UNLOCKED (T33): quick find's own page, which begins here
 * with the ways to go and not with the logins (Jim, 2026-12-30), and under it Lock and Open eusafe.
 * No password is shown here; copying is quick find's, cleared from the clipboard as every copy is.
 */
@Composable
internal fun SafePanel(model: LockModel, shown: Int, keys: QuickKeys, close: () -> Unit, openInMain: (String) -> Unit, open: () -> Unit, lock: () -> Unit, caret: Int = 0) =
    QuickFindPage(model, shown, keys, close, openInMain, Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 12.dp), listHeight = 400.dp, caret = caret, ways = true) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = lock) { Label("Lock") }
            Spacer(Modifier.weight(1f))
            FilledTonalButton(onClick = open) { Label("Open eusafe") }
        }
    }
