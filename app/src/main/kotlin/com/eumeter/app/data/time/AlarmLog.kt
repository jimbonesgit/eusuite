package com.eumeter.app.data.time

import android.content.Context
import java.io.File

/**
 * THE ALARM LOG (James, 2026-10-27: an armed alarm put its screen up and
 * never made a sound — "make sure alarms ring when they're armed"). Every
 * step of a ring is written here, in plain words, so the next silent
 * alarm can be read rather than reasoned about: the signal arriving, the
 * sound chosen, the service starting (or Android refusing it), the player
 * succeeding or failing and why, the alarm volume and Do-Not-Disturb
 * state at that moment, the guard's checks, the answer. filesDir/alarm.log,
 * shared from Settings beside the freeze log; kept to ~200 KB.
 */
object AlarmLog {
    private const val NAME = "alarm.log"
    private const val MAX = 200_000
    private const val KEEP = 120_000
    private val fmt = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", java.util.Locale.US)

    @Synchronized
    fun append(context: Context, message: String) {
        runCatching {
            val f = File(context.filesDir, NAME)
            if (f.exists() && f.length() > MAX) {
                val tail = f.readText().takeLast(KEEP)
                f.writeText(tail.substringAfter('\n', tail))
            }
            f.appendText("${fmt.format(java.util.Date())} $message\n")
        }
        android.util.Log.i("eumeter-alarm", message)
    }

    /** The log's tail, for sharing. */
    fun tail(context: Context, chars: Int = 60_000): String =
        runCatching { File(context.filesDir, NAME).takeIf { it.exists() }?.readText()?.takeLast(chars) }
            .getOrNull() ?: ""

    /**
     * The log as it is SHARED: newest line first, the last [lines] lines.
     * Oldest-first put this morning at the far end of 60 000 characters, and
     * the receiving app cut the message long before it (James, 2026-11-17:
     * the share stopped two weeks short of the day he needed). Whatever a
     * target truncates now, it truncates the oldest part.
     */
    fun forSharing(context: Context, lines: Int = 400): String = newestFirst(tail(context, 200_000), lines)

    internal fun newestFirst(text: String, lines: Int): String =
        text.lineSequence().filter { it.isNotBlank() }.toList().takeLast(lines).asReversed().joinToString("\n")

    /** The sound state that decides whether a ring can be heard at all. */
    fun audioState(context: Context): String = runCatching {
        val am = context.getSystemService(Context.AUDIO_SERVICE) as android.media.AudioManager
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as android.app.NotificationManager
        val filter = when (nm.currentInterruptionFilter) {
            android.app.NotificationManager.INTERRUPTION_FILTER_ALL -> "dnd off"
            android.app.NotificationManager.INTERRUPTION_FILTER_PRIORITY -> "dnd priority"
            android.app.NotificationManager.INTERRUPTION_FILTER_ALARMS -> "dnd alarms-only"
            android.app.NotificationManager.INTERRUPTION_FILTER_NONE -> "dnd TOTAL SILENCE"
            else -> "dnd ?"
        }
        val ringer = when (am.ringerMode) {
            android.media.AudioManager.RINGER_MODE_SILENT -> "silent"
            android.media.AudioManager.RINGER_MODE_VIBRATE -> "vibrate"
            else -> "normal"
        }
        "alarm volume ${am.getStreamVolume(android.media.AudioManager.STREAM_ALARM)}/" +
            "${am.getStreamMaxVolume(android.media.AudioManager.STREAM_ALARM)}, ringer $ringer, $filter"
    }.getOrDefault("audio state unknown")
}
