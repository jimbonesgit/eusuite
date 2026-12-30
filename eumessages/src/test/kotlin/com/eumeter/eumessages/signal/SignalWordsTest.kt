package com.eumeter.eumessages.signal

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

    // ── to each of a group ──────────────────────────────────────────────────

    @Test fun whoHasNoAccountIsNeitherReachedNorMissedNorTriedTwice() {
        val tried = ArrayList<String>()
        val s = SignalRule.toEach(listOf("a", "gone", "b", "slow")) { p ->
            tried += p
            when (p) { "gone" -> SignalRule.Went.GONE; "slow" -> if (tried.count { it == p } == 2) SignalRule.Went.YES else SignalRule.Went.NO; "b" -> SignalRule.Went.NO; else -> SignalRule.Went.YES }
        }
        assertEquals(listOf("a", "slow"), s.reached); assertEquals(listOf("b"), s.missed)
        assertEquals(listOf("a", "gone", "b", "slow", "b", "slow"), tried)
    }

    @Test fun aLineThatIsDownStopsTheSendAtOnce() {
        for (e in listOf(java.io.IOException("not connected"), java.util.concurrent.TimeoutException(), java.util.concurrent.ExecutionException(DeviceDeregisteredException()))) {
            var tries = 0
            val s = SignalRule.toEach(List(200) { "$it" }) { if (++tries == 3) throw e; SignalRule.Went.YES }
            assertEquals(3, tries); assertEquals(2, s.reached.size); assertEquals(198, s.missed.size)
        }
        // one person's trouble is not the line's
        assertEquals(listOf("b"), SignalRule.toEach(listOf("a", "b")) { if (it == "a") error("no keys") else SignalRule.Went.YES }.reached)
    }

    @Test fun oneReaderOfAGroupIsNotTheGroup() {
        assertEquals(listOf(5L), SignalRule.receiptsOfOne(listOf(5, 6)) { if (it == 6L) "grp:x" else null })
    }

    @Test fun onlyAnAdminTakesBackWhatOthersWrote() {
        val g = SignalGroups.State(ByteArray(32), 1, "Climbing", listOf(SignalGroups.Member("ada", admin = true), SignalGroups.Member("bo", admin = false)), "", 0, false, false, 0)
        assertTrue(SignalRule.mayTakeBack(g, "ada")); assertFalse(SignalRule.mayTakeBack(g, "bo"))
        assertFalse(SignalRule.mayTakeBack(g, "someone")); assertFalse(SignalRule.mayTakeBack(null, "ada"))
    }

    @Test fun someoneNamedInTheWordsIsCalledByName() {
        val names = mapOf("a" to "Ada", "b" to "")
        assertEquals("@Ada and @someone, tea?", SignalWords.named("\uFFFC and \uFFFC, tea?", listOf(0 to "a", 6 to "b")) { names[it].orEmpty() })
        // a place that is not a stand-in is left alone
        assertEquals("hi", SignalWords.named("hi", listOf(0 to "a", 9 to "a")) { "Ada" })
    }

    @Test fun aGroupSendersKeyIsReadOutOfTheContent() {
        val key = byteArrayOf(1, 2, 3, 4)
        val c = SignalProtos.content(ProtoWriter().bytes(1, SignalProtos.dataMessageBytes("x", 9)).bytes(7, key).toBytes())
        assertArrayEquals(key, c.senderKeyDistribution); assertEquals("x", c.data!!.body)
        assertNull(SignalProtos.content(SignalProtos.contentWithData(SignalProtos.dataMessageBytes("x", 9))).senderKeyDistribution)
    }
}
