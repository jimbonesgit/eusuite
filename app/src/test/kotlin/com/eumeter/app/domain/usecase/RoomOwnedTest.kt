package com.eumeter.app.domain.usecase

import com.eumeter.app.data.local.entity.MetricEntity
import com.eumeter.app.data.local.entity.PanelEntity
import com.eumeter.app.data.local.entity.PanelMetricEntity
import com.eumeter.app.data.local.entity.RoomEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * [RoomSyncSupport.roomOwned] decides which room owns a metric — and a room
 * is an AUDIENCE, so this function decides who can see what. It had no test
 * coverage at all before nested rooms; these pin the existing behaviour down
 * first, so the nesting work cannot quietly change who sees a metric.
 *
 * The invariant that matters most, stated once: a metric owned by a CHILD
 * room must never be owned by its parent. Parent and child have different
 * audiences by design (that is the whole point of nesting), so leaking a
 * child's metric up into the parent's folder would show it to people who
 * were never invited to the child.
 */
class RoomOwnedTest {

    private var nextId = 1L
    private fun id() = nextId++

    private fun room(name: String) =
        RoomEntity(id = id(), name = name, createdAt = 0L)

    private fun panel(roomId: Long? = null, parent: Long? = null, display: String = "{}") =
        PanelEntity(
            id = id(), gridCol = 0, gridRow = 0,
            displayConfig = display, parentPanelId = parent, roomId = roomId,
        )

    private fun metric(name: String, surveyId: Long? = null) = MetricEntity(
        id = id(), name = name,
        inputType = "NUMERIC",
        createdAt = 0L,
        surveyId = surveyId,
    )

    @Test
    fun `metric on the home grid is owned by no room`() {
        val m = metric("steps")
        val p = panel(roomId = null)
        val owned = RoomSyncSupport.roomOwned(
            panels = listOf(p),
            panelMetrics = listOf(PanelMetricEntity(panelId = p.id, metricId = m.id)),
            metrics = listOf(m),
            scopeRooms = emptyList(),
        )
        assertNull(owned[m.id])
    }

    @Test
    fun `metric placed inside a room is owned by that room`() {
        val a = room("A")
        val m = metric("mood")
        val p = panel(roomId = a.id)
        val owned = RoomSyncSupport.roomOwned(
            panels = listOf(p),
            panelMetrics = listOf(PanelMetricEntity(panelId = p.id, metricId = m.id)),
            metrics = listOf(m),
            scopeRooms = listOf(a),
        )
        assertEquals(a.id, owned[m.id])
    }

    @Test
    fun `ownership resolves through a compound panel's parent chain`() {
        val a = room("A")
        val outer = panel(roomId = a.id)
        val inner = panel(roomId = null, parent = outer.id)
        val m = metric("nested tile")
        val owned = RoomSyncSupport.roomOwned(
            panels = listOf(outer, inner),
            panelMetrics = listOf(PanelMetricEntity(panelId = inner.id, metricId = m.id)),
            metrics = listOf(m),
            scopeRooms = listOf(a),
        )
        assertEquals(a.id, owned[m.id])
    }

    @Test
    fun `a superRoom panel is a window OUT of the room - metric stays general`() {
        val a = room("A")
        val window = panel(roomId = a.id, display = """{"superRoom":true}""")
        val m = metric("general metric shown inside")
        val owned = RoomSyncSupport.roomOwned(
            panels = listOf(window),
            panelMetrics = listOf(PanelMetricEntity(panelId = window.id, metricId = m.id)),
            metrics = listOf(m),
            scopeRooms = listOf(a),
        )
        assertNull(owned[m.id])
    }

    /**
     * THE NESTING INVARIANT. Room B's door panel sits on room A's grid, and
     * B has its own interior panel holding B's metric. B's metric must be
     * owned by B alone — A's members must never receive it.
     *
     * Note the shapes involved: a door is a panel ON A's grid whose
     * displayConfig names B; B's interior is a SEPARATE panel with
     * roomId = B. The door panel carries no metrics, so it can never drag
     * B's content into A.
     */
    @Test
    fun `nested child room's metric belongs to the child, never the parent`() {
        val a = room("A")
        val b = room("B")
        // B's door, drawn inside A.
        val door = panel(roomId = a.id, display = """{"roomDoorFor":${b.id}}""")
        // B's own interior, where B's metric actually lives.
        val inside = panel(roomId = b.id)
        val m = metric("inner secret")
        val owned = RoomSyncSupport.roomOwned(
            panels = listOf(door, inside),
            panelMetrics = listOf(PanelMetricEntity(panelId = inside.id, metricId = m.id)),
            metrics = listOf(m),
            scopeRooms = listOf(a, b),
        )
        assertEquals("child's metric must belong to the child room", b.id, owned[m.id])
    }

    /**
     * The tiebreak that worried me: when one metric is placed on panels in
     * two different rooms, ownership is `rids.min()` — the LOWEST room id,
     * which is simply the older room. Pinned here because under nesting a
     * parent is usually created first (lower id), so this rule would resolve
     * a genuinely ambiguous placement TOWARDS the parent — the wrong way for
     * privacy. Nesting must not rely on this tiebreak; it stays only for the
     * pre-existing "same metric on two rooms' grids" case.
     */
    @Test
    fun `metric placed in two rooms resolves to the lowest room id`() {
        val a = room("A")
        val b = room("B")
        val pa = panel(roomId = a.id)
        val pb = panel(roomId = b.id)
        val m = metric("shared placement")
        val owned = RoomSyncSupport.roomOwned(
            panels = listOf(pa, pb),
            panelMetrics = listOf(
                PanelMetricEntity(panelId = pa.id, metricId = m.id),
                PanelMetricEntity(panelId = pb.id, metricId = m.id),
            ),
            metrics = listOf(m),
            scopeRooms = listOf(a, b),
        )
        assertEquals(minOf(a.id, b.id), owned[m.id])
    }

    @Test
    fun `a room's start-survey metric is owned by that room`() {
        val surveyId = 4242L
        val a = RoomEntity(
            id = id(), name = "A", createdAt = 0L,
            config = """{"startSurveyId":$surveyId}""",
        )
        val m = metric("start survey", surveyId = surveyId)
        val owned = RoomSyncSupport.roomOwned(
            panels = emptyList(),
            panelMetrics = emptyList(),
            metrics = listOf(m),
            scopeRooms = listOf(a),
        )
        assertEquals(a.id, owned[m.id])
    }
}
