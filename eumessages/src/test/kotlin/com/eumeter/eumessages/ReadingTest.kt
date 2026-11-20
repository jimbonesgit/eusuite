package com.eumeter.eumessages

import com.eumeter.eumessages.Reading.Route
import com.eumeter.look.EuSelections
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReadingTest {
    @Test fun textsAreReadInThePhonesStoreOnlyAsTheSmsApp() {
        assertEquals(Route.SMS, Reading.route(Sms.PKG, "sms:700900123", smsApp = true, signalOwns = false, tellApp = false, appHasButton = false))
        assertEquals(Route.HERE_ONLY, Reading.route(Sms.PKG, "sms:700900123", smsApp = false, signalOwns = false, tellApp = true, appHasButton = true))
    }

    @Test fun signalOneToOneSendsReadsGroupsStayHere() {
        assertEquals(Route.SIGNAL, Reading.route("org.thoughtcrime.securesms", "aci:abc", smsApp = false, signalOwns = true, tellApp = false, appHasButton = false))
        assertEquals(Route.HERE_ONLY, Reading.route("org.thoughtcrime.securesms", "grp:xyz", smsApp = false, signalOwns = true, tellApp = true, appHasButton = true))
    }

    @Test fun notificationChatsPressTheAppsButtonOnlyWhenAskedAndThereIsOne() {
        assertEquals(Route.APP_BUTTON, Reading.route("com.whatsapp", "Ann", smsApp = true, signalOwns = false, tellApp = true, appHasButton = true))
        assertEquals(Route.HERE_ONLY, Reading.route("com.whatsapp", "Ann", smsApp = true, signalOwns = false, tellApp = false, appHasButton = true))
        assertEquals(Route.HERE_ONLY, Reading.route("com.whatsapp", "Ann", smsApp = true, signalOwns = false, tellApp = true, appHasButton = false))
    }

    @Test fun theSelectionsRules() {
        assertEquals(setOf(1L, 2L), EuSelections.toggle(setOf(1L), 2L))
        assertEquals(setOf(1L), EuSelections.toggle(setOf(1L, 2L), 2L))
        assertEquals(setOf(2L), EuSelections.keepOnly(setOf(1L, 2L), listOf(2L, 3L)))
        assertTrue(EuSelections.allPicked(setOf(1L, 2L), listOf(1L, 2L)))
        assertFalse(EuSelections.allPicked(setOf(1L), listOf(1L, 2L)))
        assertFalse(EuSelections.allPicked(emptySet<Long>(), emptyList()))
    }
}
