package com.eumeter.eumessages

import com.eumeter.look.EuLabel
import android.app.TimePickerDialog
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.text.format.DateFormat
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import com.eumeter.look.EuSwitch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Calendar
import java.util.Date

/** The colours to choose from, in one scrolling row; the first is "the family's own". */
@Composable
fun ColourRow(selected: String?, onSelect: (String?) -> Unit) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        for (hex in Swatches) {
            val on = (selected ?: "").equals(hex ?: "", ignoreCase = true)
            Box(
                Modifier.size(38.dp).clip(CircleShape)
                    .background(if (hex == null) FamilyAmber else parseColor(hex) ?: MaterialTheme.colorScheme.primary)
                    .then(if (on) Modifier.border(3.dp, MaterialTheme.colorScheme.onSurface, CircleShape) else Modifier)
                    .clickable { onSelect(hex) },
            )
        }
    }
}

/** A row of choices where exactly one is on (the same chips the inbox filters with). */
@Composable
private fun <T> Choice(options: List<Pair<String, T>>, selected: T, onSelect: (T) -> Unit) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for ((label, v) in options) Chip(label, null, v == selected) { onSelect(v) }
    }
}

@Composable
private fun Heading(text: String) { Text(text, style = MaterialTheme.typography.titleMedium) }
@Composable
private fun Sub(text: String) { Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
@Composable
private fun Label(text: String) { Spacer(Modifier.height(10.dp)); Text(text, style = MaterialTheme.typography.bodyMedium) }

/**
 * APPEARANCE, as eumeter has it: dark or light, a theme colour, a picture
 * behind everything — and what a place made of text adds: its size, how
 * close the rows sit, the shape of a message.
 */
@Composable
fun AppearanceSettings() {
    val context = LocalContext.current
    val look = LocalLook.current
    val scope = rememberCoroutineScope()
    fun set(change: (Look) -> Look) = Look.set(context, change)
    val chips = LocalChips.current
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    // read in no larger than a screen needs, and kept as eumessages' own copy
                    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
                    var sample = 1
                    while (maxOf(bounds.outWidth, bounds.outHeight) / sample > 2600) sample *= 2
                    val bmp = context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample }) } ?: return@runCatching false
                    Look.wallpaper(context).outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 88, it) }
                    true
                }.getOrDefault(false)
            }
            if (ok) set { it.copy(wallpaperAt = System.currentTimeMillis()) }
            // a file that is no picture, or could not be read: said, and the background stays as it was
            else chips.say("That picture couldn't be read, so the background is unchanged.")
        }
    }
    Column {
        Heading("Appearance")
        // the family's one theme control (eu-look); what is kept stays the number (Look.mode: 1 dark, 2 light, 0 as the device)
        com.eumeter.look.EuThemeRow(
            when (look.mode) { 1 -> com.eumeter.look.EuThemeChoice.DARK; 2 -> com.eumeter.look.EuThemeChoice.LIGHT; else -> com.eumeter.look.EuThemeChoice.SYSTEM },
            { c -> set { it.copy(mode = when (c) { com.eumeter.look.EuThemeChoice.DARK -> 1; com.eumeter.look.EuThemeChoice.LIGHT -> 2; com.eumeter.look.EuThemeChoice.SYSTEM -> 0 }) } },
        )
        Label("Theme colour")
        Sub("The family's amber, or your own. A conversation can also have a colour of its own, from its menu.")
        ColourRow(look.accent) { hex -> set { it.copy(accent = hex) } }
        com.eumeter.look.EuTonesRow(Modifier.padding(top = 6.dp))
        Label("Text size")
        Choice(listOf("Small" to 0.9f, "Standard" to 1f, "Large" to 1.15f, "Larger" to 1.3f), look.textScale) { v -> set { it.copy(textScale = v) } }
        Label("Rows")
        Choice(listOf("Roomy" to false, "Close" to true), look.compact) { v -> set { it.copy(compact = v) } }
        Label("Messages")
        Choice(listOf("Bubbles" to 0, "Squarer" to 1, "Plain lines" to 2), look.bubbles) { v -> set { it.copy(bubbles = v) } }
        Label("Picture behind")
        Sub(if (look.wallpaperAt == 0L) "None: the theme's plain background." else "A picture of yours, behind the inbox and every conversation.")
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = { pick.launch(arrayOf("image/*")) }, contentPadding = PaddingValues(0.dp)) { EuLabel(if (look.wallpaperAt == 0L) "Choose…" else "Change…") }
            if (look.wallpaperAt != 0L) {
                Spacer(Modifier.width(16.dp))
                TextButton(onClick = { Look.wallpaper(context).delete(); set { it.copy(wallpaperAt = 0) } }) { EuLabel("Remove") }
            }
        }
        if (look.wallpaperAt != 0L) {
            Sub("How far it is dimmed")
            Slider(value = look.wallpaperDim, onValueChange = { v -> set { it.copy(wallpaperDim = v) } }, valueRange = 0.3f..0.95f)
        }
        Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) { Text("Classic motion", style = MaterialTheme.typography.bodyMedium); Sub("Screens simply change, instead of sliding and fading into each other.") }
            EuSwitch(checked = !look.motion, onCheckedChange = { v -> set { it.copy(motion = !v) } })
        }
    }
}

