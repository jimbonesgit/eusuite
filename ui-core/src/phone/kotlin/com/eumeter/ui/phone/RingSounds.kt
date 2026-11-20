package com.eumeter.ui.phone

import android.content.Context
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.unit.dp
import com.eumeter.look.EuLabel
import kotlinx.coroutines.launch
import org.json.JSONObject

// THE RING SOUND, ONE FOR THE FAMILY ON THE PHONE (Jim, 2026-11-20: "sound
// picker of course we want in euclock, with the random option like eumeter …
// dont want duplicating work").
//
// PHONE-ONLY SHARED SOURCE. ui-core/src/main is portable (desktop compiles it
// too) and ringtones are Android's, so this lives beside it in
// ui-core/src/phone, compiled AS SOURCE by every phone app that rings:
// eumeter (:app) and euclock. One sound vocabulary, one random pick, one
// picker row — the same words, order and behaviour in both apps.
//
//  - [AlarmSounds] / [alarmSoundUri]: MOVED HERE UNCHANGED from eumeter's
//    AlarmEngine.kt (2026-11-20) — eumeter's engine calls exactly the same
//    code it always did; only where it lives changed. euclock's own engine
//    (no eumeter on the phone) resolves its rings through the same object.
//  - [RingSoundRow]: MOVED HERE UNCHANGED from eumeter's ManageScreen.kt; the
//    preview player is passed in, because eumeter's (AlarmSoundPlayer) is
//    also its engine's fallback ring and stays where the engine is.
//  - [RingPreview]: a plain one-shot preview on the alarm stream, for an app
//    whose ring path has no player of its own to lend (euclock).

/**
 * Ring sound: a content URI string, or null for the system default alarm.
 * (The rest of the alarm vocabulary — AlarmSpec, parseAlarmSpecs, alarmsOn,
 * alarmMessage, alarmSnoozeMinutes, nextAlarmAt — is portable ui-core/time.)
 */
fun alarmSoundUri(config: String?): String? =
    runCatching { JSONObject(config ?: "{}").optString("alarmSound", "").ifBlank { null } }.getOrNull()

/** The alarm-sound setting's two named values; anything else is a sound URI. */
object AlarmSounds {
    /** Blank = RANDOM (Jim, 2026-09-24): a different system alarm sound
     *  each ring — "keep it dynamic and interesting". The default. */
    const val RANDOM = ""
    /** The phone's own default alarm tone — what blank used to mean. */
    const val SYSTEM = "system"

    /** Every system alarm sound as (title, uri). */
    fun library(context: Context): List<Pair<String, String>> = runCatching {
        val mgr = android.media.RingtoneManager(context).apply {
            setType(android.media.RingtoneManager.TYPE_ALARM)
        }
        val cursor = mgr.cursor
        buildList {
            while (cursor.moveToNext()) {
                add(
                    cursor.getString(android.media.RingtoneManager.TITLE_COLUMN_INDEX) to
                        mgr.getRingtoneUri(cursor.position).toString(),
                )
            }
        }
    }.getOrDefault(emptyList())

    /**
     * What THIS ring plays, as (uri, title): a random pick from the library
     * for the default, never the same sound twice running when there is a
     * choice; the phone's default tone for SYSTEM; else the chosen sound.
     * A null uri means the phone's default tone.
     */
    fun resolve(context: Context, config: String?, avoid: String? = null): Pair<String?, String> {
        val setting = alarmSoundUri(config) ?: RANDOM
        fun titleOf(uri: String?): String = runCatching {
            val u = uri?.let { android.net.Uri.parse(it) }
                ?: android.media.RingtoneManager.getDefaultUri(android.media.RingtoneManager.TYPE_ALARM)
            android.media.RingtoneManager.getRingtone(context, u)?.getTitle(context)
        }.getOrNull() ?: "alarm sound"
        return when (setting) {
            RANDOM -> {
                val lib = library(context)
                val pool = lib.filter { it.second != avoid }.ifEmpty { lib }
                pool.randomOrNull()?.let { (title, uri) -> uri to title } ?: (null to titleOf(null))
            }
            SYSTEM -> null to titleOf(null)
            // A CUSTOM SOUND: the URI handed to the ring is one this app can always
            // open — its own copy (RingSoundStore; a stored `eusound:` reference, or
            // an old picker URI already copied). Not on this phone: null, the
            // phone's default alarm, where the ring's chain would have landed.
            // Anything the new code can't place: exactly as before.
            else -> runCatching { RingSoundStore.forRing(context, setting) }.getOrNull()
                ?.let { (uri, title) -> uri to (if (uri == null) "${titleOf(null)} (custom sound not on this phone)" else title ?: "custom sound") }
                ?: (setting to titleOf(setting))
        }
    }

