package com.eumeter.keys.passkey

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The passkey sheet before the unlock, and when it is left (docs/EUSAFE.md §14.44, 4 and 13). Until 2026-12-24 the
 * lock page named neither the site nor the app and the fingerprint prompt came at once; and a sheet left by Home
 * kept its vault open in a task nobody sees. Made-up names only.
 */
class PasskeyIntroTest {
    @Test fun theSiteAndTheAskerAreNamedBeforeTheUnlock() {
        for (k in PasskeyIntro.Kind.values()) {
            val app = PasskeyIntro.words(k, "tidebank.example", "Tide", "net.madeup.tide", null)
            assertTrue(app, app.contains("tidebank.example") && app.contains("\"Tide\"") && app.contains("net.madeup.tide"))
            val page = PasskeyIntro.words(k, "tidebank.example", "Chrome", "com.android.chrome", "login.tidebank.example")
            assertTrue(page, page.contains("login.tidebank.example") && page.contains("Chrome") && page.contains("tidebank.example"))
            assertTrue(PasskeyIntro.title(k, "tidebank.example").contains("tidebank.example"))
        }
        // an app with no name is said as that, with its id: never a blank that reads as nothing asking
        assertTrue(PasskeyIntro.words(PasskeyIntro.Kind.SIGN, "tidebank.example", "", "net.madeup.tide", null).contains("(no name)"))
    }

    @Test fun leftItLocksAndEndingByItsOwnAnswerItDoesNot() {
        assertTrue(PasskeyIntro.locksWhenLeft(finishing = false))
        assertFalse(PasskeyIntro.locksWhenLeft(finishing = true))
    }
}
