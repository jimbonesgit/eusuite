package com.eumeter.eusync.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * What actually travels to a joiner.
 *
 * The invite is the whole first impression of a shared room for someone who
 * may never have heard of eusync, so the message has to survive being
 * pasted into any messenger and still be actionable: the code intact (it is
 * what the Join box and the QR both read), and — on Drive — the folder link,
 * because a link is what a non-technical person knows how to open.
 */
class ShareMessageTest {

    @Test
    fun `drive invite carries a real folder link`() {
        val code = InviteCodec.encodeDrive("Kitchen", "1AbC_deF-gHiJkLmNoPqRsTuV")
        val msg = InviteCodec.shareMessage("Kitchen", code, "gdrive")

        assertTrue(
            "a Drive invite must carry the folder link: $msg",
            "https://drive.google.com/drive/folders/1AbC_deF-gHiJkLmNoPqRsTuV" in msg,
        )
        assertTrue("the room is named so the recipient knows what it is", "Kitchen" in msg)
    }

    @Test
    fun `the code survives verbatim, so pasting it back works`() {
        val code = InviteCodec.encodeDrive("Kitchen", "1AbC_deF-gHiJkLmNoPqRsTuV")
        val msg = InviteCodec.shareMessage("Kitchen", code, "gdrive")

        assertTrue("the code must appear untouched", code in msg)
        // The real round trip: whatever the recipient pastes — the whole
        // message, not just the code — has to decode to the same room.
        val back = InviteCodec.decode(msg)
        assertEquals("1AbC_deF-gHiJkLmNoPqRsTuV", back?.folderId)
        assertEquals("Kitchen", back?.name)
    }

    /**
     * THE PASTE A REAL PERSON MAKES.
     *
     * The host sends prose with a code in it, so selecting all of it is the
     * obvious move — and it used to fail, because decode demanded the code
     * at position 0. Every shape of that paste is one invite.
     */
    @Test
    fun `the whole message, a single line, or the bare code all join`() {
        val code = InviteCodec.encodeDrive("Kitchen", "1AbC_deF-gHiJkLmNoPqRsTuV")
        val msg = InviteCodec.shareMessage("Kitchen", code, "gdrive")
        val line = msg.lines().first { it.startsWith("EUMETER-ROOM-INVITE:") }

        listOf("whole message" to msg, "code's line" to line, "bare code" to code)
            .forEach { (what, pasted) ->
                val back = InviteCodec.decode(pasted)
                assertEquals("$what: wrong room", "1AbC_deF-gHiJkLmNoPqRsTuV", back?.folderId)
                assertEquals("$what: lost the name", "Kitchen", back?.name)
            }
    }

    /** Messengers wrap and quote; the code still has to come back out. */
    @Test
    fun `a quoted, chatted-around invite still decodes`() {
        val code = InviteCodec.encodeWebDav("Studio", "https://dav.example.com/studio", "u", "s")
        val pasted = """
            hey! joining this thing, here you go

            > $code

            let me know if it works
        """.trimIndent()

        val back = InviteCodec.decode(pasted)
        assertEquals("webdav", back?.recipe)
        assertEquals("Studio", back?.name)
        assertEquals("https://dav.example.com/studio", back?.url)
    }

    /**
     * A message whose code got mangled must not silently "work" by falling
     * through to the bare-link path and joining a DIFFERENT folder — the
     * Drive link in the same message names the right room, so that is the
     * one thing it may fall back to.
     */
    @Test
    fun `a message with only the drive link joins that folder`() {
        val pasted = "Join \u201CKitchen\u201D on eumeter.\n" +
            "https://drive.google.com/drive/folders/1AbC_deF-gHiJkLmNoPqRsTuV"

        val back = InviteCodec.decode(pasted)
        assertEquals("gdrive", back?.recipe)
        assertEquals("1AbC_deF-gHiJkLmNoPqRsTuV", back?.folderId)
    }

    @Test
    fun `prose with no invite in it is still not an invite`() {
        assertEquals(null, InviteCodec.decode("hey are we doing the room thing or not"))
        assertEquals(null, InviteCodec.decode(""))
    }

    @Test
    fun `a server invite carries no Drive link`() {
        val code = InviteCodec.encodeWebDav("Studio", "https://dav.example.com/studio", "u", "s")
        val msg = InviteCodec.shareMessage("Studio", code, "webdav")

        assertFalse(
            "a WebDAV room has nothing to do with Drive: $msg",
            "drive.google.com" in msg,
        )
        assertTrue(code in msg)
    }

    @Test
    fun `the drive message says the confirm step is coming`() {
        val code = InviteCodec.encodeDrive("Kitchen", "1AbC_deF-gHiJkLmNoPqRsTuV")
        val msg = InviteCodec.shareMessage("Kitchen", code, "gdrive")

        // The one step an invite cannot perform for the recipient. Saying so
        // in the invite is what stops it reading as a failure when it
        // happens — this text is the fix for "scanning it does nothing".
        assertTrue(
            "the message must warn about Google's confirm step: $msg",
            // ...and says WHERE to look: the chooser opens on the joiner's
            // own Drive, and the room is under "Shared with me".
            "shared with me" in msg.lowercase() && "select" in msg.lowercase() && "journal" in msg.lowercase(),
        )
    }

    @Test
    fun `an unnamed room still produces a sendable message`() {
        val code = InviteCodec.encodeDrive("", "1AbC_deF-gHiJkLmNoPqRsTuV")
        val msg = InviteCodec.shareMessage("", code, "gdrive")

        assertTrue(msg.isNotBlank())
        assertTrue("an unnamed room reads as something, not an empty gap", "a room" in msg)
    }

    @Test
    fun `with a join page the message leads with one tappable link carrying the code`() {
        val code = InviteCodec.encodeDrive("Kitchen", "1AbC_deF-gHiJkLmNoPqRsTuV")
        val msg = InviteCodec.shareMessage("Kitchen", code, "gdrive", "https://x.github.io/eumeter-site/join.html")
        val link = "https://x.github.io/eumeter-site/join.html#$code"
        assertTrue("the link must carry the code in its fragment: $msg", link in msg)
        assertTrue("the link comes before the pasteable code", msg.indexOf(link) < msg.indexOf("Or paste"))
        // A tapped link lands the fragment in the join step; it must decode.
        assertEquals("1AbC_deF-gHiJkLmNoPqRsTuV", InviteCodec.decode(link.substringAfter('#'))?.folderId)
    }

    @Test
    fun `without a join page nothing about a link appears`() {
        val code = InviteCodec.encodeDrive("Kitchen", "1AbC_deF-gHiJkLmNoPqRsTuV")
        val msg = InviteCodec.shareMessage("Kitchen", code, "gdrive", "")
        assertFalse("Tap this" in msg)
    }
}
