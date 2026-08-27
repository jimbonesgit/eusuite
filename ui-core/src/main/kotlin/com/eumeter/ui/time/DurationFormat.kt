package com.eumeter.ui.time

/** "02:03", "1:02:03" — the one duration format used across panels and data views. */
fun formatDurationSecs(secs: Long): String {
    val h = secs / 3600
    val m = (secs % 3600) / 60
    val s = secs % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%02d:%02d".format(m, s)
}
