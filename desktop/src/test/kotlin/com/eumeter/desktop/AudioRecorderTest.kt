package com.eumeter.desktop

import com.eumeter.desktop.store.AudioRecorder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * Desktop voice capture. The part that does NOT need a microphone is
 * asserted unconditionally.
 *
 * The parts that do are a probe run by hand, asked for by name:
 * EUMETER_MIC_PROBE=1 scripts/gb :desktop:test --tests '*AudioRecorderTest'.
 * Until 2026-12-22 they ran with every suite wherever there was a
 * microphone, and so recorded a fraction of a second of the room of whoever
 * ran the tests (into a temp file, deleted at once). The microphone is the
 * person's (docs/TESTS.md); and asking the machine for its sound devices
 * from a test's own home can also wait for ever on a sound server that is
 * not there, which hung the suite.
 */
class AudioRecorderTest {

    /** The microphone is opened only when this run was asked to. */
    private fun micAsked() = assumeTrue("a probe: EUMETER_MIC_PROBE", System.getenv("EUMETER_MIC_PROBE") != null)

    @Test
    fun `an idle recorder reports nothing`() {
        val r = AudioRecorder()
        assertFalse(r.isRecording)
        assertEquals(0L, r.elapsedMs())
        assertNull("stopping when idle is a no-op, not an error", r.stop())
    }

    @Test
    fun `support is reported without throwing`() {
        // The UI asks this before offering to record; it must answer on any
        // machine, including one with no sound hardware at all.
        micAsked()
        AudioRecorder().isSupported()
    }

    @Test
    fun `recording writes a real file and reports its duration`() {
        micAsked()
        val r = AudioRecorder()
        if (!r.isSupported()) return  // no microphone here — nothing to assert

        val dir = Files.createTempDirectory("eumeter-audio-test").toFile()
        try {
            val target = File(File(dir, "audio"), "take.wav")
            assertTrue("start should succeed when supported", r.start(target))
            assertTrue(r.isRecording)
            Thread.sleep(400)
            val ms = r.stop()
            assertFalse(r.isRecording)
            assertTrue("a stopped take reports its length", (ms ?: 0L) > 0L)
            assertTrue("the file is created", target.exists())
            assertTrue("and it holds audio, not just a header", target.length() > 44L)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `starting twice does not clobber the first take`() {
        micAsked()
        val r = AudioRecorder()
        if (!r.isSupported()) return

        val dir = Files.createTempDirectory("eumeter-audio-test").toFile()
        try {
            val first = File(File(dir, "audio"), "first.wav")
            val second = File(File(dir, "audio"), "second.wav")
            assertTrue(r.start(first))
            assertFalse("a second start while recording is refused", r.start(second))
            r.stop()
            assertFalse("and the second file is never created", second.exists())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `start creates the audio directory when missing`() {
        micAsked()
        val r = AudioRecorder()
        if (!r.isSupported()) return

        val dir = Files.createTempDirectory("eumeter-audio-test").toFile()
        try {
            val audioDir = File(dir, "audio")
            assertFalse(audioDir.exists())
            val target = File(audioDir, "take.wav")
            assertTrue(r.start(target))
            r.stop()
            assertTrue("the folder's audio/ directory is made on demand", audioDir.isDirectory)
        } finally {
            dir.deleteRecursively()
        }
    }
}
