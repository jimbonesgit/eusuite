package com.eumeter.app.data.local.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * A ROOM: a separate homescreen you enter through a door panel on the main
 * grid. Each timed use is a [RoomSessionEntity] — enter (optionally answering
 * the room's start prompts), log anything inside on the room's own panel
 * pages, pause/resume freely, then save & end: the session is one compact
 * data point. Built for study/experiment data collection but deliberately
 * open-ended — users decide what a room means.
 *
 * [config] JSON keys (all optional, user-configurable):
 *  - "requireSession": does this room use sessions at all? ABSENT = true
 *    (rooms made before sessions became opt-in); new rooms are created with
 *    false. False = no session UI anywhere, no sessions/ folder in the
 *    room's backup, no start survey. Read through
 *    HomeViewModel.roomUsesSessions — never another inline optBoolean.
 *  - "sessionCleanSlate": a new session resets every metric in the room.
 *  - "startSurveyId": survey asked when a session begins (sessions only).
 *  - "captureScope": per capture kind — "super" | "room" | "both".
 *  - "personalRecord": an unshared room also woven into the main record.
 *  - "bannerColorHex": banner/indicator colour while inside or session active
 *  - "prompts": array of start prompts shown when a session begins. A prompt
 *    of the form "label: opt1|opt2|opt3" renders as a forced choice; anything
 *    else is a free-text field.
 */
@Entity(tableName = "rooms")
data class RoomEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val config: String = "{}",
    val createdAt: Long,
    val isArchived: Boolean = false,
    val deletedAt: Long? = null,
    /**
     * CONTAINMENT (James): the room this room lives INSIDE, by uid — null =
     * a top-level room. A room contains everything below it, exactly like a
     * folder: its folder physically holds its children's folders
     * (`rooms/A/rooms/B/`), so whoever can reach A's folder can reach B's,
     * and sharing B separately ADDS people who get only B. Audiences widen
     * downward; the transport's own folder permissions do the work.
     *
     * Stored as a UID, never a local id: parent and child rows arrive from
     * sync in arbitrary order, and a uid needs no resolution pass (unlike
     * startSurveyId) so a child can be inserted before its parent exists
     * locally without a broken foreign key.
     *
     * WRITE-ONCE at creation. Reparenting is deliberately not supported:
     * moving a room's folder means a copy-verify-delete across SAF/Drive/
     * WebDAV with no transactional primitive, and it could never revoke the
     * copy a member already synced from the old location.
     */
    val parentRoomUid: String? = null,
    /** Sync (SYNC_ENGINE_SPEC.md §3–4): stable row identity — immutable; every update path carries it from the stored row. */
    val uid: String = com.eumeter.app.domain.sync.SyncStamp.newUid(),
    /** Sync: last-edit stamp (HLC-lite) — bumped by the DAO write wrappers on every mutation. */
    val updatedAt: Long = com.eumeter.app.domain.sync.SyncStamp.now(),
    /** Sync: install id that produced the current version ("" = pre-sync legacy row). */
    val writerId: String = com.eumeter.app.domain.sync.SyncStamp.writerId,
)

/**
 * One timed use of a room. Active while [endedAt] is null; paused while
 * [pauseStartedAt] is non-null. Total paused time accumulates into
 * [pausedAccumMs] on resume, so elapsed = (end|now) - startedAt - paused.
 */
@Entity(
    tableName = "room_sessions",
    indices   = [Index("roomId")],
)
data class RoomSessionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val roomId: Long,
    val startedAt: Long,
    val endedAt: Long? = null,
    val pausedAccumMs: Long = 0,
    val pauseStartedAt: Long? = null,
    /** The finished pauses with their times, `[[start,end],…]` (core-sync SessionPauses; DB v42). Null for a
     *  session that was never paused, and for one from before the field: [pausedAccumMs] is then all there is. */
    val pauses: String? = null,
    /** Answers to the room's start prompts, as a JSON object {prompt: answer}. */
    val paramsJson: String? = null,
    val deletedAt: Long? = null,
    /** UTC offset (minutes) where the session STARTED. */
    val tzOffsetMin: Int? = com.eumeter.app.domain.currentTzOffsetMin(),
    /** IANA zone id at capture ("Asia/Tokyo") — lets displays name the zone
     *  ("JST") exactly instead of showing offset arithmetic. */
    val tzId: String? = com.eumeter.app.domain.currentTzId(),
    /** Sync (SYNC_ENGINE_SPEC.md §3–4): stable row identity — immutable; every update path carries it from the stored row. */
    val uid: String = com.eumeter.app.domain.sync.SyncStamp.newUid(),
    /** Sync: last-edit stamp (HLC-lite) — bumped by the DAO write wrappers on every mutation. */
    val updatedAt: Long = com.eumeter.app.domain.sync.SyncStamp.now(),
    /** Sync: install id that produced the current version ("" = pre-sync legacy row). */
    val writerId: String = com.eumeter.app.domain.sync.SyncStamp.writerId,
)

/**
 * The pause in progress closed at [now]: folded into the paused total and written down with its times.
 * A session that is not paused comes back as it is. Every way a pause ends (resume, save, discard, the
 * room being removed) goes through here, so no pause is ever known only as a total again.
 */
fun RoomSessionEntity.pauseClosed(now: Long): RoomSessionEntity {
    val at = pauseStartedAt ?: return this
    return copy(
        pauseStartedAt = null,
        pausedAccumMs = pausedAccumMs + (now - at).coerceAtLeast(0L),
        pauses = com.eumeter.app.domain.sync.SessionPauses.closed(pauses, at, now),
    )
}
