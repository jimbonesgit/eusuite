package com.eumeter.app.domain.usecase

import android.util.Log
import com.eumeter.app.data.local.dao.AudioDao
import com.eumeter.app.data.local.dao.HueDao
import com.eumeter.app.data.local.dao.NoteDao
import com.eumeter.app.data.local.dao.PulseDao
import javax.inject.Inject

/**
 * BLACK-HOLE rescue (app start): captures marked room-ONLY whose room has
 * NO ROW AT ALL, or was never recorded, are invisible on EVERY surface:
 * hidden from the general streams by the flag, absent from every room's
 * record because no room claims them. Jim's vanished home quick notes.
 * Releasing them (inRoomOnly = false, roomId kept as provenance) is
 * provably safe: there is no room they could belong to.
 *
 * A DELETED room is not a missing room. Its row is still there, its
 * captures are still its own (Jim, 2026-12-14: a deleted room's content
 * stays "tied to dead room and restorable") and they are in its record and
 * its folder. Until that day this also released the captures of every
 * tombstoned room, which pushed them into the general streams and the main
 * record; DeadRoomContentUseCase.tieCapturesBack takes those back.
 */
class RepairOrphanRoomCapturesUseCase @Inject constructor(
    private val noteDao: NoteDao,
    private val pulseDao: PulseDao,
    private val hueDao: HueDao,
    private val audioDao: AudioDao,
) {
    suspend operator fun invoke() {
        val released = noteDao.releaseOrphanRoomCaptures() +
            pulseDao.releaseOrphanRoomCaptures() +
            hueDao.releaseOrphanRoomCaptures() +
            audioDao.releaseOrphanRoomCaptures()
        if (released > 0) {
            Log.i("eumeter", "released $released orphan room-only capture(s) back to the general streams")
        }
    }

    companion object {
        /** Which room-only captures are orphans, for the four DAOs' release: no room named, or a room with no row. */
        const val ORPHAN_WHERE = "(roomId IS NULL OR roomId NOT IN (SELECT id FROM rooms))"
    }
}
