package com.eumeter.app.domain.usecase

import com.eumeter.app.data.local.entity.DrawerEntity
import com.eumeter.app.domain.sync.CabinetPaths

/** Drawer → on-disk folder segments, over the app's drawer rows (FILING_CABINET_SPEC.md §4). */
object CabinetFolders {
    /**
     * BY UID, NOT ROW ID — both the suffix and the tie-break ordering.
     *
     * `it.id < d.id` asked "is there an OLDER sibling", using a per-device
     * autoincrement: on two devices holding the same two drawers the ids can
     * order them differently, so each device decided a DIFFERENT one of the
     * pair needed the suffix and they wrote different folder names for the
     * same drawer. Ordering by uid instead is arbitrary but IDENTICAL
     * everywhere, which is the only property this comparison needs.
     */
    fun segmentFor(d: DrawerEntity, live: Collection<DrawerEntity>): String =
        CabinetPaths.segmentForUid(d.name, d.uid) { base ->
            live.any {
                it.uid != d.uid && it.uid < d.uid && it.parentUid == d.parentUid &&
                    (it.parentUid != null || it.roomUid == d.roomUid) &&
                    CabinetPaths.segment(it.name).equals(base, ignoreCase = true)
            }
        }

    /** `home/<cabinet>/<drawer>/…` for [drawerUid], relative to its record folder; null if the chain is broken. */
    fun segments(drawerUid: String, live: Collection<DrawerEntity>): List<String>? {
        val chain = RoomSyncSupport.drawerPath(drawerUid, live)
        if (chain.isEmpty()) return null
        return listOf(CabinetPaths.ROOT) + chain.map { segmentFor(it, live) }
    }

    /** The same drawer's folder at the old root (`cabinets/…`, before 2026-11-20): read for files still there, never written. */
    fun legacySegments(drawerUid: String, live: Collection<DrawerEntity>): List<String>? =
        segments(drawerUid, live)?.let { listOf(CabinetPaths.LEGACY_ROOT) + it.drop(1) }
}
