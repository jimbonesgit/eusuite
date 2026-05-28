package com.eumeter.app.ui.util

import android.content.Context
import android.media.RingtoneManager

/**
 * Play a named timer-completion sound.
 *
 * Supported values for [sound]:
 *  - "none"  — silent
 *  - "chime" — system default notification tone (short, gentle)
 *  - "bell"  — system default ringtone (calm, melodic)
 */
fun playTimerSound(context: Context, sound: String) {
    if (sound == "none") return
    val uri = when (sound) {
        "bell"  -> RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
        "chime" -> RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
        else    -> return
    }
    try {
        RingtoneManager.getRingtone(context, uri)?.play()
    } catch (_: Exception) { }
}

/** Labels shown in the timer sound picker UI, in order. */
val timerSoundOptions: List<Pair<String, String>> = listOf(
    "none"  to "None",
    "chime" to "Chime",
    "bell"  to "Bell",
)
