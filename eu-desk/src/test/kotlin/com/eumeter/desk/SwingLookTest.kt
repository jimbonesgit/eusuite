package com.eumeter.desk

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class SwingLookTest {
    @Test fun theLookIsOursOnlyWhereTheStartLeftItOut() {
        assertTrue(SwingLook.ours("false"))
        assertFalse(SwingLook.ours(null)); assertFalse(SwingLook.ours("true")); assertFalse(SwingLook.ours(""))
    }

    @Test fun itIsSetOnceOffTheCallersThreadAndNeverWhereComposeSetIt() {
        val was = System.getProperty(SwingLook.OPTION)
        try {
            val n = AtomicInteger(); val done = CountDownLatch(1); var on: Thread? = null
            System.setProperty(SwingLook.OPTION, "true")
            SwingLook.afterFirstFrame { n.incrementAndGet() }
            System.setProperty(SwingLook.OPTION, "false")
            repeat(3) { SwingLook.afterFirstFrame { on = Thread.currentThread(); n.incrementAndGet(); done.countDown() } }
            assertTrue(done.await(5, TimeUnit.SECONDS)); Thread.sleep(100)
            assertEquals(1, n.get())
            assertTrue(on != null && on !== Thread.currentThread())
        } finally { if (was == null) System.clearProperty(SwingLook.OPTION) else System.setProperty(SwingLook.OPTION, was) }
    }

    /** The option stands in every desktop app's start, and it is this file's word for it. */
    @Test fun everyDesktopAppStartsWithoutTheLook() {
        val root = generateSequence(java.io.File("").absoluteFile) { it.parentFile }.first { java.io.File(it, "settings.gradle.kts").isFile }
        assertTrue("-D${SwingLook.OPTION}=false" in java.io.File(root, "build.gradle.kts").readText())
    }
}
