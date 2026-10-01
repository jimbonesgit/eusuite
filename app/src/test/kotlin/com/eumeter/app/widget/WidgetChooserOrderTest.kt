package com.eumeter.app.widget

import com.eumeter.app.domain.model.Metric
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The chooser is the home, in its own order — never A–Z (Jim, 2026-09-30). */
class WidgetChooserOrderTest {

    private fun m(id: Long, name: String, type: Metric.InputType = Metric.InputType.BOOLEAN, used: Long? = null, made: Long = 0L) =
        ChooserMetric(id, name, type, lastUsedAt = used, createdAt = made)

    private val home = listOf(
        ChooserPanel(1, page = 0, row = 2, col = 0, metrics = listOf(m(11, "zebra"))),
        ChooserPanel(2, page = 0, row = 0, col = 4, metrics = listOf(m(12, "mood"))),
        ChooserPanel(3, page = 0, row = 0, col = 0, metrics = listOf(m(13, "water"))),
        ChooserPanel(4, name = "Morning", page = 1, row = 0, col = 0, metrics = listOf(m(14, "coffee"), m(15, "run"))),
        ChooserPanel(5, page = 0, row = 1, col = 0, isSpacer = true),
        ChooserPanel(6, page = 0, row = 1, col = 2, doorRoomId = 7L),
    )

    @Test
    fun `home comes in grid order, page by page, never by name`() {
        val s = chooserSections(ChooserMode.PANEL, home)
        assertEquals(listOf("home"), s.map { it.key })
        val pages = s[0].pages
        assertEquals(listOf(1, 2), pages.map { it.number })
        assertEquals(listOf("water", "mood", "zebra"), pages[0].rows.map { it.title })
        assertEquals(listOf("Morning"), pages[1].rows.map { it.title })
        assertEquals("2 metrics", pages[1].rows[0].detail)
        assertFalse(s[0].foldable)
    }

    @Test
    fun `a lone page carries no page number`() {
        val s = chooserSections(ChooserMode.PANEL, home.filter { it.page == 0 })
        assertNull(s[0].pages.single().number)
    }

    @Test
    fun `a compound panel opens out to its metrics in their own order`() {
        val s = chooserSections(ChooserMode.METRIC, home)
        val second = s[0].pages[1].rows
        assertEquals(listOf("coffee", "run"), second.map { it.title })
        assertEquals("Yes / No · Morning", second[0].detail)
        assertEquals(14L, second[0].pickId)
    }

    @Test
    fun `rooms follow home, cabinets follow rooms, in door order`() {
        val panels = home + listOf(
            ChooserPanel(20, page = 0, row = 0, col = 0, roomId = 7, metrics = listOf(m(21, "sleep"))),
            ChooserPanel(30, page = 0, row = 0, col = 0, drawerUid = "d1", metrics = listOf(m(31, "journal", Metric.InputType.NOTE))),
            ChooserPanel(31, page = 0, row = 3, col = 0, doorDrawerUid = "d1"),
            ChooserPanel(32, page = 0, row = 0, col = 0, doorDrawerUid = "d2"),
            ChooserPanel(33, page = 0, row = 0, col = 0, drawerUid = "d2", metrics = listOf(m(34, "archive", Metric.InputType.NOTE))),
        )
        val rooms = listOf(ChooserRoom(7, "r7", "Gym"))
        val drawers = listOf(ChooserDrawer("d1", "Zeta cabinet"), ChooserDrawer("d2", "Alpha cabinet"))
        val s = chooserSections(ChooserMode.PANEL, panels, rooms, drawers)
        // Alpha's door stands higher on home than Zeta's: it comes first, whatever the names say.
        assertEquals(listOf("home", "room:7", "drawer:d2", "drawer:d1"), s.map { it.key })
        assertEquals(listOf("Home", "Gym", "Alpha cabinet", "Zeta cabinet"), s.map { it.title })
        assertTrue(s.drop(1).all { it.foldable })
        assertTrue(s.drop(1).none { it.startsFolded })
    }

    @Test
    fun `what is on no panel comes last, most recently used first`() {
        val loose = listOf(
            m(41, "old note", Metric.InputType.NOTE, used = 10L),
            m(42, "fresh note", Metric.InputType.NOTE, used = 90L),
            m(43, "never used", made = 50L),
            m(44, "never used either", made = 60L),
            m(45, "a room", Metric.InputType.ROOM),
        )
        val s = chooserSections(ChooserMode.METRIC, home, metrics = loose + listOf(m(13, "water")))
        val last = s.last()
        assertEquals("loose", last.key)
        assertTrue(last.startsFolded)
        assertEquals(listOf("fresh note", "old note", "never used either", "never used"), last.pages[0].rows.map { it.title })
    }

    @Test
    fun `doors and spacers are never offered`() {
        val rows = chooserSections(ChooserMode.PANEL, home).flatMap { it.pages }.flatMap { it.rows }
        assertTrue(rows.none { it.pickId == 5L || it.pickId == 6L })
    }

    @Test
    fun `a find narrows every section in place`() {
        val s = chooserSections(ChooserMode.METRIC, home)
        val hit = filterChooserSections(s, "COF")
        assertEquals(listOf("coffee"), hit.flatMap { it.pages }.flatMap { it.rows }.map { it.title })
        assertEquals(s, filterChooserSections(s, "  "))
    }

    @Test
    fun `many rooms and cabinets start folded so home stays in reach`() {
        val panels = (1..14).map { i ->
            ChooserPanel(100L + i, page = 0, row = i, col = 0, roomId = i.toLong(), metrics = listOf(m(200L + i, "m$i")))
        }
        val rooms = (1..14).map { ChooserRoom(it.toLong(), "r$it", "Room $it") }
        val s = chooserSections(ChooserMode.PANEL, panels + home, rooms)
        assertTrue(s.filter { it.key != "home" }.all { it.startsFolded })
    }
}
