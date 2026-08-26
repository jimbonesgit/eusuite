package com.eumeter.app.domain.usecase

import com.eumeter.app.data.local.dao.PanelDao
import com.eumeter.app.data.local.dao.RoomDao
import com.eumeter.app.domain.model.MetricEntry
import com.eumeter.app.domain.repository.MetricRepository
import com.eumeter.app.ui.ActiveRoomStore
import javax.inject.Inject

class LogMetricEntryUseCase @Inject constructor(
    private val metricRepository: MetricRepository,
    private val activeRoomStore: ActiveRoomStore,
    private val roomDao: RoomDao,
    private val panelDao: PanelDao,
) {
    // Note on SURVEY metrics: completing a survey logs a binary companion entry
    // (valueBool = true, "survey entered") through here. These entries power
    // goals/colours/resets like any metric but are hidden from the log timeline —
    // the SurveyResponse row represents the sitting there.
    suspend operator fun invoke(
        metricId: Long,
        valueNumeric: Double? = null,
        valueInt: Long? = null,
        valueBool: Boolean? = null,
        valueText: String? = null,
        note: String? = null,
        /** Past timestamp for backfilled entries; null = now. */
        timestamp: Long? = null,
        /** True when entered after the fact (Log → add past entry). */
        isBackfill: Boolean = false,
        /** Comma-separated tags to store on the entry (standing notes ride
         *  their current period's tags onto every version row). */
        tags: String? = null,
        /** Standing notes: pin the new version row's uid so the editor can
         *  chain ancestry across its own saves. */
        uid: String? = null,
        /** Standing notes: uids of the version(s) this save was based on. */
        basedOnUids: String? = null,
    ): Long {
        // Session link: anything recorded live while a room with an active
        // session is being viewed BELONGS to that session — an explicit id,
        // never a time-window join. Backfills are deliberately exempt: they
        // describe the past, not this sitting. SUPER-ROOM panels are exempt
        // too: they are windows OUT of the room — their metric is general, so
        // recording through them is general recording, never session data.
        val sessionId = if (isBackfill) null else
            activeRoomStore.activeRoomId.value
                ?.takeIf { rid -> metricBelongsToRoom(metricId, rid) }
                ?.let { roomDao.getActiveSession(it)?.id }
        val entry = MetricEntry(
            metricId = metricId,
            timestamp = timestamp ?: System.currentTimeMillis(),
            valueNumeric = valueNumeric,
            valueInt = valueInt,
            valueBool = valueBool,
            valueText = valueText,
            note = note,
            isBackfill = isBackfill,
            sessionId = sessionId,
            tags = tags,
            uid = uid,
            basedOnUids = basedOnUids,
        )
        return metricRepository.insertEntry(entry)
    }

    /** True when [metricId] sits on any panel of [roomId] that is not a
     *  super-room window (resolved through compound parents). */
    private suspend fun metricBelongsToRoom(metricId: Long, roomId: Long): Boolean {
        val byId  = panelDao.getAllPanelsSuspend().associateBy { it.id }
        val links = panelDao.getAllPanelMetricsSuspend()
        fun roomOf(panelId: Long): Long? {
            var next = byId[panelId]
            var hops = 0
            while (true) {
                val cur = next ?: return null
                if (hops++ >= 12) return null
                val superWindow = runCatching {
                    org.json.JSONObject(cur.displayConfig).optBoolean("superRoom")
                }.getOrDefault(false)
                if (superWindow) return null
                cur.roomId?.let { return it }
                next = cur.parentPanelId?.let { byId[it] }
            }
        }
        return links.any { it.metricId == metricId && roomOf(it.panelId) == roomId }
    }
}
