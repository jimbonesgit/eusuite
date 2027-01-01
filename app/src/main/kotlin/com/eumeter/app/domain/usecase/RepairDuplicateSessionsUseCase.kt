package com.eumeter.app.domain.usecase

import com.eumeter.app.data.local.dao.AudioDao
import com.eumeter.app.data.local.dao.HueDao
import com.eumeter.app.data.local.dao.MetricEntryDao
import com.eumeter.app.data.local.dao.NoteDao
import com.eumeter.app.data.local.dao.PulseDao
import com.eumeter.app.data.local.dao.RoomDao
import com.eumeter.app.data.local.entity.pauseClosed
import javax.inject.Inject

/**
 * Residue cleanup for the session double-start race (two rapid taps on
 * "Start session" both passed the no-active-session check while the
 * clean-slate resets ran between check and insert — minting TWIN sessions,
 * visible in-app and as duplicate session files in the backup; the race
 * itself is now closed by a mutex in HomeViewModel.startSession).
 *
 * Conservative by design, and planned by core-sync SessionTwins (tested
 * there): only rows THIS phone wrote are ever touched, judged per room and
 * writer — so another person's session running beside the person's own in
 * a shared room is never ended or discarded (Jim, 2026-11-20: sessions
 * "dont conflict, interfere or compete at all").
 *  - A session is tombstoned ONLY when it is provably a race artifact: same
 *    room and writer, started within 10 seconds of a kept session, and ZERO
 *    linked data (no entries, pulses, notes, hues or audio carry its id).
 *  - If this phone still has several ACTIVE sessions of its own in a room,
 *    the earliest keeps running and the later ones are ENDED (never
 *    deleted) — their data stays.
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
        val byId = sessions.associateBy { it.id }
        val plan = com.eumeter.app.domain.sync.SessionTwins.plan(
            sessions.map { com.eumeter.app.domain.sync.SessionTwins.Row(it.id, it.roomId, it.startedAt, it.endedAt, it.writerId, it.id in linkedIds) },
            com.eumeter.app.domain.sync.SyncStamp.writerId,
        )
        if (plan.isEmpty) return
        val now = System.currentTimeMillis()
        plan.discard.forEach { id -> byId[id]?.let { s -> roomDao.updateSession(s.copy(deletedAt = now, endedAt = s.endedAt ?: s.startedAt)) } }
        plan.end.forEach { id -> byId[id]?.let { s -> roomDao.updateSession(s.pauseClosed(now).copy(endedAt = now)) } }
    }
}
