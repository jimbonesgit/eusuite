package com.eumeter.app.ui.util

import android.content.Context
import android.media.RingtoneManager

/**
 * Play a named timer-completion sound.
 *
 * Supported values for [sound]:
 *  - "none"         — silent
 *  - "notification" — system default notification tone (short, gentle)
 *  - "alarm"        — system default alarm tone (louder)
 */
fun playTimerSound(context: Context, sound: String) {
    if (sound == "none") return
    val uri = when (sound) {
        "alarm" -> RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
        else    -> RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
    }
    try {
        RingtoneManager.getRingtone(context, uri)?.play()
    } catch (_: Exception) { }
}
