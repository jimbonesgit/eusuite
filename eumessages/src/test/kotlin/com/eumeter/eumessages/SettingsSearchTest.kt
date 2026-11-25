package com.eumeter.eumessages

import com.eumeter.look.EuSettingsSearch
import com.eumeter.look.EuSettingsSearch.Entry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The family's settings search (eu-look EuSettings): every word, any order, in a setting's words; results in the groups' own order. */
class SettingsSearchTest {
    private val entries = listOf(
        Entry("sources", "Where messages come from", "", "Notification access, text messages, Signal, and each app."),
        Entry("sources", "Where messages come from", "Text messages", "SMS app texts bring in"),
        Entry("sources", "Where messages come from", "Signal", "link linked device unlink"),
        Entry("notifications", "Notifications", "", "Who notifies you"),
        Entry("notifications", "Notifications", "Rounds", "times of day held"),
        Entry("appearance", "Appearance", "", "Dark or light"),
        Entry("appearance", "Appearance", "Appearance", "dark light theme text size"),
    )
    private fun find(q: String) = EuSettingsSearch.find(entries, q).map { it.group + "/" + (it.label ?: "") }

    @Test fun nothingAskedFindsNothing() { assertTrue(find("").isEmpty()); assertTrue(find("   ").isEmpty()) }

    @Test fun aSettingIsFoundByItsLabelOrItsOtherWords() {
        assertEquals(listOf("sources/Text messages"), find("sms"))
        assertEquals(listOf("sources/Signal"), find("UNLINK"))
        assertEquals(listOf("notifications/Rounds"), find("times day"))
        assertEquals(listOf("appearance/Appearance"), find("size text"))
    }

    @Test fun aGroupIsFoundByItsNameAndStandsBeforeItsSettings() {
        assertEquals(listOf("notifications/"), find("notifications"))
        assertEquals(listOf("appearance/", "appearance/Appearance"), find("appear"))
        // the group's name may supply some of the words, never all of them
        assertEquals(listOf("notifications/Rounds"), find("notifications rounds"))
    }

    @Test fun resultsKeepTheGroupsOrderNeverAToZ() {
        assertEquals(listOf("sources/Text messages", "appearance/Appearance"), find("text"))
    }

    @Test fun whatIsNotThereIsNotFound() { assertTrue(find("carrier pigeon").isEmpty()) }
}
