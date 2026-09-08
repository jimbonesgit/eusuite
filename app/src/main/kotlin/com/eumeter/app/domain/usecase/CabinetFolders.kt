package com.eumeter.app.domain.usecase

import com.eumeter.app.data.local.entity.DrawerEntity
import com.eumeter.app.domain.sync.CabinetPaths

/** Drawer → on-disk folder segments, over the app's drawer rows (FILING_CABINET_SPEC.md §4). */
object CabinetFolders {
    fun segmentFor(d: DrawerEntity, live: Collection<DrawerEntity>): String =
        CabinetPaths.segmentFor(d.name, d.id) { base ->
            live.any {
                it.uid != d.uid && it.id < d.id && it.parentUid == d.parentUid &&
                    (it.parentUid != null || it.roomUid == d.roomUid) &&
                    CabinetPaths.segment(it.name).equals(base, ignoreCase = true)
            }
        }

    /** `cabinets/<cabinet>/<drawer>/…` for [drawerUid], relative to its record folder; null if the chain is broken. */
    fun segments(drawerUid: String, live: Collection<DrawerEntity>): List<String>? {
        val chain = RoomSyncSupport.drawerPath(drawerUid, live)
        if (chain.isEmpty()) return null
        return listOf(CabinetPaths.ROOT) + chain.map { segmentFor(it, live) }
    }
}
