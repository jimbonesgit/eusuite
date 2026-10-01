package com.eumeter.app.domain.sync

import java.util.Calendar
import java.util.GregorianCalendar
import java.util.TimeZone

/**
 * Working out WHEN an audio file from somewhere else was recorded, from
 * the two places a recorder leaves it: the container's own date tag and
 * the file's name. Pure — the caller reads the tag and the name, this
 * only interprets them — so the rules are testable without a device.
 */
object VoiceNoteTimes {

    /** [hasTime] false = the name held a date only; the time of day is a placeholder. */
    data class Found(val timestamp: Long, val hasTime: Boolean)

    // Digits on either side would mean the match is a slice of some longer
    // number (an epoch, a serial), not a date. The compact form allows three
    // more, because some recorders append the milliseconds.
    private val DASHED_WITH_TIME =
        Regex("""(?<!\d)(\d{4})-(\d{2})-(\d{2})[ _T-](\d{2})[.:-]?(\d{2})[.:-]?(\d{2})(?!\d)""")
    private val COMPACT_WITH_TIME =
        Regex("""(?<!\d)(\d{4})(\d{2})(\d{2})[ _T-]?(\d{2})(\d{2})(\d{2})(?:\d{3})?(?!\d)""")
    private val DASHED_DATE = Regex("""(?<!\d)(\d{4})-(\d{2})-(\d{2})(?!\d)""")

    /** The MP4/3GP creation tag as Android's retriever reports it: UTC, `yyyyMMdd'T'HHmmss.SSS'Z'`. */
    private val CONTAINER_DATE = Regex("""^(\d{4})(\d{2})(\d{2})T(\d{2})(\d{2})(\d{2})(?:\.\d+)?Z$""")

    /**
     * A date and time written in a file name, read as wall-clock time in
     * [zone] — recorders name files by the clock the person was living on.
     * Recognises `2024-03-09_142501`, `20240309_142501`, `2024-03-09 14.25.01`
     * and their near relatives; a bare `2024-03-09` gives local noon.
     */
    fun fromFileName(name: String, zone: TimeZone): Found? {
        for (re in listOf(DASHED_WITH_TIME, COMPACT_WITH_TIME)) {
            for (m in re.findAll(name)) {
                val (y, mo, d, h, mi, s) = m.destructured.toList().map { it.toInt() }
                at(zone, y, mo, d, h, mi, s)?.let { return Found(it, hasTime = true) }
            }
        }
        for (m in DASHED_DATE.findAll(name)) {
            val (y, mo, d) = m.destructured.toList().map { it.toInt() }
            at(zone, y, mo, d, 12, 0, 0)?.let { return Found(it, hasTime = false) }
        }
        return null
    }

    /**
     * The container's creation tag as an instant, or null when it is not
     * a full date. Music tags often hold just a year, and an MP4 written
     * without a clock reports 1904 (the format's epoch) — neither says
     * when anything was recorded.
     */
    fun fromContainerDate(raw: String?): Long? {
        val m = CONTAINER_DATE.matchEntire(raw?.trim() ?: return null) ?: return null
        val (y, mo, d, h, mi, s) = m.destructured.toList().map { it.toInt() }
        return at(TimeZone.getTimeZone("UTC"), y, mo, d, h, mi, s)
    }

    private operator fun <T> List<T>.component6(): T = this[5]

    /** The instant, or null when the numbers are not a real date and time. */
    private fun at(zone: TimeZone, y: Int, mo: Int, d: Int, h: Int, mi: Int, s: Int): Long? {
        if (y !in 1990..2100 || mo !in 1..12 || d < 1 || h > 23 || mi > 59 || s > 59) return null
        if (d > GregorianCalendar(y, mo - 1, 1).getActualMaximum(Calendar.DAY_OF_MONTH)) return null
        return GregorianCalendar(zone).apply {
            clear()
            set(y, mo - 1, d, h, mi, s)
        }.timeInMillis
    }
}
