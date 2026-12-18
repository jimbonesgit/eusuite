package com.eumeter.common

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The master key's rules: who it reaches, how the value travels, who may turn it. */
class TonesFamilyTest {
    @Test fun phoneTargetsAreEveryPhoneAppButEumeterAndThoseWithoutTones() {
        val names = TonesFamily.phoneTargets().map { it.name }
        assertFalse("eumeter" in names)
        assertFalse("eumaps" in names)
        assertFalse("eubrowser" in names)
        for (n in listOf("eusync", "euhome", "euview", "eufiles", "euweather", "eumessages", "eusafe", "eutime", "eumail")) assertTrue(n, n in names)
        assertTrue(TonesFamily.phoneTargets().all { it.androidPackage != null })
    }

    @Test fun desktopTargetsAreTheDesktopProgramsOnly() {
        assertEquals(listOf("eusync", "euview", "eufiles", "euweather", "eumessages", "eubrowser", "eusafe", "eutime", "eumail", "eubooks", "eucalendar", "eustudio", "eureferences"), TonesFamily.desktopTargets().map { it.name })
    }

    /** The renamed apps are targets under their names of today only (eulock → eusafe, euclock → eutime). */
    @Test fun noTargetGoesByAFormerName() {
        val names = (TonesFamily.phoneTargets() + TonesFamily.desktopTargets()).map { it.name }
        assertFalse("eulock" in names)
        assertFalse("euclock" in names)
        assertEquals(EuApps.EUTIME, EuApps.byName("euclock").also { assertTrue(it in TonesFamily.desktopTargets()) })
        assertEquals(EuApps.EUSAFE, EuApps.byName("eulock").also { assertTrue(it in TonesFamily.phoneTargets()) })
    }

    @Test fun valueRoundTripsAndNeverGuesses() {
        assertEquals(true, TonesFamily.decode(TonesFamily.encode(true)))
        assertEquals(false, TonesFamily.decode(TonesFamily.encode(false)))
        assertEquals(true, TonesFamily.decode(" TRUE "))
        assertEquals(false, TonesFamily.decode("0"))
        assertNull(TonesFamily.decode(null))
        assertNull(TonesFamily.decode(""))
        assertNull(TonesFamily.decode("maybe"))
    }

    @Test fun onlyEumeterMaySetAnotherAppsSwitch() {
        assertTrue(TonesFamily.mayCallerSet("com.eumeter.app"))
        assertFalse(TonesFamily.mayCallerSet("com.eumeter.eusync"))
        assertFalse(TonesFamily.mayCallerSet(null))
    }
}
