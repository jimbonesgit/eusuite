package com.eumeter.ui.widget

import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import com.eumeter.common.EuApps
import com.eumeter.common.EuLink

/**
 * A TILE OF THE FAMILY WHOSE APP IS NOT ON THIS DEVICE, the same on both (docs/LAUNCHER_AND_ICONS.md §9). The tile
 * wears the app's own mark and name, faded as anything not available here is; a press says so in one line, and where
 * euinstaller is installed and there is such an app for this device, one more press opens its page there. Nothing is
 * opened or offered before the person presses.
 */
object FamilyTiles {
    fun there(app: EuApps.App, phone: Boolean): Boolean = if (phone) app.onPhone else app.onComputer

    /** What a press on such a tile says. */
    fun absent(app: EuApps.App, phone: Boolean): String = when {
        phone && there(app, true) -> "${app.name} isn't on this phone"
        phone -> "${app.name} is an app for computers. There is none for a phone."
        there(app, false) -> "${app.name} isn't installed on this computer"
        else -> "${app.name} is an app for phones. There is none for a computer."
    }

    /** The same in the tile's own settings. */
    fun inSettings(app: EuApps.App, phone: Boolean): String =
        if (there(app, phone)) absent(app, phone) + ". The tile opens it as soon as it is, with nothing to set up."
        else absent(app, phone) + " Choose below if the tile should open something else here."

    /** True when euinstaller can be asked for [app]'s page here: it is installed, and there is such an app for this device. */
    fun offered(app: EuApps.App, phone: Boolean, euinstallerHere: Boolean): Boolean =
        euinstallerHere && app != EuApps.EUINSTALLER && there(app, phone)

    /** [app]'s page in euinstaller, as a family link. */
    fun page(app: EuApps.App): EuLink = EuLink(EuApps.EUINSTALLER.name, "app", app.name)

    /**
     * The name a tile shows: a name the person gave always stands. A tile never named ("App", nothing), or one still
     * called by its app's own earlier name (euclock) or its name in capitals, says the app's name as it is today.
     */
    fun label(label: String, spec: WidgetSpec): String {
        if (spec.kind != WidgetKind.APP && spec.kind != WidgetKind.PROGRAM) return label
        val l = label.trim()
        val unnamed = l.isEmpty() || l == WidgetKind.APP.title || l == WidgetKind.PROGRAM.title
        if (!unnamed && EuApps.byName(l) == null) return label   // (asked for every tile: the common case is over here)
        // named for one app here and another there: only the one name both agree on
        val app = spec.familyOn(true) ?: return label
        if (app != spec.familyOn(false)) return label
        val own = unnamed || EuApps.everNamed(app.name).any { it.equals(l, ignoreCase = true) } ||
            (app == EuApps.EUHOME && l.equals("eulock", ignoreCase = true))   // euhome was eulock until 2026-10-29
        return if (own) app.name else label
    }
}

/** What a press on an absent app's tile says, with the one way to get it when there is one ([onPage] null: none). */
@Composable
fun FamilyAbsentDialog(app: EuApps.App, phone: Boolean, onPage: (() -> Unit)?, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        text = { SelectionContainer { Text(FamilyTiles.absent(app, phone), style = MaterialTheme.typography.bodyMedium) } },
        confirmButton = {
            if (onPage != null) TextButton(onClick = { onDismiss(); onPage() }) { Text("See it in euinstaller", maxLines = 1, softWrap = false) }
            else TextButton(onClick = onDismiss) { Text("OK") }
        },
        dismissButton = if (onPage == null) null else ({ TextButton(onClick = onDismiss) { Text("Close") } }),
    )
}
