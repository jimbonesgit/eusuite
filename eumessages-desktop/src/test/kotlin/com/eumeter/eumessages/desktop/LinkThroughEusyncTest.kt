package com.eumeter.eumessages.desktop

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * Messages riding eusync's Nearby (docs/DEVICE_LINK.md): with eusync's link on,
 * eumessages' own Bluetooth helper stands down and the same v1 lines go
 * through eusync's socket; eusync away or its Nearby off, the helper as before.
 */
class LinkThroughEusyncTest {
    @get:Rule val tmp = TemporaryFolder()

    private class Helper : Wire {
        var started = 0; var stopped = 0
        override fun start(onLine: (String) -> Unit) { started++ }
        override fun write(line: String) {}
        override fun stop() { stopped++ }
    }

    /** A stand-in for eusync's family socket. */
    private class FakeEusync {
        @Volatile var offers: List<String>? = null           // null = eusync not running
        @Volatile var linked = false
        val sent = ArrayList<JSONObject>()
        fun ask(req: JSONObject): JSONObject? {
            val o = offers ?: return null
            return when (req.optString("op")) {
                "hello" -> JSONObject().put("ok", true).put("offers", JSONArray(o))
                "linkStatus" -> JSONObject().put("ok", true).put("linked", linked).put("chs", JSONArray(if (linked && "nearby.msg" in o) listOf("msg") else emptyList<String>()))
                "linkSend" -> { synchronized(sent) { sent += req }; JSONObject().put("ok", true) }
                else -> null
            }
        }
    }

    @Test fun messagesRideEusyncWhileItsNearbyIsOnAndTheHelperWhenNot() {
        val store = Store(tmp.newFolder()); val eusync = FakeEusync(); val helpers = ArrayList<Helper>()
        store.setPref("link.addr", "AA:BB"); store.setPref("link.name", "Phone")
        val link = Link(store, null, eusync = eusync::ask, recheckMs = 0) { Helper().also { helpers += it } }
        link.start()
        assertFalse(link.riding); assertEquals(1, helpers.size); assertEquals(1, helpers[0].started)

        // eusync's Nearby comes on (Messages off there): the helper stands down, the settings say what to switch on
        eusync.offers = listOf("nearby")
        link.recheck()
        assertTrue(link.riding); assertEquals(1, helpers[0].stopped); assertTrue(link.ridingMsgOff)
        assertTrue(link.status.contains("switch Messages on there"))

        // Messages on there, the phone linked: the lines go both ways through eusync
        eusync.offers = listOf("nearby", "nearby.msg")
        link.recheck()
        assertFalse(link.ridingMsgOff)
        assertTrue(link.linkIn(JSONObject().put("event", "up")).optBoolean("ok"))
        link.linkIn(JSONObject().put("line", """{"t":"hello","v":1,"epoch":"e1","name":"Pixel"}"""))
        assertTrue(link.up)
        assertTrue(link.status.contains("through eusync's Nearby"))
        val since = synchronized(eusync.sent) { eusync.sent.last() }
        assertEquals("msg", since.getString("ch"))
        assertEquals("since", JSONObject(since.getString("line")).getString("t"))
        val t = System.currentTimeMillis() - 60_000
        link.linkIn(JSONObject().put("line", """{"t":"msg","id":3,"pkg":"org.thoughtcrime.securesms","key":"k","title":"Ada","group":false,"addr":"","sender":"Ada","text":"hi","time":$t,"out":false}"""))
        assertEquals("hi", store.messages(store.conversations(null, "", false, false).single().conv.id).single().text)
        // down: not up any more, said plainly
        link.linkIn(JSONObject().put("event", "down"))
        assertFalse(link.up)
        assertTrue(link.status.contains("out of reach"))

        // eusync goes away: back to this program's own helper, and linkIn is refused
        eusync.offers = null
        link.recheck()
        assertFalse(link.riding); assertEquals(2, helpers.size); assertEquals(1, helpers[1].started)
        assertFalse(link.linkIn(JSONObject().put("event", "up")).optBoolean("ok"))
    }

    @Test fun ridingNeedsNoPhoneChosenHereAndCatchesUpWithALinkAlreadyUp() {
        val store = Store(tmp.newFolder()); val eusync = FakeEusync()
        eusync.offers = listOf("nearby", "nearby.msg"); eusync.linked = true
        val link = Link(store, null, eusync = eusync::ask, recheckMs = 0) { error("no helper while riding") }
        link.start()
        assertTrue(link.riding); assertTrue(link.chosen)
        // the link was up before this program: it asks the phone to say hello again
        assertEquals("again", JSONObject(synchronized(eusync.sent) { eusync.sent.last() }.getString("line")).getString("t"))
    }

    @Test fun noEusyncAndNoPhoneMeansNoLine() {
        val store = Store(tmp.newFolder())
        val link = Link(store, null, eusync = { null }, recheckMs = 0) { error("no phone chosen") }
        link.start()
        assertFalse(link.riding); assertFalse(link.chosen); assertEquals("", link.status)
    }
}
