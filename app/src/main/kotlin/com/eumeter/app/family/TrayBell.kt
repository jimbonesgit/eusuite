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
 * THE BELL (Jim, 2026-11-18): a history of notifications as a drop-down
 * on tap, never forced — across eumeter, room or not. What it keeps (off /
 * messages / everything) and whether notifications show anywhere else
 * ("only in the bell", always or in a room that asks) are eumessages'
 * settings; this is a WINDOW onto its `tray` offer: read while shown, kept
 * nowhere in eumeter — eumeter still reads no notification itself.
 *
 * ALWAYS THERE when eumessages is installed (Jim, 2026-11-19: "I expected
 * it at the top bar"); with the bell off it says so and offers Messages /
 * Everything right there (eumessages' `trayKeep`). Absent only without
 * eumessages. The count is what
 * came since the bell was last opened (only that moment is kept here). Asking
 * every few seconds is also the watchdog: eumessages wakes its listener when
 * asked, and the bell says so plainly when it still isn't hearing anything.
 * Opening one hands it to eumessages, which opens it where it came from.
 */
object TrayBellModel {
    data class Item(val id: Long, val pkg: String, val app: String, val title: String, val text: String, val at: Long)
    data class State(
        val keep: String, val onlyInBell: Boolean, val listening: Boolean, val granted: Boolean,
        val since: Long, val room: String, val items: List<Item>,
    ) {
        /** The bell keeps nothing now. */
        val off: Boolean get() = keep == "off" && !onlyInBell
    }

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("family-bell", Context.MODE_PRIVATE)
    /** When the bell was last opened on this phone: the count is what came after. */
    fun seenAt(ctx: Context): Long = prefs(ctx).getLong("seenAt", 0L)
    fun markSeen(ctx: Context) { prefs(ctx).edit().putLong("seenAt", System.currentTimeMillis()).apply() }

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
        return State(
            b.getString("keep") ?: "off", b.getBoolean("onlyInBell"), b.getBoolean("listening", true), b.getBoolean("granted", true),
            b.getLong("since"), b.getString("room").orEmpty(), items,
        )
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

    /** What the bell keeps (off | messages | all), set in eumessages. */
    fun keep(ctx: Context, what: String) { EuSeam.call(ctx, EuApps.EUMESSAGES, "trayKeep", what) }

    /** eumessages is on this phone (the bell then always shows, even before it answers). */
    fun installed(ctx: Context): Boolean = runCatching {
        ctx.packageManager.getPackageInfo(EuApps.EUMESSAGES.androidPackage!!, 0); true
    }.getOrDefault(false)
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
    val installed = remember { TrayBellModel.installed(ctx) }
    if (!installed) return
    // installed but not answering (an older eumessages, or not started yet): the bell still shows, and says so
    val s = state ?: TrayBellModel.State("off", false, listening = false, granted = true, since = 0L, room = "", items = emptyList())
    var open by remember { mutableStateOf(false) }
    var seenAt by remember { mutableStateOf(TrayBellModel.seenAt(ctx)) }
    val fresh = s.items.count { it.at > seenAt }
    val deaf = !s.listening || !s.granted
    Box {
        IconButton(onClick = { open = true; poke++; TrayBellModel.markSeen(ctx) }, modifier = Modifier.size(size)) {
            Box {
                Icon(Icons.Outlined.Notifications, contentDescription = "Notifications", tint = if (deaf) MaterialTheme.colorScheme.error else tint)
                if (fresh > 0) Surface(
                    shape = CircleShape, color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.align(Alignment.TopEnd).offset(x = 6.dp, y = (-4).dp),
                ) {
                    Text(
                        if (fresh > 99) "99+" else fresh.toString(),
                        fontSize = 9.sp, color = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.padding(horizontal = 4.dp),
                    )
                }
            }
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false; seenAt = TrayBellModel.seenAt(ctx) }, modifier = Modifier.widthIn(min = 260.dp, max = 340.dp).heightIn(max = 460.dp)) {
            val muted = MaterialTheme.colorScheme.onSurfaceVariant
            // eumessages isn't hearing notifications: said plainly, with the way to fix it
            if (deaf) DropdownMenuItem(
                onClick = { open = false; TrayBellModel.openTray(ctx) },
                text = {
                    Text(
                        if (!s.granted) "eumessages has no notification access, so nothing reaches the bell. Tap to open it."
                        else "eumessages isn't hearing notifications right now. Tap to open it, which usually wakes it.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error,
                    )
                },
            )
            Text(
                when {
                    s.onlyInBell && s.since > 0L && s.room.isNotBlank() -> "Only here since ${clock(ctx, s.since)} · ${s.room}"
                    s.onlyInBell -> "Notifications show only here"
                    else -> "Notifications"
                },
                style = MaterialTheme.typography.labelMedium, color = muted,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
            )
            // the bell keeps nothing: said, with the choice right here
            if (s.off) {
                Text(
                    "The bell keeps nothing yet. Keep a history of:",
                    style = MaterialTheme.typography.bodyMedium, color = muted,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                )
                DropdownMenuItem(text = { EuLabel("Messages") }, onClick = {
                    state = s.copy(keep = "messages"); Thread { TrayBellModel.keep(ctx, "messages") }.start(); poke++
                })
                DropdownMenuItem(text = { EuLabel("Everything, calls included") }, onClick = {
                    state = s.copy(keep = "all"); Thread { TrayBellModel.keep(ctx, "all") }.start(); poke++
                })
            } else if (s.items.isEmpty()) Text(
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
            DropdownMenuItem(text = { EuLabel("All of them in eumessages") }, onClick = { open = false; TrayBellModel.openTray(ctx) })
            if (s.items.isNotEmpty()) DropdownMenuItem(text = { EuLabel("Clear") }, onClick = {
                open = false
                state = s.copy(items = emptyList())
                Thread { TrayBellModel.clear(ctx) }.start()
            })
        }
    }
}

private fun clock(ctx: Context, t: Long): String = android.text.format.DateFormat.getTimeFormat(ctx).format(java.util.Date(t))
