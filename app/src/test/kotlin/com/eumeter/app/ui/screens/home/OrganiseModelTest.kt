package com.eumeter.app.ui.screens.home

import com.eumeter.app.domain.model.Metric
import com.eumeter.app.domain.model.Panel
import com.eumeter.app.domain.model.PanelWithMetrics
import com.eumeter.app.ui.widgets.LaunchableApp
import com.eumeter.ui.widget.WidgetKind
import com.eumeter.ui.widget.WidgetSpec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OrganiseModelTest {
    private fun app(id: Long, name: String, pkg: String) = Metric(
        id = id, name = name, inputType = Metric.InputType.WIDGET,
        config = WidgetSpec(WidgetKind.APP, packageName = pkg).toConfig(), createdAt = 0,
    )

    @Test fun groupsAppsByPackageAndFindsNowhere() {
        val loose = PanelWithMetrics(Panel(id = 1, gridCol = 0, gridRow = 0), listOf(app(10, "Zomato", "com.zomato")))
        val drawer = PanelWithMetrics(
            Panel(id = 2, gridCol = 1, gridRow = 0, displayConfig = """{"drawer":true,"panelName":"Food"}"""),
            listOf(app(11, "Zomato", "com.zomato"), app(12, "Uber", "com.uber")),
        )
        val note = PanelWithMetrics(Panel(id = 3, gridCol = 2, gridRow = 0),
            listOf(Metric(id = 20, name = "Ideas", inputType = Metric.InputType.NOTE, createdAt = 0)))
        val items = buildOrgItems(
            listOf(loose, drawer, note),
            listOf(LaunchableApp("com.zomato", "Zomato"), LaunchableApp("com.spotify", "Spotify")),
            mapOf(
                "m:30" to OrgAway(listOf("Unsorted"), Metric(id = 30, name = "Filed note", inputType = Metric.InputType.NOTE, createdAt = 0)),
                "a:com.maps" to OrgAway(listOf("Travel room"), app(40, "Maps", "com.maps")),
            ),
        ) { "Door" }
        val byKey = items.associateBy { it.key }
        assertEquals(2, byKey["a:com.zomato"]!!.places.size)              // loose + in Food: twice
        assertTrue(byKey["a:com.zomato"]!!.places.any { it.loose })
        assertEquals("Food", byKey["a:com.uber"]!!.places.single().holderName)
        assertEquals(OrgKind.NOTE, byKey["m:20"]!!.kind)
        assertEquals(OrgKind.DRAWER, byKey["p:2"]!!.kind)
        assertTrue(byKey["a:com.spotify"]!!.nowhere)                       // installed, on no panel anywhere
        // Elsewhere is not nowhere: a filed note keeps its row, an app in a
        // room is named but gets its own row here.
        assertEquals(30L, byKey["m:30"]!!.rowId)
        assertEquals(listOf("Unsorted"), byKey["m:30"]!!.elsewhere)
        assertTrue(!byKey["m:30"]!!.nowhere)
        assertEquals(null, byKey["a:com.maps"]!!.rowId)
        assertEquals(listOf("Travel room"), byKey["a:com.maps"]!!.elsewhere)
        // Reading order first, nowhere last.
        assertEquals("a:com.spotify", items.last().key)
        assertEquals(listOf(OrgDrawer(2, "Food", 0)), orgDrawers(listOf(loose, drawer, note)))
    }
}
