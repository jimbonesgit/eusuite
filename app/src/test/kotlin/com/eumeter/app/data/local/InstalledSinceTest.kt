package com.eumeter.app.data.local

import org.junit.Assert.assertEquals
import org.junit.Test

/** A tile for each newly installed app (Jim, 2026-12-27): which apps are new. */
class InstalledSinceTest {
    @Test fun onlyWhatCameAfterInTheOrderItCame() {
        // when each first came onto the phone; 0 = the phone does not know it (any more)
        val apps = mapOf("org.madeup.old" to 100L, "org.madeup.zebra" to 210L, "org.madeup.apple" to 220L, "org.madeup.gone" to 0L)
        assertEquals(listOf("org.madeup.zebra", "org.madeup.apple"), installedSince(apps, 200L))
        assertEquals(listOf("org.madeup.apple"), installedSince(apps, 210L))
        assertEquals(emptyList<String>(), installedSince(apps, 220L))
    }
}
