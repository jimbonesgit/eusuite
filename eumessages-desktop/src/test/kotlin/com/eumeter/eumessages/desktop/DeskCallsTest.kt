package com.eumeter.eumessages.desktop

import com.eumeter.eumessages.Calls
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** Calls heard on the desktop's bus: one row per call in the person's conversation, ended when the notification closes. */
class DeskCallsTest {
    @get:Rule val tmp = TemporaryFolder()

    private val signal = "/opt/Signal/signal-desktop"
    private fun note(title: String, body: String, cookie: Long, category: String = "", replaces: Long = 0, actions: List<String> = emptyList(), exe: String = signal, app: String = "Signal") =
        Note(app, title, body, ":1.5", cookie, exe = exe, category = category, replaces = replaces, actions = actions)
    private fun answer(cookie: Long, id: Long) =
        """{"type":"method_return","cookie":9$cookie,"reply_cookie":$cookie,"sender":":1.40","destination":":1.5","payload":{"type":"u","data":[$id]}}"""
    private fun closed(id: Long) =
        """{"type":"signal","sender":":1.40","destination":":1.5","interface":"org.freedesktop.Notifications","member":"NotificationClosed","payload":{"type":"uu","data":[$id,3]}}"""

    @Test fun ringingThenClosedThenMissedIsOneRowInTheChat() {
        val store = Store(tmp.newFolder()); val bus = Bus(store)
        bus.take(note("Ada", "see you at 7", 1))
        bus.take(note("Ada", "Incoming voice call", 2, category = "call.incoming", actions = listOf("Accept", "Decline")))
        bus.line(answer(2, 40))
        val ada = store.conversations(null, "", false, false).single().conv
        val rows = store.messages(ada.id)
        assertEquals(2, rows.size)
        assertEquals(Calls.RINGING, rows.last().call!!.state)
        assertEquals("Incoming voice call", ada.let { store.conv(it.id)!!.lastText })
        bus.line(closed(40))
        assertEquals(Calls.ENDED, store.messages(ada.id).last().call!!.state)
        // Signal says it was missed, a moment later: the same call, now missed — and news
        bus.take(note("Ada", "Missed voice call", 3, category = "call.unanswered"))
        val after = store.messages(ada.id)
        assertEquals(2, after.size)
        assertEquals(Calls.MISSED, after.last().call!!.state)
        assertEquals("Missed voice call", store.conv(ada.id)!!.lastText)
        assertEquals(2, store.conv(ada.id)!!.unread)       // the message, and the missed call
    }

    @Test fun aChatLineAboutACallIsAMessage() {
        val store = Store(tmp.newFolder()); val bus = Bus(store)
        bus.take(note("Ada", "I missed your call, ring me later", 1))
        val ada = store.conversations(null, "", false, false).single().conv
        assertNull(store.messages(ada.id).single().call)
    }

    @Test fun discordVoiceChannelFromItsProgram() {
        val store = Store(tmp.newFolder()); val bus = Bus(store)
        bus.take(note("Friends", "Ana and Ben are in voice in General", 1, exe = "/usr/share/discord/Discord", app = "discord"))
        val conv = store.conversations(null, "", false, false).single().conv
        assertEquals("com.discord", conv.pkg)
        val call = store.messages(conv.id).single().call!!
        assertTrue(call.isRoom)
        assertEquals(listOf("Ana", "Ben"), call.people)
        assertEquals("In a voice channel: General (Friends), with Ana, Ben", store.conv(conv.id)!!.lastText)
    }

    @Test fun discordWordsInAMessageAreNotAChannel() {
        val store = Store(tmp.newFolder()); val bus = Bus(store)
        val discord = "/usr/share/discord/Discord"
        bus.take(note("Ana", "are you in voice tonight?", 1, exe = discord, app = "discord"))
        bus.take(note("Ana", "she is in Paris", 2, exe = discord, app = "discord"))
        val conv = store.conversations(null, "", false, false).single().conv
        assertTrue(store.messages(conv.id).all { it.call == null })
    }

    @Test fun deskDoorsSayWhatTheyDo() {
        val store = Store(tmp.newFolder())
        val c = Conv(1, Sources.WHATSAPP, "t:Ada", "Ada", false, 0, "", "", false, 0, false, false, "", "+44 7700 900123", "", "", "", 0, 0, "")
        val missed = Calls.Call(Calls.MISSED, who = "Ada")
        // no program known: WhatsApp Web's chat address, said honestly
        val (label, honest) = DeskCallRoutes.door(store, c, missed)
        assertEquals("Open chat in WhatsApp", label)
        assertTrue("no link that starts a call" in honest)
        assertEquals("Go to WhatsApp", DeskCallRoutes.door(store, c, Calls.Call(Calls.RINGING, who = "Ada")).first)
    }
}
