package com.eumeter.eumessages

import com.eumeter.eumessages.Calls.Seen
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Calls are routed, never carried (shared/Calls.kt): reading call notifications, one row per call, where a tap goes. */
class CallsTest {

    private val wa = "com.whatsapp"

    @Test fun whatsappIncomingIsRingingFromThePerson() {
        val c = Calls.read(Seen(wa, category = "call", ongoing = true, title = "Ana", text = "Incoming voice call", actions = listOf("Decline", "Answer"), key = "k1", begin = 1000))!!
        assertEquals(Calls.RINGING, c.state)
        assertEquals("Ana", c.who)
        assertFalse(c.video); assertFalse(c.out)
        assertEquals("Incoming voice call", Calls.line(c))
    }

    @Test fun callStyleNamesThePersonAndVideo() {
        val c = Calls.read(Seen(wa, template = "android.app.Notification\$CallStyle", callType = 1, title = "WhatsApp video call", text = "Incoming video call", person = "Ben", personUri = "tel:+44 7700 900123", key = "k"))!!
        assertEquals("Ben", c.who); assertTrue(c.video); assertEquals(Calls.RINGING, c.state)
        assertEquals("+447700900123", Calls.number(Seen(wa, personUri = "tel:+44 7700 900123"), c))
    }

    @Test fun ongoingWithClockIsAnswered() {
        val c = Calls.read(Seen(wa, category = "call", ongoing = true, title = "Ana", text = "Ongoing voice call", actions = listOf("Hang up"), chronometer = true, key = "k2"))!!
        assertEquals(Calls.ONGOING, c.state); assertTrue(c.answered)
        assertEquals("On a voice call", Calls.line(c))
    }

    @Test fun callingOutIsOutgoingNotAnswered() {
        val c = Calls.read(Seen(wa, category = "call", ongoing = true, title = "Ana", text = "Ringing…", actions = listOf("Hang up"), key = "k3"))!!
        assertTrue(c.out); assertFalse(c.answered)
        assertEquals("Calling…", Calls.line(c))
    }

    @Test fun missedByCategoryWordsOrChannel() {
        val a = Calls.read(Seen("com.google.android.dialer", category = "missed_call", title = "Missed call", text = "+44 7700 900123", key = "m"))!!
        assertEquals(Calls.MISSED, a.state); assertEquals("+44 7700 900123", a.who)
        assertEquals("+447700900123", Calls.number(Seen("x"), a))
        val b = Calls.read(Seen(wa, title = "Ana", text = "3 missed voice calls", channel = "missed_calls", key = "m2"))!!
        assertEquals(3, b.count); assertEquals("3 missed voice calls", Calls.line(b))
        val c = Calls.read(Seen(wa, title = "Missed video call", text = "Ana", key = "m3"))!!
        assertEquals("Ana", c.who); assertTrue(c.video); assertEquals(Calls.MISSED, c.state)
    }

    @Test fun aChatMessageAboutACallIsNotACall() {
        assertNull(Calls.read(Seen(wa, category = "msg", template = "android.app.Notification\$MessagingStyle", title = "Ana", text = "Missed call", key = "x")))
        assertNull(Calls.read(Seen(wa, category = "msg", title = "Ana", text = "sorry I missed your call", key = "x")))
        assertNull(Calls.read(Seen("com.example.news", title = "Breaking", text = "Call for papers", key = "x")))
    }

    @Test fun nobodyNamedIsNotFiled() {
        assertNull(Calls.read(Seen(wa, category = "call", ongoing = true, title = "WhatsApp", text = "Incoming voice call", key = "x"), appLabel = "WhatsApp"))
    }

    @Test fun discordVoiceChannelWithPeopleAndPlace() {
        val c = Calls.read(Seen(Calls.DISCORD, title = "Friends", text = "Ana, Ben and 2 others are in voice in General", key = "d", begin = 5))!!
        assertEquals(Calls.ROOM, c.state); assertTrue(c.isRoom)
        assertEquals(listOf("Ana", "Ben"), c.people)
        assertEquals("General", c.room); assertEquals("Friends", c.place)
        assertEquals("In a voice channel: General (Friends), with Ana, Ben", Calls.line(c))
        assertEquals("", c.link)
    }

    @Test fun discordVoiceConnectedAndLink() {
        val c = Calls.read(Seen(Calls.DISCORD, ongoing = true, title = "Voice Connected", text = "General / Friends",
            more = listOf("https://discord.com/channels/123456789012345678/876543210987654321"), key = "d2"))!!
        assertEquals("General", c.room); assertEquals("Friends", c.place)
        assertEquals("https://discord.com/channels/123456789012345678/876543210987654321", c.link)
        assertEquals("Open in Discord", Calls.callBack(Calls.DISCORD, "", c)!!.label)
        val over = Calls.ended(c)
        assertTrue(over.isRoom); assertFalse(over.live)
        assertTrue(Calls.line(over).startsWith("Was in a voice channel"))
    }

