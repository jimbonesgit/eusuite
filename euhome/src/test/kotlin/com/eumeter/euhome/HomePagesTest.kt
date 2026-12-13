package com.eumeter.euhome

import com.eumeter.look.EuSettingsSearch
import com.eumeter.look.EuSettingsSearch.Entry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** euhome's organised page (F4): every section of the single column is in a group, links land in the right one, search finds each. */
class HomePagesTest {
    private val entries = HomePages.groups.flatMap { g ->
        listOf(Entry(g.id, g.title, "", g.about)) + g.items.map { Entry(g.id, g.title, it.label, it.words) }
    }
    private fun find(q: String) = EuSettingsSearch.find(entries, q).map { it.group + "/" + (it.label ?: "") }

    @Test fun everySectionOfTheOldPageIsInExactlyOneGroup() {
        val keys = HomePages.groups.flatMap { g -> g.sections.map { it.key } }
        assertEquals(listOf("lock", "quick", "widgets", "notifs", "usage", "block", "through", "clock", "off", "look"), keys)
        val labels = HomePages.groups.flatMap { g -> g.sections.map { it.label } }
        assertEquals(
            setOf(
                "Screen lock, power menu, notification shade", "Notification dots and eumeter's bell", "Phone use", "App blocking",
                "Let people through a block", "Hide the clock in other apps", "Quick-settings switches", "Other apps' widgets",
                "Turn everything off", "Appearance",
            ),
            labels.toSet(),
        )
        assertEquals(labels.size, labels.toSet().size)
    }

    @Test fun theGroupsStandInTheirOwnOrder() {
        assertEquals(
            listOf(HomePages.HOME, HomePages.NOTIFS, HomePages.BLOCKING, HomePages.CLOCK, HomePages.OFF, HomePages.LOOK),
            HomePages.groups.map { it.id },
        )
    }

    @Test fun aLinkFromEumeterLandsInItsGroupAtItsSection() {
        // the keys MainActivity.askFrom makes of eumeter's asks
        assertEquals(HomePages.HOME to "Quick-settings switches", HomePages.place("quick"))
        assertEquals(HomePages.HOME to "Screen lock, power menu, notification shade", HomePages.place("lock"))
        assertEquals(HomePages.NOTIFS to "Notification dots and eumeter's bell", HomePages.place("notifs"))
        assertEquals(HomePages.BLOCKING to "App blocking", HomePages.place("block"))
        assertEquals(HomePages.BLOCKING to "Let people through a block", HomePages.place("through"))
        assertEquals(HomePages.CLOCK to "Hide the clock in other apps", HomePages.place("clock"))
        assertEquals(HomePages.OFF to "Turn everything off", HomePages.place("off"))
    }

    @Test fun whatRunsNowAndTheStatusStayOnTheFirstPage() {
        assertNull(HomePages.place("blocks").first)
        assertNull(HomePages.place("status").first)
        assertEquals("Running now", HomePages.label("blocks"))
    }

    @Test fun aSectionIsFoundByItsWordsOrWhatAPersonCallsIt() {
        assertEquals(listOf("${HomePages.HOME}/Quick-settings switches"), find("brightness"))
        assertEquals(listOf("${HomePages.NOTIFS}/Phone use"), find("usage access"))
        assertEquals(listOf("${HomePages.BLOCKING}/Let people through a block"), find("contacts"))
        assertEquals(listOf("${HomePages.CLOCK}/Hide the clock in other apps"), find("always-on"))
        assertEquals(listOf("${HomePages.LOOK}/", "${HomePages.LOOK}/Appearance"), find("appearance"))
        assertTrue(find("carrier pigeon").isEmpty())
    }

    @Test fun resultsKeepTheGroupsOrderNeverAToZ() {
        // three sections sit behind Android's Accessibility switch: in the order their groups stand
        assertEquals(
            listOf("${HomePages.HOME}/Screen lock, power menu, notification shade", "${HomePages.BLOCKING}/App blocking", "${HomePages.CLOCK}/Hide the clock in other apps"),
            find("accessibility"),
        )
    }
}
