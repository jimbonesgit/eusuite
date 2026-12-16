package com.eumeter.app.ui.util

import java.text.SimpleDateFormat
import java.util.Locale

/**
 * Shared date/time formatters used by Log + Home screens.
 *
 * [SimpleDateFormat] is not thread-safe so each call returns a fresh instance.
 * The cost is negligible on UI surfaces (once per recomposition / once per
 * day-string format).
 */
object DateFormatting {
    /** "EEEE, d MMMM" — e.g. "Sunday, 24 May". Used as day-grouping header. */
    fun dayFormat(): SimpleDateFormat =
        SimpleDateFormat("EEEE yyyy/MM/dd", Locale.getDefault())

    /** "HH:mm:ss" — e.g. "13:45:09". Used as per-entry timestamp. */
    fun timeFormat(): SimpleDateFormat =
        SimpleDateFormat("HH:mm:ss", Locale.getDefault())
}
