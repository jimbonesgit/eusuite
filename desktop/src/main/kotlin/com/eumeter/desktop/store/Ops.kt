package com.eumeter.desktop.store

import com.eumeter.desktop.model.T
import com.eumeter.desktop.model.nowTz
import org.json.JSONObject

/**
 * Capture and edit operations — the desktop's equivalents of the Android
 * use-case layer, producing rows in the exact export shape (uid twins
 * included, so the phone's ingestion never has to guess a reference).
 */
object Ops {

    private fun JSONObject.stampCapture(): JSONObject {
        val (offMin, zone) = nowTz()
        put("timestamp", System.currentTimeMillis())
        put("tzOffsetMin", offMin)
        put("tzId", zone)
        return this
    }

    fun logPulse(store: DesktopStore, score: Int, note: String?, tags: String?): JSONObject =
        store.newRow(T.PULSES) {
            stampCapture()
            put("score", score.coerceIn(1, 100))
            if (!note.isNullOrBlank()) put("note", note.trim())
            if (!tags.isNullOrBlank()) put("tags", tags.trim())
            put("inRoomOnly", false)
        }

    /** A single word, caught as it came — its own note type, not a short note. */
    fun addWordNote(store: DesktopStore, word: String, tags: String?): JSONObject =
        store.newRow(T.NOTES) {
            stampCapture()
            put("text", word.trim())
            put("type", "WORD")
            if (!tags.isNullOrBlank()) put("tags", tags.trim())
            put("inRoomOnly", false)
        }

    /**
     * A recording that already exists in the folder's `audio/` directory.
     *
     * [fileName] is the bare name; the row stores `audio/<name>` exactly as
     * BACKUP_SPEC requires, so the JSON stays self-contained and the phone
     * resolves the file without guessing.
     */
    fun addAudio(
        store: DesktopStore,
        fileName: String,
        durationMs: Long,
        text: String?,
        tags: String?,
    ): JSONObject = store.newRow(T.AUDIO) {
        stampCapture()
        put("audioFile", "audio/$fileName")
        put("durationMs", durationMs)
        if (!text.isNullOrBlank()) put("text", text.trim())
        if (!tags.isNullOrBlank()) put("tags", tags.trim())
        put("inRoomOnly", false)
    }

    /** A colour capture. [colorArgb] is the packed ARGB the phone stores. */
    fun logHue(store: DesktopStore, colorArgb: Int, tags: String?): JSONObject =
        store.newRow(T.HUES) {
            stampCapture()
            put("colorArgb", colorArgb)
            if (!tags.isNullOrBlank()) put("tags", tags.trim())
            put("inRoomOnly", false)
        }

    fun addQuickNote(store: DesktopStore, text: String, tags: String?): JSONObject =
        store.newRow(T.NOTES) {
            stampCapture()
            put("text", text)
            put("type", "FREE_NOTE")
            if (!tags.isNullOrBlank()) put("tags", tags.trim())
            put("inRoomOnly", false)
        }

    /** One metric entry, exactly one value field set. */
    fun logEntry(
        store: DesktopStore,
        metric: JSONObject,
        valueNumeric: Double? = null,
        valueInt: Long? = null,
        valueBool: Boolean? = null,
        valueText: String? = null,
        note: String? = null,
    ): JSONObject = store.newRow(T.ENTRIES) {
        stampCapture()
        put("metricId", metric.optLong("id"))
        put("metricUid", metric.optString("uid"))
        valueNumeric?.let { put("valueNumeric", it) }
        valueInt?.let { put("valueInt", it) }
        valueBool?.let { put("valueBool", it) }
        valueText?.let { put("valueText", it) }
        if (!note.isNullOrBlank()) put("note", note.trim())
        put("isSummary", false)
        put("isReset", false)
        put("isBackfill", false)
    }

    /** Standing-note edit = APPEND a new version row (never rewrite history —
     *  the same append-only rule as the Obsidian write-back design).
     *  [parents] = the version(s) this text descends from — the loaded head
     *  plus any fork versions shown; listing a fork as a parent marks it
     *  reviewed (VersionGraph merge node). */
    fun appendStandingVersion(
        store: DesktopStore,
        metric: JSONObject,
        text: String,
        parents: List<String> = emptyList(),
        /** The entry's own title, logged with the version that carries it. */
        note: String? = null,
    ): JSONObject = store.newRow(T.ENTRIES) {
        stampCapture()
        put("metricId", metric.optLong("id"))
        put("metricUid", metric.optString("uid"))
        put("valueText", text)
        if (!note.isNullOrBlank()) put("note", note.trim())
        com.eumeter.app.domain.sync.VersionGraph.parentsCsv(parents)?.let { put("basedOnUids", it) }
        put("isSummary", false)
        put("isReset", false)
        put("isBackfill", false)
    }

    /**
     * Submit a standing note: log what stands, then clear it.
     *
     * Two rows, in order — the version being submitted (so the text is in
     * history under its own uid), then a reset boundary that clears the
     * note for the next entry. That is exactly what a period reset does
     * automatically; submitting is the manual form of the same act, which
     * is why the same isReset row marks it.
     */
    fun submitStandingNote(
        store: DesktopStore,
        metric: JSONObject,
        text: String,
        parents: List<String> = emptyList(),
        note: String? = null,
    ) {
        if (text.isNotBlank()) appendStandingVersion(store, metric, text, parents, note)
        store.newRow(T.ENTRIES) {
            stampCapture()
            put("metricId", metric.optLong("id"))
            put("metricUid", metric.optString("uid"))
            put("isSummary", false)
            put("isReset", true)
            put("isBackfill", false)
        }
    }
}