    /** The calm tone the create form used to pre-fill (Dvořák first) — kept
     *  only to recognise alarms still on that old default. */
    fun legacyCalmPick(context: Context): String? {
        val calm = listOf("dvorak", "dvořák", "sunrise", "dawn", "gentle", "calm", "peace", "soft",
                          "morning", "breeze", "ocean", "stream", "flutter", "awaken", "serene", "chime")
        val lib = library(context)
        return calm.firstNotNullOfOrNull { kw -> lib.firstOrNull { it.first.lowercase().contains(kw) } }?.second
    }
}


/**
 * A SOUND PREVIEW for the picker: one play on the ALARM stream (what the
 * ring itself uses), one at a time. eumeter passes its own AlarmSoundPlayer
 * instead, which doubles as its engine's fallback ring.
 */
object RingPreview {
    private var current: android.media.Ringtone? = null

    fun play(context: Context, soundUri: String?) {
        stop()
        val uri = soundUri?.takeIf { it.isNotBlank() }?.let { runCatching { android.net.Uri.parse(it) }.getOrNull() }
            ?: android.media.RingtoneManager.getDefaultUri(android.media.RingtoneManager.TYPE_ALARM)
            ?: return
        runCatching {
            android.media.RingtoneManager.getRingtone(context, uri)?.apply {
                audioAttributes = android.media.AudioAttributes.Builder()
                    .setUsage(android.media.AudioAttributes.USAGE_ALARM)
                    .setContentType(android.media.AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
                current = this
                play()
            }
        }
    }

    fun stop() {
        runCatching { current?.stop() }
        current = null
    }
}

/**
 * WHERE A PICKER'S CUSTOM FILES GO and which kept sounds it lists: this app's
 * own store by default (eumeter; euclock alone). euclock provides its
 * eumeter-aware library while eumeter is on the phone.
 */
val LocalRingSoundLibrary = androidx.compose.runtime.staticCompositionLocalOf<RingSoundLibrary> { OwnRingSounds }

/** The words for a sound setting, as the picker shows them ("Random", "Phone's default alarm", a title, "Custom sound"). */
fun ringSoundName(context: Context, sound: String, library: List<Pair<String, String>> = AlarmSounds.library(context)): String =
    if (sound.isBlank()) "Random"
    else if (sound == AlarmSounds.SYSTEM) "Phone's default alarm"
    else library.firstOrNull { it.second == sound }?.first
        ?: com.eumeter.common.SoundStore.parse(sound)?.let { RingSoundStore.title(context, it) ?: "Custom sound" }
        ?: runCatching {
            android.media.RingtoneManager.getRingtone(context, android.net.Uri.parse(sound))
                ?.getTitle(context)
        }.getOrNull() ?: "Custom sound"

/**
 * THE RING SOUND ROW — one picker for everything that rings (an alarm, a
 * timer's countdown): Random first (the default), the phone's default
 * alarm, its alarm-sound library with a preview on each pick, or a file.
 * The ✕ goes back to the default and puts the row back behind "More".
 * [preview] plays a sound once (null = the phone's default alarm);
 * [stopPreview] stops it.
 */
@Composable
fun RingSoundRow(
    sound      : String,
    onPick     : (String) -> Unit,
    onClear    : () -> Unit,
    preview    : (Context, String?) -> Unit = RingPreview::play,
    stopPreview: () -> Unit = RingPreview::stop,
    library    : RingSoundLibrary = LocalRingSoundLibrary.current,
) {
    Spacer(Modifier.height(4.dp))
    val soundContext = androidx.compose.ui.platform.LocalContext.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val pickLater by androidx.compose.runtime.rememberUpdatedState(onPick)   // for picks that land after a copy
    val systemSounds = remember { AlarmSounds.library(soundContext) }
    // THE CUSTOM SOUNDS KEPT (copies, RingSoundStore): this app's, or with
    // euclock the ones eumeter keeps too — one library in both pickers.
    var customsAsked by remember { mutableStateOf(0) }
    val customSounds by androidx.compose.runtime.produceState(emptyList<Pair<String, String>>(), library, customsAsked) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { runCatching { library.sounds(soundContext) }.getOrDefault(emptyList()) }
    }
    // A FILE IS COPIED where it rings (no grant to lose). Only when it can't be
    // read now does it fall back to what it always did: the URI with a grant.
    var keeping by remember { mutableStateOf(false) }
    val customSoundPicker = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            keeping = true
            scope.launch {
                val kept = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { runCatching { library.keep(soundContext, uri) }.getOrNull() }
                keeping = false
                if (kept != null) { pickLater(kept); customsAsked++ }
                else {
                    runCatching {
                        soundContext.contentResolver.takePersistableUriPermission(
                            uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION,
                        )
                    }
                    pickLater(uri.toString())
                }
            }
        }
    }
    // THE LAZY MIGRATION, on edit: a sound picked before the store that can
    // still be read is copied now and the form takes its reference (saved with
    // the edit; nothing changes unless it is saved). Unreadable: left as it is.
    androidx.compose.runtime.LaunchedEffect(sound) {
        if (sound.isBlank() || sound == AlarmSounds.SYSTEM || com.eumeter.common.SoundStore.isRef(sound)) return@LaunchedEffect
        if (systemSounds.any { it.second == sound }) return@LaunchedEffect
        if (!sound.startsWith("content://") && !sound.startsWith("file://")) return@LaunchedEffect
        val kept = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            runCatching { library.keep(soundContext, android.net.Uri.parse(sound)) }.getOrNull()
        }
        if (kept != null && kept != sound) {
            runCatching { RingSoundStore.library(soundContext).setAlias(sound, com.eumeter.common.SoundStore.parse(kept)!!) }
            pickLater(kept); customsAsked++
        }
    }
    /** Plays a kept sound: fetched where needed first, off the main thread; nothing when it can't be had. */
    fun previewCustom(setting: String) {
        scope.launch {
            val uri = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { runCatching { library.playable(soundContext, setting) }.getOrNull() }
            if (uri != null) preview(soundContext, uri)
        }
    }
    var soundMenuOpen by remember { mutableStateOf(false) }
    val currentSoundName = remember(sound, customSounds) {
        customSounds.firstOrNull { it.second == sound }?.first ?: ringSoundName(soundContext, sound, systemSounds)
    }
    Row(
        modifier          = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text  = "Ring sound",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.weight(1f))
        Box {
            TextButton(onClick = { soundMenuOpen = true; customsAsked++ }, enabled = !keeping) { EuLabel(if (keeping) "Copying…" else currentSoundName) }
            DropdownMenu(
                expanded         = soundMenuOpen,
                onDismissRequest = {
                    soundMenuOpen = false
                    stopPreview()
                },
            ) {
                // RANDOM FIRST — the default: a different alarm sound every
                // ring. The preview plays one of them.
                DropdownMenuItem(
                    text    = { EuLabel("Random") },
                    onClick = {
                        onPick(AlarmSounds.RANDOM)
                        preview(soundContext, systemSounds.randomOrNull()?.second)
                    },
                )
                DropdownMenuItem(
                    text    = { EuLabel("Phone's default alarm") },
                    onClick = {
                        onPick(AlarmSounds.SYSTEM)
                        // Preview exactly what the ring will do — alarm stream and all.
                        preview(soundContext, null)
                    },
                )
                systemSounds.forEach { (title, uri) ->
                    DropdownMenuItem(
                        text    = { EuLabel(title) },
                        onClick = {
                            onPick(uri)
                            preview(soundContext, uri)
                        },
                    )
                }
                // THE CUSTOM SOUNDS KEPT, newest first — the same library in eumeter and euclock
                customSounds.forEach { (title, setting) ->
                    DropdownMenuItem(
                        text    = { EuLabel(title) },
                        onClick = {
                            onPick(setting)
                            previewCustom(setting)
                        },
                    )
                }
                DropdownMenuItem(
                    text    = { EuLabel("Custom file…") },
                    onClick = {
                        soundMenuOpen = false
                        customSoundPicker.launch(arrayOf("audio/*"))
                    },
                )
            }
        }
        // Back to the default (random), and the sound back into More.
        IconButton(onClick = { onClear() }) {
            Icon(Icons.Outlined.Close, contentDescription = "Back to the default sound")
        }
    }
}
