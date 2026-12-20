package com.eumeter.common

import com.eumeter.common.NotifBell.Facts
import com.eumeter.common.NotifBell.Settings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NotifBellTest {
    private val chat = Facts("org.thoughtcrime.securesms", category = "msg", messagingStyle = true)
    private val mail = Facts("com.google.android.gm", category = "email")
    private val mailNoCategory = Facts("eu.faircode.email")
    private val news = Facts("com.example.news")
    private val call = Facts("com.android.dialer", category = "call", ongoing = true, clearable = false, fullScreen = true)
    private val missed = Facts("com.android.dialer", category = "missed_call")
    private val alarm = Facts("com.eumeter.app", category = "alarm", fullScreen = true)
    private val media = Facts("com.spotify.music", category = "transport", ongoing = true, mediaSession = true)
    private val navigation = Facts("com.google.android.apps.maps", category = "navigation", ongoing = true)
    private val download = Facts("com.android.providers.downloads", category = "progress", ongoing = true)
    private val foreground = Facts("com.example.fg", foreground = true)
    private val summary = Facts("org.thoughtcrime.securesms", category = "msg", groupSummary = true)
    private val timer = Facts("com.eumeter.euclock", category = "stopwatch", ongoing = true)

    @Test fun messagesAndEmailsAreToldApart() {
        assertEquals(NotifBell.MESSAGES, NotifBell.kind(chat.pkg, chat.category))
        assertEquals(NotifBell.EMAILS, NotifBell.kind(mail.pkg, mail.category))
        assertEquals(NotifBell.EMAILS, NotifBell.kind(mailNoCategory.pkg, null))
        // a chat inside a mail app says "msg"
        assertEquals(NotifBell.MESSAGES, NotifBell.kind("com.google.android.gm", "msg"))
        assertTrue(NotifBell.isMessage(chat))
        assertTrue(NotifBell.isMessage(mail))
        assertTrue(NotifBell.isMessage(mailNoCategory))
        assertFalse(NotifBell.isMessage(news))
        assertFalse(NotifBell.isMessage(summary))
        assertFalse(NotifBell.isMessage(missed))
        assertFalse(NotifBell.isMessage(Facts("x", messagingStyle = true, ongoing = true)))
    }

    @Test fun keepableTellsButNeverRuns() {
        for (f in listOf(chat, mail, news, call, missed, alarm)) assertTrue(f.toString(), NotifBell.keepable(f))
        for (f in listOf(media, navigation, download, foreground, summary, timer)) assertFalse(f.toString(), NotifBell.keepable(f))
    }

    @Test fun neverTakesDownCallsAlarmsTimersNavigationMediaOrRunning() {
        for (f in listOf(call, missed, alarm, media, navigation, download, foreground, timer)) assertFalse(f.toString(), NotifBell.takeable(f))
        assertFalse(NotifBell.takeable(Facts("x", fullScreen = true)))
        assertFalse(NotifBell.takeable(Facts("x", clearable = false)))
        assertFalse(NotifBell.takeable(Facts("x", category = "reminder", fullScreen = true)))
        for (f in listOf(chat, mail, news, summary)) assertTrue(f.toString(), NotifBell.takeable(f))
    }

    @Test fun keepingFollowsTheSetting() {
        val off = Settings()
        val messages = Settings(keep = NotifBell.KEEP_MESSAGES)
        val messagesAndMail = Settings(keep = NotifBell.KEEP_MESSAGES, emails = true)
        val all = Settings(keep = NotifBell.KEEP_ALL)
        assertFalse(NotifBell.keeps(off, false, chat))
        assertTrue(NotifBell.keeps(messages, false, chat))
        assertFalse(NotifBell.keeps(messages, false, mail))
        assertFalse(NotifBell.keeps(messages, false, news))
        assertTrue(NotifBell.keeps(messagesAndMail, false, mail))
        assertTrue(NotifBell.keeps(all, false, news))
        assertTrue(NotifBell.keeps(all, false, missed))
        assertFalse(NotifBell.keeps(all, false, media))
        // only in the bell keeps all that is keepable, whatever the setting, so nothing vanishes
        assertTrue(NotifBell.keeps(off, true, news))
        assertTrue(NotifBell.keeps(off, true, mail))
        assertFalse(NotifBell.keeps(off, true, navigation))
    }

    @Test fun onlyInBellIsAlwaysOrTheRoom() {
        assertFalse(NotifBell.onlyInBell(Settings(), false))
        assertTrue(NotifBell.onlyInBell(Settings(), true))
        assertTrue(NotifBell.onlyInBell(Settings(always = true), false))
        assertFalse(NotifBell.reads(Settings(), false))
        assertTrue(NotifBell.reads(Settings(), true))
        assertTrue(NotifBell.reads(Settings(keep = NotifBell.KEEP_ALL), false))
    }

    @Test fun settingsTravelTheSeamWhole() {
        for (s in listOf(Settings(), Settings(NotifBell.KEEP_MESSAGES, emails = true), Settings(NotifBell.KEEP_ALL, always = true), Settings(NotifBell.KEEP_OFF, always = true), Settings(always = true, orb = true)))
            assertEquals(s, Settings.parse(s.format()))
        assertEquals(Settings.DEFAULT, Settings.parse(null))
        assertEquals(Settings.DEFAULT, Settings.parse("garbage"))
        // an unknown keep is off; unknown fields are ignored (a newer eumeter, an older euhome)
        assertEquals(Settings(NotifBell.KEEP_OFF, emails = true), Settings.parse("keep=loud;emails=1;colour=red"))
    }

    // ── "always through" overrides "only in the bell" (Jim, 2026-11-20) ──

    @Test fun alwaysThroughIsNeverTakenDownButStillKept() {
        val through = chat.copy(through = true)
        assertTrue(NotifBell.takeable(chat))
        assertFalse(NotifBell.takeable(through))
        // a room's session asks, or "always": either way it passes
        for (only in listOf(NotifBell.onlyInBell(Settings(), roomAsks = true), NotifBell.onlyInBell(Settings(always = true), roomAsks = false))) {
            assertTrue(only)
            assertFalse(only && NotifBell.takeable(through))
            // recorded in the bell like every other notification that passes while only-in-the-bell
            assertTrue(NotifBell.keeps(Settings(), only, through))
        }
        // outside only-in-the-bell nothing changes: kept as the person set it
        assertFalse(NotifBell.keeps(Settings(), false, through))
        assertTrue(NotifBell.keeps(Settings(keep = NotifBell.KEEP_MESSAGES), false, through))
    }

    @Test fun throughMatchesEumessagesKeys() {
        val wa = "com.whatsapp"
        val list = NotifBell.Through.parse(NotifBell.Through.format(listOf(wa to "4915112345678@s.whatsapp.net", "org.telegram.messenger" to "t:Ana")))
        assertEquals(2, list.size)
        // by shortcut id
        assertTrue(NotifBell.Through.matches(list, wa, "4915112345678@s.whatsapp.net", null, "Bea"))
        // by title, a count suffix ignored, conversation title first
        assertTrue(NotifBell.Through.matches(list, "org.telegram.messenger", null, null, "Ana (3 messages)"))
        assertTrue(NotifBell.Through.matches(list, "org.telegram.messenger", null, "Ana", "Someone in Ana"))
        // the same key from another app is another conversation
        assertFalse(NotifBell.Through.matches(list, "com.example.chat", null, null, "Ana"))
        assertFalse(NotifBell.Through.matches(list, wa, "other@s.whatsapp.net", null, "Bea"))
        assertFalse(NotifBell.Through.matches(emptySet(), wa, "4915112345678@s.whatsapp.net", null, null))
    }

    @Test fun throughListSurvivesTheSeam() {
        assertEquals(emptySet<String>(), NotifBell.Through.parse(null))
        assertEquals(emptySet<String>(), NotifBell.Through.parse("garbage\n\t\nno-tab"))
        val back = NotifBell.Through.parse(NotifBell.Through.format(listOf("a" to "t:x y", "b" to "k\twith tab", "" to "dropped", "c" to "")))
        assertEquals(setOf(NotifBell.Through.id("a", "t:x y"), NotifBell.Through.id("b", "k\twith tab")), back)
    }
}
