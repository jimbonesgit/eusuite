package com.eumeter.euinstaller.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** An older build is never put over a newer one (core/Family.kt, olderThanHere; gradle/eu-version.properties). */
class VersionTest {
    private fun build(code: Long, sum: String = "b".repeat(64), built: Long = 2_000) =
        PhoneBuild("eumusic", "com.eumeter.eumusic", "eumusic.apk", 10, sum, built, code, "2026-12-21", 26, Family.RELEASE_CERT)

    @Test fun `a newer or equal number may go on`() {
        assertNull(olderThanHere(2026122201, 2026122201, 2026122101))
        assertNull(olderThanHere(2026122101, 2026122101, 2026122101))   // the same release's build over one's own of that release
    }

    @Test fun `a new app has nothing to be older than`() = assertNull(olderThanHere(2026122101, 2026122101, null))

    @Test fun `the first numbered release goes over everything shipped before it`() {
        for (old in listOf(1L, 3L, 34L, 2477L, 2016203026L)) assertNull(olderThanHere(2026122101, 2026122101, old))
    }

    @Test fun `a lower number is refused, in words that name both`() {
        val why = olderThanHere(2026122101, 2026122101, 2026122201)!!
        assertTrue(why.contains("2026122101") && why.contains("2026122201") && why.contains("older"))
    }

    @Test fun `a download whose number is not the list's is refused`() {
        assertTrue(olderThanHere(2026122201, 2026122101, 2026122101)!!.contains("not the one the list names"))
        assertTrue(olderThanHere(2026122101, 2026122201, null)!!.contains("not the one the list names"))
    }

    @Test fun `a listed build with a lower number is never offered as an update, whatever its dates say`() {
        // put on from the list, then the list names an older-numbered build made "later": not an update
        val here = Installed("2026-12-22", lastUpdate = 1_000, sha256 = "a".repeat(64), fromList = true, versionCode = 2026122201)
        assertEquals(Kind.NEWER_HERE, decide(build(2026122101, built = 9_000), here, "", 35))
        // the same number, another file: the list is followed as before
        assertEquals(Kind.UPDATE, decide(build(2026122201, built = 9_000), here, "", 35))
        // a higher one: an update
        assertEquals(Kind.UPDATE, decide(build(2026122301), here, "", 35))
        // the very file that is here is up to date whatever the numbers
        assertEquals(Kind.UP_TO_DATE, decide(build(2026122101, sum = "a".repeat(64)), here, "", 35))
    }

    @Test fun `with no number to compare the old rules stand`() {
        val here = Installed("0.1.0", lastUpdate = 1_000, sha256 = "a".repeat(64))
        assertEquals(Kind.UPDATE, decide(build(1, built = 9_000), here, "", 35))
    }
}
