package com.eumeter.seam

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Fresh review 2026-12-19 (docs/EUSAFE_PROTECT.md P4): a call by authority reaches only the family app's own door.
 * Before, EuSeam.call (and so eusync's carry, eusafe's restore, the link's messages) went to whatever app answered
 * at `com.eumeter.<name>.family`.
 */
class FamilyDoorTest {
    private val family = setOf("com.eumeter.eusync", "com.eumeter.eumessages", "com.eumeter.keys")
    private fun signed(p: String) = p in family

    @Test fun theFamilyAppsOwnDoorSignedAlike() {
        assertTrue(EuSeam.doorIsFamily("com.eumeter.eumessages", "com.eumeter.eusync", "com.eumeter.eumessages", ::signed))
        // an app asking its own door needs no signature check
        assertTrue(EuSeam.doorIsFamily("com.eumeter.eusync", "com.eumeter.eusync", "com.eumeter.eusync") { false })
    }

    @Test fun aSquatterGetsNothing() {
        // another package registered the authority while eumessages is not installed
        assertFalse(EuSeam.doorIsFamily("com.eumeter.eumessages", "com.eumeter.eusync", "com.evil.app", ::signed))
        // or the family app's own package name, signed by someone else
        assertFalse(EuSeam.doorIsFamily("com.eumeter.eumessages", "com.eumeter.eusync", "com.eumeter.eumessages") { false })
        // nobody answers, or the app has no phone package
        assertFalse(EuSeam.doorIsFamily("com.eumeter.eumessages", "com.eumeter.eusync", null, ::signed))
        assertFalse(EuSeam.doorIsFamily(null, "com.eumeter.eusync", "com.eumeter.eumessages", ::signed))
    }
}
