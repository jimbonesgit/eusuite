package com.eumeter.eumessages

import com.eumeter.eumessages.Rules.Sender
import com.eumeter.eumessages.Rules.Sig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RulesTest {
    private val you = Sender(true, "You")

    // ── whose message ───────────────────────────────────────────────────────

    @Test fun aMessageNamingNobodyIsThePersonsOwn() {
        assertTrue(Rules.isSelf(Sender(false), you))
    }

    @Test fun theLayoutsUserIsThePersonByNameKeyOrAddress() {
        assertTrue(Rules.isSelf(Sender(true, "You"), you))
        assertTrue(Rules.isSelf(Sender(true, "Jim", key = "me"), Sender(true, "Me", key = "me")))
        assertTrue(Rules.isSelf(Sender(true, "Jim", uri = "tel:+44123"), Sender(true, "Me", uri = "tel:+44123")))
        assertFalse(Rules.isSelf(Sender(true, "Ana"), you))
    }

    @Test fun aSenderCalledYouIsThePersonEvenWhenTheUserHasAnotherName() {
        assertTrue(Rules.isSelf(Sender(true, "You"), Sender(true, "Jim B")))
        assertTrue(Rules.isSelf(Sender(true, "Du"), Sender(true, "Jim B")))
        assertFalse(Rules.isSelf(Sender(true, "Yousef"), Sender(true, "Jim B")))
    }

    @Test fun inAOneToOneChatAnyoneWhoIsNotTheOtherSideIsThePerson() {
        // the app lists the reply under the person's profile name, not under its "user"
        val with = Rules.oneToOneWith(groupFlag = false, convTitle = null, plainTitle = "Ana", names = listOf("Ana", "Jim B"))
        assertEquals("Ana", with)
        assertTrue(Rules.isSelf(Sender(true, "Jim B"), you, with))
        assertFalse(Rules.isSelf(Sender(true, "Ana"), you, with))
    }

    @Test fun aGroupNeverTurnsItsSpeakersIntoThePerson() {
        assertNull(Rules.oneToOneWith(groupFlag = true, convTitle = "Family", plainTitle = "Family", names = listOf("Ana", "Ben")))
        // not flagged, but its title is nobody speaking in it: not known to be one-to-one
        assertNull(Rules.oneToOneWith(groupFlag = false, convTitle = "Family", plainTitle = "Family", names = listOf("Ana", "Ben")))
        assertFalse(Rules.isSelf(Sender(true, "Ben"), you, null))
    }

    @Test fun aSenderWithNoNameIsTheOtherSide() {
        assertFalse(Rules.isSelf(Sender(true, null), you, "Ana"))
    }

    // ── deleted and edited ──────────────────────────────────────────────────

    private fun m(t: Long, text: String, who: String = "Ana", out: Boolean = false) = Sig(t, if (out) "" else who, text, out)

    @Test fun tombstoneWordsAreRecognised() {
        assertTrue(Rules.isTombstone("This message was deleted"))
        assertTrue(Rules.isTombstone("🚫 This message was deleted."))
        assertTrue(Rules.isTombstone("Diese Nachricht wurde gelöscht"))
        assertFalse(Rules.isTombstone("This message was deleted by mistake, sorry"))
        assertFalse(Rules.isTombstone("hello"))
    }

    @Test fun aNewMessageChangesNothingAboutTheOldOnes() {
        val c = Rules.compare(listOf(m(1, "a")), listOf(m(1, "a"), m(2, "b")))
        assertTrue(c.nothing)
    }

    @Test fun aMessageThatVanishesFromALiveConversationWasDeleted() {
        val c = Rules.compare(listOf(m(1, "a"), m(2, "secret"), m(3, "c")), listOf(m(1, "a"), m(3, "c")))
        assertEquals(listOf(m(2, "secret")), c.gone)
        assertTrue(c.reworded.isEmpty())
    }

    @Test fun theNewestVanishingWithNothingNewWasDeleted() {
        val c = Rules.compare(listOf(m(1, "a"), m(2, "oops")), listOf(m(1, "a")))
        assertEquals(listOf(m(2, "oops")), c.gone)
    }

    @Test fun theTombstoneNeverReplacesWhatArrived() {
        val stone = m(2, "This message was deleted")
        val c = Rules.compare(listOf(m(1, "a"), m(2, "secret")), listOf(m(1, "a"), stone))
        assertEquals(listOf(m(2, "secret")), c.gone)
        assertEquals(listOf(stone), c.stoodIn)
        assertTrue(c.reworded.isEmpty())
    }

    @Test fun theSameMessageWithOtherWordsWasEdited() {
        val c = Rules.compare(listOf(m(1, "see you at 5")), listOf(m(1, "see you at 6")))
        assertEquals(listOf(m(1, "see you at 5") to m(1, "see you at 6")), c.reworded)
        assertTrue(c.gone.isEmpty())
    }

    @Test fun olderMessagesScrollingOutOfAFullListAreNotDeleted() {
        val c = Rules.compare(listOf(m(1, "a"), m(2, "b"), m(3, "c")), listOf(m(2, "b"), m(3, "c"), m(4, "d")))
        assertTrue(c.nothing)
    }

    @Test fun twoMessagesInTheSameInstantAreNotAnEdit() {
        val c = Rules.compare(listOf(m(5, "one")), listOf(m(5, "one"), m(5, "two")))
        assertTrue(c.nothing)
    }

    @Test fun withNothingPostedBeforeThereIsNothingToCompare() {
        assertTrue(Rules.compare(emptyList(), listOf(m(1, "a"))).nothing)
        assertTrue(Rules.compare(listOf(m(1, "a")), emptyList()).nothing)
    }

    @Test fun thePersonsOwnNewestMessageMeansAnswered() {
        assertTrue(Rules.answered(listOf(m(1, "hi"), m(2, "hello", out = true))))
        assertFalse(Rules.answered(listOf(m(1, "hi", out = true), m(2, "and?"))))
        assertFalse(Rules.answered(emptyList()))
    }

    // ── a notification going away ───────────────────────────────────────────

    @Test fun theAppTakingItDownOrATapIsRead() {
        assertTrue(Rules.removalReads(Rules.REASON_APP_CANCEL))
        assertTrue(Rules.removalReads(Rules.REASON_APP_CANCEL_ALL))
        assertTrue(Rules.removalReads(Rules.REASON_CLICK))
    }

    @Test fun aSwipeOrEumessagesOwnTakingDownIsNotRead() {
        assertFalse(Rules.removalReads(Rules.REASON_CANCEL))
        assertFalse(Rules.removalReads(Rules.REASON_CANCEL_ALL))
        assertFalse(Rules.removalReads(Rules.REASON_LISTENER_CANCEL))
        assertFalse(Rules.removalMayRead(Rules.REASON_LISTENER_CANCEL))
    }

    @Test fun goingWithItsSummaryFollowsTheSummarysReason() {
        assertTrue(Rules.removalMayRead(Rules.REASON_GROUP_SUMMARY_CANCELED))
        assertTrue(Rules.removalReads(Rules.REASON_GROUP_SUMMARY_CANCELED, Rules.REASON_APP_CANCEL))
        assertFalse(Rules.removalReads(Rules.REASON_GROUP_SUMMARY_CANCELED, Rules.REASON_CANCEL))
        assertFalse(Rules.removalReads(Rules.REASON_GROUP_SUMMARY_CANCELED, null))
    }

    // ── messages and emails ─────────────────────────────────────────────────

    @Test fun mailIsWhatFilesItselfAsEmailOrComesFromAMailApp() {
        assertEquals(Rules.EMAILS, Rules.kind("com.example.anything", "email"))
        assertEquals(Rules.EMAILS, Rules.kind("com.google.android.gm", null))
        assertEquals(Rules.MESSAGES, Rules.kind("com.whatsapp", "msg"))
        assertEquals(Rules.MESSAGES, Rules.kind("com.whatsapp", null))
    }

    @Test fun aChatInsideAMailAppIsAMessage() {
        assertEquals(Rules.MESSAGES, Rules.kind("com.google.android.gm", "msg"))
    }

    @Test fun aCategorySwitchedOffIsNotTakenAtAll() {
        assertTrue(Rules.taken(Rules.MESSAGES, messagesOn = true, emailsOn = true))
        assertTrue(Rules.taken(Rules.EMAILS, messagesOn = true, emailsOn = true))
        // each switch decides its own category and nothing of the other
        assertFalse(Rules.taken(Rules.EMAILS, messagesOn = true, emailsOn = false))
        assertTrue(Rules.taken(Rules.MESSAGES, messagesOn = true, emailsOn = false))
        assertFalse(Rules.taken(Rules.MESSAGES, messagesOn = false, emailsOn = true))
        assertTrue(Rules.taken(Rules.EMAILS, messagesOn = false, emailsOn = true))
        assertFalse(Rules.taken(Rules.MESSAGES, messagesOn = false, emailsOn = false))
        assertFalse(Rules.taken(Rules.EMAILS, messagesOn = false, emailsOn = false))
    }

    @Test fun mailFromAMailAppIsNotTakenWhileEmailsAreOffButItsChatsAre() {
        fun taken(pkg: String, category: String?) = Rules.taken(Rules.kind(pkg, category), messagesOn = true, emailsOn = false)
        assertFalse(taken("com.google.android.gm", null))
        assertFalse(taken("com.example.anything", "email"))
        assertTrue(taken("com.google.android.gm", "msg"))
        assertTrue(taken("com.whatsapp", null))
    }

    @Test fun aPassedOverNotificationSaysWhichCategoryIsOff() {
        assertEquals("Emails are switched off.", Rules.offReason(Rules.EMAILS))
        assertEquals("Messages are switched off.", Rules.offReason(Rules.MESSAGES))
    }

    // ── communities ─────────────────────────────────────────────────────────

    @Test fun communityTitleForms() {
        assertEquals(Communities.Community("Elm Street", "Gardening", false), Rules.community("Elm Street: Gardening"))
        assertEquals(Communities.Community("Elm Street", "Announcements", true), Rules.community("Elm Street › Announcements"))
        assertNull(Rules.community("Family"))
        assertNull(Rules.community(": odd"))
    }

    @Test fun anAnnouncementsGroupIsFiledUnderItsCommunity() {
        assertEquals("Elm Street", Rules.fileUnder("Elm Street: Announcements", "", emptyList()))
    }

    @Test fun aColonInANameAloneFilesNothing() {
        assertNull(Rules.fileUnder("Trip: Paris", "", listOf("Family", "Work: lunch")))
    }

    @Test fun aSiblingGroupOrTheAppsOwnLineConfirmsTheCommunity() {
        assertEquals("Elm Street", Rules.fileUnder("Elm Street: Gardening", "", listOf("Elm Street: Parking")))
        assertEquals("Elm Street", Rules.fileUnder("Elm Street: Gardening", "elm street", emptyList()))
    }
}
