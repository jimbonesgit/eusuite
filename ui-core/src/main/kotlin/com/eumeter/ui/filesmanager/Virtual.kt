package com.eumeter.ui.filesmanager

import com.eumeter.ui.files.core.Catalog
import com.eumeter.ui.files.core.Inventory
import com.eumeter.ui.files.core.RecordScope
import com.eumeter.ui.files.core.RecordView
import com.eumeter.ui.files.core.Tree

/**
 * PLACES EUFILES SHOWS BUT DOESN'T OWN — read-only, the same on every host:
 *  - "eumeter:<room>" + drawer uid: eumeter's cabinets (room "" = the main
 *    record), their sub-cabinets, the notes' readable copies, and a folder
 *    shown in the cabinet (its folderLink);
 *  - "inv:<device>:<folder>" + path: any device's tracked folder, from the
 *    folder lists (files open here when on this device or in the backup).
 *  - "note:<room>" + path in the eumeter folder: a note's readable copy.
 */
object Virtual {
    fun isVirtual(loc: Loc) = loc.root.startsWith("eumeter:") || loc.root.startsWith("inv:") || loc.root.startsWith("note:")

    // the record is scanned once per change of data.json (size + time), not per screen
    private var cacheStamp: String? = null
    private var cache: List<RecordScope> = emptyList()

    fun scopes(lib: FilesHost): List<RecordScope> {
        val a = lib.recordAccess ?: return emptyList()
        val stamp = (a.list("").orEmpty().firstOrNull { it.name == "data.json" }?.let { "${it.size}:${it.modified}" } ?: "") +
            "|" + a.list("rooms").orEmpty().joinToString(",") { it.name + ":" + it.modified }
        synchronized(this) {
            if (stamp != cacheStamp) { cache = RecordView.scopes(a); cacheStamp = stamp }
            return cache
        }
    }

    /** The scopes as last read (no look at the folder) — a first frame while [scopes] looks again. */
    val lastScopes: List<RecordScope> get() = synchronized(this) { cache }

    private fun scopeOf(lib: FilesHost, loc: Loc) = scopes(lib).firstOrNull { it.key == loc.root.removePrefix("eumeter:") }

    private fun inventoryOf(lib: FilesHost, root: String): Inventory? {
        val (dev, uid) = root.removePrefix("inv:").split(':', limit = 2).let { it[0] to it.getOrElse(1) { "" } }
        return (if (dev == lib.deviceId) lib.localInventory(uid) else null)
            ?: lib.catalog.inventories.firstOrNull { it.source.deviceId == dev && it.source.uid == uid }
    }

    /** Contents of a virtual place (call off the main thread). */
    fun list(lib: FilesHost, loc: Loc): List<Item> = when {
        loc.root.startsWith("eumeter:") -> {
            val scope = scopeOf(lib, loc) ?: error("This part of eumeter isn't in the eumeter folder.")
            val here = loc.path.ifEmpty { null }
            buildList {
                // HOME IS NOT A CABINET: the notes filed at home (home/ on disk, or still at the old place at the
                // top of cabinets/) are under Home, where the person sees them (RecordView.HOME_PATH)
                if (here != null && RecordView.isHome(here)) {
                    val a = lib.recordAccess ?: return@buildList
                    RecordView.homeNotes(a, scope).forEach { n ->
                        add(Item(Loc("note:${scope.key}", n.path), n.name, false, n.child.size, n.child.modified, "text/markdown"))
                    }
                    return@buildList
                }
                // A RECORD'S TOP IS ITS HOME, as eumeter shows it (2026-11-20): the notes filed at home, each
                // cabinet (Unsorted too) and, in the main record, each room — directly, no Home or Cabinets
                // folder between (the same as the disk: home/ holds them all; rooms are records of their own)
                if (here == null) {
                    lib.recordAccess?.let { a -> RecordView.homeNotes(a, scope) }.orEmpty().forEach { n ->
                        add(Item(Loc("note:${scope.key}", n.path), n.name, false, n.child.size, n.child.modified, "text/markdown"))
                    }
                }
                scope.children(here).forEach { d -> add(Item(Loc(loc.root, d.uid), d.name, true)) }
                if (here == null && scope.key.isEmpty()) {
                    scopes(lib).filter { it.key.isNotEmpty() }.forEach { r -> add(Item(Loc("eumeter:${r.key}", ""), r.name, true)) }
                }
                if (here != null) {
                    scope.byUid(here)?.folderLink?.let { l ->
                        add(Item(Loc("inv:${l.deviceId}:${l.folderUid}", ""), l.name.ifEmpty { "Folder" }, true))
                    }
                    val a = lib.recordAccess ?: return@buildList
                    RecordView.notes(a, scope, here).forEach { n ->
                        add(Item(Loc("note:${scope.key}", n.path), n.name, false, n.child.size, n.child.modified, "text/markdown"))
                    }
                }
            }
        }
        loc.root.startsWith("inv:") -> {
            val inv = inventoryOf(lib, loc.root) ?: error("This folder isn't listed by any device yet.")
            Tree.children(inv, loc.path).map { n ->
                Item(Loc(loc.root, n.entry.path), n.entry.name, n.entry.isDir, n.entry.size, n.entry.modified, n.entry.mime,
                    if (n.entry.isDir) n.fileCount else null)
            }
        }
        else -> emptyList()
    }

