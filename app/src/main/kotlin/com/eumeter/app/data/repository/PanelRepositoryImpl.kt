package com.eumeter.app.data.repository

import com.eumeter.app.data.local.dao.MetricDao
import com.eumeter.app.data.local.dao.PanelDao
import com.eumeter.app.data.local.entity.PanelEntity
import com.eumeter.app.data.local.entity.PanelMetricEntity
import com.eumeter.app.domain.model.Metric
import com.eumeter.app.domain.model.Panel
import com.eumeter.app.domain.model.PanelWithMetrics
import com.eumeter.app.domain.repository.PanelRepository
import kotlinx.coroutines.flow.Flow
import androidx.room.withTransaction
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import javax.inject.Inject

class PanelRepositoryImpl @Inject constructor(
    private val panelDao: PanelDao,
    private val metricDao: MetricDao,
    private val db: com.eumeter.app.data.local.EumeterDatabase,
) : PanelRepository {

    // ONE CONSISTENT PICTURE, ALWAYS (James, 2026-11-09). This used to be a
    // `combine` of three table flows, and each table reported its change on
    // its own: after a transaction that rewrote every panel (a layout
    // adopted from another device) one emission carried the NEW panels with
    // the OLD links, so every nested panel looked empty for a frame — and a
    // rule that trusted the view deleted his "documents" drawer with its
    // twelve apps. Now the three flows are only the TRIGGER; on any change
    // the three tables are read together inside one transaction, so a
    // reader can never see a state the database never held.
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    override fun observePanelsWithMetrics(): Flow<List<PanelWithMetrics>> =
        kotlinx.coroutines.flow.merge(
            panelDao.observeAll().map { },
            panelDao.observeAllPanelMetrics().map { },
            metricDao.observeAll().map { },
        )
            .conflate()
            .mapLatest {
                db.withTransaction {
                    Triple(panelDao.getAllPanelsSuspend(), panelDao.getAllPanelMetricsSuspend(), metricDao.getAllLiveSuspend())
                }
            }
            .distinctUntilChanged()
            .map { (panels, joins, metrics) ->
            val metricMap = metrics.associate { entity ->
                entity.id to Metric(
                    id = entity.id,
                    name = entity.name,
                    // A kind this build does not know (a newer device's row) must
                    // not stop the home from opening: it reads as text.
                    inputType = Metric.InputType.fromStored(entity.inputType),
                    surveyId = entity.surveyId,
                    config = entity.config,
                    unit = entity.unit,
                    icon = entity.icon,
                    completeColorHex = entity.completeColorHex,
                    incompleteColorHex = entity.incompleteColorHex,
                    description = entity.description,
                    groupTag = entity.groupTag,
                    tags = entity.tags,
                    editLockMode = Metric.EditLockMode.fromStored(entity.editLockMode),
                    editGraceMinutes = entity.editGraceMinutes,
                    isArchived = entity.isArchived,
                )
            }
            val joinsByPanel = joins.groupBy { it.panelId }

            // Build a PanelWithMetrics shell (no latestEntries yet) for EVERY panel,
            // including child panels — the UseCase will enrich them with entry data.
            val allPwmById: Map<Long, PanelWithMetrics> = panels.associate { panelEntity ->
                val sortedJoins = joinsByPanel[panelEntity.id]?.sortedBy { it.position } ?: emptyList()
                val panelMetrics = sortedJoins
                    .mapNotNull { metricMap[it.metricId] }
                    .filter { !it.isArchived }
                val metricPositions = sortedJoins.associate { it.metricId to it.position }
                panelEntity.id to PanelWithMetrics(
                    panel           = panelEntity.toDomain(),
                    metrics         = panelMetrics,
                    metricPositions = metricPositions,
                )
            }

            // Recursively attach child panels, then return only top-level panels.
            panels.mapNotNull { panelEntity ->
                // Child panels are not independently visible on the home grid.
                if (panelEntity.parentPanelId != null) return@mapNotNull null

                val pwm = allPwmById[panelEntity.id] ?: return@mapNotNull null
                val childPanels = buildChildPanelsRecursive(panelEntity.id, allPwmById, panels)

                // A panel with no metrics, no children, and not a spacer or a
                // room door, a cabinet door or a drawer is hidden.
                val cfg = runCatching {
                    org.json.JSONObject(panelEntity.displayConfig)
                }.getOrDefault(org.json.JSONObject())
                val isSpacerPanel = cfg.optBoolean("spacer", false)
                val isRoomDoor    = cfg.optLong("roomDoorFor", -1L) > 0
                val isDrawerDoor  = cfg.optString("drawerDoorFor", "").isNotBlank()
                // An empty DRAWER ("New drawer") is deliberately empty: hidden
                // here, it was made and never seen (2026-11-17, emulator).
                val isDrawer      = cfg.optBoolean(com.eumeter.ui.model.DrawerPanel.KEY, false)
                if (pwm.metrics.isEmpty() && childPanels.isEmpty() && !isSpacerPanel && !isRoomDoor && !isDrawerDoor && !isDrawer) return@mapNotNull null

                pwm.copy(childPanels = childPanels)
            }
        }
            // Tree building over every panel/metric — off the main thread.
            .flowOn(kotlinx.coroutines.Dispatchers.Default)

    private fun buildChildPanelsRecursive(
        parentId      : Long,
        allPwmById    : Map<Long, PanelWithMetrics>,
        allEntities   : List<com.eumeter.app.data.local.entity.PanelEntity>,
    ): List<PanelWithMetrics> =
        allEntities
            .filter { it.parentPanelId == parentId }
            .sortedBy { it.positionInParent }
            .mapNotNull { childEntity ->
                val childPwm = allPwmById[childEntity.id] ?: return@mapNotNull null
                val grandChildren = buildChildPanelsRecursive(childEntity.id, allPwmById, allEntities)
                childPwm.copy(childPanels = grandChildren)
            }

    override suspend fun getPanelById(id: Long): Panel? =
        panelDao.getPanelById(id)?.toDomain()

    override suspend fun insertPanel(panel: Panel, metricIds: List<Long>): Long =
        panelDao.insertPanelWithMetrics(panel.toEntity(), metricIds)

    override suspend fun updatePanel(panel: Panel) {
        // A TILE'S BUILT GOAL KEEPS ITS HISTORY (docs/GOAL_LOGIC_SPEC.md Part 11),
        // by the metric rule (MetricRepositoryImpl.updateMetric): a row when the
        // goal is introduced or changed, nothing when it is removed. Only a
        // config that carries one is even parsed, so a move or a resize pays
        // nothing for this.
        if (panel.displayConfig.contains("panelGoalExpr")) {
            val newExpr = panelGoalJsonFrom(panel.displayConfig)
            if (newExpr != null && newExpr != panelGoalJsonFrom(panelDao.getPanelById(panel.id)?.displayConfig)) {
                runCatching {
                    db.goalExprHistoryDao().insertPanelHistory(
                        com.eumeter.app.data.local.entity.PanelGoalExprHistoryEntity(
                            panelId = panel.id, exprJson = newExpr, effectiveFrom = System.currentTimeMillis(),
                        ),
                    )
                }
            }
        }
        panelDao.updatePanel(panel.toEntity())
    }

    private fun panelGoalJsonFrom(displayConfig: String?): String? = runCatching {
        org.json.JSONObject(displayConfig ?: return null).optJSONObject("panelGoalExpr")?.toString()
    }.getOrNull()

    override suspend fun updatePanelMetrics(panelId: Long, metricIds: List<Long>) {
        val joins = metricIds.mapIndexed { index, metricId ->
            PanelMetricEntity(panelId, metricId, index)
        }
        panelDao.replacePanelMetrics(panelId, joins)
    }

    override suspend fun deletePanel(panel: Panel) =
        panelDao.deletePanel(panel.toEntity())

    override suspend fun childIsEmptyNow(childId: Long): Boolean = db.withTransaction {
        val live = metricDao.getAllLiveSuspend().filter { !it.isArchived }.map { it.id }.toSet()
        panelDao.getAllPanelMetricsSuspend().none { it.panelId == childId && it.metricId in live } &&
            panelDao.getAllPanelsSuspend().none { it.parentPanelId == childId }
    }

    override suspend fun nestPanelInside(childId: Long, parentId: Long) {
        val allPanels = panelDao.getAllPanelsSuspend()
        // NEVER INSIDE ITSELF: a panel nested in itself, or in anything it
        // holds, has no root left — the whole loop silently vanished from
        // the grid (2026-10-30, "a drawer with itself in it somehow").
        if (childId == parentId) return
        val parentOf = allPanels.associate { it.id to it.parentPanelId }
        var up: Long? = parentId; var hops = 0
        while (up != null && hops++ < 64) { if (up == childId) return; up = parentOf[up] }
        val allJoins  = panelDao.getAllPanelMetricsSuspend()
        val existingChildCount = allPanels.count { it.parentPanelId == parentId }
        val metricCount        = allJoins.count  { it.panelId == parentId }
        val position = metricCount + existingChildCount
        panelDao.updateParentPanelId(childId, parentId)
        panelDao.updatePositionInParent(childId, position)
    }

    override suspend fun detachChildPanel(childId: Long) {
        panelDao.updateParentPanelId(childId, null)
    }

    override suspend fun updateFolderOrder(
        parentId        : Long,
        metricPositions : List<Pair<Long, Int>>,
        childPositions  : List<Pair<Long, Int>>,
    ) {
        val joins = metricPositions.map { (metricId, pos) -> PanelMetricEntity(parentId, metricId, pos) }
        panelDao.updateFolderOrderBatch(parentId, joins, childPositions)
    }

    private fun com.eumeter.app.data.local.entity.PanelEntity.toDomain() = Panel(
        id               = id,
        gridCol          = gridCol,
        gridRow          = gridRow,
        gridColSpan      = gridColSpan,
        gridRowSpan      = gridRowSpan,
        gridPage         = gridPage,
        displayConfig    = displayConfig,
        sortOrder        = sortOrder,
        parentPanelId    = parentPanelId,
        positionInParent = positionInParent,
        roomId           = roomId,
        drawerUid        = drawerUid,
    )

    private fun Panel.toEntity() = com.eumeter.app.data.local.entity.PanelEntity(
        id               = id,
        gridCol          = gridCol,
        gridRow          = gridRow,
        gridColSpan      = gridColSpan,
        gridRowSpan      = gridRowSpan,
        gridPage         = gridPage,
        displayConfig    = displayConfig,
        sortOrder        = sortOrder,
        parentPanelId    = parentPanelId,
        positionInParent = positionInParent,
        roomId           = roomId,
        drawerUid        = drawerUid,
    )
}
