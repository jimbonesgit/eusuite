package com.eumeter.ui.files.core

/**
 * EVERYTHING TOGETHER: all devices' inventories, read as one. Answers the
 * umbrella questions — what is in this folder, where else does this file
 * exist, find it anywhere, and what would be lost if a device died.
 */
class Catalog(inventories: List<Inventory>) {
    val inventories: List<Inventory> = inventories.sortedWith(compareBy({ it.source.deviceName.lowercase() }, { it.source.name.lowercase() }))

    /** The devices, each with its sources, in a stable order. */
    val devices: List<Device> = this.inventories.groupBy { it.source.deviceId }.map { (id, invs) ->
        Device(id, invs.maxByOrNull { it.source.indexedAt }!!.source.deviceName, invs, invs.maxOf { it.source.indexedAt })
    }.sortedBy { it.name.lowercase() }

    class Device(val id: String, val name: String, val sources: List<Inventory>, val lastSeen: Long) {
        val fileCount: Int get() = sources.sumOf { it.fileCount }
        val totalBytes: Long get() = sources.sumOf { it.totalBytes }
    }

    /** A file somewhere: which inventory, which entry. */
    data class Place(val inventory: Inventory, val entry: InvEntry) {
        val source: InvSource get() = inventory.source
    }

    // name+size identifies "the same file" cheaply, without reading it; a hash, when
    // both sides have one, settles it.
    private val byFingerprint: Map<String, List<Place>> = buildMap<String, MutableList<Place>> {
        for (inv in this@Catalog.inventories) for (e in inv.entries) if (!e.isDir) {
            getOrPut(fingerprint(e)) { mutableListOf() }.add(Place(inv, e))
        }
    }

    /** Every OTHER place the same file is found (other sources, other devices). */
    fun elsewhere(inv: Inventory, entry: InvEntry): List<Place> =
        byFingerprint[fingerprint(entry)].orEmpty().filter { p ->
            !(p.inventory === inv && p.entry.path == entry.path) &&
                (p.entry.hash == null || entry.hash == null || p.entry.hash == entry.hash)
        }

    /** Find by name anywhere; folders and files; best matches first. */
    fun search(query: String, limit: Int = 300): List<Place> {
        // The family's matcher (eu-common's Match): every word must appear, so
        // "tax 2026" finds "2026 tax.pdf"; a name ranks above a folder path.
        val q = query.trim().lowercase()
        val terms = com.eumeter.common.Match.terms(query)
        if (terms.isEmpty()) return emptyList()
        val hits = ArrayList<Pair<Int, Place>>()
        for (inv in inventories) for (e in inv.entries) {
            val score = com.eumeter.common.Match.band(e.name.lowercase(), q, terms)
                ?: if (com.eumeter.common.Match.containsAll(e.path.lowercase(), terms)) 3 else continue
            hits += score to Place(inv, e)
        }
        return hits.sortedWith(compareBy({ it.first }, { it.second.entry.path.length }, { it.second.entry.name.lowercase() })).take(limit).map { it.second }
    }

    /**
     * IF THIS DEVICE WERE GONE. Each of its files lands in one bucket: kept
     * by a cloud service (the source is cloud-backed), in the eumeter backup,
     * found on another device, or only here — lost with the device.
     */
    fun report(deviceId: String): DeviceReport? {
        val dev = devices.firstOrNull { it.id == deviceId } ?: return null
        val sources = dev.sources.map { inv ->
            var cloud = 0; var cloudB = 0L; var bak = 0; var bakB = 0L; var other = 0; var otherB = 0L
            val only = ArrayList<InvEntry>()
            for (e in inv.files) {
                when {
                    inv.source.cloudBacked -> { cloud++; cloudB += e.size }
                    isBackedUp(inv, e) -> { bak++; bakB += e.size }
                    elsewhere(inv, e).any { it.source.deviceId != deviceId || it.source.cloudBacked } -> { other++; otherB += e.size }
                    else -> only += e
                }
            }
            SourceReport(inv, cloud, cloudB, other, otherB, only.sortedByDescending { it.size }, bak, bakB)
        }
        return DeviceReport(dev, sources)
    }

    /**
     * WHERE THIS FILE IS KEPT — every place, so a file can show several:
     * its provider's cloud, the eumeter backup, other devices. Empty =
     * only in this one place.
     */
    fun locations(inv: Inventory, e: InvEntry): List<Location> = buildList {
        if (inv.source.cloudBacked) add(Location.Cloud(inv.source.provider))
        if (isBackedUp(inv, e)) add(Location.Backup(inv.source.backedUpAt))
        val others = elsewhere(inv, e)
        others.filter { it.source.cloudBacked }.map { it.source.provider }.distinct()
            .filter { p -> none { it is Location.Cloud && it.provider == p } }.forEach { add(Location.Cloud(it)) }
        if (others.any { it.source.backup && isBackedUp(it.inventory, it.entry) } && none { it is Location.Backup }) add(Location.Backup(0L))
        others.filter { it.source.deviceId != inv.source.deviceId }.map { it.source.deviceName }.distinct().forEach { add(Location.Device(it)) }
    }

