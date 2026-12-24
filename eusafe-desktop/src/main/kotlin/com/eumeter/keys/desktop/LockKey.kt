package com.eumeter.keys.desktop

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.FilterChip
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
import com.eumeter.keys.ui.Hint
import com.eumeter.keys.ui.Label
import com.eumeter.keys.ui.LockModel
import com.eumeter.keys.ui.Section

/**
 * THE LOCK AND UNLOCK KEY (docs/EUSAFE.md §14.35; Jim, 2026-12-23: "a keyboard shortcut for that would be cool").
 *
 * One combination, from anywhere on the computer: it locks eusafe when it is unlocked and brings up the small
 * unlock box when it is locked. A program cannot take a key from the whole desktop by itself under Wayland; the
 * desktop gives a key to a COMMAND, so the key runs `eusafe --toggle-lock`, which says one word to the running
 * eusafe on its family socket (or starts eusafe, in the tray and locked, with the box). The word carries no secret
 * and none is read from it: whoever runs the command can lock eusafe or make it ask, and nothing more.
 *
 * The route is quick find's ([GnomeKey]): on GNOME a custom shortcut in the desktop's own keyboard settings, written
 * only when the person chooses a key here and removed whole when they take it away. OFF until then, as quick
 * find's key is: it writes the person's desktop settings. Elsewhere the command is shown, to be given a key in that
 * desktop's own settings.
 *
 * THE DEFAULT, Super+Shift+L: beside the desktop's own Super+L (lock the screen), which it leaves alone. No schema
 * on a stock Ubuntu GNOME gives Super+Shift+L to anything (looked for in every installed schema's defaults,
 * 2026-12-23), and programs do not use the Super key for their own shortcuts, so it takes nothing from the window
 * in front (Ctrl+Shift+L would: editors use it). What the person's own desktop has given those keys since is looked
 * up before the key is set ([GnomeKey.usedBy]), and said.
 */
class LockShortcut(run: (List<String>) -> String? = FindShortcut::runTool, desktop: String = System.getenv("XDG_CURRENT_DESKTOP").orEmpty()) : GnomeKey(PATH, NAME, run, desktop) {
    /**
     * Give the key [binding]. Null: done. Else why not, for the person: something else has those keys (nothing was
     * changed), or the desktop's settings refused.
     */
    fun set(binding: String = BINDING, command: String = command()): String? {
        usedBy(binding)?.let { return "${words(binding)} already belongs to \"$it\" on this desktop. Nothing was changed: choose another, or free it in the computer's Settings, Keyboard." }
        return if (give(command, binding)) null else "The key couldn't be set: the desktop's settings refused. Nothing was changed."
    }

    companion object {
        const val PATH = "/org/gnome/settings-daemon/plugins/media-keys/custom-keybindings/eusafe-lock/"
        const val NAME = "eusafe lock or unlock"
        const val BINDING = "<Super><Shift>l"
        /** What is offered here; any other combination is set in the computer's own keyboard settings, where the shortcut is listed by [NAME]. */
        val CHOICES = listOf(BINDING, "<Control><Alt><Shift>l")

        fun command(): String = FindShortcut.command(SafeTray.ARG)
    }
}

/** Settings: the key, what it does, and what it cannot do. */
@Composable
fun LockKeySection(model: LockModel, shortcut: LockShortcut = remember { LockShortcut() }) {
    var tick by remember { mutableStateOf(0) }
    val gnome = remember { shortcut.gnome }
    val bound = remember(tick) { if (gnome) shortcut.bound() else null }
    Section("Lock and unlock key")
    Hint("One key combination, from anywhere on this computer: it locks eusafe when it is unlocked, and brings up the small unlock box when it is locked. " +
        "It never unlocks by itself: your passphrase is always typed into eusafe's own box. The same two are in the menu of eusafe's icon in the tray.")
    if (gnome) {
        Hint(if (bound != null) "Its key: ${GnomeKey.words(bound)}." else "No key yet. Choosing one writes a custom shortcut into this computer's keyboard settings; removing it takes that out again.")
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for (b in LockShortcut.CHOICES) FilterChip(selected = bound != null && GnomeKey.keys(bound) == GnomeKey.keys(b),
                onClick = { shortcut.set(b)?.let(model::fail); tick++ }, label = { Label(GnomeKey.words(b)) })
        }
        if (bound != null) {
            TextButton(onClick = { if (!shortcut.remove()) model.fail("The key couldn't be removed: the desktop's settings refused."); tick++ }) { Label("Remove the key") }
            Hint("Any other combination: the computer's Settings, Keyboard, View and Customise Shortcuts, Custom Shortcuts, where it is listed as \"${LockShortcut.NAME}\". " + GnomeKey.STAYS)
        }
    } else {
        Hint("This desktop gives eusafe no way to set a key by itself. To have one, give this command a shortcut in your desktop's keyboard settings:")
        SelectionContainer { Text(LockShortcut.command(), style = MaterialTheme.typography.bodyMedium, fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace) }
    }
}
