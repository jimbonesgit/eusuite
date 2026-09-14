package com.eumeter.eusync

import com.eumeter.eusync.core.DriveEndpoint
import com.eumeter.eusync.core.Endpoint
import com.eumeter.eusync.core.FixedRoomEndpoint
import com.eumeter.eusync.core.FixedRoomLocalTree
import com.eumeter.eusync.core.LocalTree

/** Where the fixed-file layer (eusync-core FixedRoom.kt) is applied on
 *  the phone: every Drive endpoint, and a joined Drive room's local tree. */
object FixedRooms {
    /** The Drive endpoint for [room], with journal slots renamed to writers.
     *  The main record's endpoint covers every room shared in place under
     *  it; a joined or separately-mirrored room covers its own root. */
    fun endpoint(store: EusyncStore, room: EusyncStore.Room, inner: DriveEndpoint): Endpoint {
        val roomRefs = if (room.kind == "main") {
            store.rooms().filter { it.kind != "main" && it.recipe == "gdrive" && it.hosting && it.localDirUri.isBlank() }
                .map { it.key }.toSet()
        } else setOf(inner.rootRef)
        return FixedRoomEndpoint(inner, roomRefs, me = store.writerId)
    }

    /** A joined Drive room pushes only the fixed set — see FixedRoomLocalTree. */
    fun tree(room: EusyncStore.Room, inner: LocalTree): LocalTree =
        if (room.recipe == "gdrive" && room.kind != "main" && !room.hosting) FixedRoomLocalTree(inner) else inner
}
