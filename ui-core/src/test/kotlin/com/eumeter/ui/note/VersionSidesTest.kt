package com.eumeter.ui.note

import com.eumeter.app.domain.sync.TextPieces
import com.eumeter.ui.note.VersionSides.Side
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

/** The two versions of a note are never named alike (Jim, 2026-11-22). */
class VersionSidesTest {
    private val berlin = ZoneId.of("Europe/Berlin")
    private fun at(s: String): Long = LocalDateTime.parse(s).atZone(berlin).toInstant().toEpochMilli()
    private val now = at("2026-11-22T15:00:00")

    private fun distinct(l: VersionSides.Labels) {
        assertNotEquals(l.mine.keep, l.theirs.keep)
        assertNotEquals(l.mine.only, l.theirs.only)
        assertNotEquals(l.mine.by, l.theirs.by)
        assertNotEquals(l.mine.noun, l.theirs.noun)
    }

    @Test fun sameDeviceLeadsWithNewerOlderAndTimesAndSaysTheDeviceOnce() {
        val l = VersionSides.of(Side("model1", at("2026-11-22T14:05:00")), Side("model1", at("2026-11-22T13:20:00")), now, berlin)
        assertEquals("Both were written on model1.", l.sameDevice)
        assertEquals("Keep the newer (today 14:05)", l.mine.keep)
        assertEquals("Keep the older (today 13:20)", l.theirs.keep)
        assertEquals("Only the older (today 13:20)", l.theirs.only)
        assertEquals("in the newer version (today 14:05)", l.mine.by)
        assertEquals("the older version (today 13:20)", l.theirs.noun)
        // the device is not repeated on the buttons
        assertTrue("model1" !in l.mine.keep && "model1" !in l.theirs.keep)
        distinct(l)
    }

    @Test fun differentDevicesKeepTheNameAndStillSayWhenAndWhichIsNewer() {
        val l = VersionSides.of(Side("this device", at("2026-11-21T09:00:00")), Side("model1", at("2026-11-22T14:05:00")), now, berlin)
        assertNull(l.sameDevice)
        assertEquals("Keep this device's (yesterday 09:00, older)", l.mine.keep)
        assertEquals("Keep model1's (today 14:05, newer)", l.theirs.keep)
        assertEquals("on model1 (today 14:05, newer)", l.theirs.by)
        assertEquals("model1's version (today 14:05, newer)", l.theirs.noun)
        distinct(l)
    }

    @Test fun theSameMinuteIsToldApartBySeconds() {
        val l = VersionSides.of(Side("model1", at("2026-11-22T14:05:07")), Side("model1", at("2026-11-22T14:05:41")), now, berlin)
        assertEquals("Keep the older (today 14:05:07)", l.mine.keep)
        assertEquals("Keep the newer (today 14:05:41)", l.theirs.keep)
        distinct(l)
    }

    @Test fun noOrderToSpeakOfIsTheOneShownAndTheOther() {
        val t = at("2026-11-22T14:05:07")
        for (l in listOf(
            VersionSides.of(Side("model1", t), Side("model1", t), now, berlin),
            VersionSides.of(Side("model1", null), Side("model1", null), now, berlin),
        )) {
            assertEquals("Keep the one shown", l.mine.keep)
            assertEquals("Keep the other one", l.theirs.keep)
            distinct(l)
        }
        // one time known: said on the side that has it
        val l = VersionSides.of(Side("model1", null), Side("model1", t), now, berlin)
        assertEquals("Keep the one shown", l.mine.keep)
        assertEquals("Keep the other one (today 14:05)", l.theirs.keep)
        distinct(l)
    }

    @Test fun twoUnnamedWritersAreToldApartByTimeWithoutClaimingOneDevice() {
        val l = VersionSides.of(
            Side("another device", at("2026-11-22T14:05:00"), writerId = "w1"),
            Side("another device", at("2026-11-22T13:20:00"), writerId = "w2"), now, berlin,
        )
        assertNull(l.sameDevice)
        assertEquals("Keep the newer (today 14:05)", l.mine.keep)
        distinct(l)
    }

    @Test fun whenWordsAreRelativeWhileRecent() {
        assertEquals("today 14:05", VersionSides.whenWords(at("2026-11-22T14:05:00"), now, berlin))
        assertEquals("yesterday 23:59", VersionSides.whenWords(at("2026-11-21T23:59:00"), now, berlin))
        assertEquals("Tue 07:30", VersionSides.whenWords(at("2026-11-17T07:30:00"), now, berlin))
        assertEquals("3 Nov, 07:30", VersionSides.whenWords(at("2026-11-03T07:30:00"), now, berlin))
        // another year: the full date, as the family writes one (eu-common EuDate)
        assertEquals("2025/11/03 07:30", VersionSides.whenWords(at("2025-11-03T07:30:00"), now, berlin))
    }

    @Test fun deltaSaysWhatEachSideChanged() {
        assertEquals("+3 lines, −1", VersionSides.delta(3, 1))
        assertEquals("+1 line", VersionSides.delta(1, 0))
        assertEquals("−2 lines", VersionSides.delta(0, 2))
        assertEquals("", VersionSides.delta(0, 0))
        val pieces = TextPieces.threeWay("a\nb\nc", "a\nb\nc\nmine1\nmine2", "a\nc")
        val l = VersionSides.of(
            Side("model1", at("2026-11-22T14:05:00")), Side("model1", at("2026-11-22T13:20:00")), now, berlin,
            TextPieces.summarize(pieces),
        )
        assertEquals("+2 lines", l.mine.delta)
        assertEquals("−1 line", l.theirs.delta)
        assertEquals(
            "Since they last agreed: the newer version (today 14:05) +2 lines; the older version (today 13:20) −1 line.",
            l.deltaLine,
        )
        // no shared base: nothing is claimed
        assertEquals("", VersionSides.of(Side("a", 1), Side("b", 2), now, berlin).deltaLine)
    }
}