/** Sending: the few seconds in which a message can still be taken back. */
@Composable
fun SendingSettings() {
    val context = LocalContext.current
    val look = LocalLook.current
    Column {
        Heading("Sending")
        Sub("Hold every message a few seconds before it goes, with Undo. To send one at a chosen time instead, use the clock beside Send.")
        Choice(listOf("At once" to 0, "5 s" to 5, "10 s" to 10, "30 s" to 30), look.holdSeconds) { v -> Look.set(context) { it.copy(holdSeconds = v) } }
    }
}

/**
 * ROUNDS: messages reach the person at the times they chose, not at the
 * sender's. (Three fixed rounds a day is the pattern that has been measured
 * to lower stress; hourly does little, and silence altogether backfires.)
 * A conversation set "always through" is never held.
 */
@Composable
fun RoundsSettings(store: Store, rounds: String, deliver: Boolean) {
    val context = LocalContext.current
    val times = rounds.split(',').map { it.trim() }.filter { it.isNotEmpty() }
    fun save(list: List<String>) { store.rounds = list.distinct().sorted().joinToString(","); Later.arm(context) }
    Column {
        Heading("Rounds")
        Sub(
            if (!deliver) "With “eumessages delivers the notifications” on, messages can be held and brought to you at times you choose."
            else if (times.isEmpty()) "Off: every message is notified as it arrives. Add times, and messages are held and brought to you then, in one notification. They are in the inbox all along; a conversation set “always through” is never held."
            else "Messages are held and brought to you at these times. They are in the inbox all along; a conversation set “always through” is never held."
        )
        if (deliver) Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            for (t in times) Chip("$t  ×", null, true) { save(times - t) }
            Chip("Add a time", null, false) {
                TimePickerDialog(context, { _, h, m -> save(times + "%02d:%02d".format(h, m)) }, 13, 0, DateFormat.is24HourFormat(context)).show()
            }
            if (times.isEmpty()) Chip("Three a day", null, false) { save(listOf("08:30", "13:00", "18:30")) }
        }
    }
}

/** The usual moments for "later", from now: only the ones still ahead. */
fun laterMoments(now: Long = System.currentTimeMillis()): List<Pair<String, Long>> {
    fun at(daysAhead: Int, hour: Int, weekday: Int? = null): Long = Calendar.getInstance().run {
        timeInMillis = now
        if (weekday != null) { while (get(Calendar.DAY_OF_WEEK) != weekday || timeInMillis <= now) add(Calendar.DAY_OF_YEAR, 1) } else add(Calendar.DAY_OF_YEAR, daysAhead)
        set(Calendar.HOUR_OF_DAY, hour); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        timeInMillis
    }
    return listOfNotNull(
        "In an hour" to now + 3600_000L,
        ("This evening" to at(0, 19)).takeIf { it.second - now > 3600_000L },
        "Tomorrow morning" to at(1, 8),
        "At the weekend" to at(0, 10, Calendar.SATURDAY),
    )
}

/** Asks the system's clock for a time; the next moment that time comes round is what is chosen. */
fun pickTime(context: Context, chosen: (Long) -> Unit) {
    val now = Calendar.getInstance()
    TimePickerDialog(context, { _, h, m ->
        val c = Calendar.getInstance().apply { set(Calendar.HOUR_OF_DAY, h); set(Calendar.MINUTE, m); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0) }
        if (c.timeInMillis <= System.currentTimeMillis()) c.add(Calendar.DAY_OF_YEAR, 1)
        chosen(c.timeInMillis)
    }, now.get(Calendar.HOUR_OF_DAY), now.get(Calendar.MINUTE), DateFormat.is24HourFormat(context)).show()
}

/** "Tomorrow 08:00", "Sat 10:00", "19:00" — a later moment, said shortly. */
/** [momentLabel] for a narrow place (a menu row beside its own name, "Tomorrow morning · 8:00"): the time alone
 *  today and tomorrow, else the weekday and the time. The long form cut the hour off the menu's rows. */
fun momentShort(context: Context, t: Long): String {
    val time = DateFormat.getTimeFormat(context).format(Date(t))
    val day = android.text.format.DateUtils.DAY_IN_MILLIS
    return if (android.text.format.DateUtils.isToday(t) || android.text.format.DateUtils.isToday(t - day)) time
    else DateFormat.format("EEE", t).toString() + " " + time
}

