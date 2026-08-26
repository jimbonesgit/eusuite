package com.eumeter.app.domain.usecase

import com.eumeter.app.data.local.entity.RoomEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Folder layout under containment: a room's folder lives inside its
 * parent's, so `rooms/A/rooms/B` IS the statement "B is inside A" — and
 * whoever can reach A's folder can reach B's. Getting a path wrong here
 * would put a room's content in the wrong folder, i.e. in front of the
 * wrong people, so the shape is pinned down here.
 */
class RoomDirPathTest {

    private var next = 1L
    private fun room(name: String, parent: RoomEntity? = null) = RoomEntity(
        id = next++, name = name, createdAt = 0L,
        uid = "uid-$name", parentRoomUid = parent?.uid,
    )

    @Test
    fun `a top-level room is one segment`() {
        val a = room("A")
        assertEquals(listOf("A"), RoomSyncSupport.roomDirPath(a.id, listOf(a)))
    }

    @Test
    fun `a nested room's path is parent then child, outermost first`() {
        val a = room("A")
        val b = room("B", parent = a)
        assertEquals(listOf("A", "B"), RoomSyncSupport.roomDirPath(b.id, listOf(a, b)))
    }

    @Test
    fun `three levels deep keeps the whole chain in order`() {
        val a = room("A")
        val b = room("B", parent = a)
        val c = room("C", parent = b)
        assertEquals(listOf("A", "B", "C"), RoomSyncSupport.roomDirPath(c.id, listOf(a, b, c)))
    }

    @Test
    fun `siblings sharing a name are disambiguated`() {
        val a = room("A")
        val one = room("Session", parent = a)
        val two = room("Session", parent = a)
        val names = RoomSyncSupport.roomDirNames(listOf(a, one, two))
        assertTrue("colliding siblings must not share a folder", names[one.id] != names[two.id])
    }

    /**
     * The improvement containment buys: two rooms called "Session" in
     * DIFFERENT parents are in different directories, so neither needs an
     * ugly disambiguating suffix.
     */
    @Test
    fun `same name under different parents needs no suffix`() {
        val a = room("A")
        val b = room("B")
        val inA = room("Session", parent = a)
        val inB = room("Session", parent = b)
        val rooms = listOf(a, b, inA, inB)
        val names = RoomSyncSupport.roomDirNames(rooms)
        assertEquals("Session", names[inA.id])
        assertEquals("Session", names[inB.id])
        // ...and their full paths still differ, which is what actually matters.
        assertEquals(listOf("A", "Session"), RoomSyncSupport.roomDirPath(inA.id, rooms))
        assertEquals(listOf("B", "Session"), RoomSyncSupport.roomDirPath(inB.id, rooms))
    }

    /**
     * Hostile or corrupted data must not be able to hang a backup run. A
     * parent pointer that loops degrades to a short path rather than
     * spinning forever.
     */
    @Test
    fun `a cyclic parent chain terminates instead of looping`() {
        val a = RoomEntity(id = 1, name = "A", createdAt = 0L, uid = "uid-A", parentRoomUid = "uid-B")
        val b = RoomEntity(id = 2, name = "B", createdAt = 0L, uid = "uid-B", parentRoomUid = "uid-A")
        val path = RoomSyncSupport.roomDirPath(a.id, listOf(a, b))
        assertTrue("must terminate", path.size <= RoomSyncSupport.MAX_ROOM_DEPTH + 1)
    }

    @Test
    fun `an over-deep chain is capped rather than followed forever`() {
        val rooms = mutableListOf<RoomEntity>()
        var parent: RoomEntity? = null
        repeat(40) { i ->
            val r = RoomEntity(
                id = (i + 1).toLong(), name = "R$i", createdAt = 0L,
                uid = "uid-$i", parentRoomUid = parent?.uid,
            )
            rooms += r
            parent = r
        }
        val deepest = rooms.last()
        val path = RoomSyncSupport.roomDirPath(deepest.id, rooms)
        assertTrue(
            "depth must be bounded, was ${path.size}",
            path.size <= RoomSyncSupport.MAX_ROOM_DEPTH + 1,
        )
    }

    /** A parent that isn't present locally yet (arrived out of order via
     *  sync) must not strand the child — it resolves as far as it can. */
    @Test
    fun `a missing parent resolves to what is known`() {
        val orphan = RoomEntity(
            id = 9, name = "B", createdAt = 0L, uid = "uid-B", parentRoomUid = "uid-absent",
        )
        assertEquals(listOf("B"), RoomSyncSupport.roomDirPath(orphan.id, listOf(orphan)))
    }
}
