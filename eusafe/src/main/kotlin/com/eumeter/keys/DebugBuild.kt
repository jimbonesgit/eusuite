package com.eumeter.keys

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/**
 * A DEBUGGABLE EUSAFE SAYS SO (2026-12-24, docs/EUSAFE.md §14.45). A debug build's private files, the vault's local
 * copy and the keys of quick unlock among them, can be read by anyone at a computer the phone is plugged into with
 * USB debugging on (`adb run-as`), and its memory can be looked into while the vault is open. Until this date
 * install-phone.sh put exactly such a build on a phone; it now puts on the build that is not debuggable. eusafe
 * refuses nothing because of it (a developer's own phone is theirs), and never hides it: one line across the top of
 * its own screen for as long as the build is one.
 */
object DebugBuild {
    const val WORDS = "Test build: with USB debugging on, a computer this phone is plugged into can read what this eusafe keeps. " +
        "Put eusafe on with install-phone.sh or euinstaller for the build that cannot be read so."

    /** What the top of eusafe's screen says; null for the build people are given. */
    fun words(debuggable: Boolean): String? = if (debuggable) WORDS else null

    fun words(context: android.content.Context): String? = words(context.applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE != 0)

    @Composable
    fun Banner(words: String) = SelectionContainer {
        Text(words, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onErrorContainer,
            modifier = Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.errorContainer).padding(horizontal = 12.dp, vertical = 6.dp))
    }
}