fun momentLabel(context: Context, t: Long): String {
    val time = DateFormat.getTimeFormat(context).format(Date(t))
    // the clock hidden (eu-look EuClock; docs/FAMILY_UI.md §15): the day, not the time (the chooser itself still names its times)
    if (com.eumeter.look.EuClock.hidden) return when {
        android.text.format.DateUtils.isToday(t) -> "later today"
        android.text.format.DateUtils.isToday(t - android.text.format.DateUtils.DAY_IN_MILLIS) -> "tomorrow"
        else -> DateFormat.format("EEE yyyy/MM/dd", t).toString()
    }
    return when {
        android.text.format.DateUtils.isToday(t) -> time
        android.text.format.DateUtils.isToday(t - android.text.format.DateUtils.DAY_IN_MILLIS) -> "tomorrow $time"
        else -> DateFormat.format("EEE yyyy/MM/dd", t).toString() + " " + time
    }
}

/**
 * ANSWER THIS LATER: the conversation leaves the mind now and comes back at
 * the chosen moment, with the line the person left themselves. Reading here
 * told the other side nothing, so putting it off is invisible to them. It
 * clears by itself when a reply is sent from here.
 */
@Composable
fun LaterDialog(store: Store, c: Conv, close: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    // the line being typed stays through a rotation
    var note by androidx.compose.runtime.saveable.rememberSaveable(c.id) { mutableStateOf(c.remindNote) }
    // ALSO AS AN EUMETER REMINDER (stage 7): with the conversation's link, so tapping it opens this thread.
    // eumeter asks the person the first time (CaptureActivity); remembered here as the last choice.
    val eumeterHere = remember { com.eumeter.seam.EuSeam.installed(context, com.eumeter.common.EuApps.EUMETER) }
    val laterPrefs = remember { context.getSharedPreferences("later", Context.MODE_PRIVATE) }
    var inEumeter by remember { mutableStateOf(eumeterHere && laterPrefs.getBoolean("inEumeter", false)) }
    val capture = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { }
    fun set(at: Long) {
        close()
        scope.launch(Dispatchers.IO) { store.setRemind(c.id, at, note.trim()); Later.arm(context) }
        laterPrefs.edit().putBoolean("inEumeter", inEumeter).apply()
        if (inEumeter && at > 0) runCatching {
            capture.launch(android.content.Intent().setClassName(com.eumeter.common.EuApps.EUMETER.androidPackage!!, "com.eumeter.app.family.CaptureActivity")
                .putExtra("text", listOf("Answer ${c.title.ifBlank { "this conversation" }}", note.trim()).filter { it.isNotBlank() }.joinToString(": "))
                .putExtra("at", at)
                .putExtra("link", threadLink(c).format()))
        }
    }
    AlertDialog(
        onDismissRequest = close,
        title = { Text("Answer later") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                if (c.remindAt > 0) Text("Set for ${momentLabel(context, c.remindAt)}.", Modifier.padding(bottom = 6.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
                OutlinedTextField(note, { note = it }, singleLine = true, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth(), placeholder = { Text("A word to yourself (optional)") })
                if (eumeterHere) Row(Modifier.fillMaxWidth().clickable { inEumeter = !inEumeter }.padding(top = 6.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                    Text("Also in eumeter's reminders", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                    EuSwitch(inEumeter, { inEumeter = it })
                }
                Spacer(Modifier.height(6.dp))
                for ((label, t) in laterMoments()) Row(Modifier.fillMaxWidth().clickable { set(t) }.padding(vertical = 11.dp)) {
                    Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                    Text(momentLabel(context, t), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Row(Modifier.fillMaxWidth().clickable { pickTime(context) { set(it) } }.padding(vertical = 11.dp)) { Text("Pick a time…", style = MaterialTheme.typography.bodyLarge) }
            }
        },
        confirmButton = { TextButton(close) { EuLabel("Cancel") } },
        dismissButton = { if (c.remindAt > 0) TextButton({ set(0) }) { EuLabel("Dealt with") } },
    )
}

@Composable
fun ColourDialog(store: Store, c: Conv, close: () -> Unit) {
    val scope = rememberCoroutineScope()
    AlertDialog(
        onDismissRequest = close,
        title = { Text("Colour") },
        text = {
            Column {
                Text("This conversation in a colour of its own: its messages, its tile on the grid.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                ColourRow(c.color.ifEmpty { null }) { hex -> close(); scope.launch(Dispatchers.IO) { store.setColor(c.id, hex ?: "") } }
            }
        },
        confirmButton = { TextButton(close) { EuLabel("Close") } },
    )
}
