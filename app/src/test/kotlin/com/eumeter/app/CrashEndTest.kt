package com.eumeter.app

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CrashEndTest {
    private val now = 1_000_000_000L

    @Test fun aLoneCrashOfTheHomeScreenIsNotShownToAndroidWhichWouldForgetTheChoice() {
        assertTrue(CrashEnd.quietly(isHome = true, lastCrashAt = 0, now = now))
        assertTrue(CrashEnd.quietly(isHome = true, lastCrashAt = now - 61_000, now = now))
    }

    @Test fun aSecondOneWithinAMinuteAndAnyCrashOfAnOrdinaryAppAreAndroids() {
        assertFalse(CrashEnd.quietly(isHome = true, lastCrashAt = now - 5_000, now = now))
        assertFalse(CrashEnd.quietly(isHome = false, lastCrashAt = 0, now = now))
    }

    @Test fun theWholeTraceIsOnDiskAndACrashThatCannotBeWrittenSaysSo() {
        val dir = java.nio.file.Files.createTempDirectory("crash-end").toFile()
        val log = java.io.File(dir, CrashEnd.LOG)
        assertTrue(CrashEnd.write(log, "main", IllegalStateException("outer", RuntimeException("the cause"))))
        val text = log.readText()
        assertTrue(text.contains("thread=main") && text.contains("IllegalStateException: outer"))
        assertTrue(text.contains("Caused by: java.lang.RuntimeException: the cause") && text.contains("at com.eumeter.app.CrashEndTest"))
        assertFalse(CrashEnd.write(java.io.File(dir, "no-such-folder/crash.log"), "main", RuntimeException()))
    }

    @Test fun aCrashAndroidWasNotToldOfIsSaidOnce() {
        val dir = java.nio.file.Files.createTempDirectory("crash-end").toFile()
        assertFalse(CrashEnd.takeUnsaid(dir))
        java.io.File(dir, "crash.unsaid").writeText("")
        assertTrue(CrashEnd.takeUnsaid(dir))
        assertFalse(CrashEnd.takeUnsaid(dir))
    }
}
