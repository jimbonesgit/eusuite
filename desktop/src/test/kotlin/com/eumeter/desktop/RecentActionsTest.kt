package com.eumeter.desktop

import com.eumeter.desktop.model.T
import com.eumeter.desktop.model.isLive
import com.eumeter.desktop.store.DesktopStore
import com.eumeter.desktop.store.RecentActions
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * The desktop's "what you just did" list, and its undo.
 *
 * The rule that matters most is that undo TOMBSTONES rather than deletes: a
 * row removed any other way reappears on the next sync from whichever device
 * still had it, so an undo that looked like it worked would quietly come
 * back.
 */
class RecentActionsTest {

    private lateinit var folder: File
    private lateinit var store: DesktopStore
    private lateinit var recent: RecentActions

    @Before
    fun setUp() {
        folder = Files.createTempDirectory("recent-test").toFile()
        store = DesktopStore(folder, "me", "this computer", 1L)
        store.load()
        recent = RecentActions()
    }

    @After
    fun tearDown() {
        folder.deleteRecursively()
    }

    private fun capture(label: String): String {
        val row = store.newRow(T.NOTES) { put("text", label) }
        val uid = row.optString("uid")
        recent.add(label, T.NOTES, uid, store)
        return uid
    }

    @Test
    fun `newest is first`() {
        capture("one")
        capture("two")

        assertEquals(listOf("two", "one"), recent.entries.value.map { it.label })
    }

    @Test
    fun `undo tombstones the row rather than deleting it`() {
        val uid = capture("a note")

        recent.undo(recent.entries.value.first().id)

        val row = store.rows(T.NOTES).firstOrNull { it.optString("uid") == uid }
        assertTrue("the row must still exist — a hard delete syncs back", row != null)
        assertFalse("but it must be tombstoned", row!!.isLive)
    }

    /** The line stays and says so, rather than vanishing and reshuffling the
     *  list under the cursor mid-click. */
    @Test
    fun `an undone action stays listed, marked undone`() {
        capture("a note")

        recent.undo(recent.entries.value.first().id)

        assertEquals(1, recent.entries.value.size)
        assertTrue(recent.entries.value.first().undone)
    }

    @Test
    fun `undoing twice does nothing the second time`() {
        capture("a note")
        val id = recent.entries.value.first().id

        recent.undo(id)
        val after = store.rows(T.NOTES).first().optLong("updatedAt")
        recent.undo(id)

        assertEquals(
            "the row must not be touched again",
            after,
            store.rows(T.NOTES).first().optLong("updatedAt"),
        )
    }

    @Test
    fun `undoing an unknown id is harmless`() {
        capture("a note")
        recent.undo(9999L)
        assertEquals(1, store.rows(T.NOTES).count { it.isLive })
    }

    /** A glance at the last few minutes, not a second Log. */
    @Test
    fun `the list is capped and drops the oldest`() {
        repeat(12) { capture("note $it") }

        assertEquals(8, recent.entries.value.size)
        assertEquals("note 11", recent.entries.value.first().label)
        assertEquals("note 4", recent.entries.value.last().label)
    }

    /** A capture whose row has no uid cannot be undone, so it must not be
     *  offered — a dead Undo button is worse than none. */
    @Test
    fun `a row with no uid is not listed`() {
        recent.add("nothing", T.NOTES, "", store)
        assertTrue(recent.entries.value.isEmpty())
    }

    /** A capture made INSIDE A ROOM belongs to the room's folder, which is a
     *  different record. Undo must aim at the store it was recorded into,
     *  not at whichever one the list happens to be shown beside — otherwise
     *  leaving a room turns its undo into a no-op against the main record. */
    @Test
    fun `undo targets the store the capture was recorded into`() {
        val roomDir = Files.createTempDirectory("recent-room").toFile()
        try {
            val roomStore = DesktopStore(roomDir, "me", "this computer", 1L)
            roomStore.load()
            val row = roomStore.newRow(T.NOTES) { put("text", "in the room") }
            val uid = row.optString("uid")
            recent.add("in the room", T.NOTES, uid, roomStore)

            recent.undo(recent.entries.value.first().id)

            val inRoom = roomStore.rows(T.NOTES).firstOrNull { it.optString("uid") == uid }
            assertFalse("the ROOM's row must be tombstoned", inRoom!!.isLive)
            assertTrue("the main record must be untouched", store.rows(T.NOTES).isEmpty())
        } finally {
            roomDir.deleteRecursively()
        }
    }

    @Test
    fun `clear empties the list`() {
        capture("one")
        capture("two")

        recent.clear()

        assertTrue(recent.entries.value.isEmpty())
    }

    /** Jim, 2026-11-18: after editing a time through the list, the line
     *  "still only shows the old time, doesn't look like it saved". */
    @Test
    fun `an edited recorded time shows on the line at once`() {
        capture("one")
        capture("two")
        val first = recent.entries.value.last()
        val moved = first.at - 3 * 3_600_000L

        recent.edited(first.id, recordedAt = moved)

        val now = recent.entries.value
        assertEquals("the line keeps its place", listOf("two", "one"), now.map { it.label })
        assertEquals(moved, now.last().shownAt)
        assertEquals("the capture moment (merge window) is untouched", first.at, now.last().at)
    }

    @Test
    fun `a delete from the edit dialog marks the line gone`() {
        capture("a note")
        val id = recent.entries.value.first().id

        recent.deleted(id)

        assertTrue(recent.entries.value.first().undone)
    }
}
