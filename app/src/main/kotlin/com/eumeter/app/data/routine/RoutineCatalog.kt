package com.eumeter.app.data.routine

import com.eumeter.app.data.local.dao.DrawerDao
import com.eumeter.app.data.local.dao.MetricDao
import com.eumeter.app.data.local.dao.PanelDao
import com.eumeter.app.data.local.dao.RoomDao
import com.eumeter.app.data.local.dao.SurveyDao
import com.eumeter.app.data.local.entity.PanelEntity
import com.eumeter.app.domain.model.Metric
import com.eumeter.app.domain.repository.MetricRepository
import com.eumeter.app.domain.usecase.RoomSyncSupport
import com.eumeter.app.ui.label
import kotlinx.coroutines.flow.first
import javax.inject.Inject
import javax.inject.Singleton

/**
 * What a routine can point at, by uid — the GENERAL RECORD only
 * (docs/ROUTINES.md §5.3: rooms stay separate; R1 routines are general).
 * A metric any room owns (RoomSyncSupport.roomOwned) is never offered and
 * never written to, whatever a routine says.
 *
 * [choices] come in the order things LIVE (never alphabetical): home's
 * tiles page by page, row by row, column by column, compound tiles' insides
 * in their order; then each cabinet's tiles the same way; then whatever has
 * no tile, oldest first.
 */
@Singleton
class RoutineCatalog @Inject constructor(
    private val metricRepository: MetricRepository,
    private val metricDao: MetricDao,
    private val panelDao: PanelDao,
    private val roomDao: RoomDao,
    private val drawerDao: DrawerDao,
    private val surveyDao: SurveyDao,
) {
    data class Choice(
        val uid: String,
        val id: Long,
        val name: String,
        val type: Metric.InputType,
        /** Where it lives: "Home · page 1", a cabinet's name, "No tile". */
        val place: String,
        val metric: Metric,
    )

    data class SurveyChoice(val uid: String, val id: Long, val title: String)

    /** Metric id → owning room id, for every room-owned metric. */
    private suspend fun roomOwned(): Map<Long, Long> = runCatching {
        RoomSyncSupport.roomOwned(
            panelDao.getAllPanelsSuspend(), panelDao.getAllPanelMetricsSuspend(), metricDao.getAllLiveSuspend(),
            // every room with a row: a deleted room's metrics are not general either
            RoomSyncSupport.scopeRooms(roomDao.getAllRoomsForBackup()),
            drawers = drawerDao.getAllForBackup().filter { it.deletedAt == null },
        )
    }.getOrDefault(emptyMap())

    /** The live, unarchived GENERAL metric [uid] names, or null. */
    suspend fun generalMetric(uid: String?): Pair<Metric, String>? {
        if (uid.isNullOrBlank()) return null
        val e = metricDao.getAllLiveSuspend().firstOrNull { it.uid == uid } ?: return null
        val m = metricRepository.getMetricById(e.id) ?: return null
        if (m.isArchived) return null
        if (e.id in roomOwned()) return null
        return m to e.uid
    }

    suspend fun uidOf(metricId: Long): String? = metricRepository.getMetricUid(metricId)

    suspend fun survey(uid: String?): SurveyChoice? {
        if (uid.isNullOrBlank()) return null
        return surveyDao.getAllSurveys().firstOrNull { it.uid == uid && it.deletedAt == null }
            ?.let { SurveyChoice(it.uid, it.id, it.title) }
    }

    suspend fun surveys(): List<SurveyChoice> =
        surveyDao.getActiveSurveys().sortedBy { it.createdAt }.map { SurveyChoice(it.uid, it.id, it.title) }

    /** Every general metric a routine can use, in the order they live. */
    suspend fun choices(): List<Choice> {
        val metrics = metricRepository.observeActive().first().associateBy { it.id }
        val uids = metricDao.getAllLiveSuspend().associate { it.id to it.uid }
        val owned = roomOwned()
        val panels = panelDao.getAllPanelsSuspend()
        val links = panelDao.getAllPanelMetricsSuspend().groupBy { it.panelId }
        val kids = panels.filter { it.parentPanelId != null }.groupBy { it.parentPanelId }
        val drawers = drawerDao.getAllForBackup().filter { it.deletedAt == null }
        val drawerByUid = drawers.associateBy { it.uid }
        val out = LinkedHashMap<Long, Choice>()

        fun take(id: Long, place: String) {
            if (id in out || id in owned) return
            val m = metrics[id] ?: return
            val uid = uids[id] ?: return
            if (m.inputType == Metric.InputType.SPACER || m.inputType == Metric.InputType.WIDGET ||
                m.inputType == Metric.InputType.ROOM
            ) return
            out[id] = Choice(uid, id, m.label(), m.inputType, place, m)
        }
        fun walk(p: PanelEntity, place: String, depth: Int = 0) {
            if (depth > 12) return
            links[p.id].orEmpty().sortedBy { it.position }.forEach { take(it.metricId, place) }
            kids[p.id].orEmpty().sortedBy { it.positionInParent }.forEach { walk(it, place, depth + 1) }
        }
        val tops = panels.filter { it.parentPanelId == null && it.roomId == null }
        // Home: page, row, column.
        tops.filter { it.drawerUid == null }
            .sortedWith(compareBy({ it.gridPage }, { it.gridRow }, { it.gridCol }))
            .forEach { walk(it, "Home · page ${it.gridPage + 1}") }
        // Then each GENERAL cabinet (a room's cabinets are the room's), oldest first.
        fun chain(uid: String): String {
            val names = ArrayList<String>(); var cur = drawerByUid[uid]; var hops = 0
            while (cur != null && hops++ < 32) { names.add(0, cur.name.ifBlank { "Cabinet" }); cur = cur.parentUid?.let { drawerByUid[it] } }
            return names.joinToString(" › ")
        }
        tops.filter { it.drawerUid != null }
            .filter { RoomSyncSupport.cabinetOf(it.drawerUid!!, drawers)?.roomUid == null }
            .sortedWith(compareBy({ drawerByUid[it.drawerUid]?.createdAt ?: Long.MAX_VALUE }, { it.drawerUid }, { it.gridPage }, { it.gridRow }, { it.gridCol }))
            .forEach { walk(it, chain(it.drawerUid!!)) }
        // Then what has no tile at all, oldest first.
        metrics.values.sortedWith(compareBy({ it.createdAt }, { it.id })).forEach { take(it.id, "No tile") }
        return out.values.toList()
    }
}
