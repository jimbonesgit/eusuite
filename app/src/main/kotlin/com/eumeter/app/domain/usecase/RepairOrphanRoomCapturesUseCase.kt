package com.eumeter.app.domain.usecase

import android.util.Log
import com.eumeter.app.data.local.dao.AudioDao
import com.eumeter.app.data.local.dao.HueDao
import com.eumeter.app.data.local.dao.NoteDao
import com.eumeter.app.data.local.dao.PulseDao
import javax.inject.Inject

/**
 * BLACK-HOLE rescue (app start): captures marked room-ONLY whose room is
 * gone — deleted along the way — or was never recorded are invisible on
 * EVERY surface: hidden from the general streams by the flag, absent from
 * every room's record because no living room claims them. Jim's vanished
 * home quick notes. Releasing them (inRoomOnly = false, roomId kept as
 * provenance) is provably safe: there is no room left they could belong to.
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
}
