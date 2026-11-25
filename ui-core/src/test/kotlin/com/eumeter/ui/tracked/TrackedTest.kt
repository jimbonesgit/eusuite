package com.eumeter.ui.tracked

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The page's order: by kind of data in a fixed order, never by app or the alphabet; an empty kind isn't there. */
class TrackedTest {
    private fun row(id: String, g: TrackedGroup, name: String = id) = TrackedRow(id, g, name, "", TrackedControl.Elsewhere(null))

    @Test fun groupsComeInThePagesOrderWhateverOrderTheHostGave() {
        val rows = listOf(row("sync", TrackedGroup.SYNC), row("weather", TrackedGroup.WEATHER), row("where", TrackedGroup.WHERE), row("use", TrackedGroup.USE))
        assertEquals(
            listOf(TrackedGroup.WHERE, TrackedGroup.USE, TrackedGroup.WEATHER, TrackedGroup.SYNC),
            Tracked.grouped(rows).map { it.first },
        )
    }

    @Test fun rowsKeepTheHostsOrderWithinAGroupNotTheAlphabet() {
        val rows = listOf(row("z", TrackedGroup.USE, "Zebra"), row("a", TrackedGroup.USE, "Apple"), row("m", TrackedGroup.USE, "Mango"))
        assertEquals(listOf("z", "a", "m"), Tracked.grouped(rows).single().second.map { it.id })
    }

    @Test fun anotherAppsRowIsASwitchOnlyWhenTheAppAnswered() {
        var turned: Boolean? = null
        var opened = 0
        val absent = Tracked.theirs(null, read = true, set = { turned = it }, openLabel = "Open euweather") { opened++ }
        assertTrue(absent is TrackedControl.Elsewhere)
        absent as TrackedControl.Elsewhere
        assertEquals("On", absent.state)
        assertEquals("Open euweather", absent.actionLabel)
        absent.action!!()
        assertEquals(1, opened)
        assertEquals(null, (Tracked.theirs(null, read = null, set = {}, openLabel = "Open x") {} as TrackedControl.Elsewhere).state)

        val answered = Tracked.theirs(false, read = true, set = { turned = it }, openLabel = "Open euweather") { opened++ }
        assertTrue(answered is TrackedControl.Switch)
        answered as TrackedControl.Switch
        assertEquals(false, answered.on)   // what the app says, not what was read some other way
        answered.set(true)
        assertEquals(true, turned)
    }

    @Test fun anAppsNamedSwitchesAreOneRowEachInItsOrder() {
        val turned = ArrayList<Pair<String, Boolean>>()
        val rows = Tracked.eachNamed("eusafe.app.", TrackedGroup.SYNC,
            listOf(Tracked.Named("eutime", true, "eutime"), Tracked.Named("eumeter", false, "eumeter")),
            name = { "${it.name} in sealed backups" }, line = { "eusafe" }) { id, on -> turned += id to on }
        assertEquals(listOf("eusafe.app.eutime", "eusafe.app.eumeter"), rows.map { it.id })
        assertEquals("eutime in sealed backups", rows[0].name)
        (rows[1].control as TrackedControl.Switch).set(true)
        assertEquals(listOf("eumeter" to true), turned)
        assertTrue(Tracked.eachNamed("x.", TrackedGroup.SYNC, emptyList(), { it.name }, { "" }) { _, _ -> }.isEmpty())
    }

    @Test fun aKindWithNothingIsNotShown() {
        assertTrue(Tracked.grouped(emptyList()).isEmpty())
        assertEquals(listOf(TrackedGroup.FILES), Tracked.grouped(listOf(row("f", TrackedGroup.FILES))).map { it.first })
    }

    @Test fun theOrderOfKindsIsTheOneAsked() {
        assertEquals(
            listOf("Where you are", "Phone and app use", "Messages and notifications", "Weather", "Time", "Files", "Sync and backups", "What leaves this device"),
            TrackedGroup.entries.map { it.title(phone = true) },
        )
        assertEquals("Computer and app use", TrackedGroup.USE.title(phone = false))
    }

    @Test fun searchFindsThePageByItsNameAndByWhatPeopleCallIt() {
        val entry = com.eumeter.ui.cabinet.SearchEntry(
            key = Tracked.SEARCH_KEY, kind = com.eumeter.ui.cabinet.DrawerListItem.Kind.PANEL, name = Tracked.TITLE, text = Tracked.SEARCH_WORDS,
        )
        fun hits(q: String) = com.eumeter.ui.cabinet.CabinetSearch.run(q, listOf(entry)).total
        for (q in listOf("recorded", "what is recorded", "tracked", "privacy", "location", "weather", "leaves device")) assertEquals(q, 1, hits(q))
        assertEquals(0, hits("zebra"))
    }
}