    fun label(lib: FilesHost, loc: Loc): String = when {
        loc.root.startsWith("eumeter:") -> if (loc.path.isEmpty()) scopeOf(lib, loc)?.name ?: "eumeter"
            else if (RecordView.isHome(loc.path)) "Home"
            else scopeOf(lib, loc)?.byUid(loc.path)?.name ?: "Cabinet"
        loc.root.startsWith("inv:") -> if (loc.path.isEmpty()) inventoryOf(lib, loc.root)?.source?.name ?: "Folder" else loc.path.substringAfterLast('/')
        else -> loc.path.substringAfterLast('/')
    }

    fun crumbs(lib: FilesHost, loc: Loc): List<Pair<String, Loc>> = when {
        loc.root.startsWith("eumeter:") -> {
            val scope = scopeOf(lib, loc)
            // a room's top sits inside the main record's (eumeter › Band › …), as it does on home
            (if (scope != null && scope.key.isNotEmpty()) listOf("eumeter" to Loc("eumeter:", "")) else emptyList()) +
                listOf((scope?.name ?: "eumeter") to Loc(loc.root, "")) +
                (if (loc.path.isEmpty() || scope == null) emptyList()
                else if (RecordView.isHome(loc.path)) listOf("Home" to loc)
                else scope.chain(loc.path).map { it.name to Loc(loc.root, it.uid) })
        }
        loc.root.startsWith("inv:") -> {
            val inv = inventoryOf(lib, loc.root)
            listOf("${inv?.source?.deviceName ?: "?"} · ${inv?.source?.name ?: "Folder"}" to Loc(loc.root, "")) +
                Tree.crumbs(loc.path).map { (n, p) -> n to Loc(loc.root, p) }
        }
        else -> emptyList()
    }

    /** The inventory and folder-relative spot for marks inside a device's folder. */
    fun spot(lib: FilesHost, loc: Loc): Pair<Inventory, String>? =
        if (loc.root.startsWith("inv:")) inventoryOf(lib, loc.root)?.let { it to loc.path } else null

    fun open(lib: FilesHost, item: Item) {
        when {
            item.loc.root.startsWith("note:") -> lib.openRecordFile(item.loc.path, item.name, item.mime)
            item.loc.root.startsWith("inv:") -> {
                val inv = inventoryOf(lib, item.loc.root) ?: return
                val e = inv.entries.firstOrNull { it.path == item.loc.path } ?: return
                val place = Catalog.Place(inv, e)
                val local = if (inv.source.deviceId == lib.deviceId) lib.itemOf(place) else null
                when {
                    local != null -> lib.openItem(local)
                    Catalog.isBackedUp(inv, e) -> lib.openBackup(inv.source.deviceId, inv.source.uid, e)
                    else -> lib.lastNote = "“${e.name}” is on ${inv.source.deviceName} — and not backed up, so there's no copy to open here."
                }
            }
        }
    }
}