    sealed interface Location {
        data class Cloud(val provider: String) : Location
        /** In the eumeter backup (carried by eusync to every device). */
        data class Backup(val at: Long) : Location
        data class Device(val name: String) : Location
    }

    companion object {
        fun fingerprint(e: InvEntry) = e.name.lowercase() + "\u0000" + e.size

        /** In the folder's eumeter backup: backup is on and the file hasn't changed since the last copy finished. */
        fun isBackedUp(inv: Inventory, e: InvEntry): Boolean =
            inv.source.backup && inv.source.backedUpAt > 0 && !e.isDir && e.modified <= inv.source.backedUpAt &&
                !inv.source.excluded(e.path)
    }
}

class SourceReport(
    val inventory: Inventory,
    val inCloudFiles: Int, val inCloudBytes: Long,
    val elsewhereFiles: Int, val elsewhereBytes: Long,
    /** Files found nowhere else, largest first. */
    val onlyHere: List<InvEntry>,
    val inBackupFiles: Int = 0, val inBackupBytes: Long = 0L,
) {
    val onlyHereBytes: Long get() = onlyHere.sumOf { it.size }
}

class DeviceReport(val device: Catalog.Device, val sources: List<SourceReport>) {
    val safeFiles: Int get() = sources.sumOf { it.inCloudFiles + it.inBackupFiles + it.elsewhereFiles }
    val safeBytes: Long get() = sources.sumOf { it.inCloudBytes + it.inBackupBytes + it.elsewhereBytes }
    val onlyHereFiles: Int get() = sources.sumOf { it.onlyHere.size }
    val onlyHereBytes: Long get() = sources.sumOf { it.onlyHereBytes }
}

/** A folder's direct contents and running totals, for browsing an inventory. */
object Tree {
    /** [fileCount], [bytes]: with everything inside; [here]: how many files and folders are straight in it. */
    class Node(val entry: InvEntry, val fileCount: Int, val bytes: Long, val here: Int = 0)

    /** Children of [dir] ("" = the source's top), folders first, then by name. */
    fun children(inv: Inventory, dir: String): List<Node> {
        val prefix = if (dir.isEmpty()) "" else "$dir/"
        val direct = inv.entries.filter { it.path.startsWith(prefix) && it.path.length > prefix.length && '/' !in it.path.substring(prefix.length) }
        return direct.map { e ->
            if (!e.isDir) Node(e, 1, e.size) else {
                val inner = "${e.path}/"
                var n = 0; var b = 0L; var straight = 0
                for (x in inv.entries) if (x.path.startsWith(inner)) {
                    if (!x.isDir) { n++; b += x.size }
                    if (x.path.indexOf('/', inner.length) < 0) straight++
                }
                Node(e, n, b, straight)
            }
        }.sortedWith(compareBy({ !it.entry.isDir }, { it.entry.name.lowercase() }))
    }

    /** "Work › 2026 › Taxes" — the crumbs from the top to [dir]. */
    fun crumbs(dir: String): List<Pair<String, String>> {
        if (dir.isEmpty()) return emptyList()
        val parts = dir.split('/')
        return parts.indices.map { i -> parts[i] to parts.take(i + 1).joinToString("/") }
    }
}

/** Who keeps a folder in sync, from its system-picker URI authority (Android) or path (desktop). */
object Providers {
    data class Guess(val name: String, val cloud: Boolean)

    fun fromAuthority(authority: String): Guess {
        val a = authority.lowercase()
        return when {
            "dropbox" in a -> Guess("Dropbox", true)
            "google.android.apps.docs" in a -> Guess("Google Drive", true)
            "onedrive" in a || "skydrive" in a -> Guess("OneDrive", true)
            "nextcloud" in a -> Guess("Nextcloud", true)
            "owncloud" in a -> Guess("ownCloud", true)
            "box.android" in a -> Guess("Box", true)
            "mega" in a -> Guess("MEGA", true)
            "syncthing" in a -> Guess("Syncthing", false)
            "externalstorage" in a -> Guess("This device", false)
            "downloads" in a -> Guess("Downloads", false)
            "media" in a -> Guess("This device", false)
            else -> Guess(authority.substringAfterLast('.').replaceFirstChar { it.uppercase() }, false)
        }
    }

    /** Desktop paths: a folder inside a known client's folder. */
    fun fromPath(path: String): Guess {
        val p = path.lowercase()
        return when {
            "/dropbox" in p -> Guess("Dropbox", true)
            "/google drive" in p || "/googledrive" in p || "/my drive" in p -> Guess("Google Drive", true)
            "/onedrive" in p -> Guess("OneDrive", true)
            "/nextcloud" in p -> Guess("Nextcloud", true)
            "/sync" in p && "syncthing" in p -> Guess("Syncthing", false)
            else -> Guess("This device", false)
        }
    }
}
