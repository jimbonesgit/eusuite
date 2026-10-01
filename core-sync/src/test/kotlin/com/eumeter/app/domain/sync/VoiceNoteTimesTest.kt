package com.eumeter.app.domain.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

class VoiceNoteTimesTest {

    private val tokyo = TimeZone.getTimeZone("Asia/Tokyo")

    private fun local(ms: Long, zone: TimeZone = tokyo): String =
        SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.ROOT).apply { timeZone = zone }.format(ms)

    private fun named(name: String) = VoiceNoteTimes.fromFileName(name, tokyo)

    @Test
    fun `the recorder's own pattern`() {
        val f = named("2024-03-09_142501.m4a")!!
        assertTrue(f.hasTime)
        assertEquals("2024-03-09 14:25:01", local(f.timestamp))
    }

    @Test
    fun `compact, dotted and prefixed forms`() {
        assertEquals("2024-03-09 14:25:01", local(named("20240309_142501.m4a")!!.timestamp))
        assertEquals("2024-03-09 14:25:01", local(named("2024-03-09 14.25.01.mp3")!!.timestamp))
        assertEquals("2024-03-09 14:25:01", local(named("Recording 2024-03-09 14-25-01")!!.timestamp))
        assertEquals("2024-03-09 14:25:01", local(named("PXL_20240309_142501123.ogg")!!.timestamp))
        assertEquals("2024-03-09 14:25:01", local(named("AUD-20240309-142501.opus")!!.timestamp))
    }

    @Test
    fun `a bare date is local noon and says it has no time`() {
        val f = named("interview 2024-03-09.wav")!!
        assertFalse(f.hasTime)
        assertEquals("2024-03-09 12:00:00", local(f.timestamp))
    }

    @Test
    fun `numbers that are not dates are not dates`() {
        assertNull(named("1723456789012.m4a"))          // an epoch
        assertNull(named("audio_17234567890123.m4a"))   // fourteen digits, month 45
        assertNull(named("2024-13-40_250000.m4a"))
        assertNull(named("voice memo 7.m4a"))
        assertNull(named("2024-02-30.m4a"))
    }

    @Test
    fun `a bad time of day still leaves the date`() {
        val f = named("2024-03-09_996100.m4a")!!
        assertFalse(f.hasTime)
        assertEquals("2024-03-09 12:00:00", local(f.timestamp))
    }

    @Test
    fun `the container date is UTC, and the 1904 placeholder is nothing`() {
        val ms = VoiceNoteTimes.fromContainerDate("20240309T052501.000Z")!!
        assertEquals("2024-03-09 14:25:01", local(ms))
        assertEquals(ms, VoiceNoteTimes.fromContainerDate("20240309T052501Z"))
        assertNull(VoiceNoteTimes.fromContainerDate("19040101T000000.000Z"))
        assertNull(VoiceNoteTimes.fromContainerDate("19700101T000000.000Z"))
        assertNull(VoiceNoteTimes.fromContainerDate("2019"))
        assertNull(VoiceNoteTimes.fromContainerDate(null))
    }
}
