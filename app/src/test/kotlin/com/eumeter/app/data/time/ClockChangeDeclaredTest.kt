package com.eumeter.app.data.time

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * THE ALARMS ARE ARMED AGAIN WHEN THE CLOCK CHANGES UNDER THEM (2026-12-13).
 * An alarm's signal is an instant worked out from the wall clock; until this
 * day nothing in eumeter heard the zone change, so "07:00" rang at the old
 * zone's seven after a flight. The receiver only works while the manifest
 * names it for both of the system's broadcasts: that is what is pinned here
 * (the re-arming itself is the engines' rescheduleAll, the call a boot makes).
 */
class ClockChangeDeclaredTest {
    private val manifest = listOf(File("src/main/AndroidManifest.xml"), File("app/src/main/AndroidManifest.xml")).first { it.exists() }.readText()

    @Test fun `the receiver is declared for a zone change and for the time being set`() {
        val at = manifest.indexOf("android:name=\".data.time.ClockChangeReceiver\"")
        assertTrue("ClockChangeReceiver is not in the manifest", at > 0)
        val block = manifest.substring(at, manifest.indexOf("</receiver>", at))
        assertTrue(block.contains("android.intent.action.TIMEZONE_CHANGED"))
        assertTrue(block.contains("android.intent.action.TIME_SET"))
    }

    @Test fun `it asks every engine that keeps a time of day to arm again`() {
        val src = listOf(File("src/main/kotlin/com/eumeter/app/data/time/ClockChangeReceiver.kt"), File("app/src/main/kotlin/com/eumeter/app/data/time/ClockChangeReceiver.kt")).first { it.exists() }.readText()
        for (call in listOf("alarmEngine.rescheduleAll()", "reminderEngine.rescheduleAll()", "routineEngine.rescheduleAll()")) assertTrue(call, src.contains(call))
    }
}
