package com.eumeter.desktop.model

import org.json.JSONObject
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

/**
 * Row helpers over the export-shaped JSON rows the desktop works with
 * directly (field names identical to data.json — see BACKUP_SPEC.md).
 */

fun JSONObject.strOrNull(k: String): String? =
    if (has(k) && !isNull(k)) optString(k) else null

fun JSONObject.lngOrNull(k: String): Long? =
    if (has(k) && !isNull(k)) (opt(k) as? Number)?.toLong() else null

fun JSONObject.intOrNull(k: String): Int? =
    if (has(k) && !isNull(k)) (opt(k) as? Number)?.toInt() else null

val JSONObject.isLive: Boolean get() = isNull("deletedAt") || !has("deletedAt")

val JSONObject.rowUid: String get() = optString("uid")

val JSONObject.timestampMs: Long get() = lngOrNull("timestamp") ?: 0L

/** Local wall time AT THE RECORDED OFFSET when known — same honesty rule as
 *  the Android exports: never silently re-zone a capture. */
fun formatAt(epochMs: Long, tzOffsetMin: Int?, pattern: String = "yyyy-MM-dd HH:mm"): String {
    val zone: ZoneId = tzOffsetMin?.let { ZoneOffset.ofTotalSeconds(it * 60) }
        ?: ZoneId.systemDefault()
    return DateTimeFormatter.ofPattern(pattern)
        .format(Instant.ofEpochMilli(epochMs).atZone(zone))
}

fun dayKeyOf(epochMs: Long, tzOffsetMin: Int?): String = formatAt(epochMs, tzOffsetMin, "yyyy-MM-dd")

/** Current-capture timezone stamps for new rows. */
fun nowTz(): Pair<Int, String> {
    val z = ZonedDateTime.now()
    return (z.offset.totalSeconds / 60) to z.zone.id
}

fun tagsOf(row: JSONObject): List<String> =
    com.eumeter.ui.model.parseTags(row.strOrNull("tags"))

/** Tables the desktop UI models (export array names). */
object T {
    const val PULSES = "pulses"
    const val NOTES = "notes"
    const val HUES = "hues"
    const val AUDIO = "audioRecordings"
    const val METRICS = "metrics"
    const val ENTRIES = "metricEntries"
    const val ROOMS = "rooms"
    const val SESSIONS = "roomSessions"
    const val ANNOTATIONS = "annotations"
    const val SURVEYS = "surveys"
    const val QUESTIONS = "surveyQuestions"
    const val RESPONSES = "surveyResponses"
    const val ANSWERS = "answers"
    const val SURVEY_VERSIONS = "surveyVersions"

    /** When a metric's goal was introduced or changed. Nothing renders from
     *  it yet on either platform — it exists so that historical met/unmet
     *  can be honest later, which only works if the record was kept from
     *  the start. A goal edited on the desktop must therefore leave the same
     *  trail one edited on the phone does. */
    const val GOAL_HISTORY = "goalExprHistory"

    /** The tag vocabulary — an ordinary uid-keyed table since the phone's
     *  v35; before that its rows had no identity and could not sync. */
    const val TAGS = "tags"

    /** Filing cabinets and drawers (FILING_CABINET_SPEC.md §3): a
     *  parentless row is a cabinet; notes file into drawers by uid. */
    const val DRAWERS = "drawers"
}
