package com.eumeter.eumessages.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import com.eumeter.look.EuLabel

/**
 * THE EMPTY INBOX, FIRST RUN (docs/USABILITY_2026-11-21.md F4, U27: it said
 * "No messages yet." beside "Listening…" and showed no way on). The ways
 * messages get here, each with how it stands right now and its own next
 * step. Nothing is required: every row can be left, "Not now" puts the card
 * away, and "Ways to get messages here" under the plain empty line brings it
 * back. What each row does is exactly what Settings does for it.
 */
@Composable
internal fun FirstRun(store: Store, bus: Bus?, link: Link?, new: () -> Unit, settings: () -> Unit) {
    val v by store.version.collectAsState()
    val c = MaterialTheme.colorScheme
    val hidden = remember(v) { store.pref(HIDDEN) == "1" }
    if (hidden) {
        Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
            Text("No messages yet.", color = c.onSurfaceVariant, style = MaterialTheme.typography.bodyLarge)
            TextButton({ store.setPref(HIDDEN, "") }) { EuLabel("Ways to get messages here") }
        }
        return
    }
    Box(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp)) {
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(c.surfaceContainerHigh).padding(start = 14.dp, end = 6.dp, top = 14.dp, bottom = 6.dp)) {
            Text("Nothing has arrived yet", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(4.dp))
            Text("Messages get here by any of these. Each is yours to set up or leave; all of them are in Settings too.",
                Modifier.padding(end = 8.dp), style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant)
            Spacer(Modifier.height(8.dp))
            if (bus != null) Way(
                "This computer's notifications",
                if (remember(v) { bus.listening }) "Listening. What Signal or a WhatsApp Web tab shows the desktop arrives here by itself."
                else "Not listening" + (bus.trouble.takeIf { it.isNotBlank() }?.let { ": $it" } ?: "."),
            )
            if (link != null) Way(
                "Your phone",
                remember(v) { link.status }.ifBlank { "Not linked. Over Bluetooth, this computer shows what the phone's eumessages hears, and the phone sends what you write here." },
                if (link.chosen) "Open settings" else "Set up", settings,
            )
            link?.own?.let { own ->
                for (k in listOf(own.whatsapp, own.signal)) {
                    val name = Sources.label(k.pkg)
                    Way(
                        "$name on this computer",
                        ownState(k, v).ifBlank { "Not linked. Press Link: $name's own window opens here and shows a code. Scan it with your phone ($name › Settings › Linked devices). When your chats appear, close that window." },
                        when { !k.possible -> null; k.on -> "Open its window"; else -> "Link" }, { k.link() },
                    )
                }
            }
            Way("Write first", "Start a conversation yourself (Ctrl+N).", "New", new)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton({ store.setPref(HIDDEN, "1") }) { EuLabel("Not now") }
            }
        }
    }
}

private const val HIDDEN = "firstRun.hidden"

/** One way messages get here: its name, how it stands now (selectable, as all shown text), and its step when it has one. */
@Composable
private fun Way(name: String, state: String, action: String? = null, act: () -> Unit = {}) {
    val c = MaterialTheme.colorScheme
    HorizontalDivider(Modifier.padding(end = 8.dp), color = c.outlineVariant)
    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(name, style = MaterialTheme.typography.bodyLarge)
            SelectionContainer { Text(state, style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant) }
        }
        if (action != null) TextButton(act) { EuLabel(action) } else Spacer(Modifier.padding(end = 8.dp))
    }
}

/** How one of eumessages' own messengers stands, in the words Settings uses; "" = never linked. [v] = the store's tick (re-read when it moves). */
@Composable
internal fun ownState(k: Own.Kept, v: Int): String = remember(v, k.linking, k.ready, k.running, k.trouble) {
    when {
        !k.possible -> if (k.pkg == Sources.WHATSAPP) "needs eubrowser installed" else "needs Signal installed"
        k.linking -> "its window is open on this screen. On your phone: ${Sources.label(k.pkg)} › Settings › Linked devices, and scan the code it shows. When your chats appear, close that window"
        k.ready -> "linked"
        k.on && k.running -> "starting, or not signed in yet"
        // the person asked for it and it did not come up: why, not just "not running"
        k.on && k.trouble.isNotBlank() -> k.trouble
        k.on -> "not running"
        else -> ""
    }
}
