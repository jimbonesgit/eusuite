package com.eumeter.eumessages

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.eumeter.look.EuLabel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * HANDING A CALL OVER (shared/Calls.kt: routed, never carried). Every door
 * here is the owning app's own: the call notification's buttons while it is
 * up (answer, decline, back to the call, hang up, call back), the address
 * book's "Voice call in WhatsApp / Signal" entry (which does start the call),
 * the app's public link (which only opens the chat, said so), the dialer with
 * the number ready. eumessages never shows a call as happening in itself.
 */
object CallRoutes {
    /** One way to act on a call: its button's words, what it says under itself, and what it does (false = it did not open). */
    class Door(val label: String, val honest: String = "", val go: (Context) -> Boolean)

    /** What the person can do with this call now, the first being the one in plain sight. Reads the address book: off the main thread. */
    fun doors(context: Context, conv: Conv, c: Calls.Call): List<Door> {
        val app = appLabel(context, conv.pkg)
        val tok = c.tok
        val open = InboxService.callDoors(tok)
        fun press(which: Int) = { ctx: Context -> InboxService.pressCall(ctx, tok, which) }
        val launch = Door("Open $app") { ctx -> InboxService.open(ctx, conv.pkg, conv.key) }
        if (c.isRoom) {
            return listOfNotNull(
                Door("Open in $app", go = press(InboxService.OPEN)).takeIf { open[InboxService.OPEN] },
                c.link.takeIf { it.isNotBlank() }?.let { link -> Door("Open the channel in $app") { ctx -> view(ctx, link, conv.pkg) } },
                launch,
            ).distinctBy { it.label }.take(2)
        }
        if (c.state == Calls.RINGING && !c.out) return listOfNotNull(
            Door("Answer in $app", go = press(InboxService.ANSWER)).takeIf { open[InboxService.ANSWER] },
            Door("Decline", go = press(InboxService.DECLINE)).takeIf { open[InboxService.DECLINE] },
            Door("Open $app", go = press(InboxService.OPEN)).takeIf { open[InboxService.OPEN] && !open[InboxService.ANSWER] },
        )
        if (c.live) return listOfNotNull(
            Door("Back to the call in $app", go = press(InboxService.OPEN)).takeIf { open[InboxService.OPEN] },
            Door("Hang up", go = press(InboxService.HANG_UP)).takeIf { open[InboxService.HANG_UP] },
        ).ifEmpty { listOf(launch) }
        // over or missed: calling back, by the surest door there is
        val number = conv.addr
        val contact = if (number.isNotBlank()) Contacts.actions(context, number).firstOrNull {
            it.pkg == conv.pkg && !it.chat && (if (c.video) "Video" in it.label else "Voice" in it.label)
        } else null
        val way = Calls.callBack(conv.pkg, number, c)
        return listOfNotNull(
            Door("Call back in $app", go = press(InboxService.BACK)).takeIf { open[InboxService.BACK] },
            contact?.let { a -> Door("Call back in $app") { ctx -> runCatching { ctx.startActivity(Intent(a.intent).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess } },
            way?.let { w -> Door(w.label, w.honest) { ctx -> view(ctx, w.uri, conv.pkg) } },
            launch,
        ).distinctBy { it.label }.take(2)
    }

    /** Opens [uri] in the app it belongs to ([pkg]), else wherever the phone sends it; `tel:` opens the dialer with the number ready. */
    fun view(context: Context, uri: String, pkg: String): Boolean {
        val u = Uri.parse(uri)
        val base = if (u.scheme == "tel") Intent(Intent.ACTION_DIAL, u) else Intent(Intent.ACTION_VIEW, u)
        base.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (u.scheme != "tel" && runCatching { context.startActivity(Intent(base).setPackage(pkg)) }.isSuccess) return true
        return runCatching { context.startActivity(base) }.isSuccess
    }
}

/** A call in its conversation: one quiet line (who, what, when), with the owning app's door under it. */
@Composable
internal fun CallRow(store: Store, conv: Conv, m: Msg) {
    val c = m.call ?: return
    val context = LocalContext.current
    val chips = LocalChips.current
    val cs = MaterialTheme.colorScheme
    val version by store.version.collectAsState()
    var open by remember(m.id) { mutableStateOf(false) }
    // doors for a call going on, or missed, are in plain sight; for one that is over, under a tap (sleek until asked)
    val shown = c.live || c.state == Calls.MISSED || open
    val doors by produceState(emptyList<CallRoutes.Door>(), m.id, m.call, version, shown) {
        value = if (shown) withContext(Dispatchers.IO) { runCatching { CallRoutes.doors(context, conv, c) }.getOrDefault(emptyList()) } else emptyList()
    }
    val missed = c.state == Calls.MISSED
    val icon = when { c.isRoom -> Icons.Outlined.Headset; missed -> Icons.Outlined.PhoneMissed; c.video -> Icons.Outlined.Videocam; else -> Icons.Outlined.Call }
    Column(Modifier.fillMaxWidth().padding(vertical = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Row(Modifier.widthIn(max = 340.dp).clickable { open = !open }.padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, Modifier.size(18.dp), tint = if (missed) cs.error else if (c.live) cs.primary else cs.onSurfaceVariant)
            Spacer(Modifier.width(8.dp))
            val words = listOfNotNull(m.text, c.who.takeIf { conv.group && it.isNotBlank() && !c.isRoom }, clock(context, m.time).takeIf { !com.eumeter.look.EuClock.hidden }).joinToString(" · ")
            SelectionContainer { Text(words, style = MaterialTheme.typography.labelLarge, color = if (missed) cs.error else cs.onSurface, textAlign = TextAlign.Center) }
        }
        if (shown && doors.isNotEmpty()) {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                for (d in doors) TextButton(onClick = {
                    if (!d.go(context)) chips.say("${appLabel(context, conv.pkg)} didn't open from here.")
                }) { EuLabel(d.label) }
            }
            doors.firstOrNull()?.honest?.takeIf { it.isNotBlank() }?.let {
                Text(it, Modifier.widthIn(max = 320.dp).padding(horizontal = 16.dp), style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant, textAlign = TextAlign.Center)
            }
        }
    }
}
