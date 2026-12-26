package com.eumeter.ui.organise

import com.eumeter.ui.model.PanelBox
import com.eumeter.ui.model.PanelInputType
import com.eumeter.ui.model.PanelMetric
import com.eumeter.ui.model.PanelWithContent
import com.eumeter.ui.widget.WidgetKind
import com.eumeter.ui.widget.WidgetSpec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Organise's model, shared by the phone and the desktop (FAMILY_UI §13). */
class OrganiseModelTest {
    private fun app(id: Long, name: String, pkg: String) = PanelMetric(
        id = id, name = name, inputType = PanelInputType.WIDGET,
        config = WidgetSpec(WidgetKind.APP, packageName = pkg).toConfig(),
    )
    private fun program(id: Long, name: String, exec: String) = PanelMetric(
        id = id, name = name, inputType = PanelInputType.WIDGET,
        config = WidgetSpec(WidgetKind.APP, desktopTarget = exec).toConfig(),
    )

    @Test fun groupsAppsByPackageAndFindsNowhere() {
        val loose = PanelWithContent(PanelBox(id = 1, gridCol = 0, gridRow = 0), listOf(app(10, "Zomato", "com.zomato")))
        val drawer = PanelWithContent(
            PanelBox(id = 2, gridCol = 1, gridRow = 0, displayConfig = """{"drawer":true,"panelName":"Food"}"""),
            listOf(app(11, "Zomato", "com.zomato"), app(12, "Uber", "com.uber")),
        )
        val note = PanelWithContent(PanelBox(id = 3, gridCol = 2, gridRow = 0),
            listOf(PanelMetric(id = 20, name = "Ideas", inputType = PanelInputType.NOTE)))
        val items = buildOrgItems(
            listOf(loose, drawer, note),
            listOf(OrgApp("com.zomato", "Zomato"), OrgApp("com.spotify", "Spotify")),
            mapOf(
                "m:30" to OrgAway(listOf("Unsorted"), PanelMetric(id = 30, name = "Filed note", inputType = PanelInputType.NOTE)),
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

    /** The desktop's apps are programs: the same grouping, keyed by the program. */
    @Test fun desktopProgramsGroupLikeApps() {
        val a = PanelWithContent(PanelBox(id = 1, gridCol = 0, gridRow = 0), listOf(program(10, "Firefox", "firefox %u")))
        val b = PanelWithContent(PanelBox(id = 2, gridCol = 1, gridRow = 0), listOf(program(11, "Firefox", "firefox %u")))
        val items = buildOrgItems(listOf(a, b), listOf(OrgApp("gimp", "GIMP")), emptyMap(), appOf = ::orgProgramOf) { "Door" }
        val byKey = items.associateBy { it.key }
        assertEquals(OrgKind.APP, byKey["a:firefox %u"]!!.kind)
        assertEquals(2, byKey["a:firefox %u"]!!.places.size)
        assertTrue(byKey["a:gimp"]!!.nowhere)
        // on the phone's reading, a program tile is a plain widget, never an app
        assertEquals(OrgKind.WIDGET, buildOrgItems(listOf(a), emptyList(), emptyMap()) { "Door" }.single().kind)
    }

    /** A family app is one row, whichever device made its tile and wherever its program was laid; it is an app on both. */
    @Test fun aFamilyAppIsOneRowOnBothDevices() {
        val fromPhone = PanelWithContent(PanelBox(id = 1, gridCol = 0, gridRow = 0), listOf(app(10, "App", "com.eumeter.eutube")))
        val old = PanelWithContent(PanelBox(id = 2, gridCol = 1, gridRow = 0), listOf(program(11, "eutube", "/home/jim/.local/bin/eutube")))
        val page = PanelWithContent(PanelBox(id = 3, gridCol = 2, gridRow = 0), listOf(program(12, "Bank", "eubrowser https://bank.example")))
        val here = buildOrgItems(listOf(fromPhone, old, page), listOf(OrgApp("/usr/share/eusuite/eutube/start", "eutube")), emptyMap(), appOf = ::orgProgramOf) { "Door" }
        assertEquals(listOf("eutube", "Bank"), here.map { it.name })
        assertEquals(2, here[0].places.size); assertTrue(here.all { it.kind == OrgKind.APP })
        val there = buildOrgItems(listOf(fromPhone, old), listOf(OrgApp("com.eumeter.eutube", "eutube")), emptyMap()) { "Door" }.single()
        assertEquals("com.eumeter.eutube", there.pkg); assertEquals(2, there.places.size)
    }

    @Test fun elsewhereNamesOtherSurfacesAndKeepsRoomsSeparate() {
        val home = PanelWithContent(PanelBox(id = 1, gridCol = 0, gridRow = 0),
            listOf(PanelMetric(id = 5, name = "Sleep", inputType = PanelInputType.BOOLEAN)))
        val room = PanelWithContent(PanelBox(id = 2, gridCol = 0, gridRow = 0),
            listOf(PanelMetric(id = 6, name = "Private", inputType = PanelInputType.NOTE), app(7, "Maps", "com.maps")))
        val away = orgElsewhere(listOf(OrgOtherPanel("Home", home, sameRecord = true), OrgOtherPanel("Travel", room, sameRecord = false)))
        assertEquals(listOf("Home"), away["m:5"]!!.where)
        assertEquals(null, away["m:6"])                                    // another record's things are never offered
        assertEquals(listOf("Travel"), away["a:com.maps"]!!.where)        // its apps are still named
    }
}