    @Test fun discordMessagesAreNotRooms() {
        assertNull(Calls.read(Seen(Calls.DISCORD, template = "android.app.Notification\$MessagingStyle", category = "msg", title = "Ana", text = "are you in voice?", key = "x")))
    }

    @Test fun encodeRoundTrips() {
        val c = Calls.Call(Calls.ROOM, video = true, who = "A", room = "Gen", place = "F", people = listOf("A", "B"), link = "https://discord.com/channels/1/2", tok = "p|k|1", count = 2, voice = true)
        assertEquals(c, Calls.decode(Calls.encode(c)))
        assertNull(Calls.decode(null)); assertNull(Calls.decode("")); assertNull(Calls.decode("hello"))
    }

    private fun kept(id: Long, time: Long, c: Calls.Call) = Calls.Kept(id, time, c)

    @Test fun ringingThenAnsweredThenOverIsOneRow() {
        val ring = Calls.Call(Calls.RINGING, who = "Ana", tok = "wa|a|1")
        val first = Calls.place(emptyList(), ring, 1000)
        assertNull(first.update)
        // answered: WhatsApp posts the call under way under another notification
        val on = Calls.Call(Calls.ONGOING, who = "Ana", answered = true, tok = "wa|b|2")
        val second = Calls.place(listOf(kept(7, 1000, first.call)), on, 9000)
        assertEquals(7L, second.update); assertTrue(second.call.answered); assertFalse(second.call.out)
        // its notification goes: over, answered
        val over = Calls.ended(second.call)
        assertEquals("Voice call", Calls.line(over))
    }

    @Test fun ringingGoneThenMissedIsOneRow() {
        val ring = Calls.ended(Calls.Call(Calls.RINGING, who = "Ana", tok = "wa|a|1"))
        assertEquals("Incoming voice call, ended", Calls.line(ring))
        val missed = Calls.Call(Calls.MISSED, who = "Ana", tok = "wa|m|3")
        val p = Calls.place(listOf(kept(3, 1000, ring)), missed, 40_000)
        assertEquals(3L, p.update); assertEquals(Calls.MISSED, p.call.state)
        assertTrue(Calls.isNews(ring, p.call)); assertFalse(Calls.isNews(p.call, p.call))
    }

    @Test fun missedAfterAnAnsweredCallOrLaterIsAnotherCall() {
        val answered = Calls.Call(Calls.ENDED, who = "Ana", answered = true, tok = "a")
        assertNull(Calls.place(listOf(kept(1, 1000, answered)), Calls.Call(Calls.MISSED, who = "Ana", tok = "b"), 30_000).update)
        val unanswered = Calls.Call(Calls.ENDED, who = "Ana", tok = "a")
        assertNull(Calls.place(listOf(kept(1, 1000, unanswered)), Calls.Call(Calls.MISSED, who = "Ana", tok = "b"), 1000 + Calls.FOLLOWS + 1).update)
    }

    @Test fun theSameNotificationAgainUpdatesItsRow() {
        val m = Calls.Call(Calls.MISSED, who = "Ana", tok = "t", count = 1)
        val p = Calls.place(listOf(kept(5, 10, m), kept(4, 5, Calls.Call(Calls.ENDED, tok = "old"))), m.copy(count = 2), 999_999)
        assertEquals(5L, p.update); assertEquals(2, p.call.count)
    }

    @Test fun aRingingNotificationRestampedIsTheSameCall() {
        val ring = Calls.Call(Calls.RINGING, who = "Ana", tok = "wa|0|key|1000")
        val again = ring.copy(tok = "wa|0|key|1500")
        assertEquals(9L, Calls.place(listOf(kept(9, 1000, ring)), again, 1500).update)
        // but a second ringing from another notification is another call
        assertNull(Calls.place(listOf(kept(9, 1000, ring)), ring.copy(tok = "wa|0|other|1500"), 1500).update)
    }

    @Test fun waysSayHonestlyWhatTheyDo() {
        val w = Calls.callBack("com.whatsapp", "+44 7700 900123")!!
        assertEquals("https://wa.me/447700900123", w.uri); assertFalse(w.starts); assertTrue("no public link" in w.honest)
        val s = Calls.callBack(Calls.SIGNAL_PKG, "+447700900123")!!
        assertEquals("sgnl://signal.me/#p/+447700900123", s.uri)
        val t = Calls.callBack("com.google.android.dialer", "+44 7700 900123")!!
        assertEquals("tel:+447700900123", t.uri); assertEquals("Call back", t.label)
        assertNull(Calls.callBack("com.whatsapp", ""))
        assertNotNull(Calls.deskWay("com.whatsapp", "447700900123", null))
        assertEquals("https://discord.com/channels/@me/123456789012345678", Calls.discordLink("see https://ptb.discord.com/channels/@me/123456789012345678 now"))
    }

    @Test fun phoneLine() {
        assertTrue(Calls.isPhoneLine("com.google.android.dialer")); assertTrue(Calls.isPhoneLine("com.samsung.android.incallui")); assertFalse(Calls.isPhoneLine("com.whatsapp"))
    }
}
