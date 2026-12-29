package com.eumeter.eumessages.signal

import com.eumeter.eumessages.Incoming
import com.eumeter.eumessages.Parsed
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.ExecutionException

// stand-ins named as libsignal names its own (SignalWords tells them apart by name, never by class)
private open class ChatServiceException : Exception("chat")
private class DeviceDeregisteredException : ChatServiceException()
private class UnexpectedResponseException : ChatServiceException()
private class AppExpiredException : ChatServiceException()
private class RetryLaterException : Exception("retry")
private class NetworkException : java.io.IOException("net")

class SignalWordsTest {
    private val all = listOf<Throwable>(
        java.util.concurrent.TimeoutException(), java.net.UnknownHostException("chat.signal.org"), java.net.SocketTimeoutException(),
        ChatServiceException(), DeviceDeregisteredException(), UnexpectedResponseException(), AppExpiredException(), RetryLaterException(), NetworkException(),
        SignalWords.Refused(403), SignalWords.Refused(411), SignalWords.Refused(500), SignalWords.Refused(418), SignalWords.Unreadable("no identity"),
        IllegalStateException("boom"), ExecutionException(java.net.ConnectException("refused")),
    )

    @Test fun aSentenceNeverAClassName() {
        for (e in all) for (linking in listOf(false, true)) {
            val w = SignalWords.why(e, linking)
            assertTrue(w, w.endsWith("."))
            assertFalse(w, Regex("Exception|Error\\b|java\\.|org\\.|\\d{3}").containsMatchIn(w))
        }
    }

    @Test fun eachKindHasItsOwnWords() {
        assertEquals(SignalWords.Kind.TIMEOUT, SignalWords.kind(java.util.concurrent.TimeoutException()))
        assertEquals(SignalWords.Kind.TIMEOUT, SignalWords.kind(java.net.SocketTimeoutException()))
        assertEquals(SignalWords.Kind.OFFLINE, SignalWords.kind(java.net.UnknownHostException("x")))
        assertEquals(SignalWords.Kind.OFFLINE, SignalWords.kind(ChatServiceException()))
        assertEquals(SignalWords.Kind.OFFLINE, SignalWords.kind(NetworkException()))
        assertEquals(SignalWords.Kind.NOT_A_DEVICE, SignalWords.kind(DeviceDeregisteredException()))
        assertEquals(SignalWords.Kind.TOO_OLD, SignalWords.kind(AppExpiredException()))
        assertEquals(SignalWords.Kind.WAIT, SignalWords.kind(RetryLaterException()))
        // a child of the chat exception that is not about the line is not passed off as "no connection"
        assertEquals(SignalWords.Kind.OTHER, SignalWords.kind(UnexpectedResponseException()))
        assertEquals(SignalWords.Kind.OTHER, SignalWords.kind(IllegalStateException("boom")))
    }

    @Test fun theWrapperAWaitedAnswerComesInIsLookedThrough() {
        val e = ExecutionException(ExecutionException(java.net.ConnectException("refused")))
        assertEquals(SignalWords.Kind.OFFLINE, SignalWords.kind(e))
        assertEquals("java.net.ConnectException: refused", SignalWords.detail(e))
    }

    @Test fun aRefusalMeansSomethingElseWhileLinking() {
        assertTrue(SignalWords.why(SignalWords.Refused(403), linking = true).contains("code"))
        assertTrue(SignalWords.why(SignalWords.Refused(411), linking = true).contains("Linked devices"))
        assertTrue(SignalWords.why(SignalWords.Refused(403)).contains("sign-in"))
        assertEquals("Signal refused.", SignalWords.why(SignalWords.Refused(418)))
        // the number is kept for the details line
        assertTrue(SignalWords.detail(SignalWords.Refused(418)).contains("418"))
    }

    @Test fun onlyBeingTurnedAwayIsToldAsAFailureOfTheConnection() {
        assertTrue(SignalWords.turnedAway(DeviceDeregisteredException()))
        assertTrue(SignalWords.turnedAway(AppExpiredException()))
        assertFalse(SignalWords.turnedAway(ChatServiceException()))
        assertFalse(SignalWords.turnedAway(java.util.concurrent.TimeoutException()))
    }

    // ── one message, one route ──────────────────────────────────────────────

    private fun text(t: String, time: Long, out: Boolean = false) = Incoming(if (out) "" else "Ada", t, time, out)
    private fun parsed(group: Boolean, vararg m: Incoming) = Parsed("shortcut-7", if (group) "Climbing" else "Ada", group = group, styled = true, messages = m.toList())

    @Test fun oneToOneIsTheLinksSoItsNotificationIsPassedOver() {
        assertNull(SignalRule.fromNotification(parsed(false, text("hello", 1), text("you there?", 2), text("yes", 3, out = true))) { false })
        // pictures too, now that the link carries them itself: taken from both, each showed twice
        assertNull(SignalRule.fromNotification(parsed(false, Incoming("Ada", "look", 2, false, media = "content://x/1"), text("[audio]", 3))) { false })
    }

    @Test fun aGroupTheLinkKnowsIsTheLinksToo() {
        val p = parsed(true, text("hello", 1))
        assertNull(SignalRule.fromNotification(p) { it == "Climbing" })
        assertEquals(p, SignalRule.fromNotification(p) { it == "Choir" })
    }

    @Test fun someoneNamedInTheWordsIsCalledByName() {
        val names = mapOf("a" to "Ada", "b" to "")
        assertEquals("@Ada and @someone, tea?", SignalWords.named("\uFFFC and \uFFFC, tea?", listOf(0 to "a", 6 to "b")) { names[it].orEmpty() })
        // a place that is not a stand-in is left alone
        assertEquals("hi", SignalWords.named("hi", listOf(0 to "a", 9 to "a")) { "Ada" })
    }

    @Test fun aGroupIsTakenWholeFromTheNotification() {
        val p = parsed(true, text("hello", 1), text("me too", 2, out = true))
        assertEquals(p, SignalRule.fromNotification(p) { false })
    }

    @Test fun theLinkLandsGroupsOnlyWhereTheNotificationRouteIsMissing() {
        assertFalse(SignalRule.linkLandsGroups(notificationAccess = true, signalIncluded = true, signalNotifiesHere = true))
        assertTrue(SignalRule.linkLandsGroups(notificationAccess = false, signalIncluded = true, signalNotifiesHere = true))
        assertTrue(SignalRule.linkLandsGroups(notificationAccess = true, signalIncluded = false, signalNotifiesHere = true))
        // Signal lives on another phone: none of its notifications are ever seen here
        assertTrue(SignalRule.linkLandsGroups(notificationAccess = true, signalIncluded = true, signalNotifiesHere = false))
    }

    @Test fun aGroupSendersKeyIsReadOutOfTheContent() {
        val key = byteArrayOf(1, 2, 3, 4)
        val c = SignalProtos.content(ProtoWriter().bytes(1, SignalProtos.dataMessageBytes("x", 9)).bytes(7, key).toBytes())
        assertArrayEquals(key, c.senderKeyDistribution); assertEquals("x", c.data!!.body)
        assertNull(SignalProtos.content(SignalProtos.contentWithData(SignalProtos.dataMessageBytes("x", 9))).senderKeyDistribution)
    }
}
