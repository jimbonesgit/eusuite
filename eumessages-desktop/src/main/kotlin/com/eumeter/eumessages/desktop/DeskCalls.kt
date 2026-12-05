package com.eumeter.eumessages.desktop

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Call
import androidx.compose.material.icons.outlined.Headset
import androidx.compose.material.icons.outlined.PhoneMissed
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.eumeter.eumessages.Calls
import com.eumeter.look.EuLabel

/**
 * A CALL HEARD ON THE DESKTOP'S BUS, handed over (shared Calls: routed, never
 * carried). A desktop notification's own buttons belong to the desktop's
 * notification service, not to eumessages, so a call is answered where it
 * rings: the door brings that program forward, or opens the program's own
 * page for that chat (WhatsApp Web's chat address, Discord's channel address)
 * in the browser the notification came from, else the person's default one.
 */
object DeskCallRoutes {
    /** The button's words, and what it says under itself when it does less than the words could suggest. */
    fun door(store: Store, c: Conv, call: Calls.Call): Pair<String, String> {
        val name = Sources.label(c.pkg)
        val exe = store.exeOf(c.pkg)
        val program = exe.isNotBlank() && !Sources.isBrowser(Note("", "", "", "", 0, exe = exe))
        val way = Calls.deskWay(c.pkg, c.addr, call)
        return when {
            call.live && !call.isRoom -> "Go to $name" to (if (call.state == Calls.RINGING && !call.out) "Answer it there: eumessages does not take calls." else "")
            call.isRoom -> (if (call.link.isNotBlank() && !program) "Open the channel in $name" else "Open $name") to ""
            program || way == null -> "Open $name" to ""
            else -> way.label to way.honest
        }
    }

    /** Brings the call's program forward, or opens its page for this chat. False = nothing could be opened. */
    fun go(store: Store, c: Conv, call: Calls.Call): Boolean {
        val exe = store.exeOf(c.pkg)
        val browser = exe.isNotBlank() && Sources.isBrowser(Note("", "", "", "", 0, exe = exe))
        // the program itself (not a browser tab): its window in front, where it rings and calls
        if (exe.isNotBlank() && !browser && Hand.open(store, c)) return true
        val way = Calls.deskWay(c.pkg, c.addr, call)
        if (way != null) {
            if (way.uri.startsWith("sgnl:")) return Hand.open(store, c)
            // in the browser the notification came from, else wherever this desktop opens web addresses
            if (browser && Hand.launch(Hand.command(exe) + way.uri)) return true
            if (Hand.launch(listOf("xdg-open", way.uri))) return true
        }
        return Hand.open(store, c)
    }
}

/** A call in its conversation: one quiet line, and the door to its program under it. */
@Composable
internal fun CallRow(store: Store, conv: Conv, m: Msg) {
    val call = m.call ?: return
    val chips = LocalChips.current
    val cs = MaterialTheme.colorScheme
    var open by remember(m.id) { mutableStateOf(false) }
    val shown = call.live || call.state == Calls.MISSED || open
    val missed = call.state == Calls.MISSED
    val icon = when { call.isRoom -> Icons.Outlined.Headset; missed -> Icons.Outlined.PhoneMissed; call.video -> Icons.Outlined.Videocam; else -> Icons.Outlined.Call }
    Column(Modifier.fillMaxWidth().padding(vertical = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Row(Modifier.widthIn(max = 520.dp).clickable { open = !open }.padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, Modifier.size(18.dp), tint = if (missed) cs.error else if (call.live) cs.primary else cs.onSurfaceVariant)
            Spacer(Modifier.width(8.dp))
            val words = listOfNotNull(m.text, call.who.takeIf { conv.group && it.isNotBlank() && !call.isRoom }, clock(m.time).takeIf { !com.eumeter.look.EuClock.hidden }).joinToString(" · ")
            SelectionContainer { Text(words, style = MaterialTheme.typography.labelLarge, color = if (missed) cs.error else cs.onSurface, textAlign = TextAlign.Center) }
        }
        if (shown) {
            val (label, honest) = remember(m.call, conv.addr) { DeskCallRoutes.door(store, conv, call) }
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(onClick = { if (!DeskCallRoutes.go(store, conv, call)) chips.say("Could not open ${Sources.label(conv.pkg)} from here.") }) { EuLabel(label) }
            }
            if (honest.isNotBlank()) Text(honest, Modifier.widthIn(max = 480.dp).padding(horizontal = 16.dp), style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant, textAlign = TextAlign.Center)
        }
    }
}
