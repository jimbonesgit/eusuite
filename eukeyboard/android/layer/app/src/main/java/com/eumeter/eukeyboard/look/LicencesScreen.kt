// SPDX-License-Identifier: GPL-3.0-only
package com.eumeter.eukeyboard.look

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import helium314.keyboard.latin.R
import helium314.keyboard.settings.SearchSettingsScreen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * THE LICENCES OF THE PARTS, shown from the very files the APK carries (assets/euswipe, assets/euemoji, assets/mozc): the swipe
 * engine and the data its model was trained on, the names emoji are searched by, Mozc, its dictionary, and what Mozc itself is built on. HeliBoard's
 * own licence (the GPL, version 3) is the entry above this one in About. A part that is not in this build (no
 * model, no Mozc) is not listed. Every text can be selected and copied; the long ones open on a press.
 */
@Composable
fun LicencesScreen(onClickBack: () -> Unit) {
    val context = LocalContext.current
    val parts = listOf(
        R.string.eu_licences_swipe to "euswipe/LICENSE-swipe-engine.txt",
        R.string.eu_licences_swipe_data to "euswipe/FUTO-SWIPE-DATA-LICENSE.txt",
        R.string.eu_licences_emoji to "euemoji/LICENSE-emoji-names.txt",
        R.string.eu_licences_french to "eufrench/NOTICE-french-dictionary.txt",
        R.string.eu_licences_mozc to "mozc/LICENSE-mozc.txt",
        R.string.eu_licences_mozc_dictionary to "mozc/LICENSE-mozc-dictionary.txt",
        R.string.eu_licences_mozc_credits to "mozc/CREDITS-mozc.txt",
    )
    var texts by remember { mutableStateOf<List<Pair<Int, String>>?>(null) }
    LaunchedEffect(Unit) {
        texts = withContext(Dispatchers.IO) {
            parts.mapNotNull { (title, path) ->
                runCatching { context.assets.open(path).bufferedReader(Charsets.UTF_8).use { it.readText() } }.getOrNull()?.let { title to it.trim() }
            }
        }
    }
    SearchSettingsScreen(onClickBack = onClickBack, title = stringResource(R.string.eu_licences_title), settings = emptyList()) {
        Scaffold(contentWindowInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal)) { inner ->
            LazyColumn(Modifier.padding(inner)) {
                item {
                    SelectionContainer {
                        Text(stringResource(R.string.eu_licences_summary), Modifier.padding(16.dp),
                            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                for ((title, text) in texts ?: emptyList()) {
                    item(key = title) {
                        var open by remember { mutableStateOf(false) }
                        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                            HorizontalDivider()
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(stringResource(title), Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                                TextButton(onClick = { open = !open }) { Text(stringResource(if (open) R.string.eu_licences_hide else R.string.eu_licences_show)) }
                            }
                            if (open) SelectionContainer {
                                Text(text, Modifier.padding(bottom = 12.dp), style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
                            }
                        }
                    }
                }
            }
        }
    }
}
