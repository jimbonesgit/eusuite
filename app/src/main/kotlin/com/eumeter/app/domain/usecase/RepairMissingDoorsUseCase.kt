package com.eumeter.app.domain.usecase

import com.eumeter.app.data.local.dao.PanelDao
import com.eumeter.app.data.local.dao.RoomDao
import com.eumeter.app.data.local.entity.PanelEntity
import com.eumeter.app.ui.components.grid.GRID_COLUMNS
import org.json.JSONObject
import javax.inject.Inject

/**
 * Door derivation for rooms that ARRIVE THROUGH SYNC ([roomIds] — the rooms
 * ingestion just inserted): layout is device-local, so a foreign room needs
 * a door created here, in the same shape the create-room flow makes and the
 * same free-slot style as [RepairArchiveInvariantUseCase].
 *
 * SCOPED DELIBERATELY: this must never run over ALL rooms. A user who
 * removes a room's door from the home grid has made a layout choice — an
 * unscoped version of this repair ran at startup and resurrected every such
 * door on every app open ("I keep deleting rooms and they come back").
 * The never-auto-removed invariant binds the APP's automatic behavior, not
 * the user's hands.
 */
class RepairMissingDoorsUseCase @Inject constructor(
    private val roomDao: RoomDao,
    private val panelDao: PanelDao,
) {
    suspend operator fun invoke(roomIds: Collection<Long>): Int {
        if (roomIds.isEmpty()) return 0
        val rooms = roomDao.getAllRoomsForBackup()
            .filter { it.id in roomIds && it.deletedAt == null && !it.isArchived }
        if (rooms.isEmpty()) return 0
        val panels = panelDao.getAllPanelsSuspend()
        val doored = panels.mapNotNull { p ->
            runCatching { JSONObject(p.displayConfig).optLong("roomDoorFor", -1L) }
                .getOrDefault(-1L).takeIf { it > 0 }
        }.toSet()
        val missing = rooms.filter { it.id !in doored }
        if (missing.isEmpty()) return 0

        // Free-slot search over the main home grid's first page.
        val occupied = mutableSetOf<Pair<Int, Int>>()
        panels.filter { it.roomId == null && it.parentPanelId == null && it.gridPage == 0 }
            .forEach { p ->
                for (r in 0 until p.gridRowSpan)
                    for (c in 0 until p.gridColSpan)
                        occupied.add((p.gridCol + c) to (p.gridRow + r))
            }
        fun findFree2x2(): Pair<Int, Int> {
            for (r in 0..9999) {
                for (c in 0 until GRID_COLUMNS step 2) {
                    if ((c to r) !in occupied && (c + 1 to r) !in occupied &&
                        (c to r + 1) !in occupied && (c + 1 to r + 1) !in occupied
                    ) return c to r
                }
            }
            return 0 to 0
        }

        missing.forEach { room ->
            val (col, row) = findFree2x2()
            for (r in 0 until 2) for (c in 0 until 2) occupied.add((col + c) to (row + r))
            panelDao.insertPanel(
                PanelEntity(
                    gridCol = col, gridRow = row,
                    gridColSpan = 2, gridRowSpan = 2,
                    gridPage = 0,
                    displayConfig = JSONObject()
                        .put("roomDoorFor", room.id)
                        .put("panelName", room.name)
                        .toString(),
                ),
            )
        }
        return missing.size
    }
}
