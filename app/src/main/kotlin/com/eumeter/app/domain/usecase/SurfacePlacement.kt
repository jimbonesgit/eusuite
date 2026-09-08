package com.eumeter.app.domain.usecase

import com.eumeter.app.data.local.entity.PanelEntity
import com.eumeter.ui.grid.GRID_COLUMNS

/**
 * A panel SURFACE: which grid a top-level panel is on. Home is
 * (null, null); a room interior is (roomId, null); a drawer interior is
 * (roomId-of-its-cabinet, drawerUid) — see FILING_CABINET_SPEC.md §3.
 */
data class Surface(val roomId: Long?, val drawerUid: String?) {
    companion object {
        val HOME = Surface(null, null)
        fun of(p: PanelEntity) = Surface(p.roomId, p.drawerUid)
    }
}

/** 2×2 free-slot placement on page 0 of one surface — the shape every auto-placement uses. */
class SurfacePlacement(panels: List<PanelEntity>) {
    private val occupied = mutableMapOf<Surface, MutableSet<Pair<Int, Int>>>()

    init {
        panels.filter { it.parentPanelId == null && it.gridPage == 0 }.forEach { p ->
            val cells = occupied.getOrPut(Surface.of(p)) { mutableSetOf() }
            for (r in 0 until p.gridRowSpan) for (c in 0 until p.gridColSpan) {
                cells += (p.gridCol + c) to (p.gridRow + r)
            }
        }
    }

    /** Claims and returns the first free 2×2 slot on [surface]. */
    fun claim2x2(surface: Surface): Pair<Int, Int> {
        val cells = occupied.getOrPut(surface) { mutableSetOf() }
        for (r in 0..9999) {
            for (c in 0 until GRID_COLUMNS step 2) {
                val free = (c to r) !in cells && (c + 1 to r) !in cells &&
                    (c to r + 1) !in cells && (c + 1 to r + 1) !in cells
                if (free) {
                    for (dr in 0 until 2) for (dc in 0 until 2) cells += (c + dc) to (r + dr)
                    return c to r
                }
            }
        }
        return 0 to 0
    }
}
