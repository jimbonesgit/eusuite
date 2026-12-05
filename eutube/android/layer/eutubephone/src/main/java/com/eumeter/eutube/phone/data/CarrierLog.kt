package com.eumeter.eutube.phone.data

import android.content.Context
import android.util.Log
import java.text.SimpleDateFormat
import java.util.ArrayDeque
import java.util.Date
import java.util.Locale

/**
 * The carrier's debug log (eutube/docs/remote.md §11): off until the person switches it on, on
 * the TV's "Remote control from eutube" screen or the phone's "Play on TV" screen. On, each step
 * of the carrier is one line in the system log under the tag [TAG] and in a short list kept in
 * memory that the screens can show and copy. Callers give it steps and the first characters of a
 * key's fingerprint; never a key, a code, a title or a media address.
 */
object CarrierLog {
    const val TAG = "eutube-carrier"
    private const val PREFS = "eutube_carrier"
    private const val KEY = "log"
    private const val KEPT = 300
    private val lines = ArrayDeque<String>()
    @Volatile private var on: Boolean? = null

    fun isOn(context: Context): Boolean = on ?: context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY, false).also { on = it }

    fun set(context: Context, value: Boolean) {
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY, value).apply()
        on = value
        if (!value) synchronized(lines) { lines.clear() }
    }

    /** A logger for one end ("tv" or "phone"). */
    fun of(context: Context, end: String): (String) -> Unit {
        val app = context.applicationContext
        return { line -> if (isOn(app)) add("$end: $line") }
    }

    private fun add(line: String) {
        Log.i(TAG, line)
        synchronized(lines) {
            lines.addLast(SimpleDateFormat("HH:mm:ss", Locale.US).format(Date()) + " " + line)
            while (lines.size > KEPT) lines.removeFirst()
        }
    }

    fun text(): String = synchronized(lines) { lines.joinToString("\n") }
}
