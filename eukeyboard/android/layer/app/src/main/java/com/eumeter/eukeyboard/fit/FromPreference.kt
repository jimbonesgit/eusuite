// SPDX-License-Identifier: GPL-3.0-only
package com.eumeter.eukeyboard.fit

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.edit
import helium314.keyboard.keyboard.KeyboardSwitcher
import helium314.keyboard.latin.R
import helium314.keyboard.latin.settings.Settings
import helium314.keyboard.latin.utils.prefs
import helium314.keyboard.settings.preferences.Preference

/**
 * "Coming from", on Appearance and on the last page of the welcome: the choice ([EuFrom]), and under it, in plain words,
 * which settings are the person's own and stay; one press lets those follow too, one press brings them back.
 */
@Composable
fun FromPreference() {
    val prefs = LocalContext.current.prefs()
    var again by remember { mutableIntStateOf(0) }                       // read again after a press
    var open by rememberSaveable { mutableStateOf(false) }
    val now = remember(again) { EuFrom.of(prefs.getString(EuStart.PREF, null)) }
    val own = remember(again) { EuFrom.own(now, prefs.all) }
    val aside = remember(again) { !prefs.getString(EuFrom.PREF_ASIDE, null).isNullOrEmpty() }
    fun changed() { again++; KeyboardSwitcher.getInstance().setThemeNeedsReload() }
    Column {
        Preference(name = stringResource(R.string.eu_from_title), description = stringResource(name(now.id)), onClick = { open = true })
        if (now.id != EuFrom.NONE && own.isNotEmpty()) {
            val names = own.keys.map { named(it) }.distinct()
            SelectionContainer {
                Text(pluralStringResource(R.plurals.eu_from_own, names.size, names.size, names.joinToString(", ")),
                    Modifier.padding(horizontal = 16.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            TextButton(onClick = { EuFrom.follow(prefs, own); changed() }, modifier = Modifier.padding(start = 4.dp)) { Text(stringResource(R.string.eu_from_follow)) }
        }
        if (aside) TextButton(onClick = { EuFrom.undo(prefs); changed() }, modifier = Modifier.padding(start = 4.dp)) { Text(stringResource(R.string.eu_from_undo)) }
    }
    if (open) AlertDialog(
        onDismissRequest = { open = false },
        confirmButton = { TextButton(onClick = { open = false }) { Text(stringResource(android.R.string.ok)) } },
        title = { Text(stringResource(R.string.eu_from_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(stringResource(R.string.eu_from_choose), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                for (o in EuFrom.ALL) Row(
                    Modifier.fillMaxWidth().clickable { if (o.id != now.id) { prefs.edit { putString(EuStart.PREF, o.id) }; changed() } }.padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(selected = o.id == now.id, onClick = null, modifier = Modifier.padding(end = 12.dp))
                    Column {
                        Text(stringResource(name(o.id)), style = MaterialTheme.typography.bodyLarge)
                        Text(stringResource(about(o.id)), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        if (!o.measured) Text(stringResource(R.string.eu_from_remembered), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        },
    )
}

private fun name(id: String) = when (id) {
    EuFrom.GBOARD -> R.string.eu_from_gboard; EuFrom.SAMSUNG -> R.string.eu_from_samsung; EuFrom.SWIFTKEY -> R.string.eu_from_swiftkey
    EuFrom.IPHONE -> R.string.eu_from_iphone; EuFrom.HELIBOARD -> R.string.eu_from_heliboard; else -> R.string.eu_from_none
}
private fun about(id: String) = when (id) {
    EuFrom.GBOARD -> R.string.eu_from_gboard_about; EuFrom.SAMSUNG -> R.string.eu_from_samsung_about; EuFrom.SWIFTKEY -> R.string.eu_from_swiftkey_about
    EuFrom.IPHONE -> R.string.eu_from_iphone_about; EuFrom.HELIBOARD -> R.string.eu_from_heliboard_about; else -> R.string.eu_from_none_about
}

/** A setting by the name its own page gives it. */
@Composable
private fun named(key: String): String = stringResource(when {
    key == Settings.PREF_SHOW_NUMBER_ROW -> R.string.number_row
    key == Settings.PREF_SHOW_EMOJI_KEY -> R.string.show_emoji_key
    key == Settings.PREF_SHOW_HINTS -> R.string.show_hints
    key == Settings.PREF_POPUP_KEYS_ORDER -> R.string.popup_order
    key == Settings.PREF_POPUP_KEYS_HINT_ORDER -> R.string.hint_source
    key == Settings.PREF_SPACE_HORIZONTAL_SWIPE -> R.string.show_horizontal_space_swipe
    key == Settings.PREF_DELETE_SWIPE -> R.string.delete_swipe
    key == Settings.PREF_POPUP_ON -> R.string.popup_on_keypress
    key == Settings.PREF_VIBRATE_ON -> R.string.vibrate_on_keypress
    key == Settings.PREF_SOUND_ON -> R.string.sound_on_keypress
    key.startsWith(Settings.PREF_BOTTOM_PADDING_SCALE_PREFIX) -> R.string.prefs_bottom_padding_scale
    key.startsWith(Settings.PREF_KEY_GAP_SCALE_PREFIX) -> R.string.prefs_key_gap_scale
    key.startsWith(Settings.PREF_SIDE_PADDING_SCALE_PREFIX) -> R.string.prefs_side_padding_scale
    key.startsWith(Settings.PREF_BOTTOM_ROW_SCALE_PREFIX) -> R.string.prefs_bottom_row_scale
    key.startsWith(Settings.PREF_LAYOUT_PREFIX) -> R.string.settings_screen_secondary_layouts
    else -> R.string.prefs_keyboard_height_scale
})
