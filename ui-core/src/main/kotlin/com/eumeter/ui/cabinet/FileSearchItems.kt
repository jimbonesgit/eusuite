package com.eumeter.ui.cabinet

import com.eumeter.ui.files.core.Catalog
import com.eumeter.ui.files.core.FolderLink
import com.eumeter.ui.filesmanager.EFileKey

// eumeter-only (search rows are eumeter's): kept out of the filesmanager
// folder, which eufiles compiles on its own.

/**
 * FILES IN EUMETER'S SEARCH: a file found by name in any device's folder
 * list, as a search row ("efile:<device>:<folder>:<path>"). [only] narrows
 * it to one folder (a cabinet's own).
 */
fun Catalog.fileSearchItems(query: String, only: FolderLink? = null, limit: Int = 60): List<DrawerListItem> =
    search(query, limit * 3).asSequence()
        .filter { !it.entry.isDir }
        .filter { only == null || (it.source.deviceId == only.deviceId && it.source.uid == only.folderUid) }
        .take(limit)
        .map { p ->
            DrawerListItem(
                key = EFileKey.of(p.source.deviceId, p.source.uid, p.entry.path),
                kind = DrawerListItem.Kind.FILE,
                name = p.entry.name,
                detail = "${p.source.deviceName} · ${p.source.name}" + (if (p.entry.parent.isNotEmpty()) " › " + p.entry.parent.replace("/", " › ") else ""),
                modifiedAt = p.entry.modified.takeIf { it > 0 },
                sizeBytes = p.entry.size,
            )
        }.toList()

