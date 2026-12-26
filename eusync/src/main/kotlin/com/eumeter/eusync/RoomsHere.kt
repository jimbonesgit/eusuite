package com.eumeter.eusync

import android.content.Context
import androidx.documentfile.provider.DocumentFile
import com.eumeter.eusync.core.RoomFolder

/** The folders of rooms/ on this phone, with the room each is and where that is shared: what eusync-core's RoomFolder judges by. */
object RoomsHere {
    /** [key]: the address an invite leads to; a room shared through it is in nobody's way. */
    fun of(context: Context, store: EusyncStore, top: DocumentFile, key: String?): List<Pair<DocumentFile, RoomFolder.Here>> {
        val shared = store.rooms().filter { it.kind != "main" }; val byDir = shared.filter { it.mirrored }.associateBy { it.localDirUri }
        val out = ArrayList<Pair<DocumentFile, RoomFolder.Here>>()
        fun holdsAFile(d: DocumentFile): Boolean = d.listFiles().any { !it.isDirectory || holdsAFile(it) }
        fun walk(dir: DocumentFile, at: String, depth: Int) {
            for (d in dir.listFiles()) {
                // (one whose name cannot be read is in the way of nothing we could name: better no join than a wrong one)
                val n = d.name ?: throw java.io.IOException("The rooms folder could not be read just now. Nothing was joined; try again.")
                if (!d.isDirectory) continue
                val path = if (at.isEmpty()) n else "$at/$n"; val kids = d.listFiles()
                val file = kids.firstOrNull { !it.isDirectory && it.name == RoomFolder.RECORD }
                val read = { file?.let { f -> context.contentResolver.openInputStream(f.uri)?.use { it.readBytes() } } }
                val id = RoomFolder.id(read())
                // one shared in place has no folder of its own on its card: it goes by its name ("A/B")
                val by = byDir[d.uri.toString()] ?: shared.firstOrNull { !it.mirrored && RoomFolder.same(it.name, path.replace("/rooms/", "/")) }
                out += d to RoomFolder.Here(path, id, empty = !holdsAFile(d), shared = by != null && by.mirrored && by.key != key,
                    home = by?.key ?: id?.uids?.firstNotNullOfOrNull(store::roomHome), lives = by != null, record = read)
                kids.firstOrNull { it.isDirectory && it.name == "rooms" }?.takeIf { depth < 8 }?.let { walk(it, "$path/rooms", depth + 1) }
            }
        }
        walk(top, "", 1)
        return out
    }

    /** Is one of these the uid of a room kept outside [room]'s own folder? Asked only when its storage names a room it did not before. */
    fun beside(context: Context, store: EusyncStore, room: EusyncStore.Room) = RoomFolder.Kept { uids ->
        val top = store.baseFolderUri?.let { DocumentFile.fromTreeUri(context, android.net.Uri.parse(it)) }?.findFile("rooms")?.takeIf { it.isDirectory } ?: return@Kept null
        val all = of(context, store, top, room.key); val own = all.firstOrNull { it.first.uri.toString() == room.localDirUri }?.second?.path
        all.map { it.second }.firstOrNull { h -> h.id != null && h.id!!.uids.any { it in uids } && (own == null || h.path != own && !h.path.startsWith("$own/")) }
            ?.let { h -> h.id!!.names.entries.first { it.key in uids }.value.ifBlank { h.path } }
    }
}
