package com.eumeter.app.family

import android.content.Context
import android.content.Intent
import android.text.format.DateUtils
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.eumeter.common.EuApps
import com.eumeter.look.EuLabel
import com.eumeter.seam.EuSeam
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONArray

/**
 * THE BELL (Jim, 2026-11-18): "in that room I might never be notified by
 * anything, but if I actively want to check something there's a little icon
 * at the top, like the history button, that shows notifs since the session
 * started." The notification area as a drop-down on tap, never forced.
 *
 * A WINDOW onto eumessages' tray (its `tray` offer): read while shown, kept
 * nowhere in eumeter — eumeter still reads no notification itself. Absent
 * (eumessages missing, not following rooms, no tray kept): no bell at all.
 * Shown while eumessages holds anything, or something still waits.
 * Opening one hands it to eumessages, which opens it where it came from.
 */
object TrayBellModel {
    data class Item(val id: Long, val pkg: String, val app: String, val title: String, val text: String, val at: Long)
    data class State(val holding: String, val since: Long, val room: String, val items: List<Item>) {
        val shown: Boolean get() = holding != "none" || items.isNotEmpty()
    }

    /** Blocking: the tray now, or null when eumessages doesn't keep one. */
    fun read(ctx: Context): State? {
        val b = EuSeam.call(ctx, EuApps.EUMESSAGES, "tray") ?: return null
        val items = runCatching {
            val a = JSONArray(b.getString("items") ?: "[]")
            List(a.length()) { i ->
                val o = a.getJSONObject(i)
                Item(o.optLong("id"), o.optString("pkg"), o.optString("app").ifBlank { o.optString("pkg") }, o.optString("title"), o.optString("text"), o.optLong("at"))
            }
        }.getOrDefault(emptyList())
        return State(b.getString("holding") ?: "none", b.getLong("since"), b.getString("room").orEmpty(), items)
    }

    /** Hands one to eumessages, which opens it where it came from (explicit, signed-alike only). */
    fun open(ctx: Context, id: Long) = runCatching {
        ctx.startActivity(Intent().setClassName(EuApps.EUMESSAGES.androidPackage!!, "com.eumeter.eumessages.HeldActivity")
            .putExtra("id", id).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }.isSuccess

    /** eumessages' tray page. */
    fun openTray(ctx: Context) = runCatching {
        ctx.startActivity(Intent().setClassName(EuApps.EUMESSAGES.androidPackage!!, "com.eumeter.eumessages.HeldActivity")
            .putExtra("tray", true).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }.isSuccess

    fun clear(ctx: Context) { EuSeam.call(ctx, EuApps.EUMESSAGES, "trayClear") }
}

@Composable
fun TrayBell(tint: Color = MaterialTheme.colorScheme.onSurfaceVariant, size: Dp = 48.dp) {
    val ctx = LocalContext.current
    var state by remember { mutableStateOf<TrayBellModel.State?>(null) }
    var poke by remember { mutableIntStateOf(0) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(poke) {
        // read while eumeter is in front: every few seconds, cheaply
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                state = withContext(Dispatchers.IO) { TrayBellModel.read(ctx) }
                delay(4_000)
            }
        }
    }
    val s = state?.takeIf { it.shown } ?: return
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true; poke++ }, modifier = Modifier.size(size)) {
            Box {
                Icon(Icons.Outlined.Notifications, contentDescription = "Held notifications", tint = tint)
                if (s.items.isNotEmpty()) Surface(
                    shape = CircleShape, color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.align(Alignment.TopEnd).offset(x = 6.dp, y = (-4).dp),
                ) {
                    Text(
                        if (s.items.size > 99) "99+" else s.items.size.toString(),
                        fontSize = 9.sp, color = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.padding(horizontal = 4.dp),
                    )
                }
            }
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }, modifier = Modifier.widthIn(min = 260.dp, max = 340.dp).heightIn(max = 460.dp)) {
            val muted = MaterialTheme.colorScheme.onSurfaceVariant
            Text(
                when {
                    s.holding == "none" -> "Waiting from before"
                    s.since <= 0L -> "Waiting in the tray"
                    s.room.isNotBlank() -> "Since ${clock(ctx, s.since)} · ${s.room}"
                    else -> "Since ${clock(ctx, s.since)}"
                },
                style = MaterialTheme.typography.labelMedium, color = muted,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
            )
            if (s.items.isEmpty()) Text(
                "Nothing yet.", style = MaterialTheme.typography.bodyMedium, color = muted,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )
            for (it in s.items.take(60)) DropdownMenuItem(
                onClick = { open = false; TrayBellModel.open(ctx, it.id); poke++ },
                text = {
                    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(it.app, style = MaterialTheme.typography.labelSmall, color = muted, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(DateUtils.getRelativeTimeSpanString(it.at, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS).toString(), style = MaterialTheme.typography.labelSmall, color = muted)
                        }
                        if (it.title.isNotBlank()) Text(it.title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (it.text.isNotBlank()) Text(it.text, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                },
            )
            HorizontalDivider()
            DropdownMenuItem(text = { EuLabel("Open the tray") }, onClick = { open = false; TrayBellModel.openTray(ctx) })
            if (s.items.isNotEmpty()) DropdownMenuItem(text = { EuLabel("Clear") }, onClick = {
                open = false
                state = s.copy(items = emptyList())
                Thread { TrayBellModel.clear(ctx) }.start()
            })
        }
    }
}

private fun clock(ctx: Context, t: Long): String = android.text.format.DateFormat.getTimeFormat(ctx).format(java.util.Date(t))
