package com.eumeter.eusync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * NOBODY SHOULD NOTICE EUSYNC (Jim, 2026-12-26: "eusync is meant to be nicest oepration when you dont even need to
 * notice it it just works"). On the phone a screen of eusync's opens by a person's press and in no other way. This
 * reads the app's own source and its manifest: a start from a service, a receiver, a worker or the link fails here
 * until it is written into a list below, with the press it belongs to.
 */
class NothingComesForwardTest {
    private val files = File("src/main/kotlin").walkTopDown().filter { it.extension == "kt" }.toList().also { assertTrue("run in the module's own folder", it.isNotEmpty()) }

    /** The files in which [what] stands in a line of code. */
    private fun where(what: Regex): Set<String> = files.filter { f ->
        f.readLines().map { it.trim() }.any { !it.startsWith("*") && !it.startsWith("//") && !it.startsWith("/*") && what.containsMatchIn(it) }
    }.map { it.name }.toSortedSet()

    @Test fun `a screen is started only from a screen, or the quick-settings tile`() = assertEquals(
        // buttons on eusync's own screens; NearbyTile: the tile the person taps
        setOf("MainActivity.kt", "NearbyScreen.kt", "NearbyTile.kt", "WhatSyncedScreen.kt"),
        where(Regex("""startActivit(y|ies|yAndCollapse|yForResult)\(|startIntentSender|EuSeam\.open\(|EuPin\.|EuNearby\.\w*[sS]end|moveTaskToFront|setShowWhenLocked|setTurnScreenOn""")),
    )

    @Test fun `what may be opened later is a notice's tap or the tile, never sent by eusync itself`() {
        assertEquals(
            // EusyncWorker: "eusync has stopped syncing"; NearbyLink: a page, a file, the codes, gone and back; NearbyTile: its own press
            setOf("EusyncWorker.kt", "NearbyLink.kt", "NearbyTile.kt"),
            where(Regex("""PendingIntent\.getActivit""")),
        )
        assertEquals("a notice that opens itself over what is in front", emptySet<String>(), where(Regex("""setFullScreenIntent|\bfullScreenIntent""")))
        // ".send()" is how a PendingIntent is fired by the program that made it
        assertEquals(emptySet<String>(), where(Regex("""\.send\(\s*\)""")))
    }

    @Test fun `eusync does not hear the screen or the unlock, and may not draw over others`() {
        val manifest = File("src/main/AndroidManifest.xml").readText()
        for (w in listOf("USE_FULL_SCREEN_INTENT", "SYSTEM_ALERT_WINDOW", "USER_PRESENT", "USER_UNLOCKED", "SCREEN_ON", "showWhenLocked", "turnScreenOn")) assertTrue("$w in the manifest", w !in manifest)
        assertEquals(emptySet<String>(), where(Regex("""ACTION_USER_PRESENT|ACTION_SCREEN_ON|ACTION_USER_UNLOCKED|TYPE_APPLICATION_OVERLAY""")))
    }
}
