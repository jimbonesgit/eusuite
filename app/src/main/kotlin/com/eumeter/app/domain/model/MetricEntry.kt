package com.eumeter.app.domain.model

data class MetricEntry(
    val id: Long = 0,
    val metricId: Long,
    val timestamp: Long,
    val valueNumeric: Double? = null,
    val valueInt: Long? = null,
    val valueBool: Boolean? = null,
    val valueText: String? = null,
    val note: String? = null,
    val editLockedAt: Long? = null,
    val isSummary: Boolean = false,
    /** Auto-written by ResetMetricsUseCase at each period boundary; never a real user entry. */
    val isReset: Boolean = false,
    /** Entered after the fact via the Log's "add past entry" flow — real data,
     *  but flagged so analysis can distinguish it from live-at-the-time logging. */
    val isBackfill: Boolean = false,
    /** Free-form comma-separated tags (annotation). */
    val tags: String? = null,
    /** Room session this entry was recorded during (explicit link; null = none). */
    val sessionId: Long? = null,
    /** UTC offset (minutes) of the place this was recorded. */
    val tzOffsetMin: Int? = com.eumeter.app.domain.currentTzOffsetMin(),
    /** IANA zone id at capture ("Asia/Tokyo"). */
    val tzId: String? = com.eumeter.app.domain.currentTzId(),
    /** Sync identity of the stored row (read path); on insert, a non-null
     *  value pins the new row's uid so callers can chain ancestry. */
    val uid: String? = null,
    /** Standing-note version ancestry — see MetricEntryEntity.basedOnUids. */
    val basedOnUids: String? = null,
    /** Read path only: which device wrote the current version ("" = this
     *  device pre-sync, or unknown). Never set by callers. */
    val writerId: String? = null,
    /** Read path only: the row's sync stamp. Monotonic per writer, so it
     *  settles which of two versions saved in the SAME millisecond is the
     *  later one — see VersionGraph. Never set by callers. */
    val updatedAt: Long = 0L,
)
