package com.eumeter.app.domain.usecase

import com.eumeter.app.data.local.dao.AudioDao
import com.eumeter.app.data.local.dao.HueDao
import com.eumeter.app.data.local.dao.MetricEntryDao
import com.eumeter.app.data.local.dao.NoteDao
import com.eumeter.app.data.local.dao.PulseDao
import com.eumeter.app.data.local.dao.RoomDao
import javax.inject.Inject

/**
 * Residue cleanup for the session double-start race (two rapid taps on
 * "Start session" both passed the no-active-session check while the
 * clean-slate resets ran between check and insert — minting TWIN sessions,
 * visible in-app and as duplicate session files in the backup; the race
 * itself is now closed by a mutex in HomeViewModel.startSession).
 *
 * Conservative by design:
 *  - A session is tombstoned ONLY when it is provably a race artifact: same
 *    room, started within 10 seconds of a kept session, and ZERO linked data
 *    (no entries, pulses, notes, hues or audio carry its id).
 *  - If a room somehow still has several ACTIVE sessions, the earliest keeps
 *    running and the later ones are ENDED (never deleted) — their data stays.
 */
class RepairDuplicateSessionsUseCase @Inject constructor(
    private val roomDao: RoomDao,
    private val metricEntryDao: MetricEntryDao,
    private val pulseDao: PulseDao,
    private val noteDao: NoteDao,
    private val hueDao: HueDao,
    private val audioDao: AudioDao,
) {
    suspend operator fun invoke() {
        val sessions = roomDao.getAllSessionsForBackup().filter { it.deletedAt == null }
        if (sessions.size < 2) return
        val linkedIds: Set<Long> = buildSet {
            // Ids only: loading every row (each note version's text
            // included) on every process start to collect these was a large
            // share of a cold start's heap.
            addAll(metricEntryDao.linkedSessionIds())
            addAll(pulseDao.linkedSessionIds())
            addAll(noteDao.linkedSessionIds())
            addAll(hueDao.linkedSessionIds())
            addAll(audioDao.linkedSessionIds())
        }
        val now = System.currentTimeMillis()
        val tombstoned = mutableSetOf<Long>()
        sessions.groupBy { it.roomId }.values.forEach { roomSessions ->
            val sorted = roomSessions.sortedBy { it.startedAt }
            var keptStart = Long.MIN_VALUE
            for (s in sorted) {
                if (s.startedAt - keptStart <= 10_000 && s.id !in linkedIds) {
                    roomDao.updateSession(
                        s.copy(deletedAt = now, endedAt = s.endedAt ?: s.startedAt),
                    )
                    tombstoned += s.id
                } else {
                    keptStart = s.startedAt
                }
            }
            // Invariant: at most one active session per room. Data survives —
            // later twins are ended, never removed.
            sorted.filter { it.id !in tombstoned && it.endedAt == null }
                .drop(1)
                .forEach { roomDao.updateSession(it.copy(endedAt = now)) }
        }
    }
}
