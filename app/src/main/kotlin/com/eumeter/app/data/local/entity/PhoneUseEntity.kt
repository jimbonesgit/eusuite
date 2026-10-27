package com.eumeter.app.data.local.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * One raw phone-use event from Android's usage log: a screen-on stretch, an
 * unlock (start == end), or a stretch one app was in front. Kept OUT of
 * metric_entries on purpose (2026-10-22, James): a few hundred a day would
 * be ten times the whole record within a year, and every view that scans
 * entries would pay for it. Locked by nature — what the phone counted is
 * not edited — so it never merges; it travels as sealed daily files
 * (phone-use/<writer>/<date>.csv) on the main record only.
 */
@Entity(
    tableName = "phone_use",
    indices = [Index(value = ["kind", "pkg", "start"], unique = true), Index(value = ["end"])],
)
data class PhoneUseEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    /** "screen" | "unlock" | "app" */
    val kind: String,
    /** The app's package for "app"; "" otherwise. */
    val pkg: String = "",
    val start: Long,
    val end: Long,
    /** UTC offset (minutes) where it happened — the record's convention
     *  (TimeZoneUtils): the instant plus the clock it was lived on. */
    val tzOffsetMin: Int? = null,
    /** IANA zone id where it happened. */
    val tzId: String? = null,
)
